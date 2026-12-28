package com.dailyactive.platform.tracking

import com.dailyactive.ui.i18n.appString
import com.dailyactive.R
import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import com.dailyactive.DailyActiveApp
import com.dailyactive.coach.CoachStore
import com.dailyactive.coach.TrackCoach
import com.dailyactive.data.Session
import com.dailyactive.data.TrackPoint
import com.dailyactive.domain.FixFilter
import com.dailyactive.domain.FixVerdict
import com.dailyactive.domain.GeoFix
import com.dailyactive.domain.PositionSmoother
import com.dailyactive.domain.TrackSampling
import com.dailyactive.domain.LiveTrackCheckpoint
import com.dailyactive.domain.PaceTarget
import com.dailyactive.domain.TrackRecorder
import com.dailyactive.domain.TrackResumePlan
import com.dailyactive.domain.TrackStats
import com.dailyactive.domain.checkpoint
import com.dailyactive.domain.planTrackResume
import com.dailyactive.domain.trackSampling
import com.dailyactive.platform.background.LiveSessionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class TrackingService : Service(), LocationListener {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val operations = Mutex()
    private val graph get() = (application as DailyActiveApp).graph
    private val locations by lazy { getSystemService(LocationManager::class.java) }
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val pending = mutableListOf<TrackPoint>()
    private var recorder: TrackRecorder? = null
    private var track: LiveTrack? = null
    private var startedAt = 0L
    private var miles = false
    private var latestFixAt = 0L
    private var latestAccuracy: Double? = null
    private var notificationContent: LiveTrack? = null
    private var lastNotificationAt = 0L
    private var coach: TrackCoach? = null
    private var coachHaptics = true
    private var base: LiveTrackCheckpoint? = null
    private var lastCheckpointAt = 0L
    private var checkpointed: LiveTrack? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wakeRefreshedAt = 0L
    private var gpsOff = false
    private var userStopped = false
    private var sampling: TrackSampling = trackSampling("")
    private var fixFilter: FixFilter? = null
    private var smoother: PositionSmoother? = null
    private val motion = com.dailyactive.domain.MotionDetector()
    private var lastMotionFix: GeoFix? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> if (track == null) start(intent) else Unit
            // A null intent is Android restarting the service after it killed the process.
            null, RESUME -> if (track == null) resume()
            // Also sent when the service had died, so the stored recording is cleared either way.
            DISCARD -> discard()
            CHANGE_TYPE -> {
                val typeId = intent.getStringExtra(TYPE)
                val name = intent.getStringExtra(NAME)
                if (typeId != null && name != null) scope.launch { operations.withLock { changeType(typeId, name) } }
            }
            TOGGLE, AUTO_PAUSE, STOP -> scope.launch {
                operations.withLock {
                    val current = recorder ?: return@withLock
                    val now = SystemClock.elapsedRealtime()
                    when (intent.action) {
                        TOGGLE -> {
                            if (current.stats(now).autoPaused) {
                                // Resume explicitly even when stationary, with a fresh ten-second window.
                                current.setPaused(true, now)
                                current.setPaused(false, now)
                            } else {
                                current.setPaused(!current.paused, now)
                            }
                            fixFilter?.reset()
                            smoother?.reset()
                            if (track?.error == HELD_NOTE) track = track?.copy(error = null)
                        }
                        AUTO_PAUSE -> current.setAutoPause(!current.autoPause, now)
                        STOP -> finish(current, now)
                    }
                    publish()
                }
            }
        }
        if (track == null) stopSelf(startId)
        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun start(intent: Intent) {
        val typeId = intent.getStringExtra(TYPE) ?: return
        if (!hasLocation()) {
            Tracking.reportError(appString(R.string.trk_allow_precise))
            return
        }
        miles = intent.getBooleanExtra(MILES, false)
        val initial = LiveTrack(
            typeId, intent.getStringExtra(NAME) ?: "Activity", autoPause = intent.getBooleanExtra(AUTO_PAUSE_ENABLED, true),
            trailId = intent.getLongExtra(TRAIL, 0L).takeIf { it > 0 },
            targetPace = intent.getIntExtra(TARGET_PACE, 0).takeIf { it in 60..3599 }?.let { PaceTarget(it, miles) },
        )
        if (!enterForeground(initial)) {
            Tracking.reportError(appString(R.string.trk_check_location))
            return
        }
        // A recording that never finished (its resume failed) is saved before this one replaces it.
        val leftover = LiveSessionStore.loadTrack(this)
        startedAt = System.currentTimeMillis()
        base = checkpointFor(initial)
        Tracking.resetDeclined()
        begin(initial, TrackRecorder(SystemClock.elapsedRealtime(), initial.autoPause, smoothed = true)) {
            if (leftover != null) salvage(leftover)
            graph.db.tracks().clearStaged()
            graph.db.pins().clearStaged()
        }
    }

    /** Picks up the recording saved in [LiveSessionStore], after a process death or a reboot. */
    private fun resume() {
        val saved = LiveSessionStore.loadTrack(this) ?: return
        miles = saved.miles
        val initial = LiveTrack(
            saved.typeId, saved.name, autoPause = saved.autoPause, trailId = saved.trailId,
            targetPace = saved.targetPaceSeconds.takeIf { it in 60..3599 }?.let { PaceTarget(it, miles) },
        )
        when (val plan = planTrackResume(saved, System.currentTimeMillis())) {
            TrackResumePlan.Discard -> {
                LiveSessionStore.clearTrack(this)
                scope.launch { runCatching { graph.db.tracks().clearStaged(); graph.db.pins().clearStaged() } }
            }
            is TrackResumePlan.Finish -> saveInterrupted(saved, initial)
            is TrackResumePlan.Continue -> {
                // Location access was taken away: keep what was recorded rather than asking forever.
                if (!hasLocation()) return saveInterrupted(saved, initial)
                if (!enterForeground(initial)) {
                    // Android won't let a background restart use location: ask the user to open Stryde.
                    TrackNotifications.showInterrupted(this, saved.name)
                    return
                }
                startedAt = saved.startedAt
                base = saved
                val now = SystemClock.elapsedRealtime()
                val recorder = TrackRecorder(now, saved.autoPause, smoothed = true).apply {
                    restore(plan.elapsedMs, saved.meters, saved.movingSeconds, saved.elevationGain, plan.paused, now)
                }
                TrackNotifications.dismissInterrupted(this)
                begin(initial.copy(error = if (plan.heldPaused) HELD_NOTE else null), recorder) { }
            }
        }
    }

    private fun saveInterrupted(saved: LiveTrackCheckpoint, initial: LiveTrack) {
        val saving = initial.copy(saving = true)
        enterForeground(saving) // best effort: saving is quick and works without it
        track = saving
        Tracking.update(saving)
        scope.launch {
            operations.withLock {
                val id = salvage(saved)
                track = null
                Tracking.update(null)
                stopForeground(STOP_FOREGROUND_REMOVE)
                if (id != null) {
                    TrackNotifications.showFinished(this@TrackingService, id, saved.name)
                    Tracking.finished(id)
                }
                stopSelf()
            }
        }
    }

    /** Shared by a new start and a resume once the service is in the foreground. */
    private fun begin(initial: LiveTrack, ready: TrackRecorder, prepare: suspend () -> Unit) {
        track = initial
        Tracking.update(initial)
        sampling = trackSampling(initial.typeId)
        fixFilter = FixFilter(sampling, SystemClock.elapsedRealtime())
        smoother = PositionSmoother(sampling.processNoise)
        val trackCoach = TrackCoach(this, miles)
        coach = trackCoach
        scope.launch { CoachStore(this@TrackingService).preferences.collect { trackCoach.configure(it, track) } }
        scope.launch { graph.settings.settings.collect { coachHaptics = it.hapticsEnabled } }
        scope.launch {
            operations.withLock {
                try {
                    prepare()
                } catch (exception: Exception) {
                    if (exception is CancellationException) throw exception
                    Log.e(TAG, "Unable to prepare the track database", exception)
                    failStart(appString(R.string.trk_storage_failed))
                    return@withLock
                }
                if (!subscribe()) {
                    failStart(appString(R.string.trk_location_unavailable))
                    return@withLock
                }
                recorder = ready
                publish()
                checkpoint(force = true)
            }
            while (isActive && recorder != null) {
                delay(1000)
                operations.withLock { publish() }
            }
        }
    }

    /**
     * GPS always, plus the platform's fused provider at high accuracy where Android has one (12+),
     * or the network provider before that. The foreground service keeps both running in the
     * background. The interval follows the activity (see [trackSampling]).
     */
    @SuppressLint("MissingPermission")
    private fun subscribe(): Boolean {
        val fused = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            runCatching { locations.hasProvider(LocationManager.FUSED_PROVIDER) }.getOrDefault(false)
        val providers = listOf(LocationManager.GPS_PROVIDER, if (fused) LocationManager.FUSED_PROVIDER else LocationManager.NETWORK_PROVIDER)
        val registered = providers.map { provider ->
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val request = LocationRequest.Builder(sampling.intervalMs)
                        .setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
                        .setMinUpdateIntervalMillis(sampling.minIntervalMs)
                        .setMinUpdateDistanceMeters(0f)
                        .build()
                    locations.requestLocationUpdates(provider, request, mainExecutor, this@TrackingService)
                } else {
                    locations.requestLocationUpdates(provider, sampling.intervalMs, 0f, this@TrackingService, Looper.getMainLooper())
                }
                true
            } catch (exception: RuntimeException) {
                Log.w(TAG, "Unable to subscribe to $provider", exception)
                false
            }
        }
        gpsOff = !runCatching { locations.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(true)
        return registered.any { it }
    }

    private fun hasLocation() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun enterForeground(initial: LiveTrack): Boolean {
        TrackNotifications.createChannel(this)
        return try {
            ServiceCompat.startForeground(
                this, TrackNotifications.ONGOING_ID, TrackNotifications.ongoing(this, initial, miles),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
            true
        } catch (exception: RuntimeException) {
            Log.w(TAG, "Unable to start the location foreground service", exception)
            false
        }
    }

    override fun onLocationChanged(location: Location) {
        val time = location.elapsedRealtimeNanos / 1_000_000
        if (time <= latestFixAt || SystemClock.elapsedRealtime() - time > 5_000) return
        val fix = GeoFix(
            location.latitude, location.longitude,
            location.altitude.takeIf {
                location.hasAltitude() && (!location.hasVerticalAccuracy() || location.verticalAccuracyMeters <= 15)
            },
            if (location.hasAccuracy()) location.accuracy.toDouble() else Double.POSITIVE_INFINITY,
            time,
            location.speed.toDouble().takeIf { location.hasSpeed() },
        )
        scope.launch {
            operations.withLock {
                val current = recorder ?: return@withLock
                if (time <= latestFixAt) return@withLock
                // A recent good GPS fix is more useful than a coarse network update.
                if (fix.usable || latestAccuracy == null || SystemClock.elapsedRealtime() - latestFixAt > 5_000) {
                    latestAccuracy = fix.accuracy.takeIf { it.isFinite() }
                    latestFixAt = time
                }
                if (fix.usable) {
                    track = track?.copy(position = com.dailyactive.domain.RouteCoordinate(fix.latitude, fix.longitude))
                    observeMotion(fix)
                }
                // Poor, warming-up and impossible fixes never reach the recorder. Accepted ones are
                // smoothed for distance and pace, but the point stored is the raw fix.
                val verdict = fixFilter?.check(fix) ?: FixVerdict.ACCEPT
                val smoothing = smoother
                val smoothed = if (verdict == FixVerdict.ACCEPT) smoothing?.smooth(fix) ?: fix else null
                val accepted = smoothed?.takeIf { smoothing?.settled != false }?.let(current::record)
                if (accepted != null) {
                    pending += TrackPoint(
                        lat = fix.latitude, lon = fix.longitude, altitude = location.altitude.takeIf { location.hasAltitude() },
                        accuracy = fix.accuracy, time = location.time,
                        segmentMeters = accepted.leg.meters, segmentSeconds = accepted.leg.seconds,
                        smoothedAltitude = accepted.altitude,
                    )
                    try {
                        flushPoints()
                        if (track?.error == POINT_ERROR) track = track?.copy(error = null)
                    } catch (exception: Exception) {
                        if (exception is CancellationException) throw exception
                        Log.w(TAG, "Unable to store track points yet", exception)
                        track = track?.copy(error = POINT_ERROR)
                    }
                }
                publish()
            }
        }
    }

    // The clock keeps running without GPS; the recorder treats the gap as a break in the route.
    override fun onProviderDisabled(provider: String) {
        if (provider != LocationManager.GPS_PROVIDER) return
        gpsOff = true
        scope.launch { operations.withLock { publish() } }
    }

    override fun onProviderEnabled(provider: String) {
        if (provider != LocationManager.GPS_PROVIDER) return
        gpsOff = false
        scope.launch { operations.withLock { publish() } }
    }

    /** Raw speed, before the fix filter: that filter would drop a ride's fixes on a jogging recording. */
    private fun observeMotion(fix: GeoFix) {
        val previous = lastMotionFix
        lastMotionFix = fix
        val speed = fix.speed ?: previous?.let {
            val seconds = (fix.elapsedMs - it.elapsedMs) / 1000.0
            if (seconds <= 0) null else com.dailyactive.domain.haversine(it.latitude, it.longitude, fix.latitude, fix.longitude) / seconds
        } ?: return
        motion.add(fix.elapsedMs, speed)
    }

    /** The user took the motion offer: this recording is now [typeId], and so is everything already in it. */
    @SuppressLint("MissingPermission")
    private fun changeType(typeId: String, name: String) {
        val live = track ?: return
        if (live.saving || live.typeId == typeId) return
        track = live.copy(typeId = typeId, name = name, motion = null)
        base = base?.copy(typeId = typeId, name = name)
        sampling = trackSampling(typeId)
        val now = SystemClock.elapsedRealtime()
        fixFilter = FixFilter(sampling, now)
        smoother = PositionSmoother(sampling.processNoise)
        motion.reset()
        lastMotionFix = null
        // A ride wants fixes twice a second, a hike every two: ask again at the new type's rate.
        locations.removeUpdates(this)
        subscribe()
        checkpoint(force = true, now = true)
        publish()
    }

    private suspend fun flushPoints() {
        if (pending.isEmpty()) return
        graph.db.tracks().insert(pending.toList())
        pending.clear()
    }

    /**
     * Throws the recording away: no session, so no badges or streak. The stored checkpoint and
     * staged points are cleared on the app's scope so stopping the service can't cancel it.
     */
    private fun discard() {
        userStopped = true
        recorder = null
        track = null
        pending.clear()
        locations.removeUpdates(this)
        releaseWakeLock()
        Tracking.update(null)
        stopForeground(STOP_FOREGROUND_REMOVE)
        // At once, so a restart a moment from now has nothing to resume.
        LiveSessionStore.clearTrack(this)
        com.dailyactive.safety.SafetyCheckIn.disarm(this)
        val app = applicationContext
        // Waits for any point write in flight, so nothing is staged again after the clear.
        graph.scope.launch { operations.withLock { Tracking.discardStored(app) } }
        stopSelf()
    }

    private suspend fun finish(current: TrackRecorder, now: Long) {
        val live = track ?: return
        current.setPaused(true, now)
        val stats = current.stats(now)
        track = live.copy(saving = true, error = null)
        publish()

        val id = try {
            saveSession(live.typeId, startedAt, stats)
        } catch (exception: Exception) {
            if (exception is CancellationException) throw exception
            Log.e(TAG, "Unable to save GPS session", exception)
            track = track?.copy(saving = false, error = appString(R.string.trk_save_failed))
            return
        }
        userStopped = true
        pending.clear()
        recorder = null
        track = null
        LiveSessionStore.clearTrack(this)
        releaseWakeLock()
        Tracking.update(null)
        stopForeground(STOP_FOREGROUND_REMOVE)
        TrackNotifications.showFinished(this, id, live.name)
        com.dailyactive.safety.SafetyCheckIn.disarm(this)
        Tracking.finished(id)
        stopSelf()
    }

    private suspend fun saveSession(typeId: String, startAt: Long, stats: TrackStats): Long = graph.db.withTransaction {
        if (pending.isNotEmpty()) graph.db.tracks().insert(pending.toList())
        val sessionId = graph.sessions.save(
            Session(
                typeId = typeId,
                startAt = startAt,
                epochDay = 0,
                durationSec = (stats.elapsedMs / 1000).toInt().coerceAtLeast(1),
                distanceM = stats.meters,
                elevationGainM = stats.elevationGain,
                source = "gps",
            ),
            emptyList(),
        )
        graph.db.tracks().attachStaged(sessionId)
        graph.db.pins().attachStaged(sessionId)
        sessionId
    }

    /** Saves a checkpointed recording as it stood, with its staged points. Null if that failed. */
    private suspend fun salvage(saved: LiveTrackCheckpoint): Long? = try {
        val stats = TrackStats(
            elapsedMs = saved.elapsedMs, movingSeconds = saved.movingSeconds,
            meters = saved.meters, elevationGain = saved.elevationGain,
        )
        saveSession(saved.typeId, saved.startedAt, stats).also { LiveSessionStore.clearTrack(this) }
    } catch (exception: Exception) {
        if (exception is CancellationException) throw exception
        Log.e(TAG, "Unable to save the interrupted GPS session", exception)
        null
    }

    private fun publish() {
        val live = track ?: return
        val current = recorder ?: return
        val now = SystemClock.elapsedRealtime()
        val accuracy = latestAccuracy?.takeIf { now - latestFixAt <= 8_000 }
        val error = when {
            gpsOff -> GPS_OFF
            live.error == GPS_OFF -> null
            else -> live.error
        }
        val snapshot = live.copy(
            stats = current.stats(now), paused = current.paused, autoPause = current.autoPause,
            accuracy = accuracy, locating = accuracy == null, error = error,
            motion = if (current.paused) null else motion.kind(),
        )
        track = snapshot
        Tracking.update(snapshot)
        coach?.update(snapshot, now, coachHaptics)
        holdWakeLock(!snapshot.paused && !snapshot.saving, now)
        checkpoint()
        val previous = notificationContent
        if (previous == null ||
            now / 1000 != lastNotificationAt / 1000 || previous.paused != snapshot.paused ||
            previous.stats.autoPaused != snapshot.stats.autoPaused || previous.saving != snapshot.saving ||
            previous.error != snapshot.error
        ) {
            notifications.notify(TrackNotifications.ONGOING_ID, TrackNotifications.ongoing(this, snapshot, miles))
            notificationContent = snapshot
            lastNotificationAt = now
        }
    }

    /** Every few seconds, and at once when the pause state changes, so a kill loses almost nothing. */
    private fun checkpoint(force: Boolean = false, now: Boolean = false) {
        val live = track ?: return
        val start = base ?: return
        if (live.saving) return
        val clock = SystemClock.elapsedRealtime()
        val last = checkpointed
        val changed = last == null || last.paused != live.paused || last.stats.autoPaused != live.stats.autoPaused ||
            last.autoPause != live.autoPause
        if (!force && !changed && clock - lastCheckpointAt < CHECKPOINT_MS) return
        LiveSessionStore.saveTrack(this, live.stats.checkpoint(start.copy(autoPause = live.autoPause), live.paused, System.currentTimeMillis()), now)
        checkpointed = live
        lastCheckpointAt = clock
    }

    private fun checkpointFor(initial: LiveTrack) = LiveTrackCheckpoint(
        typeId = initial.typeId, name = initial.name, startedAt = startedAt, savedAt = startedAt, miles = miles,
        autoPause = initial.autoPause, trailId = initial.trailId, targetPaceSeconds = initial.targetPace?.seconds ?: 0,
    )

    /** A partial wake lock only while the clock runs: the 1 s loop, coach cues and route writes need the CPU. */
    private fun holdWakeLock(needed: Boolean, now: Long) {
        if (!needed) return releaseWakeLock()
        val lock = wakeLock ?: getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Stryde:tracking")
            ?.apply { setReferenceCounted(false) }
            ?.also { wakeLock = it }
            ?: return
        // A bounded lock renewed while recording, so a hung service can never hold it for good.
        if (!lock.isHeld || now - wakeRefreshedAt > 60_000L) {
            lock.acquire(WAKE_LOCK_MS)
            wakeRefreshedAt = now
        }
    }

    private fun releaseWakeLock() {
        if (wakeLock?.isHeld == true) wakeLock?.release()
    }

    private fun failStart(message: String) {
        Tracking.reportError(message)
        track = null
        releaseWakeLock()
        Tracking.update(null)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Swiped away from recents: the recording carries on, but save its state now in case the OEM kills us. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        checkpoint(force = true, now = true)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        // Destroyed without a stop: keep the checkpoint so a restart or the next launch resumes.
        if (!userStopped) checkpoint(force = true, now = true)
        locations.removeUpdates(this)
        scope.cancel()
        coach?.close()
        releaseWakeLock()
        Tracking.update(null)
        super.onDestroy()
    }

    companion object {
        internal const val START = "com.dailyactive.tracking.START"
        internal const val RESUME = "com.dailyactive.tracking.RESUME"
        internal const val TOGGLE = "com.dailyactive.tracking.TOGGLE"
        internal const val AUTO_PAUSE = "com.dailyactive.tracking.AUTO_PAUSE"
        internal const val STOP = "com.dailyactive.tracking.STOP"
        internal const val DISCARD = "com.dailyactive.tracking.DISCARD"
        internal const val CHANGE_TYPE = "com.dailyactive.tracking.CHANGE_TYPE"
        internal const val TYPE = "type"
        internal const val NAME = "name"
        internal const val AUTO_PAUSE_ENABLED = "autoPause"
        internal const val MILES = "miles"
        internal const val TARGET_PACE = "targetPace"
        private const val TAG = "TrackingService"
        private const val CHECKPOINT_MS = 5_000L
        private const val WAKE_LOCK_MS = 10 * 60_000L
        const val TRAIL = "trailId"
        private val POINT_ERROR get() = appString(R.string.trk_points_waiting)
        private val GPS_OFF get() = appString(R.string.bg_gps_off)
        private val HELD_NOTE get() = appString(R.string.bg_resumed_paused)
    }
}

package com.dailyactive.platform.tracking

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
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
import android.os.IBinder
import android.os.Looper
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
import com.dailyactive.domain.GeoFix
import com.dailyactive.domain.PaceTarget
import com.dailyactive.domain.TrackRecorder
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

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            START -> if (track == null) start(intent) else Unit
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
                        }
                        AUTO_PAUSE -> current.setAutoPause(!current.autoPause, now)
                        STOP -> finish(current, now)
                    }
                    publish()
                }
            }
        }
        if (track == null) stopSelf(startId)
        return START_NOT_STICKY
    }

    @SuppressLint("MissingPermission")
    private fun start(intent: Intent) {
        val typeId = intent.getStringExtra(TYPE) ?: return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            Tracking.reportError(appString(R.string.trk_allow_precise))
            return
        }
        miles = intent.getBooleanExtra(MILES, false)
        val initial = LiveTrack(
            typeId, intent.getStringExtra(NAME) ?: "Activity", autoPause = intent.getBooleanExtra(AUTO_PAUSE_ENABLED, true),
            trailId = intent.getLongExtra(TRAIL, 0L).takeIf { it > 0 },
            targetPace = intent.getIntExtra(TARGET_PACE, 0).takeIf { it in 60..3599 }?.let { PaceTarget(it, miles) },
        )
        TrackNotifications.createChannel(this)
        try {
            ServiceCompat.startForeground(
                this, TrackNotifications.ONGOING_ID, TrackNotifications.ongoing(this, initial, miles),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            )
        } catch (exception: RuntimeException) {
            Log.w(TAG, "Unable to start the location foreground service", exception)
            Tracking.reportError(appString(R.string.trk_check_location))
            return
        }
        track = initial
        Tracking.update(initial)
        val trackCoach = TrackCoach(this, miles)
        coach = trackCoach
        scope.launch { CoachStore(this@TrackingService).preferences.collect { trackCoach.configure(it, track) } }
        scope.launch { graph.settings.settings.collect { coachHaptics = it.hapticsEnabled } }
        startedAt = System.currentTimeMillis()
        val startedElapsed = SystemClock.elapsedRealtime()
        scope.launch {
            operations.withLock {
                try {
                    graph.db.tracks().clearStaged()
                } catch (exception: Exception) {
                    if (exception is CancellationException) throw exception
                    Log.e(TAG, "Unable to prepare the track database", exception)
                    failStart(appString(R.string.trk_storage_failed))
                    return@withLock
                }
                val registered = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                    .map { provider ->
                        try {
                            locations.requestLocationUpdates(provider, 1000L, 0f, this@TrackingService, Looper.getMainLooper())
                            true
                        } catch (exception: RuntimeException) {
                            Log.w(TAG, "Unable to subscribe to $provider", exception)
                            false
                        }
                    }
                if (registered.none { it }) {
                    failStart(appString(R.string.trk_location_unavailable))
                    return@withLock
                }
                recorder = TrackRecorder(startedElapsed, initial.autoPause)
                publish()
            }
            while (isActive && recorder != null) {
                delay(1000)
                operations.withLock { publish() }
            }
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
                if (fix.usable) track = track?.copy(position = com.dailyactive.domain.RouteCoordinate(fix.latitude, fix.longitude))
                val accepted = current.record(fix)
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

    private suspend fun flushPoints() {
        if (pending.isEmpty()) return
        graph.db.tracks().insert(pending.toList())
        pending.clear()
    }

    private suspend fun finish(current: TrackRecorder, now: Long) {
        val live = track ?: return
        current.setPaused(true, now)
        val stats = current.stats(now)
        track = live.copy(saving = true, error = null)
        publish()

        val id = try {
            graph.db.withTransaction {
                if (pending.isNotEmpty()) graph.db.tracks().insert(pending.toList())
                val sessionId = graph.sessions.save(
                    Session(
                        typeId = live.typeId,
                        startAt = startedAt,
                        epochDay = 0,
                        durationSec = (stats.elapsedMs / 1000).toInt().coerceAtLeast(1),
                        distanceM = stats.meters,
                        elevationGainM = stats.elevationGain,
                        source = "gps",
                    ),
                    emptyList(),
                )
                graph.db.tracks().attachStaged(sessionId)
                sessionId
            }
        } catch (exception: Exception) {
            if (exception is CancellationException) throw exception
            Log.e(TAG, "Unable to save GPS session", exception)
            track = track?.copy(saving = false, error = appString(R.string.trk_save_failed))
            return
        }
        pending.clear()
        recorder = null
        track = null
        Tracking.update(null)
        stopForeground(STOP_FOREGROUND_REMOVE)
        TrackNotifications.showFinished(this, id, live.name)
        Tracking.finished(id)
        stopSelf()
    }

    private fun publish() {
        val live = track ?: return
        val current = recorder ?: return
        val now = SystemClock.elapsedRealtime()
        val accuracy = latestAccuracy?.takeIf { now - latestFixAt <= 8_000 }
        val snapshot = live.copy(
            stats = current.stats(now), paused = current.paused, autoPause = current.autoPause,
            accuracy = accuracy, locating = accuracy == null,
        )
        track = snapshot
        Tracking.update(snapshot)
        coach?.update(snapshot, now, coachHaptics)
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

    private fun failStart(message: String) {
        Tracking.reportError(message)
        track = null
        Tracking.update(null)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        locations.removeUpdates(this)
        scope.cancel()
        coach?.close()
        Tracking.update(null)
        super.onDestroy()
    }

    companion object {
        internal const val START = "com.dailyactive.tracking.START"
        internal const val TOGGLE = "com.dailyactive.tracking.TOGGLE"
        internal const val AUTO_PAUSE = "com.dailyactive.tracking.AUTO_PAUSE"
        internal const val STOP = "com.dailyactive.tracking.STOP"
        internal const val TYPE = "type"
        internal const val NAME = "name"
        internal const val AUTO_PAUSE_ENABLED = "autoPause"
        internal const val MILES = "miles"
        internal const val TARGET_PACE = "targetPace"
        private const val TAG = "TrackingService"
        const val TRAIL = "trailId"
        private val POINT_ERROR get() = appString(R.string.trk_points_waiting)
    }
}

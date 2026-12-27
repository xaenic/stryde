package com.dailyactive.coach

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.room.withTransaction
import com.dailyactive.DailyActiveApp
import com.dailyactive.MainActivity
import com.dailyactive.R
import com.dailyactive.data.Session
import com.dailyactive.domain.IntervalPhase
import com.dailyactive.domain.IntervalPlan
import com.dailyactive.domain.IntervalCheckpoint
import com.dailyactive.domain.IntervalResumePlan
import com.dailyactive.domain.IntervalTimer
import com.dailyactive.domain.PhaseKind
import com.dailyactive.domain.planIntervalResume
import com.dailyactive.platform.background.LiveSessionStore
import com.dailyactive.platform.tracking.trackingClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

internal const val INTERVAL_URI = "dailyactive://intervals"

internal data class IntervalPlayback(
    val plan: IntervalPlan,
    val phase: IntervalPhase?,
    val phaseIndex: Int = 0,
    val remainingMs: Long = 0,
    val paused: Boolean = false,
    val savedId: Long? = null,
    val error: String? = null,
) {
    val secondsLeft get() = (remainingMs + 999) / 1000
    val saving get() = phase == null && savedId == null && error == null
}

internal object IntervalPlaybackControl {
    private val current = MutableStateFlow<IntervalPlayback?>(null)
    val state = current.asStateFlow()
    private val problem = MutableStateFlow<String?>(null)
    val startupError = problem.asStateFlow()

    fun publish(snapshot: IntervalPlayback?) { current.value = snapshot }
    fun report(message: String?) { problem.value = message }

    fun start(context: Context, plan: IntervalPlan, type: String, preferences: CoachPreferences, haptics: Boolean) {
        report(null)
        try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, IntervalService::class.java).setAction(IntervalService.START)
                    .putExtra("plan", Json.encodeToString(plan)).putExtra("type", type)
                    .putExtra("language", preferences.language.name).putExtra("duck", preferences.duck)
                    .putExtra("haptics", haptics),
            )
        } catch (exception: RuntimeException) {
            Log.w("IntervalService", "Could not launch interval timer", exception)
            report(appString(R.string.coach_open_to_start))
        }
    }

    fun command(context: Context, action: String) {
        context.startService(Intent(context, IntervalService::class.java).setAction(action))
    }

    /** Picks up a timer saved before Android killed Stryde. Called while Stryde is in the foreground. */
    fun resumeSaved(context: Context) {
        if (current.value != null) return
        try {
            command(context, IntervalService.RESUME)
        } catch (_: IllegalStateException) {
            // Not in the foreground after all: the next launch tries again.
        }
    }
}

class IntervalService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val graph get() = (application as DailyActiveApp).graph
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val tones by lazy { CoachTones() }
    private var speech: CoachSpeech? = null
    private var timer: IntervalTimer? = null
    private var workout: IntervalPlan? = null
    private var type = ""
    private var startAt = 0L
    private var finishedMs = 0L
    private var prefs = CoachPreferences()
    private var haptics = true
    private var snapshot: IntervalPlayback? = null
    private var isSaving = false
    private var ended = false
    private var started = false
    private var lastBeep = -1L
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastCheckpointAt = 0L
    private var checkpointedPhase = -1
    private var checkpointedPaused = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val clock = SystemClock.elapsedRealtime()
        when (intent?.action) {
            START -> if (workout == null) start(intent, clock) else Unit
            // A null intent is Android restarting the service after it killed the process.
            null, RESUME -> if (workout == null) resume(clock)
            TOGGLE -> timer?.let {
                it.toggle(clock)
                if (it.paused) {
                    speech?.silence()
                    releaseWakeLock()
                } else {
                    holdWakeLock()
                }
                tick(clock)
            }
            SKIP -> timer?.let { it.skip(clock); tick(clock) }
            RETRY -> if (ended && snapshot?.error != null) save()
            END -> if (timer != null) {
                timer = null
                LiveSessionStore.clearInterval(this)
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        if (workout == null) stopSelf(startId)
        return START_STICKY
    }

    private fun start(intent: Intent, clock: Long) {
        val encoded = intent.getStringExtra("plan") ?: return
        val plan = runCatching { Json.decodeFromString<IntervalPlan>(encoded) }.getOrNull()?.takeIf { it.valid } ?: return
        type = intent.getStringExtra("type")?.takeIf { it.isNotBlank() } ?: return
        prefs = CoachPreferences(
            language = CoachLanguage.entries.firstOrNull { it.name == intent.getStringExtra("language") } ?: CoachLanguage.APP,
            duck = intent.getBooleanExtra("duck", true),
        )
        haptics = intent.getBooleanExtra("haptics", true)
        val schedule = IntervalTimer(plan, clock)
        val first = schedule.phases.first()
        if (!enterForeground(IntervalPlayback(plan, first, remainingMs = first.millis))) {
            IntervalPlaybackControl.report(appString(R.string.coach_couldnt_start))
            return
        }
        begin(plan, schedule, System.currentTimeMillis(), clock)
    }

    /** Rebuilds the timer from [LiveSessionStore] after a process death, on this process's clock. */
    private fun resume(clock: Long) {
        val saved = LiveSessionStore.loadInterval(this) ?: return
        type = saved.typeId
        prefs = CoachPreferences(
            language = CoachLanguage.entries.firstOrNull { it.name == saved.language } ?: CoachLanguage.APP,
            duck = saved.duck,
        )
        haptics = saved.haptics
        when (val plan = planIntervalResume(saved, System.currentTimeMillis())) {
            IntervalResumePlan.Discard -> LiveSessionStore.clearInterval(this)
            is IntervalResumePlan.Finish -> {
                workout = saved.plan
                startAt = saved.startedAt
                finishedMs = plan.workedMs
                ended = true
                enterForeground(IntervalPlayback(saved.plan, null)) // best effort: saving works without it
                save()
            }
            is IntervalResumePlan.Continue -> {
                val schedule = IntervalTimer.restore(saved.plan, plan.timer, clock)
                val position = schedule.advance(clock)
                val phase = schedule.phases.getOrNull(position.index)
                if (!enterForeground(IntervalPlayback(saved.plan, phase, position.index, position.remainingMs, schedule.paused))) return
                begin(saved.plan, schedule, saved.startedAt, clock)
            }
        }
    }

    private fun enterForeground(opening: IntervalPlayback): Boolean {
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Interval timer", NotificationManager.IMPORTANCE_LOW))
        return try {
            val fgType = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            ServiceCompat.startForeground(this, NOTIFICATION, notification(opening), fgType)
            true
        } catch (exception: RuntimeException) {
            Log.w(TAG, "Could not start foreground timer", exception)
            false
        }
    }

    private fun begin(plan: IntervalPlan, schedule: IntervalTimer, startedAt: Long, clock: Long) {
        timer = schedule
        workout = plan
        startAt = startedAt
        if (!schedule.paused) holdWakeLock()
        speech = CoachSpeech(this)
        scope.launch { graph.settings.settings.collect { haptics = it.hapticsEnabled } }
        scope.launch { CoachStore(this@IntervalService).preferences.collect { prefs = it } }
        tick(clock)
        scope.launch {
            while (timer != null) {
                delay(125)
                tick(SystemClock.elapsedRealtime())
            }
        }
    }

    private fun tick(clock: Long) {
        val schedule = timer ?: return
        val plan = workout ?: return
        val position = schedule.advance(clock)
        val phase = schedule.phases.getOrNull(position.index)
        if (phase == null) {
            timer = null
            ended = true
            finishedMs = position.workedMs
            releaseWakeLock()
            tones.beep(last = true)
            save()
            return
        }
        val next = IntervalPlayback(plan, phase, position.index, position.remainingMs, schedule.paused)
        checkpoint(schedule, position.index, clock)
        val previous = snapshot
        if (previous?.phaseIndex != next.phaseIndex || !started) {
            started = true
            lastBeep = -1
            if (haptics) coachVibrate(this)
            if (!schedule.paused) announcePhase(phase.kind)
        }
        if (!schedule.paused && next.secondsLeft in 1..3 && next.secondsLeft != lastBeep) {
            tones.beep()
            lastBeep = next.secondsLeft
        }
        snapshot = next
        IntervalPlaybackControl.publish(next)
        if (previous == null || previous.phaseIndex != next.phaseIndex || previous.secondsLeft != next.secondsLeft || previous.paused != next.paused) {
            notifications.notify(NOTIFICATION, notification(next))
        }
    }

    private fun announcePhase(phase: PhaseKind) {
        speech?.say(prefs) { words ->
            words.text(
                when (phase) {
                    PhaseKind.WARMUP -> R.string.coach_say_warm_up
                    PhaseKind.WORK -> R.string.coach_say_work
                    PhaseKind.REST -> R.string.coach_say_rest
                    PhaseKind.COOLDOWN -> R.string.coach_say_cool_down
                },
            )
        }
    }

    private fun save() {
        val plan = workout ?: return
        if (isSaving) return
        isSaving = true
        show(IntervalPlayback(plan, null))
        scope.launch {
            try {
                val id = graph.db.withTransaction {
                    graph.sessions.save(
                        Session(
                            typeId = type, startAt = startAt, epochDay = 0,
                            durationSec = (finishedMs / 1000).toInt().coerceAtLeast(1),
                            notes = "${plan.name} ×${plan.rounds}", source = "interval",
                        ),
                        emptyList(),
                    )
                }
                LiveSessionStore.clearInterval(this@IntervalService)
                show(IntervalPlayback(plan, null, savedId = id))
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf()
            } catch (exception: Exception) {
                if (exception is CancellationException) throw exception
                Log.e(TAG, "Could not save interval session", exception)
                show(IntervalPlayback(plan, null, error = appString(R.string.coach_couldnt_save)))
            } finally {
                isSaving = false
            }
        }
    }

    private fun show(next: IntervalPlayback) {
        snapshot = next
        IntervalPlaybackControl.publish(next)
        notifications.notify(NOTIFICATION, notification(next))
    }

    private fun holdWakeLock() {
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager::class.java)?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Stryde:interval")
                ?.apply { setReferenceCounted(false) }
        }
        val maxRemaining = timer?.phases?.sumOf { it.millis } ?: return
        if (wakeLock?.isHeld == false) wakeLock?.acquire(maxRemaining + 60_000L)
    }

    private fun releaseWakeLock() {
        if (wakeLock?.isHeld == true) wakeLock?.release()
    }

    /** Every few seconds, and at once on a phase change or pause, so a kill loses almost nothing. */
    private fun checkpoint(schedule: IntervalTimer, index: Int, clock: Long, now: Boolean = false) {
        val plan = workout ?: return
        if (!now && index == checkpointedPhase && schedule.paused == checkpointedPaused && clock - lastCheckpointAt < 5_000L) return
        LiveSessionStore.saveInterval(
            this,
            IntervalCheckpoint(plan, type, startAt, System.currentTimeMillis(), schedule.state(clock), prefs.language.name, prefs.duck, haptics),
            now,
        )
        checkpointedPhase = index
        checkpointedPaused = schedule.paused
        lastCheckpointAt = clock
    }

    /** Swiped away from recents: the timer keeps going, but save its state now in case the OEM kills us. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        timer?.let { checkpoint(it, checkpointedPhase, SystemClock.elapsedRealtime(), now = true) }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        // Killed mid-workout (not ended or skipped to the end): keep a fresh checkpoint for the restart.
        timer?.let { checkpoint(it, checkpointedPhase, SystemClock.elapsedRealtime(), now = true) }
        scope.cancel()
        releaseWakeLock()
        if (started) tones.close()
        speech?.close()
        if (snapshot?.savedId == null && workout != null) IntervalPlaybackControl.publish(null)
        super.onDestroy()
    }

    private fun notification(state: IntervalPlayback): Notification {
        val phase = state.phase
        val label = when (phase?.kind) {
            PhaseKind.WARMUP -> appString(R.string.intv_warm_up)
            PhaseKind.WORK -> appString(R.string.coach_work_round, phase.round, state.plan.rounds)
            PhaseKind.REST -> appString(R.string.coach_rest_round, phase.round, state.plan.rounds)
            PhaseKind.COOLDOWN -> appString(R.string.intv_cool_down)
            null -> if (state.savedId != null) appString(R.string.intv_workout_saved) else state.error ?: appString(R.string.coach_saving_workout)
        }
        val detail = if (phase == null) label else "${trackingClock(state.secondsLeft * 1000)} · $label" +
            if (state.paused) appString(R.string.coach_paused_suffix) else ""
        val open = PendingIntent.getActivity(
            this, 320,
            Intent(Intent.ACTION_VIEW, INTERVAL_URI.toUri(), this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_log_activity)
            .setContentTitle(state.plan.name)
            .setContentText(detail)
            .setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(state.savedId == null)
            .setAutoCancel(state.savedId != null)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                if (phase != null) {
                    addAction(0, if (state.paused) appString(R.string.action_resume) else appString(R.string.action_pause), control(TOGGLE, 321))
                    addAction(0, appString(R.string.action_skip), control(SKIP, 322))
                }
                if (state.error != null) addAction(0, appString(R.string.intv_retry_save), control(RETRY, 323))
            }
            .build()
    }

    private fun control(action: String, request: Int) = PendingIntent.getService(
        this, request, Intent(this, IntervalService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        internal const val START = "com.dailyactive.intervals.START"
        internal const val TOGGLE = "com.dailyactive.intervals.TOGGLE"
        internal const val SKIP = "com.dailyactive.intervals.SKIP"
        internal const val END = "com.dailyactive.intervals.END"
        internal const val RETRY = "com.dailyactive.intervals.RETRY"
        internal const val RESUME = "com.dailyactive.intervals.RESUME"
        private const val TAG = "IntervalService"
        private const val CHANNEL = "interval_training"
        private const val NOTIFICATION = 320
    }
}

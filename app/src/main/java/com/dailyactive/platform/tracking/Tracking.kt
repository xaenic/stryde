package com.dailyactive.platform.tracking

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.dailyactive.domain.PaceTarget
import com.dailyactive.domain.TrackStats
import com.dailyactive.domain.distanceUnit
import com.dailyactive.domain.fromMeters
import com.dailyactive.DailyActiveApp
import com.dailyactive.platform.background.LiveSessionStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.roundToInt

data class LiveTrack(
    val typeId: String,
    val name: String,
    val stats: TrackStats = TrackStats(),
    val paused: Boolean = false,
    val autoPause: Boolean = true,
    val accuracy: Double? = null,
    val locating: Boolean = true,
    val saving: Boolean = false,
    val error: String? = null,
    val position: com.dailyactive.domain.RouteCoordinate? = null,
    val trailId: Long? = null,
    val targetPace: PaceTarget? = null,
    /** How the last minute or so of movement looks from GPS speed, for the "switch type?" offer. */
    val motion: com.dailyactive.domain.MotionKind? = null,
)

internal const val TRACK_URI = "dailyactive://tracking"
internal const val TRACK_LOG_URI = "dailyactive://tracking/log"
internal const val TRACK_DISCARD_URI = "dailyactive://tracking/discard"

object Tracking {
    private val current = MutableStateFlow<LiveTrack?>(null)
    val live = current.asStateFlow()
    private val completion = MutableStateFlow<Long?>(null)
    val completed = completion.asStateFlow()
    private val startupError = MutableStateFlow<String?>(null)
    val error = startupError.asStateFlow()

    internal fun update(track: LiveTrack?) { current.value = track }
    internal fun finished(id: Long) {
        lastFinished.value = id
        completion.value = id
    }
    private val lastFinished = MutableStateFlow<Long?>(null)

    /** The session the last recording saved, so its edit screen can still offer to discard it. */
    val justFinished = lastFinished.asStateFlow()

    fun forgetFinished(id: Long) { lastFinished.compareAndSet(id, null) }
    internal fun reportError(message: String?) { startupError.value = message }

    fun consumeCompletion(context: Context, id: Long) {
        if (completion.compareAndSet(id, null)) TrackNotifications.dismissFinished(context)
    }

    fun start(
        context: Context, typeId: String, name: String, autoPause: Boolean, miles: Boolean,
        trailId: Long? = null, target: PaceTarget? = null,
    ) {
        reportError(null)
        val intent = Intent(context, TrackingService::class.java)
            .setAction(TrackingService.START)
            .putExtra(TrackingService.TYPE, typeId)
            .putExtra(TrackingService.NAME, name)
            .putExtra(TrackingService.AUTO_PAUSE_ENABLED, autoPause)
            .putExtra(TrackingService.MILES, miles)
            .apply { trailId?.let { putExtra(TrackingService.TRAIL, it) } }
            .putExtra(TrackingService.TARGET_PACE, target?.seconds ?: 0)
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (_: SecurityException) {
            reportError(appString(R.string.trk_allow_precise))
        } catch (_: IllegalStateException) {
            reportError(appString(R.string.trk_open_to_start))
        }
    }

    /**
     * Resumes a recording saved before Android killed Stryde. Called while Stryde is in the
     * foreground, so a plain startService is allowed and the service promotes itself.
     */
    fun resumeSaved(context: Context) {
        if (current.value != null) return
        try {
            context.startService(Intent(context, TrackingService::class.java).setAction(TrackingService.RESUME))
        } catch (_: IllegalStateException) {
            // Started from the background after all: the notification still offers to resume.
        } catch (_: SecurityException) {
        }
    }

    private val discardPrompt = MutableStateFlow(false)

    /** True while the "Discard this recording?" sheet should show (asked from a button or the notification). */
    val discardAsked = discardPrompt.asStateFlow()
    fun askDiscard(value: Boolean = true) { discardPrompt.value = value }

    /**
     * Throws away the recording in progress: nothing is saved, so it earns no badges and doesn't
     * count toward streaks or goals. Safe when the service already died: the checkpoint and staged
     * points it left behind are cleared all the same.
     */
    fun discard(context: Context) {
        discardPrompt.value = false
        val app = context.applicationContext
        try {
            app.startService(Intent(app, TrackingService::class.java).setAction(TrackingService.DISCARD))
        } catch (_: RuntimeException) {
            // Not allowed to start it from here (background limits): clean up without the service.
            LiveSessionStore.clearTrack(app)
            com.dailyactive.safety.SafetyCheckIn.disarm(app)
            update(null)
            graph(app).scope.launch { discardStored(app) }
        }
    }

    /** Removes everything a recording leaves on disk before it's saved. */
    internal suspend fun discardStored(context: Context) {
        LiveSessionStore.clearTrack(context)
        graph(context).db.tracks().clearStaged()
        graph(context).db.pins().clearStaged()
        TrackNotifications.dismissInterrupted(context)
    }

    private fun graph(context: Context) = (context.applicationContext as DailyActiveApp).graph

    private val keptTypes = MutableStateFlow<Set<String>>(emptySet())

    /** Types the user said "no" to switching to during this recording, so the offer doesn't come back. */
    val declinedTypes = keptTypes.asStateFlow()
    fun declineType(typeId: String) { keptTypes.value = keptTypes.value + typeId }
    internal fun resetDeclined() { keptTypes.value = emptySet() }

    /** Records the rest of this session, and saves all of it, as [typeId] (from the motion offer). */
    fun changeType(context: Context, typeId: String, name: String) {
        if (current.value == null) return
        context.startService(
            Intent(context, TrackingService::class.java).setAction(TrackingService.CHANGE_TYPE)
                .putExtra(TrackingService.TYPE, typeId).putExtra(TrackingService.NAME, name),
        )
    }

    fun togglePause(context: Context) = command(context, TrackingService.TOGGLE)
    fun toggleAutoPause(context: Context) = command(context, TrackingService.AUTO_PAUSE)
    fun stop(context: Context) = command(context, TrackingService.STOP)

    private fun command(context: Context, action: String) {
        if (current.value != null) context.startService(Intent(context, TrackingService::class.java).setAction(action))
    }
}

internal fun trackingClock(ms: Long): String {
    val seconds = ms / 1000
    return String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
}

internal fun trackingPace(speed: Double, miles: Boolean): String {
    if (speed <= 0) return "—"
    val seconds = (1 / fromMeters(speed, miles)).roundToInt()
    return String.format(Locale.ROOT, "%d:%02d /%s", seconds / 60, seconds % 60, distanceUnit(miles))
}

internal fun trackingRate(speed: Double, miles: Boolean, rides: Boolean): String {
    if (!rides) return trackingPace(speed, miles)
    return String.format(Locale.getDefault(), "%.1f %s/h", fromMeters(speed * 3600, miles), distanceUnit(miles))
}

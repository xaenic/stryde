package com.dailyactive.platform.tracking

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import com.dailyactive.MainActivity
import com.dailyactive.R
import com.dailyactive.domain.formatDistance

internal object TrackNotifications {
    const val ONGOING_ID = 301
    private const val FINISHED_ID = 302
    private const val INTERRUPTED_ID = 303
    private const val CHANNEL = "gps_tracking"

    fun createChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, appString(R.string.track_gps_tracking), NotificationManager.IMPORTANCE_LOW),
        )
    }

    fun ongoing(context: Context, track: LiveTrack, miles: Boolean): Notification {
        val stats = track.stats
        val state = when {
            track.saving -> appString(R.string.track_saving)
            track.paused -> appString(R.string.intv_paused)
            stats.autoPaused -> appString(R.string.trk_auto_paused)
            track.locating -> appString(R.string.trk_looking_for_gps)
            else -> appString(R.string.trk_tracking)
        }
        val summary = "${trackingClock(stats.elapsedMs)} · ${formatDistance(stats.meters, miles)} · " +
            trackingRate(stats.averageSpeed, miles, track.typeId in setOf("motorcycle", "cycling"))
        return builder(context)
            .setContentTitle("${track.name} · $state")
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText(track.error ?: summary))
            .setContentIntent(open(context, TRACK_URI, 310))
            .setOngoing(true)
            .apply {
                if (!track.saving) {
                    val action = if (track.paused || stats.autoPaused) appString(R.string.action_resume) else appString(R.string.action_pause)
                    addAction(0, action, control(context, TrackingService.TOGGLE, 311))
                    addAction(0, appString(R.string.action_stop), control(context, TrackingService.STOP, 312))
                    // Opens Stryde to confirm: a stray tap in the shade must never lose a recording.
                    addAction(0, appString(R.string.trk_discard), open(context, TRACK_DISCARD_URI, 315))
                }
            }
            .build()
    }

    fun showFinished(context: Context, id: Long, name: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        val notification = builder(context)
            .setContentTitle(appString(R.string.trk_saved, name))
            .setContentText(appString(R.string.trk_saved_body))
            .setContentIntent(open(context, "$TRACK_LOG_URI/$id", 313))
            .setAutoCancel(true)
            .build()
        manager.notify(FINISHED_ID, notification)
    }

    fun dismissFinished(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(FINISHED_ID)
    }

    /** Android stopped the recording and won't let it restart unseen: opening Stryde resumes it. */
    fun showInterrupted(context: Context, name: String) {
        createChannel(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        val body = appString(R.string.bg_interrupted_body, name)
        val notification = builder(context)
            .setContentTitle(appString(R.string.bg_interrupted_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open(context, TRACK_URI, 314))
            .setAutoCancel(true)
            .build()
        manager.notify(INTERRUPTED_ID, notification)
    }

    fun dismissInterrupted(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(INTERRUPTED_ID)
    }

    private fun builder(context: Context) = NotificationCompat.Builder(context, CHANNEL)
        .setSmallIcon(R.drawable.ic_log_activity)
        .setOnlyAlertOnce(true)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)

    private fun control(context: Context, action: String, code: Int) = PendingIntent.getService(
        context, code, Intent(context, TrackingService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun open(context: Context, uri: String, code: Int) = PendingIntent.getActivity(
        context, code, Intent(Intent.ACTION_VIEW, uri.toUri(), context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

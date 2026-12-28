package com.dailyactive.safety

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dailyactive.DailyActiveApp
import com.dailyactive.R
import com.dailyactive.domain.checkInAlertAt
import com.dailyactive.domain.checkInDelay
import com.dailyactive.domain.shouldCheckIn
import com.dailyactive.platform.background.LiveSessionStore
import com.dailyactive.platform.canNotify
import com.dailyactive.platform.tracking.Tracking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

private const val WORK = "safety-check-in"
private const val CHANNEL = "safety-check-in"
private const val NOTIFICATION_ID = 41

/**
 * "Back by" for one recording: [CHECK_IN_GRACE_MINUTES][com.dailyactive.domain.CHECK_IN_GRACE_MINUTES]
 * after that time, if the recording is still going (or was cut off and never finished), Stryde
 * posts one high-priority "Are you OK?" notification. It never messages anyone by itself.
 */
object SafetyCheckIn {
    /** Arms the check-in for a recording starting now, or clears any old one when [backBy] is null. */
    fun arm(context: Context, backBy: LocalTime?) {
        val app = context.applicationContext
        if (backBy == null) { disarm(app); return }
        val now = System.currentTimeMillis()
        val alertAt = checkInAlertAt(now, backBy, ZoneId.systemDefault())
        launch(app) {
            SafetyStore(app).saveCheckIn(alertAt)
            try {
                val request = OneTimeWorkRequestBuilder<SafetyCheckInWorker>()
                    .setInitialDelay(checkInDelay(now, alertAt), TimeUnit.MILLISECONDS)
                    .build()
                WorkManager.getInstance(app).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, request)
            } catch (e: IllegalStateException) {
                Log.w("Stryde", "Safety check-in not scheduled", e)
            }
        }
    }

    /** The recording ended (saved or discarded): no check-in, and no stale "Are you OK?" left showing. */
    fun disarm(context: Context) {
        val app = context.applicationContext
        CheckInNotifications.dismiss(app)
        try {
            WorkManager.getInstance(app).cancelUniqueWork(WORK)
        } catch (_: IllegalStateException) {
        }
        launch(app) { SafetyStore(app).saveCheckIn(0) }
    }

    /** Posts the notification if it's time and the recording is still unfinished. */
    suspend fun check(context: Context) {
        val store = SafetyStore(context)
        val alertAt = store.checkInAt.first()
        val recording = Tracking.live.value != null || LiveSessionStore.loadTrack(context) != null
        if (!shouldCheckIn(System.currentTimeMillis(), alertAt, recording)) {
            if (!recording) store.saveCheckIn(0)
            return
        }
        store.saveCheckIn(0)
        if (canNotify(context)) CheckInNotifications.post(context)
    }

    // One at a time and in call order, so a quick finish-then-start can't clear the new check-in.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val serial = kotlinx.coroutines.Dispatchers.Default.limitedParallelism(1)

    private fun launch(app: Context, block: suspend () -> Unit) {
        (app as DailyActiveApp).graph.scope.launch(serial) { block() }
    }
}

class SafetyCheckInWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        SafetyCheckIn.check(applicationContext)
        return Result.success()
    }
}

internal object CheckInNotifications {
    private fun channel(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.safety_channel), NotificationManager.IMPORTANCE_HIGH)
                .apply { description = context.getString(R.string.safety_channel_body) },
        )
    }

    @SuppressLint("MissingPermission")
    fun post(context: Context) {
        channel(context)
        val open = PendingIntent.getActivity(
            context, 410,
            Intent(context, SafetyShareActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_log_activity)
            .setContentTitle(context.getString(R.string.safety_check_in_title))
            .setContentText(context.getString(R.string.safety_check_in_body))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(R.string.safety_check_in_body)))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission revoked between checking and posting.
        }
    }

    fun dismiss(context: Context) = NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
}

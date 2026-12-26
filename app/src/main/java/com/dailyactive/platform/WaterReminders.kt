package com.dailyactive.platform

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dailyactive.DailyActiveApp
import com.dailyactive.R
import com.dailyactive.data.HydrationSettings
import com.dailyactive.domain.activeDays
import com.dailyactive.domain.activeMinutesByDay
import com.dailyactive.domain.formatWater
import com.dailyactive.domain.nextWaterReminder
import com.dailyactive.domain.shouldRemindWater
import com.dailyactive.domain.waterGoalMl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

private const val WORK_NAME = "water-reminder"
private const val CHANNEL = "water-reminder"
private const val NOTIFICATION_ID = 41
private const val ACTION_ADD = "com.dailyactive.action.ADD_WATER"

/**
 * Water reminders: a one-shot WorkManager job at the next slot inside waking hours, which posts only
 * when you're behind pace and then schedules the following slot. WorkManager keeps it across reboots.
 */
object WaterReminders {
    private val lock = Mutex()

    private data class Schedule(val enabled: Boolean, val start: Int, val end: Int, val interval: Int)

    private fun HydrationSettings.schedule() = Schedule(remindersEnabled, startMinute, endMinute, intervalMinutes)

    fun install(app: DailyActiveApp) {
        app.graph.scope.launch {
            var initial = true
            app.graph.hydration.settings.map { it.schedule() }.distinctUntilChanged().collect { s ->
                // Nothing to cancel on a cold start with reminders off: a stale job sees "off" and stops.
                if (!(initial && !s.enabled)) schedule(app, if (initial) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE)
                initial = false
            }
        }
    }

    suspend fun schedule(context: Context, policy: ExistingWorkPolicy) = lock.withLock {
        val graph = (context.applicationContext as DailyActiveApp).graph
        val s = graph.hydration.settings.first()
        withContext(Dispatchers.IO) {
            val work = WorkManager.getInstance(context)
            if (!s.remindersEnabled) {
                work.cancelUniqueWork(WORK_NAME).result.get()
                NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
            } else {
                val now = ZonedDateTime.now()
                val next = nextWaterReminder(now, s.startMinute, s.endMinute, s.intervalMinutes)
                val request = OneTimeWorkRequestBuilder<WaterReminderWorker>()
                    .setInitialDelay(Duration.between(now, next).toMillis().coerceAtLeast(0), TimeUnit.MILLISECONDS)
                    .build()
                work.enqueueUniqueWork(WORK_NAME, policy, request).result.get()
            }
        }
    }

    /** Today's total and goal, as the Home card computes them. */
    suspend fun todayStatus(context: Context): Pair<Int, Int> {
        val graph = (context.applicationContext as DailyActiveApp).graph
        val today = LocalDate.now()
        val settings = graph.settings.settings.first()
        val hydration = graph.hydration.settings.first()
        val types = graph.types.all.first().associateBy { it.id }
        val sessions = graph.sessions.all.first().map { it.session }
        val active = today in activeDays(activeMinutesByDay(sessions, types), settings.activeDayMinutes)
        val weight = graph.weights.all.first().maxByOrNull { it.at }?.kg
        val goal = waterGoalMl(weight, hydration.goalOverrideMl, active, hydration.activeExtraMl)
        return graph.hydration.totalOn(today.toEpochDay()) to goal
    }

    fun createChannel(context: Context) {
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Water reminders", NotificationManager.IMPORTANCE_DEFAULT))
    }

    @SuppressLint("MissingPermission")
    fun post(context: Context, drank: Int, goal: Int, glassMl: Int) {
        if (!canNotify(context)) return
        createChannel(context)
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, NOTIFICATION_ID, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val add = PendingIntent.getBroadcast(
            context, NOTIFICATION_ID,
            Intent(context, WaterQuickAddReceiver::class.java).setAction(ACTION_ADD),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val body = appString(R.string.water_reminder_body, formatWater(drank), formatWater(goal))
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_log_activity)
            .setContentTitle(appString(R.string.water_reminder_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .addAction(0, "+${formatWater(glassMl)}", add)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Notifications can be revoked between the check and posting.
        }
    }
}

class WaterReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val graph = (applicationContext as DailyActiveApp).graph
        val s = graph.hydration.settings.first()
        if (s.remindersEnabled) {
            val (drank, goal) = WaterReminders.todayStatus(applicationContext)
            val now = ZonedDateTime.now()
            if (shouldRemindWater(drank, goal, now.hour * 60 + now.minute, s.startMinute, s.endMinute)) {
                WaterReminders.post(applicationContext, drank, goal, s.glassMl)
            }
            WaterReminders.schedule(applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
        }
        Result.success()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        Result.retry()
    }
}

/** The notification's "+250 ml" button: logs a glass without opening the app. */
class WaterQuickAddReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_ADD) return
        val app = context.applicationContext as DailyActiveApp
        val pending = goAsync()
        app.graph.scope.launch {
            try {
                app.graph.hydration.add(app.graph.hydration.settings.first().glassMl)
                NotificationManagerCompat.from(app).cancel(NOTIFICATION_ID)
            } finally {
                pending.finish()
            }
        }
    }
}

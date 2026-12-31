package com.dailyactive.platform

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.dailyactive.DailyActiveApp
import com.dailyactive.R
import com.dailyactive.data.AppSettings
import com.dailyactive.domain.activeDays
import com.dailyactive.domain.activeMinutesByDay
import com.dailyactive.domain.nextReminder
import com.dailyactive.domain.nextSmartReminder
import com.dailyactive.domain.smartReminderTime
import com.dailyactive.domain.nextWeeklyReminder
import com.dailyactive.domain.weeklySummary
import com.dailyactive.domain.WeeklySummary
import com.dailyactive.domain.formatDistance
import com.dailyactive.ui.i18n.appPlural
import com.dailyactive.domain.streakAtRisk
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val KIND = "kind"
private const val DAY = "day"
private const val MINUTE = "minute"

enum class ReminderKind(val channel: String, @androidx.annotation.StringRes val labelRes: Int, val notificationId: Int) {
    Daily("daily-reminder", R.string.rem_daily_reminder, 1),
    Streak("streak-reminder", R.string.rem_streak_at_risk, 2),
    Weekly("weekly-summary", R.string.rem_weekly_summary, 3);

    /** Read on each use so it follows the app language. */
    val label: String get() = appString(labelRes)

    fun minute(settings: AppSettings): Int? = when (this) {
        Daily -> settings.dailyReminderMinute.takeIf { settings.dailyReminderEnabled }
        Streak -> settings.streakReminderMinute.takeIf { settings.streakReminderEnabled }
        Weekly -> settings.weeklySummaryMinute.takeIf { settings.weeklySummaryEnabled }
    }

    /** The next time this kind fires: every day, or only on Sunday for the weekly summary. */
    fun next(now: ZonedDateTime, minute: Int): ZonedDateTime =
        if (this == Weekly) nextWeeklyReminder(now, minute) else nextReminder(now, minute)
}

fun canNotify(context: Context): Boolean =
    (Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        NotificationManagerCompat.from(context).areNotificationsEnabled()

object Reminders {
    private val scheduleLock = Mutex()

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(ReminderKind.entries.map {
            NotificationChannel(it.channel, it.label, NotificationManager.IMPORTANCE_DEFAULT)
        })
    }

    suspend fun schedule(context: Context, kind: ReminderKind, minute: Int?, policy: ExistingWorkPolicy) {
        scheduleLock.withLock {
            val graph = (context.applicationContext as DailyActiveApp).graph
            val settings = graph.settings.settings.first()
            if (kind.minute(settings) != minute) return
            val smart = kind == ReminderKind.Daily && settings.smartDailyReminder
            withContext(Dispatchers.IO) {
                val work = WorkManager.getInstance(context)
                if (minute == null) {
                    work.cancelUniqueWork(kind.channel).result.get()
                    context.getSystemService(NotificationManager::class.java).cancel(kind.notificationId)
                } else {
                    val now = ZonedDateTime.now()
                    val target = if (smart) {
                        val types = graph.types.all.first().associateBy { it.id }
                        val sessions = graph.sessions.all.first().map { it.session }
                        nextSmartReminder(now, minute) { day -> smartReminderTime(sessions, types, day, now.zone)?.reminderMinute }
                    } else {
                        kind.next(now, minute)
                    }
                    val request = OneTimeWorkRequestBuilder<ReminderWorker>()
                        .setInitialDelay(Duration.between(now, target).toMillis(), TimeUnit.MILLISECONDS)
                        .setInputData(workDataOf(KIND to kind.name, DAY to target.toLocalDate().toEpochDay(), MINUTE to minute))
                        .build()
                    work.enqueueUniqueWork(kind.channel, policy, request).result.get()
                }
            }
        }
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        deliverAndReschedule()
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        Result.retry()
    }

    private suspend fun deliverAndReschedule(): Result {
        val kind = ReminderKind.entries.firstOrNull { it.name == inputData.getString(KIND) } ?: return Result.failure()
        val graph = (applicationContext as DailyActiveApp).graph
        val settings = graph.settings.settings.first()
        val minute = kind.minute(settings) ?: return Result.success()
        if (minute != inputData.getInt(MINUTE, -1)) return Result.success()

        val today = ZonedDateTime.now().toLocalDate()
        if (today.toEpochDay() == inputData.getLong(DAY, Long.MIN_VALUE) && canNotify(applicationContext)) {
            when (kind) {
                ReminderKind.Daily -> {
                    // Smart timing only nudges on days you haven't moved yet.
                    val skip = settings.smartDailyReminder && run {
                        val types = graph.types.all.first().associateBy { it.id }
                        val sessions = graph.sessions.all.first().map { it.session }
                        today in activeDays(activeMinutesByDay(sessions, types), settings.activeDayMinutes)
                    }
                    if (!skip) post(kind, appString(R.string.rem_daily_title), appString(R.string.rem_daily_body))
                }
                ReminderKind.Streak -> {
                    val types = graph.types.all.first().associateBy { it.id }
                    val sessions = graph.sessions.all.first().map { it.session }
                    val active = activeDays(activeMinutesByDay(sessions, types), settings.activeDayMinutes)
                    val streak = streakAtRisk(active, today)
                    if (streak > 0 && ZonedDateTime.now().toLocalDate() == today &&
                        kind.minute(graph.settings.settings.first()) == minute
                    ) {
                        post(kind, appString(R.string.rem_streak_at_risk), appString(R.string.rem_streak_body, streak))
                    }
                }
                ReminderKind.Weekly -> {
                    val types = graph.types.all.first().associateBy { it.id }
                    val sessions = graph.sessions.all.first().map { it.session }
                    val summary = weeklySummary(
                        sessions, types, today, settings.activeDayMinutes, settings.weeklyGoalDays, settings.weeklyGoalMinutes,
                    )
                    val topName = summary.topTypeId?.let { id -> types[id]?.name }
                    post(kind, weeklyTitle(summary), weeklyBody(summary, settings.useMiles, topName))
                }
            }
        }

        Reminders.schedule(applicationContext, kind, minute, ExistingWorkPolicy.APPEND_OR_REPLACE)
        return Result.success()
    }

    private fun openAppIntent(): android.app.PendingIntent = android.app.PendingIntent.getActivity(
        applicationContext,
        ReminderKind.Weekly.notificationId,
        Intent(applicationContext, com.dailyactive.MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun weeklyTitle(summary: WeeklySummary): String = when {
        summary.empty -> appString(R.string.rem_weekly_title_empty)
        summary.goalMet -> appString(R.string.rem_weekly_title_goal)
        else -> appString(R.string.rem_weekly_title)
    }

    private fun weeklyBody(summary: WeeklySummary, miles: Boolean, topName: String?): String {
        if (summary.empty) return appString(R.string.rem_weekly_body_empty)
        val parts = buildList {
            add(appString(R.string.rem_weekly_days, summary.activeDays, summary.goalDays))
            add(appString(R.string.rem_weekly_minutes, summary.activeMinutes))
            add(appPlural(R.plurals.rem_weekly_sessions, summary.sessions, summary.sessions))
            if (summary.distanceM > 0) add(formatDistance(summary.distanceM, miles))
        }
        val lines = buildList {
            add(parts.joinToString(" · "))
            val delta = summary.minutesDelta
            add(when {
                summary.previousActiveMinutes == 0 && summary.activeMinutes > 0 -> appString(R.string.rem_weekly_first)
                delta > 0 -> appString(R.string.rem_weekly_more, delta)
                delta < 0 -> appString(R.string.rem_weekly_less, -delta)
                else -> appString(R.string.rem_weekly_same)
            })
            if (topName != null) add(appString(R.string.rem_weekly_top, topName))
        }
        return lines.joinToString("\n")
    }

    @SuppressLint("MissingPermission")
    private fun post(kind: ReminderKind, title: String, body: String) {
        val notification = NotificationCompat.Builder(applicationContext, kind.channel)
            .setSmallIcon(R.drawable.ic_log_activity)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(if (kind == ReminderKind.Weekly) openAppIntent() else logPendingIntent(applicationContext))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        try {
            NotificationManagerCompat.from(applicationContext).notify(kind.notificationId, notification)
        } catch (_: SecurityException) {
            // The permission can be revoked between checking it and posting.
        }
    }
}

/** WorkManager persists the chain across reboots. Rebase it when the local clock changes. */
class ReminderClockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as DailyActiveApp
        val pending = goAsync()
        app.graph.scope.launch {
            try {
                val settings = app.graph.settings.settings.first()
                ReminderKind.entries.forEach { Reminders.schedule(app, it, it.minute(settings), ExistingWorkPolicy.REPLACE) }
                refreshPlatform(app)
            } finally {
                pending.finish()
            }
        }
    }
}

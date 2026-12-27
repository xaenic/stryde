package com.dailyactive.platform.background

import android.annotation.SuppressLint
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dailyactive.BuildConfig
import com.dailyactive.DailyActiveApp
import com.dailyactive.R
import com.dailyactive.coach.IntervalPlaybackControl
import com.dailyactive.coach.IntervalService
import com.dailyactive.domain.IntervalResumePlan
import com.dailyactive.domain.planIntervalResume
import com.dailyactive.domain.shouldNotifyUpdate
import com.dailyactive.platform.canNotify
import com.dailyactive.platform.tracking.TrackNotifications
import com.dailyactive.platform.tracking.Tracking
import com.dailyactive.ui.i18n.appString
import com.dailyactive.update.Updater
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

private val Context.backgroundStore by preferencesDataStore("background")

/** Settings → Background state. New keys default to "never asked" / "nothing notified". */
object BackgroundPrefs {
    private val batteryAsked = booleanPreferencesKey("battery_asked")
    private val updateNotified = intPreferencesKey("update_notified_code")

    fun batteryAsked(context: Context): Flow<Boolean> = context.backgroundStore.data.map { it[batteryAsked] ?: false }

    suspend fun markBatteryAsked(context: Context) {
        context.backgroundStore.edit { it[batteryAsked] = true }
    }

    suspend fun lastUpdateNotified(context: Context): Int = context.backgroundStore.data.first()[updateNotified] ?: 0

    suspend fun markUpdateNotified(context: Context, code: Int) {
        context.backgroundStore.edit { it[updateNotified] = code }
    }
}

const val UPDATE_WORK = "stryde-update-check"

/**
 * Called once from DailyActiveApp.onCreate. Health Connect (3 h), garage alerts (12 h), water
 * reminders and step resets schedule themselves as unique WorkManager jobs with KEEP; this adds the
 * update check and the opt-in watch link. WorkManager reschedules all of them after a reboot.
 */
fun installBackground(app: DailyActiveApp) {
    scheduleUpdateCheck(app)
    app.graph.scope.launch {
        app.graph.zepp.prefs.map { it.runsInBackground }.distinctUntilChanged().collect { on ->
            WatchLinkService.sync(app, on)
        }
    }
}

fun scheduleUpdateCheck(context: Context) {
    try {
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(12, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build(),
            )
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(UPDATE_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
    } catch (e: IllegalStateException) {
        // WorkManager isn't initialised (tests without androidx.startup): the in-app check still runs.
        Log.w("Stryde", "Update check not scheduled", e)
    }
}

/** Looks for a new release in the background and says so once per version. Never downloads. */
class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Updater.check(applicationContext)
        val release = (Updater.state.value as? Updater.State.Available)?.release ?: return Result.success()
        val last = BackgroundPrefs.lastUpdateNotified(applicationContext)
        if (shouldNotifyUpdate(release.versionCode, BuildConfig.VERSION_CODE, last) && post(release.versionName)) {
            BackgroundPrefs.markUpdateNotified(applicationContext, release.versionCode)
        }
        return Result.success()
    }

    @SuppressLint("MissingPermission")
    private fun post(versionName: String): Boolean {
        val context = applicationContext
        if (!canNotify(context)) return false
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(UPDATE_CHANNEL, appString(R.string.bg_update_channel), NotificationManager.IMPORTANCE_LOW))
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
            PendingIntent.getActivity(context, 340, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val notification = NotificationCompat.Builder(context, UPDATE_CHANNEL)
            .setSmallIcon(R.drawable.ic_log_activity)
            .setContentTitle(appString(R.string.bg_update_title, versionName))
            .setContentText(appString(R.string.bg_update_body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(340, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    private companion object {
        const val UPDATE_CHANNEL = "app-updates"
    }
}

/** Resumes a recording or timer that Android killed, once Stryde is in front again. */
object LiveSessionRestore {
    fun onAppOpened(activity: Activity) {
        if (LiveSessionStore.loadTrack(activity) != null) Tracking.resumeSaved(activity)
        if (LiveSessionStore.loadInterval(activity) != null) IntervalPlaybackControl.resumeSaved(activity)
    }
}

/**
 * After a reboot or an app update: starts the watch link if it's on, and deals with a recording
 * that was cut off. Android doesn't allow a location service to start from here, so a GPS
 * recording waits for the user to tap the notification; the interval timer can resume directly.
 */
class BackgroundBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val app = context.applicationContext as? DailyActiveApp ?: return
        val result = goAsync()
        app.graph.scope.launch {
            try {
                WatchLinkService.sync(app, app.graph.zepp.prefs.first().runsInBackground)
                LiveSessionStore.loadTrack(app)?.let { TrackNotifications.showInterrupted(app, it.name) }
                LiveSessionStore.loadInterval(app)?.let { saved ->
                    if (planIntervalResume(saved, System.currentTimeMillis()) == IntervalResumePlan.Discard) {
                        LiveSessionStore.clearInterval(app)
                    } else {
                        // Only plans that call startForeground reach the service, as Android requires.
                        runCatching {
                            ContextCompat.startForegroundService(app, Intent(app, IntervalService::class.java).setAction(IntervalService.RESUME))
                        }.onFailure { Log.w("Stryde", "Interval timer not resumed after boot", it) }
                    }
                }
            } finally {
                result.finish()
            }
        }
    }
}

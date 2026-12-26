package com.dailyactive.garage

import com.dailyactive.ui.i18n.appPlural
import androidx.compose.ui.res.pluralStringResource
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.net.toUri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dailyactive.DailyActiveApp
import com.dailyactive.MainActivity
import com.dailyactive.R
import com.dailyactive.platform.canNotify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

const val GARAGE_URI = "dailyactive://garage"
private const val CHANNEL = "garage-maintenance"
private const val WORK = "garage-alerts"
private const val NOTIFICATION_ID = 40

private val Context.garageStore by preferencesDataStore("garage")

/** Alerts already notified, so each one is sent once (defaults to none for existing users). */
private val NOTIFIED = stringSetPreferencesKey("notified_alerts")

/** Channel and a twice-daily check for service and gear alerts. Called once from Application.onCreate. */
fun installGarage(app: DailyActiveApp) {
    app.getSystemService(NotificationManager::class.java)
        .createNotificationChannel(NotificationChannel(CHANNEL, "Garage maintenance", NotificationManager.IMPORTANCE_DEFAULT))
    app.graph.scope.launch {
        try {
            val request = PeriodicWorkRequestBuilder<GarageAlertWorker>(12, TimeUnit.HOURS).build()
            WorkManager.getInstance(app).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
        } catch (e: IllegalStateException) {
            // WorkManager isn't initialised (tests without androidx.startup): alerts still show in the app.
            Log.w("Stryde", "Garage alerts not scheduled", e)
        }
    }
}

object GarageAlerts {
    /**
     * Posts one notification summarising alerts not notified before. Alerts that are no longer
     * due are forgotten, so they can notify again next time they come round.
     */
    suspend fun check(context: Context) {
        val graph = (context.applicationContext as DailyActiveApp).graph
        val alerts = graph.garage.snapshot().first().alerts
        val keys = alerts.map { it.key }.toSet()
        val notified = context.garageStore.data.map { it[NOTIFIED].orEmpty() }.first()
        val fresh = alerts.filter { it.key !in notified }
        if (fresh.isNotEmpty() && canNotify(context)) post(context, fresh)
        if (fresh.isNotEmpty() || !keys.containsAll(notified)) {
            context.garageStore.edit { it[NOTIFIED] = (notified intersect keys) + fresh.map { a -> a.key } }
        }
    }

    @SuppressLint("MissingPermission")
    private fun post(context: Context, alerts: List<GarageAlert>) {
        val first = alerts.first()
        val title = if (alerts.size == 1) first.title else appPlural(R.plurals.garage_alerts_count, alerts.size, alerts.size)
        val body = alerts.joinToString("\n") { "${it.title} · ${it.body}" }
        val open = PendingIntent.getActivity(
            context, 400,
            Intent(Intent.ACTION_VIEW, GARAGE_URI.toUri(), context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_log_activity)
            .setContentTitle(title)
            .setContentText(if (alerts.size == 1) first.body else alerts.joinToString(", ") { it.title })
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(open)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (_: SecurityException) {
            // Permission revoked between checking and posting.
        }
    }
}

class GarageAlertWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        GarageAlerts.check(applicationContext)
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Result.retry()
    }
}

package com.dailyactive.platform.background

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.dailyactive.DailyActiveApp
import com.dailyactive.R
import com.dailyactive.ui.i18n.appString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps Stryde's process alive so the Zepp loopback bridge (zepp/LocalBridge) can answer the watch
 * while Stryde is closed. The bridge itself is started by ZeppBridge.install whenever it's switched
 * on; this service only holds a quiet foreground notification, and stops itself once the user
 * turns either switch off.
 */
class WatchLinkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val graph = (application as DailyActiveApp).graph
        if (intent?.action == ACTION_TURN_OFF) {
            graph.scope.launch { graph.zepp.setKeepRunning(false) }
            stop()
            return START_NOT_STICKY
        }
        if (!enterForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!watching) {
            watching = true
            scope.launch {
                graph.zepp.prefs.map { it.runsInBackground }.distinctUntilChanged().collect { on -> if (!on) stop() }
            }
        }
        return START_STICKY
    }

    private fun enterForeground(): Boolean {
        createChannel(this)
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 330, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val off = PendingIntent.getService(
            this, 331, Intent(this, WatchLinkService::class.java).setAction(ACTION_TURN_OFF),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_log_activity)
            .setContentTitle(appString(R.string.bg_watch_notif_title))
            .setContentText(appString(R.string.bg_watch_notif_body))
            .setContentIntent(open)
            .addAction(0, appString(R.string.bg_watch_turn_off), off)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setSilent(true)
            .setOngoing(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED)
            .build()
        return try {
            val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            ServiceCompat.startForeground(this, NOTIFICATION, notification, type)
            true
        } catch (e: RuntimeException) {
            Log.w("Stryde", "Watch link couldn't start in the foreground", e)
            false
        }
    }

    private fun stop() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "watch-link"
        private const val NOTIFICATION = 330
        private const val ACTION_TURN_OFF = "com.dailyactive.watchlink.OFF"

        fun createChannel(context: Context) {
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, appString(R.string.bg_watch_channel), NotificationManager.IMPORTANCE_MIN).apply {
                    setShowBadge(false)
                },
            )
        }

        /** Starts or stops the service to match the switches. Safe to call from anywhere. */
        fun sync(context: Context, on: Boolean) {
            val intent = Intent(context, WatchLinkService::class.java)
            if (!on) {
                context.stopService(intent)
                return
            }
            try {
                ContextCompat.startForegroundService(context, intent)
            } catch (e: IllegalStateException) {
                // Android 12+ refuses from the background (e.g. a WorkManager wake-up); the next
                // launch, boot or update starts it.
                Log.i("Stryde", "Watch link not started from the background", e)
            } catch (e: SecurityException) {
                Log.w("Stryde", "Watch link not allowed to start", e)
            }
        }
    }
}

package com.dailyactive.wear.workout

import android.Manifest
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
import androidx.wear.ongoing.OngoingActivity
import androidx.wear.ongoing.Status
import com.dailyactive.wear.MainActivity
import com.dailyactive.wear.R

/**
 * Keeps the process alive during a workout and shows it as an Ongoing Activity (the watch face
 * icon that leads back). Only started when a foreground type is allowed: Android 14+ refuses a
 * health or location service without the matching permission, and a timer-only workout survives
 * without one because its state is persisted.
 */
class WorkoutService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val name = intent?.getStringExtra(EXTRA_NAME) ?: getString(R.string.workout)
        val types = foregroundTypes(this)
        if (!canRun(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.workout_channel), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_flame)
            .setContentTitle(name)
            .setContentText(getString(R.string.workout_running))
            .setContentIntent(open)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        OngoingActivity.Builder(this, NOTIFICATION_ID, builder)
            .setStaticIcon(R.drawable.ic_flame)
            .setTouchIntent(open)
            .setStatus(Status.Builder().addTemplate(name).build())
            .build()
            .apply(this)
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, builder.build(), types)
        } catch (e: Exception) {
            Log.w("StrydeWear", "Couldn't start the workout service", e)
            stopSelf()
        }
        return START_STICKY
    }

    companion object {
        private const val CHANNEL = "workout"
        private const val NOTIFICATION_ID = 7
        private const val EXTRA_NAME = "name"

        /** Before Android 14 a foreground service needs no type permission, so it always runs. */
        fun canRun(context: Context) = Build.VERSION.SDK_INT < 34 || foregroundTypes(context) != 0

        fun foregroundTypes(context: Context): Int {
            var types = 0
            if (Build.VERSION.SDK_INT >= 34 &&
                (context.granted(heartRatePermission) || context.granted(Manifest.permission.ACTIVITY_RECOGNITION))
            ) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_HEALTH
            }
            if (context.granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
                types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            }
            return types
        }

        fun start(context: Context, workout: ActiveWorkout) {
            if (!canRun(context)) return
            runCatching {
                context.startForegroundService(Intent(context, WorkoutService::class.java).putExtra(EXTRA_NAME, workout.typeName))
            }.onFailure { Log.w("StrydeWear", "Workout service not started", it) }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WorkoutService::class.java))
        }
    }
}

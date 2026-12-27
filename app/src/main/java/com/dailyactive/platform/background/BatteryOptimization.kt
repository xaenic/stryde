package com.dailyactive.platform.background

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import androidx.core.net.toUri
import com.dailyactive.domain.OemBattery

/** Android's battery optimisation for Stryde, and the shortcuts to change it. */
object BatteryOptimization {
    fun isIgnoring(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) ?: true

    fun oem(): OemBattery? = OemBattery.of(Build.MANUFACTURER, Build.BRAND)

    /**
     * The system "Let Stryde run in the background?" dialog. Some phones ship without it, so fall
     * back to the optimisation list, then to Stryde's own app page.
     */
    @SuppressLint("BatteryLife") // Stryde records workouts with the screen off: an accepted use case.
    fun request(context: Context) {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())
        if (launch(context, direct)) return
        if (launch(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) return
        openAppSettings(context)
    }

    /** Stryde's App info page, where OEM autostart and background switches usually live. */
    fun openAppSettings(context: Context) {
        launch(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
    }

    private fun launch(context: Context, intent: Intent): Boolean = try {
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        Log.i("Stryde", "No activity for ${intent.action}", e)
        false
    } catch (e: SecurityException) {
        Log.i("Stryde", "Not allowed to open ${intent.action}", e)
        false
    }
}

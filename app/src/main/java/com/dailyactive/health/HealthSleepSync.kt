package com.dailyactive.health

import android.content.Context
import android.util.Log
import com.dailyactive.DailyActiveApp
import com.dailyactive.domain.SLEEP_IMPORT_DAYS
import com.dailyactive.domain.canImportSleep
import com.dailyactive.ui.recovery.HealthConnectSleepSource
import com.dailyactive.ui.recovery.READ_SLEEP
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * The periodic worker's sleep pass: nights written by a watch app arrive without opening the sleep
 * screen. Returns how many were new, or null when it couldn't or wasn't allowed to read.
 */
suspend fun importSleepInBackground(context: Context): Int? {
    val app = context.applicationContext as? DailyActiveApp ?: return null
    val client = HealthConnect.client(app) ?: return null
    return try {
        val granted = client.permissionController.getGrantedPermissions()
        if (!canImportSleep(granted, READ_SLEEP, HealthConnect.READ_BACKGROUND, background = true)) return null
        val since = Instant.now().minus(SLEEP_IMPORT_DAYS, ChronoUnit.DAYS).toEpochMilli()
        app.graph.sleep.import(HealthConnectSleepSource(client), since)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        // Revoked, rate-limited or uninstalled: the next run tries again.
        Log.w("StrydeHealth", "Background sleep import failed", e)
        null
    }
}

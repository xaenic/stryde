package com.dailyactive.ui.recovery

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.content.Context
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.dailyactive.data.ImportedSleep
import com.dailyactive.data.SleepSource
import com.dailyactive.health.HcAvailability
import com.dailyactive.health.HealthConnect
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.temporal.ChronoUnit

val READ_SLEEP: String = HealthPermission.getReadPermission(SleepSessionRecord::class)

/** Sleep sessions from Health Connect (Zepp, Samsung Health, Fitbit and others write them there). */
class HealthConnectSleepSource(private val client: HealthConnectClient) : SleepSource {
    override suspend fun read(sinceMillis: Long): List<ImportedSleep> {
        val out = mutableListOf<ImportedSleep>()
        var token: String? = null
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    SleepSessionRecord::class,
                    TimeRangeFilter.between(Instant.ofEpochMilli(sinceMillis), Instant.now()),
                    pageToken = token,
                ),
            )
            response.records.mapTo(out) { ImportedSleep(it.metadata.id, it.startTime.toEpochMilli(), it.endTime.toEpochMilli()) }
            token = response.pageToken
        } while (token != null && out.size < 2_000)
        return out
    }
}

/** Imports the last 30 nights. Returns how many were new, or null when it couldn't read. */
suspend fun importHealthSleep(context: Context): Int? {
    val client = HealthConnect.client(context) ?: return null
    return try {
        if (READ_SLEEP !in client.permissionController.getGrantedPermissions()) return null
        // Keep new nights coming in the background too (the worker checks its own permission).
        com.dailyactive.health.schedulePeriodicSync(context)
        val since = Instant.now().minus(com.dailyactive.domain.SLEEP_IMPORT_DAYS, ChronoUnit.DAYS).toEpochMilli()
        (context.applicationContext as com.dailyactive.DailyActiveApp).graph.sleep.import(HealthConnectSleepSource(client), since)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        // Health Connect can be uninstalled, rate-limited or revoked at any moment: manual logging still works.
        Log.w("Stryde", "Couldn't read sleep from Health Connect", e)
        null
    }
}

private enum class HcSleepState { Hidden, NeedsPermission, Connected }

/**
 * On the sleep screen: reads Health Connect sleep when allowed, or offers to connect it. Shows
 * nothing on phones without Health Connect.
 */
@Composable
fun HealthSleepCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var state by remember { mutableStateOf(HcSleepState.Hidden) }
    var refresh by remember { mutableIntStateOf(0) }
    var imported by remember { mutableStateOf<Int?>(null) }
    val launcher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract(HealthConnect.PROVIDER)) {
        refresh++
    }
    LaunchedEffect(refresh) {
        if (HealthConnect.availability(context) != HcAvailability.Available) {
            state = HcSleepState.Hidden
            return@LaunchedEffect
        }
        val granted = READ_SLEEP in HealthConnect.granted(context)
        state = if (granted) HcSleepState.Connected else HcSleepState.NeedsPermission
        if (granted) imported = importHealthSleep(context)
    }
    if (state == HcSleepState.Hidden) return
    DACard(modifier.fillMaxWidth(), padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Favorite, null, tint = DA.sunrise, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.rec_health_connect_eyebrow), style = Eyebrow)
                Text(
                    when {
                        state == HcSleepState.NeedsPermission -> stringResource(R.string.rec_hc_sleep_intro)
                        imported == null -> stringResource(R.string.rec_hc_sleep_reading)
                        imported == 0 -> stringResource(R.string.rec_hc_sleep_current)
                        else -> pluralStringResource(R.plurals.rec_hc_nights_added, imported ?: 0, imported ?: 0)
                    },
                    style = MaterialTheme.typography.bodySmall, color = DA.text2,
                )
            }
        }
        if (state == HcSleepState.NeedsPermission) {
            Spacer(Modifier.height(10.dp))
            Button(
                { launcher.launch(setOf(READ_SLEEP)) },
                colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
            ) { Text(stringResource(R.string.rec_read_sleep)) }
        }
    }
}

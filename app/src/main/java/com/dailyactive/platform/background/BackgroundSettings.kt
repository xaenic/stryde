package com.dailyactive.platform.background

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.coach.IntervalPlaybackControl
import com.dailyactive.domain.OemBattery
import com.dailyactive.domain.shouldAskBatteryOnStart
import com.dailyactive.platform.tracking.Tracking
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.settings.Group
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.wellness.rememberHaptics
import com.dailyactive.zepp.ZeppPrefs
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Settings → Background: battery optimisation, the phone maker's own switches, and the watch link. */
@Composable
fun BackgroundSettings(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var unrestricted by remember { mutableStateOf(BatteryOptimization.isIgnoring(context)) }
    LifecycleResumeEffect(context) {
        // Back from the system dialog or app settings: show what the user chose.
        unrestricted = BatteryOptimization.isIgnoring(context)
        onPauseOrDispose { }
    }
    val oem = remember { BatteryOptimization.oem() }
    val haptics = rememberHaptics()

    Group(stringResource(R.string.bg_title), modifier) {
        Text(stringResource(R.string.bg_intro), style = MaterialTheme.typography.bodySmall, color = DA.muted)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.bg_battery_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(if (unrestricted) R.string.bg_battery_on else R.string.bg_battery_off),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (unrestricted) DA.volt else DA.sunrise,
                    modifier = Modifier.pop(unrestricted),
                )
            }
            if (!unrestricted) {
                Spacer(Modifier.width(12.dp))
                FilledTonalButton({ haptics.tick(); BatteryOptimization.request(context) }) { Text(stringResource(R.string.bg_battery_allow)) }
            }
        }
        if (oem != null) {
            Spacer(Modifier.height(12.dp))
            OemTip(oem, Modifier.scaleUp("bg-oem")) { haptics.tick(); BatteryOptimization.openAppSettings(context) }
        }
        Spacer(Modifier.height(14.dp))
        WatchLinkSwitch()
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.bg_sync_body), style = MaterialTheme.typography.bodySmall, color = DA.muted)
    }
}

@Composable
private fun OemTip(oem: OemBattery, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    Column(
        modifier.fillMaxWidth().background(DA.surface2, RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(R.string.bg_oem_title, oem.brand), style = MaterialTheme.typography.labelLarge, color = DA.sky)
        Text(stringResource(oemTip(oem)), style = MaterialTheme.typography.bodySmall, color = DA.text2)
        TextButton(onOpen, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
            Text(stringResource(R.string.bg_open_app_settings), color = DA.volt)
        }
    }
}

private fun oemTip(oem: OemBattery) = when (oem) {
    OemBattery.XIAOMI -> R.string.bg_oem_xiaomi
    OemBattery.OPPO, OemBattery.REALME -> R.string.bg_oem_oppo
    OemBattery.ONEPLUS -> R.string.bg_oem_oneplus
    OemBattery.SAMSUNG -> R.string.bg_oem_samsung
    OemBattery.VIVO -> R.string.bg_oem_vivo
}

/** "Keep watch link running": shown here and under Settings → Watches. Needs the Zepp bridge on. */
@Composable
fun WatchLinkSwitch(modifier: Modifier = Modifier) {
    val bridge = appGraph().zepp
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val prefs by bridge.prefs.collectAsStateWithLifecycle(ZeppPrefs())
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.bg_watch_link), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(if (prefs.enabled) R.string.bg_watch_link_body else R.string.bg_watch_link_needs_bridge),
                style = MaterialTheme.typography.bodySmall, color = DA.muted,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            prefs.runsInBackground, { on -> haptics.toggle(on); scope.launch { bridge.setKeepRunning(on) } },
            enabled = prefs.enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = DA.volt, checkedThumbColor = DA.voltInk),
        )
    }
}

/**
 * Explains battery optimisation the first time a recording starts, while Android still restricts
 * Stryde. Shown once ever, whatever the answer; after that only Settings → Background asks.
 */
@Composable
fun BatteryPrompt() {
    val context = LocalContext.current
    var showing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val asked = BackgroundPrefs.batteryAsked(context).first()
        if (!shouldAskBatteryOnStart(asked, BatteryOptimization.isIgnoring(context))) return@LaunchedEffect
        val recording = kotlinx.coroutines.flow.combine(Tracking.live, IntervalPlaybackControl.state) { track, timer ->
            track != null || timer?.phase != null
        }
        recording.filter { it }.first()
        if (BatteryOptimization.isIgnoring(context)) return@LaunchedEffect
        // Saved as asked the moment it shows, so a rotation or crash can't bring it back.
        BackgroundPrefs.markBatteryAsked(context)
        showing = true
    }
    if (!showing) return
    val oem = remember { BatteryOptimization.oem() }
    AlertDialog(
        onDismissRequest = { showing = false },
        title = { Text(stringResource(R.string.bg_prompt_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.bg_prompt_body))
                if (oem != null) Text(stringResource(oemTip(oem)), style = MaterialTheme.typography.bodySmall, color = DA.muted)
            }
        },
        confirmButton = {
            TextButton({ showing = false; BatteryOptimization.request(context) }) { Text(stringResource(R.string.bg_prompt_allow), color = DA.volt) }
        },
        dismissButton = {
            Row {
                if (oem != null) TextButton({ showing = false; BatteryOptimization.openAppSettings(context) }) { Text(stringResource(R.string.bg_open_app_settings)) }
                TextButton({ showing = false }) { Text(stringResource(R.string.bg_prompt_later)) }
            }
        },
    )
}

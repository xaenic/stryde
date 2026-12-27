package com.dailyactive.zepp

import com.dailyactive.ui.i18n.appPlural
import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.domain.PairingCode
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.settings.Group
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.DAFonts
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.wellness.rememberHaptics
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

/** Settings → Watches: the Zepp OS bridge switch, its pairing code and the last sync. */
@Composable
fun WatchesSettings(modifier: Modifier = Modifier) {
    val bridge = appGraph().zepp
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val prefs by bridge.prefs.collectAsStateWithLifecycle(ZeppPrefs())
    val status by bridge.status.collectAsStateWithLifecycle()

    Group(stringResource(R.string.zepp_watches), modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.zepp_zepp_watch), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.zepp_watch_body), style = MaterialTheme.typography.bodySmall, color = DA.muted)
            }
            Spacer(Modifier.width(12.dp))
            Switch(
                prefs.enabled, { on -> haptics.toggle(on); scope.launch { bridge.setEnabled(on) } },
                colors = SwitchDefaults.colors(checkedTrackColor = DA.volt, checkedThumbColor = DA.voltInk),
            )
        }

        if (prefs.enabled) {
            Spacer(Modifier.height(14.dp))
            Column(
                Modifier.fillMaxWidth().scaleUp("zepp-code")
                    .background(DA.surface2, RoundedCornerShape(16.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.zepp_pairing_code), style = MaterialTheme.typography.labelSmall, color = DA.muted)
                Text(
                    if (prefs.code.isEmpty()) "…" else PairingCode.grouped(prefs.code),
                    style = TextStyle(fontFamily = DAFonts.display, fontWeight = FontWeight.Bold, fontSize = 34.sp, letterSpacing = 3.sp),
                    color = DA.volt,
                    modifier = Modifier.pop(prefs.code),
                )
                Text(statusLine(status), style = MaterialTheme.typography.bodySmall, color = if (status == BridgeStatus.PortBusy) DA.bad else DA.text2)
            }
            Spacer(Modifier.height(10.dp))
            Text(lastSyncLine(prefs), style = MaterialTheme.typography.bodyMedium, color = DA.text2)
            Spacer(Modifier.height(10.dp))
            Text(
                stringResource(R.string.zepp_step1) +
                    stringResource(R.string.zepp_step2) +
                    stringResource(R.string.zepp_step3),
                style = MaterialTheme.typography.bodySmall, color = DA.muted,
            )
            TextButton({ haptics.tick(); scope.launch { bridge.newCode() } }) { Text(stringResource(R.string.zepp_new_code), color = DA.volt) }
            Spacer(Modifier.height(6.dp))
            com.dailyactive.platform.background.WatchLinkSwitch(Modifier.scaleUp("zepp-keep"))
        }
    }
}

private fun statusLine(status: BridgeStatus) = when (status) {
    BridgeStatus.Listening -> appString(R.string.zepp_listening, LocalBridge.DEFAULT_PORT)
    BridgeStatus.PortBusy -> appString(R.string.zepp_port_in_use, LocalBridge.DEFAULT_PORT)
    BridgeStatus.Off -> appString(R.string.zepp_starting)
}

private fun lastSyncLine(prefs: ZeppPrefs): String {
    if (prefs.lastSyncAt <= 0) return appString(R.string.zepp_never_synced)
    val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(prefs.lastSyncAt))
    val imported = if (prefs.lastImported > 0) appPlural(R.plurals.zepp_last_import, prefs.lastImported, prefs.lastImported) else ""
    return appString(R.string.zepp_last_sync, time, imported)
}

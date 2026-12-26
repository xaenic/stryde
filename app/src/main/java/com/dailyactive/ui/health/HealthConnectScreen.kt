package com.dailyactive.ui.health

import com.dailyactive.ui.i18n.tr
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.domain.syncedAgo
import com.dailyactive.health.HcAvailability
import com.dailyactive.health.HcPermission
import com.dailyactive.health.HealthConnect
import com.dailyactive.health.HealthPrivacyActivity
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.StatTile
import com.dailyactive.ui.components.TileRow
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.settings.Group
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import com.dailyactive.ui.wellness.rememberHaptics

/** Settings → Health Connect: connect, see what syncs, choose sources and sharing, disconnect. */
@Composable
fun HealthConnectScreen(nav: Nav) {
    val context = LocalContext.current
    val vm = graphViewModel("health-connect") { HealthViewModel(it, context.applicationContext) }
    val ui by vm.state.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    val launcher = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract(HealthConnect.PROVIDER)) {
        haptics.toggle(it.isNotEmpty())
        vm.onPermissionsResult(it)
    }
    fun request(onlyMissing: Boolean) {
        val wanted = vm.requestedPermissions(onlyMissing)
        if (wanted.isEmpty()) return
        // Some phones have no permission screen to open (old Health Connect builds): fall back to its settings.
        try {
            launcher.launch(wanted)
        } catch (_: Exception) {
            HealthConnect.openSettings(context)
        }
    }
    var confirmDisconnect by remember { mutableStateOf(false) }

    LifecycleResumeEffect(vm) {
        vm.refresh()
        onPauseOrDispose { }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
            Text(stringResource(R.string.health_health_connect), style = MaterialTheme.typography.titleLarge)
        }
        LazyColumn(
            Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("intro") { Intro(Modifier.slideUp("hc-intro")) }
            if (!ui.loaded) return@LazyColumn

            if (!ui.available) {
                item("availability") { AvailabilityCard(ui.probe.availability, Modifier.scaleUp("hc-availability")) }
            } else if (!ui.prefs.connected) {
                item("what") { WhatSyncs(Modifier.scaleUp("hc-what")) }
                item("connect") {
                    ConnectCard(
                        deniedAll = ui.deniedAll,
                        onConnect = { haptics.press(); request(onlyMissing = false) },
                        onPrivacy = { context.startActivity(Intent(context, HealthPrivacyActivity::class.java)) },
                        onOpenHealthConnect = { HealthConnect.openSettings(context) },
                        modifier = Modifier.scaleUp("hc-connect"),
                    )
                }
            } else {
                item("status") { StatusCard(ui, onSync = { haptics.press(); vm.syncNow() }, Modifier.scaleUp("hc-status")) }
                item("permissions") {
                    PermissionsCard(
                        ui,
                        onAllowMissing = { request(onlyMissing = true) },
                        onOpenHealthConnect = { HealthConnect.openSettings(context) },
                        modifier = Modifier.scaleUp("hc-permissions"),
                    )
                }
                item("sharing") {
                    Group(stringResource(R.string.health_sharing), Modifier.scaleUp("hc-sharing")) {
                        val p = ui.prefs
                        ToggleRow(stringResource(R.string.health_write_sessions), stringResource(R.string.health_write_sessions_body), p.exportEnabled) { on ->
                            haptics.toggle(on); vm.update { it.copy(exportEnabled = on) }
                        }
                        ToggleRow(stringResource(R.string.health_include_distance), null, p.exportDistance, enabled = p.exportEnabled) { on ->
                            haptics.toggle(on); vm.update { it.copy(exportDistance = on) }
                        }
                        ToggleRow(stringResource(R.string.health_include_calories), null, p.exportCalories, enabled = p.exportEnabled) { on ->
                            haptics.toggle(on); vm.update { it.copy(exportCalories = on) }
                        }
                        ToggleRow(stringResource(R.string.health_steps_from_health_connect), stringResource(R.string.health_hc_steps_body), p.stepsEnabled) { on ->
                            haptics.toggle(on); vm.update { it.copy(stepsEnabled = on) }
                        }
                    }
                }
                item("sources") { SourcesCard(ui, vm::sourceName, vm::setSource, Modifier.scaleUp("hc-sources")) }
                item("disconnect") {
                    OutlinedButton(
                        { confirmDisconnect = true },
                        modifier = Modifier.fillMaxWidth().scaleUp("hc-disconnect"),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = DA.bad),
                    ) { Text(stringResource(R.string.health_disconnect)) }
                }
            }
        }
    }

    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text(stringResource(R.string.health_disconnect_title)) },
            text = {
                Text(
                    stringResource(R.string.health_disconnect_body),
                    color = DA.text2,
                )
            },
            confirmButton = {
                TextButton({ confirmDisconnect = false; haptics.toggle(false); vm.disconnect() }) { Text(stringResource(R.string.health_disconnect), color = DA.bad) }
            },
            dismissButton = { TextButton({ confirmDisconnect = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

@Composable
private fun Intro(modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Badge(Icons.Rounded.Watch, DA.sky, 52)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.health_intro_title), style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.health_intro_body),
                style = MaterialTheme.typography.bodyMedium, color = DA.text2,
            )
        }
    }
}

@Composable
private fun AvailabilityCard(availability: HcAvailability, modifier: Modifier) {
    val context = LocalContext.current
    val (title, body, action) = when (availability) {
        HcAvailability.NotInstalled -> Triple(
            stringResource(R.string.health_install_title),
            stringResource(R.string.health_install_body),
            stringResource(R.string.health_get_health_connect),
        )
        HcAvailability.NeedsUpdate -> Triple(
            stringResource(R.string.health_update_title),
            stringResource(R.string.health_update_body),
            stringResource(R.string.health_update_button),
        )
        else -> Triple(
            stringResource(R.string.health_unavailable_title),
            stringResource(R.string.health_unavailable_body),
            null,
        )
    }
    DACard(modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = DA.text2)
        if (action != null) {
            Spacer(Modifier.height(12.dp))
            Button(
                { HealthConnect.openPlayStore(context) },
                colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
            ) { Text(action) }
        }
    }
}

@Composable
private fun WhatSyncs(modifier: Modifier) {
    DACard(modifier.fillMaxWidth()) {
        Text(stringResource(R.string.health_reads_eyebrow), style = Eyebrow)
        Spacer(Modifier.height(6.dp))
        Bullet(stringResource(R.string.health_reads_workouts))
        Bullet(stringResource(R.string.health_reads_heart_rate))
        Bullet(stringResource(R.string.health_todays_steps))
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.health_writes_eyebrow), style = Eyebrow)
        Spacer(Modifier.height(6.dp))
        Bullet(stringResource(R.string.health_writes_sessions))
        Spacer(Modifier.height(12.dp))
        Text(
            stringResource(R.string.health_stays_on_phone),
            style = MaterialTheme.typography.bodySmall, color = DA.muted,
        )
    }
}

@Composable
private fun Bullet(text: String) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Box(Modifier.padding(top = 7.dp).size(6.dp).clip(CircleShape).background(DA.volt))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = DA.text)
    }
}

@Composable
private fun ConnectCard(
    deniedAll: Boolean,
    onConnect: () -> Unit,
    onPrivacy: () -> Unit,
    onOpenHealthConnect: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        if (deniedAll) {
            DACard(Modifier.fillMaxWidth().pop(deniedAll)) {
                Text(stringResource(R.string.health_nothing_allowed), style = MaterialTheme.typography.titleSmall, color = DA.sunrise)
                Text(
                    stringResource(R.string.health_refused_twice),
                    style = MaterialTheme.typography.bodyMedium, color = DA.text2,
                )
                TextButton(onOpenHealthConnect) { Text(stringResource(R.string.health_open_health_connect), color = DA.volt) }
            }
            Spacer(Modifier.height(12.dp))
        }
        Button(
            onConnect,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
        ) { Text(stringResource(R.string.health_connect_health_connect), style = MaterialTheme.typography.titleSmall) }
        TextButton(onPrivacy, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.health_how_data_used), color = DA.text2) }
    }
}

@Composable
private fun StatusCard(ui: HealthUi, onSync: () -> Unit, modifier: Modifier) {
    val p = ui.prefs
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DACard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.health_last_sync_eyebrow), style = Eyebrow)
                    Text(
                        tr(syncedAgo(p.lastSyncAt, System.currentTimeMillis())),
                        style = MaterialTheme.typography.headlineSmall,
                        color = if (p.lastError == null) DA.text else DA.sunrise,
                        modifier = Modifier.pop(p.lastSyncAt),
                    )
                    if (p.lastSyncAt > 0 && p.lastError == null) {
                        Text(
                            if (p.lastImported == 0) stringResource(R.string.health_nothing_new) else stringResource(R.string.health_new_or_updated, p.lastImported),
                            style = MaterialTheme.typography.labelMedium, color = DA.muted,
                        )
                    }
                }
                Button(
                    onSync, enabled = !ui.running,
                    colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                ) {
                    if (ui.running) CircularProgressIndicator(Modifier.size(18.dp), color = DA.voltInk, strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.Sync, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (ui.running) stringResource(R.string.health_syncing) else stringResource(R.string.health_sync_now))
                }
            }
            p.lastError?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = DA.sunrise)
            }
        }
        TileRow {
            StatTile("${ui.imported}", stringResource(R.string.health_workouts_imported), Modifier.weight(1f).pop(ui.imported), DA.sky)
            StatTile("${ui.exported}", stringResource(R.string.health_sessions_shared), Modifier.weight(1f).pop(ui.exported), DA.volt)
        }
    }
}

@Composable
private fun PermissionsCard(ui: HealthUi, onAllowMissing: () -> Unit, onOpenHealthConnect: () -> Unit, modifier: Modifier) {
    Group(stringResource(R.string.health_permissions), modifier) {
        if (!ui.canImport) {
            Text(
                stringResource(R.string.health_workouts_not_allowed),
                style = MaterialTheme.typography.bodyMedium, color = DA.sunrise,
            )
            Spacer(Modifier.height(8.dp))
        }
        val (reads, writes) = ui.probe.permissions.partition { !it.write }
        Text(stringResource(R.string.health_read_eyebrow), style = Eyebrow)
        reads.forEach { PermissionRow(it, it.id in ui.probe.granted) }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.health_write_eyebrow), style = Eyebrow)
        writes.forEach { PermissionRow(it, it.id in ui.probe.granted) }
        Spacer(Modifier.height(8.dp))
        if (ui.missing.isNotEmpty()) {
            Button(
                onAllowMissing, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = DA.surface3, contentColor = DA.text),
            ) { Text(stringResource(R.string.health_allow_the_rest)) }
        }
        TextButton(onOpenHealthConnect, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.health_manage_in_health_connect), color = DA.volt) }
    }
}

@Composable
private fun PermissionRow(permission: HcPermission, granted: Boolean) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null,
            tint = if (granted) DA.good else DA.muted, modifier = Modifier.size(20.dp).pop(granted),
        )
        Spacer(Modifier.width(10.dp))
        Text(permission.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), color = if (granted) DA.text else DA.text2)
        if (!granted) Text(if (permission.required) stringResource(R.string.health_needed) else stringResource(R.string.settings_off), style = MaterialTheme.typography.labelMedium, color = if (permission.required) DA.sunrise else DA.muted)
    }
}

@Composable
private fun SourcesCard(
    ui: HealthUi,
    nameOf: (String) -> String,
    onToggle: (String, Boolean) -> Unit,
    modifier: Modifier,
) {
    val haptics = rememberHaptics()
    Group(stringResource(R.string.health_sources), modifier) {
        // Sources the user switched off stay listed even with nothing imported, so they can be switched back on.
        val packages = (ui.sources.map { it.sourcePackage } + ui.prefs.disabledSources).distinct()
        if (packages.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Badge(Icons.Rounded.FavoriteBorder, DA.muted, 40)
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(R.string.health_sources_empty),
                    style = MaterialTheme.typography.bodyMedium, color = DA.text2,
                )
            }
        }
        packages.forEach { pkg ->
            val count = ui.sources.firstOrNull { it.sourcePackage == pkg }?.sessions ?: 0
            val on = pkg !in ui.prefs.disabledSources
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Badge(Icons.Rounded.Watch, if (on) DA.sky else DA.muted, 36)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(nameOf(pkg), style = MaterialTheme.typography.titleSmall)
                    Text(
                        if (on) "$count ${if (count == 1) "workout" else "workouts"}" else stringResource(R.string.health_source_paused),
                        style = MaterialTheme.typography.bodySmall, color = DA.muted,
                    )
                }
                Switch(
                    on, { haptics.toggle(it); onToggle(pkg, it) },
                    colors = SwitchDefaults.colors(checkedTrackColor = DA.volt, checkedThumbColor = DA.voltInk),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.health_sources_help),
            style = MaterialTheme.typography.bodySmall, color = DA.muted,
        )
    }
}

@Composable
private fun ToggleRow(title: String, body: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = if (enabled) DA.text else DA.muted)
            if (body != null) Text(body, style = MaterialTheme.typography.bodySmall, color = DA.muted)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked, onChange, enabled = enabled,
            colors = SwitchDefaults.colors(checkedTrackColor = DA.volt, checkedThumbColor = DA.voltInk),
            modifier = Modifier.pop(checked),
        )
    }
}

@Composable
internal fun Badge(icon: ImageVector, tint: Color, size: Int) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(tint.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size((size * 0.5f).dp))
    }
}

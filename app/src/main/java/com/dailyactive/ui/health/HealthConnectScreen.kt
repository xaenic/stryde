package com.dailyactive.ui.health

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
            IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text("Health Connect", style = MaterialTheme.typography.titleLarge)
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
                    Group("Sharing", Modifier.scaleUp("hc-sharing")) {
                        val p = ui.prefs
                        ToggleRow("Write Stryde sessions to Health Connect", "Manual and GPS sessions, so other apps see them", p.exportEnabled) { on ->
                            haptics.toggle(on); vm.update { it.copy(exportEnabled = on) }
                        }
                        ToggleRow("Include distance", null, p.exportDistance, enabled = p.exportEnabled) { on ->
                            haptics.toggle(on); vm.update { it.copy(exportDistance = on) }
                        }
                        ToggleRow("Include calories", null, p.exportCalories, enabled = p.exportEnabled) { on ->
                            haptics.toggle(on); vm.update { it.copy(exportCalories = on) }
                        }
                        ToggleRow("Steps from Health Connect", "Today's steps from your watch and phone, instead of the phone sensor", p.stepsEnabled) { on ->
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
                    ) { Text("Disconnect") }
                }
            }
        }
    }

    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text("Disconnect Health Connect?") },
            text = {
                Text(
                    "Stryde stops syncing and gives back its Health Connect permissions. Workouts already synced stay in Stryde, and what Stryde wrote stays in Health Connect.",
                    color = DA.text2,
                )
            },
            confirmButton = {
                TextButton({ confirmDisconnect = false; haptics.toggle(false); vm.disconnect() }) { Text("Disconnect", color = DA.bad) }
            },
            dismissButton = { TextButton({ confirmDisconnect = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Intro(modifier: Modifier) {
    Row(modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Badge(Icons.Rounded.Watch, DA.sky, 52)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("Your watch, in Stryde", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Health Connect is Android's shared place for health data. Workouts from Zepp (Amazfit), Samsung Health, Fit and other apps come into Stryde, and what you log here can go back out.",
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
            "Get Health Connect first",
            "Health Connect isn't installed on this phone. Install it from Google Play, then come back here to connect.",
            "Get Health Connect",
        )
        HcAvailability.NeedsUpdate -> Triple(
            "Health Connect needs an update",
            "The Health Connect on this phone is too old for Stryde. Update it from Google Play, then come back here.",
            "Update on Google Play",
        )
        else -> Triple(
            "Not available on this phone",
            "Health Connect needs Android 9 or newer, and isn't offered in work profiles or on some devices. Stryde keeps working without it.",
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
        Text("STRYDE READS", style = Eyebrow)
        Spacer(Modifier.height(6.dp))
        Bullet("Workouts, with their distance, active calories, climb and route")
        Bullet("Heart rate during workouts, and your resting heart rate")
        Bullet("Today's steps")
        Spacer(Modifier.height(12.dp))
        Text("STRYDE WRITES", style = Eyebrow)
        Spacer(Modifier.height(6.dp))
        Bullet("Sessions you log or track here, with distance and calories (you can turn these off)")
        Spacer(Modifier.height(12.dp))
        Text(
            "Everything stays on this phone. Stryde has no account and no server, and you choose each permission in the next step.",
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
                Text("Nothing was allowed", style = MaterialTheme.typography.titleSmall, color = DA.sunrise)
                Text(
                    "After two refusals Health Connect stops asking. Open Health Connect → App permissions → Stryde to allow it there.",
                    style = MaterialTheme.typography.bodyMedium, color = DA.text2,
                )
                TextButton(onOpenHealthConnect) { Text("Open Health Connect", color = DA.volt) }
            }
            Spacer(Modifier.height(12.dp))
        }
        Button(
            onConnect,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
        ) { Text("Connect Health Connect", style = MaterialTheme.typography.titleSmall) }
        TextButton(onPrivacy, modifier = Modifier.fillMaxWidth()) { Text("How Stryde uses health data", color = DA.text2) }
    }
}

@Composable
private fun StatusCard(ui: HealthUi, onSync: () -> Unit, modifier: Modifier) {
    val p = ui.prefs
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DACard(Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("LAST SYNC", style = Eyebrow)
                    Text(
                        syncedAgo(p.lastSyncAt, System.currentTimeMillis()),
                        style = MaterialTheme.typography.headlineSmall,
                        color = if (p.lastError == null) DA.text else DA.sunrise,
                        modifier = Modifier.pop(p.lastSyncAt),
                    )
                    if (p.lastSyncAt > 0 && p.lastError == null) {
                        Text(
                            if (p.lastImported == 0) "Nothing new" else "${p.lastImported} new or updated",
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
                    Text(if (ui.running) "Syncing" else "Sync now")
                }
            }
            p.lastError?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = DA.sunrise)
            }
        }
        TileRow {
            StatTile("${ui.imported}", "Workouts imported", Modifier.weight(1f).pop(ui.imported), DA.sky)
            StatTile("${ui.exported}", "Sessions shared", Modifier.weight(1f).pop(ui.exported), DA.volt)
        }
    }
}

@Composable
private fun PermissionsCard(ui: HealthUi, onAllowMissing: () -> Unit, onOpenHealthConnect: () -> Unit, modifier: Modifier) {
    Group("Permissions", modifier) {
        if (!ui.canImport) {
            Text(
                "Workouts aren't allowed, so nothing can be imported. Allow \"Exercise\" to bring in your watch's workouts.",
                style = MaterialTheme.typography.bodyMedium, color = DA.sunrise,
            )
            Spacer(Modifier.height(8.dp))
        }
        val (reads, writes) = ui.probe.permissions.partition { !it.write }
        Text("READ", style = Eyebrow)
        reads.forEach { PermissionRow(it, it.id in ui.probe.granted) }
        Spacer(Modifier.height(8.dp))
        Text("WRITE", style = Eyebrow)
        writes.forEach { PermissionRow(it, it.id in ui.probe.granted) }
        Spacer(Modifier.height(8.dp))
        if (ui.missing.isNotEmpty()) {
            Button(
                onAllowMissing, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = DA.surface3, contentColor = DA.text),
            ) { Text("Allow the rest") }
        }
        TextButton(onOpenHealthConnect, modifier = Modifier.fillMaxWidth()) { Text("Manage in Health Connect", color = DA.volt) }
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
        if (!granted) Text(if (permission.required) "Needed" else "Off", style = MaterialTheme.typography.labelMedium, color = if (permission.required) DA.sunrise else DA.muted)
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
    Group("Sources", modifier) {
        // Sources the user switched off stay listed even with nothing imported, so they can be switched back on.
        val packages = (ui.sources.map { it.sourcePackage } + ui.prefs.disabledSources).distinct()
        if (packages.isEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Badge(Icons.Rounded.FavoriteBorder, DA.muted, 40)
                Spacer(Modifier.width(12.dp))
                Text(
                    "No workouts yet. Once your watch's app shares workouts with Health Connect, they show up here after a sync.",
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
                        if (on) "$count ${if (count == 1) "workout" else "workouts"}" else "Paused · new workouts aren't imported",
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
            "Amazfit (Bip 6 and others): in Zepp, open Profile → Add accounts → Health Connect and turn sync on. Samsung Health and Fit have the same switch in their settings.",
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

package com.dailyactive.ui.settings

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.dailyactive.data.AppSettings
import com.dailyactive.platform.ReminderKind
import com.dailyactive.platform.canNotify
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

@Composable
fun RemindersSettings(settings: AppSettings) {
    val context = LocalContext.current
    val graph = appGraph()
    val scope = rememberCoroutineScope()
    var pending by rememberSaveable { mutableStateOf<ReminderKind?>(null) }
    var showRationale by rememberSaveable { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(canNotify(context)) }
    var denied by rememberSaveable { mutableStateOf(false) }

    LifecycleResumeEffect(context) {
        allowed = canNotify(context)
        onPauseOrDispose { }
    }

    fun setEnabled(kind: ReminderKind, enabled: Boolean) {
        scope.launch {
            graph.settings.update {
                when (kind) {
                    ReminderKind.Daily -> it.copy(dailyReminderEnabled = enabled)
                    ReminderKind.Streak -> it.copy(streakReminderEnabled = enabled)
                    ReminderKind.Weekly -> it.copy(weeklySummaryEnabled = enabled)
                }
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = canNotify(context)
        if (granted) pending?.let { setEnabled(it, true) }
        denied = !granted
        pending = null
    }

    fun notificationSettings() {
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }

    Group(stringResource(R.string.rec_reminders), Modifier.scaleUp("g-reminders")) {
        ReminderRow(ReminderKind.Daily, settings.dailyReminderEnabled, settings.dailyReminderMinute) { kind, on ->
            if (!on || allowed) setEnabled(kind, on)
            else {
                pending = kind
                showRationale = true
            }
        }
        ReminderRow(ReminderKind.Streak, settings.streakReminderEnabled, settings.streakReminderMinute) { kind, on ->
            if (!on || allowed) setEnabled(kind, on)
            else {
                pending = kind
                showRationale = true
            }
        }
        ReminderRow(ReminderKind.Weekly, settings.weeklySummaryEnabled, settings.weeklySummaryMinute, stringResource(R.string.rem_weekly_hint)) { kind, on ->
            if (!on || allowed) setEnabled(kind, on)
            else {
                pending = kind
                showRationale = true
            }
        }
        if (!allowed && (denied || settings.dailyReminderEnabled || settings.streakReminderEnabled || settings.weeklySummaryEnabled)) {
            TextButton(onClick = ::notificationSettings) { Text(stringResource(R.string.rec_open_notification_settings)) }
        }
    }

    if (showRationale) {
        AlertDialog(
            onDismissRequest = { showRationale = false; pending = null },
            title = { Text(stringResource(R.string.rec_allow_notifications)) },
            text = { Text(stringResource(R.string.rem_notifications_why)) },
            confirmButton = {
                TextButton(onClick = {
                    showRationale = false
                    if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else {
                        pending = null
                        notificationSettings()
                    }
                }) { Text(stringResource(R.string.action_continue)) }
            },
            dismissButton = {
                TextButton(onClick = { showRationale = false; pending = null }) { Text(stringResource(R.string.action_not_now)) }
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderRow(
    kind: ReminderKind,
    enabled: Boolean,
    minute: Int,
    hint: String? = null,
    onToggle: (ReminderKind, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val graph = appGraph()
    val scope = rememberCoroutineScope()
    val format24h = DateFormat.is24HourFormat(context)
    val time = LocalTime.of(minute / 60, minute % 60)
    val label = time.format(com.dailyactive.ui.i18n.localDate(if (format24h) "HH:mm" else "h:mm a"))
    var picking by rememberSaveable { mutableStateOf(false) }

    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(kind.labelRes), style = MaterialTheme.typography.titleSmall)
            if (hint != null) {
                Text(hint, style = MaterialTheme.typography.bodySmall, color = DA.muted)
            }
            TextButton(onClick = { picking = true }) { Text(label) }
        }
        Switch(
            checked = enabled,
            onCheckedChange = { onToggle(kind, it) },
            modifier = Modifier.pop(enabled),
            colors = com.dailyactive.ui.theme.daSwitchColors(),
        )
    }

    if (picking) {
        val picker = rememberTimePickerState(time.hour, time.minute, format24h)
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text(stringResource(kind.labelRes)) },
            text = { TimePicker(picker) },
            confirmButton = {
                TextButton(onClick = {
                    val selected = picker.hour * 60 + picker.minute
                    picking = false
                    scope.launch {
                        graph.settings.update {
                            when (kind) {
                                ReminderKind.Daily -> it.copy(dailyReminderMinute = selected)
                                ReminderKind.Streak -> it.copy(streakReminderMinute = selected)
                                ReminderKind.Weekly -> it.copy(weeklySummaryMinute = selected)
                            }
                        }
                    }
                }) { Text(stringResource(R.string.rem_save_time)) }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.action_cancel)) } },
        )
    }
}

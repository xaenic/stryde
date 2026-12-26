package com.dailyactive.ui.recovery

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.dailyactive.platform.canNotify
import com.dailyactive.ui.theme.DA
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** "07:30" or "7:30 AM", following the phone's 24-hour setting. */
@Composable
fun clockLabel(time: LocalTime): String {
    val h24 = DateFormat.is24HourFormat(LocalContext.current)
    return time.format(com.dailyactive.ui.i18n.localDate(if (h24) "HH:mm" else "h:mm a"))
}

/** The Material clock-face picker in a dialog, tinted with the palette. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickDialog(title: String, initial: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val h24 = DateFormat.is24HourFormat(LocalContext.current)
    val state = rememberTimePickerState(initial.hour, initial.minute, h24)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DA.surface,
        title = { Text(title) },
        text = {
            TimePicker(
                state,
                colors = TimePickerDefaults.colors(
                    clockDialColor = DA.surface2,
                    selectorColor = DA.volt,
                    timeSelectorSelectedContainerColor = DA.volt.copy(alpha = 0.2f),
                    timeSelectorSelectedContentColor = DA.volt,
                    periodSelectorSelectedContainerColor = DA.volt.copy(alpha = 0.2f),
                    periodSelectorSelectedContentColor = DA.volt,
                ),
            )
        },
        confirmButton = { TextButton({ onPick(LocalTime.of(state.hour, state.minute)) }) { Text(stringResource(R.string.rec_set_time), color = DA.volt) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel), color = DA.text2) } },
    )
}

/**
 * Asks for notification permission before turning something on. [request] runs [onAllowed] straight
 * away when notifications are allowed; otherwise it explains, asks, and runs it only if granted.
 */
class NotificationGate internal constructor(
    val allowed: Boolean,
    val denied: Boolean,
    private val ask: (() -> Unit) -> Unit,
    val openSettings: () -> Unit,
) {
    fun request(onAllowed: () -> Unit) = if (allowed) onAllowed() else ask(onAllowed)
}

@Composable
fun rememberNotificationGate(): NotificationGate {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(canNotify(context)) }
    var denied by rememberSaveable { mutableStateOf(false) }
    var rationale by remember { mutableStateOf<(() -> Unit)?>(null) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    LifecycleResumeEffect(context) {
        allowed = canNotify(context)
        onPauseOrDispose { }
    }
    fun openSettings() {
        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        allowed = canNotify(context)
        denied = !granted
        if (granted) pending?.invoke()
        pending = null
    }
    rationale?.let { action ->
        AlertDialog(
            onDismissRequest = { rationale = null },
            containerColor = DA.surface,
            title = { Text(stringResource(R.string.rec_allow_notifications)) },
            text = { Text(stringResource(R.string.rec_notifications_why)) },
            confirmButton = {
                TextButton({
                    rationale = null
                    if (Build.VERSION.SDK_INT >= 33 && !denied) {
                        pending = action
                        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else openSettings()
                }) { Text(stringResource(R.string.action_continue), color = DA.volt) }
            },
            dismissButton = { TextButton({ rationale = null }) { Text(stringResource(R.string.action_not_now), color = DA.text2) } },
        )
    }
    return NotificationGate(allowed, denied, { rationale = it }, ::openSettings)
}

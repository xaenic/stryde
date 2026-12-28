package com.dailyactive.ui.safety

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MedicalInformation
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.dailyactive.domain.CHECK_IN_GRACE_MINUTES
import com.dailyactive.domain.minuteOfDay
import com.dailyactive.domain.timeOfMinute
import com.dailyactive.platform.canNotify
import com.dailyactive.safety.SafetyShare
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.i18n.localDate
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import kotlinx.coroutines.launch
import java.time.LocalTime

/** "18:30" in the user's language, for a "Back by" minute of the day. */
fun backByLabel(minute: Int): String = localDate("HH:mm").format(timeOfMinute(minute))

/**
 * The live recording screen's quiet safety menu: share the position through any app, text the
 * safety contacts, or show the emergency card. Each share opens another app with the message
 * ready; the user sends it there.
 */
@Composable
fun SafetyMenuButton(colors: IconButtonColors) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val contacts by rememberSafetyStore().contacts.collectAsStateWithLifecycle(emptyList())
    var open by remember { mutableStateOf(false) }
    var opened by remember { mutableIntStateOf(0) }
    var emergency by rememberSaveable { mutableStateOf(false) }
    fun share(toContacts: Boolean) {
        open = false
        scope.launch {
            if (!SafetyShare.shareNow(context, toContacts)) {
                Toast.makeText(context, context.getString(R.string.safety_share_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }
    Box {
        IconButton({ open = true; opened++ }, Modifier.pop(opened, opened > 0), colors = colors) {
            Icon(Icons.Rounded.MoreVert, stringResource(R.string.safety_menu))
        }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.safety_share_location)) },
                leadingIcon = { Icon(Icons.Rounded.Share, null, tint = DA.volt) },
                onClick = { share(toContacts = false) },
            )
            if (contacts.isNotEmpty()) DropdownMenuItem(
                text = { Text(stringResource(R.string.safety_text_contacts)) },
                leadingIcon = { Icon(Icons.Rounded.Sms, null, tint = DA.sky) },
                onClick = { share(toContacts = true) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.safety_emergency)) },
                leadingIcon = { Icon(Icons.Rounded.MedicalInformation, null, tint = DA.sunrise) },
                onClick = { open = false; emergency = true },
            )
        }
    }
    if (emergency) EmergencyCard(onClose = { emergency = false })
}

/**
 * "Back by" on the start screen's Options. [minute] is minutes since midnight, or null when off.
 * With it set and notifications blocked, a quiet hint offers to allow them, since the check-in
 * is a notification.
 */
@Composable
fun BackByOption(minute: Int?, onChange: (Int?) -> Unit) {
    val context = LocalContext.current
    var picking by rememberSaveable { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(canNotify(context)) }
    LifecycleResumeEffect(context) {
        allowed = canNotify(context)
        onPauseOrDispose { }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = canNotify(context) }
    var asked by rememberSaveable { mutableStateOf(false) }
    fun allow() {
        if (Build.VERSION.SDK_INT >= 33 && !asked) {
            asked = true
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            // Asked once already (or older Android): only the system settings can turn them back on.
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
    DACard(Modifier.fillMaxWidth().scaleUp("track-back-by"), onClick = { picking = true }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.safety_back_by), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(R.string.safety_back_by_body, CHECK_IN_GRACE_MINUTES.toInt()),
                    style = MaterialTheme.typography.bodySmall, color = DA.text2,
                )
            }
            Text(
                minute?.let { backByLabel(it) } ?: stringResource(R.string.safety_back_by_off),
                Modifier.pop(minute ?: -1),
                style = MaterialTheme.typography.titleMedium, color = if (minute != null) DA.volt else DA.muted,
            )
        }
        if (minute != null) {
            if (!allowed) {
                Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.safety_notifications_off), Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall, color = DA.sunrise,
                    )
                    TextButton(::allow) { Text(stringResource(R.string.safety_allow_notifications), color = DA.volt) }
                }
            }
            TextButton({ onChange(null) }) { Text(stringResource(R.string.safety_back_by_clear), color = DA.text2) }
        }
    }
    if (picking) {
        val initial = minute?.let { timeOfMinute(it) } ?: LocalTime.now().plusHours(2).withMinute(0)
        val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton({ onChange(minuteOfDay(LocalTime.of(state.hour, state.minute))); picking = false }) {
                    Text(stringResource(R.string.action_ok))
                }
            },
            dismissButton = { TextButton({ picking = false }) { Text(stringResource(R.string.action_cancel)) } },
            text = { TimePicker(state) },
        )
    }
}

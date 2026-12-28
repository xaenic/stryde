package com.dailyactive.ui.safety

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import android.app.Activity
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.domain.CHECK_IN_GRACE_MINUTES
import com.dailyactive.domain.EmergencyInfo
import com.dailyactive.domain.MAX_SAFETY_CONTACTS
import com.dailyactive.domain.SafetyContact
import com.dailyactive.domain.addSafetyContact
import com.dailyactive.domain.normalizePhone
import com.dailyactive.safety.SafetyStore
import com.dailyactive.ui.components.CardTone
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.goals.BackTopBar
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.settings.Group
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.launch

@Composable
internal fun rememberSafetyStore(): SafetyStore {
    val context = LocalContext.current
    return remember(context) { SafetyStore(context) }
}

/** The Settings row that opens Safety, with how many contacts are set up. */
@Composable
fun SafetySettingsEntry(nav: Nav, modifier: Modifier = Modifier) {
    val store = rememberSafetyStore()
    val contacts by store.contacts.collectAsStateWithLifecycle(emptyList())
    DACard(modifier.fillMaxWidth(), onClick = { nav.to(Routes.Safety) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(DA.sky.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Shield, null, tint = DA.sky)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(stringResource(R.string.safety_title), style = MaterialTheme.typography.titleMedium)
                Text(
                    if (contacts.isEmpty()) stringResource(R.string.safety_entry_body)
                    else stringResource(R.string.safety_entry_contacts, contacts.size, MAX_SAFETY_CONTACTS),
                    style = MaterialTheme.typography.bodySmall, color = DA.muted,
                )
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = DA.muted)
        }
    }
}

/**
 * Picks one phone number. ActivityResultContracts.PickContact opens whole contacts, and reading
 * a number from one needs the contacts permission; asking the same picker for phone rows makes
 * Android grant access to just the picked row, so Stryde needs no permission at all.
 */
private class PickPhone : ActivityResultContract<Unit, Uri?>() {
    override fun createIntent(context: Context, input: Unit): Intent =
        Intent(Intent.ACTION_PICK).setType(ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? =
        intent.takeIf { resultCode == Activity.RESULT_OK }?.data
}

private fun readPicked(context: Context, uri: Uri): SafetyContact? = try {
    val columns = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
    context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst()) null
        else SafetyContact(cursor.getString(0).orEmpty(), cursor.getString(1).orEmpty())
    }
} catch (_: RuntimeException) {
    // SecurityException or a provider that doesn't know the columns: fall back to typing.
    null
}

@Composable
fun SafetyScreen(nav: Nav) {
    val context = LocalContext.current
    val store = rememberSafetyStore()
    val scope = rememberCoroutineScope()
    val contacts by store.contacts.collectAsStateWithLifecycle(emptyList())
    val emergency by store.emergency.collectAsStateWithLifecycle(null)
    var typing by rememberSaveable { mutableStateOf(false) }
    var pickFailed by rememberSaveable { mutableStateOf(false) }
    var preview by rememberSaveable { mutableStateOf(false) }

    fun add(contact: SafetyContact) = scope.launch { store.saveContacts(addSafetyContact(store.currentContacts(), contact)) }
    val picker = rememberLauncherForActivityResult(PickPhone()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val picked = readPicked(context, uri)
        if (picked != null && normalizePhone(picked.phone) != null) add(picked) else { pickFailed = true; typing = true }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackTopBar(stringResource(R.string.safety_title), onBack = { nav.back() })
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = BottomBarClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("privacy") {
                Row(Modifier.fillMaxWidth().slideUp("safety-privacy"), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.Lock, null, tint = DA.volt, modifier = Modifier.size(20.dp))
                    Text(stringResource(R.string.safety_privacy), style = MaterialTheme.typography.bodyMedium, color = DA.text2)
                }
            }
            item("contacts") {
                DACard(Modifier.fillMaxWidth().scaleUp("safety-contacts"), tone = CardTone.Hero) {
                    Text(stringResource(R.string.safety_contacts), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.safety_contacts_body, MAX_SAFETY_CONTACTS), style = MaterialTheme.typography.bodySmall, color = DA.text2)
                    Spacer(Modifier.height(12.dp))
                    if (contacts.isEmpty()) Text(stringResource(R.string.safety_contacts_empty), color = DA.muted)
                    contacts.forEach { contact ->
                        ContactRow(contact, Modifier.scaleUp("contact-${contact.phone}")) {
                            scope.launch { store.saveContacts(store.currentContacts().filterNot { it.phone == contact.phone }) }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (contacts.size >= MAX_SAFETY_CONTACTS) {
                        Text(stringResource(R.string.safety_contacts_full), style = MaterialTheme.typography.bodySmall, color = DA.muted)
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton({
                                try { picker.launch(Unit) } catch (_: ActivityNotFoundException) { pickFailed = true; typing = true }
                            }, Modifier.weight(1f)) { Text(stringResource(R.string.safety_add_from_contacts), maxLines = 1) }
                            TextButton({ pickFailed = false; typing = true }, Modifier.weight(1f)) {
                                Text(stringResource(R.string.safety_type_number), color = DA.volt, maxLines = 1)
                            }
                        }
                    }
                }
            }
            item("check-in") {
                Group(stringResource(R.string.safety_check_in), Modifier.scaleUp("safety-check-in")) {
                    Text(stringResource(R.string.safety_check_in_settings, CHECK_IN_GRACE_MINUTES.toInt()), style = MaterialTheme.typography.bodyMedium, color = DA.text2)
                }
            }
            item("emergency") {
                val info = emergency
                if (info != null) EmergencyGroup(info, { next -> scope.launch { store.saveEmergency(next) } }) { preview = true }
            }
        }
    }
    if (typing) TypeContactDialog(pickFailed, onDismiss = { typing = false }) { add(it); typing = false }
    if (preview) EmergencyCard(onClose = { preview = false })
}

@Composable
private fun ContactRow(contact: SafetyContact, modifier: Modifier, onRemove: () -> Unit) {
    Row(modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(contact.name, style = MaterialTheme.typography.titleSmall, maxLines = 1)
            Text(contact.phone, style = MaterialTheme.typography.bodySmall, color = DA.text2, maxLines = 1)
        }
        IconButton(onRemove) { Icon(Icons.Rounded.Close, stringResource(R.string.safety_remove_contact, contact.name), tint = DA.muted) }
    }
}

@Composable
private fun EmergencyGroup(stored: EmergencyInfo, save: (EmergencyInfo) -> Unit, onPreview: () -> Unit) {
    // Local copy while typing, so the DataStore round trip never moves the cursor.
    var info by remember { mutableStateOf(stored) }
    fun edit(next: EmergencyInfo) { info = next; save(next) }
    Group(stringResource(R.string.safety_emergency), Modifier.scaleUp("safety-emergency")) {
        Text(stringResource(R.string.safety_emergency_body), style = MaterialTheme.typography.bodySmall, color = DA.text2)
        Spacer(Modifier.height(12.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(info.name, { edit(info.copy(name = it.take(80))) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.safety_ice_name)) }, singleLine = true)
            OutlinedTextField(info.bloodType, { edit(info.copy(bloodType = it.take(12))) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.safety_ice_blood)) }, singleLine = true)
            OutlinedTextField(info.allergies, { edit(info.copy(allergies = it.take(300))) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.safety_ice_allergies)) })
            OutlinedTextField(info.notes, { edit(info.copy(notes = it.take(600))) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.safety_ice_notes)) }, minLines = 2)
        }
        TextButton(onPreview, Modifier.fillMaxWidth()) { Text(stringResource(R.string.safety_ice_preview), color = DA.volt) }
    }
}

@Composable
private fun TypeContactDialog(pickFailed: Boolean, onDismiss: () -> Unit, onAdd: (SafetyContact) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var tried by rememberSaveable { mutableStateOf(false) }
    val valid = normalizePhone(phone) != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.safety_type_number)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (pickFailed) Text(stringResource(R.string.safety_pick_failed), style = MaterialTheme.typography.bodySmall, color = DA.sunrise)
                OutlinedTextField(name, { name = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.safety_contact_name)) }, singleLine = true)
                OutlinedTextField(
                    phone, { phone = it.take(24) }, Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.safety_contact_phone)) }, singleLine = true,
                    isError = tried && !valid,
                    supportingText = if (tried && !valid) { { Text(stringResource(R.string.safety_contact_invalid)) } } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
            }
        },
        confirmButton = {
            TextButton({ tried = true; if (valid) onAdd(SafetyContact(name, phone)) }, Modifier.pop(tried && !valid)) {
                Text(stringResource(R.string.safety_add))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

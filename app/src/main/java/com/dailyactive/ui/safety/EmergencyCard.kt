package com.dailyactive.ui.safety

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.domain.EmergencyInfo
import com.dailyactive.domain.SafetyContact
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.slideUp

/**
 * A full-screen card for a first responder: the user's emergency details and contacts in large
 * text, readable at arm's length. Works offline; nothing is sent anywhere.
 */
@Composable
fun EmergencyCard(onClose: () -> Unit) {
    val store = rememberSafetyStore()
    val info by store.emergency.collectAsStateWithLifecycle(null)
    val contacts by store.contacts.collectAsStateWithLifecycle(emptyList())
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(
            Modifier.fillMaxSize().background(DA.bg).statusBarsPadding().navigationBarsPadding()
                .verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.safety_emergency).uppercase(), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, color = DA.bad, fontWeight = FontWeight.Bold,
                )
                IconButton(onClose) { Icon(Icons.Rounded.Close, stringResource(R.string.safety_close)) }
            }
            Spacer(Modifier.height(16.dp))
            info?.let { EmergencyDetails(it, contacts) }
        }
    }
}

@Composable
private fun EmergencyDetails(info: EmergencyInfo, contacts: List<SafetyContact>) {
    Column(Modifier.slideUp("emergency-details"), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        if (info.isEmpty) {
            Text(stringResource(R.string.safety_card_empty), style = MaterialTheme.typography.titleLarge, color = DA.text2)
        }
        if (info.name.isNotBlank()) Text(info.name, style = MaterialTheme.typography.displaySmall, color = DA.text)
        Field(stringResource(R.string.safety_ice_blood), info.bloodType, DA.sunrise, big = true)
        Field(stringResource(R.string.safety_ice_allergies), info.allergies, DA.text)
        Field(stringResource(R.string.safety_ice_notes), info.notes, DA.text)
        if (contacts.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.safety_card_contacts).uppercase(), style = Eyebrow)
                contacts.forEach {
                    Column {
                        Text(it.name, style = MaterialTheme.typography.titleLarge, color = DA.text)
                        Text(it.phone, style = MaterialTheme.typography.headlineMedium, color = DA.volt)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Field(label: String, value: String, color: Color, big: Boolean = false) {
    if (value.isBlank()) return
    Column {
        Text(label.uppercase(), style = Eyebrow)
        Text(
            value, color = color,
            style = if (big) MaterialTheme.typography.displayMedium else MaterialTheme.typography.headlineSmall,
            fontWeight = if (big) FontWeight.Bold else null,
        )
    }
}

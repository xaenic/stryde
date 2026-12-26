package com.dailyactive.coach

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import kotlinx.coroutines.launch

@Composable
internal fun rememberCoachStore(): CoachStore {
    val context = LocalContext.current
    return remember(context) { CoachStore(context) }
}

@Composable
internal fun CoachSettingsCard(miles: Boolean) {
    val store = rememberCoachStore()
    val loaded by store.preferences.collectAsStateWithLifecycle(initialValue = null)
    val settings = loaded ?: return
    val scope = rememberCoroutineScope()
    fun update(change: (CoachPreferences) -> CoachPreferences) {
        scope.launch { store.update(change) }
    }

    DACard(Modifier.fillMaxWidth().scaleUp("voice-coach")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Workout coaching", style = MaterialTheme.typography.titleLarge)
            CoachSwitch("GPS voice coaching", settings.voice) { enabled -> update { it.copy(voice = enabled) } }
            CoachSwitch("3-2-1 start countdown", settings.countdown) { enabled -> update { it.copy(countdown = enabled) } }
            if (settings.voice) {
                Text("Split interval", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(settings.byDistance, { update { it.copy(byDistance = true) } }, {
                        Text(if (miles) "Every mile" else "Every kilometer")
                    })
                    FilterChip(!settings.byDistance, { update { it.copy(byDistance = false) } }, { Text("By time") })
                }
                if (!settings.byDistance) {
                    var minutes by remember { mutableStateOf(settings.minutes.toString()) }
                    val valid = minutes.toIntOrNull() in 1..120
                    OutlinedTextField(
                        minutes,
                        { value ->
                            minutes = value.filter(Char::isDigit).take(3)
                            minutes.toIntOrNull()?.takeIf { it in 1..120 }?.let { time ->
                                update { it.copy(minutes = time) }
                            }
                        },
                        label = { Text("Minutes between splits") },
                        supportingText = { Text("1–120 minutes") },
                        isError = !valid,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                Text("Split announcements", style = MaterialTheme.typography.titleMedium)
                for (stat in CoachStat.entries) {
                    CoachSwitch(stat.label, stat in settings.stats) { enabled ->
                        update { it.copy(stats = if (enabled) it.stats + stat else it.stats - stat) }
                    }
                }
            }
            Text("Voice language", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (language in CoachLanguage.entries) {
                    FilterChip(settings.language == language, { update { it.copy(language = language) } }, { Text(language.label) })
                }
            }
            Text("Uses downloaded Android text-to-speech voices.", color = DA.text2, style = MaterialTheme.typography.bodySmall)
            CoachSwitch("Lower music during cues", settings.duck) { enabled -> update { it.copy(duck = enabled) } }
        }
    }
}

@Composable
internal fun CoachSwitch(label: String, checked: Boolean, toggle: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, toggle, modifier = Modifier.pop(checked).semantics { contentDescription = label })
    }
}

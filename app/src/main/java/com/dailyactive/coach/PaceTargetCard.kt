package com.dailyactive.coach

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dailyactive.domain.PaceBand
import com.dailyactive.domain.PaceTarget
import com.dailyactive.domain.paceSeconds
import com.dailyactive.platform.tracking.LiveTrack
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import java.util.Locale

internal fun parseTarget(text: String, miles: Boolean): PaceTarget? {
    val fields = text.split(":")
    val minutes = fields.getOrNull(0)?.toIntOrNull() ?: return null
    val seconds = fields.getOrNull(1)?.toIntOrNull() ?: return null
    if (fields.size != 2 || minutes !in 1..59 || seconds !in 0..59) return null
    return PaceTarget(minutes * 60 + seconds, miles)
}

@Composable
internal fun PaceTargetCard(enabled: Boolean, value: String, miles: Boolean, toggle: (Boolean) -> Unit, change: (String) -> Unit) {
    DACard(Modifier.fillMaxWidth().scaleUp("pace-target")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CoachSwitch("Target pace", enabled, toggle)
            if (enabled) {
                Text("Voice and vibration cues help you stay within 15 seconds of your target.", color = DA.text2)
                OutlinedTextField(
                    value, change,
                    label = { Text(if (miles) "Minutes per mile" else "Minutes per kilometer") },
                    supportingText = { Text("Use minutes:seconds, for example 6:00.") },
                    isError = parseTarget(value, miles) == null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                )
            }
        }
    }
}

@Composable
internal fun LivePaceBand(track: LiveTrack) {
    val target = track.targetPace ?: return
    val band = trackPaceBand(track)
    val (status, color) = when (band) {
        PaceBand.WAITING -> "Waiting for live pace" to DA.text2
        PaceBand.FAST -> "Too fast" to DA.sunrise
        PaceBand.ON_TARGET -> "On target" to DA.good
        PaceBand.SLOW -> "Too slow" to DA.sky
    }
    val low = target.seconds - target.tolerance
    val high = target.seconds + target.tolerance
    val unit = if (target.miles) "mi" else "km"
    DACard(Modifier.fillMaxWidth().scaleUp("pace-band")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Pace band", style = MaterialTheme.typography.titleMedium)
            Text("${paceLabel(low)}–${paceLabel(high)} / $unit", color = DA.text2)
            Text(status, Modifier.pop(band), color = color)
            val pace = paceSeconds(track.stats.currentSpeed, target.miles)
            if (band != PaceBand.WAITING && pace != null) {
                LinearProgressIndicator(
                    progress = { ((pace - (low - 15)) / (high - low + 30)).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = color, trackColor = DA.surface3,
                )
            }
        }
    }
}

private fun paceLabel(seconds: Int) = String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)

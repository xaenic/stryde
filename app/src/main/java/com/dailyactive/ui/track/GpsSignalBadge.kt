package com.dailyactive.ui.track

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dailyactive.R
import com.dailyactive.domain.GpsSignal
import com.dailyactive.domain.gpsSignal
import com.dailyactive.platform.tracking.LiveTrack
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop

/** Three bars, weak/ok/strong, from the latest fix's accuracy. Bounces when the level changes. */
@Composable
internal fun GpsSignalBadge(track: LiveTrack, modifier: Modifier = Modifier) {
    val signal = gpsSignal(track.accuracy)
    val label = signal.label()
    val tint = when (signal) {
        GpsSignal.STRONG -> DA.good
        GpsSignal.OK -> DA.volt
        GpsSignal.WEAK -> DA.sunrise
        GpsSignal.NONE -> DA.muted
    }
    val lit = signal.ordinal // NONE 0, WEAK 1, OK 2, STRONG 3
    val off = DA.line
    Row(
        modifier.clip(CircleShape).background(DA.bg.copy(alpha = 0.85f)).padding(horizontal = 10.dp, vertical = 8.dp)
            .pop(signal).semantics(mergeDescendants = true) { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Canvas(Modifier.size(14.dp)) {
            val gap = size.width * 0.12f
            val bar = (size.width - gap * 2) / 3
            for (index in 0 until 3) {
                val height = size.height * (0.4f + 0.3f * index)
                drawRoundRect(
                    if (index < lit) tint else off,
                    topLeft = Offset(index * (bar + gap), size.height - height),
                    size = Size(bar, height),
                    cornerRadius = CornerRadius(bar / 3),
                )
            }
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = tint, maxLines = 1)
    }
}

@Composable
private fun GpsSignal.label(): String = stringResource(
    when (this) {
        GpsSignal.NONE -> R.string.gps_signal_none
        GpsSignal.WEAK -> R.string.gps_signal_weak
        GpsSignal.OK -> R.string.gps_signal_ok
        GpsSignal.STRONG -> R.string.gps_signal_strong
    },
)

package com.dailyactive.ui.pins

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dailyactive.R
import com.dailyactive.data.Pin
import com.dailyactive.ui.components.CardTone
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.components.tabular
import com.dailyactive.ui.i18n.localDate
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pressClickable
import com.dailyactive.ui.theme.slideUp
import java.time.Instant
import java.time.ZoneId

/** The session's pins as a quiet list; nothing at all when it has none. Tapping one opens its sheet. */
@Composable
internal fun SessionPinsSection(pins: List<Pin>, sheet: PinSheetState, modifier: Modifier = Modifier) {
    if (pins.isEmpty()) return
    Column(modifier.slideUp("detail-pins")) {
        SectionHeader(stringResource(R.string.pins_title))
        Spacer(Modifier.height(8.dp))
        DACard(Modifier.fillMaxWidth(), tone = CardTone.Quiet, padding = 4.dp) {
            pins.forEach { pin -> PinRow(pin) { sheet.open = pin } }
        }
    }
}

@Composable
private fun PinRow(pin: Pin, onClick: () -> Unit) {
    val kind = pin.pinKind
    val label = stringResource(pinLabelRes(kind))
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).pressClickable(onClickLabel = label, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(pinTint(kind).copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(pinIcon(kind), null, tint = pinTint(kind), modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            if (pin.note.isNotBlank()) {
                Text(pin.note, style = MaterialTheme.typography.bodySmall, color = DA.text2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            Instant.ofEpochMilli(pin.atMillis).atZone(ZoneId.systemDefault()).format(localDate("HH:mm")),
            style = MaterialTheme.typography.labelMedium.tabular(), color = DA.muted,
        )
    }
}

package com.dailyactive.ui.records

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dailyactive.R
import com.dailyactive.domain.visibleRecordKinds
import com.dailyactive.ui.achievements.MedalStyles
import com.dailyactive.ui.achievements.Medallion
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp

/**
 * "New PR" badge for the session detail: the records this session holds, with the same gold
 * medallion as the celebration overlay. Shows nothing while loading or when it holds none.
 */
@Composable
fun SessionRecordsCard(sessionId: Long, miles: Boolean, modifier: Modifier = Modifier, onOpenRecords: () -> Unit) {
    val book = recordBook() ?: return
    val kinds = visibleRecordKinds(miles)
    // A PR the Best efforts section already medals isn't repeated here.
    val shownAsEfforts = bestEffortPrKinds(sessionId) ?: return
    val held = remember(book, sessionId, miles, shownAsEfforts) {
        book.heldBy(sessionId).filter { it.kind in kinds && it.kind !in shownAsEfforts }
    }
    if (held.isEmpty()) return
    val style = MedalStyles.gold
    DACard(modifier.fillMaxWidth().scaleUp("detail-records-$sessionId"), onClick = onOpenRecords) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            // Pops once as it lands, the same beat the overlay gives a new medal.
            var landed by remember(sessionId) { mutableStateOf(false) }
            LaunchedEffect(sessionId) { landed = true }
            Medallion(Icons.Rounded.EmojiEvents, style, size = 52.dp, modifier = Modifier.pop(landed))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(style.glow.copy(alpha = 0.18f))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(stringResource(R.string.record_new_pr).uppercase(), style = Eyebrow, color = style.light)
                }
                held.forEach { record ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(record.kind.labelRes()), style = MaterialTheme.typography.bodyMedium, color = DA.text2, modifier = Modifier.weight(1f))
                        Text(recordValue(record, miles), style = MaterialTheme.typography.titleSmall, color = DA.volt)
                    }
                }
            }
        }
    }
}

/** Stats entry to the all-time Records screen. */
@Composable
fun RecordsEntryCard(modifier: Modifier = Modifier, onClick: () -> Unit) {
    DACard(modifier.fillMaxWidth(), onClick = onClick, padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Medallion(Icons.Rounded.EmojiEvents, MedalStyles.gold, size = 40.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.records_button), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.records_entry_body), style = MaterialTheme.typography.labelSmall, color = DA.text2)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = DA.muted)
        }
    }
}

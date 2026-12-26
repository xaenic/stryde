package com.dailyactive.ui.wellness

import com.dailyactive.ui.i18n.tr
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.dailyactive.data.SessionWithPhotos
import com.dailyactive.domain.Memory
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.onThisDay
import com.dailyactive.ui.Overview
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.scaleUp
import java.io.File
import java.time.format.DateTimeFormatter

/** Sessions from this calendar day in earlier years or months, for [OnThisDayCard]. Empty hides it. */
@Composable
fun rememberMemories(state: Overview): List<Memory<SessionWithPhotos>> =
    remember(state.sessions, state.today) { onThisDay(state.sessions, state.today) { it.session.epochDay } }

/** Home card "On this day". Shows nothing when there are no [memories]. */
@Composable
fun OnThisDayCard(memories: List<Memory<SessionWithPhotos>>, state: Overview, nav: Nav, modifier: Modifier = Modifier) {
    if (memories.isEmpty()) return
    DACard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.History, null, tint = DA.sunrise, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.well_on_this_day), style = Eyebrow, color = DA.sunrise)
        }
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.well_memory_headline, memories.first().label.replaceFirstChar { it.uppercase() }), style = MaterialTheme.typography.titleMedium)
        memories.take(3).forEach { memory ->
            Spacer(Modifier.height(12.dp))
            Text(
                "${tr(memory.label).uppercase()} · ${memory.date.format(com.dailyactive.ui.i18n.localDate("d MMM yyyy"))}",
                style = Eyebrow, color = DA.muted,
            )
            memory.items.take(3).forEach { item ->
                Spacer(Modifier.height(8.dp))
                MemoryRow(item, state, Modifier.scaleUp("memory-${item.session.id}")) { nav.sessionDetail(item.session.id) }
            }
        }
    }
}

@Composable
private fun MemoryRow(item: SessionWithPhotos, state: Overview, modifier: Modifier, onClick: () -> Unit) {
    val s = item.session
    val type = state.typesById[s.typeId]
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(DA.surface2).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val photo = item.photos.minByOrNull { it.sortOrder }
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(DA.surface3), contentAlignment = Alignment.Center) {
            if (photo != null) {
                AsyncImage(File(photo.path), contentDescription = stringResource(R.string.log_photo), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else ActivityBadge(type, size = 40.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(type?.name ?: stringResource(R.string.home_activity), style = MaterialTheme.typography.titleSmall)
            val detail = listOfNotNull(
                formatDuration(s.durationSec),
                s.distanceM?.let { formatDistance(it, state.settings.useMiles) },
                s.place.takeIf { it.isNotBlank() },
            )
            Text(detail.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = DA.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(12.dp))
    }
}

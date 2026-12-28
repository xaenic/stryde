package com.dailyactive.ui.ghost

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatElapsed
import com.dailyactive.ui.components.tabular
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.flow.map

/**
 * Session detail's quiet race line, "Beat your best by 1:12" or "1:12 behind your best", for a
 * recording that raced a past session. Shows nothing for every other session.
 */
@Composable
fun GhostResultLine(sessionId: Long, miles: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember(context) { GhostStore(context) }
    val flow = remember(store, sessionId) { store.results.map { all -> all.lastOrNull { it.sessionId == sessionId } } }
    val result by flow.collectAsStateWithLifecycle(null)
    val race = result ?: return
    val gap = race.deltaSec
    val text = when {
        !race.completed && gap <= 0 ->
            stringResource(R.string.ghost_result_partial_ahead, formatElapsed(-gap), formatDistance(race.meters, miles))
        !race.completed ->
            stringResource(R.string.ghost_result_partial_behind, formatElapsed(gap), formatDistance(race.meters, miles))
        gap < 0 -> stringResource(R.string.ghost_result_beat, formatElapsed(-gap))
        gap > 0 -> stringResource(R.string.ghost_result_behind, formatElapsed(gap))
        else -> stringResource(R.string.ghost_result_level)
    }
    Row(
        modifier.slideUp("ghost-result"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(if (gap <= 0) DA.good else DA.sunrise))
        Text(text, style = MaterialTheme.typography.bodyMedium.tabular(), color = DA.text2)
    }
}

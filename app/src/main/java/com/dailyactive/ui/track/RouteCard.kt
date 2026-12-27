package com.dailyactive.ui.track

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.data.TrackPoint
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.map.AnalysisMap
import com.dailyactive.ui.map.RouteAnalysis
import com.dailyactive.ui.map.RouteAnalysisCard
import com.dailyactive.ui.map.rememberRouteAnalysis
import com.dailyactive.ui.overviewViewModel

/** A session's route with its splits and charts, for screens without a hero map. */
@Composable
fun RouteCard(
    sessionId: Long,
    onFullScreen: (() -> Unit)? = null,
    ride: Boolean = false,
    actions: @Composable (List<TrackPoint>) -> Unit = {},
) {
    val dao = appGraph().db.tracks()
    val points by remember(dao, sessionId) { dao.observe(sessionId) }.collectAsStateWithLifecycle(emptyList())
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val analysis = rememberRouteAnalysis(points, overview.settings.useMiles) ?: return
    var scrub by rememberSaveable(sessionId) { mutableStateOf<Double?>(null) }
    RouteAnalysisCard(analysis, ride, scrub, { scrub = it }, Modifier.padding(horizontal = 20.dp)) {
        RouteHeader(analysis, onFullScreen, actions)
        AnalysisMap(analysis, scrub, Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(16.dp)), interactive = true)
    }
}

/** "Route" with the full-screen and extra actions (such as Save trail). */
@Composable
internal fun RouteHeader(
    analysis: RouteAnalysis,
    onFullScreen: (() -> Unit)?,
    actions: @Composable (List<TrackPoint>) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(stringResource(R.string.track_route), style = MaterialTheme.typography.titleLarge)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            onFullScreen?.let { open -> TextButton(open) { Text(stringResource(R.string.track_full_screen_map)) } }
            actions(analysis.points)
        }
    }
}

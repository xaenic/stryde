package com.dailyactive.ui.map

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.TrackPoint
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.slideUp
import com.dailyactive.ui.pins.tap

internal fun ridesType(typeId: String?) = typeId in setOf("motorcycle", "cycling")

/** A recorded route on the map, pace-coloured, with start, finish and split markers. */
@Composable
internal fun SessionMap(points: List<TrackPoint>, modifier: Modifier, miles: Boolean = false, scrub: Double? = null) {
    val analysis = rememberRouteAnalysis(points, miles)
    Box(modifier.clip(RoundedCornerShape(16.dp)).background(DA.surface2)) {
        analysis?.let { AnalysisMap(it, scrub, Modifier.fillMaxSize(), interactive = true) }
    }
}

/** Full-screen map with the linked charts underneath: drag a chart to move the marker. */
@Composable
fun FullRouteMapScreen(nav: Nav, sessionId: Long) {
    val graph = appGraph()
    val dao = graph.db.tracks()
    val points by remember(dao, sessionId) { dao.observe(sessionId) }.collectAsStateWithLifecycle(null)
    val session by remember(graph, sessionId) { graph.sessions.observe(sessionId) }.collectAsStateWithLifecycle(null)
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles
    val ride = ridesType(session?.session?.typeId)
    val analysis = rememberRouteAnalysis(points, miles)
    var scrub by rememberSaveable(sessionId) { mutableStateOf<Double?>(null) }
    val photoPaths = remember(session?.photos) { session?.photos.orEmpty().sortedBy { it.sortOrder }.map { it.path } }
    val pinSet = com.dailyactive.ui.pins.rememberSessionPinSet(sessionId, points, photoPaths)
    val pinSheet = com.dailyactive.ui.pins.rememberPinSheet()
    val viewer = com.dailyactive.ui.session.rememberPhotoViewer()
    Box(Modifier.fillMaxSize()) {
        MapPage(nav, stringResource(R.string.map_route_map), action = { MapStyleButton() }) {
            val route = points
            when {
                route == null -> MapMessage(stringResource(R.string.map_loading_route))
                route.isEmpty() -> MapMessage(stringResource(R.string.map_no_route))
                analysis == null -> MapMessage(stringResource(R.string.map_loading_route))
                else -> {
                    AnalysisMap(
                        analysis, scrub,
                        Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp).clip(RoundedCornerShape(16.dp)),
                        interactive = true,
                        pins = pinSet.mapPins, onPinTap = { pinSet.tap(it, pinSheet, viewer) },
                    )
                    val panel = (LocalConfiguration.current.screenHeightDp * 0.42f).dp
                    Column(
                        Modifier.fillMaxWidth().heightIn(max = panel).verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 10.dp).slideUp("full-map-charts"),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        PaceLegend(analysis, ride)
                        RouteCharts(analysis, ride, scrub) { scrub = it }
                    }
                }
            }
        }
        com.dailyactive.ui.pins.SessionPinSheet(pinSheet)
        com.dailyactive.ui.session.PhotoViewer(viewer)
    }
}

@Composable
internal fun MapMessage(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, color = DA.text2, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun MapPage(
    nav: Nav,
    title: String,
    action: @Composable () -> Unit = {},
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp).slideUp(title),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            action()
        }
        content()
    }
}

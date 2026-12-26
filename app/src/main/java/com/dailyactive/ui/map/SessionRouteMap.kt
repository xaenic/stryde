package com.dailyactive.ui.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.TrackPoint
import com.dailyactive.domain.routeBounds
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.slideUp
import com.dailyactive.ui.track.RouteCanvas

@Composable
internal fun SessionMap(points: List<TrackPoint>, modifier: Modifier) {
    val trace = remember(points) { speedTrace(points) }
    val traces = remember(trace) { listOf(trace) }
    val bounds = remember(trace) { routeBounds(trace.vertices.map { it.coordinate }) }
    RasterMap(traces, bounds, modifier.clip(RoundedCornerShape(16.dp))) {
        RouteCanvas(points, Modifier.fillMaxSize())
    }
}

@Composable
fun FullRouteMapScreen(nav: Nav, sessionId: Long) {
    val dao = appGraph().db.tracks()
    val points by remember(dao, sessionId) { dao.observe(sessionId) }.collectAsStateWithLifecycle(null)
    MapPage(nav, "Route map") {
        val route = points
        when {
            route == null -> MapMessage("Loading route…")
            route.isEmpty() -> MapMessage("This session has no GPS route.")
            else -> {
                SessionMap(route, Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Start · End", color = DA.text2)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Slow", color = DA.sky)
                        Text("Fast", color = DA.sunrise)
                    }
                }
            }
        }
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
            IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            action()
        }
        content()
    }
}

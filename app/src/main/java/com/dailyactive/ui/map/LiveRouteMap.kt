package com.dailyactive.ui.map

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.SavedTrail
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.RouteVertex
import com.dailyactive.domain.TrailMatcher
import com.dailyactive.domain.TrailProgress
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.routeBounds
import com.dailyactive.domain.routeSections
import com.dailyactive.platform.tracking.LiveTrack
import com.dailyactive.platform.tracking.trackingClock
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.slideUp
import com.dailyactive.ui.pins.tap

@Composable
internal fun observeTrail(id: Long?): SavedTrail? {
    val dao = appGraph().db.trails()
    val flow = remember(dao, id) { id?.let(dao::observe) }
    return flow?.collectAsStateWithLifecycle(null)?.value
}

internal data class TrailGuide(
    val name: String,
    val distance: Double,
    val route: List<RouteVertex>,
    val progress: TrailProgress?,
)

@Composable
internal fun trailGuide(trail: SavedTrail?, track: LiveTrack?): TrailGuide? {
    if (trail == null) return null
    val route = remember(trail) { trail.route() }
    val matcher = remember(route) { TrailMatcher(routeSections(route)) }
    var along by rememberSaveable(trail.id) { mutableStateOf<Double?>(null) }
    var offTrail by rememberSaveable(trail.id) { mutableStateOf(false) }
    var matchDistance by rememberSaveable(trail.id) { mutableStateOf(0.0) }
    LaunchedEffect(matcher, track?.position) {
        val here = track?.position ?: return@LaunchedEffect
        if (matcher.lengthM <= 0) return@LaunchedEffect
        val match = matcher.match(here, along?.let { TrailProgress(it) }, (track.stats.meters - matchDistance).coerceAtLeast(0.0))
        offTrail = match.offRoute
        if (!match.offRoute) {
            along = match.meters
            matchDistance = track.stats.meters
        }
    }
    val progress = along?.let { TrailProgress(it, offTrail) } ?: if (offTrail) TrailProgress(0.0, true) else null
    return TrailGuide(trail.name, matcher.lengthM, route, progress)
}

@Composable
internal fun LiveRouteMap(track: LiveTrack?, guide: TrailGuide?, miles: Boolean) {
    val dao = appGraph().db.tracks()
    val pointFlow = remember(dao, track != null) { if (track != null) dao.observeStaged() else null }
    val points = pointFlow?.collectAsStateWithLifecycle(emptyList())?.value.orEmpty()
    val route = guide?.route.orEmpty()
    val trace = remember(points) { speedTrace(points) }
    val traces = remember(route, trace) { listOf(MapTrace(route, TraceStyle.GUIDE), trace) }
    val guideBounds = remember(route) { routeBounds(route.map { it.coordinate }) }
    val firstPosition = points.firstOrNull()?.let { RouteCoordinate(it.lat, it.lon) }
    val bounds = remember(guideBounds, firstPosition) { guideBounds ?: routeBounds(listOfNotNull(firstPosition)) }
    var follow by rememberSaveable { mutableStateOf(true) }
    val pinSet = com.dailyactive.ui.pins.rememberTrailPinSet(route)
    val pinSheet = com.dailyactive.ui.pins.rememberPinSheet()

    Column(Modifier.fillMaxWidth().slideUp("live-route"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            track?.let {
                Text(
                    "${trackingClock(it.stats.elapsedMs)} · ${formatDistance(it.stats.meters, miles)}",
                    Modifier.padding(top = 10.dp),
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            if (track?.position != null) {
                FilterChip(follow, { follow = !follow }, { Text(stringResource(R.string.map_follow_position)) }, Modifier.pop(follow))
            }
        }
        if (track != null && track.position == null) Text(stringResource(R.string.map_waiting_for_gps), color = DA.text2)
        RasterMap(
            traces, bounds, Modifier.fillMaxWidth().height(350.dp).clip(RoundedCornerShape(16.dp)),
            position = track?.position, follow = follow,
            look = rememberPositionLook(track?.typeId),
            pins = pinSet.mapPins, onPinTap = { pinSet.tap(it, pinSheet, null) },
        )
        com.dailyactive.ui.pins.LivePinSheet(pinSheet)
        guide?.let {
            Text(it.name, style = MaterialTheme.typography.titleMedium, color = DA.volt)
            val current = it.progress
            val label = if (current == null) stringResource(R.string.map_trail_distance, formatDistance(it.distance, miles)) else {
                val percent = (100 * current.meters / it.distance).toInt().coerceIn(0, 100)
                stringResource(R.string.map_trail_progress, formatDistance(current.meters, miles), formatDistance(it.distance, miles), percent) +
                    if (current.offRoute) stringResource(R.string.map_off_trail) else ""
            }
            Text(label, style = MaterialTheme.typography.bodySmall, color = DA.text2)
        }
    }
}

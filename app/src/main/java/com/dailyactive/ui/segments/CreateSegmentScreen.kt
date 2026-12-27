package com.dailyactive.ui.segments

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dailyactive.AppGraph
import com.dailyactive.R
import com.dailyactive.data.Session
import com.dailyactive.data.timed
import com.dailyactive.domain.MIN_SEGMENT_METERS
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.RouteSelection
import com.dailyactive.domain.TimedPoint
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatElevation
import com.dailyactive.domain.routeDistances
import com.dailyactive.domain.selectRoute
import com.dailyactive.ui.components.StatTile
import com.dailyactive.ui.components.TileRow
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.map.MapMessage
import com.dailyactive.ui.map.MapPage
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal class PickableRoute(val session: Session, val track: List<TimedPoint>) {
    val distances = routeDistances(track)
    val total get() = distances.lastOrNull() ?: 0.0
    val coordinates = track.map { RouteCoordinate(it.lat, it.lon) }
}

private data class PickState(val loaded: Boolean = false, val route: PickableRoute? = null)

private class CreateSegmentModel(private val graph: AppGraph, sessionId: Long) : ViewModel() {
    val state: StateFlow<PickState> = combine(graph.sessions.observe(sessionId), graph.db.tracks().observe(sessionId)) { item, points ->
        val session = item?.session
        PickState(true, if (session == null || points.size < 2) null else PickableRoute(session, points.map { it.timed() }))
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PickState())

    private var saving = false

    fun save(name: String, session: Session, selection: RouteSelection, done: (Long) -> Unit) {
        if (saving) return
        saving = true
        viewModelScope.launch {
            try {
                done(graph.segments.create(name, session, selection))
            } finally {
                saving = false
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateSegmentScreen(nav: Nav, sessionId: Long) {
    val vm = graphViewModel(key = "create-segment-$sessionId") { CreateSegmentModel(it, sessionId) }
    val state by vm.state.collectAsStateWithLifecycle()
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles
    MapPage(nav, stringResource(R.string.segments_new)) {
        val route = state.route
        when {
            !state.loaded -> MapMessage(stringResource(R.string.map_loading_route))
            route == null -> MapMessage(stringResource(R.string.map_no_route))
            route.total < MIN_SEGMENT_METERS ->
                MapMessage(stringResource(R.string.segments_route_too_short, formatDistance(MIN_SEGMENT_METERS, miles)))
            else -> Picker(route, miles) { name, selection ->
                vm.save(name, route.session, selection) { id ->
                    nav.back()
                    nav.to(Routes.Segment(id))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.Picker(
    route: PickableRoute,
    miles: Boolean,
    onSave: (String, RouteSelection) -> Unit,
) {
    val total = route.total.toFloat()
    var from by rememberSaveable { mutableStateOf(0f) }
    var to by rememberSaveable { mutableStateOf(total) }
    var name by rememberSaveable { mutableStateOf(route.session.place.trim()) }
    val selection = remember(route, from, to) { selectRoute(route.track, route.distances, from.toDouble(), to.toDouble()) }

    SegmentMap(
        selection?.points.orEmpty(),
        Modifier.fillMaxWidth().weight(1f).padding(horizontal = 12.dp).clip(RoundedCornerShape(16.dp)),
        route = route.coordinates,
    )
    Column(
        // Capped, so the map keeps the top of the screen on short phones and with the keyboard up.
        Modifier.fillMaxWidth().heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.55f).dp)
            .imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp).slideUp("segment-picker"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.segments_pick_hint), style = MaterialTheme.typography.bodyMedium, color = DA.text2)
        RangeSlider(
            value = from..to,
            onValueChange = { range -> from = range.start; to = range.endInclusive },
            valueRange = 0f..total,
            colors = SliderDefaults.colors(
                thumbColor = DA.volt, activeTrackColor = DA.volt, inactiveTrackColor = DA.surface3,
            ),
        )
        val long = selection?.longEnough == true
        TileRow {
            StatTile(
                selection?.let { formatDistance(it.distanceM, miles) } ?: "–",
                stringResource(R.string.segments_distance),
                Modifier.weight(1f).scaleUp("pick-distance").pop(long),
                if (long) DA.volt else DA.sunrise,
            )
            StatTile(
                selection?.elevationGainM?.let { formatElevation(it, miles) } ?: "–",
                stringResource(R.string.segments_elevation),
                Modifier.weight(1f).scaleUp("pick-climb"),
                DA.good,
            )
        }
        if (!long) {
            Text(
                stringResource(R.string.segments_too_short, formatDistance(MIN_SEGMENT_METERS, miles)),
                style = MaterialTheme.typography.bodySmall, color = DA.sunrise,
            )
        }
        OutlinedTextField(
            name, { name = it.take(60) },
            label = { Text(stringResource(R.string.segments_name)) },
            placeholder = { Text(stringResource(R.string.segments_name_placeholder)) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = DA.volt, cursorColor = DA.volt),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            { selection?.let { onSave(name, it) } },
            enabled = long && name.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) { Text(stringResource(R.string.segments_save)) }
    }
}

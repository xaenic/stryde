package com.dailyactive.ui.map

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.TrailDao
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.RouteVertex
import com.dailyactive.domain.routeBounds
import com.dailyactive.domain.routeSections
import com.dailyactive.domain.simplifyRoute
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.pop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

private data class HeatRoute(val type: String, val year: Int, val trace: MapTrace)

private class RouteHeatmapModel(dao: TrailDao) : ViewModel() {
    val routes = dao.observeHeatmap().map { rows ->
        rows.groupBy { it.sessionId }.values.mapNotNull { session ->
            val first = session.first()
            val sections = routeSections(session.map {
                RouteVertex(RouteCoordinate(it.lat, it.lon), it.segmentMeters > 0)
            })
            val vertices = sections.filter { it.size > 1 }.flatMap { section ->
                simplifyRoute(section, 3.0).mapIndexed { index, coordinate -> RouteVertex(coordinate, index > 0) }
            }
            if (vertices.isEmpty()) null else HeatRoute(
                first.typeId, LocalDate.ofEpochDay(first.epochDay).year, MapTrace(vertices, TraceStyle.HEAT),
            )
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun RouteHeatmapScreen(nav: Nav) {
    val vm = graphViewModel { RouteHeatmapModel(it.db.trails()) }
    val routes by vm.routes.collectAsStateWithLifecycle()
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    var year by rememberSaveable { mutableStateOf<Int?>(null) }
    var type by rememberSaveable { mutableStateOf<String?>(null) }

    MapPage(nav, stringResource(R.string.stats_route_heatmap)) {
        val all = routes
        when {
            all == null -> MapMessage(stringResource(R.string.map_loading_gps_routes))
            all.isEmpty() -> MapMessage(stringResource(R.string.map_heatmap_empty))
            else -> {
                val years = remember(all) { all.map { it.year }.distinct().sortedDescending() }
                val types = remember(all, overview.typesById) {
                    all.map { it.type }.distinct().sortedBy { overview.typesById[it]?.name ?: it }
                }
                HeatFilters(stringResource(R.string.map_all_years), years, year, { it.toString() }) { year = it }
                HeatFilters(stringResource(R.string.map_all_activities), types, type, { overview.typesById[it]?.name ?: it }) { type = it }
                val visible = remember(all, type, year) {
                    all.filter { (type == null || it.type == type) && (year == null || it.year == year) }.map { it.trace }
                }
                val bounds = remember(visible) { routeBounds(visible.flatMap { trace -> trace.vertices.map { it.coordinate } }) }
                if (bounds == null) MapMessage(stringResource(R.string.map_heatmap_no_match))
                else RasterMap(visible, bounds, Modifier.fillMaxWidth().weight(1f).padding(top = 6.dp))
            }
        }
    }
}

@Composable
private fun <T> HeatFilters(all: String, values: List<T>, selected: T?, label: (T) -> String, change: (T?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(selected == null, { change(null) }, { Text(all) }, Modifier.pop(selected == null))
        values.forEach { value ->
            FilterChip(selected == value, { change(value) }, { Text(label(value)) }, Modifier.pop(selected == value))
        }
    }
}

package com.dailyactive.ui.trails

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dailyactive.data.SavedTrail
import com.dailyactive.data.TrailDao
import com.dailyactive.domain.RouteBounds
import com.dailyactive.domain.RouteVertex
import com.dailyactive.domain.TrailDifficulty
import com.dailyactive.domain.TrailEstimate
import com.dailyactive.domain.estimateTrail
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.formatElevation
import com.dailyactive.domain.offlineTiles
import com.dailyactive.domain.routeBounds
import com.dailyactive.domain.routeSections
import com.dailyactive.domain.simplifyRoute
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.map.MapMessage
import com.dailyactive.ui.map.MapPage
import com.dailyactive.ui.map.MapTrace
import com.dailyactive.ui.map.OFFLINE_TILE_LIMIT
import com.dailyactive.ui.map.OFFLINE_ZOOM
import com.dailyactive.ui.map.RasterMap
import com.dailyactive.ui.map.RasterSource
import com.dailyactive.ui.map.TraceStyle
import com.dailyactive.ui.map.saveTileUrl
import com.dailyactive.ui.map.tileUrls
import com.dailyactive.ui.map.validOfflineTileUrl
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException

private data class TrailCardData(val trail: SavedTrail, val trace: MapTrace, val bounds: RouteBounds?)
private data class DownloadState(val trailId: Long, val message: String, val running: Boolean)

private class TrailsModel(private val dao: TrailDao, private val context: Context) : ViewModel() {
    val trails = dao.observeAll().map { saved ->
        saved.map { trail ->
            val route = trail.route()
            val simplified = routeSections(route).flatMap { section ->
                simplifyRoute(section, 4.0).mapIndexed { index, point -> RouteVertex(point, index > 0) }
            }
            TrailCardData(trail, MapTrace(simplified, TraceStyle.LINE), routeBounds(route.map { it.coordinate }))
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val url = tileUrls(context).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), "")
    val download = MutableStateFlow<DownloadState?>(null)
    val providerError = MutableStateFlow<String?>(null)
    private var job: Job? = null

    fun setProvider(template: String) = viewModelScope.launch {
        try {
            saveTileUrl(context, template)
            providerError.value = null
        } catch (_: IOException) {
            providerError.value = appString(R.string.trails_couldnt_save_tiles)
        }
    }

    fun clearDownloads() = viewModelScope.launch {
        try {
            RasterSource(context, url.value).clearDownloads()
            download.value = null
            providerError.value = appString(R.string.trails_areas_cleared)
        } catch (_: IOException) {
            providerError.value = appString(R.string.trails_couldnt_clear_areas)
        }
    }

    fun remove(id: Long) = viewModelScope.launch {
        try {
            dao.delete(id)
        } catch (_: android.database.sqlite.SQLiteException) {
            providerError.value = appString(R.string.trails_couldnt_remove)
        }
    }

    fun downloadArea(card: TrailCardData, template: String) {
        if (job?.isActive == true || !validOfflineTileUrl(template)) return
        val id = card.trail.id
        val tiles = card.bounds?.offlineTiles(OFFLINE_ZOOM, OFFLINE_TILE_LIMIT)
        if (tiles == null) {
            download.value = DownloadState(id, appString(R.string.trails_tile_limit, OFFLINE_TILE_LIMIT), false)
            return
        }
        job = viewModelScope.launch {
            download.value = DownloadState(id, appString(R.string.trails_downloading_zero, tiles.size), true)
            try {
                RasterSource(context, template).downloadArea(tiles) {
                    download.value = DownloadState(id, appString(R.string.trails_downloading, it, tiles.size), true)
                }
                download.value = DownloadState(id, appString(R.string.trails_area_downloaded, OFFLINE_ZOOM), false)
            } catch (exception: IOException) {
                download.value = DownloadState(id, exception.message ?: appString(R.string.trails_couldnt_download), false)
            } catch (exception: CancellationException) {
                download.value = DownloadState(id, appString(R.string.trails_download_cancelled), false)
                throw exception
            }
        }
    }

    fun cancel() { job?.cancel() }
}

@Composable
fun TrailsScreen(nav: Nav) {
    val context = LocalContext.current.applicationContext
    val vm = graphViewModel { TrailsModel(it.db.trails(), context) }
    val trails by vm.trails.collectAsStateWithLifecycle()
    val template by vm.url.collectAsStateWithLifecycle()
    val downloading by vm.download.collectAsStateWithLifecycle()
    val providerError by vm.providerError.collectAsStateWithLifecycle()
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    var providerDialog by rememberSaveable { mutableStateOf(false) }
    var deleteId by rememberSaveable { mutableStateOf<Long?>(null) }
    val plannedFlow = remember(context) { com.dailyactive.ui.routes.plannedTrailIds(context) }
    val planned by plannedFlow.collectAsStateWithLifecycle(emptySet())

    MapPage(nav, stringResource(R.string.stats_favourite_trails), action = {
        TextButton({ nav.to(Routes.DiscoverTrails()) }) { Text(stringResource(R.string.discover_open), color = DA.volt) }
        androidx.compose.material3.IconButton({ nav.to(Routes.PlanRoute()) }) {
            androidx.compose.material3.Icon(com.dailyactive.ui.routes.PlanRouteIcon, stringResource(R.string.routes_plan), tint = DA.volt)
        }
        TextButton({ providerDialog = true }, enabled = downloading?.running != true) { Text(stringResource(R.string.trails_offline_maps)) }
    }) {
        val saved = trails
        when {
            saved == null -> MapMessage(stringResource(R.string.trails_loading_trails))
            saved.isEmpty() -> Column(
                Modifier.fillMaxWidth().padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.trails_empty_body), color = DA.text2, style = MaterialTheme.typography.bodyMedium)
                androidx.compose.material3.Button(
                    { nav.to(Routes.DiscoverTrails()) },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                ) { Text(stringResource(R.string.discover_title)) }
                TextButton({ nav.to(Routes.PlanRoute()) }) { Text(stringResource(R.string.routes_plan)) }
            }
            else -> LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                providerError?.let { message -> item("provider-message") { Text(message, color = DA.text2) } }
                items(saved, key = { it.trail.id }) { card ->
                    val trail = card.trail
                    val state = downloading?.takeIf { it.trailId == trail.id }
                    DACard(Modifier.fillMaxWidth().scaleUp("trail-${trail.id}")) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(trail.name, style = MaterialTheme.typography.titleLarge)
                            val miles = overview.settings.useMiles
                            val ascent = trail.elevationGainM?.let { stringResource(R.string.trails_elevation_gain, formatElevation(it, miles)) }
                                ?: stringResource(R.string.trails_elevation_unavailable)
                            Text("${formatDistance(trail.distanceM, miles)} · $ascent", color = DA.text2)
                            val estimate = remember(trail, overview.sessions) {
                                estimateTrail(trail.distanceM, trail.elevationGainM, trail.typeId, overview.sessions.map { it.session })
                            }
                            TrailEstimateRow(estimate)
                            val traces = remember(card) { listOf(card.trace) }
                            val trailPins = com.dailyactive.ui.pins.rememberTrailPinSet(card.trace.vertices)
                            RasterMap(
                                traces, card.bounds,
                                Modifier.fillMaxWidth().height(124.dp).clip(RoundedCornerShape(12.dp)),
                                interactive = false,
                                pins = trailPins.mapPins,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(
                                    { nav.to(Routes.TrailTrack(trail.id, trail.typeId)) },
                                    modifier = Modifier.pop(state?.running == true),
                                ) { Text(stringResource(R.string.trails_follow_this_trail)) }
                                TextButton({ deleteId = trail.id }, enabled = state?.running != true) { Text(stringResource(R.string.action_remove)) }
                            }
                            if (trail.id in planned) {
                                TextButton({ nav.to(Routes.PlanRoute(trail.id)) }) { Text(stringResource(R.string.routes_edit)) }
                            }
                            TextButton(
                                enabled = downloading?.running != true || state?.running == true,
                                onClick = {
                                    when {
                                        state?.running == true -> vm.cancel()
                                        template.isBlank() -> providerDialog = true
                                        else -> vm.downloadArea(card, template)
                                    }
                                },
                            ) { Text(if (state?.running == true) stringResource(R.string.trails_cancel_download) else stringResource(R.string.trails_download_area_for_offline)) }
                            state?.let { Text(it.message, color = DA.text2, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
        }
    }

    if (providerDialog) {
        TileProviderDialog(template, { providerDialog = false }, { vm.clearDownloads() }) {
            vm.setProvider(it)
            providerDialog = false
        }
    }
    deleteId?.let { id ->
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text(stringResource(R.string.trails_remove_favourite_trail)) },
            text = { Text(stringResource(R.string.trails_remove_body)) },
            dismissButton = { TextButton({ deleteId = null }) { Text(stringResource(R.string.action_cancel)) } },
            confirmButton = { TextButton({ vm.remove(id); deleteId = null }) { Text(stringResource(R.string.action_remove)) } },
        )
    }
}

@Composable
private fun TrailEstimateRow(estimate: TrailEstimate) {
    val (label, tint) = when (estimate.difficulty) {
        TrailDifficulty.Easy -> R.string.trails_difficulty_easy to DA.good
        TrailDifficulty.Moderate -> R.string.trails_difficulty_moderate to DA.sky
        TrailDifficulty.Hard -> R.string.trails_difficulty_hard to DA.sunrise
        TrailDifficulty.Strenuous -> R.string.trails_difficulty_strenuous to DA.bad
    }
    val basis = if (estimate.personalSessions > 0) {
        pluralStringResource(R.plurals.trails_estimate_personal, estimate.personalSessions, estimate.personalSessions)
    } else stringResource(R.string.trails_estimate_typical)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(label), style = MaterialTheme.typography.labelMedium, color = tint,
            modifier = Modifier.clip(CircleShape).background(tint.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp),
        )
        Text(
            "${stringResource(R.string.trails_estimate, formatDuration(estimate.seconds))} ${basis}",
            style = MaterialTheme.typography.bodySmall, color = DA.text2,
        )
    }
}

@Composable
private fun TileProviderDialog(template: String, dismiss: () -> Unit, clear: () -> Unit, save: (String) -> Unit) {
    var input by rememberSaveable(template) { mutableStateOf(template) }
    val url = input.trim()
    val valid = url.isBlank() || validOfflineTileUrl(url)
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.trails_offline_maps)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Area downloads require a raster tile server that permits offline use. Use your own HTTPS server with {z}, {x} and {y} in the URL. Leave it blank to view public OpenStreetMap tiles.")
                OutlinedTextField(
                    input, { input = it.take(1000) }, label = { Text(stringResource(R.string.trails_tile_server_url)) },
                    placeholder = { Text("https://maps.example.org/{z}/{x}/{y}.png") },
                    isError = !valid, singleLine = true,
                )
                TextButton({ clear(); dismiss() }) { Text(stringResource(R.string.trails_clear_downloaded_areas)) }
            }
        },
        confirmButton = { TextButton({ save(url) }, enabled = valid) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

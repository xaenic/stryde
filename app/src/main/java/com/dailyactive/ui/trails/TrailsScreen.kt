package com.dailyactive.ui.trails

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.Modifier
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
import com.dailyactive.domain.formatDistance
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
            TrailCardData(trail, MapTrace(simplified, TraceStyle.GUIDE), routeBounds(route.map { it.coordinate }))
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
            providerError.value = "Couldn’t save the tile server."
        }
    }

    fun clearDownloads() = viewModelScope.launch {
        try {
            RasterSource(context, url.value).clearDownloads()
            download.value = null
            providerError.value = "Downloaded areas cleared."
        } catch (_: IOException) {
            providerError.value = "Couldn’t clear downloaded areas."
        }
    }

    fun remove(id: Long) = viewModelScope.launch {
        try {
            dao.delete(id)
        } catch (_: android.database.sqlite.SQLiteException) {
            providerError.value = "Couldn’t remove the trail."
        }
    }

    fun downloadArea(card: TrailCardData, template: String) {
        if (job?.isActive == true || !validOfflineTileUrl(template)) return
        val id = card.trail.id
        val tiles = card.bounds?.offlineTiles(OFFLINE_ZOOM, OFFLINE_TILE_LIMIT)
        if (tiles == null) {
            download.value = DownloadState(id, "Trail area exceeds the $OFFLINE_TILE_LIMIT-tile limit.", false)
            return
        }
        job = viewModelScope.launch {
            download.value = DownloadState(id, "Downloading 0 of ${tiles.size} tiles", true)
            try {
                RasterSource(context, template).downloadArea(tiles) {
                    download.value = DownloadState(id, "Downloading $it of ${tiles.size} tiles", true)
                }
                download.value = DownloadState(id, "Area downloaded · zoom 0–$OFFLINE_ZOOM", false)
            } catch (exception: IOException) {
                download.value = DownloadState(id, exception.message ?: "Couldn’t download the area.", false)
            } catch (exception: CancellationException) {
                download.value = DownloadState(id, "Download cancelled. Saved tiles will be reused.", false)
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

    MapPage(nav, "Favourite trails", action = {
        TextButton({ providerDialog = true }, enabled = downloading?.running != true) { Text("Offline maps") }
    }) {
        val saved = trails
        when {
            saved == null -> MapMessage("Loading trails…")
            saved.isEmpty() -> MapMessage("Open a GPS session and choose Save trail.")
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
                            val ascent = trail.elevationGainM?.let { "${formatElevation(it, miles)} elevation gain" }
                                ?: "Elevation unavailable"
                            Text("${formatDistance(trail.distanceM, miles)} · $ascent", color = DA.text2)
                            val traces = remember(card) { listOf(card.trace) }
                            RasterMap(
                                traces, card.bounds,
                                Modifier.fillMaxWidth().height(124.dp).clip(RoundedCornerShape(12.dp)),
                                interactive = false,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton(
                                    { nav.to(Routes.TrailTrack(trail.id, trail.typeId)) },
                                    modifier = Modifier.pop(state?.running == true),
                                ) { Text("Follow this trail") }
                                TextButton({ deleteId = trail.id }, enabled = state?.running != true) { Text("Remove") }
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
                            ) { Text(if (state?.running == true) "Cancel download" else "Download area for offline") }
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
            title = { Text("Remove favourite trail?") },
            text = { Text("The original activity stays in your history.") },
            dismissButton = { TextButton({ deleteId = null }) { Text("Cancel") } },
            confirmButton = { TextButton({ vm.remove(id); deleteId = null }) { Text("Remove") } },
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
        title = { Text("Offline maps") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Area downloads require a raster tile server that permits offline use. Use your own HTTPS server with {z}, {x} and {y} in the URL. Leave it blank to view public OpenStreetMap tiles.")
                OutlinedTextField(
                    input, { input = it.take(1000) }, label = { Text("Tile server URL") },
                    placeholder = { Text("https://maps.example.org/{z}/{x}/{y}.png") },
                    isError = !valid, singleLine = true,
                )
                TextButton({ clear(); dismiss() }) { Text("Clear downloaded areas") }
            }
        },
        confirmButton = { TextButton({ save(url) }, enabled = valid) { Text("Save") } },
        dismissButton = { TextButton(dismiss) { Text("Cancel") } },
    )
}

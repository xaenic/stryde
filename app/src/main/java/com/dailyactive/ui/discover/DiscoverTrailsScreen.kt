package com.dailyactive.ui.discover

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dailyactive.R
import com.dailyactive.data.SavedTrail
import com.dailyactive.data.TrailDao
import com.dailyactive.data.TrailDiscovery
import com.dailyactive.data.TrailSearchException
import com.dailyactive.domain.DiscoveredTrail
import com.dailyactive.domain.RouteBounds
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.SearchArea
import com.dailyactive.domain.TrailCategory
import com.dailyactive.domain.TrailDifficulty
import com.dailyactive.domain.estimateTrail
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.routeBounds
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.gpx.GpxImportDialog
import com.dailyactive.ui.gpx.GpxImportModel
import com.dailyactive.ui.gpx.GpxImported
import com.dailyactive.ui.gpx.defaultImportType
import com.dailyactive.ui.i18n.appString
import com.dailyactive.ui.map.MapPage
import com.dailyactive.ui.map.MapTrace
import com.dailyactive.ui.map.RasterMap
import com.dailyactive.ui.map.TraceStyle
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.session.SessionSnacks
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlin.math.abs

private val RADII_KM = listOf(5, 15, 40)

internal sealed interface DiscoverStatus {
    data object Idle : DiscoverStatus
    data object Loading : DiscoverStatus
    data object NoLocation : DiscoverStatus
    data object PlaceNotFound : DiscoverStatus
    data class Failed(val kind: TrailSearchException.Kind) : DiscoverStatus
    data class Results(val trails: List<DiscoveredTrail>) : DiscoverStatus
}

internal data class DiscoverState(
    val category: TrailCategory = TrailCategory.Hiking,
    val radiusKm: Int = 15,
    val center: RouteCoordinate? = null,
    val place: String? = null,
    val status: DiscoverStatus = DiscoverStatus.Idle,
    val selected: String? = null,
)

/** A saved trail counts as this one when the name matches and the length is within 2 %. */
private fun SavedTrail.matches(trail: DiscoveredTrail, name: String) =
    this.name.equals(name, ignoreCase = true) && abs(distanceM - trail.distanceM) <= trail.distanceM * 0.02 + 1

internal class DiscoverModel(private val discovery: TrailDiscovery, private val dao: TrailDao) : ViewModel() {
    private val mutable = MutableStateFlow(DiscoverState())
    val state = mutable.asStateFlow()
    val saved = dao.observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    private var job: Job? = null

    fun category(category: TrailCategory) {
        if (mutable.value.category == category) return
        mutable.update { it.copy(category = category, selected = null) }
        search()
    }

    fun radius(km: Int) {
        if (mutable.value.radiusKm == km) return
        mutable.update { it.copy(radiusKm = km) }
        search()
    }

    fun select(id: String) = mutable.update { it.copy(selected = if (it.selected == id) null else id) }

    fun near(location: RouteCoordinate?) {
        if (location == null) { mutable.update { it.copy(status = DiscoverStatus.NoLocation) }; return }
        mutable.update { it.copy(center = location, place = null, selected = null) }
        search()
    }

    fun place(query: String) {
        if (query.isBlank()) return
        job?.cancel()
        job = viewModelScope.launch {
            mutable.update { it.copy(status = DiscoverStatus.Loading) }
            try {
                val found = discovery.places(query).firstOrNull()
                if (found == null) { mutable.update { it.copy(status = DiscoverStatus.PlaceNotFound) }; return@launch }
                mutable.update { it.copy(center = found.center, place = found.name.substringBefore(','), selected = null) }
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: TrailSearchException) {
                mutable.update { it.copy(status = DiscoverStatus.Failed(e.kind)) }
            }
        }
    }

    fun search() {
        if (mutable.value.center == null) return
        job?.cancel()
        job = viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val s = mutable.value
        val center = s.center ?: return
        mutable.update { it.copy(status = DiscoverStatus.Loading) }
        try {
            val trails = discovery.search(s.category, SearchArea(center, s.radiusKm))
            mutable.update { it.copy(status = DiscoverStatus.Results(trails)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: TrailSearchException) {
            mutable.update { it.copy(status = DiscoverStatus.Failed(e.kind)) }
        }
    }

    /** Saves [trail] (or finds it already saved) and returns its id. */
    suspend fun save(trail: DiscoveredTrail, name: String, typeId: String): Long {
        saved.value.firstOrNull { it.matches(trail, name) }?.let { return it.id }
        return dao.insert(
            SavedTrail(
                name = name,
                typeId = typeId,
                distanceM = trail.distanceM,
                elevationGainM = trail.ascentM,
                routeJson = Json.encodeToString(trail.vertices),
            ),
        )
    }
}

@Composable
fun DiscoverTrailsScreen(nav: Nav, typeId: String? = null) {
    val context = LocalContext.current
    val app = context.applicationContext
    val vm = graphViewModel { DiscoverModel(TrailDiscovery(app), it.db.trails()) }
    val state by vm.state.collectAsStateWithLifecycle()
    val saved by vm.saved.collectAsStateWithLifecycle()
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    var started by rememberSaveable { mutableStateOf(false) }
    if (!started) {
        started = true
        if (typeId != null) vm.category(com.dailyactive.domain.trailCategoryFor(typeId))
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) lastLocation(app) { vm.near(it) } else vm.near(null)
    }
    fun nearMe() {
        if (hasLocation(app)) lastLocation(app) { vm.near(it) }
        else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }

    val gpx = graphViewModel(key = "discover-gpx") { GpxImportModel(it) }
    val importState by gpx.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) gpx.read(context.contentResolver, uri)
    }

    val results = (state.status as? DiscoverStatus.Results)?.trails.orEmpty()
    val unnamed = stringResource(R.string.discover_unnamed_track)
    fun display(trail: DiscoveredTrail) = trail.name.ifEmpty { unnamed }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    fun saveAnd(trail: DiscoveredTrail, follow: Boolean) {
        scope.launch {
            try {
                val type = trail.category.typeId
                val id = vm.save(trail, display(trail), type)
                if (follow) nav.to(Routes.TrailTrack(id, type))
                else SessionSnacks.message(appString(R.string.discover_saved_message, display(trail)))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                SessionSnacks.message(appString(R.string.discover_save_failed))
            }
        }
    }

    MapPage(nav, stringResource(R.string.discover_title)) {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("search") {
                Row(Modifier.fillMaxWidth().slideUp("discover-search"), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        query, { query = it.take(120) },
                        modifier = Modifier.weight(1f),
                        placeholder = { Text(stringResource(R.string.discover_place_hint)) },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); vm.place(query) }),
                        trailingIcon = {
                            IconButton({ focus.clearFocus(); vm.place(query) }, enabled = query.isNotBlank()) {
                                Icon(Icons.Rounded.Search, stringResource(R.string.discover_search), tint = DA.volt)
                            }
                        },
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(::nearMe, Modifier.clip(CircleShape).background(DA.surface2)) {
                        Icon(Icons.Rounded.MyLocation, stringResource(R.string.discover_near_me), tint = DA.volt)
                    }
                }
            }
            item("filters") {
                Column(Modifier.slideUp("discover-filters"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DA.volt, selectedLabelColor = DA.voltInk)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TrailCategory.entries.forEach { category ->
                            FilterChip(
                                state.category == category, { vm.category(category) },
                                { Text(stringResource(category.label())) },
                                Modifier.pop(state.category == category), colors = colors,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RADII_KM.forEach { km ->
                            FilterChip(
                                state.radiusKm == km, { vm.radius(km) },
                                { Text(stringResource(R.string.discover_radius, formatDistance(km * 1000.0, miles))) },
                                colors = colors,
                            )
                        }
                    }
                }
            }
            if (state.center != null) item("map") {
                val traces = remember(results, state.selected) {
                    results.sortedBy { it.osmId == state.selected }.map { trail ->
                        MapTrace(trail.vertices, if (state.selected == null || trail.osmId == state.selected) TraceStyle.LINE else TraceStyle.GUIDE)
                    }
                }
                val bounds = remember(results, state.selected, state.center) {
                    val focusOn = results.firstOrNull { it.osmId == state.selected }?.let { listOf(it) } ?: results
                    routeBounds(focusOn.flatMap { t -> t.vertices.map { it.coordinate } })
                        ?: state.center?.let { RouteBounds(it.lon - 0.05, it.lon + 0.05, it.lat + 0.05, it.lat - 0.05) }
                }
                RasterMap(
                    traces, bounds,
                    Modifier.fillMaxWidth().height(280.dp).clip(RoundedCornerShape(22.dp)).scaleUp("discover-map"),
                    position = state.center.takeIf { state.place == null },
                )
            }
            item("status") { StatusLine(state, results.size) { vm.search() } }
            items(results, key = { it.osmId }) { trail ->
                val name = display(trail)
                val isSaved = saved.any { it.matches(trail, name) }
                TrailCard(
                    trail, name, miles, isSaved, selected = state.selected == trail.osmId,
                    estimateSeconds = remember(trail, overview.sessions) {
                        estimateTrail(trail.distanceM, trail.ascentM, trail.category.typeId, overview.sessions.map { it.session }).let { it.seconds to it.difficulty }
                    },
                    onSelect = { vm.select(trail.osmId) },
                    onSave = { saveAnd(trail, follow = false) },
                    onFollow = { saveAnd(trail, follow = true) },
                    onOpen = { openUrl(context, trail.osmUrl) },
                )
            }
            item("other-apps") {
                DACard(Modifier.fillMaxWidth().scaleUp("discover-other")) {
                    Text(stringResource(R.string.discover_other_apps_title), style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(stringResource(R.string.discover_other_apps_body), color = DA.text2, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    TextButton({
                        try { picker.launch(arrayOf("*/*")) } catch (_: ActivityNotFoundException) { gpx.fail(appString(R.string.gpx_error_unreadable)) }
                    }) { Text(stringResource(R.string.discover_import_gpx), color = DA.volt) }
                }
            }
            item("attribution") {
                Text(stringResource(R.string.discover_attribution), color = DA.muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    val counts = remember(overview.sessions) { overview.sessions.groupingBy { it.session.typeId }.eachCount() }
    GpxImportDialog(
        state = importState,
        types = overview.types,
        defaultType = remember(overview.types, counts) { defaultImportType(overview.types, counts) },
        miles = miles,
        onDismiss = gpx::dismiss,
        onSave = { asTrail, name, type, start, duration ->
            gpx.save(asTrail, name, type, start, duration) { done ->
                when (done) {
                    is GpxImported.Session -> nav.sessionDetail(done.id)
                    GpxImported.Trail -> nav.to(Routes.Trails)
                }
            }
        },
    )
}

private fun TrailCategory.label() = when (this) {
    TrailCategory.Hiking -> R.string.discover_hiking
    TrailCategory.Running -> R.string.discover_running
    TrailCategory.Cycling -> R.string.discover_cycling
    TrailCategory.Rides -> R.string.discover_rides
}

@Composable
private fun StatusLine(state: DiscoverState, count: Int, retry: () -> Unit) {
    val text = when (val s = state.status) {
        DiscoverStatus.Idle -> null
        DiscoverStatus.Loading -> stringResource(R.string.discover_searching)
        DiscoverStatus.NoLocation -> stringResource(R.string.discover_no_location)
        DiscoverStatus.PlaceNotFound -> stringResource(R.string.discover_place_none)
        is DiscoverStatus.Failed -> stringResource(
            when (s.kind) {
                TrailSearchException.Kind.Offline -> R.string.discover_offline
                TrailSearchException.Kind.Busy -> R.string.discover_busy
                TrailSearchException.Kind.Failed -> R.string.discover_failed
            },
        )
        is DiscoverStatus.Results -> when {
            count > 0 -> stringResource(R.string.discover_found, count)
            state.category == TrailCategory.Rides -> stringResource(R.string.discover_rides_none)
            else -> stringResource(R.string.discover_none)
        }
    }
    if (state.status == DiscoverStatus.Idle) {
        DACard(Modifier.fillMaxWidth().scaleUp("discover-intro")) {
            Text(stringResource(R.string.discover_intro_title), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.discover_intro_body), color = DA.text2)
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (state.status == DiscoverStatus.Loading) CircularProgressIndicator(Modifier.size(18.dp), color = DA.volt, strokeWidth = 2.dp)
        Column(Modifier.weight(1f)) {
            state.place?.let { Text(it.uppercase(), style = Eyebrow, color = DA.volt) }
            if (text != null) Text(text, color = DA.text2, style = MaterialTheme.typography.bodyMedium)
        }
        if (state.status is DiscoverStatus.Failed) TextButton(retry) { Text(stringResource(R.string.discover_retry), color = DA.volt) }
    }
}

@Composable
private fun TrailCard(
    trail: DiscoveredTrail,
    name: String,
    miles: Boolean,
    saved: Boolean,
    selected: Boolean,
    estimateSeconds: Pair<Int, TrailDifficulty>,
    onSelect: () -> Unit,
    onSave: () -> Unit,
    onFollow: () -> Unit,
    onOpen: () -> Unit,
) {
    DACard(Modifier.fillMaxWidth().scaleUp("discover-${trail.osmId}"), onClick = onSelect) {
        Text(name, style = MaterialTheme.typography.titleLarge, color = if (selected) DA.volt else DA.text)
        val away = if (trail.awayM < 150) stringResource(R.string.discover_here)
        else stringResource(R.string.discover_away, formatDistance(trail.awayM, miles))
        Text(listOfNotNull(formatDistance(trail.distanceM, miles), trail.network?.uppercase(), away).joinToString(" · "), color = DA.text2)
        Spacer(Modifier.height(6.dp))
        val difficulty = trail.difficulty ?: estimateSeconds.second
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val (label, tint) = when (difficulty) {
                TrailDifficulty.Easy -> R.string.trails_difficulty_easy to DA.good
                TrailDifficulty.Moderate -> R.string.trails_difficulty_moderate to DA.sky
                TrailDifficulty.Hard -> R.string.trails_difficulty_hard to DA.sunrise
                TrailDifficulty.Strenuous -> R.string.trails_difficulty_strenuous to DA.bad
            }
            Text(
                stringResource(label), style = MaterialTheme.typography.labelMedium, color = tint,
                modifier = Modifier.clip(CircleShape).background(tint.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp),
            )
            Text(stringResource(R.string.trails_estimate, formatDuration(estimateSeconds.first)), style = MaterialTheme.typography.bodySmall, color = DA.text2)
        }
        trail.description?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = DA.text2, maxLines = 3)
        }
        if (trail.vertices.count { !it.connects } > 1) {
            Text(stringResource(R.string.discover_gaps), style = MaterialTheme.typography.bodySmall, color = DA.muted)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onFollow,
                colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
            ) { Text(stringResource(R.string.discover_follow)) }
            TextButton(onSave, enabled = !saved, modifier = Modifier.pop(saved)) {
                Text(stringResource(if (saved) R.string.discover_saved else R.string.discover_save), color = if (saved) DA.muted else DA.volt)
            }
            TextButton(onOpen) { Text(stringResource(R.string.discover_open_osm), color = DA.text2, maxLines = 1) }
        }
    }
}

private fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
    }
}

private fun hasLocation(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/** The freshest last-known fix, or a one-off current fix on Android 11+ when none is cached. */
@SuppressLint("MissingPermission")
private fun lastLocation(context: Context, done: (RouteCoordinate?) -> Unit) {
    if (!hasLocation(context)) { done(null); return }
    val manager = context.getSystemService(LocationManager::class.java) ?: run { done(null); return }
    val known = runCatching { manager.getProviders(true) }.getOrDefault(emptyList())
        .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull(Location::getTime)
    if (known != null && System.currentTimeMillis() - known.time < 30 * 60_000L) {
        done(RouteCoordinate(known.latitude, known.longitude)); return
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { runCatching { manager.isProviderEnabled(it) }.getOrDefault(false) }
        if (provider != null) {
            // getCurrentLocation never calls back once cancelled, so the timeout answers instead.
            var answered = false
            fun answer(fix: Location?) {
                if (answered) return
                answered = true
                done((fix ?: known)?.let { RouteCoordinate(it.latitude, it.longitude) })
            }
            val cancel = android.os.CancellationSignal()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ cancel.cancel(); answer(null) }, 15_000)
            try {
                manager.getCurrentLocation(provider, cancel, ContextCompat.getMainExecutor(context)) { fix -> answer(fix) }
                return
            } catch (_: Exception) {
            }
        }
    }
    done(known?.let { RouteCoordinate(it.latitude, it.longitude) })
}

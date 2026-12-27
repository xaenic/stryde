package com.dailyactive.ui.routes

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dailyactive.R
import com.dailyactive.data.SavedTrail
import com.dailyactive.data.TrailDao
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.RouteHistory
import com.dailyactive.domain.closeLoop
import com.dailyactive.domain.deleteWaypoint
import com.dailyactive.domain.estimateTrail
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.insertWaypoint
import com.dailyactive.domain.isLoop
import com.dailyactive.domain.moveWaypoint
import com.dailyactive.domain.outAndBack
import com.dailyactive.domain.plannedVertices
import com.dailyactive.domain.routeBounds
import com.dailyactive.domain.routeLength
import com.dailyactive.domain.waypointsOf
import com.dailyactive.domain.withWaypoint
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.CardTone
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.tabular
import com.dailyactive.ui.components.tint
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.i18n.appString
import com.dailyactive.ui.log.ActivityPickerSheet
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.session.SessionSnacks
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.pressClickable
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

private const val FALLBACK_TYPE = "hiking"

/** The Trails screen's "Plan a route" button. */
internal val PlanRouteIcon get() = Icons.Rounded.Route

/** The plan being edited. It lives in a ViewModel so a rotation keeps every point and the undo history. */
private class RouteBuilderModel(
    private val dao: TrailDao,
    private val app: Context,
    private val appScope: CoroutineScope,
    trailId: Long,
) : ViewModel(), PlannerEdits {
    val history = MutableStateFlow(RouteHistory())
    /** The trail being edited, or null for a new route. */
    val original = MutableStateFlow<SavedTrail?>(null)
    val ready = MutableStateFlow(trailId == 0L)
    val typeId = MutableStateFlow<String?>(null)
    val camera = MutableStateFlow<PlannerCamera?>(null)
    private var beforeDrag: List<RouteCoordinate>? = null

    init {
        viewModelScope.launch {
            camera.value = lastCamera(app)
            if (trailId != 0L) {
                val trail = try {
                    dao.observe(trailId).first()
                } catch (_: android.database.sqlite.SQLiteException) {
                    null
                }
                if (trail != null) {
                    val points = withContext(Dispatchers.Default) { runCatching { waypointsOf(trail.route()) }.getOrDefault(emptyList()) }
                    original.value = trail
                    typeId.value = trail.typeId
                    history.value = RouteHistory(points)
                }
            }
            ready.value = true
        }
    }

    private fun edit(change: (List<RouteCoordinate>) -> List<RouteCoordinate>) {
        history.value = history.value.let { it.commit(change(it.present)) }
    }

    override fun add(point: RouteCoordinate) = edit { it.withWaypoint(point) }
    override fun insert(index: Int, point: RouteCoordinate) = edit { it.insertWaypoint(index, point) }
    override fun delete(index: Int) = edit { it.deleteWaypoint(index) }
    override fun dragStart() { beforeDrag = history.value.present }
    override fun drag(index: Int, point: RouteCoordinate) {
        history.value = history.value.let { it.preview(it.present.moveWaypoint(index, point)) }
    }
    override fun dragEnd() {
        val before = beforeDrag ?: return
        beforeDrag = null
        history.value = history.value.settle(before)
    }
    override fun cameraMoved(camera: PlannerCamera) {
        this.camera.value = camera
        // The app's scope: leaving the screen pauses the map after this ViewModel may be gone.
        appScope.launch { saveCamera(app, camera) }
    }

    fun undo() { history.value = history.value.undo() }
    fun redo() { history.value = history.value.redo() }
    fun closeLoop() = edit { it.closeLoop() }
    fun outAndBack() = edit { it.outAndBack() }

    /** Writes the plan over the trail it came from, or as a new trail. True when it was saved. */
    suspend fun save(name: String, type: String): Boolean {
        val points = history.value.present
        val routeJson = withContext(Dispatchers.Default) { Json.encodeToString(plannedVertices(points)) }
        val trail = SavedTrail(
            id = original.value?.id ?: 0,
            name = name.trim().take(80),
            typeId = type,
            distanceM = routeLength(points),
            // Straight lines on a map say nothing about climbing.
            elevationGainM = null,
            routeJson = routeJson,
        )
        return try {
            if (trail.id != 0L) dao.update(trail) else markPlanned(app, dao.insert(trail))
            original.value = trail
            true
        } catch (exception: Exception) {
            if (exception is CancellationException) throw exception
            false
        }
    }
}

@Composable
fun RouteBuilderScreen(nav: Nav, trailId: Long) {
    val context = LocalContext.current.applicationContext
    val vm = graphViewModel(key = "route-builder-$trailId") { RouteBuilderModel(it.db.trails(), context, it.scope, trailId) }
    val history by vm.history.collectAsStateWithLifecycle()
    val original by vm.original.collectAsStateWithLifecycle()
    val ready by vm.ready.collectAsStateWithLifecycle()
    val chosenType by vm.typeId.collectAsStateWithLifecycle()
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles
    val points = history.present

    val types = overview.enabledTypes.filter { it.tracksDistance }
    val recentType = remember(overview.sessions) {
        overview.sessions.asSequence().map { it.session }.sortedByDescending { it.startAt }
            .map { it.typeId }.firstOrNull { id -> types.any { it.id == id } }
    }
    val typeId = chosenType ?: recentType ?: types.firstOrNull { it.id == FALLBACK_TYPE }?.id ?: types.firstOrNull()?.id ?: FALLBACK_TYPE
    val type = overview.typesById[typeId]

    var focusId by rememberSaveable { mutableIntStateOf(0) }
    var focus by remember { mutableStateOf<PlannerFocus?>(null) }
    var me by remember { mutableStateOf<RouteCoordinate?>(null) }
    var placed by rememberSaveable { mutableStateOf(false) }
    // First view: the trail being edited, else the last area looked at, else where the phone is.
    // After a rotation the map is new, so it goes back to where it was.
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        val bounds = routeBounds(points)
        val camera = vm.camera.value
        focus = if (!placed) {
            placed = true
            when {
                bounds != null -> PlannerFocus(++focusId, bounds = bounds)
                camera != null -> PlannerFocus(++focusId, center = camera.center, zoom = camera.zoom)
                else -> lastKnown(context)?.let { me = it; PlannerFocus(++focusId, center = it, zoom = 14.0) }
            }
        } else when {
            camera != null -> PlannerFocus(++focusId, center = camera.center, zoom = camera.zoom)
            bounds != null -> PlannerFocus(++focusId, bounds = bounds)
            else -> null
        }
    }

    fun centerOnMe() {
        val here = lastKnown(context)
        if (here == null) {
            SessionSnacks.message(appString(R.string.routes_no_location))
            return
        }
        me = here
        focus = PlannerFocus(++focusId, center = here, zoom = 15.0)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.any { it }) centerOnMe() else SessionSnacks.message(appString(R.string.routes_no_location))
    }

    var picking by rememberSaveable { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    var saved by rememberSaveable { mutableStateOf(false) }
    val dirty = history.canUndo && !saved
    BackHandler(enabled = dirty) { leaving = true }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp).slideUp("route-builder-bar"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton({ if (dirty) leaving = true else nav.back() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back))
            }
            Text(
                stringResource(if (original != null) R.string.routes_edit_title else R.string.routes_plan),
                Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
            )
            IconButton({
                if (hasLocation(context)) centerOnMe()
                else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }) { Icon(Icons.Rounded.MyLocation, stringResource(R.string.routes_center_on_me), tint = DA.sky) }
        }
        PlannerMap(points, focus, me, vm, Modifier.fillMaxWidth().weight(1f))
        PlanPanel(
            points = points,
            history = history,
            typeName = type?.name ?: stringResource(R.string.log_pick_activity),
            type = type,
            typeId = typeId,
            miles = miles,
            sessions = overview.sessions.map { it.session },
            onPick = { picking = true },
            onUndo = vm::undo,
            onRedo = vm::redo,
            onLoop = vm::closeLoop,
            onOutAndBack = vm::outAndBack,
            onSave = { naming = true },
        )
    }

    if (picking) {
        ActivityPickerSheet(types, typeId, { vm.typeId.value = it.id; picking = false }) { picking = false }
    }
    if (naming) {
        NameRouteDialog(original?.name.orEmpty(), dismiss = { naming = false }) { name ->
            val ok = vm.save(name, typeId)
            if (ok) {
                saved = true
                naming = false
                SessionSnacks.message(appString(R.string.trails_saved_trail, name.trim()))
                nav.back()
            }
            ok
        }
    }
    if (leaving) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text(stringResource(R.string.routes_discard_title)) },
            text = { Text(stringResource(R.string.routes_discard_body)) },
            dismissButton = { TextButton({ leaving = false }) { Text(stringResource(R.string.routes_keep_editing)) } },
            confirmButton = { TextButton({ leaving = false; saved = true; nav.back() }) { Text(stringResource(R.string.routes_discard)) } },
        )
    }
}

@Composable
private fun PlanPanel(
    points: List<RouteCoordinate>,
    history: RouteHistory,
    typeName: String,
    type: com.dailyactive.data.ActivityType?,
    typeId: String,
    miles: Boolean,
    sessions: List<com.dailyactive.data.Session>,
    onPick: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onLoop: () -> Unit,
    onOutAndBack: () -> Unit,
    onSave: () -> Unit,
) {
    val meters = remember(points) { routeLength(points) }
    val estimate = remember(meters, typeId, sessions) { estimateTrail(meters, null, typeId, sessions) }
    val canSave = points.size >= 2 && meters > 0
    DACard(Modifier.fillMaxWidth().padding(12.dp).slideUp("route-panel"), tone = CardTone.Hero) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .pressClickable(onClickLabel = stringResource(R.string.log_change_activity), onClick = onPick)
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ActivityBadge(type, size = 32.dp, modifier = Modifier.pop(typeId))
                Spacer(Modifier.width(10.dp))
                Text(typeName, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = type?.tint ?: DA.text)
                Icon(Icons.Rounded.ExpandMore, stringResource(R.string.log_change_activity), tint = DA.text2)
            }
            Row(Modifier.fillMaxWidth()) {
                Figure(stringResource(R.string.routes_distance), formatDistance(meters, miles), Modifier.weight(1.2f))
                Figure(stringResource(R.string.routes_points), points.size.toString(), Modifier.weight(0.8f))
                Figure(
                    stringResource(R.string.routes_time),
                    if (canSave) formatDuration(estimate.seconds) else "—",
                    Modifier.weight(1f),
                )
            }
            Text(
                when {
                    points.isEmpty() -> stringResource(R.string.routes_hint_empty)
                    points.size == 1 -> stringResource(R.string.routes_hint_edit)
                    estimate.personalSessions > 0 ->
                        pluralStringResource(R.plurals.trails_estimate_personal, estimate.personalSessions, estimate.personalSessions)
                    else -> stringResource(R.string.trails_estimate_typical)
                },
                style = MaterialTheme.typography.bodySmall, color = DA.text2,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onUndo, enabled = history.canUndo) {
                    Icon(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.routes_undo))
                }
                IconButton(onRedo, enabled = history.canRedo) {
                    Icon(Icons.AutoMirrored.Rounded.Redo, stringResource(R.string.routes_redo))
                }
                Spacer(Modifier.weight(1f))
                TextButton(onLoop, enabled = points.size >= 2 && !points.isLoop()) { Text(stringResource(R.string.routes_close_loop)) }
                TextButton(onOutAndBack, enabled = points.size >= 2) { Text(stringResource(R.string.routes_out_and_back)) }
            }
            Button(
                onSave, Modifier.fillMaxWidth(), enabled = canSave,
                colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
            ) { Text(stringResource(R.string.routes_save)) }
        }
    }
}

@Composable
private fun Figure(label: String, value: String, modifier: Modifier) {
    Column(modifier) {
        Text(value, style = MaterialTheme.typography.titleLarge.tabular(), maxLines = 1)
        Text(label.uppercase(), style = Eyebrow, color = DA.text2)
    }
}

@Composable
private fun NameRouteDialog(initial: String, dismiss: () -> Unit, save: suspend (String) -> Boolean) {
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(initial) }
    var writing by remember { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!writing) dismiss() },
        title = { Text(stringResource(R.string.routes_name_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it.take(80) },
                label = { Text(stringResource(R.string.trails_trail_name)) },
                singleLine = true,
                enabled = !writing,
                isError = error,
                supportingText = if (error) ({ Text(stringResource(R.string.trails_couldnt_save)) }) else null,
            )
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && !writing,
                onClick = {
                    writing = true
                    error = false
                    scope.launch {
                        error = !save(name)
                        writing = false
                    }
                },
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(dismiss, enabled = !writing) { Text(stringResource(R.string.action_cancel)) } },
    )
}

private fun hasLocation(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

/** The freshest fix any provider still holds. Planning needs a rough area, not a live GPS lock. */
@SuppressLint("MissingPermission")
private fun lastKnown(context: Context): RouteCoordinate? {
    if (!hasLocation(context)) return null
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    return runCatching { manager.getProviders(true) }.getOrDefault(emptyList())
        .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
        .maxByOrNull(Location::getTime)
        ?.let { RouteCoordinate(it.latitude, it.longitude) }
        ?.takeIf { it.usable }
}

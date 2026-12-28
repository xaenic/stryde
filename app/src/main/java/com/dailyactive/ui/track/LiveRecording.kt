package com.dailyactive.ui.track

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.coach.LivePaceBand
import com.dailyactive.data.routeVertex
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatElevation
import com.dailyactive.domain.liveHeading
import com.dailyactive.domain.routeBounds
import com.dailyactive.domain.sheetSettle
import com.dailyactive.platform.tracking.LiveTrack
import com.dailyactive.platform.tracking.Tracking
import com.dailyactive.platform.tracking.trackingClock
import com.dailyactive.platform.tracking.trackingRate
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.map.MapStyleButton
import com.dailyactive.ui.map.MapTrace
import com.dailyactive.ui.map.RasterMap
import com.dailyactive.ui.map.TraceStyle
import com.dailyactive.ui.map.TrailGuide
import com.dailyactive.ui.map.sample
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.launch
import com.dailyactive.ui.pins.tap

/** How many of the newest points the heading looks at; enough to cover the arrow's 8 m minimum. */
private const val HEADING_POINTS = 24

/**
 * The Strava-style recording view: the map fills the screen, the route grows in volt behind an
 * arrow that points where the user is heading, and a draggable sheet holds the numbers and the
 * controls. Panning stops auto-follow until "Re-center" is tapped.
 *
 * [heartRate] is shown when a live source provides it; LiveTrack doesn't carry one yet.
 */
@Composable
internal fun LiveRecordingScreen(
    nav: Nav,
    track: LiveTrack,
    guide: TrailGuide?,
    miles: Boolean,
    onShowStats: () -> Unit,
    heartRate: Int? = null,
) {
    val dao = appGraph().db.tracks()
    val points by remember(dao) { dao.observeStaged() }.collectAsStateWithLifecycle(emptyList())
    val route = guide?.route.orEmpty()
    val live = remember(points) { MapTrace(points.map { it.routeVertex() }, TraceStyle.LINE) }
    val ghost = com.dailyactive.ui.ghost.rememberGhostMap()
    // A followed trail draws its own guide; otherwise the ghost's route is the line to follow.
    val guideTrace = remember(route, ghost.trace) { if (route.isNotEmpty()) MapTrace(route, TraceStyle.GUIDE) else ghost.trace }
    val traces = remember(guideTrace, live) { listOfNotNull(guideTrace, live) }
    val ghostMarkers = remember(ghost.marker) { listOfNotNull(ghost.marker) }
    val heading = remember(points) { liveHeading(points.takeLast(HEADING_POINTS).map { it.sample() }) }
    val guideBounds = remember(route) { routeBounds(route.map { it.coordinate }) }
    val firstPosition = points.firstOrNull()?.let { RouteCoordinate(it.lat, it.lon) }
    val bounds = remember(guideBounds, firstPosition) { guideBounds ?: routeBounds(listOfNotNull(firstPosition)) }
    var follow by rememberSaveable { mutableStateOf(true) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var peekPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val pinSet = com.dailyactive.ui.pins.rememberLivePinSet(route)
    val pinSheet = com.dailyactive.ui.pins.rememberPinSheet()

    Box(Modifier.fillMaxSize().background(DA.bg)) {
        RasterMap(
            traces, bounds, Modifier.fillMaxSize(),
            position = track.position, follow = follow, heading = heading, markers = ghostMarkers,
            zoomButtons = false, onUserMove = { follow = false },
            chrome = PaddingValues(bottom = with(density) { peekPx.toDp() }),
            look = com.dailyactive.ui.map.rememberPositionLook(track.typeId),
            pins = pinSet.mapPins, onPinTap = { pinSet.tap(it, pinSheet, null) },
        )
        TopBar(nav, track, onShowStats)
        StatsSheet(
            expanded = expanded,
            onExpandedChange = { expanded = it },
            onPeekMeasured = { peekPx = it },
            floating = {
                val show = !follow && track.position != null
                if (show) FilledIconButton(
                    { follow = true }, Modifier.size(52.dp).pop(follow),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = DA.bg.copy(alpha = 0.9f), contentColor = DA.volt),
                ) { Icon(Icons.Rounded.MyLocation, stringResource(R.string.maps_recenter)) }
            },
            peek = { PrimaryStats(track, miles); Controls(track) },
            more = { MoreStats(track, guide, miles, heartRate) },
        )
        com.dailyactive.ui.pins.LivePinSheet(pinSheet)
    }
}

@Composable
private fun TopBar(nav: Nav, track: LiveTrack, onShowStats: () -> Unit) {
    val glass = IconButtonDefaults.iconButtonColors(containerColor = DA.bg.copy(alpha = 0.78f), contentColor = DA.text)
    Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton({ nav.back() }, colors = glass) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
            StatusPill(track, Modifier.weight(1f, fill = false))
            Spacer(Modifier.weight(1f))
            com.dailyactive.ui.pins.DropPinButton(track)
            MapStyleButton()
            IconButton(onShowStats, colors = glass) { Icon(Icons.Rounded.QueryStats, stringResource(R.string.maps_show_stats)) }
            com.dailyactive.ui.safety.SafetyMenuButton(glass)
        }
        GpsSignalBadge(track, Modifier.padding(top = 6.dp, start = 4.dp).slideUp("gps-signal"))
        MotionOffer(track, Modifier.padding(top = 8.dp))
        com.dailyactive.ui.ghost.GhostPill(Modifier.padding(top = 6.dp, start = 4.dp))
        com.dailyactive.ui.ghost.GhostOffer(Modifier.padding(top = 8.dp))
        if (track.position == null) {
            Text(
                stringResource(R.string.map_waiting_for_gps),
                Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp).clip(CircleShape)
                    .background(DA.bg.copy(alpha = 0.85f)).padding(horizontal = 14.dp, vertical = 6.dp).slideUp("waiting-gps"),
                style = MaterialTheme.typography.labelLarge, color = DA.sunrise,
            )
        }
    }
}

@Composable
private fun StatusPill(track: LiveTrack, modifier: Modifier) {
    val state = recordingState(track)
    val tint = if (state == RecordingState.RECORDING) DA.volt else DA.sunrise
    Row(
        modifier.clip(CircleShape).background(DA.bg.copy(alpha = 0.85f)).padding(horizontal = 12.dp, vertical = 8.dp).pop(state),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(8.dp).background(tint, CircleShape))
        Text(state.label(), style = Eyebrow, color = tint, maxLines = 1)
    }
}

internal enum class RecordingState { RECORDING, PAUSED, AUTO_PAUSED, SAVING }

internal fun recordingState(track: LiveTrack) = when {
    track.saving -> RecordingState.SAVING
    track.paused -> RecordingState.PAUSED
    track.stats.autoPaused -> RecordingState.AUTO_PAUSED
    else -> RecordingState.RECORDING
}

@Composable
internal fun RecordingState.label(): String = when (this) {
    RecordingState.RECORDING -> stringResource(R.string.maps_recording)
    RecordingState.PAUSED -> stringResource(R.string.maps_paused)
    RecordingState.AUTO_PAUSED -> stringResource(R.string.track_auto_paused)
    RecordingState.SAVING -> stringResource(R.string.track_saving)
}

/**
 * A bottom sheet that peeks with [peek] and drags up to reveal [more]. It moves only by
 * translation, and [expanded] is saveable by the caller so rotation keeps it where it was.
 */
@Composable
private fun StatsSheet(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    onPeekMeasured: (Int) -> Unit,
    floating: @Composable () -> Unit,
    peek: @Composable () -> Unit,
    more: @Composable () -> Unit,
) {
    val speed = LocalSpeed.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val navPx = WindowInsets.navigationBars.getBottom(density)
    var morePx by remember { mutableIntStateOf(0) }
    // Collapsed, the "more" section slides below the screen except its top inset spacer, which
    // keeps the controls clear of the gesture bar.
    val collapsed = (morePx - navPx).coerceAtLeast(0).toFloat()
    val offset = remember { Animatable(0f) }
    var measured by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(expanded, collapsed) {
        if (dragging || morePx == 0) return@LaunchedEffect
        val target = if (expanded) 0f else collapsed
        if (!measured || speed == 0f) offset.snapTo(target)
        else offset.animateTo(target, tween(speed.ms(320), easing = MoveEasing))
        measured = true
    }
    val drag = rememberDraggableState { delta ->
        scope.launch { offset.snapTo((offset.value + delta).coerceIn(0f, collapsed)) }
    }
    val toggleLabel = stringResource(if (expanded) R.string.maps_collapse_stats else R.string.maps_expand_stats)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val maxSheet = maxHeight * 0.88f
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = maxSheet)
                .graphicsLayer { translationY = offset.value },
        ) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), contentAlignment = Alignment.CenterEnd) { floating() }
            Column(
                Modifier.fillMaxWidth().weight(1f, fill = false)
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(DA.surface)
                    .draggable(
                        drag, Orientation.Vertical,
                        onDragStarted = { dragging = true },
                        onDragStopped = { velocity ->
                            dragging = false
                            val target = sheetSettle(offset.value, velocity, collapsed)
                            onExpandedChange(target == 0f)
                            if (speed == 0f) offset.snapTo(target)
                            else offset.animateTo(target, tween(speed.ms(260), easing = EnterEasing))
                        },
                    ),
            ) {
                Column(
                    Modifier.fillMaxWidth().onSizeChanged { onPeekMeasured(it.height + navPx) }.padding(horizontal = 20.dp),
                ) {
                    Box(
                        Modifier.fillMaxWidth().clickable(onClickLabel = toggleLabel) { onExpandedChange(!expanded) }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.width(40.dp).height(4.dp).clip(CircleShape).background(DA.line))
                    }
                    peek()
                }
                Column(
                    Modifier.fillMaxWidth().weight(1f, fill = false).onSizeChanged { morePx = it.height }
                        .verticalScroll(rememberScrollState())
                        .padding(top = with(density) { navPx.toDp() })
                        .navigationBarsPadding()
                        .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) { more() }
            }
        }
    }
}

@Composable
private fun PrimaryStats(track: LiveTrack, miles: Boolean) {
    val stats = track.stats
    val ride = track.typeId in setOf("motorcycle", "cycling")
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        BigStat(trackingClock(stats.elapsedMs), stringResource(R.string.maps_time), Modifier.weight(1f))
        BigStat(formatDistance(stats.meters, miles), stringResource(R.string.home_distance), Modifier.weight(1f), DA.volt)
        BigStat(
            trackingRate(stats.currentSpeed, miles, ride),
            stringResource(if (ride) R.string.maps_speed else R.string.session_pace), Modifier.weight(1f), DA.sky,
        )
    }
}

@Composable
private fun BigStat(value: String, label: String, modifier: Modifier, color: Color = DA.text) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value, style = MaterialTheme.typography.headlineSmall, color = color, fontWeight = FontWeight.Bold,
            maxLines = 1, textAlign = TextAlign.Center,
        )
        Text(label.uppercase(), style = Eyebrow, maxLines = 1)
    }
}

@Composable
private fun Controls(track: LiveTrack) {
    val context = LocalContext.current
    val paused = track.paused || track.stats.autoPaused
    Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(
            { Tracking.togglePause(context) }, Modifier.weight(1f).height(58.dp).pop(paused),
            enabled = !track.saving,
            colors = if (paused) ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk)
            else ButtonDefaults.buttonColors(containerColor = DA.surface3, contentColor = DA.text),
        ) {
            Icon(if (paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause, null)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(if (paused) R.string.action_resume else R.string.action_pause))
        }
        HoldStopButton(Modifier.weight(1f), !track.saving, stringResource(R.string.maps_hold_to_finish)) { Tracking.stop(context) }
    }
}

@Composable
private fun MoreStats(track: LiveTrack, guide: TrailGuide?, miles: Boolean, heartRate: Int?) {
    val context = LocalContext.current
    val stats = track.stats
    val ride = track.typeId in setOf("motorcycle", "cycling")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SmallStat(trackingRate(stats.averageSpeed, miles, ride), stringResource(if (ride) R.string.maps_avg_speed else R.string.maps_avg_pace), Modifier.weight(1f), DA.volt)
        SmallStat(trackingClock((stats.movingSeconds * 1000).toLong()), stringResource(R.string.track_moving_time), Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SmallStat(stats.elevationGain?.let { formatElevation(it, miles) } ?: "—", stringResource(R.string.track_elevation_gain), Modifier.weight(1f), DA.good)
        if (heartRate != null) {
            SmallStat(stringResource(R.string.maps_bpm, heartRate), stringResource(R.string.maps_heart_rate), Modifier.weight(1f), DA.ember)
        } else {
            Box(Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).background(DA.surface2).padding(14.dp)) { GpsAccuracy(track) }
        }
    }
    guide?.let { TrailProgressLine(it, miles) }
    if (track.targetPace != null) LivePaceBand(track)
    AutoPauseCard(track.autoPause, !track.saving) { Tracking.toggleAutoPause(context) }
    track.error?.let { Text(it, color = DA.bad) }
    DiscardRecordingButton(track)
}

@Composable
private fun SmallStat(value: String, label: String, modifier: Modifier, accent: Color = DA.text) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(DA.surface2).padding(14.dp)) {
        Text(value, style = MaterialTheme.typography.titleLarge, color = accent, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = DA.muted, maxLines = 1)
    }
}

@Composable
private fun TrailProgressLine(guide: TrailGuide, miles: Boolean) {
    Column {
        Text(guide.name, style = MaterialTheme.typography.titleMedium, color = DA.volt)
        val current = guide.progress
        val label = if (current == null) stringResource(R.string.map_trail_distance, formatDistance(guide.distance, miles)) else {
            val percent = (100 * current.meters / guide.distance).toInt().coerceIn(0, 100)
            stringResource(R.string.map_trail_progress, formatDistance(current.meters, miles), formatDistance(guide.distance, miles), percent) +
                if (current.offRoute) stringResource(R.string.map_off_trail) else ""
        }
        Text(label, style = MaterialTheme.typography.bodySmall, color = DA.text2)
    }
}

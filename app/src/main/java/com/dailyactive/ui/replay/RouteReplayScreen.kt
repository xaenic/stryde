package com.dailyactive.ui.replay

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.domain.ReplayFrame
import com.dailyactive.domain.ReplaySpeed
import com.dailyactive.domain.ReplayTimeline
import com.dailyactive.domain.RouteVertex
import com.dailyactive.domain.advanceReplay
import com.dailyactive.domain.bearing
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatElevation
import com.dailyactive.domain.replayDurationMs
import com.dailyactive.domain.splitsPassed
import com.dailyactive.domain.toMeters
import com.dailyactive.platform.tracking.trackingClock
import com.dailyactive.platform.tracking.trackingRate
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.map.MapMarker
import com.dailyactive.ui.map.MapMessage
import com.dailyactive.ui.map.MapStyleButton
import com.dailyactive.ui.map.MapTrace
import com.dailyactive.ui.map.MarkerKind
import com.dailyactive.ui.map.RasterMap
import com.dailyactive.ui.map.RouteAnalysis
import com.dailyactive.ui.map.paceColor
import com.dailyactive.ui.map.paceColors
import com.dailyactive.ui.map.rememberRouteAnalysis
import com.dailyactive.ui.map.ridesType
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.slideUp
import com.dailyactive.ui.components.tabular
import com.dailyactive.ui.pins.tap

/**
 * A Relive-style flyby of a recorded route: the pace-coloured line draws itself along the real
 * timeline (pauses skipped), squeezed into 10 to 30 seconds, while the camera follows the marker.
 * With motion off nothing plays by itself: the whole route shows and the bar moves the marker.
 */
@Composable
fun RouteReplayScreen(nav: Nav, sessionId: Long) {
    val graph = appGraph()
    val dao = graph.db.tracks()
    val points by remember(dao, sessionId) { dao.observe(sessionId) }.collectAsStateWithLifecycle(null)
    val session by remember(graph, sessionId) { graph.sessions.observe(sessionId) }.collectAsStateWithLifecycle(null)
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles
    val analysis = rememberRouteAnalysis(points, miles)
    val timeline = remember(analysis) { analysis?.let { a -> ReplayTimeline(a.profile.samples, a.points.map { it.time }) } }
    val photoPaths = remember(session?.photos) { session?.photos.orEmpty().sortedBy { it.sortOrder }.map { it.path } }
    val pinSet = com.dailyactive.ui.pins.rememberSessionPinSet(sessionId, points, photoPaths)
    val pinSheet = com.dailyactive.ui.pins.rememberPinSheet()
    val viewer = com.dailyactive.ui.session.rememberPhotoViewer()
    Box(Modifier.fillMaxSize().background(DA.bg)) {
        val route = points
        when {
            route == null || (route.isNotEmpty() && (analysis == null || timeline == null)) ->
                MapMessage(stringResource(R.string.map_loading_route))
            analysis == null || timeline == null || timeline.isEmpty -> MapMessage(stringResource(R.string.map_no_route))
            else -> ReplayPlayer(
                analysis, timeline, ridesType(session?.session?.typeId), miles, session?.session?.typeId,
                pinSet.mapPins, { pinSet.tap(it, pinSheet, viewer) },
            )
        }
        TopBar(nav)
        com.dailyactive.ui.pins.ReadOnlyPinSheet(pinSheet)
        com.dailyactive.ui.session.PhotoViewer(viewer)
    }
}

@Composable
private fun TopBar(nav: Nav) {
    val glass = IconButtonDefaults.iconButtonColors(containerColor = DA.bg.copy(alpha = 0.78f), contentColor = DA.text)
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        IconButton({ nav.back() }, colors = glass) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
        Text(
            stringResource(R.string.replay_title),
            Modifier.clip(CircleShape).background(DA.bg.copy(alpha = 0.85f)).padding(horizontal = 14.dp, vertical = 8.dp),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.weight(1f))
        MapStyleButton()
    }
}

@Composable
private fun ReplayPlayer(
    analysis: RouteAnalysis,
    timeline: ReplayTimeline,
    ride: Boolean,
    miles: Boolean,
    typeId: String?,
    pins: List<com.dailyactive.ui.pins.MapPin> = emptyList(),
    onPinTap: ((com.dailyactive.ui.pins.MapPin) -> Unit)? = null,
) {
    val look = com.dailyactive.ui.map.rememberPositionLook(typeId)
    val motion = LocalSpeed.current > 0f
    var progress by rememberSaveable { mutableStateOf(0.0) }
    var playing by rememberSaveable { mutableStateOf(motion) }
    var rate by rememberSaveable { mutableStateOf(ReplaySpeed.X1) }
    var follow by rememberSaveable { mutableStateOf(true) }
    var panelPx by remember { mutableIntStateOf(0) }
    val duration = remember(timeline) { replayDurationMs(timeline.totalMeters) }

    LaunchedEffect(playing, rate, motion) {
        if (!playing) return@LaunchedEffect
        if (!motion) {
            playing = false
            return@LaunchedEffect
        }
        if (progress >= 1.0) progress = 0.0
        var last = withFrameMillis { it }
        while (progress < 1.0) {
            withFrameMillis { now ->
                progress = advanceReplay(progress, now - last, duration, rate)
                last = now
            }
        }
        playing = false
    }

    val frame = timeline.frameAt(progress * timeline.totalSeconds) ?: return
    val unit = toMeters(1.0, miles)
    val passed = splitsPassed(frame.meters, unit)
    val finished = progress >= 1.0
    val full = analysis.traces.first()
    // With motion off the route is simply there; otherwise it grows behind the marker.
    val trace = if (motion) remember(full, frame.index, frame.fraction) { partialTrace(full, frame) } else full
    val traces = remember(trace) { listOf(trace) }
    val markers = remember(analysis, passed, finished, motion) {
        if (!motion) analysis.markers else analysis.markers.filter {
            when (it.kind) {
                MarkerKind.START -> true
                MarkerKind.FINISH -> finished
                MarkerKind.SPLIT -> (it.label.toIntOrNull() ?: Int.MAX_VALUE) <= passed
                MarkerKind.GHOST -> true
            }
        }
    }
    val heading = remember(timeline, frame.index) { replayHeading(timeline, frame.index) }
    val density = LocalDensity.current

    Box(Modifier.fillMaxSize()) {
        // The camera moves every frame with the marker, so it must not glide (which would lag).
        CompositionLocalProvider(LocalSpeed provides 0f) {
            RasterMap(
                traces, analysis.bounds, Modifier.fillMaxSize(),
                position = frame.coordinate, follow = motion && follow, heading = heading,
                interactive = true, network = true, zoomButtons = false, markers = markers,
                onUserMove = { follow = false },
                fallback = { ReplayOutline(analysis, frame, motion, Modifier.fillMaxSize()) },
                chrome = PaddingValues(bottom = with(density) { panelPx.toDp() }),
                look = look,
                pins = pins, onPinTap = onPinTap,
            )
        }
        Column(
            Modifier.fillMaxWidth().statusBarsPadding().padding(top = 64.dp, start = 12.dp, end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LiveStats(timeline, frame, ride, miles)
            val split = analysis.splits.getOrNull(passed - 1)
            if (passed > 0 && split != null && split.complete) key(passed) {
                Text(
                    stringResource(R.string.replay_split, passed.toString(), trackingRate(split.speed, miles, ride)),
                    Modifier.slideUp("replay-split-$passed").pop(passed).clip(CircleShape).background(DA.bg.copy(alpha = 0.85f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge, color = DA.sunrise,
                )
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { panelPx = it.height },
        ) {
            if (motion && !follow) {
                FilledIconButton(
                    { follow = true }, Modifier.align(Alignment.End).padding(end = 16.dp, bottom = 10.dp).size(52.dp).pop(follow),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = DA.bg.copy(alpha = 0.9f), contentColor = DA.volt),
                ) { Icon(Icons.Rounded.MyLocation, stringResource(R.string.maps_recenter)) }
            }
            Controls(
                progress = progress, seconds = frame.seconds, total = timeline.totalSeconds,
                playing = playing, rate = rate, motion = motion,
                onScrub = {
                    playing = false
                    progress = it.toDouble()
                },
                onPlay = {
                    if (!playing && progress >= 1.0) progress = 0.0
                    follow = true
                    playing = !playing
                },
                onRestart = {
                    progress = 0.0
                    follow = true
                    if (motion) playing = true
                },
                onRate = { rate = rate.next() },
            )
        }
    }
}

@Composable
private fun LiveStats(timeline: ReplayTimeline, frame: ReplayFrame, ride: Boolean, miles: Boolean) {
    Row(
        Modifier.fillMaxWidth().slideUp("replay-stats").clip(RoundedCornerShape(20.dp)).background(DA.bg.copy(alpha = 0.88f))
            .padding(horizontal = 8.dp, vertical = 12.dp),
    ) {
        Stat(trackingClock((frame.seconds * 1000).toLong()), stringResource(R.string.maps_time), Modifier.weight(1f))
        Stat(formatDistance(frame.meters, miles), stringResource(R.string.home_distance), Modifier.weight(1f), DA.volt)
        Stat(
            trackingRate(timeline.speedAt(frame.seconds), miles, ride),
            stringResource(if (ride) R.string.maps_speed else R.string.session_pace), Modifier.weight(1f), DA.sky,
        )
        Stat(frame.altitude?.let { formatElevation(it, miles) } ?: "—", stringResource(R.string.replay_elevation), Modifier.weight(1f), DA.good)
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier, color: Color = DA.text) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            value, style = MaterialTheme.typography.titleMedium.tabular(), color = color, fontWeight = FontWeight.Bold,
            maxLines = 1, textAlign = TextAlign.Center,
        )
        Text(label.uppercase(), style = Eyebrow, maxLines = 1)
    }
}

@Composable
private fun Controls(
    progress: Double,
    seconds: Double,
    total: Double,
    playing: Boolean,
    rate: ReplaySpeed,
    motion: Boolean,
    onScrub: (Float) -> Unit,
    onPlay: () -> Unit,
    onRestart: () -> Unit,
    onRate: () -> Unit,
) {
    val position = stringResource(R.string.replay_position)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(DA.surface)
            .navigationBarsPadding().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
    ) {
        Slider(
            progress.toFloat(), onScrub,
            Modifier.fillMaxWidth().semantics { contentDescription = position },
            colors = SliderDefaults.colors(thumbColor = DA.volt, activeTrackColor = DA.volt, inactiveTrackColor = DA.surface3),
        )
        Row(Modifier.fillMaxWidth()) {
            Text(trackingClock((seconds * 1000).toLong()), style = MaterialTheme.typography.labelMedium.tabular(), color = DA.text2)
            Spacer(Modifier.weight(1f))
            Text(trackingClock((total * 1000).toLong()), style = MaterialTheme.typography.labelMedium.tabular(), color = DA.muted)
        }
        Spacer(Modifier.height(8.dp))
        if (!motion) {
            Text(
                stringResource(R.string.replay_motion_off), Modifier.fillMaxWidth().padding(bottom = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = DA.text2, textAlign = TextAlign.Center,
            )
        }
        Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        ) {
            IconButton(onRestart, Modifier.size(52.dp)) { Icon(Icons.Rounded.Replay, stringResource(R.string.replay_restart), tint = DA.text) }
            if (motion) {
                FilledIconButton(
                    onPlay, Modifier.size(64.dp).pop(playing),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                ) {
                    Icon(
                        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        stringResource(if (playing) R.string.replay_pause else R.string.replay_play),
                        Modifier.size(32.dp),
                    )
                }
                val label = "${rate.factor}x"
                val description = stringResource(R.string.replay_speed, label)
                TextButton(
                    onRate, Modifier.width(64.dp).height(52.dp).pop(rate).semantics { contentDescription = description },
                ) { Text(label, style = MaterialTheme.typography.titleMedium.tabular(), color = DA.volt) }
            }
        }
    }
}

/** The route up to the marker: whole legs behind it, and the leg it's on cut at its position. */
internal fun partialTrace(full: MapTrace, frame: ReplayFrame): MapTrace {
    val end = (frame.index + 1).coerceIn(0, full.vertices.size)
    val vertices = ArrayList<RouteVertex>(end + 1)
    vertices.addAll(full.vertices.subList(0, end))
    val speeds = ArrayList<Int>(end + 1)
    speeds.addAll(full.speeds.subList(0, end.coerceAtMost(full.speeds.size)))
    val next = full.vertices.getOrNull(end)
    if (next != null && frame.fraction > 0) {
        vertices.add(RouteVertex(frame.coordinate, next.connects))
        full.speeds.getOrNull(end)?.let(speeds::add)
    }
    return MapTrace(vertices, full.style, speeds)
}

/** Bearing along the route around [index], or null where it hasn't moved enough to tell. */
private fun replayHeading(timeline: ReplayTimeline, index: Int): Double? {
    val samples = timeline.samples
    if (samples.size < 2) return null
    val to = (index + 1).coerceAtMost(samples.lastIndex)
    var from = to
    while (from > 0 && timeline.meters[to] - timeline.meters[from] < 8.0) from--
    if (timeline.meters[to] - timeline.meters[from] < 2.0) return null
    return bearing(samples[from].coordinate, samples[to].coordinate)
}

/** The offline stand-in for the map: the outline drawn up to the marker on Canvas. */
@Composable
private fun ReplayOutline(analysis: RouteAnalysis, frame: ReplayFrame, motion: Boolean, modifier: Modifier) {
    val fractions = analysis.colouring.fractions
    val stops = paceColors()
    val outline = analysis.outline
    val marker = outline.project(frame.coordinate)
    val bg = DA.bg
    val ivory = DA.ivory
    val ghost = DA.surface3
    val start = DA.good
    val sky = DA.sky
    Canvas(modifier.padding(top = 140.dp, bottom = 180.dp)) {
        val inset = 16.dp.toPx()
        val side = minOf(size.width, size.height) - inset * 2
        if (side <= 0 || outline.isEmpty) return@Canvas
        val left = (size.width - side) / 2
        val top = (size.height - side) / 2
        fun at(x: Float, y: Float) = Offset(left + x * side, top + y * side)
        outline.sections.forEach { section ->
            for (i in 1..section.lastIndex) {
                val a = section[i - 1]
                val b = section[i]
                val drawn = !motion || b.index <= frame.index
                val colour = if (drawn) paceColor(fractions.getOrElse(b.index) { 0.5f }, stops) else ghost
                drawLine(bg, at(a.x, a.y), at(b.x, b.y), 6.dp.toPx(), StrokeCap.Round)
                drawLine(colour, at(a.x, a.y), at(b.x, b.y), 3.5.dp.toPx(), StrokeCap.Round)
            }
        }
        outline.sections.first().first().let { drawCircle(start, 5.dp.toPx(), at(it.x, it.y)) }
        val (x, y) = marker
        drawCircle(bg, 10.dp.toPx(), at(x, y))
        drawCircle(ivory, 8.dp.toPx(), at(x, y))
        drawCircle(sky, 6.dp.toPx(), at(x, y))
    }
}

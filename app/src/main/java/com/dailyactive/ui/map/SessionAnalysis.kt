package com.dailyactive.ui.map

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dailyactive.R
import com.dailyactive.data.TrackPoint
import com.dailyactive.domain.ChartSeries
import com.dailyactive.domain.PaceColouring
import com.dailyactive.domain.RouteBounds
import com.dailyactive.domain.RouteProfile
import com.dailyactive.domain.RouteSplit
import com.dailyactive.domain.distanceUnit
import com.dailyactive.domain.elevationSeries
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatElevation
import com.dailyactive.domain.fromMeters
import com.dailyactive.domain.paceColouring
import com.dailyactive.domain.routeBounds
import com.dailyactive.domain.routeSplits
import com.dailyactive.domain.scrubFraction
import com.dailyactive.domain.scrubMeters
import com.dailyactive.domain.speedSeries
import com.dailyactive.domain.splitBar
import com.dailyactive.domain.splitMarkers
import com.dailyactive.domain.RouteOutline
import com.dailyactive.domain.routeOutline
import com.dailyactive.domain.toMeters
import com.dailyactive.domain.valueAt
import com.dailyactive.platform.tracking.trackingRate
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

/** Everything the detail and full-screen maps draw, computed once off the main thread. */
internal class RouteAnalysis(
    val points: List<TrackPoint>,
    val profile: RouteProfile,
    val colouring: PaceColouring,
    val traces: List<MapTrace>,
    val bounds: RouteBounds?,
    val markers: List<MapMarker>,
    val splits: List<RouteSplit>,
    val elevation: ChartSeries,
    val speed: ChartSeries,
    val outline: RouteOutline,
    val miles: Boolean,
) {
    val hasRoute get() = points.size > 1 && profile.totalMeters > 0
}

internal fun analyseRoute(points: List<TrackPoint>, miles: Boolean): RouteAnalysis {
    val profile = RouteProfile(points.map { it.sample() })
    val trace = paceTrace(profile)
    val unit = toMeters(1.0, miles)
    val markers = buildList {
        splitMarkers(profile, unit).forEach { add(MapMarker(it.coordinate, MarkerKind.SPLIT, it.number.toString())) }
        profile.samples.firstOrNull()?.let { add(MapMarker(it.coordinate, MarkerKind.START)) }
        profile.samples.lastOrNull()?.takeIf { profile.samples.size > 1 }?.let { add(MapMarker(it.coordinate, MarkerKind.FINISH)) }
    }
    return RouteAnalysis(
        points, profile, paceColouring(profile.speeds), listOf(trace),
        routeBounds(trace.vertices.map { it.coordinate }), markers,
        if (profile.totalMeters > 0) routeSplits(profile, unit) else emptyList(),
        elevationSeries(profile), speedSeries(profile),
        routeOutline(trace.vertices, 600), miles,
    )
}

@Composable
internal fun rememberRouteAnalysis(points: List<TrackPoint>?, miles: Boolean): RouteAnalysis? {
    val analysis by produceState<RouteAnalysis?>(null, points, miles) {
        value = points?.takeIf { it.isNotEmpty() }?.let { withContext(Dispatchers.Default) { analyseRoute(it, miles) } }
    }
    return analysis
}

/** The hero/full-screen pace map with its markers and the scrub highlight. */
@Composable
internal fun AnalysisMap(
    analysis: RouteAnalysis,
    scrubMeters: Double?,
    modifier: Modifier,
    interactive: Boolean,
    pins: List<com.dailyactive.ui.pins.MapPin> = emptyList(),
    onPinTap: ((com.dailyactive.ui.pins.MapPin) -> Unit)? = null,
) {
    val highlight = remember(analysis, scrubMeters) { scrubMeters?.let { analysis.profile.coordinateAt(it) } }
    RasterMap(
        analysis.traces, analysis.bounds, modifier,
        interactive = interactive, network = true, markers = analysis.markers, highlight = highlight,
        fallback = { OutlineCanvas(analysis, scrubMeters, Modifier.fillMaxSize()) },
        pins = pins, onPinTap = onPinTap,
    )
}

/** The route alone on Canvas, pace-coloured: the offline fallback for the map. */
@Composable
internal fun OutlineCanvas(analysis: RouteAnalysis, scrubMeters: Double?, modifier: Modifier) {
    val fractions = analysis.colouring.fractions
    val stops = paceColors()
    val outline = analysis.outline
    val highlight = scrubMeters?.let { analysis.profile.coordinateAt(it) }?.let(outline::project)
    val bg = DA.bg
    val ivory = DA.ivory
    val start = DA.good
    val finish = DA.bad
    Canvas(modifier) {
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
                drawLine(bg, at(a.x, a.y), at(b.x, b.y), 6.dp.toPx(), StrokeCap.Round)
                drawLine(paceColor(fractions.getOrElse(b.index) { 0.5f }, stops), at(a.x, a.y), at(b.x, b.y), 3.5.dp.toPx(), StrokeCap.Round)
            }
        }
        outline.sections.first().first().let { drawCircle(start, 5.dp.toPx(), at(it.x, it.y)) }
        outline.sections.last().last().let {
            drawCircle(ivory, 5.dp.toPx(), at(it.x, it.y))
            drawCircle(finish, 2.5.dp.toPx(), at(it.x, it.y))
        }
        highlight?.let { (x, y) ->
            drawCircle(bg, 9.dp.toPx(), at(x, y))
            drawCircle(ivory, 7.dp.toPx(), at(x, y))
            drawCircle(bg, 3.dp.toPx(), at(x, y))
        }
    }
}

/** Slow-to-fast legend under a pace map. */
@Composable
internal fun PaceLegend(analysis: RouteAnalysis, ride: Boolean, modifier: Modifier = Modifier) {
    val stops = paceColors()
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column {
            Text(stringResource(R.string.track_slow), style = MaterialTheme.typography.labelSmall, color = DA.muted)
            Text(trackingRate(analysis.colouring.slow, analysis.miles, ride), style = MaterialTheme.typography.labelMedium, color = stops.first())
        }
        Box(Modifier.weight(1f).height(8.dp).clip(CircleShape).background(Brush.horizontalGradient(stops)))
        Column(horizontalAlignment = Alignment.End) {
            Text(stringResource(R.string.settings_fast), style = MaterialTheme.typography.labelSmall, color = DA.muted)
            Text(trackingRate(analysis.colouring.fast, analysis.miles, ride), style = MaterialTheme.typography.labelMedium, color = stops.last())
        }
    }
}

/** Splits, elevation and pace for a recorded route, linked to the map through [scrub]. */
@Composable
internal fun RouteAnalysisCard(
    analysis: RouteAnalysis,
    ride: Boolean,
    scrub: Double?,
    onScrub: (Double?) -> Unit,
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit = {},
) {
    DACard(modifier.fillMaxWidth().scaleUp("route-analysis")) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            header()
            if (analysis.hasRoute) PaceLegend(analysis, ride)
            if (analysis.splits.isNotEmpty()) SplitsTable(analysis, ride)
            RouteCharts(analysis, ride, scrub, onScrub)
        }
    }
}

/** The elevation and pace charts with the scrub readout; shared by the detail card and full-screen map. */
@Composable
internal fun RouteCharts(analysis: RouteAnalysis, ride: Boolean, scrub: Double?, onScrub: (Double?) -> Unit) {
    if (!analysis.hasRoute) return
    val total = analysis.profile.totalMeters
    val fraction = scrub?.let { scrubFraction(it, total) }
    val update = { f: Float? -> onScrub(f?.let { scrubMeters(it, total) }) }
    if (scrub != null) ScrubReadout(analysis, ride, scrub) { onScrub(null) }
    else Text(stringResource(R.string.maps_scrub_hint), style = MaterialTheme.typography.bodySmall, color = DA.muted)
    if (analysis.elevation.hasData) {
        ChartTitle(
            stringResource(R.string.session_elevation),
            "${formatElevation(analysis.elevation.min!!, analysis.miles)} – ${formatElevation(analysis.elevation.max!!, analysis.miles)}",
        )
        ScrubChart(analysis.elevation, fraction, update, ChartKind.ELEVATION, analysis)
    }
    if (analysis.speed.hasData) {
        ChartTitle(
            stringResource(if (ride) R.string.maps_speed else R.string.session_pace),
            stringResource(R.string.maps_average, trackingRate(analysis.profile.totalMeters / analysis.profile.totalSeconds.coerceAtLeast(1.0), analysis.miles, ride)),
        )
        ScrubChart(analysis.speed, fraction, update, ChartKind.PACE, analysis)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("0", style = MaterialTheme.typography.labelSmall, color = DA.muted)
        Text(formatDistance(total, analysis.miles), style = MaterialTheme.typography.labelSmall, color = DA.muted)
    }
}

@Composable
private fun ChartTitle(title: String, detail: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(detail, style = MaterialTheme.typography.labelMedium, color = DA.text2)
    }
}

@Composable
private fun ScrubReadout(analysis: RouteAnalysis, ride: Boolean, meters: Double, clear: () -> Unit) {
    val fraction = scrubFraction(meters, analysis.profile.totalMeters)
    val parts = listOfNotNull(
        formatDistance(meters, analysis.miles),
        analysis.speed.valueAt(fraction)?.let { trackingRate(it, analysis.miles, ride) },
        analysis.elevation.valueAt(fraction)?.let { formatElevation(it, analysis.miles) },
    )
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(DA.surface2).padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(parts.joinToString(" · "), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = DA.ivory)
        IconButton(clear) { Icon(Icons.Rounded.Close, stringResource(R.string.maps_clear_marker), tint = DA.text2) }
    }
}

private enum class ChartKind { ELEVATION, PACE }

@Composable
private fun ScrubChart(
    series: ChartSeries,
    fraction: Float?,
    onScrub: (Float?) -> Unit,
    kind: ChartKind,
    analysis: RouteAnalysis,
) {
    val reveal = chartReveal(series)
    val scrub by rememberUpdatedState(onScrub)
    val stops = paceColors()
    val good = DA.good
    val line = DA.line
    val ivory = DA.ivory
    val min = series.min ?: 0.0
    val max = series.max ?: 1.0
    val span = (max - min).let { if (kind == ChartKind.ELEVATION) it.coerceAtLeast(10.0) else it.coerceAtLeast(0.2) }
    val slow = analysis.colouring.slow
    val fast = analysis.colouring.fast
    Canvas(
        Modifier.fillMaxWidth().height(96.dp)
            .pointerInput(series) {
                detectTapGestures { scrub((it.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(series) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    scrub((change.position.x / size.width).coerceIn(0f, 1f))
                }
            },
    ) {
        val values = series.values
        if (values.size < 2) return@Canvas
        val pad = 4.dp.toPx()
        val height = size.height - pad * 2
        fun x(i: Int) = i.toFloat() / values.lastIndex * size.width
        fun y(v: Double) = pad + height - ((v - min) / span).toFloat().coerceIn(0f, 1f) * height
        drawLine(line, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx())
        clipRect(right = size.width * reveal.value) {
            if (kind == ChartKind.ELEVATION) {
                val area = Path()
                val outline = Path()
                var open = false
                values.forEachIndexed { i, v ->
                    if (v == null) return@forEachIndexed
                    if (!open) {
                        area.moveTo(x(i), size.height)
                        area.lineTo(x(i), y(v))
                        outline.moveTo(x(i), y(v))
                        open = true
                    } else {
                        area.lineTo(x(i), y(v))
                        outline.lineTo(x(i), y(v))
                    }
                }
                area.lineTo(size.width, size.height)
                area.close()
                drawPath(area, Brush.verticalGradient(listOf(good.copy(alpha = 0.45f), good.copy(alpha = 0.04f))))
                drawPath(outline, good, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            } else {
                for (i in 1..values.lastIndex) {
                    val a = values[i - 1] ?: continue
                    val b = values[i] ?: continue
                    val f = if (fast - slow > 1e-9) (((a + b) / 2 - slow) / (fast - slow)).toFloat().coerceIn(0f, 1f) else 0.5f
                    drawLine(paceColor(f, stops), Offset(x(i - 1), y(a)), Offset(x(i), y(b)), 2.5.dp.toPx(), StrokeCap.Round)
                }
            }
        }
        if (fraction != null) {
            val sx = fraction * size.width
            drawLine(ivory, Offset(sx, 0f), Offset(sx, size.height), 1.5.dp.toPx())
            series.valueAt(fraction)?.let {
                drawCircle(DA.bg, 6.dp.toPx(), Offset(sx, y(it)))
                drawCircle(ivory, 4.dp.toPx(), Offset(sx, y(it)))
            }
        }
    }
}

@Composable
private fun SplitsTable(analysis: RouteAnalysis, ride: Boolean) {
    val splits = analysis.splits
    val fastest = remember(splits) {
        splits.filter { it.complete }.ifEmpty { splits }.maxByOrNull { it.speed }?.number
    }
    val unit = distanceUnit(analysis.miles).uppercase()
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.track_splits), style = MaterialTheme.typography.titleLarge)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(unit, Modifier.width(44.dp), style = Eyebrow)
            Text(stringResource(if (ride) R.string.maps_speed_eyebrow else R.string.track_pace_eyebrow), Modifier.width(92.dp), style = Eyebrow)
            Box(Modifier.weight(1f))
            Text(stringResource(R.string.maps_elev_eyebrow), Modifier.width(64.dp), style = Eyebrow, textAlign = androidx.compose.ui.text.style.TextAlign.End)
        }
        splits.forEach { split ->
            val best = split.number == fastest
            val label = if (split.complete) "${split.number}" else String.format(Locale.getDefault(), "%.2f", fromMeters(split.meters, analysis.miles))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.width(44.dp), style = MaterialTheme.typography.bodyMedium, color = DA.text2)
                Text(
                    trackingRate(split.speed, analysis.miles, ride), Modifier.width(92.dp),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = if (best) FontWeight.Bold else FontWeight.Normal,
                    color = if (best) DA.volt else DA.text,
                )
                Box(Modifier.weight(1f).height(10.dp).clip(CircleShape).background(DA.surface2)) {
                    val bar = splitBar(split, splits)
                    Box(
                        Modifier.fillMaxWidth(bar.coerceAtLeast(0.02f)).height(10.dp).clip(CircleShape)
                            .background(if (best) DA.volt else DA.sky.copy(alpha = 0.75f)).pop(best),
                    )
                }
                Text(
                    split.elevationChange?.let { (if (it >= 0) "+" else "−") + formatElevation(abs(it), analysis.miles) } ?: "—",
                    Modifier.width(64.dp), style = MaterialTheme.typography.bodySmall, color = DA.text2,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                )
            }
        }
    }
}

@Composable
private fun chartReveal(key: Any): State<Float> {
    val speed = LocalSpeed.current
    val reveal = remember(key) { Animatable(if (speed == 0f) 1f else 0f) }
    LaunchedEffect(reveal, speed) {
        if (speed == 0f) reveal.snapTo(1f)
        else reveal.animateTo(1f, tween(speed.ms(900), easing = EnterEasing))
    }
    return reveal.asState()
}

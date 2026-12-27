package com.dailyactive.ui.segments

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dailyactive.R
import com.dailyactive.domain.Medal
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.RouteVertex
import com.dailyactive.domain.formatClock
import com.dailyactive.domain.formatSegmentPace
import com.dailyactive.domain.formatSegmentSpeed
import com.dailyactive.domain.routeBounds
import com.dailyactive.ui.achievements.MedalStyles
import com.dailyactive.ui.map.MapMarker
import com.dailyactive.ui.map.MapTrace
import com.dailyactive.ui.map.MarkerKind
import com.dailyactive.ui.map.RasterMap
import com.dailyactive.ui.map.TraceStyle
import com.dailyactive.ui.map.ridesType
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import kotlin.math.cos
import kotlin.math.roundToLong

internal fun formatEffortTime(seconds: Double) = formatClock((seconds * 1000).roundToLong())

/** Speed for rides, pace for everything on foot, the way the session screen shows them. */
internal fun effortRate(typeId: String, meters: Double, seconds: Double, miles: Boolean): String? =
    if (ridesType(typeId)) formatSegmentSpeed(meters, seconds, miles) else formatSegmentPace(meters, seconds, miles)

internal fun medalColor(medal: Medal): Color = when (medal) {
    Medal.Gold -> MedalStyles.gold.glow
    Medal.Silver -> MedalStyles.silver.light
    Medal.Bronze -> MedalStyles.bronze.glow
}

/** A small round medal with the rank in it; plain rank text past third. */
@Composable
internal fun RankBadge(rank: Int, medal: Medal?, size: Dp = 30.dp) {
    val description = when (medal) {
        Medal.Gold -> stringResource(R.string.segments_medal_gold)
        Medal.Silver -> stringResource(R.string.segments_medal_silver)
        Medal.Bronze -> stringResource(R.string.segments_medal_bronze)
        null -> null
    }
    val colour = medal?.let(::medalColor)
    Box(
        Modifier.size(size).clip(CircleShape)
            .background(colour?.copy(alpha = 0.22f) ?: DA.surface2)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            rank.toString(), style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = colour ?: DA.text2,
        )
    }
}

@Composable
internal fun PrTag() {
    Text(
        stringResource(R.string.segments_pr),
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = DA.voltInk,
        modifier = Modifier.clip(CircleShape).background(DA.volt).padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

private fun vertices(points: List<RouteCoordinate>) = points.mapIndexed { i, c -> RouteVertex(c, i > 0) }

/**
 * The segment on the map: [route] (the whole session, when picking) under the [selection] in
 * volt, with start and finish flags. Draws a plain sketch while tiles are offline.
 */
@Composable
internal fun SegmentMap(
    selection: List<RouteCoordinate>,
    modifier: Modifier,
    route: List<RouteCoordinate>? = null,
    interactive: Boolean = true,
) {
    val boundsSource = route ?: selection
    val bounds = remember(boundsSource) { routeBounds(boundsSource) }
    val routeTrace = remember(route) { route?.let { MapTrace(vertices(it), TraceStyle.GUIDE) } }
    val traces = remember(routeTrace, selection) { listOfNotNull(routeTrace, MapTrace(vertices(selection), TraceStyle.LINE)) }
    val markers = remember(selection) {
        if (selection.size < 2) emptyList()
        else listOf(MapMarker(selection.first(), MarkerKind.START), MapMarker(selection.last(), MarkerKind.FINISH))
    }
    RasterMap(
        traces, bounds, modifier, interactive = interactive, markers = markers,
        fallback = { RouteSketch(route, selection, Modifier.fillMaxSize()) },
    )
}

/** Offline stand-in for the map: the lines alone, fitted to the box. */
@Composable
private fun RouteSketch(route: List<RouteCoordinate>?, selection: List<RouteCoordinate>, modifier: Modifier) {
    val muted = DA.sky.copy(alpha = 0.5f)
    val volt = DA.volt
    Canvas(modifier) {
        val all = (route ?: selection).ifEmpty { return@Canvas }
        val kx = cos(Math.toRadians(all.first().lat))
        val minX = all.minOf { it.lon * kx }
        val maxX = all.maxOf { it.lon * kx }
        val minY = all.minOf { it.lat }
        val maxY = all.maxOf { it.lat }
        val pad = 16.dp.toPx()
        val scale = minOf((size.width - 2 * pad) / (maxX - minX).coerceAtLeast(1e-9), (size.height - 2 * pad) / (maxY - minY).coerceAtLeast(1e-9))
        val ox = (size.width - (maxX - minX) * scale) / 2
        val oy = (size.height - (maxY - minY) * scale) / 2
        fun at(c: RouteCoordinate) = Offset((ox + (c.lon * kx - minX) * scale).toFloat(), (oy + (maxY - c.lat) * scale).toFloat())
        fun line(points: List<RouteCoordinate>, colour: Color, width: Float) {
            if (points.size < 2) return
            val path = Path().apply {
                moveTo(at(points[0]).x, at(points[0]).y)
                for (i in 1 until points.size) at(points[i]).let { lineTo(it.x, it.y) }
            }
            drawPath(path, colour, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        route?.let { line(it, muted, 4.dp.toPx()) }
        line(selection, volt, 5.dp.toPx())
        selection.firstOrNull()?.let { drawCircle(DA.good, 5.dp.toPx(), at(it)) }
        selection.lastOrNull()?.takeIf { selection.size > 1 }?.let { drawCircle(DA.bad, 5.dp.toPx(), at(it)) }
    }
}

/**
 * Effort times oldest to newest, [trend] from effortTrend (1 is the fastest). Grows in from the
 * left on first show; with motion off it's drawn complete.
 */
@Composable
internal fun EffortTrendChart(trend: List<Float>, bestIndex: Int?, modifier: Modifier) {
    val speed = LocalSpeed.current
    val reveal = remember { Animatable(if (speed > 0f) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (speed > 0f) reveal.animateTo(1f, tween(speed.ms(700).coerceAtLeast(1), easing = EnterEasing)) else reveal.snapTo(1f)
    }
    val line = DA.sky
    val grid = DA.line
    val best = DA.volt
    Canvas(modifier) {
        if (trend.isEmpty()) return@Canvas
        val pad = 6.dp.toPx()
        val w = size.width - 2 * pad
        val h = size.height - 2 * pad
        fun at(i: Int) = Offset(
            pad + if (trend.size == 1) w / 2 else w * i / (trend.size - 1),
            pad + h * (1 - trend[i]),
        )
        drawLine(grid, Offset(pad, size.height - pad), Offset(size.width - pad, size.height - pad), 1.dp.toPx())
        clipRect(right = pad + (size.width - pad) * reveal.value) {
            if (trend.size > 1) {
                val path = Path().apply {
                    moveTo(at(0).x, at(0).y)
                    for (i in 1 until trend.size) lineTo(at(i).x, at(i).y)
                }
                drawPath(path, line, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            trend.indices.forEach { i ->
                val isBest = i == bestIndex
                drawCircle(if (isBest) best else line, (if (isBest) 5 else 3).dp.toPx(), at(i))
            }
        }
    }
}

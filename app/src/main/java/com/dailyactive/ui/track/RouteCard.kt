package com.dailyactive.ui.track

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.TrackPoint
import com.dailyactive.domain.distanceUnit
import com.dailyactive.domain.fastestSplit
import com.dailyactive.domain.formatElevation
import com.dailyactive.domain.fromMeters
import com.dailyactive.domain.toMeters
import com.dailyactive.domain.trackSplits
import com.dailyactive.platform.tracking.trackingPace
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.scaleUp
import kotlin.math.cos
import com.dailyactive.ui.map.SessionMap
import androidx.compose.material3.TextButton

@Composable
fun RouteCard(
    sessionId: Long,
    onFullScreen: (() -> Unit)? = null,
    actions: @Composable (List<TrackPoint>) -> Unit = {},
) {
    val dao = appGraph().db.tracks()
    val points by remember(dao, sessionId) { dao.observe(sessionId) }.collectAsStateWithLifecycle(emptyList())
    if (points.isEmpty()) return
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        DACard(Modifier.fillMaxWidth().scaleUp("track-route-$sessionId")) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.track_route), style = MaterialTheme.typography.titleLarge)
                SessionMap(points, Modifier.fillMaxWidth().height(220.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    onFullScreen?.let { open -> TextButton(open) { Text(stringResource(R.string.track_full_screen_map)) } }
                    actions(points)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(stringResource(R.string.track_start_end), style = MaterialTheme.typography.labelMedium, color = DA.text2)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.track_slow), style = MaterialTheme.typography.labelMedium, color = DA.sky)
                        Text(stringResource(R.string.settings_fast), style = MaterialTheme.typography.labelMedium, color = DA.sunrise)
                    }
                }
            }
        }
        SplitsAndElevation(points, miles, sessionId)
    }
}

@Composable
internal fun RouteCanvas(points: List<TrackPoint>, modifier: Modifier) {
    val projected = remember(points) {
        val origin = points.first()
        val latScale = cos(Math.toRadians(points.map { it.lat }.average())).coerceAtLeast(1e-6)
        points.map { point ->
            val delta = (point.lon - origin.lon + 540) % 360 - 180
            Offset((delta * latScale).toFloat(), (origin.lat - point.lat).toFloat())
        }
    }
    val minX = remember(projected) { projected.minOf { it.x } }
    val maxX = remember(projected) { projected.maxOf { it.x } }
    val minY = remember(projected) { projected.minOf { it.y } }
    val maxY = remember(projected) { projected.maxOf { it.y } }
    val maxSpeed = remember(points) { points.maxOf { it.leg.speed }.coerceAtLeast(1.0) }
    val reveal = chartReveal(points)
    Canvas(modifier) {
        val gutter = 12.dp.toPx()
        val spanX = maxX - minX
        val spanY = maxY - minY
        val scale = minOf(
            (size.width - gutter * 2).coerceAtLeast(0f) / spanX.coerceAtLeast(1e-8f),
            (size.height - gutter * 2).coerceAtLeast(0f) / spanY.coerceAtLeast(1e-8f),
        )
        val midX = (maxX + minX) / 2f
        val midY = (maxY + minY) / 2f
        fun fitted(point: Offset) = center + Offset((point.x - midX) * scale, (point.y - midY) * scale)

        val drawn = (points.lastIndex * reveal.value).coerceAtMost(points.lastIndex.toFloat())
        for (index in 1..minOf(points.lastIndex, drawn.toInt() + 1)) {
            val leg = points[index].leg
            if (leg.meters <= 0) continue
            val amount = (drawn - index + 1).coerceIn(0f, 1f)
            if (amount <= 0) continue
            val start = fitted(projected[index - 1])
            val end = fitted(projected[index])
            drawLine(
                lerp(DA.sky, DA.sunrise, (leg.speed / maxSpeed).toFloat()),
                start, start + (end - start) * amount,
                strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round,
            )
        }
        drawCircle(DA.volt, 6.dp.toPx(), fitted(projected.first()))
        if (points.size > 1 && reveal.value >= 1f) {
            drawCircle(DA.ivory, 5.dp.toPx(), fitted(projected.last()))
            drawCircle(DA.bg, 3.dp.toPx(), fitted(projected.last()))
        }
    }
}

@Composable
private fun SplitsAndElevation(points: List<TrackPoint>, miles: Boolean, sessionId: Long) {
    val unit = toMeters(1.0, miles)
    val splits = remember(points, unit) { trackSplits(points.map { it.leg }, unit) }
    val fastest = remember(splits) { fastestSplit(splits) }
    val hasElevation = points.any { it.smoothedAltitude != null }
    if (splits.isEmpty() && !hasElevation) return
    DACard(Modifier.fillMaxWidth().scaleUp("track-splits-$sessionId")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (splits.isNotEmpty()) {
                Text(stringResource(R.string.track_splits), style = MaterialTheme.typography.titleLarge)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(distanceUnit(miles).uppercase(), style = Eyebrow)
                    Text(stringResource(R.string.track_pace_eyebrow), style = Eyebrow)
                }
                splits.forEachIndexed { index, split ->
                    val best = fastest == index
                    val color = if (best) DA.volt else DA.text2
                    Row(
                        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val label = if (split.complete) "${index + 1}" else "%.2f %s".format(
                            fromMeters(split.meters, miles), distanceUnit(miles),
                        )
                        Text(if (best) stringResource(R.string.track_fastest, label) else label, color = color)
                        Text(trackingPace(1 / split.pace, miles), color = color)
                    }
                }
            }
            if (hasElevation) ElevationProfile(points, miles)
        }
    }
}

@Composable
private fun ElevationProfile(points: List<TrackPoint>, miles: Boolean) {
    val minimum = remember(points) { points.mapNotNull { it.smoothedAltitude }.min() }
    val maximum = remember(points) { points.mapNotNull { it.smoothedAltitude }.max() }
    val distances = remember(points) { points.runningFold(0.0) { sum, point -> sum + point.segmentMeters }.drop(1) }
    val reveal = chartReveal(points)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stringResource(R.string.session_elevation), style = MaterialTheme.typography.titleMedium)
        Text(
            "${formatElevation(minimum, miles)} – ${formatElevation(maximum, miles)}",
            style = MaterialTheme.typography.labelMedium, color = DA.text2,
        )
    }
    Canvas(Modifier.fillMaxWidth().height(64.dp)) {
        val graphHeight = size.height - 10.dp.toPx()
        val path = Path()
        var connected = false
        points.forEachIndexed { index, point ->
            val altitude = point.smoothedAltitude
            if (altitude == null) {
                connected = false
            } else {
                val x = (distances[index] / distances.last().coerceAtLeast(1.0)).toFloat() * size.width
                val y = size.height - 5.dp.toPx() - ((altitude - minimum) / (maximum - minimum).coerceAtLeast(1.0)).toFloat() * graphHeight
                if (connected && point.segmentMeters > 0) path.lineTo(x, y) else path.moveTo(x, y)
                connected = true
            }
        }
        drawLine(DA.surface3, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        clipRect(right = size.width * reveal.value) {
            drawPath(path, DA.good, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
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

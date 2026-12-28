package com.dailyactive.ui.analysis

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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dailyactive.domain.ElevationProfile
import com.dailyactive.domain.RouteSplit
import com.dailyactive.domain.distanceUnit
import com.dailyactive.domain.formatAltitude
import com.dailyactive.domain.formatElapsed
import com.dailyactive.domain.formatLoss
import com.dailyactive.domain.fromMeters
import com.dailyactive.domain.scrubFraction
import com.dailyactive.domain.scrubMeters
import com.dailyactive.domain.splitBar
import com.dailyactive.platform.tracking.trackingRate
import com.dailyactive.ui.components.tabular
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.pop
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** 0 to 1 once on first show; already 1 with motion off. */
@Composable
internal fun rememberReveal(key: Any, duration: Int = 900): State<Float> {
    val speed = LocalSpeed.current
    val reveal = remember(key) { Animatable(if (speed == 0f) 1f else 0f) }
    LaunchedEffect(reveal, speed) {
        if (speed == 0f) reveal.snapTo(1f) else reveal.animateTo(1f, tween(speed.ms(duration), easing = EnterEasing))
    }
    return reveal.asState()
}

/** Turns taps and horizontal drags into metres along the route. */
private fun Modifier.scrubbing(key: Any, totalMeters: Double, onScrub: (Double) -> Unit): Modifier {
    return this
        .pointerInput(key) { detectTapGestures { onScrub(scrubMeters(it.x / size.width, totalMeters)) } }
        .pointerInput(key) {
            detectHorizontalDragGestures(
                onDragStart = { onScrub(scrubMeters(it.x / size.width, totalMeters)) },
            ) { change, _ ->
                change.consume()
                onScrub(scrubMeters(change.position.x / size.width, totalMeters))
            }
        }
}

/** A tiny elevation silhouette for the session's Analysis row. Not interactive. */
@Composable
internal fun ElevationSparkline(profile: ElevationProfile, modifier: Modifier = Modifier) {
    val values = remember(profile) { profile.resample(60) }
    val reveal by rememberReveal(profile, 700)
    val tint = DA.good
    Canvas(modifier) {
        val span = (profile.max - profile.min).coerceAtLeast(10.0)
        fun x(i: Int) = i.toFloat() / values.lastIndex * size.width
        fun y(v: Double) = size.height - ((v - profile.min) / span).toFloat() * size.height
        val area = Path().apply {
            moveTo(0f, size.height)
            values.forEachIndexed { i, v -> lineTo(x(i), y(v)) }
            lineTo(size.width, size.height)
            close()
        }
        val line = Path().apply { values.forEachIndexed { i, v -> if (i == 0) moveTo(x(i), y(v)) else lineTo(x(i), y(v)) } }
        clipRect(right = size.width * reveal) {
            drawPath(area, Brush.verticalGradient(listOf(tint.copy(alpha = 0.35f), tint.copy(alpha = 0.03f))))
            drawPath(line, tint, style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

/** The elevation profile as a filled area, with the scrub cursor. */
@Composable
internal fun ElevationChart(
    profile: ElevationProfile,
    scrub: Double?,
    onScrub: (Double) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 140.dp,
) {
    val values = remember(profile) { profile.resample(160) }
    val reveal by rememberReveal(profile)
    val update by rememberUpdatedState(onScrub)
    val tint = DA.good
    val line = DA.line
    val ivory = DA.ivory
    val bg = DA.bg
    Canvas(modifier.fillMaxWidth().height(height).testTag("analysis-elevation-chart").scrubbing(profile, profile.totalMeters) { update(it) }) {
        val pad = 6.dp.toPx()
        val span = (profile.max - profile.min).coerceAtLeast(10.0)
        val base = profile.min - (span - (profile.max - profile.min)) / 2
        fun x(i: Int) = i.toFloat() / values.lastIndex * size.width
        fun y(v: Double) = pad + (size.height - pad * 2) * (1 - ((v - base) / span).toFloat().coerceIn(0f, 1f))
        drawLine(line, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx())
        val area = Path().apply {
            moveTo(0f, size.height)
            values.forEachIndexed { i, v -> lineTo(x(i), y(v)) }
            lineTo(size.width, size.height)
            close()
        }
        val outline = Path().apply { values.forEachIndexed { i, v -> if (i == 0) moveTo(x(i), y(v)) else lineTo(x(i), y(v)) } }
        clipRect(right = size.width * reveal) {
            drawPath(area, Brush.verticalGradient(listOf(tint.copy(alpha = 0.45f), tint.copy(alpha = 0.04f))))
            drawPath(outline, tint, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }
        if (scrub != null) {
            val sx = scrubFraction(scrub, profile.totalMeters) * size.width
            val sy = y(profile.altitudeAt(scrub))
            drawLine(ivory, Offset(sx, 0f), Offset(sx, size.height), 1.5.dp.toPx())
            drawCircle(bg, 6.dp.toPx(), Offset(sx, sy))
            drawCircle(ivory, 4.dp.toPx(), Offset(sx, sy))
        }
    }
}

/**
 * Speed against distance, higher is faster (so for pace, up is quicker), with the average as a
 * dashed line. [values] are evenly spaced columns; null is a stop and leaves a gap.
 */
@Composable
internal fun SpeedChart(
    values: List<Double?>,
    range: ClosedFloatingPointRange<Double>,
    average: Double,
    totalMeters: Double,
    scrub: Double?,
    onScrub: (Double) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 120.dp,
) {
    val reveal by rememberReveal(values)
    val update by rememberUpdatedState(onScrub)
    val tint = DA.sky
    val line = DA.line
    val ivory = DA.ivory
    val muted = DA.text2
    val bg = DA.bg
    Canvas(modifier.fillMaxWidth().height(height).testTag("analysis-speed-chart").scrubbing(values, totalMeters) { update(it) }) {
        if (values.size < 2) return@Canvas
        val pad = 6.dp.toPx()
        val span = (range.endInclusive - range.start).coerceAtLeast(1e-6)
        fun x(i: Int) = i.toFloat() / values.lastIndex * size.width
        fun y(v: Double) = pad + (size.height - pad * 2) * (1 - ((v - range.start) / span).toFloat().coerceIn(0f, 1f))
        drawLine(line, Offset(0f, size.height - 0.5f), Offset(size.width, size.height - 0.5f), 1.dp.toPx())
        val path = Path()
        var open = false
        values.forEachIndexed { i, v ->
            if (v == null) { open = false; return@forEachIndexed }
            if (open) path.lineTo(x(i), y(v)) else path.moveTo(x(i), y(v))
            open = true
        }
        clipRect(right = size.width * reveal) {
            drawPath(path, tint, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }
        if (average > 0) {
            val ay = y(average)
            drawLine(
                muted, Offset(0f, ay), Offset(size.width, ay), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx())),
            )
        }
        if (scrub != null) {
            val fraction = scrubFraction(scrub, totalMeters)
            val sx = fraction * size.width
            drawLine(ivory, Offset(sx, 0f), Offset(sx, size.height), 1.5.dp.toPx())
            speedAt(values, fraction)?.let {
                drawCircle(bg, 6.dp.toPx(), Offset(sx, y(it)))
                drawCircle(ivory, 4.dp.toPx(), Offset(sx, y(it)))
            }
        }
    }
}

/** The column under [fraction], or null at a stop. */
internal fun speedAt(values: List<Double?>, fraction: Float): Double? {
    if (values.isEmpty()) return null
    return values[(fraction.coerceIn(0f, 1f) * values.lastIndex).roundToInt()]
}

/** One label row under a chart: 0 on the left, the route's length on the right. */
@Composable
internal fun DistanceAxis(totalLabel: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("0", style = MaterialTheme.typography.labelSmall, color = DA.muted)
        Text(totalLabel, style = MaterialTheme.typography.labelSmall, color = DA.muted)
    }
}

/** A small stat: label over a value, for the elevation summary. */
@Composable
internal fun MiniStat(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label.uppercase(), style = Eyebrow)
        Text(value, style = MaterialTheme.typography.titleMedium.tabular(), color = accent)
    }
}

/** Split rows as horizontal bars: length is speed, the fastest in volt. */
@Composable
internal fun SplitBars(
    splits: List<RouteSplit>,
    fastest: Int?,
    miles: Boolean,
    ride: Boolean,
    unitLabel: String,
    timeLabel: String,
    rateLabel: String,
    elevLabel: String,
    showElevation: Boolean,
) {
    val reveal by rememberReveal(splits, 700)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(unitLabel, Modifier.width(44.dp), style = Eyebrow)
            Text(rateLabel, Modifier.weight(1f), style = Eyebrow)
            Text(timeLabel, Modifier.width(60.dp), style = Eyebrow, textAlign = TextAlign.End)
            if (showElevation) Text(elevLabel, Modifier.width(60.dp), style = Eyebrow, textAlign = TextAlign.End)
        }
        splits.forEach { split ->
            val best = split.number == fastest
            val label = if (split.complete) "${split.number}"
            else String.format(Locale.getDefault(), "%.2f", fromMeters(split.meters, miles))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.width(44.dp), style = MaterialTheme.typography.bodyMedium.tabular(), color = DA.text2)
                Box(Modifier.weight(1f).height(26.dp), contentAlignment = Alignment.CenterStart) {
                    val bar = splitBar(split, splits).coerceAtLeast(0.04f)
                    Box(
                        Modifier.fillMaxWidth(bar).height(26.dp)
                            .graphicsLayer {
                                scaleX = reveal
                                transformOrigin = TransformOrigin(0f, 0.5f)
                            }
                            .pop(best)
                            .clip(CircleShape)
                            .background(if (best) DA.volt else DA.sky.copy(alpha = 0.28f)),
                    )
                    Text(
                        trackingRate(split.speed, miles, ride),
                        Modifier.padding(start = 10.dp),
                        style = MaterialTheme.typography.labelLarge.tabular(),
                        fontWeight = if (best) FontWeight.Bold else FontWeight.Medium,
                        color = if (best) DA.voltInk else DA.text,
                        maxLines = 1,
                    )
                }
                Text(
                    formatElapsed(split.seconds.roundToInt()), Modifier.width(60.dp),
                    style = MaterialTheme.typography.bodyMedium.tabular(), color = DA.text, textAlign = TextAlign.End,
                )
                if (showElevation) Text(
                    split.elevationChange?.let { change ->
                        if (abs(change) < 0.5) formatAltitude(0.0, miles)
                        else if (change > 0) "+" + formatAltitude(change, miles) else formatLoss(change, miles)
                    } ?: "—",
                    Modifier.width(60.dp), style = MaterialTheme.typography.bodySmall.tabular(), color = DA.text2, textAlign = TextAlign.End,
                )
            }
        }
    }
}

/** "KM" or "MI" for the splits' first column. */
internal fun unitEyebrow(miles: Boolean) = distanceUnit(miles).uppercase()

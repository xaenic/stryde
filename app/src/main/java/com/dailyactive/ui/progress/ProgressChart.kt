package com.dailyactive.ui.progress

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms

/**
 * 0 → 1 the first time a chart shows, then stays at 1 (also after rotation or coming back).
 * With motion off it starts at 1.
 */
@Composable
internal fun rememberGrowIn(key: String, duration: Int = 900): State<Float> {
    val speed = LocalSpeed.current
    var seen by rememberSaveable(key) { mutableStateOf(false) }
    val progress = remember(key) { Animatable(if (seen || speed == 0f) 1f else 0f) }
    LaunchedEffect(key, speed) {
        if (speed == 0f || seen) {
            progress.snapTo(1f)
        } else {
            seen = true
            progress.animateTo(1f, tween(speed.ms(duration).coerceAtLeast(1), easing = EnterEasing))
        }
    }
    return progress.asState()
}

/**
 * Draws [values] left to right across [slots] evenly spaced x positions, scaled to [maximum].
 * Only the first [reveal] of the width is drawn, so the line grows in from the left.
 */
internal fun DrawScope.growingLine(values: List<Double>, slots: Int, maximum: Double, reveal: Float, color: Color, width: Dp, inset: Float) {
    if (values.isEmpty() || slots < 2 || maximum <= 0) return
    val bottom = size.height - inset
    val height = bottom - inset
    val span = size.width - inset * 2
    fun at(index: Float, value: Double) = Offset(inset + index / (slots - 1) * span, bottom - (value / maximum).toFloat() * height)
    val end = reveal.coerceIn(0f, 1f) * (slots - 1)
    val path = Path()
    path.moveTo(at(0f, values[0]).x, at(0f, values[0]).y)
    for (i in 1..values.lastIndex) {
        if (i > end) {
            // Part of the way to the next point.
            val t = end - (i - 1)
            if (t > 0f) {
                val v = values[i - 1] + (values[i] - values[i - 1]) * t
                at(i - 1 + t, v).let { path.lineTo(it.x, it.y) }
            }
            break
        }
        at(i.toFloat(), values[i]).let { path.lineTo(it.x, it.y) }
    }
    drawPath(path, color, style = Stroke(width.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    if (values.lastIndex <= end) drawCircle(color, width.toPx() * 1.6f, at(values.lastIndex.toFloat(), values.last()))
}

/** This year (bold volt) over last year (muted), on the same week axis. */
@Composable
internal fun ProgressLines(thisYear: List<Double>, lastYear: List<Double>, weeks: Int, chartKey: String, modifier: Modifier = Modifier) {
    val reveal by rememberGrowIn(chartKey)
    val maximum = maxOf(thisYear.lastOrNull() ?: 0.0, lastYear.lastOrNull() ?: 0.0, 1e-9) * 1.1
    val line = DA.line
    val muted = DA.muted
    val volt = DA.volt
    Canvas(modifier.fillMaxWidth().height(180.dp)) {
        val inset = 6.dp.toPx()
        for (quarter in 0..4) {
            val y = inset + (size.height - inset * 2) * quarter / 4f
            drawLine(line, Offset(inset, y), Offset(size.width - inset, y), 1.dp.toPx())
        }
        growingLine(lastYear, weeks, maximum, reveal, muted.copy(alpha = 0.7f), 2.dp, inset)
        growingLine(thisYear, weeks, maximum, reveal, volt, 3.5.dp, inset)
    }
}

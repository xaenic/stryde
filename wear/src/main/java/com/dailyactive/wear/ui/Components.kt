package com.dailyactive.wear.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Today's minutes as a ring around the bezel, drawn on Canvas. It grows in on first show and
 * eases between values after that; with motion off it simply jumps.
 */
@Composable
fun BezelRing(fraction: Float, modifier: Modifier = Modifier, color: Color = DA.volt, track: Color = DA.surface2, width: Dp = 7.dp) {
    val speed = LocalSpeed.current
    val shown = remember { Animatable(if (speed == 0f) fraction else 0f) }
    LaunchedEffect(fraction, speed) {
        if (speed == 0f) shown.snapTo(fraction) else shown.animateTo(fraction, tween(speed.ms(900), easing = EnterEasing))
    }
    Canvas(modifier) {
        val stroke = width.toPx()
        val inset = stroke / 2 + 2.dp.toPx()
        val arcSize = Size(size.width - inset * 2, size.height - inset * 2)
        val topLeft = Offset(inset, inset)
        drawArc(track, -90f, 360f, false, topLeft, arcSize, style = Stroke(stroke))
        val sweep = 360f * shown.value.coerceIn(0f, 1f)
        if (sweep > 0f) drawArc(color, -90f, sweep, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

/** Monday-first dots: filled for active days, a ring for today. Future days are dimmer. */
@Composable
fun WeekDots(days: List<Boolean>, todayIndex: Int, modifier: Modifier = Modifier, ambient: Boolean = false) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        days.forEachIndexed { i, active ->
            Canvas(Modifier.size(9.dp)) {
                val r = size.minDimension / 2
                when {
                    active -> drawCircle(if (ambient) DA.ivory else DA.volt, r)
                    i == todayIndex -> drawCircle(if (ambient) DA.ivory else DA.volt, r - 1.dp.toPx(), style = Stroke(1.5.dp.toPx()))
                    i < todayIndex -> drawCircle(DA.surface3, r)
                    else -> drawCircle(DA.surface2, r * 0.7f)
                }
            }
        }
    }
}

/** A small filled dot in an activity's colour. */
@Composable
fun TypeDot(color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(12.dp)) { drawCircle(color) }
}

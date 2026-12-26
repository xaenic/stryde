package com.dailyactive.ui.recovery

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import kotlin.math.PI
import kotlin.math.sin

/**
 * A bottle that fills to [fraction]. The level eases up when water is added and the surface sloshes
 * for a moment before settling: a finite animation, so nothing runs while the card sits still.
 * With motion off the level just jumps and the surface stays calm.
 */
@Composable
fun WaterBottle(fraction: Float, modifier: Modifier = Modifier, reached: Boolean = false, description: String) {
    val speed = LocalSpeed.current
    val level by animateFloatAsState(
        fraction.coerceIn(0f, 1f),
        tween(speed.ms(1100).coerceAtLeast(1), easing = EnterEasing),
        label = "water-level",
    )
    val slosh = remember { Animatable(1f) }
    LaunchedEffect(fraction) {
        if (speed == 0f) slosh.snapTo(1f)
        else {
            slosh.snapTo(0f)
            slosh.animateTo(1f, tween(speed.ms(1800), easing = LinearEasing))
        }
    }

    Canvas(modifier.semantics { contentDescription = description }) {
        val w = size.width
        val h = size.height
        val stroke = 2.5.dp.toPx()
        val neckW = w * 0.40f
        val neckTop = h * 0.08f
        val shoulderTop = h * 0.20f
        val bodyTop = h * 0.32f
        val radius = w * 0.22f
        val left = stroke
        val right = w - stroke
        val bottom = h - stroke
        val neckL = (w - neckW) / 2
        val neckR = neckL + neckW

        val bottle = Path().apply {
            moveTo(neckL, neckTop)
            lineTo(neckL, shoulderTop)
            cubicTo(neckL, bodyTop - (bodyTop - shoulderTop) * 0.2f, left, shoulderTop + (bodyTop - shoulderTop) * 0.4f, left, bodyTop)
            lineTo(left, bottom - radius)
            quadraticTo(left, bottom, left + radius, bottom)
            lineTo(right - radius, bottom)
            quadraticTo(right, bottom, right, bottom - radius)
            lineTo(right, bodyTop)
            cubicTo(right, shoulderTop + (bodyTop - shoulderTop) * 0.4f, neckR, bodyTop - (bodyTop - shoulderTop) * 0.2f, neckR, shoulderTop)
            lineTo(neckR, neckTop)
            close()
        }

        // Water: from the bottom up to the shoulders at 100%.
        val fillTop = shoulderTop + (bodyTop - shoulderTop) * 0.3f
        val surface = bottom - (bottom - fillTop) * level
        val t = slosh.value
        val amplitude = (3.dp.toPx() + 7.dp.toPx() * (1f - t) * (1f - t)) * if (level <= 0.001f) 0f else 1f
        val phase = t * 4f * PI.toFloat()
        clipPath(bottle) {
            drawRect(DA.surface2)
            if (level > 0f) {
                val water = Path().apply {
                    moveTo(0f, bottom + stroke)
                    val steps = 24
                    for (i in 0..steps) {
                        val x = w * i / steps
                        val y = surface + amplitude * sin(phase + x / w * 2f * PI.toFloat())
                        lineTo(x, y)
                    }
                    lineTo(w, bottom + stroke)
                    close()
                }
                val top = if (reached) DA.volt else DA.sky
                drawPath(water, Brush.verticalGradient(listOf(top.copy(alpha = 0.95f), DA.sky.copy(alpha = 0.55f)), surface, bottom))
                // A soft highlight down the left of the glass.
                drawRoundRect(
                    DA.ivory.copy(alpha = 0.12f),
                    topLeft = Offset(left + w * 0.10f, bodyTop + h * 0.04f),
                    size = Size(w * 0.08f, (bottom - bodyTop) * 0.55f),
                    cornerRadius = CornerRadius(w * 0.04f),
                )
            }
            // Quarter marks on the right.
            for (q in 1..3) {
                val y = bottom - (bottom - fillTop) * q / 4f
                drawLine(DA.ivory.copy(alpha = 0.18f), Offset(right - w * 0.18f, y), Offset(right - w * 0.06f, y), strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        drawPath(bottle, DA.text2.copy(alpha = 0.55f), style = Stroke(stroke))
        // Cap.
        val capH = neckTop * 0.9f
        val cap = RoundRect(neckL - w * 0.04f, neckTop - capH, neckR + w * 0.04f, neckTop + stroke, CornerRadius(w * 0.06f))
        drawPath(Path().apply { addRoundRect(cap) }, if (reached) DA.volt else DA.sky.copy(alpha = 0.85f))
    }
}

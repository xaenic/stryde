package com.dailyactive.ui.celebrate

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import com.dailyactive.ui.goals.IceBlue
import com.dailyactive.ui.theme.DA
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Where a piece is fired from, as fractions of the canvas. */
private enum class Origin(val x: Float, val y: Float) { Center(0.5f, 0.36f), Left(0f, 0.78f), Right(1f, 0.78f) }

/** One piece of confetti. Speeds are in dp per second; the motion is a closed-form function of time. */
private class Piece(
    val origin: Origin,
    val vx: Float,
    val vy: Float,
    val color: Color,
    val w: Float,
    val h: Float,
    val spin: Float,
    val rotation: Float,
    val flip: Float,
    val wobble: Float,
    val round: Boolean,
    val delay: Float,
)

private const val DRAG = 2.2f // per second: pieces lose speed quickly, then drift
private const val FALL = 210f // dp per second terminal fall speed
private const val LIFE = 3.4f // seconds

private val palette get() = listOf(DA.volt, DA.sunrise, DA.sky, DA.ember, DA.ivory, DA.good, IceBlue, lerp(DA.volt, DA.sunrise, 0.45f))

private fun burst(seed: Int): List<Piece> {
    val rnd = Random(seed)
    fun r(a: Float, b: Float) = a + rnd.nextFloat() * (b - a)
    return List(150) { i ->
        val origin = when {
            i < 80 -> Origin.Center
            i % 2 == 0 -> Origin.Left
            else -> Origin.Right
        }
        // Center pieces spray in a full circle biased upward; side cannons shoot up and inward.
        val (angle, speed) = when (origin) {
            Origin.Center -> r(0f, 2f * PI.toFloat()) to r(380f, 980f)
            Origin.Left -> r(-PI.toFloat() * 0.45f, -PI.toFloat() * 0.2f) to r(900f, 1500f)
            Origin.Right -> r(-PI.toFloat() * 0.8f, -PI.toFloat() * 0.55f) to r(900f, 1500f)
        }
        Piece(
            origin, cos(angle) * speed, sin(angle) * speed - if (origin == Origin.Center) 260f else 0f,
            palette[rnd.nextInt(palette.size)], r(6f, 11f), r(9f, 16f), r(-540f, 540f), r(0f, 360f),
            r(4f, 11f), r(0.6f, 1.6f), rnd.nextFloat() < 0.25f, if (origin == Origin.Center) 0f else r(0.05f, 0.25f),
        )
    }
}

/**
 * A one-shot confetti burst drawn on a Canvas. Time runs from the first frame, slowed by [speed]
 * (the Settings multiplier), so "Relaxed" floats a little longer.
 */
@Composable
fun Confetti(modifier: Modifier = Modifier, seed: Int = 0, speed: Float = 1f) {
    val pieces = remember(seed) { burst(seed) }
    var t by remember(seed) { mutableFloatStateOf(0f) }
    LaunchedEffect(seed) {
        val start = withFrameNanos { it }
        while (t < LIFE) withFrameNanos { now -> t = (now - start) / 1e9f / speed.coerceAtLeast(0.1f) }
    }
    if (t >= LIFE) return
    Canvas(modifier) {
        val d = density
        for (p in pieces) {
            val time = t - p.delay
            if (time <= 0f) continue
            val decay = (1f - exp(-DRAG * time)) / DRAG
            val x = size.width * p.origin.x + (p.vx * decay + sin(time * p.wobble * 4f) * 14f) * d
            val y = size.height * p.origin.y + (p.vy * decay + FALL * time) * d
            if (y > size.height + 40f) continue
            val alpha = ((LIFE - t) / 0.8f).coerceIn(0f, 1f)
            val color = p.color.copy(alpha = alpha)
            if (p.round) {
                drawCircle(color, p.w * 0.45f * d, Offset(x, y))
            } else {
                // Squashing the height by |cos| reads as the piece tumbling in 3D.
                val h = p.h * d * abs(cos(time * p.flip))
                rotate(p.rotation + p.spin * time, Offset(x, y)) {
                    drawRect(color, Offset(x - p.w * d / 2, y - h / 2), Size(p.w * d, h.coerceAtLeast(1f)))
                }
            }
        }
    }
}

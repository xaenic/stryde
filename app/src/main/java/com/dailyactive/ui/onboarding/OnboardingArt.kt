package com.dailyactive.ui.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import com.dailyactive.ui.theme.DA
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** The pager's position as a float: 1.5 is halfway between pages 1 and 2. Read it in draw or layer blocks only. */
fun PagerState.position(): Float = currentPage + currentPageOffsetFraction

/*
 * The onboarding landscape: three mountain ranges, a sun and a trail, drawn on one Canvas. Every
 * layer moves with the pager at its own rate (parallax), the sun climbs a little with each page
 * and the trail draws itself toward the far ridge as the setup progresses. All of it is read in the
 * draw phase, so swiping never recomposes.
 */
@Composable
fun OnboardingBackdrop(pager: PagerState, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val pos = pager.position()
        val pages = (pager.pageCount - 1).coerceAtLeast(1)
        val progress = (pos / pages).coerceIn(0f, 1f)
        val w = size.width
        val h = size.height
        val horizon = h * 0.70f

        drawRect(Brush.verticalGradient(listOf(DA.bg, DA.bg2, DA.bg), 0f, h))

        // Sun: rises and warms from sunrise orange toward volt as the setup comes together.
        val sunX = w * (0.74f - 0.05f * pos)
        val sunY = horizon - h * (0.05f + 0.16f * progress)
        val sunColor = lerp(DA.sunrise, DA.volt, progress * 0.6f)
        val glow = w * 0.55f
        drawCircle(Brush.radialGradient(listOf(sunColor.copy(alpha = 0.22f), Color.Transparent), Offset(sunX, sunY), glow), glow, Offset(sunX, sunY))
        drawCircle(sunColor, 26.dp.toPx(), Offset(sunX, sunY))

        // Far, mid and near ranges: each slower than the one in front of it.
        val step = 10.dp.toPx()
        val far = ridge(w, h, horizon - h * 0.06f, h * 0.10f, pos * w * 0.06f, step, 1.3f, 0.4f)
        drawPath(far, Brush.verticalGradient(listOf(lerp(DA.surface3, DA.sky, 0.18f), DA.bg2), horizon - h * 0.16f, h))
        val mid = ridge(w, h, horizon + h * 0.02f, h * 0.09f, pos * w * 0.16f, step, 2.1f, 2.2f)
        drawPath(mid, Brush.verticalGradient(listOf(DA.surface2, DA.bg), horizon - h * 0.08f, h))
        val nearTop = horizon + h * 0.10f
        val near = ridge(w, h, nearTop, h * 0.05f, pos * w * 0.32f, step, 1.1f, 4.0f)
        drawPath(near, DA.bg)
        drawPath(near, DA.volt.copy(alpha = 0.55f), style = Stroke(2.dp.toPx(), join = StrokeJoin.Round))

        drawTrail(w, h, horizon, nearTop, pos * w * 0.32f, progress)
    }
}

/** A closed path under a ridge line of sharp peaks and rounded valleys, scrolled by [shift] px. */
private fun DrawScope.ridge(
    w: Float, h: Float, base: Float, amp: Float, shift: Float, step: Float, freq: Float, phase: Float,
): Path {
    val path = Path()
    path.moveTo(0f, h)
    var x = 0f
    while (x <= w + step) {
        val u = (x + shift) / w
        // 1 - |sin| makes peaks; two octaves keep it from looking regular.
        val peaks = 0.65f * (1f - abs(sin(u * PI.toFloat() * freq + phase))) +
            0.35f * (1f - abs(sin(u * PI.toFloat() * freq * 2.7f + phase * 1.7f)))
        path.lineTo(x, base - amp * peaks)
        x += step
    }
    path.lineTo(w, h)
    path.close()
    return path
}

/** A winding dashed trail from the bottom toward the far ridge; it draws on with [progress]. */
private fun DrawScope.drawTrail(w: Float, h: Float, horizon: Float, nearTop: Float, shift: Float, progress: Float) {
    val startX = w * 0.42f - shift * 0.25f
    val path = Path().apply {
        moveTo(startX, h + 4f)
        cubicTo(startX + w * 0.30f, h * 0.93f, startX - w * 0.22f, nearTop + h * 0.06f, startX + w * 0.10f, nearTop + h * 0.01f)
        cubicTo(startX + w * 0.26f, nearTop - h * 0.02f, startX + w * 0.05f, horizon + h * 0.01f, startX + w * 0.22f, horizon - h * 0.015f)
    }
    val measure = PathMeasure().apply { setPath(path, false) }
    val drawn = Path()
    val length = measure.length * (0.25f + 0.75f * progress)
    measure.getSegment(0f, length, drawn, true)
    drawPath(
        drawn, DA.volt.copy(alpha = 0.85f),
        style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 16f))),
    )
    val head = measure.getPosition(length)
    drawCircle(DA.ivory, 4.dp.toPx(), head)
    drawCircle(DA.volt.copy(alpha = 0.3f), 9.dp.toPx(), head)
}

/**
 * Page dots that morph: the current page's dot stretches into a volt pill, and the stretch flows to
 * the next dot as you swipe. Drawn, not laid out, so it never relayouts.
 */
@Composable
fun PageIndicator(pager: PagerState, modifier: Modifier = Modifier) {
    val count = pager.pageCount
    val dot = 8.dp
    val wide = 28.dp
    val gap = 8.dp
    Canvas(modifier.width(wide + (dot + gap) * (count - 1)).height(dot)) {
        val pos = pager.position()
        var x = 0f
        for (i in 0 until count) {
            val near = (1f - abs(pos - i)).coerceIn(0f, 1f)
            val width = dot.toPx() + (wide - dot).toPx() * near
            drawRoundRect(
                lerp(DA.surface3, DA.volt, near), Offset(x, 0f), Size(width, size.height),
                cornerRadius = CornerRadius(size.height / 2),
            )
            x += width + gap.toPx()
        }
    }
}

// ---- the mark -----------------------------------------------------------------------------------

// Same geometry as the splash (ui/splash/SplashOverlay.kt), in its 108-unit viewport.
internal val MarkCenter = Offset(54f, 54f)
private const val RING_R = 26f
private val Sun = Offset(62f, 42f)
private const val SUN_R = 4.5f
private val Ridge = listOf(Offset(38f, 65f), Offset(48f, 50f), Offset(55f, 59f), Offset(61f, 52f), Offset(70f, 65f))

/** The settled Daily Active mark, in viewport units, with [shine] (0..1) sweeping a highlight round the ring. */
internal fun DrawScope.drawMark(shine: Float, glow: Float) {
    if (glow > 0f) drawCircle(
        Brush.radialGradient(listOf(DA.volt.copy(alpha = 0.18f * glow), Color.Transparent), MarkCenter, 54f), 54f, MarkCenter,
    )
    val brush = Brush.sweepGradient(0f to DA.volt, 0.5f to Color(0xFFE6FF8A), 1f to DA.volt, center = MarkCenter)
    drawArc(
        brush, -50f, 320f, useCenter = false,
        topLeft = MarkCenter - Offset(RING_R, RING_R), size = Size(RING_R * 2, RING_R * 2),
        style = Stroke(width = 6f, cap = StrokeCap.Round),
    )
    if (shine in 0.001f..0.999f) {
        val a = Math.toRadians((-50f + 320f * shine).toDouble()).toFloat()
        val head = MarkCenter + Offset(cos(a), sin(a)) * RING_R
        drawCircle(Brush.radialGradient(listOf(DA.ivory.copy(alpha = 0.9f), DA.volt.copy(alpha = 0f)), head, 6f), 6f, head)
    }
    val ridge = Path().apply {
        moveTo(Ridge[0].x, Ridge[0].y)
        Ridge.drop(1).forEach { lineTo(it.x, it.y) }
    }
    drawPath(ridge, DA.ivory, style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawCircle(DA.sunrise, SUN_R, Sun)
}

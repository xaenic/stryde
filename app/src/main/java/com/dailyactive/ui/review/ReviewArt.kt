package com.dailyactive.ui.review

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.DAFonts
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.overshoot
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/*
 * The Canvas art behind each Year in Review slide. Every piece is a pure function of [SlideTime],
 * so a paused story freezes it and a shared image shows its finished frame.
 */

/** The slide backdrop: ink with a soft glow of the slide's colour in two corners. */
fun DrawScope.slideBackdrop(tint: Color, t: SlideTime) {
    drawRect(DA.bg)
    val drift = sin(t.ambient * 0.4f) * size.width * 0.04f
    drawCircle(
        Brush.radialGradient(listOf(tint.copy(alpha = 0.30f), Color.Transparent), Offset(size.width * 0.9f + drift, size.height * 0.08f), size.width * 0.9f),
        size.width * 0.9f, Offset(size.width * 0.9f + drift, size.height * 0.08f),
    )
    drawCircle(
        Brush.radialGradient(listOf(tint.copy(alpha = 0.14f), Color.Transparent), Offset(size.width * 0.05f, size.height * 0.95f), size.width * 0.8f),
        size.width * 0.8f, Offset(size.width * 0.05f, size.height * 0.95f),
    )
}

/** Intro: concentric arcs that sweep open and then turn slowly. */
@Composable
fun IntroRings(t: SlideTime, modifier: Modifier) {
    Canvas(modifier) {
        val c = Offset(size.width * 0.5f, size.height * 0.5f)
        val colors = listOf(DA.volt, DA.sky, DA.sunrise, DA.volt, DA.ivory)
        for (i in 0 until 5) {
            val open = t.at(i * 120, 1100)
            val r = size.minDimension * (0.18f + i * 0.08f)
            val stroke = size.minDimension * 0.022f
            rotate(t.ambient * (14f + i * 7f) * if (i % 2 == 0) 1 else -1, c) {
                drawArc(
                    colors[i].copy(alpha = 0.75f - i * 0.1f), -90f + i * 40f, 300f * open * (0.6f + i * 0.08f), false,
                    Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = Stroke(stroke, cap = StrokeCap.Round),
                )
            }
        }
    }
}

/** A dot for every day of the year, one column per week; active days light up in order. */
@Composable
fun YearDots(year: Int, active: Set<LocalDate>, t: SlideTime, modifier: Modifier) {
    Canvas(modifier) {
        val first = LocalDate.of(year, 1, 1)
        val offset = first.dayOfWeek.value - 1
        val cols = 53
        val cell = size.width / cols
        val r = cell * 0.36f
        for (i in 0 until first.lengthOfYear()) {
            val day = first.plusDays(i.toLong())
            val slot = i + offset
            val x = (slot / 7) * cell + cell / 2
            val y = (slot % 7) * cell + cell / 2
            val on = day in active
            val p = t.at(150 + i * 5, 260)
            val color = if (on) lerp(DA.surface3, DA.volt, p) else DA.surface3.copy(alpha = 0.4f + 0.6f * p)
            drawCircle(color, r * (if (on) 0.6f + 0.4f * p else 0.8f), Offset(x, y))
        }
    }
}

/** Top activity: pulses radiating from the icon and an arc for its share of all logged time. */
@Composable
fun ShareRing(share: Float, tint: Color, t: SlideTime, modifier: Modifier) {
    Canvas(modifier) {
        val c = center
        val base = size.minDimension * 0.30f
        if (t.motion) for (i in 0 until 3) {
            val phase = ((t.ambient * 0.5f + i / 3f) % 1f)
            drawCircle(tint.copy(alpha = 0.35f * (1f - phase)), base + phase * size.minDimension * 0.2f, c, style = Stroke(size.minDimension * 0.008f))
        }
        drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.35f), Color.Transparent), c, base * 1.3f), base * 1.3f, c)
        val r = size.minDimension * 0.42f
        val w = size.minDimension * 0.035f
        drawArc(DA.surface3, -90f, 360f, false, Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = Stroke(w))
        drawArc(
            tint, -90f, 360f * share.coerceIn(0f, 1f) * t.at(300, 1400), false,
            Offset(c.x - r, c.y - r), Size(r * 2, r * 2), style = Stroke(w, cap = StrokeCap.Round),
        )
    }
}

/** The streak flame: three flickering layers and embers drifting up. */
@Composable
fun Flame(t: SlideTime, modifier: Modifier) {
    Canvas(modifier) {
        val grow = t.at(0, 900, overshoot(1.2f))
        val w = size.minDimension * 0.62f * grow
        val h = size.minDimension * 0.86f * grow
        val left = (size.width - w) / 2
        val bottom = size.height * 0.94f
        drawCircle(
            Brush.radialGradient(listOf(DA.ember.copy(alpha = 0.45f), Color.Transparent), Offset(size.width / 2, bottom - h * 0.35f), size.minDimension * 0.55f),
            size.minDimension * 0.55f, Offset(size.width / 2, bottom - h * 0.35f),
        )
        val layers = listOf(Triple(1f, DA.ember, DA.sunrise), Triple(0.72f, DA.sunrise, lerp(DA.sunrise, DA.volt, 0.6f)), Triple(0.42f, DA.volt, DA.ivory))
        layers.forEachIndexed { i, (scale, outer, inner) ->
            val lw = w * scale
            val lh = h * scale
            val x = left + (w - lw) / 2
            val y = bottom - lh
            val flick = sin(t.ambient * (7f + i * 2f) + i) * 0.05f
            val lift = cos(t.ambient * (9f + i)) * 0.03f
            drawPath(flamePath(x, y, lw, lh, flick, lift), Brush.verticalGradient(listOf(inner, outer), y, y + lh))
        }
        if (t.motion) for (i in 0 until 9) {
            val phase = (t.ambient * 0.45f + i * 0.13f) % 1f
            val x = size.width / 2 + sin(i * 2.3f + t.ambient) * w * 0.45f
            val y = bottom - h * 0.5f - phase * size.height * 0.5f
            drawCircle(DA.sunrise.copy(alpha = (1f - phase) * 0.8f), size.minDimension * 0.012f * (1f - phase * 0.5f), Offset(x, y))
        }
    }
}

private fun flamePath(x: Float, y: Float, w: Float, h: Float, flick: Float, lift: Float) = Path().apply {
    fun p(px: Float, py: Float) = Offset(x + px * w, y + py * h)
    val tip = p(0.5f + flick, lift)
    moveTo(tip.x, tip.y)
    p(0.62f + flick, 0.25f).let { a -> p(0.98f, 0.45f).let { b -> p(0.9f, 0.7f).let { e -> cubicTo(a.x, a.y, b.x, b.y, e.x, e.y) } } }
    p(0.86f, 0.94f).let { a -> p(0.66f, 1f).let { b -> p(0.5f, 1f).let { e -> cubicTo(a.x, a.y, b.x, b.y, e.x, e.y) } } }
    p(0.34f, 1f).let { a -> p(0.14f, 0.94f).let { b -> p(0.1f, 0.7f).let { e -> cubicTo(a.x, a.y, b.x, b.y, e.x, e.y) } } }
    p(0.02f, 0.45f).let { a -> p(0.38f + flick, 0.25f).let { b -> cubicTo(a.x, a.y, b.x, b.y, tip.x, tip.y) } }
    close()
}

/** Distance: a winding route from one pin to the other, drawn as the count goes up. */
@Composable
fun RouteLine(t: SlideTime, tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val start = Offset(size.width * 0.1f, size.height * 0.85f)
        val end = Offset(size.width * 0.9f, size.height * 0.15f)
        val path = Path().apply {
            moveTo(start.x, start.y)
            cubicTo(size.width * 0.6f, size.height * 1.0f, size.width * 0.05f, size.height * 0.35f, size.width * 0.5f, size.height * 0.45f)
            cubicTo(size.width * 0.95f, size.height * 0.55f, size.width * 0.5f, size.height * 0.05f, end.x, end.y)
        }
        val stroke = size.minDimension * 0.025f
        drawPath(path, DA.text.copy(alpha = 0.18f), style = Stroke(stroke * 0.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(stroke, stroke * 1.2f))))
        val progress = t.at(300, 2000, MoveEasing)
        val measure = PathMeasure().apply { setPath(path, false) }
        val drawn = Path()
        measure.getSegment(0f, measure.length * progress, drawn, true)
        drawPath(drawn, Brush.linearGradient(listOf(DA.volt, tint), start, end), style = Stroke(stroke, cap = StrokeCap.Round))
        pin(start, DA.volt, stroke)
        pin(end, if (progress >= 1f) tint else DA.surface3, stroke)
        if (progress in 0.001f..0.999f) {
            val tip = measure.getPosition(measure.length * progress)
            drawCircle(DA.ivory, stroke * 0.9f, tip)
            drawCircle(tint.copy(alpha = 0.3f), stroke * 2f, tip)
        }
    }
}

private fun DrawScope.pin(at: Offset, color: Color, unit: Float) {
    drawCircle(color.copy(alpha = 0.25f), unit * 2.2f, at)
    drawCircle(color, unit * 1.2f, at)
    drawCircle(DA.bg, unit * 0.5f, at)
}

/**
 * Busiest month as a bar race: every bar grows at the same rate, the quiet months stop early and
 * the busiest keeps going until it wins.
 */
@Composable
fun MonthRace(values: List<Float>, labels: List<String>, winner: Int, tint: Color, t: SlideTime, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontFamily = DAFonts.body, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = DA.text2)
    Canvas(modifier) {
        val top = values.maxOrNull()?.takeIf { it > 0f } ?: 1f
        val race = t.at(300, 2400, MoveEasing) * top
        val row = size.height / values.size
        val labelW = size.width * 0.14f
        val barH = row * 0.62f
        values.forEachIndexed { i, v ->
            val y = i * row + (row - barH) / 2
            val shown = minOf(v, race)
            val done = v <= race
            val label = measurer.measure(labels[i], style.copy(color = if (i == winner && done) DA.text else DA.text2))
            drawText(label, topLeft = Offset(0f, y + (barH - label.size.height) / 2))
            val w = (size.width - labelW) * (shown / top)
            val color = when {
                i == winner && done -> tint
                i == winner -> lerp(DA.sky, tint, 0.5f)
                else -> DA.sky.copy(alpha = 0.55f)
            }
            drawRoundRect(DA.surface2, Offset(labelW, y), Size(size.width - labelW, barH), CornerRadius(barH / 2))
            if (w > 0f) drawRoundRect(color, Offset(labelW, y), Size(max(w, barH), barH), CornerRadius(barH / 2))
            if (i == winner && done) {
                val c = Offset(labelW + max(w, barH) - barH / 2, y + barH / 2)
                drawCircle(DA.ivory, barH * 0.22f, c)
            }
        }
    }
}

/** A 24-hour dial: a spoke per hour, longer for busier hours, and a sun (or moon) on the favourite. */
@Composable
fun HourDial(counts: List<Int>, favourite: Int?, tint: Color, t: SlideTime, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontFamily = DAFonts.body, fontWeight = FontWeight.Bold, fontSize = 11.sp, color = DA.muted)
    val labels = remember { listOf("0", "6", "12", "18") }
    Canvas(modifier) {
        val c = center
        val outer = size.minDimension * 0.46f
        val inner = size.minDimension * 0.16f
        val top = (counts.maxOrNull() ?: 0).coerceAtLeast(1)
        drawCircle(DA.surface2, outer, c, style = Stroke(size.minDimension * 0.006f))
        drawCircle(DA.surface2, inner, c)
        for (h in 0 until 24) {
            val angle = (h / 24f) * 2 * PI.toFloat() - PI.toFloat() / 2
            val grow = t.at(200 + h * 45, 520)
            val len = (outer - inner) * (0.06f + 0.94f * counts[h] / top.toFloat()) * grow
            val dir = Offset(cos(angle), sin(angle))
            val color = if (h == favourite) tint else lerp(DA.surface3, DA.sky, counts[h] / top.toFloat())
            drawLine(color, c + dir * (inner + size.minDimension * 0.02f), c + dir * (inner + size.minDimension * 0.02f + len), size.minDimension * 0.028f, StrokeCap.Round)
        }
        labels.forEachIndexed { i, text ->
            val angle = i * PI.toFloat() / 2 - PI.toFloat() / 2
            val layout = measurer.measure(text, style)
            val at = c + Offset(cos(angle), sin(angle)) * (outer + size.minDimension * 0.045f)
            drawText(layout, topLeft = at - Offset(layout.size.width / 2f, layout.size.height / 2f))
        }
        if (favourite != null) {
            val travel = t.at(400, 1600, MoveEasing)
            val angle = (favourite / 24f) * 2 * PI.toFloat() * travel - PI.toFloat() / 2
            val at = c + Offset(cos(angle), sin(angle)) * outer
            val day = favourite in 6..18
            val r = size.minDimension * 0.05f
            drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = 0.5f), Color.Transparent), at, r * 2.6f), r * 2.6f, at)
            drawCircle(if (day) DA.sunrise else DA.ivory, r, at)
            if (!day) drawCircle(DA.bg, r * 0.8f, at + Offset(r * 0.45f, -r * 0.3f))
        }
    }
}

/** Twinkling four-point stars, scattered deterministically. */
@Composable
fun Sparkles(tint: Color, t: SlideTime, modifier: Modifier, count: Int = 14) {
    Canvas(modifier) {
        for (i in 0 until count) {
            val x = ((i * 0.618f + 0.11f) % 1f) * size.width
            val y = ((i * 0.381f + 0.07f) % 1f) * size.height
            val twinkle = if (t.motion) (sin(t.ambient * 2.2f + i * 1.7f) + 1f) / 2f else 0.6f
            val r = size.minDimension * (0.012f + (i % 3) * 0.006f) * (0.5f + twinkle * 0.6f) * t.at(i * 60, 500)
            val color = (if (i % 3 == 0) DA.ivory else tint).copy(alpha = 0.35f + 0.5f * twinkle)
            translate(x, y) {
                drawPath(Path().apply {
                    moveTo(0f, -r * 2); lineTo(r * 0.4f, -r * 0.4f); lineTo(r * 2, 0f); lineTo(r * 0.4f, r * 0.4f)
                    lineTo(0f, r * 2); lineTo(-r * 0.4f, r * 0.4f); lineTo(-r * 2, 0f); lineTo(-r * 0.4f, -r * 0.4f); close()
                }, color)
            }
        }
    }
}

/** Top places: a faint contour map with a pin dropping in for each place. */
@Composable
fun PlacesMap(count: Int, names: List<String>, tint: Color, t: SlideTime, modifier: Modifier) {
    Canvas(modifier) {
        val stroke = size.minDimension * 0.006f
        for (i in 0 until 6) {
            val path = Path()
            val baseY = size.height * (0.12f + i * 0.16f)
            path.moveTo(0f, baseY)
            var x = 0f
            while (x <= size.width) {
                path.lineTo(x, baseY + sin(x / size.width * 5f + i * 1.3f) * size.height * 0.05f)
                x += size.width / 40f
            }
            drawPath(path, DA.text.copy(alpha = 0.07f), style = Stroke(stroke))
        }
        names.take(count).forEachIndexed { i, name ->
            val hash = (name.lowercase().hashCode().toLong() and 0xffff) / 65535f
            val x = size.width * (0.14f + ((hash + i * 0.37f) % 1f) * 0.72f)
            val y = size.height * (0.22f + ((i * 0.29f + hash * 0.5f) % 1f) * 0.56f)
            val drop = t.at(250 + i * 220, 700, overshoot(1.6f))
            val r = size.minDimension * (if (i == 0) 0.06f else 0.042f)
            val at = Offset(x, y - (1f - drop) * size.height * 0.3f)
            drawCircle(DA.bg.copy(alpha = 0.5f * drop), r * 0.9f, Offset(x, y + r * 1.4f))
            val color = if (i == 0) tint else lerp(tint, DA.sky, 0.6f)
            drawCircle(color.copy(alpha = drop), r, at)
            drawPath(Path().apply {
                moveTo(at.x - r * 0.7f, at.y + r * 0.55f); lineTo(at.x, at.y + r * 1.6f); lineTo(at.x + r * 0.7f, at.y + r * 0.55f); close()
            }, color.copy(alpha = drop))
            drawCircle(DA.bg.copy(alpha = drop), r * 0.4f, at)
        }
    }
}

/** A slow sleepy dashed ring for the "not enough data yet" slide. */
@Composable
fun WaitingRing(t: SlideTime, modifier: Modifier) {
    Canvas(modifier) {
        val r = size.minDimension * 0.4f
        val w = size.minDimension * 0.04f
        rotate(t.ambient * 20f) {
            drawCircle(DA.surface3, r, style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(w * 1.6f, w * 1.4f)), cap = StrokeCap.Round))
        }
        val a = t.ambient * 1.4f
        drawCircle(DA.volt, w * 0.9f, center + Offset(cos(a), sin(a)) * r)
    }
}

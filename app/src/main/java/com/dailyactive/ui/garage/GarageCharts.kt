package com.dailyactive.ui.garage

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.DAFonts
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms

/** 0→1 growth on first show (and when [key] changes); instantly 1 with motion off. */
@Composable
private fun growth(key: Any): Float {
    val speed = LocalSpeed.current
    val progress = remember { Animatable(if (speed == 0f) 1f else 0f) }
    LaunchedEffect(key, speed) {
        if (speed == 0f) progress.snapTo(1f)
        else {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(speed.ms(800), easing = EnterEasing))
        }
    }
    return progress.value
}

/**
 * Labelled vertical bars (monthly fuel spend, rides per month). Bars grow from the baseline; the
 * highest bar carries its value.
 */
@Composable
fun GarageBarChart(
    bars: List<Pair<String, Double>>,
    color: Color,
    valueText: (Double) -> String,
    description: String,
    modifier: Modifier = Modifier,
    height: Dp = 140.dp,
) {
    val grow = growth(bars)
    val measurer = rememberTextMeasurer()
    val label = TextStyle(fontFamily = DAFonts.body, fontSize = 10.sp, color = DA.muted)
    val strong = TextStyle(fontFamily = DAFonts.body, fontSize = 10.sp, color = DA.text)
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = description }) {
        if (bars.isEmpty()) return@Canvas
        val max = bars.maxOf { it.second }.takeIf { it > 0 } ?: 1.0
        val bottom = size.height - 16.dp.toPx()
        val top = 14.dp.toPx()
        val slot = size.width / bars.size
        val barW = (slot * 0.56f).coerceAtMost(28.dp.toPx())
        val peak = bars.indices.maxBy { bars[it].second }
        bars.forEachIndexed { i, (name, value) ->
            val cx = slot * i + slot / 2
            val full = ((value / max) * (bottom - top)).toFloat()
            val h = full * grow
            drawRoundRect(DA.surface3, Offset(cx - barW / 2, top), Size(barW, bottom - top), CornerRadius(6.dp.toPx()))
            if (h > 0f) drawRoundRect(
                if (i == peak) color else color.copy(alpha = 0.55f),
                Offset(cx - barW / 2, bottom - h), Size(barW, h), CornerRadius(6.dp.toPx()),
            )
            val text = measurer.measure(name, label)
            drawText(text, topLeft = Offset(cx - text.size.width / 2f, size.height - text.size.height))
            if (i == peak && value > 0) {
                val v = measurer.measure(valueText(value), strong)
                drawText(v, topLeft = Offset((cx - v.size.width / 2f).coerceIn(0f, size.width - v.size.width), (bottom - h - v.size.height - 2.dp.toPx()).coerceAtLeast(0f)), alpha = grow)
            }
        }
    }
}

/** Consumption per full-to-full segment as a line, oldest left. It wipes in left to right. */
@Composable
fun ConsumptionChart(values: List<Double>, label: (Double) -> String, description: String, modifier: Modifier = Modifier) {
    val grow = growth(values)
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontFamily = DAFonts.body, fontSize = 10.sp, color = DA.muted)
    Canvas(modifier.fillMaxWidth().height(120.dp).semantics { contentDescription = description }) {
        if (values.size < 2) return@Canvas
        val axis = 56.dp.toPx()
        val w = size.width - axis
        val top = 8.dp.toPx()
        val h = size.height - top * 2
        val lo = values.min()
        val hi = values.max()
        val span = (hi - lo).takeIf { it > 0 } ?: 1.0
        fun x(i: Int) = w * i / (values.size - 1)
        fun y(v: Double) = top + h - ((v - lo) / span * h).toFloat()
        val line = Path()
        values.forEachIndexed { i, v -> if (i == 0) line.moveTo(x(i), y(v)) else line.lineTo(x(i), y(v)) }
        clipRect(right = w * grow + 6.dp.toPx()) {
            drawPath(line, DA.sky, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            values.forEachIndexed { i, v -> drawCircle(DA.sky, 4.dp.toPx(), Offset(x(i), y(v))) }
        }
        listOf(hi, lo).forEach { v ->
            val t = measurer.measure(label(v), style)
            drawText(t, topLeft = Offset(w + 8.dp.toPx(), (y(v) - t.size.height / 2f).coerceIn(0f, size.height - t.size.height)))
        }
    }
}

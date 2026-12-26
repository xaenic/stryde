package com.dailyactive.ui.wellness

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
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
import com.dailyactive.domain.WeightPoint
import com.dailyactive.domain.formatWeight
import com.dailyactive.domain.fromKg
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.DAFonts
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

/**
 * Weigh-ins as dots and their 7-day moving average as a line with a soft fill, over the last
 * [rangeDays] days. Drawn on one Canvas; it wipes in left to right when shown or the range changes.
 */
@Composable
fun WeightChart(
    points: List<WeightPoint>,
    average: List<WeightPoint>,
    lb: Boolean,
    today: LocalDate,
    rangeDays: Int,
    modifier: Modifier = Modifier,
    height: Dp = 200.dp,
    showAxis: Boolean = true,
) {
    val speed = LocalSpeed.current
    val reveal = remember { Animatable(if (speed == 0f) 1f else 0f) }
    LaunchedEffect(rangeDays, points.size) {
        if (speed == 0f) reveal.snapTo(1f)
        else {
            reveal.snapTo(0f)
            reveal.animateTo(1f, tween(speed.ms(900), easing = EnterEasing))
        }
    }
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontFamily = DAFonts.body, fontSize = 10.sp, color = DA.muted)

    val endDay = max(today.toEpochDay(), points.lastOrNull()?.epochDay ?: 0L)
    val startDay = endDay - rangeDays
    val shown = points.filter { it.epochDay >= startDay }
    val shownAvg = average.filter { it.epochDay >= startDay }
    val values = (shown + shownAvg).map { fromKg(it.kg, lb) }
    val description = shown.lastOrNull()?.let { stringResource(R.string.well_chart_latest, formatWeight(it.kg, lb)) } ?: stringResource(R.string.well_chart_empty)

    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = description }) {
        if (values.isEmpty()) return@Canvas
        val axisW = if (showAxis) 40.dp.toPx() else 0f
        val bottomPad = if (showAxis) 18.dp.toPx() else 4.dp.toPx()
        val topPad = 8.dp.toPx()
        val w = size.width - axisW
        val h = size.height - bottomPad - topPad
        var lo = values.min()
        var hi = values.max()
        val pad = max((hi - lo) * 0.15, 0.5)
        lo -= pad
        hi += pad
        fun x(day: Long) = ((day - startDay).toFloat() / rangeDays.coerceAtLeast(1)) * w
        fun y(kg: Double) = topPad + ((hi - fromKg(kg, lb)) / (hi - lo)).toFloat() * h

        // Grid: three levels with their values on the right.
        if (showAxis) for (i in 0..2) {
            val v = lo + (hi - lo) * (0.15 + 0.35 * i)
            val gy = topPad + ((hi - v) / (hi - lo)).toFloat() * h
            drawLine(DA.line, Offset(0f, gy), Offset(w, gy), strokeWidth = 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 8f)))
            val text = measurer.measure(String.format(Locale.getDefault(), "%.1f", v), labelStyle)
            drawText(text, topLeft = Offset(w + 8.dp.toPx(), gy - text.size.height / 2f))
        }
        if (showAxis) {
            val fmt = com.dailyactive.ui.i18n.localDate("d MMM")
            val first = measurer.measure(LocalDate.ofEpochDay(startDay).format(fmt), labelStyle)
            val last = measurer.measure(LocalDate.ofEpochDay(endDay).format(fmt), labelStyle)
            drawText(first, topLeft = Offset(0f, size.height - first.size.height))
            drawText(last, topLeft = Offset(w - last.size.width, size.height - last.size.height))
        }

        clipRect(right = w * reveal.value + 6.dp.toPx()) {
            if (shownAvg.size >= 2) {
                val line = Path()
                shownAvg.forEachIndexed { i, p -> if (i == 0) line.moveTo(x(p.epochDay), y(p.kg)) else line.lineTo(x(p.epochDay), y(p.kg)) }
                val fill = Path().apply {
                    addPath(line)
                    lineTo(x(shownAvg.last().epochDay), topPad + h)
                    lineTo(x(shownAvg.first().epochDay), topPad + h)
                    close()
                }
                drawPath(fill, Brush.verticalGradient(listOf(DA.volt.copy(alpha = 0.22f), Color.Transparent), topPad, topPad + h))
                drawPath(line, DA.volt, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            shown.forEach { p ->
                drawCircle(DA.bg, 4.5.dp.toPx(), Offset(x(p.epochDay), y(p.kg)))
                drawCircle(DA.sky, 3.dp.toPx(), Offset(x(p.epochDay), y(p.kg)))
            }
        }
        // The latest weigh-in gets a ring once the wipe reaches it.
        shown.lastOrNull()?.let { p ->
            if (x(p.epochDay) <= w * reveal.value + 6.dp.toPx()) {
                drawCircle(DA.sky.copy(alpha = 0.3f), 8.dp.toPx(), Offset(x(p.epochDay), y(p.kg)))
            }
        }
    }
}

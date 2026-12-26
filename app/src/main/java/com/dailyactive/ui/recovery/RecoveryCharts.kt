package com.dailyactive.ui.recovery

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import com.dailyactive.domain.LoadPoint
import com.dailyactive.domain.RecoveryDefaults
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.DAFonts
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.max

/** 0→1 once on first show (and again when [key] changes); 1 straight away with motion off. */
@Composable
private fun growIn(key: Any): Float {
    val speed = LocalSpeed.current
    val progress = remember { Animatable(if (speed == 0f) 1f else 0f) }
    LaunchedEffect(key) {
        if (speed == 0f) progress.snapTo(1f)
        else {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(speed.ms(900), easing = EnterEasing))
        }
    }
    return progress.value
}

private val axisStyle get() = TextStyle(fontFamily = DAFonts.body, fontSize = 10.sp, color = DA.muted)
private val dayFmt: DateTimeFormatter get() = com.dailyactive.ui.i18n.localDate("d MMM")

/**
 * One bar per day, growing up from the axis. [goal] draws a dashed line per bar (it can change day
 * to day); [band] shades a target range. Bars at or above their goal (or inside the band) use [hit].
 */
@Composable
fun DayBars(
    days: List<LocalDate>,
    values: List<Float>,
    description: String,
    modifier: Modifier = Modifier,
    goal: ((Int) -> Float)? = null,
    band: ClosedFloatingPointRange<Float>? = null,
    color: Color = DA.sky,
    hit: Color = DA.volt,
    height: Dp = 150.dp,
) {
    val grow = growIn(values.size)
    val measurer = rememberTextMeasurer()
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = description }) {
        if (values.isEmpty()) return@Canvas
        val bottomPad = 18.dp.toPx()
        val chartH = size.height - bottomPad
        val top = listOfNotNull(values.maxOrNull(), band?.endInclusive, goal?.let { g -> values.indices.maxOf { g(it) } }).max()
        val scale = if (top <= 0f) 0f else chartH * 0.92f / top
        val slot = size.width / values.size
        val barW = (slot * 0.62f).coerceAtMost(22.dp.toPx())

        band?.let {
            drawRect(
                DA.volt.copy(alpha = 0.08f),
                topLeft = Offset(0f, chartH - it.endInclusive * scale),
                size = Size(size.width, (it.endInclusive - it.start) * scale),
            )
        }
        drawLine(DA.line, Offset(0f, chartH), Offset(size.width, chartH), strokeWidth = 1.dp.toPx())
        values.forEachIndexed { i, v ->
            val x = slot * i + (slot - barW) / 2
            val g = goal?.invoke(i)
            val reached = (g != null && v >= g && v > 0f) || (band != null && v in band)
            if (v > 0f) {
                val h = max(v * scale * grow, 3.dp.toPx())
                drawRoundRect(
                    if (reached) hit else color.copy(alpha = if (i == values.lastIndex) 1f else 0.75f),
                    topLeft = Offset(x, chartH - h), size = Size(barW, h), cornerRadius = CornerRadius(barW / 2),
                )
            } else {
                drawCircle(DA.surface3, 2.dp.toPx(), Offset(x + barW / 2, chartH - 3.dp.toPx()))
            }
            if (g != null && g > 0f) {
                val gy = chartH - g * scale
                drawLine(DA.text2.copy(alpha = 0.45f), Offset(x - 2.dp.toPx(), gy), Offset(x + barW + 2.dp.toPx(), gy), strokeWidth = 1.5.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        val first = measurer.measure(days.first().format(dayFmt), axisStyle)
        val last = measurer.measure(if (days.last() == LocalDate.now()) appString(R.string.tab_today) else days.last().format(dayFmt), axisStyle)
        drawText(first, topLeft = Offset(0f, size.height - first.size.height))
        drawText(last, topLeft = Offset(size.width - last.size.width, size.height - last.size.height))
    }
}

/**
 * Six weeks of acute (last 7 days) vs chronic (usual week) load. The shaded band is the sweet spot,
 * 0.8–1.3 × chronic; above 1.5 × chronic is tinted as injury risk. Wipes in left to right.
 */
@Composable
fun TrainingLoadChart(points: List<LoadPoint>, modifier: Modifier = Modifier, height: Dp = 200.dp) {
    val reveal = growIn(points.size)
    val measurer = rememberTextMeasurer()
    val latest = points.lastOrNull()
    val description = latest?.let {
        stringResource(R.string.rec_load_chart_a11y, it.acute.toInt(), it.chronic.toInt())
    } ?: stringResource(R.string.rec_load_chart_empty)
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = description }) {
        if (points.isEmpty()) return@Canvas
        val bottomPad = 18.dp.toPx()
        val topPad = 6.dp.toPx()
        val chartH = size.height - bottomPad - topPad
        val top = points.maxOf { max(it.acute, it.chronic * (RecoveryDefaults.RISK + 0.2)) }.coerceAtLeast(1.0)
        fun x(i: Int) = if (points.size == 1) 0f else size.width * i / (points.size - 1)
        fun y(v: Double) = topPad + chartH - (v / top).toFloat() * chartH

        // Risk zone (above 1.5×) and sweet spot (0.8–1.3×) follow the chronic line.
        val risk = Path().apply {
            moveTo(x(0), topPad)
            points.indices.forEach { lineTo(x(it), y(points[it].chronic * RecoveryDefaults.RISK)) }
            lineTo(x(points.lastIndex), topPad)
            close()
        }
        drawPath(risk, DA.bad.copy(alpha = 0.10f))
        val sweet = Path().apply {
            points.indices.forEach { i ->
                val py = y(points[i].chronic * RecoveryDefaults.SWEET_HIGH)
                if (i == 0) moveTo(x(i), py) else lineTo(x(i), py)
            }
            points.indices.reversed().forEach { lineTo(x(it), y(points[it].chronic * RecoveryDefaults.SWEET_LOW)) }
            close()
        }
        drawPath(sweet, DA.volt.copy(alpha = 0.12f))
        drawLine(DA.line, Offset(0f, topPad + chartH), Offset(size.width, topPad + chartH), strokeWidth = 1.dp.toPx())

        clipRect(right = size.width * reveal + 4.dp.toPx()) {
            val chronic = Path()
            val acute = Path()
            points.forEachIndexed { i, p ->
                if (i == 0) {
                    chronic.moveTo(x(i), y(p.chronic)); acute.moveTo(x(i), y(p.acute))
                } else {
                    chronic.lineTo(x(i), y(p.chronic)); acute.lineTo(x(i), y(p.acute))
                }
            }
            drawPath(chronic, DA.sky, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))))
            drawPath(acute, DA.sunrise, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        if (reveal >= 1f) {
            val p = points.last()
            drawCircle(DA.bg, 6.dp.toPx(), Offset(x(points.lastIndex), y(p.acute)))
            drawCircle(DA.sunrise, 4.dp.toPx(), Offset(x(points.lastIndex), y(p.acute)))
        }
        val first = measurer.measure(points.first().day.format(dayFmt), axisStyle)
        val last = measurer.measure(appString(R.string.tab_today), axisStyle)
        drawText(first, topLeft = Offset(0f, size.height - first.size.height))
        drawText(last, topLeft = Offset(size.width - last.size.width, size.height - last.size.height))
    }
}

fun readinessColor(score: Int): Color = when {
    score >= 70 -> DA.volt
    score >= 45 -> DA.sunrise
    else -> DA.bad
}

/** A 240° gauge for the readiness score. The arc sweeps up to the score on first show and eases between values. */
@Composable
fun ReadinessGauge(score: Int, modifier: Modifier = Modifier, size: Dp = 132.dp, stroke: Dp = 12.dp, content: @Composable () -> Unit = {}) {
    val speed = LocalSpeed.current
    val grow = growIn(Unit)
    val value by animateFloatAsState(score / 100f, tween(speed.ms(700).coerceAtLeast(1), easing = EnterEasing), label = "gauge")
    val color = readinessColor(score)
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val w = stroke.toPx()
            val inset = w / 2
            val arc = Size(this.size.width - w, this.size.height - w)
            drawArc(DA.surface3, 150f, 240f, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
            val sweep = 240f * value * grow
            if (sweep > 0f) drawArc(color, 150f, sweep, false, Offset(inset, inset), arc, style = Stroke(w, cap = StrokeCap.Round))
        }
        content()
    }
}

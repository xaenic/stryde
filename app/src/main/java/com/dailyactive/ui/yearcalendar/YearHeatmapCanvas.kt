package com.dailyactive.ui.yearcalendar

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dailyactive.R
import com.dailyactive.domain.CalendarDay
import com.dailyactive.domain.YearCalendar
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.scaleUp
import java.time.LocalDate
import java.time.YearMonth

/** Fill for each heat level (domain/YearCalendar.kt heatLevel), all in volt. A getter, so theme changes apply. */
internal val heatFills: List<Color> get() = listOf(
    DA.surface3, DA.volt.copy(alpha = 0.28f), DA.volt.copy(alpha = 0.5f), DA.volt.copy(alpha = 0.74f), DA.volt,
)

/** Days with only not-counted sessions (rides) get a ring instead of a fill. */
internal val outlineColor: Color get() = DA.volt.copy(alpha = 0.8f)

internal fun heatFill(day: CalendarDay): Color = heatFills[day.level]

/** 0 → 1 once per [key], the first time it's shown; snaps to 1 when motion is off. */
@Composable
internal fun growIn(key: Any, duration: Int): State<Float> {
    val speed = LocalSpeed.current
    var seen by rememberSaveable(key) { mutableStateOf(false) }
    val progress = remember(key) { Animatable(if (seen || speed == 0f) 1f else 0f) }
    LaunchedEffect(key, speed) {
        if (speed == 0f || seen) {
            progress.snapTo(1f)
        } else {
            seen = true
            progress.animateTo(1f, tween(speed.ms(duration), easing = LinearEasing))
        }
    }
    return progress.asState()
}

@Composable
internal fun YearHeatmapCard(calendar: YearCalendar, today: LocalDate, onDay: (LocalDate) -> Unit) {
    val reveal = growIn("heatmap-${calendar.year}", 900)
    val cell = 15.dp
    val gap = 3.dp
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val weeks = calendar.weekCount
    // Open on the current week, or the end of a past year, so the latest days are in view.
    val focusColumn = when {
        today.year == calendar.year -> calendar.column(today)
        today.year > calendar.year -> weeks - 1
        else -> 0
    }
    LaunchedEffect(calendar.year, scroll.maxValue) {
        if (scroll.maxValue in 1 until Int.MAX_VALUE) {
            val target = with(density) { (cell * (focusColumn - 8).coerceAtLeast(0)).roundToPx() }
            scroll.scrollTo(target.coerceAtMost(scroll.maxValue))
        }
    }
    val months = remember { java.time.format.TextStyle.SHORT }
    val a11y = stringResource(R.string.ycal_heatmap_a11y, calendar.year, calendar.activeDayCount)

    DACard(Modifier.fillMaxWidth().scaleUp("ycal-heatmap")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader(stringResource(R.string.ycal_heatmap_title), stringResource(R.string.ycal_heatmap_subtitle))
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.height(cell * 7)) {
                    java.time.DayOfWeek.entries.forEachIndexed { index, day ->
                        Box(Modifier.height(cell), contentAlignment = Alignment.CenterStart) {
                            if (index % 2 == 0) {
                                Text(
                                    day.getDisplayName(java.time.format.TextStyle.NARROW, java.util.Locale.getDefault()),
                                    style = MaterialTheme.typography.labelSmall, color = DA.muted,
                                )
                            }
                        }
                    }
                }
                Column(Modifier.horizontalScroll(scroll).width(cell * weeks)) {
                    Box(Modifier.fillMaxWidth().height(20.dp)) {
                        (1..12).forEach { m ->
                            val first = YearMonth.of(calendar.year, m).atDay(1)
                            Text(
                                first.month.getDisplayName(months, java.util.Locale.getDefault()),
                                Modifier.offset(x = cell * calendar.column(first)),
                                style = MaterialTheme.typography.labelSmall, color = DA.text2, maxLines = 1,
                            )
                        }
                    }
                    Canvas(
                        Modifier.fillMaxWidth().height(cell * 7)
                            .semantics { contentDescription = a11y }
                            .pointerInput(calendar, onDay) {
                                detectTapGestures { point ->
                                    val step = cell.toPx()
                                    calendar.dayAt((point.x / step).toInt(), (point.y / step).toInt())?.let { onDay(it.date) }
                                }
                            },
                    ) {
                        val step = cell.toPx()
                        val edge = step - gap.toPx()
                        val radius = CornerRadius(3.dp.toPx())
                        val ring = 1.5.dp.toPx()
                        calendar.days.forEach { day ->
                            val column = calendar.column(day.date)
                            val row = calendar.row(day.date)
                            // A diagonal wave: each cell grows from its centre a little after the one before.
                            val start = (column + row) / (weeks + 6f) * 0.7f
                            val grow = ((reveal.value - start) / 0.3f).coerceIn(0f, 1f)
                            if (grow <= 0f) return@forEach
                            val side = edge * grow
                            val topLeft = Offset(column * step + (edge - side) / 2, row * step + (edge - side) / 2)
                            if (day.outlineOnly) {
                                drawRoundRect(DA.surface3, topLeft, Size(side, side), radius)
                                drawRoundRect(
                                    outlineColor, topLeft + Offset(ring / 2, ring / 2), Size(side - ring, side - ring),
                                    radius, style = Stroke(ring),
                                )
                            } else {
                                drawRoundRect(heatFill(day), topLeft, Size(side, side), radius)
                            }
                            if (day.date == today) {
                                drawRoundRect(DA.text, topLeft, Size(side, side), radius, style = Stroke(1.dp.toPx()), alpha = 0.7f)
                            }
                        }
                    }
                }
            }
            HeatLegend()
        }
    }
}

@Composable
internal fun HeatLegend() {
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.ycal_legend_less), style = MaterialTheme.typography.labelSmall, color = DA.text2)
        heatFills.forEach { Box(Modifier.size(10.dp).background(it, RoundedCornerShape(2.dp))) }
        Text(stringResource(R.string.ycal_legend_more), style = MaterialTheme.typography.labelSmall, color = DA.text2)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.size(10.dp).background(DA.surface3, RoundedCornerShape(2.dp)).border(1.5.dp, outlineColor, RoundedCornerShape(2.dp)))
        Text(stringResource(R.string.ycal_legend_outline), style = MaterialTheme.typography.labelSmall, color = DA.text2,
            modifier = Modifier.padding(start = 1.dp))
    }
}

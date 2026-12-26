package com.dailyactive.ui.stats

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dailyactive.domain.YearStats
import com.dailyactive.domain.weekStart
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.EnterEasing
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

@Composable
internal fun chartEntrance(duration: Int = 720, linear: Boolean = false): State<Float> {
    val speed = LocalSpeed.current
    var seen by rememberSaveable { mutableStateOf(false) }
    val progress = remember { Animatable(if (seen || speed == 0f) 1f else 0f) }
    LaunchedEffect(speed) {
        if (speed == 0f || seen) {
            progress.snapTo(1f)
        } else {
            seen = true
            progress.animateTo(1f, tween(speed.ms(duration), easing = if (linear) LinearEasing else EnterEasing))
        }
    }
    return progress.asState()
}

private val heatColors = listOf(
    DA.surface3, DA.volt.copy(alpha = 0.25f), DA.volt.copy(alpha = 0.48f),
    DA.volt.copy(alpha = 0.72f), DA.volt,
)
private val shortDate: DateTimeFormatter get() = com.dailyactive.ui.i18n.localDate("MMM d")
private val monthName: DateTimeFormatter get() = com.dailyactive.ui.i18n.localDate("MMM")

@Composable
internal fun YearHeatmap(stats: YearStats, onDay: (LocalDate) -> Unit) {
    val reveal = chartEntrance(920, linear = true)
    val cell = 14.dp
    val firstMonday = stats.weeks.first().monday
    val firstRow = stats.days.first().date.dayOfWeek.value - 1
    DACard(Modifier.fillMaxWidth().scaleUp("heatmap")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader(stringResource(R.string.stats_activity_heatmap), stringResource(R.string.stats_active_minutes_by_day))
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.height(cell * 7), verticalArrangement = Arrangement.SpaceBetween) {
                    listOf("M", "", "W", "", "F", "", "S").forEach {
                        Box(Modifier.height(cell), contentAlignment = Alignment.Center) {
                            Text(it, style = MaterialTheme.typography.labelSmall, color = DA.muted)
                        }
                    }
                }
                Column(Modifier.horizontalScroll(rememberScrollState()).width(cell * stats.weeks.size)) {
                    Box(Modifier.fillMaxWidth().height(21.dp)) {
                        stats.months.forEach { summary ->
                            val start = summary.month.atDay(1)
                            val column = ChronoUnit.WEEKS.between(firstMonday, weekStart(start)).toInt()
                            Text(
                                start.format(monthName), Modifier.offset(x = cell * column),
                                style = MaterialTheme.typography.labelSmall, color = DA.text2,
                            )
                        }
                    }
                    Canvas(
                        Modifier.fillMaxWidth().height(cell * 7)
                            .semantics { contentDescription = appString(R.string.stats_heatmap_a11y, stats.year) }
                            .pointerInput(stats, onDay) {
                                detectTapGestures { point ->
                                    val step = cell.toPx()
                                    val column = (point.x / step).toInt()
                                    val row = (point.y / step).toInt()
                                    stats.days.getOrNull(column * 7 + row - firstRow)?.let { onDay(it.date) }
                                }
                            },
                    ) {
                        val step = cell.toPx()
                        val edge = step - 2.dp.toPx()
                        stats.days.forEachIndexed { index, day ->
                            val slot = index + firstRow
                            val column = slot / 7
                            val row = slot % 7
                            val start = (column + row) / (stats.weeks.size + 6f) * 0.75f
                            val alpha = ((reveal.value - start) / 0.25f).coerceIn(0f, 1f)
                            val color = heatColors[day.intensity]
                            drawRoundRect(
                                color.copy(alpha = color.alpha * alpha),
                                Offset(column * step, row * step), Size(edge, edge), CornerRadius(3.dp.toPx()),
                            )
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.action_less), style = MaterialTheme.typography.labelSmall, color = DA.text2)
                heatColors.forEach { Box(Modifier.size(10.dp).background(it, RoundedCornerShape(2.dp))) }
                Text(stringResource(R.string.action_more), style = MaterialTheme.typography.labelSmall, color = DA.text2)
            }
        }
    }
}

@Composable
internal fun WeeklyChart(stats: YearStats, today: LocalDate, goal: Int) {
    val reveal = chartEntrance()
    val weekWidth = 32.dp
    val current = stats.weeks.indexOfFirst { it.monday == weekStart(today) }
    var selected by rememberSaveable { mutableStateOf(-1) }
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    LaunchedEffect(current, scroll.maxValue) {
        if (current >= 0 && scroll.maxValue in 1 until Int.MAX_VALUE) {
            val target = with(density) { (weekWidth * (current - 3).coerceAtLeast(0)).roundToPx() }
            scroll.scrollTo(target.coerceAtMost(scroll.maxValue))
        }
    }
    val maximum = maxOf(stats.weeks.maxOf { it.activeMinutes }, goal, 1)
    DACard(Modifier.fillMaxWidth().scaleUp("weekly")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader(stringResource(R.string.stats_weekly_minutes), stringResource(R.string.stats_active_time_by_week))
            Text(stringResource(R.string.stats_weekly_goal_min, goal), style = MaterialTheme.typography.labelMedium, color = DA.sunrise)
            Column(Modifier.horizontalScroll(scroll).width(weekWidth * stats.weeks.size)) {
                Canvas(
                    Modifier.fillMaxWidth().height(122.dp)
                        .semantics { contentDescription = appString(R.string.stats_weekly_minutes_a11y, goal) }
                        .pointerInput(stats) {
                            detectTapGestures { point ->
                                val index = (point.x / weekWidth.toPx()).toInt().coerceIn(stats.weeks.indices)
                                selected = if (selected == index) -1 else index
                            }
                        },
                ) {
                    val width = weekWidth.toPx()
                    val bar = width - 10.dp.toPx()
                    val top = 6.dp.toPx()
                    val range = size.height - top
                    stats.weeks.forEachIndexed { index, week ->
                        val x = width * index + (width - bar) / 2
                        val active = index == current || index == selected
                        val backdrop = if (index == current) DA.volt.copy(alpha = 0.14f) else DA.surface3
                        drawRoundRect(backdrop, Offset(x, top), Size(bar, range), CornerRadius(5.dp.toPx()))
                        val height = range * week.activeMinutes / maximum * reveal.value
                        if (height > 0f) {
                            val color = if (active) DA.volt else DA.volt.copy(alpha = 0.5f)
                            drawRoundRect(color, Offset(x, size.height - height), Size(bar, height), CornerRadius(5.dp.toPx()))
                        }
                    }
                    val goalY = size.height - goal / maximum.toFloat() * range
                    drawLine(DA.sunrise, Offset(0f, goalY), Offset(size.width, goalY), 1.5.dp.toPx(), StrokeCap.Round)
                }
                Box(Modifier.fillMaxWidth().height(24.dp)) {
                    stats.weeks.forEachIndexed { index, week ->
                        if (index == 0 || week.monday.dayOfMonth <= 7) {
                            Text(
                                if (index == 0) java.time.Month.JANUARY.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()) else week.monday.format(monthName),
                                Modifier.offset(x = weekWidth * index + 4.dp),
                                style = MaterialTheme.typography.labelSmall, color = DA.text2,
                            )
                        }
                    }
                }
            }
            val week = stats.weeks.getOrNull(selected)
            val detail = if (week == null) stringResource(R.string.stats_swipe_hint) else {
                val first = maxOf(week.monday, stats.days.first().date)
                val last = minOf(week.monday.plusDays(6), stats.days.last().date)
                val range = "${first.format(shortDate)} – ${last.format(shortDate)}"
                stringResource(R.string.stats_week_range_minutes, range, week.activeMinutes) + if (selected == current) stringResource(R.string.stats_this_week_suffix) else ""
            }
            Text(detail, style = MaterialTheme.typography.labelMedium,
                color = if (week == null) DA.text2 else DA.volt,
                modifier = Modifier
                    .semantics { liveRegion = LiveRegionMode.Polite }
                    .pop(selected, selected >= 0)
                    .background(if (week == null) Color.Transparent else DA.surface3, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

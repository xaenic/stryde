package com.dailyactive.ui.calendar

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import com.dailyactive.domain.calendarMonthDays
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.ceil
import kotlin.math.sqrt

@Composable
fun CalendarScreen(nav: Nav, year: Int) {
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val today = overview.today
    val sessions = remember(overview.sessions, year) {
        overview.inYear(year).map { it.session }.groupBy { it.epochDay }
    }
    val initialMonth = if (today.year == year) today.monthValue else {
        sessions.keys.maxOrNull()?.let { LocalDate.ofEpochDay(it).monthValue } ?: 1
    }
    val pager = rememberPagerState(initialPage = initialMonth - 1) { 12 }
    val scope = rememberCoroutineScope()
    val speed = LocalSpeed.current
    var selectedDay by rememberSaveable(year) { mutableStateOf<Long?>(null) }
    val currentMonth = YearMonth.of(year, pager.currentPage + 1)

    fun moveMonth(step: Int) {
        val target = (pager.currentPage + step).coerceIn(0, 11)
        scope.launch {
            if (speed == 0f) pager.scrollToPage(target)
            else pager.animateScrollToPage(target, animationSpec = tween(speed.ms(320), easing = MoveEasing))
        }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).slideUp("calendar-header"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
            Text(stringResource(R.string.calendar_calendar), style = MaterialTheme.typography.headlineMedium)
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { moveMonth(-1) }, enabled = pager.currentPage > 0) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.calendar_previous_month))
            }
            Text(currentMonth.format(com.dailyactive.ui.i18n.localDate("MMMM uuuu")), style = MaterialTheme.typography.titleLarge)
            IconButton(onClick = { moveMonth(1) }, enabled = pager.currentPage < 11) {
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.calendar_next_month))
            }
        }
        HorizontalPager(pager, Modifier.weight(1f), verticalAlignment = Alignment.Top) { page ->
            val month = YearMonth.of(year, page + 1)
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CalendarGrid(month, today, sessions, overview.typesById) { selectedDay = it.toEpochDay() }
            }
        }
    }

    selectedDay?.let { day ->
        DaySessionsSheet(nav, LocalDate.ofEpochDay(day), sessions[day].orEmpty(), overview.typesById,
            overview.settings.useMiles) { selectedDay = null }
    }
}

@Composable
private fun CalendarGrid(
    month: YearMonth,
    today: LocalDate,
    sessions: Map<Long, List<Session>>,
    types: Map<String, ActivityType>,
    onDay: (LocalDate) -> Unit,
) {
    val days = remember(month) { calendarMonthDays(month) }
    DACard(Modifier.fillMaxWidth().scaleUp(month), padding = 10.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth()) {
                java.time.DayOfWeek.entries.map { it.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()) }.forEach { label ->
                    Box(Modifier.weight(1f).padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Text(label, color = DA.text2, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            days.chunked(7).forEach { week ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    week.forEach { day ->
                        if (day == null) {
                            Box(Modifier.weight(1f).aspectRatio(0.82f))
                        } else {
                            val activities = sessions[day.toEpochDay()].orEmpty()
                            val dots = activities.map { it.typeId }.distinct()
                            val dateLabel = day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))
                            val a11y = pluralStringResource(R.plurals.calendar_day_sessions, activities.size, dateLabel, activities.size)
                            Column(
                                Modifier.weight(1f).aspectRatio(0.82f).clip(RoundedCornerShape(10.dp))
                                    .background(if (day == today) DA.volt.copy(alpha = 0.14f) else DA.surface2)
                                    .clickable(onClickLabel = stringResource(R.string.calendar_show_sessions)) { onDay(day) }
                                    .semantics {
                                        contentDescription = a11y
                                    },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(day.dayOfMonth.toString(), style = MaterialTheme.typography.labelLarge,
                                    color = if (day == today) DA.volt else DA.text)
                                if (dots.isNotEmpty()) {
                                    Canvas(Modifier.size(width = 28.dp, height = 12.dp)) {
                                        val columns = minOf(dots.size, maxOf(4, ceil(sqrt(dots.size * 2.0)).toInt()))
                                        val rows = (dots.size + columns - 1) / columns
                                        val step = minOf(7.dp.toPx(), size.width / columns, size.height / rows)
                                        dots.forEachIndexed { index, id ->
                                            val row = index / columns
                                            val rowSize = minOf(columns, dots.size - row * columns)
                                            val x = size.width / 2 + (index % columns - (rowSize - 1) / 2f) * step
                                            val y = size.height / 2 + (row - (rows - 1) / 2f) * step
                                            drawCircle(types[id]?.let { Color(it.color) } ?: DA.muted, step * 0.36f, Offset(x, y))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

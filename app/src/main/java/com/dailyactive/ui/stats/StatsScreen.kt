package com.dailyactive.ui.stats

import com.dailyactive.ui.components.CardTone
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.EmptyState
import com.dailyactive.ui.components.ProgressBar
import com.dailyactive.ui.components.tabular
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.statsYears
import com.dailyactive.domain.yearStats
import com.dailyactive.ui.calendar.DaySessionsSheet
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.components.StatTile
import com.dailyactive.ui.components.TileRow
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import java.time.LocalDate

@Composable
fun StatsScreen(nav: Nav) {
    val state by overviewViewModel().state.collectAsStateWithLifecycle()
    if (!state.loaded) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = DA.volt)
        }
        return
    }
    val settings = state.settings
    val sessions = remember(state.sessions) { state.sessions.map { it.session } }
    val years = remember(sessions, settings.goalYear) { statsYears(sessions, settings.goalYear) }
    var selectedYear by rememberSaveable { mutableStateOf<Int?>(null) }
    val year = selectedYear?.takeIf { it in years } ?: settings.goalYear
    val stats = remember(year, sessions, state.typesById, state.today, settings) {
        yearStats(year, sessions, state.typesById, state.today, settings.activeDayMinutes, settings.yearGoalDays)
    }
    var selectedDay by rememberSaveable(year) { mutableStateOf<Long?>(null) }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = BottomBarClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("header") {
            Row(
                Modifier.fillMaxWidth().slideUp("stats-title"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.stats_your_year, year), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f, fill = false).padding(end = 12.dp))
                OutlinedButton(
                    onClick = { nav.to(Routes.Calendar(year)) },
                    border = BorderStroke(1.dp, DA.line),
                ) {
                    Icon(Icons.Rounded.CalendarMonth, contentDescription = null)
                    Text(stringResource(R.string.stats_calendar_button))
                }
            }
        }
        item("route-maps") {
            // Scrolls sideways rather than wrapping when the labels are long (Filipino, Spanish).
            Row(
                Modifier.fillMaxWidth().slideUp("route-maps").horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(onClick = { nav.to(Routes.RouteHeatmap) }, border = BorderStroke(1.dp, DA.line), modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.stats_route_heatmap))
                }
                OutlinedButton(onClick = { nav.to(Routes.Trails) }, border = BorderStroke(1.dp, DA.line), modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Rounded.Landscape, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.stats_favourite_trails))
                }
                OutlinedButton(onClick = { nav.to(Routes.DiscoverTrails()) }, border = BorderStroke(1.dp, DA.volt), modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Rounded.Explore, contentDescription = null, modifier = Modifier.size(18.dp), tint = DA.volt)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.discover_title), color = DA.volt)
                }
                OutlinedButton(onClick = { nav.to(Routes.Segments) }, border = BorderStroke(1.dp, DA.line), modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Rounded.Flag, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.segments_title))
                }
            }
        }
        item("records-entry") { com.dailyactive.ui.records.RecordsEntryCard(Modifier.scaleUp("records-entry")) { nav.to(Routes.Records) } }
        item("years") {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                years.forEach { option ->
                    FilterChip(
                        selected = year == option,
                        onClick = { selectedYear = option },
                        label = { Text(option.toString()) },
                        modifier = Modifier.pop(year == option, year == option),
                    )
                }
            }
        }
        item("review-$year") {
            com.dailyactive.ui.review.YearReviewEntryCard(year, stats.sessionCount, state.today, nav, Modifier.scaleUp("review"))
        }
        // The screen's one hero card: active days against the year goal, then quieter totals.
        item("totals-1") { YearHero(stats.activeDayCount, settings.yearGoalDays, Modifier.scaleUp("active-days")) }
        item("totals-2") {
            TileRow {
                StatTile("${stats.sessionCount}", stringResource(R.string.stats_sessions_label), Modifier.weight(1f).scaleUp("sessions"))
                StatTile(formatDuration(stats.totalSeconds), stringResource(R.string.stats_logged_time), Modifier.weight(1f).scaleUp("time"))
            }
        }
        item("totals-3") {
            StatTile(formatDistance(stats.totalMeters, settings.useMiles), stringResource(R.string.stats_logged_distance), Modifier.fillMaxWidth().scaleUp("distance"), DA.sunrise)
        }
        item("progress-entry") { com.dailyactive.ui.progress.ProgressEntryRow(Modifier.scaleUp("progress-entry")) { nav.to(Routes.Progress) } }
        if (stats.sessionCount == 0) {
            item("empty") {
                DACard(Modifier.fillMaxWidth().scaleUp("empty-$year"), padding = 0.dp, tone = CardTone.Quiet) {
                    EmptyState(Icons.Rounded.BarChart, stringResource(R.string.stats_no_sessions_for_year, year), stringResource(R.string.home_empty_body))
                }
            }
        }
        item("heatmap-$year") { YearHeatmap(stats) { selectedDay = it.toEpochDay() } }
        item("distance-$year") { DistanceChart(stats, settings) }
        item("weeks-$year") { WeeklyChart(stats, state.today, settings.weeklyGoalMinutes) }
        item("mix-$year") { ActivityMixChart(stats.mix, state.typesById) }
        item("distribution-$year") { DistributionCharts(stats) }
        item("records-heading") { SectionHeader(stringResource(R.string.stats_highlights), stringResource(R.string.stats_personal_records), Modifier.padding(top = 12.dp).slideUp("records-heading")) }
        items(recordCards(stats.records, state.typesById, settings.useMiles), key = { it.key }) { record ->
            PersonalRecordCard(record)
        }
        item("months-heading") { SectionHeader(stringResource(R.string.stats_month_by_month), stringResource(R.string.stats_monthly_summaries), Modifier.padding(top = 12.dp).slideUp("months-heading")) }
        items(stats.months, key = { it.month.toString() }) { month ->
            MonthlySummaryCard(month, settings.useMiles)
        }
    }

    selectedDay?.let { epochDay ->
        val date = LocalDate.ofEpochDay(epochDay)
        val day = stats.days.getOrNull(date.dayOfYear - 1)?.takeIf { it.date == date }
        DaySessionsSheet(nav, date, day?.sessions.orEmpty(), state.typesById, settings.useMiles) { selectedDay = null }
    }
}

/** Active days so far, large, with progress toward the year's goal. */
@Composable
private fun YearHero(activeDays: Int, goalDays: Int, modifier: Modifier = Modifier) {
    DACard(modifier.fillMaxWidth(), padding = 20.dp, tone = CardTone.Hero) {
        Text(stringResource(R.string.stats_active_days).uppercase(), style = com.dailyactive.ui.theme.Eyebrow)
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("$activeDays", style = MaterialTheme.typography.displayMedium.tabular(), color = DA.volt, maxLines = 1)
            Spacer(Modifier.width(8.dp))
            Text("/ $goalDays", style = MaterialTheme.typography.titleLarge.tabular(), color = DA.muted, modifier = Modifier.padding(bottom = 8.dp))
        }
        Spacer(Modifier.height(12.dp))
        ProgressBar(activeDays / goalDays.coerceAtLeast(1).toFloat(), height = 10.dp)
    }
}

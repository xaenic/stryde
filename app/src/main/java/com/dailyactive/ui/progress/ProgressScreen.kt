package com.dailyactive.ui.progress

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import com.dailyactive.domain.ProgressMetric
import com.dailyactive.domain.cumulativeByWeek
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.formatElevation
import com.dailyactive.domain.progressPercent
import com.dailyactive.domain.progressWeekCount
import com.dailyactive.domain.progressWeekIndex
import com.dailyactive.domain.yearToDate
import com.dailyactive.ui.components.CardTone
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.EmptyState
import com.dailyactive.ui.components.tabular
import com.dailyactive.ui.goals.BackTopBar
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.pressClickable
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

/** What the type picker can hold: every type, or one. */
private const val ALL_TYPES = ""

@Composable
private fun ProgressMetric.label(): String = stringResource(
    when (this) {
        ProgressMetric.Distance -> R.string.progress_metric_distance
        ProgressMetric.Time -> R.string.progress_metric_time
        ProgressMetric.Elevation -> R.string.progress_metric_elevation
        ProgressMetric.Sessions -> R.string.progress_metric_sessions
    },
)

@Composable
private fun formatMetric(metric: ProgressMetric, value: Double, miles: Boolean): String = when (metric) {
    ProgressMetric.Distance -> formatDistance(value, miles)
    ProgressMetric.Time -> formatDuration(value.toInt())
    ProgressMetric.Elevation -> formatElevation(value, miles).removePrefix("+")
    ProgressMetric.Sessions -> value.toInt().let { pluralStringResource(R.plurals.progress_sessions_count, it, it) }
}

/**
 * Strava-style Progress: this year's running total week by week against last year's, for one
 * metric and one activity type (or all of them), each picked from a sheet.
 */
@Composable
fun ProgressScreen(nav: Nav) {
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    var metricName by rememberSaveable { mutableStateOf(ProgressMetric.Distance.name) }
    var typeId by rememberSaveable { mutableStateOf(ALL_TYPES) }
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val metric = ProgressMetric.entries.firstOrNull { it.name == metricName } ?: ProgressMetric.Distance
    val today = overview.today
    val year = today.year
    val miles = overview.settings.useMiles
    val sessions = remember(overview.sessions) { overview.sessions.map { it.session } }
    // Types logged in either year, in the user's order: the only ones worth picking.
    val types = remember(sessions, overview.types, year) {
        val used = sessions.filter { LocalDate.ofEpochDay(it.epochDay).year in (year - 1)..year }.mapTo(HashSet()) { it.typeId }
        overview.types.filter { it.id in used }
    }
    val type = types.firstOrNull { it.id == typeId }
    val typesById = overview.typesById
    val include: (Session) -> Boolean = remember(type, typesById) {
        if (type != null) { s -> s.typeId == type.id }
        // "All" means activity: rides that don't count toward streaks would swamp the distance.
        else { s -> typesById[s.typeId]?.countsAsActive ?: true }
    }
    val thisYear = remember(sessions, metric, include, today) { cumulativeByWeek(sessions, year, metric, today, include) }
    val lastYear = remember(sessions, metric, include, year) { cumulativeByWeek(sessions, year - 1, metric, include = include) }
    val comparison = remember(sessions, metric, include, today) { yearToDate(sessions, today, metric, include) }
    val weeks = maxOf(progressWeekCount(year), progressWeekCount(year - 1))

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        BackTopBar(stringResource(R.string.progress_title), onBack = { nav.back() })
        if (!overview.loaded) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = DA.volt) }
            return@Column
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = BottomBarClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("pickers") {
                Row(Modifier.fillMaxWidth().slideUp("progress-pickers"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PickerPill(metric.label(), Modifier.weight(1f)) { picking = PICK_METRIC }
                    PickerPill(type?.name ?: stringResource(R.string.progress_all_types), Modifier.weight(1f)) { picking = PICK_TYPE }
                }
            }
            item("headline") {
                Headline(metric, comparison.thisYear, comparison.lastYear, progressPercent(comparison), miles, year, Modifier.scaleUp("progress-headline"))
            }
            if (thisYear.lastOrNull() == 0.0 && lastYear.lastOrNull() == 0.0) {
                item("empty") {
                    DACard(Modifier.fillMaxWidth().scaleUp("progress-empty"), padding = 0.dp, tone = CardTone.Quiet) {
                        EmptyState(Icons.AutoMirrored.Rounded.ShowChart, stringResource(R.string.progress_empty_title), stringResource(R.string.progress_empty_body))
                    }
                }
            } else {
                item("chart") {
                    DACard(Modifier.fillMaxWidth().scaleUp("progress-chart")) {
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Legend(year.toString(), DA.volt)
                            Legend((year - 1).toString(), DA.muted)
                            Spacer(Modifier.weight(1f))
                            Text(stringResource(R.string.progress_by_week), style = MaterialTheme.typography.labelSmall, color = DA.muted)
                        }
                        Spacer(Modifier.height(10.dp))
                        ProgressLines(thisYear, lastYear, weeks, chartKey = "progress-lines")
                        Spacer(Modifier.height(6.dp))
                        MonthAxis(year)
                    }
                }
                item("totals") {
                    DACard(Modifier.fillMaxWidth().scaleUp("progress-totals"), tone = CardTone.Quiet) {
                        TotalRow(stringResource(R.string.progress_last_year_total, year - 1), formatMetric(metric, lastYear.lastOrNull() ?: 0.0, miles))
                        Spacer(Modifier.height(8.dp))
                        TotalRow(stringResource(R.string.progress_this_week), formatMetric(metric, weekGain(thisYear), miles))
                    }
                }
            }
        }
    }

    when (picking) {
        PICK_METRIC -> OptionSheet(
            stringResource(R.string.progress_pick_metric),
            ProgressMetric.entries.map { it.name to it.label() },
            selected = metric.name,
            onPick = { metricName = it },
            onDismiss = { picking = null },
        )
        PICK_TYPE -> OptionSheet(
            stringResource(R.string.progress_pick_type),
            listOf(ALL_TYPES to stringResource(R.string.progress_all_types)) + types.map { it.id to it.name },
            selected = type?.id ?: ALL_TYPES,
            onPick = { typeId = it },
            onDismiss = { picking = null },
        )
    }
}

private const val PICK_METRIC = "metric"
private const val PICK_TYPE = "type"

/** What this week added so far: the last step of the running total. */
private fun weekGain(series: List<Double>): Double = when (series.size) {
    0 -> 0.0
    1 -> series[0]
    else -> series.last() - series[series.lastIndex - 1]
}

@Composable
private fun Headline(metric: ProgressMetric, current: Double, previous: Double, percent: Int?, miles: Boolean, year: Int, modifier: Modifier) {
    DACard(modifier.fillMaxWidth(), padding = 20.dp, tone = CardTone.Hero) {
        Text(stringResource(R.string.progress_year_to_date, year).uppercase(), style = Eyebrow)
        Spacer(Modifier.height(4.dp))
        Text(
            formatMetric(metric, current, miles), style = MaterialTheme.typography.displaySmall.tabular(), color = DA.volt,
            maxLines = 1, modifier = Modifier.pop(current),
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (percent != null) {
                val up = percent >= 0
                val tint = if (up) DA.good else DA.bad
                Text(
                    (if (up) "+" else "−") + "${kotlin.math.abs(percent)}%",
                    style = MaterialTheme.typography.titleSmall.tabular(), color = tint,
                    modifier = Modifier.clip(CircleShape).background(tint.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
            Text(
                if (previous > 0) stringResource(R.string.progress_vs_last_year, formatMetric(metric, previous, miles), year - 1)
                else stringResource(R.string.progress_nothing_last_year, year - 1),
                style = MaterialTheme.typography.bodyMedium, color = DA.text2, modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun Legend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = DA.text2)
    }
}

/** Month names under the chart, each at the week the month starts in. */
@Composable
private fun MonthAxis(year: Int) {
    val weeks = maxOf(progressWeekCount(year), progressWeekCount(year - 1))
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 16.dp)) {
        val inset = 6.dp
        val span = maxWidth - inset * 2
        for (month in listOf(1, 4, 7, 10)) {
            val week = progressWeekIndex(LocalDate.of(year, month, 1))
            val name = java.time.Month.of(month).getDisplayName(TextStyle.SHORT, Locale.getDefault())
            Text(
                name, style = MaterialTheme.typography.labelSmall, color = DA.text2,
                modifier = Modifier.padding(start = inset + span * (week / (weeks - 1f))),
            )
        }
    }
}

@Composable
private fun TotalRow(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = DA.text2, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.titleSmall.tabular())
    }
}

/** One picker: the current choice, opening a sheet of options. */
@Composable
private fun PickerPill(label: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier.pressClickable(onClick = onClick).heightIn(min = 48.dp).clip(shape).background(DA.surface).border(1.dp, DA.line, shape)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1, modifier = Modifier.weight(1f))
        Icon(Icons.Rounded.ExpandMore, null, tint = DA.muted)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OptionSheet(title: String, options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = DA.surface) {
        Text(title, Modifier.padding(horizontal = 20.dp, vertical = 6.dp), style = MaterialTheme.typography.titleLarge)
        LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 24.dp)) {
            items(options, key = { it.first }) { (id, label) ->
                Row(
                    Modifier.fillMaxWidth().pressClickable(onClickLabel = label) { onPick(id); onDismiss() }
                        .heightIn(min = 52.dp).padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    if (id == selected) Icon(Icons.Rounded.Check, null, tint = DA.volt)
                }
            }
        }
    }
}

/** The quiet Stats row that opens Progress. */
@Composable
fun ProgressEntryRow(modifier: Modifier = Modifier, onClick: () -> Unit) {
    DACard(modifier.fillMaxWidth(), onClick = onClick, padding = 14.dp, tone = CardTone.Quiet) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(DA.volt.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(Icons.AutoMirrored.Rounded.ShowChart, null, tint = DA.volt, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.progress_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.progress_entry_body), style = MaterialTheme.typography.labelSmall, color = DA.text2)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = DA.muted)
        }
    }
}

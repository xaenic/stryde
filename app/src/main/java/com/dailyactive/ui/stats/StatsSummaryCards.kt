package com.dailyactive.ui.stats

import com.dailyactive.ui.i18n.appPlural
import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dailyactive.data.ActivityType
import com.dailyactive.domain.StatsMonth
import com.dailyactive.domain.StatsRecords
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.formatPace
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs

internal data class RecordCard(val key: String, val title: String, val value: String, val detail: String? = null)

private val recordDate: DateTimeFormatter get() = com.dailyactive.ui.i18n.localDate("MMM d")
private val fullMonth: DateTimeFormatter get() = com.dailyactive.ui.i18n.localDate("MMMM")

internal fun recordCards(records: StatsRecords, types: Map<String, ActivityType>, miles: Boolean): List<RecordCard> = buildList {
    val longest = records.longestSession
    val farthest = records.farthestSession
    val week = records.mostActiveWeek
    val month = records.mostActiveMonth
    val busiest = records.mostSessions
    add(RecordCard("longest", appString(R.string.stats_longest_session), longest?.let { formatDuration(it.durationSec) } ?: "—",
        longest?.let { LocalDate.ofEpochDay(it.epochDay).format(recordDate) }))
    add(RecordCard("farthest", appString(R.string.stats_farthest_distance), farthest?.distanceM?.let { formatDistance(it, miles) } ?: "—",
        farthest?.let { LocalDate.ofEpochDay(it.epochDay).format(recordDate) }))
    val paceTypes = (types.values.filter { it.tracksDistance && (it.enabled || it.id in records.fastestPace) }
        .map { it.id } + records.fastestPace.keys).distinct()
    paceTypes.forEach { id ->
        val session = records.fastestPace[id]
        add(RecordCard(
            "pace-$id", appString(R.string.stats_fastest_pace, types[id]?.name ?: id),
            session?.let { formatPace(it.durationSec, it.distanceM, miles) } ?: "—",
            session?.let { LocalDate.ofEpochDay(it.epochDay).format(recordDate) },
        ))
    }
    add(RecordCard("week", appString(R.string.stats_most_active_week), week?.let { appString(R.string.settings_minutes_value, it.activeMinutes) } ?: "—",
        week?.let { appString(R.string.stats_week_of, it.monday.format(recordDate)) }))
    add(RecordCard("month", appString(R.string.stats_most_active_month), month?.let { appString(R.string.settings_minutes_value, it.second) } ?: "—",
        month?.first?.format(fullMonth)))
    add(RecordCard("streak", appString(R.string.stats_longest_streak), appPlural(R.plurals.stats_streak_days, records.longestStreak, records.longestStreak)))
    add(RecordCard("busiest", appString(R.string.stats_most_sessions_in_a_day),
        busiest?.sessions?.size?.let { appPlural(R.plurals.stats_sessions_count, it, it) } ?: "—",
        busiest?.date?.format(recordDate)))
}

@Composable
internal fun PersonalRecordCard(record: RecordCard) {
    DACard(Modifier.fillMaxWidth().scaleUp(record.key)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(38.dp).background(DA.sunrise.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.WorkspacePremium, contentDescription = null, tint = DA.sunrise, modifier = Modifier.size(22.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(record.title, style = MaterialTheme.typography.titleSmall)
                record.detail?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = DA.text2) }
            }
            Text(record.value, style = MaterialTheme.typography.titleMedium, color = DA.volt)
        }
    }
}

@Composable
internal fun MonthlySummaryCard(summary: StatsMonth, miles: Boolean) {
    val change = summary.percentChange
    val minutesIncreasing = change == null || change > 0
    val color = when {
        minutesIncreasing -> DA.good
        change < 0 -> DA.sunrise
        else -> DA.text2
    }
    val previous = summary.month.minusMonths(1).format(fullMonth)
    DACard(Modifier.fillMaxWidth().scaleUp(summary.month)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(summary.month.format(fullMonth), style = MaterialTheme.typography.titleMedium)
            Text(
                "${summary.sessions} ${if (summary.sessions == 1) "session" else "sessions"}   ·   " +
                    "${formatDuration(summary.seconds)}   ·   ${formatDistance(summary.meters, miles)}",
                style = MaterialTheme.typography.bodyMedium, color = DA.text2,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (change != 0.0) {
                    Icon(
                        if (minutesIncreasing) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                        contentDescription = if (minutesIncreasing) stringResource(R.string.stats_increase) else stringResource(R.string.stats_decrease),
                        modifier = Modifier.size(14.dp), tint = color,
                    )
                }
                val delta = when (change) {
                    null -> stringResource(R.string.stats_new_activity_time_vs, previous)
                    0.0 -> stringResource(R.string.stats_activity_time_unchanged_vs, previous)
                    else -> stringResource(R.string.stats_activity_time_change, "%.0f".format(abs(change)), previous)
                }
                Text(delta, color = color, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

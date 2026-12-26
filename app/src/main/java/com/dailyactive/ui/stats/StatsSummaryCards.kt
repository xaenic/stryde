package com.dailyactive.ui.stats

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

private val recordDate = DateTimeFormatter.ofPattern("MMM d")
private val fullMonth = DateTimeFormatter.ofPattern("MMMM")

internal fun recordCards(records: StatsRecords, types: Map<String, ActivityType>, miles: Boolean): List<RecordCard> = buildList {
    val longest = records.longestSession
    val farthest = records.farthestSession
    val week = records.mostActiveWeek
    val month = records.mostActiveMonth
    val busiest = records.mostSessions
    add(RecordCard("longest", "Longest session", longest?.let { formatDuration(it.durationSec) } ?: "—",
        longest?.let { LocalDate.ofEpochDay(it.epochDay).format(recordDate) }))
    add(RecordCard("farthest", "Farthest distance", farthest?.distanceM?.let { formatDistance(it, miles) } ?: "—",
        farthest?.let { LocalDate.ofEpochDay(it.epochDay).format(recordDate) }))
    val paceTypes = (types.values.filter { it.tracksDistance && (it.enabled || it.id in records.fastestPace) }
        .map { it.id } + records.fastestPace.keys).distinct()
    paceTypes.forEach { id ->
        val session = records.fastestPace[id]
        add(RecordCard(
            "pace-$id", "Fastest pace · ${types[id]?.name ?: id}",
            session?.let { formatPace(it.durationSec, it.distanceM, miles) } ?: "—",
            session?.let { LocalDate.ofEpochDay(it.epochDay).format(recordDate) },
        ))
    }
    add(RecordCard("week", "Most active week", week?.let { "${it.activeMinutes} min" } ?: "—",
        week?.let { "Week of ${it.monday.format(recordDate)}" }))
    add(RecordCard("month", "Most active month", month?.let { "${it.second} min" } ?: "—",
        month?.first?.format(fullMonth)))
    add(RecordCard("streak", "Longest streak", if (records.longestStreak == 1) "1 day" else "${records.longestStreak} days"))
    add(RecordCard("busiest", "Most sessions in a day",
        busiest?.sessions?.size?.let { if (it == 1) "1 session" else "$it sessions" } ?: "—",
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
                        contentDescription = if (minutesIncreasing) "Increase" else "Decrease",
                        modifier = Modifier.size(14.dp), tint = color,
                    )
                }
                val delta = when (change) {
                    null -> "New activity time vs $previous"
                    0.0 -> "Activity time unchanged vs $previous"
                    else -> "${"%.0f".format(abs(change))}% activity time vs $previous"
                }
                Text(delta, color = color, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

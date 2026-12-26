package com.dailyactive.ui.stats

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dailyactive.data.ActivityType
import com.dailyactive.domain.ActivityMix
import com.dailyactive.domain.TimeOfDay
import com.dailyactive.domain.YearStats
import com.dailyactive.domain.formatDuration
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import kotlin.math.atan2
import kotlin.math.roundToInt

@Composable
internal fun ActivityMixChart(mix: List<ActivityMix>, types: Map<String, ActivityType>) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val reveal = chartEntrance(950)
    val total = mix.sumOf { it.seconds }
    val selectedType = mix.firstOrNull { it.typeId == selected }

    fun pick(id: String) {
        selected = if (selected == id) null else id
    }

    DACard(Modifier.fillMaxWidth().scaleUp("activity-mix")) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SectionHeader(stringResource(R.string.stats_activity_mix), stringResource(R.string.stats_time_by_activity), Modifier.fillMaxWidth())
            if (total == 0) {
                Text(stringResource(R.string.stats_mix_empty), Modifier.fillMaxWidth(), color = DA.text2)
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Canvas(
                        Modifier.size(192.dp).pointerInput(mix) {
                            detectTapGestures { point ->
                                val delta = point - Offset(size.width / 2f, size.height / 2f)
                                val radius = size.width / 2f
                                if (delta.getDistance() !in radius - 32.dp.toPx()..radius) return@detectTapGestures
                                val angle = ((Math.toDegrees(atan2(delta.y, delta.x).toDouble()) + 450) % 360)
                                var boundary = 0.0
                                val slice = mix.firstOrNull {
                                    boundary += it.seconds / total.toDouble() * 360
                                    angle < boundary
                                }
                                slice?.let { pick(it.typeId) }
                            }
                        },
                    ) {
                        val edge = 14.dp.toPx()
                        val arcSize = Size(size.width - 2 * edge, size.height - 2 * edge)
                        val origin = Offset(edge, edge)
                        drawArc(DA.surface3, 0f, 360f, false, origin, arcSize, style = Stroke(18.dp.toPx()))
                        var start = 0f
                        mix.forEach { slice ->
                            val sweep = slice.seconds / total.toFloat() * 360
                            val gap = if (mix.size > 1) minOf(3f, sweep * 0.15f) else 0f
                            val drawn = (reveal.value * 360 - start).coerceIn(0f, sweep) - gap
                            if (drawn > 0) {
                                val color = types[slice.typeId]?.let { Color(it.color) } ?: DA.muted
                                val focused = slice.typeId == selected
                                drawArc(
                                    color.copy(alpha = if (selectedType == null || focused) 1f else 0.35f),
                                    start - 90f + gap / 2, drawn, false, origin, arcSize,
                                    style = Stroke(if (focused) 25.dp.toPx() else 18.dp.toPx()),
                                )
                            }
                            start += sweep
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.pop(selected.orEmpty(), selected != null)) {
                        Text(
                            selectedType?.let { "${(100.0 * it.seconds / total).roundToInt()}%" } ?: formatDuration(total),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            selectedType?.let { formatDuration(it.seconds) } ?: stringResource(R.string.stats_total_time),
                            style = MaterialTheme.typography.labelSmall, color = DA.text2,
                        )
                    }
                }
                mix.forEach { slice ->
                    val type = types[slice.typeId]
                    val focused = selected == slice.typeId
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(if (focused) DA.surface3 else Color.Transparent)
                            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.stats_show_activity_share)) { pick(slice.typeId) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(9.dp).background(type?.let { Color(it.color) } ?: DA.muted, CircleShape))
                        Text(type?.name ?: slice.typeId, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text(formatDuration(slice.seconds), style = MaterialTheme.typography.labelMedium, color = DA.text2)
                        Text("${(100.0 * slice.seconds / total).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
internal fun DistributionCharts(stats: YearStats) {
    DACard(Modifier.fillMaxWidth().scaleUp("distribution")) {
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            SectionHeader(stringResource(R.string.stats_activity_patterns), stringResource(R.string.stats_when_you_log_time))
            DistributionBars(stringResource(R.string.stats_day_of_week), java.time.DayOfWeek.entries.map { it.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()) }, stats.weekdaySeconds, DA.volt)
            DistributionBars(stringResource(R.string.stats_time_of_day), TimeOfDay.entries.map { stringResource(timeOfDayLabel(it)) }, stats.timeOfDaySeconds, DA.sky)
        }
    }
}

@Composable
private fun DistributionBars(title: String, labels: List<String>, seconds: List<Int>, color: Color) {
    val reveal = chartEntrance()
    val max = seconds.max().coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = DA.text2)
        Canvas(
            Modifier.fillMaxWidth().height(64.dp).semantics {
                contentDescription = labels.zip(seconds).joinToString { (label, time) -> "$label, ${formatDuration(time)}" }
            },
        ) {
            val slot = size.width / seconds.size
            val bar = slot * 0.56f
            seconds.forEachIndexed { index, value ->
                val x = slot * index + (slot - bar) / 2
                val h = value / max.toFloat() * size.height * reveal.value
                drawRoundRect(DA.surface3, Offset(x, 0f), Size(bar, size.height), CornerRadius(5.dp.toPx()))
                if (h > 0f) drawRoundRect(color, Offset(x, size.height - h), Size(bar, h), CornerRadius(5.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { index, label ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, style = MaterialTheme.typography.labelSmall, color = DA.text2)
                    Text("${seconds[index] / 60}m", style = MaterialTheme.typography.labelSmall, color = color)
                }
            }
        }
    }
}

private fun timeOfDayLabel(time: TimeOfDay) = when (time) {
    TimeOfDay.Morning -> R.string.stats_morning
    TimeOfDay.Afternoon -> R.string.stats_afternoon
    TimeOfDay.Evening -> R.string.stats_evening
    TimeOfDay.Night -> R.string.stats_night
}

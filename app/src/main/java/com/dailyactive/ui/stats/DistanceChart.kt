package com.dailyactive.ui.stats

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.dailyactive.data.AppSettings
import com.dailyactive.domain.YearStats
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.fromMeters
import com.dailyactive.domain.distanceUnit
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp
import java.text.NumberFormat
import kotlin.math.roundToInt

@Composable
internal fun DistanceChart(stats: YearStats, settings: AppSettings) {
    val reveal = chartEntrance(880)
    val distance = stats.distance
    val inProgress = distance.cumulativeMeters.size in 2..stats.days.size
    val goal = settings.yearGoalKm * 1000.0
    val projection = distance.projectedMeters?.takeIf { inProgress }
    val maximum = maxOf(goal, distance.totalMeters, projection ?: 0.0, 1.0) * 1.12
    val hasDistance = distance.totalMeters > 0
    DACard(Modifier.fillMaxWidth().scaleUp("distance-chart")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SectionHeader(stringResource(R.string.stats_year_distance_goal), formatDistance(distance.totalMeters, settings.useMiles))
            Text(stringResource(R.string.stats_goal_distance, formatDistance(goal, settings.useMiles)), style = MaterialTheme.typography.labelMedium, color = DA.sunrise)
            Canvas(Modifier.fillMaxWidth().height(126.dp)) {
                val edge = 4.dp.toPx()
                val bottom = size.height - edge
                val height = bottom - edge
                fun point(day: Int, meters: Double, progress: Float = 1f) = Offset(
                    edge + day / stats.days.size.toFloat() * (size.width - 2 * edge),
                    bottom - (meters / maximum).toFloat() * height * progress,
                )
                val dash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                for (month in listOf(0, 3, 6, 9)) {
                    val x = point(stats.months[month].month.atDay(1).dayOfYear - 1, 0.0).x
                    drawLine(DA.line, Offset(x, edge), Offset(x, bottom), 1.dp.toPx())
                }
                drawLine(DA.line, point(0, 0.0), point(stats.days.size, 0.0), 1.dp.toPx())
                drawLine(DA.sunrise, point(0, goal), point(stats.days.size, goal), 1.5.dp.toPx())
                val progress = reveal.value
                if (hasDistance) {
                    val path = Path().apply {
                        moveTo(edge, bottom)
                        distance.cumulativeMeters.forEachIndexed { index, meters ->
                            val p = point(index, meters, progress)
                            lineTo(p.x, p.y)
                        }
                    }
                    drawPath(path, DA.volt, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                    val current = point(distance.cumulativeMeters.lastIndex, distance.totalMeters, progress)
                    if (projection != null) {
                        drawLine(
                            DA.sky.copy(alpha = progress), current, point(stats.days.size, projection, progress),
                            2.dp.toPx(), pathEffect = dash,
                        )
                    }
                    drawCircle(DA.volt, 3.5.dp.toPx(), current)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(1, 4, 7, 10, 12).map { java.time.Month.of(it).getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault()) }.forEach {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = DA.text2)
                }
            }
            if (projection != null) {
                Text(stringResource(R.string.stats_on_pace_for, projectionDistance(projection, settings.useMiles)), color = DA.sky,
                    style = MaterialTheme.typography.bodyMedium)
            } else if (!hasDistance) {
                Text(stringResource(R.string.stats_distance_goal_empty), color = DA.text2,
                    style = MaterialTheme.typography.bodySmall)
            }
            if (inProgress) {
                val activeDays = distance.projectedActiveDays?.roundToInt()
                if (activeDays != null) {
                    Text(pluralStringResource(R.plurals.stats_on_pace_active_days, activeDays, activeDays), color = DA.text2, style = MaterialTheme.typography.bodySmall)
                }
                distance.metersAtActiveDayGoal?.let {
                    Text(
                        stringResource(R.string.stats_at_active_days, settings.yearGoalDays, projectionDistance(it, settings.useMiles)),
                        color = DA.text2, style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

private fun projectionDistance(meters: Double, miles: Boolean): String {
    val formatter = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
    return "${formatter.format(fromMeters(meters, miles))} ${distanceUnit(miles)}"
}

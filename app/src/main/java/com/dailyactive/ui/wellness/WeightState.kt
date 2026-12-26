package com.dailyactive.ui.wellness

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.WeightEntry
import com.dailyactive.domain.WeightPoint
import com.dailyactive.domain.WeightTrend
import com.dailyactive.domain.changeSinceYearStart
import com.dailyactive.domain.dailyWeights
import com.dailyactive.domain.movingAverage
import com.dailyactive.domain.weightTrend
import com.dailyactive.ui.appGraph
import java.time.LocalDate

/** Everything the weight card, chart and screen show, derived once from the entries. */
class WeightData(val entries: List<WeightEntry>, today: LocalDate) {
    val points: List<WeightPoint> = dailyWeights(entries.map { it.epochDay to it.kg })
    val average: List<WeightPoint> = movingAverage(points)
    val latest: WeightEntry? = entries.maxByOrNull { it.at }
    val trend: WeightTrend = weightTrend(points)
    val sinceYearStart: Double? = changeSinceYearStart(points, today)
    val year = today.year
}

/** The weigh-ins, live; null while loading. */
@Composable
fun rememberWeightData(today: LocalDate = LocalDate.now()): WeightData? {
    val graph = appGraph()
    val entries by graph.weights.all.collectAsStateWithLifecycle(null)
    return remember(entries, today) { entries?.let { WeightData(it, today) } }
}

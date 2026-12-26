package com.dailyactive.domain

import java.time.LocalDate
import java.util.Locale
import kotlin.math.abs

const val KG_PER_LB = 0.45359237

/** One day's body weight in kilograms (the mean when a day has several entries). */
data class WeightPoint(val epochDay: Long, val kg: Double)

enum class WeightTrend { Up, Down, Flat }

/** Weights are stored in kg; [lb] follows the "miles" units setting. */
fun fromKg(kg: Double, lb: Boolean) = if (lb) kg / KG_PER_LB else kg
fun toKg(value: Double, lb: Boolean) = if (lb) value * KG_PER_LB else value
fun weightUnit(lb: Boolean) = if (lb) "lb" else "kg"

fun formatWeight(kg: Double, lb: Boolean): String =
    String.format(Locale.getDefault(), "%.1f %s", fromKg(kg, lb), weightUnit(lb))

/** "+1.2 kg", "−0.8 kg", "±0.0 kg". */
fun formatWeightChange(deltaKg: Double, lb: Boolean): String {
    val v = fromKg(deltaKg, lb)
    val rounded = Math.round(abs(v) * 10) / 10.0
    val sign = when {
        rounded == 0.0 -> "±"
        v > 0 -> "+"
        else -> "−"
    }
    return String.format(Locale.getDefault(), "%s%.1f %s", sign, rounded, weightUnit(lb))
}

/** Collapses entries to one point per day (the day's mean), oldest first. */
fun dailyWeights(entries: List<Pair<Long, Double>>): List<WeightPoint> =
    entries.groupBy({ it.first }, { it.second })
        .map { (day, kgs) -> WeightPoint(day, kgs.average()) }
        .sortedBy { it.epochDay }

/**
 * Trailing moving average: each point becomes the mean of the points in the [windowDays] days
 * ending on its day. Time-based rather than count-based, so gaps between weigh-ins don't stretch it.
 */
fun movingAverage(points: List<WeightPoint>, windowDays: Int = 7): List<WeightPoint> {
    val sorted = points.sortedBy { it.epochDay }
    var from = 0
    var sum = 0.0
    return sorted.mapIndexed { i, p ->
        sum += p.kg
        while (sorted[from].epochDay <= p.epochDay - windowDays) {
            sum -= sorted[from].kg
            from++
        }
        WeightPoint(p.epochDay, sum / (i - from + 1))
    }
}

/**
 * Change from the start of [today]'s year to the latest weigh-in: the baseline is the last weight
 * before 1 January, or the first one of the year when there is none. Null with fewer than two weigh-ins.
 */
fun changeSinceYearStart(points: List<WeightPoint>, today: LocalDate): Double? {
    val sorted = points.sortedBy { it.epochDay }
    if (sorted.size < 2) return null
    val yearStart = LocalDate.of(today.year, 1, 1).toEpochDay()
    val latest = sorted.last()
    if (latest.epochDay < yearStart) return null
    val baseline = sorted.lastOrNull { it.epochDay < yearStart } ?: sorted.first()
    if (baseline === latest) return null
    return latest.kg - baseline.kg
}

/**
 * Direction of the 7-day average now compared with a week earlier. Changes under [flatKg] read as
 * flat, so day-to-day water weight doesn't flip the arrow.
 */
fun weightTrend(points: List<WeightPoint>, flatKg: Double = 0.2): WeightTrend {
    val avg = movingAverage(points)
    if (avg.size < 2) return WeightTrend.Flat
    val latest = avg.last()
    val earlier = avg.lastOrNull { it.epochDay <= latest.epochDay - 7 } ?: avg.first()
    val delta = latest.kg - earlier.kg
    return when {
        delta > flatKg -> WeightTrend.Up
        delta < -flatKg -> WeightTrend.Down
        else -> WeightTrend.Flat
    }
}

/** Parses a typed weight ("72,4" or "72.4") in display units to kg, or null when it isn't a plausible weight. */
fun parseWeight(text: String, lb: Boolean): Double? {
    val v = text.trim().replace(',', '.').toDoubleOrNull() ?: return null
    val kg = toKg(v, lb)
    return kg.takeIf { it in 20.0..400.0 }
}

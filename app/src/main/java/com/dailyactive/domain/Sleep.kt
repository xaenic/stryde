package com.dailyactive.domain

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlin.math.sqrt

/*
 * Sleep: nights, averages and a consistency score. A night belongs to the local date you woke up on,
 * so "last night" is today's entry.
 */

/** One stretch of sleep, from the database or Health Connect. Times are epoch millis. */
data class SleepSpan(val bedAt: Long, val wakeAt: Long, val quality: Int? = null)

/** Everything slept on one wake-up date, naps and broken sleep included. */
data class SleepNight(
    val wakeDay: LocalDate,
    val minutes: Int,
    /** Average quality 1–5 of the spans that were rated, or null. */
    val quality: Double?,
    /** Minutes from midnight of the first bedtime (may be negative: 23:00 is -60). */
    val bedMinute: Int,
    /** Minutes from midnight of the last wake-up. */
    val wakeMinute: Int,
)

object SleepDefaults {
    const val TARGET_MIN_MINUTES = 7 * 60
    const val TARGET_MAX_MINUTES = 9 * 60
    /** Anything longer is almost certainly a typo (or a missed wake-up), not a night. */
    const val MAX_SPAN_MINUTES = 16 * 60
}

/**
 * The bed and wake instants for a night that ended on [wakeDay]. A bedtime later in the clock than
 * the wake time (23:30 → 07:00) means you went to bed the evening before.
 */
fun nightTimes(wakeDay: LocalDate, bedTime: LocalTime, wakeTime: LocalTime, zone: ZoneId): Pair<Long, Long> {
    val wake = wakeDay.atTime(wakeTime).atZone(zone)
    val bedDay = if (!bedTime.isBefore(wakeTime)) wakeDay.minusDays(1) else wakeDay
    val bed = bedDay.atTime(bedTime).atZone(zone)
    return bed.toInstant().toEpochMilli() to wake.toInstant().toEpochMilli()
}

fun sleepMinutes(bedAt: Long, wakeAt: Long): Int = ((wakeAt - bedAt) / 60_000L).toInt().coerceAtLeast(0)

fun validSleepSpan(bedAt: Long, wakeAt: Long): Boolean =
    wakeAt > bedAt && sleepMinutes(bedAt, wakeAt) in 15..SleepDefaults.MAX_SPAN_MINUTES

fun wakeDayOf(wakeAt: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(wakeAt).atZone(zone).toLocalDate()

/** Groups spans into nights by wake-up date, newest first. */
fun sleepNights(spans: List<SleepSpan>, zone: ZoneId): List<SleepNight> =
    spans.filter { validSleepSpan(it.bedAt, it.wakeAt) }
        .groupBy { wakeDayOf(it.wakeAt, zone) }
        .map { (day, list) ->
            val midnight = day.atStartOfDay(zone).toInstant().toEpochMilli()
            val rated = list.mapNotNull { it.quality?.coerceIn(1, 5) }
            SleepNight(
                wakeDay = day,
                minutes = list.sumOf { sleepMinutes(it.bedAt, it.wakeAt) },
                quality = if (rated.isEmpty()) null else rated.average(),
                bedMinute = ((list.minOf { it.bedAt } - midnight) / 60_000L).toInt(),
                wakeMinute = ((list.maxOf { it.wakeAt } - midnight) / 60_000L).toInt(),
            )
        }
        .sortedByDescending { it.wakeDay }

/** Nights in the 7 days ending [today]. */
fun lastWeek(nights: List<SleepNight>, today: LocalDate): List<SleepNight> =
    nights.filter { !it.wakeDay.isAfter(today) && it.wakeDay.isAfter(today.minusDays(7)) }

/** Average minutes per logged night over the week ending [today]; null with nothing logged. */
fun weeklyAverageSleep(nights: List<SleepNight>, today: LocalDate): Int? =
    lastWeek(nights, today).takeIf { it.isNotEmpty() }?.map { it.minutes }?.average()?.roundToInt()

private fun standardDeviation(values: List<Int>): Double {
    val mean = values.average()
    return sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
}

/**
 * 0–100: how regular bed and wake times were over the 14 nights ending [today]. The average spread
 * (standard deviation) of the two is mapped so 0 min is 100 and 90 min or more is 0. Needs three nights.
 */
fun sleepConsistency(nights: List<SleepNight>, today: LocalDate): Int? {
    val recent = nights.filter { !it.wakeDay.isAfter(today) && it.wakeDay.isAfter(today.minusDays(14)) }
    if (recent.size < 3) return null
    val spread = (standardDeviation(recent.map { it.bedMinute }) + standardDeviation(recent.map { it.wakeMinute })) / 2
    return (100 - spread / 90.0 * 100).roundToInt().coerceIn(0, 100)
}

/**
 * 0–100 for one night: duration counts most (7–9 h is full marks, falling off either side), quality
 * moves it up to ±15 when rated.
 */
fun nightScore(night: SleepNight): Int {
    val m = night.minutes
    val duration = when {
        m in SleepDefaults.TARGET_MIN_MINUTES..SleepDefaults.TARGET_MAX_MINUTES -> 100.0
        m < SleepDefaults.TARGET_MIN_MINUTES -> (100.0 - (SleepDefaults.TARGET_MIN_MINUTES - m) / 60.0 * 25).coerceAtLeast(10.0)
        else -> (100.0 - (m - SleepDefaults.TARGET_MAX_MINUTES) / 60.0 * 10).coerceAtLeast(60.0)
    }
    val quality = night.quality?.let { (it - 3.0) * 7.5 } ?: 0.0
    return (duration + quality).roundToInt().coerceIn(0, 100)
}

/** The last [count] wake-up dates ending [today], oldest first, with the night (if any) on each. */
fun sleepHistory(nights: List<SleepNight>, today: LocalDate, count: Int): List<Pair<LocalDate, SleepNight?>> {
    val byDay = nights.associateBy { it.wakeDay }
    return (count - 1 downTo 0).map { today.minusDays(it.toLong()).let { d -> d to byDay[d] } }
}

/** "7 h 20 min". */
fun formatSleep(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "$m min"
        m == 0 -> "$h h"
        else -> "$h h ${"%02d".format(m)} min"
    }
}

/** Minutes-from-midnight (possibly negative or past 24 h) back to a clock time. */
fun clockOf(minute: Int): LocalTime = LocalTime.of(Math.floorMod(minute, 24 * 60) / 60, Math.floorMod(minute, 60))

/** How the spread of bed times reads to a person. */
fun consistencyLabel(score: Int): String = when {
    score >= 80 -> "Very regular"
    score >= 60 -> "Fairly regular"
    score >= 40 -> "Irregular"
    else -> "All over the place"
}

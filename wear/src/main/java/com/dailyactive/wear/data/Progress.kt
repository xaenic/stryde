package com.dailyactive.wear.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What the watch home, tile and complication show. Pure, so it's unit-tested. */
data class WatchHome(
    val todayMinutes: Int,
    val goalMinutes: Int,
    val streak: Int,
    /** Monday-first, 7 entries. */
    val week: List<Boolean>,
    val todayIndex: Int,
    /** False until the phone has sent a summary at least once. */
    val synced: Boolean,
    /** The last summary is two or more days old: the streak may have moved since. */
    val stale: Boolean,
) {
    val fraction: Float get() = if (goalMinutes <= 0) 1f else (todayMinutes.toFloat() / goalMinutes).coerceIn(0f, 1f)
    val reached: Boolean get() = todayMinutes >= goalMinutes
    val remaining: Int get() = (goalMinutes - todayMinutes).coerceAtLeast(0)
    val atRisk: Boolean get() = streak > 0 && !reached
}

const val DEFAULT_GOAL_MINUTES = 30

/**
 * Today's state from the phone's last [summary] plus workouts recorded on the watch since it was
 * made ([pending]). The summary may be from an earlier day when the phone is out of reach, so a new
 * day starts at 0 minutes and a new week with empty dots, without waiting for the phone.
 */
fun watchHome(summary: WatchSummary?, pending: List<WearWorkout>, now: Instant, zone: ZoneId): WatchHome {
    val today = now.atZone(zone).toLocalDate()
    val todayIndex = today.dayOfWeek.value - DayOfWeek.MONDAY.value
    val summaryDay = summary?.let { Instant.ofEpochMilli(it.generatedAt).atZone(zone).toLocalDate() }
    val goal = summary?.today?.goalMinutes?.takeIf { it > 0 } ?: DEFAULT_GOAL_MINUTES
    val counts = summary?.types?.associate { it.id to it.countsAsActive }.orEmpty()

    val base = if (summary != null && summaryDay == today) summary.today.minutes else 0
    val extraSec = pending
        .filter { it.endAt > (summary?.generatedAt ?: 0L) }
        .filter { Instant.ofEpochMilli(it.startAt).atZone(zone).toLocalDate() == today }
        .filter { counts[it.typeId] ?: true }
        .sumOf { it.durationSec }
    val minutes = base + extraSec / 60

    val sameWeek = summaryDay != null && weekStart(summaryDay) == weekStart(today)
    val days = (0 until 7).map { i ->
        val fromPhone = sameWeek && summary.week.days.getOrNull(i) == true && i <= todayIndex
        fromPhone || (i == todayIndex && minutes >= goal)
    }

    val gap = summaryDay?.let { ChronoUnit.DAYS.between(it, today) } ?: 0
    val wasActiveToday = summaryDay == today && summary?.week?.days?.getOrNull(todayIndex) == true
    val streakBase = summary?.streak ?: 0
    // Reaching the goal on the watch extends the streak at once; the phone confirms on next sync.
    val streak = if (!wasActiveToday && minutes >= goal && gap <= 1) streakBase + 1 else streakBase

    return WatchHome(
        todayMinutes = minutes,
        goalMinutes = goal,
        streak = streak,
        week = days,
        todayIndex = todayIndex,
        synced = summary != null,
        stale = gap >= 2,
    )
}

fun weekStart(day: LocalDate): LocalDate = day.minusDays((day.dayOfWeek.value - DayOfWeek.MONDAY.value).toLong())

/** Workouts kept for the optimistic total: drop ones the phone has surely counted, and old ones. */
fun prunePending(pending: List<WearWorkout>, now: Long): List<WearWorkout> =
    pending.filter { now - it.endAt < 7 * 24 * 3600_000L }

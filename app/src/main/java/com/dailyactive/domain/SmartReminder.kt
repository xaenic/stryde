package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

/*
 * Smart timing for the daily reminder: it learns when you usually start moving and nudges you a
 * little before. Weekends are learned apart from weekdays because most people move at different
 * times on them; with too few weekend sessions the whole history is used instead.
 */

/** How long before your usual start the nudge arrives. */
const val SMART_LEAD_MINUTES = 30

/** Only recent habits count, so a new routine takes over within a few weeks. */
const val SMART_LOOKBACK_DAYS = 42

/** Fewer sessions than this and the reminder keeps the time you picked. */
const val SMART_MIN_SESSIONS = 4

/** Enough sessions on weekdays (or weekends) alone to learn that group separately. */
const val SMART_MIN_GROUP = 3

data class SmartTime(
    /** The usual start, minute of day, rounded to 5 minutes. */
    val usualMinute: Int,
    /** When the reminder fires: [SMART_LEAD_MINUTES] earlier, never before midnight. */
    val reminderMinute: Int,
    val sampleSize: Int,
)

private fun DayOfWeek.isWeekend() = this == DayOfWeek.SATURDAY || this == DayOfWeek.SUNDAY

/**
 * The learned time for [date], from sessions in the [SMART_LOOKBACK_DAYS] before it that count as
 * active, or null when there isn't enough history yet.
 */
fun smartReminderTime(
    sessions: List<Session>,
    types: Map<String, ActivityType>,
    date: LocalDate,
    zone: ZoneId,
): SmartTime? {
    val from = date.minusDays(SMART_LOOKBACK_DAYS.toLong()).toEpochDay()
    val until = date.toEpochDay()
    val recent = sessions.filter {
        it.epochDay in from until until && (types[it.typeId]?.countsAsActive ?: true)
    }
    if (recent.size < SMART_MIN_SESSIONS) return null
    val weekend = date.dayOfWeek.isWeekend()
    val sameGroup = recent.filter { LocalDate.ofEpochDay(it.epochDay).dayOfWeek.isWeekend() == weekend }
    val sample = if (sameGroup.size >= SMART_MIN_GROUP) sameGroup else recent
    val minutes = sample.map {
        val time = Instant.ofEpochMilli(it.startAt).atZone(zone).toLocalTime()
        time.hour * 60 + time.minute
    }.sorted()
    val median = if (minutes.size % 2 == 1) minutes[minutes.size / 2]
    else (minutes[minutes.size / 2 - 1] + minutes[minutes.size / 2]) / 2
    val usual = (median + 2) / 5 * 5 % (24 * 60)
    return SmartTime(usual, (usual - SMART_LEAD_MINUTES).coerceAtLeast(0), sample.size)
}

/**
 * The next daily reminder after [now]: today or tomorrow at the minute [minuteFor] gives that day
 * (the learned time), or at [fallbackMinute] for a day without one.
 */
fun nextSmartReminder(now: ZonedDateTime, fallbackMinute: Int, minuteFor: (LocalDate) -> Int?): ZonedDateTime {
    var day = now.toLocalDate()
    while (true) {
        val minute = minuteFor(day) ?: fallbackMinute
        val at = day.atTime(LocalTime.ofSecondOfDay(minute * 60L)).atZone(now.zone)
        if (at.isAfter(now)) return at
        day = day.plusDays(1)
    }
}

package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class StatsDay(val date: LocalDate, val activeMinutes: Int, val sessions: List<Session>) {
    val intensity: Int get() = when {
        activeMinutes >= 90 -> 4
        activeMinutes >= 60 -> 3
        activeMinutes >= 30 -> 2
        activeMinutes > 0 -> 1
        else -> 0
    }
}

data class StatsWeek(val monday: LocalDate, val activeMinutes: Int)

data class StatsMonth(
    val month: YearMonth,
    val sessions: Int,
    val seconds: Int,
    val meters: Double,
    val previousSeconds: Int,
) {
    val percentChange: Double? get() = when {
        previousSeconds > 0 -> (seconds.toDouble() / previousSeconds - 1) * 100
        seconds == 0 -> 0.0
        else -> null
    }
}

data class ActivityMix(val typeId: String, val seconds: Int)

enum class TimeOfDay {
    Morning, Afternoon, Evening, Night;

    companion object {
        fun atHour(hour: Int): TimeOfDay = when (hour) {
            in 5..11 -> Morning
            in 12..16 -> Afternoon
            in 17..20 -> Evening
            else -> Night
        }
    }
}

data class StatsRecords(
    val longestSession: Session?,
    val farthestSession: Session?,
    val fastestPace: Map<String, Session>,
    val mostActiveWeek: StatsWeek?,
    val mostActiveMonth: Pair<YearMonth, Int>?,
    val longestStreak: Int,
    val mostSessions: StatsDay?,
)

data class DistanceProgress(
    // One point at the start of the year and one at the end of each elapsed day.
    val cumulativeMeters: List<Double>,
    val projectedMeters: Double?,
    val projectedActiveDays: Double?,
    val metersAtActiveDayGoal: Double?,
) {
    val totalMeters: Double get() = cumulativeMeters.last()
}

data class YearStats(
    val year: Int,
    val days: List<StatsDay>,
    val weeks: List<StatsWeek>,
    val months: List<StatsMonth>,
    val mix: List<ActivityMix>,
    val weekdaySeconds: List<Int>,
    val timeOfDaySeconds: List<Int>,
    val records: StatsRecords,
    val distance: DistanceProgress,
    val activeDayCount: Int,
) {
    val sessionCount: Int get() = months.sumOf { it.sessions }
    val totalSeconds: Int get() = months.sumOf { it.seconds }
    val totalMeters: Double get() = months.sumOf { it.meters }
}

fun statsYears(sessions: List<Session>, goalYear: Int): List<Int> =
    (sessions.map { LocalDate.ofEpochDay(it.epochDay).year } + goalYear).distinct().sortedDescending()

fun calendarMonthDays(month: YearMonth): List<LocalDate?> {
    val offset = month.atDay(1).dayOfWeek.value - 1
    val cellCount = ((offset + month.lengthOfMonth() + 6) / 7) * 7
    return List(cellCount) { index ->
        val day = index - offset + 1
        if (day in 1..month.lengthOfMonth()) month.atDay(day) else null
    }
}

fun yearStats(
    year: Int,
    sessions: List<Session>,
    types: Map<String, ActivityType>,
    today: LocalDate,
    activeDayMinutes: Int,
    activeDayGoal: Int,
    zone: ZoneId = ZoneId.systemDefault(),
): YearStats {
    val start = LocalDate.of(year, 1, 1)
    val dates = List(start.lengthOfYear()) { start.plusDays(it.toLong()) }
    val inYear = sessions.filter { it.epochDay in start.toEpochDay()..dates.last().toEpochDay() }
    val byDate = inYear.groupBy { it.epochDay }
    val activeMinutes = activeMinutesByDay(inYear, types)
    val activeDates = activeDays(activeMinutes, activeDayMinutes)
    val days = dates.map { StatsDay(it, activeMinutes[it] ?: 0, byDate[it.toEpochDay()].orEmpty()) }
    val weeks = days.groupBy { weekStart(it.date) }.map { (monday, week) ->
        StatsWeek(monday, week.sumOf { it.activeMinutes })
    }
    val activeByMonth = days.groupBy { YearMonth.from(it.date) }.mapValues { (_, month) ->
        month.sumOf { it.activeMinutes }
    }
    val previousDecember = YearMonth.of(year - 1, 12)
    var previousSeconds = sessions.filter {
        it.epochDay in previousDecember.atDay(1).toEpochDay()..previousDecember.atEndOfMonth().toEpochDay()
    }.sumOf { it.durationSec }
    val months = inYear.groupBy { LocalDate.ofEpochDay(it.epochDay).monthValue }.let { byMonth ->
        (1..12).map { number ->
            val month = byMonth[number].orEmpty()
            StatsMonth(
                YearMonth.of(year, number), month.size, month.sumOf { it.durationSec },
                month.sumOf { it.distanceM ?: 0.0 }, previousSeconds,
            ).also { previousSeconds = it.seconds }
        }
    }
    val mix = inYear.groupBy { it.typeId }.map { (id, activities) ->
        ActivityMix(id, activities.sumOf { it.durationSec })
    }.filter { it.seconds > 0 }.sortedWith(compareByDescending<ActivityMix> { it.seconds }.thenBy { it.typeId })

    val weekdaySeconds = IntArray(7)
    val timeOfDaySeconds = IntArray(TimeOfDay.entries.size)
    inYear.forEach { session ->
        val day = LocalDate.ofEpochDay(session.epochDay)
        val hour = Instant.ofEpochMilli(session.startAt).atZone(zone).hour
        weekdaySeconds[day.dayOfWeek.value - 1] += session.durationSec
        timeOfDaySeconds[TimeOfDay.atHour(hour).ordinal] += session.durationSec
    }

    val distanceSessions = inYear.filter { (it.distanceM ?: 0.0) > 0 && types[it.typeId]?.tracksDistance != false }
    val records = StatsRecords(
        longestSession = inYear.maxByOrNull { it.durationSec },
        farthestSession = distanceSessions.maxByOrNull { it.distanceM!! },
        fastestPace = distanceSessions.filter { it.durationSec > 0 }.groupBy { it.typeId }.mapValues { (_, group) ->
            group.minBy { it.durationSec / it.distanceM!! }
        },
        mostActiveWeek = weeks.maxByOrNull { it.activeMinutes }?.takeIf { it.activeMinutes > 0 },
        mostActiveMonth = activeByMonth.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.toPair(),
        longestStreak = bestStreak(activeDates),
        mostSessions = days.maxByOrNull { it.sessions.size }?.takeIf { it.sessions.isNotEmpty() },
    )
    val elapsed = (ChronoUnit.DAYS.between(start, today) + 1).coerceIn(0, dates.size.toLong()).toInt()
    val elapsedDays = days.take(elapsed)
    val eligibleByDay = distanceSessions.filter { types[it.typeId]?.countsAsActive != false }
        .groupingBy { it.epochDay }.fold(0.0) { sum, session -> sum + (session.distanceM ?: 0.0) }
    val cumulative = elapsedDays.runningFold(0.0) { sum, day ->
        sum + (eligibleByDay[day.date.toEpochDay()] ?: 0.0)
    }
    val elapsedActive = elapsedDays.count { it.date in activeDates }
    val activeDateMeters = elapsedDays.filter { it.date in activeDates }.sumOf {
        eligibleByDay[it.date.toEpochDay()] ?: 0.0
    }
    val distance = DistanceProgress(
        cumulative,
        cumulative.last().takeIf { elapsed > 0 && it > 0 }?.let { it / elapsed * dates.size },
        elapsedActive.takeIf { it > 0 }?.let { it.toDouble() / elapsed * dates.size },
        elapsedActive.takeIf { it > 0 && activeDateMeters > 0 }?.let {
            cumulative.last() + activeDateMeters / it * (activeDayGoal - it).coerceAtLeast(0)
        }?.takeIf { elapsed < dates.size },
    )
    return YearStats(
        year, days, weeks, months, mix, weekdaySeconds.toList(), timeOfDaySeconds.toList(),
        records, distance, activeDates.size,
    )
}

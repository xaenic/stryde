package com.dailyactive

import com.dailyactive.data.Session
import com.dailyactive.domain.BuiltInTypes
import com.dailyactive.domain.activeDays
import com.dailyactive.domain.activeMinutesByDay
import com.dailyactive.domain.bestStreak
import com.dailyactive.domain.currentStreak
import com.dailyactive.domain.weekProgress
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class StreaksTest {
    private val today = LocalDate.of(2027, 3, 10) // a Wednesday
    private val types = BuiltInTypes.all.associateBy { it.id }

    private fun session(day: LocalDate, minutes: Int, type: String = "jogging") =
        Session(typeId = type, startAt = 0, epochDay = day.toEpochDay(), durationSec = minutes * 60)

    @Test fun streakCountsBackFromToday() {
        val active = setOf(today, today.minusDays(1), today.minusDays(2), today.minusDays(4))
        assertEquals(3, currentStreak(active, today))
    }

    @Test fun streakStaysAliveUntilTodayIsOver() {
        val active = setOf(today.minusDays(1), today.minusDays(2))
        assertEquals(2, currentStreak(active, today))
    }

    @Test fun streakBreaksAfterAMissedDay() {
        assertEquals(0, currentStreak(setOf(today.minusDays(2)), today))
    }

    @Test fun bestStreakFindsLongestRun() {
        val active = (0L..4L).map { today.minusDays(20 + it) }.toSet() + setOf(today, today.minusDays(1))
        assertEquals(5, bestStreak(active))
    }

    @Test fun motorcycleRidesDoNotMakeADayActive() {
        val minutes = activeMinutesByDay(listOf(session(today, 90, "motorcycle"), session(today.minusDays(1), 25)), types)
        assertEquals(setOf(today.minusDays(1)), activeDays(minutes, 20))
    }

    @Test fun shortSessionsAddUpWithinADay() {
        val minutes = activeMinutesByDay(listOf(session(today, 10), session(today, 12, "hiking")), types)
        assertEquals(setOf(today), activeDays(minutes, 20))
    }

    @Test fun weekProgressCountsMondayToSunday() {
        val minutes = mapOf(
            today.minusDays(2) to 30, // Monday
            today to 45,
            today.minusDays(3) to 60, // previous Sunday, not this week
        )
        val p = weekProgress(minutes, 20, today, goalDays = 4, goalMinutes = 150)
        assertEquals(2, p.activeDays)
        assertEquals(75, p.minutes)
    }
}

package com.dailyactive

import com.dailyactive.domain.MAX_BANKED_FREEZES
import com.dailyactive.domain.currentStreak
import com.dailyactive.domain.currentStreakWithFreezes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FreezesTest {
    private val start = LocalDate.of(2027, 1, 4)

    /** Active days from [from] for [count] days. */
    private fun run(from: LocalDate, count: Int) = (0 until count).map { from.plusDays(it.toLong()) }.toSet()

    @Test fun noHistoryMeansNoStreak() {
        assertEquals(0, currentStreakWithFreezes(emptySet(), start).streak)
    }

    @Test fun sevenActiveDaysBankOneFreeze() {
        val active = run(start, 7)
        val result = currentStreakWithFreezes(active, start.plusDays(6))
        assertEquals(7, result.streak)
        assertEquals(1, result.banked)
    }

    @Test fun bankIsCappedAtTwo() {
        val active = run(start, 28)
        assertEquals(MAX_BANKED_FREEZES, currentStreakWithFreezes(active, start.plusDays(27)).banked)
    }

    @Test fun singleMissedDayIsCoveredByAFreeze() {
        val missed = start.plusDays(7)
        val active = run(start, 7) + run(start.plusDays(8), 2)
        val result = currentStreakWithFreezes(active, start.plusDays(9))
        assertEquals(9, result.streak)
        assertEquals(setOf(missed), result.frozenDays)
        assertEquals(0, result.banked)
    }

    @Test fun twoMissedDaysBreakTheStreakAndRefundTheFreeze() {
        val active = run(start, 7) + setOf(start.plusDays(9))
        val result = currentStreakWithFreezes(active, start.plusDays(9))
        assertEquals(1, result.streak)
        assertTrue(result.frozenDays.isEmpty())
        assertEquals(1, result.banked)
        assertEquals(7, result.best)
    }

    @Test fun withoutAFreezeAMissBreaksTheStreak() {
        val active = run(start, 3) + run(start.plusDays(4), 2)
        val result = currentStreakWithFreezes(active, start.plusDays(5))
        assertEquals(2, result.streak)
        assertEquals(currentStreak(active, start.plusDays(5)), result.streak)
    }

    @Test fun missedYesterdayIsFrozenWhileTodayIsStillOpen() {
        val active = run(start, 7)
        val today = start.plusDays(8)
        val result = currentStreakWithFreezes(active, today)
        assertEquals(7, result.streak)
        assertEquals(setOf(start.plusDays(7)), result.frozenDays)
    }

    @Test fun frozenDayRestartsTheEarningCount() {
        // 7 active (earn 1), freeze, 7 active (earn 1 again) -> 1 banked
        val active = run(start, 7) + run(start.plusDays(8), 7)
        val result = currentStreakWithFreezes(active, start.plusDays(14))
        assertEquals(14, result.streak)
        assertEquals(1, result.banked)
    }

    @Test fun futureDaysAreIgnored() {
        val active = run(start, 3) + setOf(start.plusDays(30))
        assertEquals(3, currentStreakWithFreezes(active, start.plusDays(2)).streak)
    }
}

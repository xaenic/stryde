package com.dailyactive

import com.dailyactive.data.Session
import com.dailyactive.domain.BuiltInTypes
import com.dailyactive.domain.OnboardingGoals
import com.dailyactive.domain.StepDay
import com.dailyactive.domain.TipKind
import com.dailyactive.domain.Tips
import com.dailyactive.domain.WeightPoint
import com.dailyactive.domain.WeightTrend
import com.dailyactive.domain.advanceSteps
import com.dailyactive.domain.changeSinceYearStart
import com.dailyactive.domain.dailyWeights
import com.dailyactive.domain.formatWeight
import com.dailyactive.domain.formatWeightChange
import com.dailyactive.domain.headerCollapse
import com.dailyactive.domain.movingAverage
import com.dailyactive.domain.onThisDay
import com.dailyactive.domain.onboardingEnabled
import com.dailyactive.domain.parseWeight
import com.dailyactive.domain.stepProgress
import com.dailyactive.domain.todaySummary
import com.dailyactive.domain.weightTrend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TipsTest {
    @Test fun libraryHasSixtyPlusTipsCoveringEveryKind() {
        assertTrue(Tips.all.size >= 60)
        assertEquals(TipKind.entries.toSet(), Tips.all.map { it.kind }.toSet())
        assertEquals(Tips.all.size, Tips.all.map { it.text }.toSet().size)
    }

    @Test fun sameDateGivesSameTip() {
        val d = LocalDate.of(2027, 3, 14)
        assertEquals(Tips.forDate(d), Tips.forDate(LocalDate.of(2027, 3, 14)))
    }

    @Test fun consecutiveDaysDiffer() {
        val d = LocalDate.of(2027, 3, 14)
        assertNotEquals(Tips.forDate(d), Tips.forDate(d.plusDays(1)))
    }

    @Test fun rotationVisitsEveryTipOnceACycle() {
        val start = LocalDate.of(2027, 1, 1)
        val seen = (0 until Tips.all.size).map { Tips.indexFor(start.plusDays(it.toLong()), 0, Tips.all.size) }.toSet()
        assertEquals(Tips.all.size, seen.size)
    }

    @Test fun skipMovesToTheNextTipAndWraps() {
        val d = LocalDate.of(2027, 6, 1)
        val i = Tips.indexFor(d, 0, 10)
        assertEquals((i + 1) % 10, Tips.indexFor(d, 1, 10))
        assertEquals(i, Tips.indexFor(d, 10, 10))
        assertEquals(Math.floorMod(i - 1, 10), Tips.indexFor(LocalDate.of(2027, 6, 1), -1, 10))
    }
}

class WeightTrendTest {
    private val jan1 = LocalDate.of(2027, 1, 1).toEpochDay()
    private fun p(day: Long, kg: Double) = WeightPoint(day, kg)

    @Test fun dailyWeightsAverageSameDayEntries() {
        val points = dailyWeights(listOf(5L to 70.0, 5L to 71.0, 3L to 72.0))
        assertEquals(listOf(p(3, 72.0), p(5, 70.5)), points)
    }

    @Test fun movingAverageUsesTheLastSevenDays() {
        val points = listOf(p(0, 80.0), p(3, 78.0), p(6, 76.0), p(7, 74.0))
        val avg = movingAverage(points)
        assertEquals(80.0, avg[0].kg, 1e-9)
        assertEquals(79.0, avg[1].kg, 1e-9)
        assertEquals(78.0, avg[2].kg, 1e-9)
        // Day 0 falls out of the window ending on day 7 (days 1..7).
        assertEquals(76.0, avg[3].kg, 1e-9)
    }

    @Test fun changeUsesLastWeightBeforeTheYear() {
        val points = listOf(p(jan1 - 10, 82.0), p(jan1 - 2, 81.0), p(jan1 + 20, 79.5))
        assertEquals(-1.5, changeSinceYearStart(points, LocalDate.of(2027, 2, 1))!!, 1e-9)
    }

    @Test fun changeFallsBackToFirstWeightOfTheYear() {
        val points = listOf(p(jan1 + 3, 70.0), p(jan1 + 30, 71.2))
        assertEquals(1.2, changeSinceYearStart(points, LocalDate.of(2027, 3, 1))!!, 1e-9)
    }

    @Test fun changeNeedsTwoWeighInsAndOneThisYear() {
        assertNull(changeSinceYearStart(listOf(p(jan1, 70.0)), LocalDate.of(2027, 3, 1)))
        assertNull(changeSinceYearStart(listOf(p(jan1 - 30, 70.0), p(jan1 - 3, 71.0)), LocalDate.of(2027, 3, 1)))
    }

    @Test fun trendIgnoresSmallChangesAndFollowsBigOnes() {
        val flat = (0L..14L).map { p(it, 75.0 + if (it % 2 == 0L) 0.1 else -0.1) }
        assertEquals(WeightTrend.Flat, weightTrend(flat))
        val down = (0L..14L).map { p(it, 80.0 - it * 0.2) }
        assertEquals(WeightTrend.Down, weightTrend(down))
        val up = (0L..14L).map { p(it, 70.0 + it * 0.2) }
        assertEquals(WeightTrend.Up, weightTrend(up))
        assertEquals(WeightTrend.Flat, weightTrend(listOf(p(0, 70.0))))
    }

    @Test fun formattingFollowsUnits() {
        assertEquals("72.4 kg", formatWeight(72.4, lb = false))
        assertEquals("159.6 lb", formatWeight(72.4, lb = true))
        assertEquals("+1.2 kg", formatWeightChange(1.2, lb = false))
        assertEquals("−0.8 kg", formatWeightChange(-0.8, lb = false))
        assertEquals("±0.0 kg", formatWeightChange(0.02, lb = false))
        assertEquals("−2.2 lb", formatWeightChange(-1.0, lb = true))
    }

    @Test fun parseAcceptsCommasAndRejectsNonsense() {
        assertEquals(72.4, parseWeight("72,4", lb = false)!!, 1e-9)
        assertEquals(72.57, parseWeight("160", lb = true)!!, 0.01)
        assertNull(parseWeight("abc", lb = false))
        assertNull(parseWeight("5", lb = false))
    }
}

class StepsTest {
    @Test fun firstReadingStartsAtZero() {
        val d = advanceSteps(null, 12_000, 100)
        assertEquals(0, d.steps)
        assertEquals(StepDay(100, 12_000, 12_000), d)
    }

    @Test fun readingsOnTheSameDayAccumulate() {
        val d = advanceSteps(advanceSteps(null, 1_000, 100), 3_500, 100)
        assertEquals(2_500, d.steps)
    }

    @Test fun midnightStartsTheNewDayFromYesterdaysLastReading() {
        val yesterday = StepDay(100, 1_000, 9_000)
        val today = advanceSteps(yesterday, 9_400, 101)
        assertEquals(StepDay(101, 9_000, 9_400), today)
        assertEquals(400, today.steps)
    }

    @Test fun aLongGapStartsFromTheCurrentReading() {
        val old = StepDay(90, 1_000, 2_000)
        assertEquals(0, advanceSteps(old, 50_000, 101).steps)
    }

    @Test fun rebootKeepsTodaysStepsSoFar() {
        val beforeReboot = StepDay(100, 1_000, 4_000)
        val afterReboot = advanceSteps(beforeReboot, 200, 100)
        assertEquals(3_200, afterReboot.steps)
        assertEquals(3_500, advanceSteps(afterReboot, 500, 100).steps)
    }

    @Test fun rebootOvernightStartsFresh() {
        val yesterday = StepDay(100, 1_000, 9_000)
        assertEquals(0, advanceSteps(yesterday, 300, 101).steps)
    }

    @Test fun progressIsClamped() {
        assertEquals(0.5f, stepProgress(4_000, 8_000), 1e-6f)
        assertEquals(1f, stepProgress(20_000, 8_000), 1e-6f)
        assertEquals(0f, stepProgress(100, 0), 1e-6f)
    }
}

class MemoriesTest {
    private val today = LocalDate.of(2027, 5, 31)
    private fun day(d: LocalDate) = d.toEpochDay()

    @Test fun findsSameDateInEarlierYearsMostRecentFirst() {
        val items = listOf(LocalDate.of(2025, 5, 31), LocalDate.of(2026, 5, 31), LocalDate.of(2026, 5, 30))
        val memories = onThisDay(items, today, ::day)
        assertEquals(listOf("1 year ago", "2 years ago"), memories.map { it.label })
    }

    @Test fun findsSameDayInEarlierMonthsButNotClampedOnes() {
        val items = listOf(LocalDate.of(2027, 3, 31), LocalDate.of(2027, 4, 30), LocalDate.of(2027, 1, 31))
        val memories = onThisDay(items, today, ::day)
        // 30 April is today.minusMonths(1) clamped, so it isn't "this day".
        assertEquals(listOf("2 months ago", "4 months ago"), memories.map { it.label })
    }

    @Test fun groupsSeveralItemsOfOneDate() {
        val d = LocalDate.of(2026, 5, 31)
        val memories = onThisDay(listOf(d, d), today, ::day)
        assertEquals(1, memories.size)
        assertEquals(2, memories[0].items.size)
    }

    @Test fun emptyWhenNothingMatches() {
        assertTrue(onThisDay(listOf(today, today.minusDays(3)), today, ::day).isEmpty())
    }
}

class TodayAndOnboardingTest {
    private fun s(id: Long, type: String, day: Long, start: Long, min: Int) =
        Session(id = id, typeId = type, startAt = start, epochDay = day, durationSec = min * 60)

    @Test fun summaryOrdersTodayAndSkipsNonCountingTypes() {
        val types = BuiltInTypes.all.associateBy { it.id }
        val sessions = listOf(s(1, "jogging", 10, 2_000, 15), s(2, "motorcycle", 10, 1_000, 60), s(3, "hiking", 9, 500, 90))
        val summary = todaySummary(sessions, types, 10, 20)
        assertEquals(listOf(2L, 1L), summary.sessions.map { it.id })
        assertEquals(15, summary.countedMinutes)
        assertEquals(0.75f, summary.fraction, 1e-6f)
        assertFalse(summary.reached)
        assertEquals(5, summary.remaining)
    }

    @Test fun headerCollapsesOverItsRange() {
        assertEquals(0f, headerCollapse(0, 0, 100f), 1e-6f)
        assertEquals(0.5f, headerCollapse(0, 50, 100f), 1e-6f)
        assertEquals(1f, headerCollapse(0, 300, 100f), 1e-6f)
        assertEquals(1f, headerCollapse(2, 0, 100f), 1e-6f)
    }

    @Test fun goalStepsClamp() {
        val g = OnboardingGoals.weeklyDays
        assertEquals(7, g.plus(7))
        assertEquals(1, g.minus(1))
        assertFalse(g.canPlus(7))
        assertEquals(25, OnboardingGoals.activeDayMinutes.plus(20))
    }

    @Test fun onboardingEnablesOnlyPickedTypes() {
        val result = onboardingEnabled(listOf("hiking", "jogging", "gym"), setOf("gym"))
        assertEquals(mapOf("hiking" to false, "jogging" to false, "gym" to true), result)
    }
}

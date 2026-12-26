package com.dailyactive

import com.dailyactive.domain.Advice
import com.dailyactive.domain.FactorKind
import com.dailyactive.domain.LoadSession
import com.dailyactive.domain.LoadZone
import com.dailyactive.domain.SleepNight
import com.dailyactive.domain.SleepSpan
import com.dailyactive.domain.clampWaterGoal
import com.dailyactive.domain.consecutiveLoadDays
import com.dailyactive.domain.consecutiveScore
import com.dailyactive.domain.dailyLoad
import com.dailyactive.domain.daysOnTarget
import com.dailyactive.domain.defaultWaterGoalMl
import com.dailyactive.domain.formatSleep
import com.dailyactive.domain.formatWater
import com.dailyactive.domain.hydrationProgress
import com.dailyactive.domain.loadAt
import com.dailyactive.domain.loadScore
import com.dailyactive.domain.loadSeries
import com.dailyactive.domain.loadZone
import com.dailyactive.domain.moodScore
import com.dailyactive.domain.nextWaterReminder
import com.dailyactive.domain.nightScore
import com.dailyactive.domain.nightTimes
import com.dailyactive.domain.readiness
import com.dailyactive.domain.recommend
import com.dailyactive.domain.sessionLoad
import com.dailyactive.domain.shouldRemindWater
import com.dailyactive.domain.sleepConsistency
import com.dailyactive.domain.sleepHistory
import com.dailyactive.domain.sleepMinutes
import com.dailyactive.domain.sleepNights
import com.dailyactive.domain.validSleepSpan
import com.dailyactive.domain.waterByDay
import com.dailyactive.domain.waterGoalMl
import com.dailyactive.domain.waterHistory
import com.dailyactive.domain.weeklyAverageSleep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

class HydrationTest {
    @Test fun goalFollowsWeightRoundedAndClamped() {
        assertEquals(2_000, defaultWaterGoalMl(null))
        assertEquals(2_000, defaultWaterGoalMl(0.0))
        assertEquals(2_300, defaultWaterGoalMl(70.0)) // 2310 → 2300
        assertEquals(2_650, defaultWaterGoalMl(80.0)) // 2640 → 2650
        assertEquals(1_000, defaultWaterGoalMl(20.0))
        assertEquals(5_000, defaultWaterGoalMl(250.0))
        assertEquals(1_000, clampWaterGoal(400))
        assertEquals(2_550, clampWaterGoal(2_530))
    }

    @Test fun overrideWinsAndActiveDaysAddExtra() {
        assertEquals(2_300, waterGoalMl(70.0, 0, activeToday = false, activeExtraMl = 500))
        assertEquals(2_800, waterGoalMl(70.0, 0, activeToday = true, activeExtraMl = 500))
        assertEquals(3_000, waterGoalMl(70.0, 3_000, activeToday = false, activeExtraMl = 500))
        assertEquals(3_000, waterGoalMl(null, 3_000, activeToday = true, activeExtraMl = 0))
        assertEquals(2_000, waterGoalMl(null, 0, activeToday = true, activeExtraMl = -100))
    }

    @Test fun totalsHistoryAndProgress() {
        val byDay = waterByDay(listOf(10L to 250, 10L to 500, 12L to 1_000))
        assertEquals(mapOf(10L to 750, 12L to 1_000), byDay)
        val history = waterHistory(byDay, LocalDate.ofEpochDay(12), 3)
        assertEquals(listOf(750, 0, 1_000), history.map { it.second })
        assertEquals(LocalDate.ofEpochDay(10), history.first().first)
        assertEquals(1, daysOnTarget(history) { 1_000 })
        assertEquals(0.5f, hydrationProgress(1_000, 2_000), 0.0001f)
        assertEquals(1f, hydrationProgress(3_000, 2_000), 0.0001f)
        assertEquals(0f, hydrationProgress(100, 0), 0.0001f)
        assertEquals("750 ml", formatWater(750))
        assertEquals("2.0 L", formatWater(2_000))
        assertEquals("1.25 L", formatWater(1_250))
    }

    @Test fun remindsOnlyWhenBehindPaceInWakingHours() {
        val start = 8 * 60
        val end = 20 * 60
        // Halfway through the day (14:00) half the goal is expected.
        assertTrue(shouldRemindWater(800, 2_000, 14 * 60, start, end))
        assertFalse(shouldRemindWater(1_200, 2_000, 14 * 60, start, end))
        assertFalse(shouldRemindWater(0, 2_000, 7 * 60, start, end))
        assertFalse(shouldRemindWater(0, 2_000, 20 * 60, start, end))
        assertFalse(shouldRemindWater(2_000, 2_000, 19 * 60, start, end))
    }

    @Test fun nextReminderStaysInsideTheWindow() {
        val zone = ZoneOffset.UTC
        fun at(h: Int, m: Int) = ZonedDateTime.of(2027, 3, 1, h, m, 0, 0, zone)
        assertEquals(at(8, 0), nextWaterReminder(at(6, 0), 8 * 60, 21 * 60, 120))
        assertEquals(at(10, 0), nextWaterReminder(at(8, 0), 8 * 60, 21 * 60, 120))
        assertEquals(at(12, 0), nextWaterReminder(at(10, 30), 8 * 60, 21 * 60, 120))
        // 20:00 is the last slot before 21:00; after it, tomorrow 08:00.
        assertEquals(at(20, 0), nextWaterReminder(at(19, 0), 8 * 60, 21 * 60, 120))
        assertEquals(at(8, 0).plusDays(1), nextWaterReminder(at(20, 30), 8 * 60, 21 * 60, 120))
    }
}

class SleepTest {
    private val zone = ZoneId.of("UTC")
    private val today = LocalDate.of(2027, 3, 10)

    private fun span(wakeDay: LocalDate, bed: String, wake: String, quality: Int? = null): SleepSpan {
        val (b, w) = nightTimes(wakeDay, LocalTime.parse(bed), LocalTime.parse(wake), zone)
        return SleepSpan(b, w, quality)
    }

    @Test fun bedtimeAfterWakeTimeMeansTheEveningBefore() {
        val (bed, wake) = nightTimes(today, LocalTime.of(23, 30), LocalTime.of(7, 0), zone)
        assertEquals(450, sleepMinutes(bed, wake))
        val (napBed, napWake) = nightTimes(today, LocalTime.of(1, 0), LocalTime.of(8, 0), zone)
        assertEquals(420, sleepMinutes(napBed, napWake))
        assertTrue(validSleepSpan(bed, wake))
        assertFalse(validSleepSpan(wake, bed))
        assertFalse(validSleepSpan(bed, bed + 5 * 60_000))
    }

    @Test fun nightsGroupByWakeDayWithAverages() {
        val spans = listOf(
            span(today, "23:00", "06:00", 4),
            span(today, "13:00", "13:40", 2), // a nap
            span(today.minusDays(1), "22:00", "06:00"),
        )
        val nights = sleepNights(spans, zone)
        assertEquals(2, nights.size)
        assertEquals(today, nights.first().wakeDay)
        assertEquals(7 * 60 + 40, nights.first().minutes)
        assertEquals(3.0, nights.first().quality!!, 0.001)
        assertEquals(-60, nights.first().bedMinute)
        assertNull(nights[1].quality)
        assertEquals((460 + 480) / 2, weeklyAverageSleep(nights, today))
        assertNull(weeklyAverageSleep(nights, today.plusDays(30)))
        val history = sleepHistory(nights, today, 3)
        assertEquals(listOf(null, 480, 460), history.map { it.second?.minutes })
        assertEquals("7 h 40 min", formatSleep(460))
    }

    @Test fun consistencyNeedsThreeNightsAndRewardsRegularity() {
        val regular = (0L..6L).map { span(today.minusDays(it), "23:00", "07:00") }
        assertEquals(100, sleepConsistency(sleepNights(regular, zone), today))
        val messy = listOf(
            span(today, "21:00", "05:00"), span(today.minusDays(1), "01:30", "10:00"),
            span(today.minusDays(2), "23:00", "07:00"), span(today.minusDays(3), "03:00", "11:30"),
        )
        val score = sleepConsistency(sleepNights(messy, zone), today)!!
        assertTrue("messy schedule scored $score", score < 40)
        assertNull(sleepConsistency(sleepNights(regular.take(2), zone), today))
    }

    @Test fun nightScoreRewardsSevenToNineHoursAndQuality() {
        fun night(minutes: Int, quality: Double? = null) = SleepNight(today, minutes, quality, -60, minutes - 60)
        assertEquals(100, nightScore(night(8 * 60)))
        assertEquals(75, nightScore(night(6 * 60)))
        assertEquals(10, nightScore(night(2 * 60)))
        assertEquals(90, nightScore(night(10 * 60)))
        assertEquals(85, nightScore(night(8 * 60, 1.0)))
        assertEquals(90, nightScore(night(6 * 60, 5.0)))
    }
}

class RecoveryTest {
    private val today = LocalDate.of(2027, 4, 1)
    private fun day(back: Int) = today.toEpochDay() - back

    /** [weeks] of steady training: [perWeek] sessions of 40 min at effort 5, then [lastWeek] more of the same in the last 7 days. */
    private fun steady(weeks: Int, perWeekDays: List<Int> = listOf(1, 3, 5)): List<LoadSession> =
        (0 until weeks).flatMap { w -> perWeekDays.map { d -> LoadSession(day(w * 7 + d), 40, 5, null) } }

    @Test fun loadIsEffortTimesMinutesWithModerateDefault() {
        assertEquals(400.0, sessionLoad(40, 10), 0.0)
        assertEquals(200.0, sessionLoad(40, null), 0.0)
        assertEquals(40.0, sessionLoad(40, 0), 0.0)
        val byDay = dailyLoad(listOf(LoadSession(5, 30, 4, null), LoadSession(5, 10, 6, null)))
        assertEquals(180.0, byDay[5]!!, 0.0)
    }

    @Test fun steadyTrainingSitsInTheSweetSpot() {
        val byDay = dailyLoad(steady(8))
        val point = loadAt(byDay, today, byDay.keys.min())
        assertEquals(600.0, point.acute, 0.0)
        assertEquals(600.0, point.chronic, 0.0)
        assertEquals(1.0, point.ratio!!, 0.0001)
        assertEquals(LoadZone.Optimal, loadZone(point.ratio!!))
    }

    @Test fun newUsersArentPunishedForAShortHistory() {
        // Ten days of history: the 28-day sum covers 1.43 weeks, not four.
        val sessions = listOf(LoadSession(day(9), 40, 5, null), LoadSession(day(2), 40, 5, null))
        val byDay = dailyLoad(sessions)
        val point = loadAt(byDay, today, byDay.keys.min())
        assertEquals(200.0, point.acute, 0.0)
        assertEquals(400.0 / (10 / 7.0), point.chronic, 0.001)
    }

    @Test fun ratioScoresAndZones() {
        assertEquals(95, loadScore(0.5))
        assertEquals(90, loadScore(0.8))
        assertEquals(75, loadScore(1.3))
        assertEquals(45, loadScore(1.5))
        assertEquals(10, loadScore(3.0))
        assertEquals(LoadZone.Fresh, loadZone(0.6))
        assertEquals(LoadZone.Elevated, loadZone(1.4))
        assertEquals(LoadZone.High, loadZone(1.7))
    }

    @Test fun consecutiveDaysEndTodayOrYesterday() {
        val byDay = mapOf(day(1) to 100.0, day(2) to 100.0, day(3) to 100.0, day(5) to 100.0)
        assertEquals(3, consecutiveLoadDays(byDay, today))
        assertEquals(4, consecutiveLoadDays(byDay + (day(0) to 50.0), today))
        assertEquals(0, consecutiveLoadDays(mapOf(day(3) to 1.0), today))
        assertEquals(100, consecutiveScore(2, 5.0))
        assertEquals(64, consecutiveScore(5, 5.0))
        // Light days (effort 2) cost half.
        assertEquals(82, consecutiveScore(5, 2.0))
        assertEquals(30, consecutiveScore(20, 8.0))
        assertEquals(20, moodScore(1.0))
        assertEquals(100, moodScore(5.0))
    }

    @Test fun spikeAfterSteadyWeeksLowersReadiness() {
        val base = steady(6).filter { it.epochDay < day(6) }
        val spike = (0..6).map { LoadSession(day(it), 90, 8, 2) }
        val r = readiness(base + spike, today, null, streak = 7, todayActive = false, activeDayMinutes = 20)
        assertTrue("acute ${r.load.acute} chronic ${r.load.chronic}", r.load.ratio!! > 1.5)
        assertTrue("score ${r.score}", r.score < 45)
        assertEquals(Advice.Rest, r.recommendation.advice)
        assertTrue(r.recommendation.body.contains("7-day streak"))
        assertTrue(r.recommendation.body.contains("20-minute"))
    }

    @Test fun restedWithGoodSleepSaysGoHard() {
        val night = SleepNight(today, 8 * 60, 5.0, -60, 7 * 60)
        val r = readiness(steady(6).filter { it.epochDay < day(1) }, today, night, streak = 0, todayActive = false, activeDayMinutes = 20)
        assertTrue("score ${r.score}", r.score >= 70)
        assertEquals("Go hard today", r.recommendation.title)
        assertFalse(r.lowConfidence)
        assertEquals(4, r.factors.size)
        assertNotNull(r.factors.first { it.kind == FactorKind.Sleep }.score)
    }

    @Test fun missingFactorsSitOutAndAreFlagged() {
        val r = readiness(emptyList(), today, null, streak = 0, todayActive = false, activeDayMinutes = 20)
        assertTrue(r.lowConfidence)
        assertEquals(100, r.score)
        assertNull(r.factors.first { it.kind == FactorKind.Load }.score)
        assertNull(r.factors.first { it.kind == FactorKind.Mood }.score)
    }

    @Test fun restAdviceProtectsTheStreak() {
        assertEquals(Advice.Push, recommend(80, 3, false, 20).advice)
        assertEquals(Advice.Easy, recommend(60, 3, false, 20).advice)
        val rest = recommend(30, 12, todayActive = false, activeDayMinutes = 25)
        assertEquals("Rest day suggested", rest.title)
        assertTrue(rest.body.contains("25-minute") && rest.body.contains("12-day streak"))
        assertTrue(recommend(30, 12, todayActive = true, activeDayMinutes = 25).body.contains("already counts"))
        assertFalse(recommend(30, 0, todayActive = false, activeDayMinutes = 25).body.contains("streak"))
    }

    @Test fun seriesCoversSixWeeksOldestFirst() {
        val series = loadSeries(steady(10), today)
        assertEquals(42, series.size)
        assertEquals(today.minusDays(41), series.first().day)
        assertEquals(today, series.last().day)
        assertTrue(series.all { it.chronic > 0 })
        assertTrue(loadSeries(emptyList(), today).all { it.acute == 0.0 && it.ratio == null })
    }
}

package com.dailyactive

import com.dailyactive.data.Session
import com.dailyactive.domain.AchievementStats
import com.dailyactive.domain.BuiltInTypes
import com.dailyactive.domain.achievementStats
import com.dailyactive.domain.achievements
import com.dailyactive.domain.activeDays
import com.dailyactive.domain.activeMinutesByDay
import com.dailyactive.domain.crossedMilestone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class AchievementsTest {
    private val zone = ZoneOffset.UTC
    private val types = BuiltInTypes.all.associateBy { it.id }
    private var nextId = 1L

    private fun session(at: LocalDateTime, minutes: Int, type: String = "jogging", km: Double? = null, effort: Int? = null, mood: Int? = null, notes: String = "") =
        Session(
            id = nextId++, typeId = type, startAt = at.toInstant(zone).toEpochMilli(), epochDay = at.toLocalDate().toEpochDay(),
            durationSec = minutes * 60, distanceM = km?.times(1000), effort = effort, mood = mood, notes = notes,
        )

    private fun stats(sessions: List<Session>, photoCounts: Map<Long, Int> = emptyMap(), best: Int = 0, weeklyGoalDays: Int = 4): AchievementStats {
        val active = activeDays(activeMinutesByDay(sessions, types), 20)
        return achievementStats(sessions, types, active, best, 2027, weeklyGoalDays, photoCounts, zone)
    }

    private fun unlocked(stats: AchievementStats) = achievements(2027).filter { it.progress(stats).met }.map { it.id }.toSet()

    @Test fun thereAreAtLeast35BadgesWithUniqueIds() {
        val all = achievements(2027)
        assertTrue(all.size >= 35)
        assertEquals(all.size, all.map { it.id }.toSet().size)
    }

    @Test fun idsDoNotDependOnTheGoalYear() {
        assertEquals(achievements(2027).map { it.id }, achievements(2030).map { it.id })
    }

    @Test fun nothingIsUnlockedWithoutHistory() {
        assertTrue(unlocked(stats(emptyList())).isEmpty())
    }

    @Test fun firstSessionAndFirstOfType() {
        val ids = unlocked(stats(listOf(session(LocalDateTime.of(2027, 3, 2, 9, 0), 30, "hiking"))))
        assertTrue("first_session" in ids)
        assertTrue("first_hiking" in ids)
        assertFalse("first_jogging" in ids)
    }

    @Test fun earlyBirdAndNightOwl() {
        val ids = unlocked(stats(listOf(
            session(LocalDateTime.of(2027, 3, 2, 6, 30), 30),
            session(LocalDateTime.of(2027, 3, 3, 21, 15), 30),
        )))
        assertTrue("early_bird" in ids)
        assertTrue("night_owl" in ids)
    }

    @Test fun sevenOClockIsNotEarly() {
        assertFalse("early_bird" in unlocked(stats(listOf(session(LocalDateTime.of(2027, 3, 2, 7, 0), 30)))))
    }

    @Test fun weekendWarriorNeedsSaturdayAndSunday() {
        val sat = LocalDateTime.of(2027, 3, 6, 10, 0) // Saturday
        assertFalse("weekend_warrior" in unlocked(stats(listOf(session(sat, 30)))))
        assertTrue("weekend_warrior" in unlocked(stats(listOf(session(sat, 30), session(sat.plusDays(1), 30)))))
    }

    @Test fun motorcycleDistanceDoesNotCountTowardKmBadges() {
        val s = stats(listOf(session(LocalDateTime.of(2027, 3, 2, 10, 0), 120, "motorcycle", km = 150.0)))
        assertEquals(0.0, s.activeKm, 1e-9)
        assertEquals(150.0, s.rideKm, 1e-9)
        assertFalse("km_100" in unlocked(s))
        assertTrue("first_motorcycle" in unlocked(s))
    }

    @Test fun twentyKmInADaySumsSessions() {
        val day = LocalDateTime.of(2027, 3, 2, 8, 0)
        val s = stats(listOf(session(day, 60, km = 12.0), session(day.plusHours(5), 60, "hiking", km = 9.0)))
        assertEquals(21.0, s.maxDayKm, 1e-9)
        assertTrue("day_20km" in unlocked(s))
        assertTrue("km_10" in unlocked(s))
    }

    @Test fun newYearDayOfTheGoalYear() {
        assertTrue("new_year_day" in unlocked(stats(listOf(session(LocalDateTime.of(2027, 1, 1, 11, 0), 30)))))
        assertFalse("new_year_day" in unlocked(stats(listOf(session(LocalDateTime.of(2026, 1, 1, 11, 0), 30)))))
    }

    @Test fun fiveTypesUnlockExplorer() {
        val day = LocalDateTime.of(2027, 3, 2, 8, 0)
        val five = listOf("hiking", "jogging", "walking", "cycling", "gym").mapIndexed { i, t -> session(day.plusDays(i.toLong()), 30, t) }
        assertFalse("variety_5" in unlocked(stats(five.take(4))))
        assertTrue("variety_5" in unlocked(stats(five)))
    }

    @Test fun firstPhoto() {
        val s = session(LocalDateTime.of(2027, 3, 2, 8, 0), 30)
        assertTrue("first_photo" in unlocked(stats(listOf(s), photoCounts = mapOf(s.id to 1))))
    }

    @Test fun streakBadgesUseBestStreak() {
        val ids = unlocked(stats(emptyList(), best = 14))
        assertTrue("streak_3" in ids && "streak_7" in ids && "streak_14" in ids)
        assertFalse("streak_30" in ids)
    }

    @Test fun weeklyGoalFourWeeksInARow() {
        // 4 active days in each of 4 consecutive weeks starting Monday 1 March 2027.
        val monday = LocalDateTime.of(2027, 3, 1, 9, 0)
        val sessions = (0L until 4L).flatMap { w -> (0L until 4L).map { d -> session(monday.plusWeeks(w).plusDays(d), 30) } }
        val s = stats(sessions)
        assertEquals(4, s.goalWeekRun)
        assertTrue("goal_week_4" in unlocked(s))
        assertFalse("goal_week_12" in unlocked(s))
    }

    @Test fun brokenWeekRunDoesNotCount() {
        val monday = LocalDateTime.of(2027, 3, 1, 9, 0)
        val sessions = listOf(0L, 1L, 3L, 4L).flatMap { w -> (0L until 4L).map { d -> session(monday.plusWeeks(w).plusDays(d), 30) } }
        assertEquals(2, stats(sessions).goalWeekRun)
    }

    @Test fun progressFractionIsClamped() {
        val km100 = achievements().first { it.id == "km_100" }
        assertEquals(0.5f, km100.progress(AchievementStats(activeKm = 50.0)).fraction, 1e-6f)
        assertEquals(1f, km100.progress(AchievementStats(activeKm = 500.0)).fraction, 1e-6f)
    }

    @Test fun milestonesCrossed() {
        assertEquals(7, crossedMilestone(6, 7))
        assertEquals(14, crossedMilestone(2, 14))
        assertNull(crossedMilestone(7, 8))
        assertNull(crossedMilestone(8, 7))
    }
}

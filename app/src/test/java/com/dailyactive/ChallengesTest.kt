package com.dailyactive

import com.dailyactive.data.Session
import com.dailyactive.domain.BuiltInTypes
import com.dailyactive.domain.ChallengeStatus
import com.dailyactive.domain.TypeGoalProgress
import com.dailyactive.domain.WeeklyPlan
import com.dailyactive.domain.challengeDaysLeft
import com.dailyactive.domain.challengeProgress
import com.dailyactive.domain.challengeStatus
import com.dailyactive.domain.presetChallenges
import com.dailyactive.domain.typeGoalProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class ChallengesTest {
    private val types = BuiltInTypes.all.associateBy { it.id }
    private val presets = presetChallenges(2027).associateBy { it.id }

    private fun session(day: LocalDate, minutes: Int, type: String = "jogging", km: Double? = null) =
        Session(typeId = type, startAt = 0, epochDay = day.toEpochDay(), durationSec = minutes * 60, distanceM = km?.times(1000))

    @Test fun presetsHaveUniqueIdsAndValidRanges() {
        val list = presetChallenges(2027)
        assertTrue(list.size >= 5)
        assertEquals(list.size, list.map { it.id }.toSet().size)
        list.forEach { assertTrue(!it.end.isBefore(it.start)) }
        assertEquals(LocalDate.of(2027, 2, 28), presets.getValue("feb-jogs-10-2027").end)
        assertEquals(LocalDate.of(2028, 2, 29), presetChallenges(2028).first { it.id == "feb-jogs-10-2028" }.end)
    }

    @Test fun activeDaysOnlyCountInsideTheRange() {
        val jan = presets.getValue("jan-active-20-2027")
        val days = setOf(LocalDate.of(2026, 12, 31), LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 31), LocalDate.of(2027, 2, 1))
        assertEquals(2.0, challengeProgress(jan, emptyList(), types, days), 1e-9)
    }

    @Test fun hikingDistanceIgnoresOtherTypes() {
        val q1 = presets.getValue("q1-hike-50-2027")
        val sessions = listOf(
            session(LocalDate.of(2027, 2, 3), 120, "hiking", 12.5),
            session(LocalDate.of(2027, 2, 4), 60, "jogging", 10.0),
            session(LocalDate.of(2027, 4, 1), 120, "hiking", 20.0),
        )
        assertEquals(12.5, challengeProgress(q1, sessions, types, emptySet()), 1e-9)
    }

    @Test fun rideChallengeCountsMotorcycleDistance() {
        val ride = presets.getValue("ride-500-2027")
        val sessions = listOf(session(LocalDate.of(2027, 5, 3), 180, "motorcycle", 220.0))
        assertEquals(220.0, challengeProgress(ride, sessions, types, emptySet()), 1e-9)
    }

    @Test fun summerMinutesSkipMotorcycle() {
        val summer = presets.getValue("summer-1000-2027")
        val sessions = listOf(
            session(LocalDate.of(2027, 7, 3), 90, "motorcycle"),
            session(LocalDate.of(2027, 7, 4), 45, "hiking"),
        )
        assertEquals(45.0, challengeProgress(summer, sessions, types, emptySet()), 1e-9)
    }

    @Test fun jogCount() {
        val feb = presets.getValue("feb-jogs-10-2027")
        val sessions = (1..3).map { session(LocalDate.of(2027, 2, it), 30) } + session(LocalDate.of(2027, 2, 4), 30, "hiking")
        assertEquals(3.0, challengeProgress(feb, sessions, types, emptySet()), 1e-9)
    }

    @Test fun statusAndDaysLeft() {
        val jan = presets.getValue("jan-active-20-2027")
        assertEquals(ChallengeStatus.Upcoming, challengeStatus(jan, 0.0, LocalDate.of(2026, 12, 26)))
        assertEquals(6, challengeDaysLeft(jan, LocalDate.of(2026, 12, 26)))
        assertEquals(ChallengeStatus.Live, challengeStatus(jan, 3.0, LocalDate.of(2027, 1, 10)))
        assertEquals(22, challengeDaysLeft(jan, LocalDate.of(2027, 1, 10)))
        assertEquals(1, challengeDaysLeft(jan, LocalDate.of(2027, 1, 31)))
        assertEquals(ChallengeStatus.Ended, challengeStatus(jan, 3.0, LocalDate.of(2027, 2, 1)))
        assertEquals(0, challengeDaysLeft(jan, LocalDate.of(2027, 2, 1)))
        assertEquals(ChallengeStatus.Completed, challengeStatus(jan, 20.0, LocalDate.of(2027, 1, 25)))
    }

    @Test fun typeGoalsCountThisWeekOnly() {
        val wed = LocalDate.of(2027, 3, 10)
        val sessions = listOf(
            session(LocalDate.of(2027, 3, 8), 30), session(wed, 30), session(LocalDate.of(2027, 3, 7), 30),
            session(wed, 60, "hiking"),
        )
        val progress = typeGoalProgress(mapOf("jogging" to 3, "hiking" to 1, "gym" to 0), sessions, wed)
        assertEquals(listOf(TypeGoalProgress("jogging", 3, 2), TypeGoalProgress("hiking", 1, 1)), progress)
        assertTrue(progress[1].met)
        assertEquals(2f / 3f, progress[0].fraction, 1e-6f)
    }

    @Test fun weeklyPlanRepeatsEveryWeek() {
        val plan = WeeklyPlan(mapOf(DayOfWeek.MONDAY to "hiking", DayOfWeek.THURSDAY to null))
        assertEquals("hiking", plan.entryFor(LocalDate.of(2027, 3, 8))?.typeId)
        assertEquals("hiking", plan.entryFor(LocalDate.of(2027, 3, 15))?.typeId)
        assertTrue(plan.isPlanned(LocalDate.of(2027, 3, 11)))
        assertNull(plan.entryFor(LocalDate.of(2027, 3, 11))?.typeId)
        assertNull(plan.entryFor(LocalDate.of(2027, 3, 9)))
    }
}

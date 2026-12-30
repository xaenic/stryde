package com.dailyactive

import com.dailyactive.data.CustomChallenge
import com.dailyactive.data.Session
import com.dailyactive.domain.BuiltInTypes
import com.dailyactive.domain.ChallengeDraft
import com.dailyactive.domain.ChallengeMetric
import com.dailyactive.domain.ChallengeStatus
import com.dailyactive.domain.DraftProblem
import com.dailyactive.domain.challengeMonths
import com.dailyactive.domain.challengePerDayNeeded
import com.dailyactive.domain.challengeProgress
import com.dailyactive.domain.challengeStatus
import com.dailyactive.domain.customChallenge
import com.dailyactive.domain.draftProblem
import com.dailyactive.domain.hasSuggestionHistory
import com.dailyactive.domain.isValid
import com.dailyactive.domain.sameAs
import com.dailyactive.domain.suggestChallengeTarget
import com.dailyactive.domain.toRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class CustomChallengesTest {
    private val types = BuiltInTypes.all.associateBy { it.id }
    private val march = YearMonth.of(2027, 3)
    private val today = LocalDate.of(2027, 3, 10)

    private fun session(day: LocalDate, minutes: Int, type: String = "jogging", km: Double? = null) =
        Session(typeId = type, startAt = 0, epochDay = day.toEpochDay(), durationSec = minutes * 60, distanceM = km?.times(1000))

    @Test fun aDraftBecomesAMonthLongChallengeThatCountsHistory() {
        val row = ChallengeDraft(ChallengeMetric.DistanceKm, 100.0, march, "hiking").toRow("100 km in March", now = 5).copy(id = 3)
        assertEquals(march.atDay(1).toEpochDay(), row.startEpochDay)
        assertEquals(LocalDate.of(2027, 3, 31).toEpochDay(), row.endEpochDay)
        val c = customChallenge(row, types)!!
        assertEquals("custom-3", c.id)
        assertTrue(c.custom)
        assertEquals(3L, c.customId)
        assertEquals(types.getValue("hiking").icon, c.icon)
        val sessions = listOf(
            session(LocalDate.of(2027, 2, 28), 60, "hiking", 9.0),
            session(LocalDate.of(2027, 3, 2), 120, "hiking", 12.5),
            session(LocalDate.of(2027, 3, 3), 60, "jogging", 8.0),
        )
        val p = challengeProgress(c, sessions, types, emptySet())
        assertEquals(12.5, p, 1e-9)
        assertEquals(ChallengeStatus.Live, challengeStatus(c, p, today))
    }

    @Test fun activeDaysDropTheTypeAndTitlesAreTrimmed() {
        val row = ChallengeDraft(ChallengeMetric.ActiveDays, 20.0, march, "hiking").toRow("  " + "x".repeat(80))
        assertNull(row.typeId)
        assertEquals(60, row.title.length)
        assertEquals("calendar", customChallenge(row, types)!!.icon)
    }

    @Test fun draftProblemsCatchEmptyHugeAndPastTargets() {
        fun problem(metric: ChallengeMetric, target: Double, month: YearMonth = march) = draftProblem(ChallengeDraft(metric, target, month), today)
        assertEquals(DraftProblem.NoTarget, problem(ChallengeMetric.Sessions, 0.0))
        assertEquals(DraftProblem.NoTarget, problem(ChallengeMetric.Sessions, Double.NaN))
        assertEquals(DraftProblem.TooBig, problem(ChallengeMetric.ActiveDays, 32.0))
        assertNull(problem(ChallengeMetric.ActiveDays, 31.0))
        assertEquals(DraftProblem.TooBig, problem(ChallengeMetric.DistanceKm, 10_001.0))
        assertEquals(DraftProblem.Ended, problem(ChallengeMetric.DistanceKm, 50.0, YearMonth.of(2027, 2)))
        assertNull(problem(ChallengeMetric.ActiveMinutes, 900.0))
    }

    @Test fun monthsStartWithThisOneAndRunIntoNextYear() {
        val months = challengeMonths(LocalDate.of(2026, 12, 30))
        assertEquals(12, months.size)
        assertEquals(YearMonth.of(2026, 12), months.first())
        assertEquals(YearMonth.of(2027, 11), months.last())
    }

    @Test fun suggestionsPaceRecentHistoryAndStartGentleWithout() {
        // 90 km over the last 90 days is 1 km a day: 31 km in March, plus 10%, rounded to 35.
        val recent = (0 until 9).map { session(today.minusDays(it * 10L), 60, "jogging", 10.0) }
        assertEquals(35.0, suggestChallengeTarget(ChallengeMetric.DistanceKm, march, null, recent, types, emptySet(), today), 1e-9)
        assertTrue(hasSuggestionHistory(ChallengeMetric.DistanceKm, null, recent, types, emptySet(), today))
        // Nothing hiked: the gentle default.
        assertEquals(50.0, suggestChallengeTarget(ChallengeMetric.DistanceKm, march, "hiking", recent, types, emptySet(), today), 1e-9)
        assertFalse(hasSuggestionHistory(ChallengeMetric.DistanceKm, "hiking", recent, types, emptySet(), today))
        // 9 sessions in 90 days -> 3.1 * 1.1 -> 4.
        assertEquals(4.0, suggestChallengeTarget(ChallengeMetric.Sessions, march, null, recent, types, emptySet(), today), 1e-9)
        // 540 minutes in 90 days -> 186 * 1.1 = 204.6 -> 210.
        assertEquals(210.0, suggestChallengeTarget(ChallengeMetric.ActiveMinutes, march, null, recent, types, emptySet(), today), 1e-9)
        // Active every day can't ask for more days than the month has.
        val everyDay = (0 until 90).map { today.minusDays(it.toLong()) }.toSet()
        assertEquals(31.0, suggestChallengeTarget(ChallengeMetric.ActiveDays, march, null, emptyList(), types, everyDay, today), 1e-9)
        assertEquals(12.0, suggestChallengeTarget(ChallengeMetric.ActiveDays, march, null, emptyList(), types, emptySet(), today), 1e-9)
    }

    @Test fun perDayNeededSpreadsWhatIsLeftOverTheDaysLeft() {
        val c = customChallenge(ChallengeDraft(ChallengeMetric.DistanceKm, 100.0, march).toRow("x"), types)!!
        // 22 days left including the 10th: 88 km to go -> 4 km a day.
        assertEquals(4.0, challengePerDayNeeded(c, 12.0, today)!!, 1e-9)
        assertNull(challengePerDayNeeded(c, 100.0, today))
        assertNull(challengePerDayNeeded(c, 0.0, LocalDate.of(2027, 4, 1)))
        assertNull(challengePerDayNeeded(c, 0.0, LocalDate.of(2027, 2, 1)))
    }

    @Test fun unknownOrBrokenRowsAreSkipped() {
        val good = CustomChallenge(title = "A", metric = "Sessions", target = 5.0, startEpochDay = 10, endEpochDay = 40)
        assertTrue(good.isValid())
        assertFalse(good.copy(metric = "Elevation").isValid())
        assertNull(customChallenge(good.copy(metric = "Elevation"), types))
        assertFalse(good.copy(target = -1.0).isValid())
        assertFalse(good.copy(endEpochDay = 5).isValid())
        assertTrue(good.sameAs(good.copy(id = 9, createdAt = 77)))
        assertFalse(good.sameAs(good.copy(target = 6.0)))
    }
}

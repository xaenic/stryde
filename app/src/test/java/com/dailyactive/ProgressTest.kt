package com.dailyactive

import com.dailyactive.data.Session
import com.dailyactive.domain.ProgressComparison
import com.dailyactive.domain.ProgressMetric
import com.dailyactive.domain.cumulativeByWeek
import com.dailyactive.domain.progressPercent
import com.dailyactive.domain.progressWeekCount
import com.dailyactive.domain.progressWeekIndex
import com.dailyactive.domain.yearToDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ProgressTest {
    private fun session(date: LocalDate, typeId: String = "jogging", meters: Double? = 5_000.0, seconds: Int = 1_800, climb: Double? = null) =
        Session(typeId = typeId, startAt = 0, epochDay = date.toEpochDay(), durationSec = seconds, distanceM = meters, elevationGainM = climb)

    @Test fun weekZeroHoldsTheFirstOfJanuaryAndWeeksStartOnMonday() {
        // 1 January 2027 is a Friday: Friday to Sunday is week 0, Monday 4 January starts week 1.
        assertEquals(0, progressWeekIndex(LocalDate.of(2027, 1, 1)))
        assertEquals(0, progressWeekIndex(LocalDate.of(2027, 1, 3)))
        assertEquals(1, progressWeekIndex(LocalDate.of(2027, 1, 4)))
        assertEquals(1, progressWeekIndex(LocalDate.of(2027, 1, 10)))
        assertEquals(2, progressWeekIndex(LocalDate.of(2027, 1, 11)))
    }

    @Test fun leapYearsCanNeedAFiftyFourthWeek() {
        assertEquals(53, progressWeekCount(2027))
        assertEquals(53, progressWeekCount(2024)) // leap, starts on Monday
        // 2012 is leap and starts on Sunday, so 31 December (a Monday) opens week 53.
        assertEquals(54, progressWeekCount(2012))
        assertEquals(53, progressWeekIndex(LocalDate.of(2012, 12, 31)))
        // 29 February lands in its own year's week like any other day.
        assertEquals(progressWeekIndex(LocalDate.of(2028, 2, 28)), progressWeekIndex(LocalDate.of(2028, 2, 29)))
    }

    @Test fun cumulativeSeriesAddsUpWeekByWeek() {
        val sessions = listOf(
            session(LocalDate.of(2027, 1, 2), meters = 3_000.0),
            session(LocalDate.of(2027, 1, 5), meters = 2_000.0),
            session(LocalDate.of(2027, 1, 6), meters = 1_000.0),
            session(LocalDate.of(2026, 12, 30), meters = 9_999.0), // last year: not in 2027
            session(LocalDate.of(2027, 1, 20), meters = null),
        )
        val series = cumulativeByWeek(sessions, 2027, ProgressMetric.Distance)
        assertEquals(53, series.size)
        assertEquals(3_000.0, series[0], 0.0)
        assertEquals(6_000.0, series[1], 0.0)
        assertEquals(6_000.0, series[2], 0.0)
        assertEquals(6_000.0, series.last(), 0.0)
        assertEquals(listOf(1.0, 3.0, 3.0, 4.0), cumulativeByWeek(sessions, 2027, ProgressMetric.Sessions).take(4))
        assertEquals(5_400.0, cumulativeByWeek(sessions, 2027, ProgressMetric.Time)[1], 0.0)
    }

    @Test fun theCurrentYearStopsAtTodaysWeek() {
        val today = LocalDate.of(2027, 1, 12) // week 2
        val sessions = listOf(session(LocalDate.of(2027, 1, 4)), session(LocalDate.of(2027, 1, 13)))
        val series = cumulativeByWeek(sessions, 2027, ProgressMetric.Sessions, through = today)
        assertEquals(listOf(0.0, 1.0, 1.0), series)
        // A future year has nothing yet; a past year is complete.
        assertTrue(cumulativeByWeek(sessions, 2028, ProgressMetric.Sessions, through = today).isEmpty())
        assertEquals(53, cumulativeByWeek(sessions, 2026, ProgressMetric.Sessions, through = today).size)
    }

    @Test fun emptyYearIsAllZeros() {
        val series = cumulativeByWeek(emptyList(), 2027, ProgressMetric.Elevation)
        assertEquals(53, series.size)
        assertTrue(series.all { it == 0.0 })
        val ytd = yearToDate(emptyList(), LocalDate.of(2027, 6, 1), ProgressMetric.Distance)
        assertEquals(ProgressComparison(0.0, 0.0), ytd)
        assertNull(progressPercent(ytd))
    }

    @Test fun yearToDateComparesTheSameDateLastYear() {
        val today = LocalDate.of(2027, 3, 10)
        val sessions = listOf(
            session(LocalDate.of(2027, 1, 5), climb = 100.0),
            session(LocalDate.of(2027, 3, 10), climb = 50.0),
            session(LocalDate.of(2026, 3, 10), climb = 100.0),
            session(LocalDate.of(2026, 3, 11), climb = 900.0), // after the same date: not counted
            session(LocalDate.of(2025, 3, 1), climb = 900.0),
        )
        val ytd = yearToDate(sessions, today, ProgressMetric.Elevation)
        assertEquals(150.0, ytd.thisYear, 0.0)
        assertEquals(100.0, ytd.lastYear, 0.0)
        assertEquals(50, progressPercent(ytd))
        assertEquals(-50, progressPercent(ProgressComparison(50.0, 100.0)))
    }

    @Test fun leapDayComparesWithTheTwentyEighth() {
        val today = LocalDate.of(2028, 2, 29)
        val sessions = listOf(session(LocalDate.of(2027, 2, 28)), session(LocalDate.of(2027, 3, 1)), session(LocalDate.of(2028, 2, 29)))
        val ytd = yearToDate(sessions, today, ProgressMetric.Sessions)
        assertEquals(1.0, ytd.thisYear, 0.0)
        assertEquals(1.0, ytd.lastYear, 0.0)
        assertEquals(0, progressPercent(ytd))
    }

    @Test fun typeFilterLimitsBothYears() {
        val today = LocalDate.of(2027, 5, 1)
        val sessions = listOf(
            session(LocalDate.of(2027, 2, 1), typeId = "hiking"),
            session(LocalDate.of(2027, 2, 2), typeId = "motorcycle", meters = 80_000.0),
            session(LocalDate.of(2026, 2, 1), typeId = "hiking", meters = 10_000.0),
        )
        val hikes = yearToDate(sessions, today, ProgressMetric.Distance) { it.typeId == "hiking" }
        assertEquals(5_000.0, hikes.thisYear, 0.0)
        assertEquals(10_000.0, hikes.lastYear, 0.0)
        assertEquals(-50, progressPercent(hikes))
        assertEquals(5_000.0, cumulativeByWeek(sessions, 2027, ProgressMetric.Distance, include = { it.typeId == "hiking" }).last(), 0.0)
    }
}

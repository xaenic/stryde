package com.dailyactive

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import com.dailyactive.domain.TimeOfDay
import com.dailyactive.domain.calendarMonthDays
import com.dailyactive.domain.statsYears
import com.dailyactive.domain.yearStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

class StatsTest {
    private val zone = ZoneId.of("Asia/Manila")
    private val run = ActivityType("run", "Run", "jogging", 0)
    private val hike = ActivityType("hike", "Hike", "hiking", 0)
    private val ride = ActivityType("ride", "Ride", "motorcycle", 0, countsAsActive = false)
    private val gym = ActivityType("gym", "Gym", "gym", 0, tracksDistance = false)
    private val types = listOf(run, hike, ride, gym).associateBy { it.id }

    @Test
    fun yearsIncludeLoggedYearsAndGoalYearOnce() {
        assertEquals(
            listOf(2028, 2027, 2025),
            statsYears(listOf(session("2025-12-31"), session("2028-01-01"), session("2025-01-01")), 2027),
        )
        assertEquals(listOf(2027), statsYears(listOf(session("2027-02-01")), 2027))
    }

    @Test
    fun yearGridPreservesPartialWeeksAndLeapDays() {
        val year = stats(
            listOf(session("2026-12-31", minutes = 60), session("2027-01-01", minutes = 31), session("2028-01-01")),
        )
        assertEquals(365, year.days.size)
        assertEquals(53, year.weeks.size)
        assertEquals(LocalDate.parse("2026-12-28"), year.weeks.first().monday)
        assertEquals(31, year.weeks.first().activeMinutes)
        assertEquals(1, year.sessionCount)
        assertEquals(366, stats(emptyList(), year = 2028).days.size)
        val leapStartingOnSunday = stats(listOf(session("2012-12-31")), year = 2012)
        assertEquals(54, leapStartingOnSunday.weeks.size)
        assertEquals(20, leapStartingOnSunday.weeks.last().activeMinutes)
        assertEquals(LocalDate.parse("2012-12-31"), leapStartingOnSunday.days.last().date)
    }

    @Test
    fun calendarGridStartsMondayAndIncludesEachDayOnce() {
        val grid = calendarMonthDays(YearMonth.of(2028, 2))
        assertEquals(35, grid.size)
        assertNull(grid.first())
        assertEquals(LocalDate.parse("2028-02-01"), grid[1])
        assertEquals((1..29).toList(), grid.filterNotNull().map { it.dayOfMonth })
        assertEquals(42, calendarMonthDays(YearMonth.of(2027, 8)).size)
    }

    @Test
    fun heatmapAndActiveDaysCountOnlyQualifyingActivities() {
        val minutes = listOf(1, 29, 30, 59, 60, 89, 90)
        val data = minutes.mapIndexed { index, duration -> session("2027-01-0${index + 1}", minutes = duration) } +
            session("2027-01-08", ride, minutes = 100)
        val year = stats(data)
        assertEquals(listOf(1, 1, 2, 2, 3, 3, 4, 0), year.days.take(8).map { it.intensity })
        assertEquals(6, year.activeDayCount)
        assertEquals(6, year.records.longestStreak)
        assertEquals(100 * 60, year.mix.first { it.typeId == ride.id }.seconds)
        assertEquals(1, year.days[7].sessions.size)
    }

    @Test
    fun roundsActiveMinutesAfterAggregatingSessionsInADay() {
        val first = session("2027-01-01").copy(durationSec = 31)
        val second = first.copy(durationSec = 29)
        val year = stats(listOf(first, second))
        assertEquals(1, year.days.first().activeMinutes)
        assertEquals(1, year.weeks.first().activeMinutes)
        assertEquals(60, year.mix.single().seconds)
        assertEquals(0, year.activeDayCount)
    }

    @Test
    fun monthlyChangeUsesPreviousDecemberAndHandlesZeroBaselines() {
        val year = stats(
            listOf(
                session("2026-12-05", minutes = 60),
                session("2027-01-05", minutes = 30, meters = 3_000.0),
                session("2027-01-06", ride, minutes = 15, meters = 5_000.0),
                session("2027-03-01", minutes = 90),
            ),
        )
        assertEquals(12, year.months.size)
        val (january, february, march) = year.months
        assertEquals(2, january.sessions)
        assertEquals(2700, january.seconds)
        assertEquals(8_000.0, january.meters, 0.0)
        assertEquals(-25.0, january.percentChange!!, 0.0)
        assertEquals(-100.0, february.percentChange!!, 0.0)
        assertNull(march.percentChange)
        assertEquals(-100.0, year.months[3].percentChange!!, 0.0)
        assertEquals(0.0, year.months[4].percentChange!!, 0.0)
        assertEquals(8100, year.totalSeconds)
    }

    @Test
    fun recordsCoverSessionWinnersPaceByTypeAndActivePeriods() {
        val fast = session("2027-01-04", minutes = 24, meters = 4_000.0)
        val slow = session("2027-01-04", minutes = 35, meters = 5_000.0)
        val hiking = session("2027-02-08", hike, minutes = 95, meters = 7_000.0)
        val riding = session("2027-02-09", ride, minutes = 120, meters = 80_000.0)
        val nonDistance = session("2027-01-05", gym, minutes = 40, meters = 500_000.0)
        val year = stats(listOf(fast, slow, hiking, riding, nonDistance, session("2027-01-06", meters = 0.0)))
        val records = year.records
        assertEquals(riding, records.longestSession)
        assertEquals(riding, records.farthestSession)
        assertEquals(mapOf(run.id to fast, hike.id to hiking, ride.id to riding), records.fastestPace)
        assertEquals(119, records.mostActiveWeek?.activeMinutes)
        assertEquals(YearMonth.of(2027, 1) to 119, records.mostActiveMonth)
        assertEquals(3, records.longestStreak)
        assertEquals(LocalDate.parse("2027-01-04"), records.mostSessions?.date)
        assertEquals(2, records.mostSessions?.sessions?.size)
    }

    @Test
    fun distributionUsesLocalStartsAndTimeBucketBoundaries() {
        val year = stats(
            listOf(
                session("2027-01-04", hour = 5), session("2027-01-05", hour = 12),
                session("2027-01-06", hour = 17), session("2027-01-10", hour = 21),
                session("2027-01-10", ride, hour = 4),
            ),
        )
        assertEquals(listOf(1200, 1200, 1200, 0, 0, 0, 2400), year.weekdaySeconds)
        assertEquals(listOf(1200, 1200, 1200, 2400), year.timeOfDaySeconds)
        assertEquals(
            listOf(TimeOfDay.Night, TimeOfDay.Morning, TimeOfDay.Afternoon, TimeOfDay.Evening, TimeOfDay.Night),
            listOf(0, 11, 16, 20, 23).map(TimeOfDay::atHour),
        )
    }

    @Test
    fun projectionsUseElapsedDaysAndEligibleDistanceAndExcludeFutureLogs() {
        val year = stats(
            listOf(
                session("2027-01-01", meters = 4_000.0),
                session("2027-01-02", minutes = 10, meters = 2_000.0),
                session("2027-01-02", ride, meters = 30_000.0),
                session("2027-01-03", gym, meters = 20_000.0),
                session("2027-01-08", meters = 15_000.0),
            ),
            today = "2027-01-04",
        )
        assertEquals(listOf(0.0, 4_000.0, 6_000.0, 6_000.0, 6_000.0), year.distance.cumulativeMeters)
        assertEquals(547_500.0, year.distance.projectedMeters!!, 0.0)
        assertEquals(182.5, year.distance.projectedActiveDays!!, 0.0)
        assertEquals(402_000.0, year.distance.metersAtActiveDayGoal!!, 0.0)
    }

    @Test
    fun futureAndEmptyYearsHaveNoProjectionsOrInventedRecords() {
        val empty = stats(emptyList(), today = "2027-01-04")
        assertEquals(0.0, empty.distance.totalMeters, 0.0)
        assertNull(empty.distance.projectedMeters)
        assertNull(empty.distance.projectedActiveDays)
        assertNull(empty.distance.metersAtActiveDayGoal)
        assertNull(empty.records.longestSession)
        assertNull(empty.records.mostActiveWeek)
        assertNull(empty.records.mostActiveMonth)
        assertNull(empty.records.mostSessions)
        assertTrue(empty.records.fastestPace.isEmpty())
        val future = stats(listOf(session("2027-01-01", meters = 3_000.0)), today = "2026-12-31")
        assertEquals(listOf(0.0), future.distance.cumulativeMeters)
        assertNull(future.distance.projectedMeters)
        val historical = stats(listOf(session("2027-01-01", meters = 3_000.0)))
        assertEquals(366, historical.distance.cumulativeMeters.size)
        assertEquals(3_000.0, historical.distance.totalMeters, 0.0)
        assertNull(historical.distance.metersAtActiveDayGoal)
    }

    private fun stats(sessions: List<Session>, year: Int = 2027, today: String = "2028-01-01") =
        yearStats(year, sessions, types, LocalDate.parse(today), 20, 200, zone)

    private fun session(
        date: String,
        type: ActivityType = run,
        minutes: Int = 20,
        meters: Double? = null,
        hour: Int = 8,
    ): Session {
        val day = LocalDate.parse(date)
        return Session(
            typeId = type.id,
            startAt = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli(),
            epochDay = day.toEpochDay(),
            durationSec = minutes * 60,
            distanceM = meters,
        )
    }
}

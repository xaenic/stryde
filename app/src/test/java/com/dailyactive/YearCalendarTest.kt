package com.dailyactive

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import com.dailyactive.domain.calendarFilterTypes
import com.dailyactive.domain.calendarYears
import com.dailyactive.domain.heatLevel
import com.dailyactive.domain.initialCalendarMonth
import com.dailyactive.domain.logStartForDate
import com.dailyactive.domain.yearCalendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

class YearCalendarTest {
    private val zone = ZoneId.of("Asia/Manila")
    private val run = ActivityType("run", "Run", "jogging", 0)
    private val ride = ActivityType("ride", "Ride", "motorcycle", 0, countsAsActive = false)
    private val types = listOf(run, ride).associateBy { it.id }

    private fun session(date: String, type: String = "run", minutes: Int = 30) = Session(
        typeId = type, startAt = 0, epochDay = LocalDate.parse(date).toEpochDay(), durationSec = minutes * 60,
    )

    @Test fun gridStartsOnTheMondayBeforeJanuaryFirst() {
        // 1 Jan 2027 is a Friday: the first column starts on Monday 28 Dec 2026.
        val calendar = yearCalendar(2027, emptyList(), types)
        assertEquals(LocalDate.of(2026, 12, 28), calendar.firstMonday)
        assertEquals(365, calendar.days.size)
        assertNull(calendar.dayAt(0, 0))
        assertEquals(LocalDate.of(2027, 1, 1), calendar.dayAt(0, 4)?.date)
        assertEquals(LocalDate.of(2027, 1, 4), calendar.dayAt(1, 0)?.date)
        val last = LocalDate.of(2027, 12, 31)
        assertEquals(last, calendar.dayAt(calendar.column(last), calendar.row(last))?.date)
        assertEquals(calendar.column(last) + 1, calendar.weekCount)
        assertNull(calendar.dayAt(calendar.weekCount - 1, 6))
        assertNull(calendar.dayAt(-1, 0))
        assertNull(calendar.dayAt(0, 7))
    }

    @Test fun leapYearsHaveFebruaryTwentyNinth() {
        val calendar = yearCalendar(2028, listOf(session("2028-02-29")), types)
        assertEquals(366, calendar.days.size)
        assertEquals(1, calendar.day(LocalDate.of(2028, 2, 29))?.activeSessions)
    }

    @Test fun levelsFollowActiveMinutes() {
        assertEquals(0, heatLevel(0, 0))
        assertEquals(1, heatLevel(20, 1)) // under a minute still counts
        assertEquals(1, heatLevel(29 * 60))
        assertEquals(2, heatLevel(30 * 60))
        assertEquals(3, heatLevel(60 * 60))
        assertEquals(4, heatLevel(120 * 60))
    }

    @Test fun ridesAreOutlinedAndDontAddMinutes() {
        val calendar = yearCalendar(
            2027,
            listOf(session("2027-03-01", "ride", 120), session("2027-03-02", "ride", 60), session("2027-03-02", "run", 45)),
            types,
        )
        val rideOnly = calendar.day(LocalDate.of(2027, 3, 1))!!
        assertTrue(rideOnly.outlineOnly)
        assertEquals(0, rideOnly.level)
        assertEquals(0, rideOnly.activeMinutes)
        val mixed = calendar.day(LocalDate.of(2027, 3, 2))!!
        assertFalse(mixed.outlineOnly)
        assertEquals(45, mixed.activeMinutes)
        assertEquals(2, mixed.level)
        assertEquals(2, mixed.sessionCount)
        assertEquals(1, calendar.activeDayCount)
        assertEquals(3, calendar.sessionCount)
    }

    @Test fun unknownTypesCountAsActive() {
        val calendar = yearCalendar(2027, listOf(session("2027-05-05", "deleted", 10)), types)
        assertEquals(1, calendar.day(LocalDate.of(2027, 5, 5))!!.level)
    }

    @Test fun filterKeepsOneTypeAndOtherYearsAreIgnored() {
        val sessions = listOf(
            session("2027-01-10", "run", 90), session("2027-01-10", "ride", 30),
            session("2026-12-31", "run", 90), session("2028-01-01", "run", 90),
        )
        val all = yearCalendar(2027, sessions, types)
        assertEquals(2, all.sessionCount)
        val rides = yearCalendar(2027, sessions, types, typeFilter = "ride")
        assertEquals(1, rides.sessionCount)
        assertTrue(rides.day(LocalDate.of(2027, 1, 10))!!.outlineOnly)
        val runs = yearCalendar(2027, sessions, types, typeFilter = "run")
        assertEquals(4, runs.day(LocalDate.of(2027, 1, 10))!!.level)
    }

    @Test fun monthTotals() {
        val calendar = yearCalendar(
            2027, listOf(session("2027-02-01", minutes = 40), session("2027-02-01", minutes = 20), session("2027-02-14", "ride")), types,
        )
        val feb = calendar.month(YearMonth.of(2027, 2))
        assertEquals(1, feb.activeDays)
        assertEquals(60, feb.activeMinutes)
        assertEquals(3, feb.sessions)
        assertEquals(12, calendar.months.size)
        assertEquals(0, calendar.months[0].sessions)
    }

    @Test fun yearsCoverHistoryGoalAndToday() {
        val today = LocalDate.of(2026, 12, 27)
        assertEquals(listOf(2026, 2027), calendarYears(emptyList(), 2027, today))
        assertEquals(listOf(2024, 2025, 2026, 2027), calendarYears(listOf(session("2024-06-01")), 2027, today))
        assertEquals(listOf(2026, 2027, 2028, 2029), calendarYears(listOf(session("2029-01-01")), 2027, today))
    }

    @Test fun filterTypesAreMostUsedFirst() {
        val sessions = listOf(session("2027-01-01", "ride"), session("2027-01-02", "run"), session("2027-01-03", "run"))
        assertEquals(listOf("run", "ride"), calendarFilterTypes(sessions))
        assertEquals(emptyList<String>(), calendarFilterTypes(emptyList()))
    }

    @Test fun monthViewOpensOnThisMonthOrTheLastLoggedOne() {
        val today = LocalDate.of(2027, 6, 15)
        assertEquals(YearMonth.of(2027, 6), initialCalendarMonth(yearCalendar(2027, emptyList(), types), today))
        val past = yearCalendar(2026, listOf(session("2026-03-02"), session("2026-09-09")), types)
        assertEquals(YearMonth.of(2026, 9), initialCalendarMonth(past, today))
        assertEquals(YearMonth.of(2030, 1), initialCalendarMonth(yearCalendar(2030, emptyList(), types), today))
    }

    @Test fun logStartUsesTheClockTimeAndRefusesFutureDays() {
        val now = LocalDateTime.of(2027, 4, 10, 18, 42, 31)
        val start = logStartForDate(LocalDate.of(2027, 4, 2), now, zone)!!
        assertEquals(
            LocalDateTime.of(2027, 4, 2, 18, 42).atZone(zone).toInstant().toEpochMilli(),
            start,
        )
        assertEquals(LocalDateTime.of(2027, 4, 10, 18, 42).atZone(zone).toInstant().toEpochMilli(), logStartForDate(now.toLocalDate(), now, zone))
        assertNull(logStartForDate(LocalDate.of(2027, 4, 11), now, zone))
    }
}

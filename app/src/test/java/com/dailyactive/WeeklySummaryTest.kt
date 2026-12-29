package com.dailyactive

import com.dailyactive.data.AppSettings
import com.dailyactive.data.Session
import com.dailyactive.domain.BackupData
import com.dailyactive.domain.BuiltInTypes
import com.dailyactive.domain.decodeBackup
import com.dailyactive.domain.encodeBackup
import com.dailyactive.domain.nextWeeklyReminder
import com.dailyactive.domain.weeklySummary
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WeeklySummaryTest {
    private val sunday = LocalDate.of(2027, 3, 14)
    private val monday = LocalDate.of(2027, 3, 8)
    private val types = BuiltInTypes.all.associateBy { it.id }

    private fun session(day: LocalDate, minutes: Int, type: String = "jogging", meters: Double? = null) =
        Session(typeId = type, startAt = 0, epochDay = day.toEpochDay(), durationSec = minutes * 60, distanceM = meters)

    @Test fun summarisesTheMondayToSundayWeek() {
        val sessions = listOf(
            session(monday, 30, meters = 5_000.0),
            session(monday.plusDays(2), 45, "hiking", 8_000.0),
            session(sunday, 25),
            session(monday.minusDays(1), 90), // last week's Sunday
            session(sunday.plusDays(1), 60), // next Monday
        )
        val s = weeklySummary(sessions, types, sunday, minMinutes = 20, goalDays = 3, goalMinutes = 150)
        assertEquals(monday, s.weekStart)
        assertEquals(3, s.activeDays)
        assertEquals(100, s.activeMinutes)
        assertEquals(3, s.sessions)
        assertEquals(13_000.0, s.distanceM, 0.001)
        assertEquals(90, s.previousActiveMinutes)
        assertEquals(10, s.minutesDelta)
        assertTrue(s.goalMet)
        assertEquals("jogging", s.topTypeId)
    }

    @Test fun motorcycleRidesCountAsSessionsButNotActiveTime() {
        val s = weeklySummary(listOf(session(monday, 120, "motorcycle", 80_000.0)), types, sunday, 20, 4, 150)
        assertEquals(1, s.sessions)
        assertEquals(0, s.activeMinutes)
        assertEquals(0, s.activeDays)
        assertFalse(s.goalMet)
        assertFalse(s.empty)
        assertEquals("motorcycle", s.topTypeId)
    }

    @Test fun anEmptyWeekHasNoTopType() {
        val s = weeklySummary(listOf(session(monday.minusDays(3), 40)), types, sunday, 20, 4, 150)
        assertTrue(s.empty)
        assertNull(s.topTypeId)
        assertEquals(40, s.previousActiveMinutes)
        assertEquals(-40, s.minutesDelta)
    }

    @Test fun shortDaysDoNotCountAsActiveDays() {
        val s = weeklySummary(listOf(session(monday, 10), session(monday.plusDays(1), 10)), types, sunday, 20, 1, 150)
        assertEquals(0, s.activeDays)
        assertEquals(20, s.activeMinutes)
    }

    private val zone = ZoneId.of("Asia/Manila")
    private fun at(day: LocalDate, hour: Int, minute: Int = 0) = day.atTime(hour, minute).atZone(zone)

    @Test fun nextReminderIsTheComingSunday() {
        val next = nextWeeklyReminder(at(LocalDate.of(2027, 3, 10), 8), 19 * 60)
        assertEquals(at(sunday, 19), next)
        assertEquals(DayOfWeek.SUNDAY, next.dayOfWeek)
    }

    @Test fun laterTodayOnSundayFiresToday() {
        assertEquals(at(sunday, 19), nextWeeklyReminder(at(sunday, 18, 59), 19 * 60))
    }

    @Test fun pastTheTimeOnSundayWaitsAWeek() {
        assertEquals(at(sunday.plusDays(7), 19), nextWeeklyReminder(at(sunday, 19), 19 * 60))
        assertEquals(at(sunday.plusDays(7), 19), nextWeeklyReminder(at(sunday, 22), 19 * 60))
    }

    @Test fun keepsTheWallClockTimeAcrossADstChange() {
        val ny = ZoneId.of("America/New_York")
        val saturday = ZonedDateTime.of(2027, 3, 13, 12, 0, 0, 0, ny) // DST starts Sunday 14 March 2027
        val next = nextWeeklyReminder(saturday, 19 * 60)
        assertEquals(19, next.hour)
        assertEquals(sunday, next.toLocalDate())
    }

    @Test fun weeklySummarySettingsDefaultOffAndSurviveBackups() {
        val defaults = AppSettings()
        assertFalse(defaults.weeklySummaryEnabled)
        assertEquals(19 * 60, defaults.weeklySummaryMinute)

        val on = AppSettings(weeklySummaryEnabled = true, weeklySummaryMinute = 18 * 60 + 30)
        val restored = decodeBackup(encodeBackup(BackupData(settings = on, activityTypes = emptyList(), sessions = emptyList())))
        assertEquals(on.weeklySummaryEnabled, restored.settings.weeklySummaryEnabled)
        assertEquals(on.weeklySummaryMinute, restored.settings.weeklySummaryMinute)
    }

    @Test fun oldBackupsWithoutTheKeysStillImport() {
        val json = encodeBackup(BackupData(settings = AppSettings(), activityTypes = emptyList(), sessions = emptyList()))
            .replace(Regex(""","weeklySummary(Enabled|Minute)":[^,}]+"""), "")
        assertFalse("weeklySummary" in json)
        val restored = decodeBackup(json)
        assertFalse(restored.settings.weeklySummaryEnabled)
        assertEquals(19 * 60, restored.settings.weeklySummaryMinute)
    }
}

package com.dailyactive

import com.dailyactive.data.AppSettings
import com.dailyactive.data.Session
import com.dailyactive.domain.BackupData
import com.dailyactive.domain.BuiltInTypes
import com.dailyactive.domain.SMART_LEAD_MINUTES
import com.dailyactive.domain.decodeBackup
import com.dailyactive.domain.encodeBackup
import com.dailyactive.domain.nextSmartReminder
import com.dailyactive.domain.smartReminderTime
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartReminderTest {
    private val zone = ZoneId.of("Asia/Manila")
    private val types = BuiltInTypes.all.associateBy { it.id }
    private val wednesday = LocalDate.of(2027, 3, 10)
    private val saturday = LocalDate.of(2027, 3, 13)

    private fun session(day: LocalDate, hour: Int, minute: Int = 0, type: String = "jogging") = Session(
        typeId = type,
        startAt = day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli(),
        epochDay = day.toEpochDay(),
        durationSec = 1_800,
    )

    @Test fun needsAFewSessionsBeforeLearning() {
        val sessions = (1L..3L).map { session(wednesday.minusDays(it), 7) }
        assertNull(smartReminderTime(sessions, types, wednesday, zone))
    }

    @Test fun nudgesHalfAnHourBeforeTheUsualStart() {
        val sessions = listOf(6 to 50, 7 to 0, 7 to 10, 7 to 5, 18 to 0).mapIndexed { i, (h, m) ->
            session(wednesday.minusDays(i + 1L).let { if (it.dayOfWeek.value >= 6) it.minusDays(2) else it }, h, m)
        }
        val learned = smartReminderTime(sessions, types, wednesday, zone)!!
        assertEquals(7 * 60 + 5, learned.usualMinute)
        assertEquals(7 * 60 + 5 - SMART_LEAD_MINUTES, learned.reminderMinute)
    }

    @Test fun weekendsAreLearnedApartFromWeekdays() {
        val weekdays = (1L..5L).map { session(saturday.minusDays(it), 6) } // Mon to Fri at 06:00
        val weekends = listOf(saturday.minusDays(7), saturday.minusDays(6), saturday.minusDays(14)).map { session(it, 9) }
        val sat = smartReminderTime(weekdays + weekends, types, saturday, zone)!!
        assertEquals(9 * 60, sat.usualMinute)
        assertEquals(3, sat.sampleSize)
        val mon = smartReminderTime(weekdays + weekends, types, saturday.plusDays(2), zone)!!
        assertEquals(6 * 60, mon.usualMinute)
    }

    @Test fun ignoresRidesFutureAndOldSessions() {
        val good = (1L..4L).map { session(wednesday.minusDays(it * 7), 17) }
        val noise = listOf(
            session(wednesday.minusDays(1), 5, type = "motorcycle"),
            session(wednesday, 5),
            session(wednesday.minusDays(60), 5),
        )
        assertEquals(17 * 60, smartReminderTime(good + noise, types, wednesday, zone)!!.usualMinute)
    }

    @Test fun neverGoesBeforeMidnight() {
        val sessions = (1L..4L).map { session(wednesday.minusDays(it * 7), 0, 10) }
        assertEquals(0, smartReminderTime(sessions, types, wednesday, zone)!!.reminderMinute)
    }

    @Test fun nextReminderUsesTodayWhenStillAheadOtherwiseTomorrow() {
        val morning = wednesday.atTime(6, 0).atZone(zone)
        assertEquals(wednesday.atTime(6, 30), nextSmartReminder(morning, 9 * 60) { 6 * 60 + 30 }.toLocalDateTime())
        val later = wednesday.atTime(7, 0).atZone(zone)
        assertEquals(wednesday.plusDays(1).atTime(6, 30), nextSmartReminder(later, 9 * 60) { 6 * 60 + 30 }.toLocalDateTime())
        // A day without a learned time keeps the chosen minute.
        assertEquals(wednesday.atTime(9, 0), nextSmartReminder(later, 9 * 60) { null }.toLocalDateTime())
    }

    @Test fun smartTimingIsOffByDefaultAndSurvivesBackups() {
        assertFalse(AppSettings().smartDailyReminder)
        val restored = decodeBackup(encodeBackup(BackupData(settings = AppSettings(smartDailyReminder = true), activityTypes = emptyList(), sessions = emptyList())))
        assertTrue(restored.settings.smartDailyReminder)
        // Backups from before smart timing have no such field and import with it off.
        val old = encodeBackup(BackupData(settings = AppSettings(), activityTypes = emptyList(), sessions = emptyList())).replace("\"smartDailyReminder\":false,", "")
        assertFalse(decodeBackup(old).settings.smartDailyReminder)
    }
}

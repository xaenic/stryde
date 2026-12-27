package com.dailyactive

import com.dailyactive.data.ActivityType
import com.dailyactive.data.AppSettings
import com.dailyactive.data.Session
import com.dailyactive.domain.BackupData
import com.dailyactive.domain.decodeBackup
import com.dailyactive.domain.encodeBackup
import com.dailyactive.domain.nextReminder
import com.dailyactive.domain.sessionsCsv
import com.dailyactive.domain.sessionsToMerge
import com.dailyactive.domain.shortcutTypes
import com.dailyactive.domain.streakAtRisk
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformLogicTest {
    private val today = LocalDate.of(2027, 1, 9)
    private val run = ActivityType(id = "run", name = "Trail, run", icon = "run", color = 1L)
    private val session = Session(
        id = 1, typeId = run.id, startAt = 1L, epochDay = today.toEpochDay(),
        durationSec = 90, distanceM = 1250.0, createdAt = 17L, updatedAt = 18L,
    )

    @Test fun warnsOnlyWhenAnExistingStreakCanStillBeSavedToday() {
        val consecutive = setOf(today.minusDays(1), today.minusDays(2))
        assertEquals(2, streakAtRisk(consecutive, today))
        assertEquals(0, streakAtRisk(consecutive + today, today))
        assertEquals(0, streakAtRisk(setOf(today.minusDays(2)), today))
    }

    @Test fun reminderKeepsLocalTimeAcrossDaylightSaving() {
        val now = ZonedDateTime.of(2027, 3, 13, 20, 0, 0, 0, ZoneId.of("America/New_York"))
        val next = nextReminder(now, 19 * 60 + 30)
        assertEquals(now.toLocalDate().plusDays(1), next.toLocalDate())
        assertEquals(19, next.hour)
        assertEquals(30, next.minute)
        assertEquals(-4 * 3600, next.offset.totalSeconds)
    }

    @Test fun reminderUsesTheSameDayWhenSelectedTimeIsAhead() {
        val now = ZonedDateTime.of(2027, 1, 9, 8, 59, 0, 0, ZoneId.of("Asia/Manila"))
        assertEquals(now.plusMinutes(1), nextReminder(now, 9 * 60))
    }

    @Test fun ranksOnlyEnabledTypesByUsage() {
        val disabled = run.copy(id = "bike", enabled = false)
        val walk = run.copy(id = "walk", sortOrder = -1)
        val other = run.copy(id = "other", sortOrder = 1)
        assertEquals(
            listOf(run, walk),
            shortcutTypes(listOf(disabled, walk, other, run), listOf(session, session.copy(typeId = disabled.id)), 2),
        )
    }

    @Test fun backupRoundTripsRecordsAndSettingsAndRequiresKnownSchema() {
        val settings = AppSettings(dailyReminderEnabled = true, dailyReminderMinute = 605, useMiles = true)
        val backup = BackupData(sessions = listOf(session), activityTypes = listOf(run), settings = settings)
        val json = encodeBackup(backup)
        assertTrue(json.contains("\"schemaVersion\":2"))
        assertEquals(backup, decodeBackup(json))
        assertThrows(IllegalArgumentException::class.java) { decodeBackup(json.replace("\"schemaVersion\":2", "\"schemaVersion\":3")) }
        assertThrows(IllegalArgumentException::class.java) { decodeBackup(encodeBackup(backup.copy(sessions = listOf(session, session)))) }
    }

    @Test fun mergeCanUpdateARecordAndPreservesAnUnrelatedIdCollision() {
        val edited = session.copy(updatedAt = 25, notes = "Updated")
        val localOther = session.copy(id = 2, createdAt = 12)
        val collision = localOther.copy(createdAt = 22)
        val new = session.copy(id = 3, createdAt = 30)
        assertEquals(listOf(edited, new, collision.copy(id = 0)),
            sessionsToMerge(listOf(session, localOther), listOf(edited, collision, new)))
        assertTrue(sessionsToMerge(listOf(edited, localOther, new, collision.copy(id = 4)), listOf(edited, collision, new)).isEmpty())
    }

    @Test fun csvQuotesEveryFieldAndStartsWithABom() {
        assertEquals(
            "\uFEFF\"Date\",\"Type\",\"Duration (min)\",\"Distance (km)\",\"Elevation gain (m)\",\"Calories\",\"Effort\",\"Mood\",\"Tags\",\"Notes\",\"Place\",\"Source\"\r\n" +
                "\"1970-01-01 00:00\",\"Trail, run\",\"1.5\",\"1.25\",\"\",\"\",\"7\",\"4\",\"fun,hills\",\"First \"\"lap\"\"\nSecond lap\",\"Park\",\"manual\"\r\n",
            sessionsCsv(listOf(session.copy(place = "Park", effort = 7, mood = 4, tags = "fun,hills", notes = "First \"lap\"\nSecond lap")), mapOf(run.id to run), zone = java.time.ZoneOffset.UTC),
        )
    }
}

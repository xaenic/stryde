package com.dailyactive

import com.dailyactive.data.ActivityType
import com.dailyactive.data.AppSettings
import com.dailyactive.data.Session
import com.dailyactive.domain.WatchSummary
import com.dailyactive.domain.WearProtocol
import com.dailyactive.domain.WearWorkout
import com.dailyactive.domain.ZeppBridgeProtocol
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class WearProtocolTest {
    private val now = 1_798_790_400_000L
    private val workout = WearWorkout("w1", "hiking", now - 3_600_000, now - 60_000, 3_480, 5_230.5, 128, 161, 410)

    @Test fun roundTripsAWorkout() {
        assertEquals(workout, WearProtocol.parseWorkout(WearProtocol.encode(workout), now))
    }

    @Test fun dropsImplausibleOrBrokenRecords() {
        assertNull(WearProtocol.parseWorkout("{not json", now))
        assertNull(WearProtocol.parseWorkout(null, now))
        assertNull(WearProtocol.parseWorkout(WearProtocol.encode(workout.copy(durationSec = 0)), now))
        assertNull(WearProtocol.parseWorkout(WearProtocol.encode(workout.copy(durationSec = 25 * 3600)), now))
        assertNull(WearProtocol.parseWorkout(WearProtocol.encode(workout.copy(startAt = now + 3_600_000, endAt = now + 7_200_000)), now))
        assertNull(WearProtocol.parseWorkout(WearProtocol.encode(workout.copy(endAt = workout.startAt - 1)), now))
        assertNull(WearProtocol.parseWorkout(WearProtocol.encode(workout.copy(distanceM = -1.0)), now))
        assertNull(WearProtocol.parseWorkout(WearProtocol.encode(workout.copy(id = "")), now))
    }

    @Test fun ignoresFieldsFromANewerWatchApp() {
        val json = WearProtocol.encode(workout).dropLast(1) + ",\"cadence\":170}"
        assertEquals(workout, WearProtocol.parseWorkout(json, now))
    }

    @Test fun mapsToAWearSession() {
        val s = WearProtocol.toSession(workout, setOf("hiking", "walking"), "walking")
        assertEquals("hiking", s.typeId)
        assertEquals(WearProtocol.SOURCE, s.source)
        assertEquals(3_480, s.durationSec)
        assertEquals(5_230.5, s.distanceM!!, 0.001)
        assertEquals(410, s.calories)
        assertEquals("Recorded on Wear OS watch. Avg 128 bpm, max 161 bpm", s.notes)
    }

    @Test fun unknownTypeFallsBackAndZeroDistanceIsNull() {
        val s = WearProtocol.toSession(workout.copy(typeId = "deleted", distanceM = 0.0, avgHr = null, maxHr = null, calories = 0), setOf("walking"), "walking")
        assertEquals("walking", s.typeId)
        assertNull(s.distanceM)
        assertNull(s.calories)
        assertEquals("Recorded on Wear OS watch", s.notes)
    }

    @Test fun detectsRedeliveredWorkouts() {
        val s = WearProtocol.toSession(workout, setOf("hiking"), "walking")
        assertTrue(WearProtocol.isDuplicate(s, listOf(s.copy(id = 9))))
        assertFalse(WearProtocol.isDuplicate(s, listOf(s.copy(id = 9, source = "manual"))))
        assertFalse(WearProtocol.isDuplicate(s, listOf(s.copy(id = 9, startAt = s.startAt + 1))))
    }

    @Test fun recognisesWorkoutPaths() {
        assertTrue(WearProtocol.isWorkoutPath("/stryde/workout/abc"))
        assertFalse(WearProtocol.isWorkoutPath("/stryde/workout/"))
        assertFalse(WearProtocol.isWorkoutPath("/stryde/summary"))
        assertFalse(WearProtocol.isWorkoutPath(null))
    }

    @Test fun summaryCarriesTodayStreakWeekAndEnabledTypes() {
        val zone = ZoneOffset.UTC
        val today = LocalDate.of(2027, 1, 7) // a Thursday
        val hiking = ActivityType("hiking", "Hiking", icon = "hiking", color = 0xFF7BD88F, builtIn = true)
        val gym = ActivityType("gym", "Gym", icon = "gym", color = 0xFFB18CFF, enabled = false, builtIn = true)
        fun session(day: LocalDate, minutes: Int) = Session(
            typeId = "hiking", startAt = day.atTime(8, 0).toInstant(zone).toEpochMilli(),
            epochDay = day.toEpochDay(), durationSec = minutes * 60,
        )
        val sessions = listOf(session(today, 18), session(today.minusDays(1), 40), session(today.minusDays(2), 35))
        val summary = ZeppBridgeProtocol.summary(sessions, listOf(hiking, gym), AppSettings(), Instant.from(today.atTime(12, 0).atZone(zone)), zone)
        assertEquals(18, summary.today.minutes)
        assertEquals(2, summary.streak)
        assertEquals(listOf(false, true, true, false, false, false, false), summary.week.days)
        assertEquals(3, summary.week.todayIndex)
        assertEquals(listOf("hiking"), summary.types.map { it.id })
        assertEquals(0x7BD88FL, summary.types[0].color)
    }

    /** The same fixture is decoded by wear/src/test/.../WearProtocolContractTest. */
    @Test fun decodesTheSharedFixture() {
        val text = javaClass.classLoader!!.getResource("wear-contract.json")!!.readText()
        val root = ZeppBridgeProtocol.json.parseToJsonElement(text).jsonObject
        val summary = ZeppBridgeProtocol.json.decodeFromJsonElement(WatchSummary.serializer(), root["summary"]!!)
        assertEquals(12, summary.streak)
        assertEquals(30, summary.today.goalMinutes)
        val w = WearProtocol.parseWorkout(root["workout"].toString(), now)
        assertNotNull(w)
        assertEquals(3_480, w!!.durationSec)
        assertEquals(410, w.calories)
        // And what the phone writes reads back the same.
        assertEquals(summary, ZeppBridgeProtocol.json.decodeFromString(WatchSummary.serializer(), ZeppBridgeProtocol.encode(summary)))
    }
}

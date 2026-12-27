package com.dailyactive

import com.dailyactive.data.Session
import com.dailyactive.domain.GeoLeg
import com.dailyactive.domain.RecordBook
import com.dailyactive.domain.PrKind
import com.dailyactive.domain.bestEffortPace
import com.dailyactive.domain.bestEffortSeconds
import com.dailyactive.domain.newRecords
import com.dailyactive.domain.personalRecords
import com.dailyactive.domain.recordMarkKey
import com.dailyactive.domain.sessionEfforts
import com.dailyactive.domain.visibleRecordKinds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalRecordsTest {
    private fun session(id: Long, type: String = "jogging", start: Long = id * 1000, sec: Int = 1800, meters: Double? = 5000.0, climb: Double? = null) =
        Session(id = id, typeId = type, startAt = start, epochDay = id, durationSec = sec, distanceM = meters, elevationGainM = climb)

    private fun legs(vararg pairs: Pair<Double, Double>) = pairs.map { GeoLeg(it.first, it.second) }

    @Test fun bestEffortFindsTheFastestWindowAcrossLegs() {
        // 1 km slow (400 s), 1 km fast (200 s), 1 km slow (400 s).
        val track = legs(1000.0 to 400.0, 1000.0 to 200.0, 1000.0 to 400.0)
        assertEquals(200.0, bestEffortSeconds(track, 1000.0)!!, 1e-6)
        // Best 2 km: the fast km plus either slow km.
        assertEquals(600.0, bestEffortSeconds(track, 2000.0)!!, 1e-6)
        assertNull(bestEffortSeconds(track, 3001.0))
        assertEquals(1000.0, bestEffortSeconds(track, 3000.0)!!, 1e-6)
    }

    @Test fun bestEffortInterpolatesInsideALeg() {
        // One steady 2 km leg: any 1 km within it takes half the time.
        assertEquals(300.0, bestEffortSeconds(legs(2000.0 to 600.0), 1000.0)!!, 1e-6)
        // A fast 500 m between slow stretches: the best km straddles it.
        val track = legs(1000.0 to 500.0, 500.0 to 100.0, 1000.0 to 500.0)
        // 500 m fast (100 s) + 500 m at 0.5 s/m (250 s).
        assertEquals(350.0, bestEffortSeconds(track, 1000.0)!!, 1e-6)
    }

    @Test fun pausesAndGapsAddNoDistanceOrTime() {
        val track = legs(500.0 to 150.0, 0.0 to 0.0, 0.0 to 0.0, 500.0 to 150.0)
        assertEquals(300.0, bestEffortSeconds(track, 1000.0)!!, 1e-6)
        assertNull(bestEffortSeconds(emptyList(), 1000.0))
    }

    @Test fun manualSessionsUseWholeSessionPaceWhenTheDistanceCoversIt() {
        val e = sessionEfforts(session(1, sec = 3000, meters = 10_000.0), emptyList(), bestEfforts = true)
        assertEquals(300.0, e.values[PrKind.Fastest1k]!!, 1e-6)
        assertEquals(1500.0, e.values[PrKind.Fastest5k]!!, 1e-6)
        assertEquals(3000.0, e.values[PrKind.Fastest10k]!!, 1e-6)
        assertFalse(PrKind.FastestHalf in e.values)
        assertTrue(e.fromTrack.isEmpty())
        assertEquals(10_000.0, e.values[PrKind.LongestDistance]!!, 1e-6)
        assertEquals(3000.0, e.values[PrKind.LongestDuration]!!, 1e-6)
    }

    @Test fun gpsTrackBeatsSessionPaceAndIsMarked() {
        val track = legs(1000.0 to 240.0, 1000.0 to 360.0)
        val e = sessionEfforts(session(1, sec = 600, meters = 2000.0), track, bestEfforts = true)
        assertEquals(240.0, e.values[PrKind.Fastest1k]!!, 1e-6)
        assertTrue(PrKind.Fastest1k in e.fromTrack)
        // The mile runs from the fast km into the slow one.
        assertEquals(240.0 + 609.344 * 0.36, e.values[PrKind.FastestMile]!!, 1e-6)
        // Too short for 5 km either way.
        assertFalse(PrKind.Fastest5k in e.values)
    }

    @Test fun inactiveTypesOnlyKeepDistanceDurationAndClimb() {
        val e = sessionEfforts(session(1, type = "motorcycle", meters = 50_000.0, climb = 300.0), emptyList(), bestEfforts = false)
        assertEquals(setOf(PrKind.LongestDistance, PrKind.LongestDuration, PrKind.MostElevation), e.values.keys)
        val noDistance = sessionEfforts(session(2, type = "yoga", meters = 5000.0), emptyList(), bestEfforts = true, tracksDistance = false)
        assertEquals(setOf(PrKind.LongestDuration), noDistance.values.keys)
    }

    @Test fun recordsArePerTypeAndTiesGoToTheFirst() {
        val book = personalRecords(listOf(
            sessionEfforts(session(1, sec = 1800), emptyList(), true),
            sessionEfforts(session(2, sec = 1500), emptyList(), true),
            sessionEfforts(session(3, sec = 1500), emptyList(), true),
            sessionEfforts(session(4, type = "hiking", sec = 7200, meters = 12_000.0, climb = 800.0), emptyList(), true),
        ))
        assertEquals(2L, book.record("jogging", PrKind.Fastest5k)!!.sessionId)
        assertEquals(1L, book.record("jogging", PrKind.LongestDuration)!!.sessionId)
        assertEquals(4L, book.record("hiking", PrKind.MostElevation)!!.sessionId)
        assertNull(book.record("jogging", PrKind.MostElevation))
        assertEquals(3, book.sessionCounts["jogging"])
    }

    @Test fun aTypesOnlySessionHoldsNoRecords() {
        val book = personalRecords(listOf(sessionEfforts(session(1), emptyList(), true)))
        assertTrue(book.heldBy(1).isEmpty())
        assertFalse(book.isEmpty)
    }

    @Test fun newRecordsComparesWithWhatWasAlreadySeen() {
        val old = sessionEfforts(session(1, sec = 1800), emptyList(), true)
        val before = personalRecords(listOf(old))
        val faster = sessionEfforts(session(2, sec = 1500, meters = 5000.0), emptyList(), true)
        val after = personalRecords(listOf(old, faster))
        val fresh = newRecords(after, before, 2, acknowledged = emptyMap())
        assertTrue(fresh.any { it.kind == PrKind.Fastest5k })
        // Not the longest outing, so not a duration record.
        assertFalse(fresh.any { it.kind == PrKind.LongestDuration })
        // Re-saving the same session: its records were acknowledged, so nothing new.
        val seen = fresh.associate { recordMarkKey(it.typeId, it.kind) to 2L as Long? }
        assertTrue(newRecords(after, after, 2, seen).isEmpty())
        // Without marks, "before" decides: an unchanged re-save isn't new either.
        assertTrue(newRecords(after, after, 2, emptyMap()).isEmpty())
        // A record held by someone else is celebrated when this session beats it.
        val beaten = mapOf(recordMarkKey("jogging", PrKind.Fastest5k) to 1L as Long?)
        assertTrue(newRecords(after, RecordBook(), 2, beaten).any { it.kind == PrKind.Fastest5k })
    }

    @Test fun mileOnlyCountsWhenUsingMiles() {
        assertFalse(PrKind.FastestMile in visibleRecordKinds(false))
        assertTrue(PrKind.FastestMile in visibleRecordKinds(true))
        val old = sessionEfforts(session(1, sec = 2000), emptyList(), true)
        val faster = sessionEfforts(session(2, sec = 1500), emptyList(), true)
        val after = personalRecords(listOf(old, faster))
        val km = newRecords(after, personalRecords(listOf(old)), 2, emptyMap(), visibleRecordKinds(false))
        assertFalse(km.any { it.kind == PrKind.FastestMile })
        val mi = newRecords(after, personalRecords(listOf(old)), 2, emptyMap(), visibleRecordKinds(true))
        assertTrue(mi.any { it.kind == PrKind.FastestMile })
    }

    @Test fun bestEffortPaceIsPerUnit() {
        val book = personalRecords(listOf(sessionEfforts(session(1, sec = 1500), emptyList(), true)))
        val fiveK = book.record("jogging", PrKind.Fastest5k)!!
        assertEquals(300.0, bestEffortPace(fiveK, miles = false)!!, 1e-6)
        assertEquals(482.8032, bestEffortPace(fiveK, miles = true)!!, 1e-3)
        assertNull(bestEffortPace(book.record("jogging", PrKind.LongestDistance)!!, false))
    }
}

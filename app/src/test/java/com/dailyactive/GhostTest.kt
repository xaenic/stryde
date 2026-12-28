package com.dailyactive

import com.dailyactive.domain.GHOST_OFF_ROUTE_MISSES
import com.dailyactive.domain.GhostCandidate
import com.dailyactive.domain.GhostReading
import com.dailyactive.domain.GhostResult
import com.dailyactive.domain.GhostRoute
import com.dailyactive.domain.GhostSample
import com.dailyactive.domain.GhostStatus
import com.dailyactive.domain.GhostTracker
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.decodeGhostResults
import com.dailyactive.domain.encodeGhostResults
import com.dailyactive.domain.fastestOnTrail
import com.dailyactive.domain.ghostSpokenGap
import com.dailyactive.domain.haversine
import com.dailyactive.domain.nearbyOpponent
import com.dailyactive.domain.resampleRoute
import com.dailyactive.domain.withGhostResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GhostTest {
    private val step = 0.001 // about 111 m of latitude

    /** A straight run north from (14, 121): [count] points, [secondsPerLeg] each. */
    private fun northRun(count: Int = 11, secondsPerLeg: Double = 30.0) =
        (0 until count).map { GhostSample(14.0 + it * step, 121.0, if (it == 0) 0.0 else secondsPerLeg) }

    private fun at(lat: Double, lon: Double = 121.0) = RouteCoordinate(lat, lon)
    private val legM = haversine(14.0, 121.0, 14.001, 121.0)

    @Test fun routeTimesInterpolateBetweenPoints() {
        val route = GhostRoute.of(northRun())!!
        assertEquals(10 * legM, route.lengthM, 0.5)
        assertEquals(300.0, route.totalSec, 1e-9)
        assertEquals(0.0, route.timeAt(0.0), 1e-9)
        assertEquals(45.0, route.timeAt(legM * 1.5), 1e-6)
        assertEquals(300.0, route.timeAt(route.lengthM + 50), 1e-9)
        val mid = route.positionAt(45.0)
        assertEquals(14.0015, mid.lat, 1e-9)
        // The ghost waits at the finish.
        assertEquals(route.points.last().coordinate, route.positionAt(10_000.0))
        assertEquals(route.start, route.positionAt(-5.0))
    }

    @Test fun routeStretchesToTheSessionTimeAndMergesStandingPoints() {
        val samples = northRun(3).toMutableList()
        // Standing still for 20 s: no new place, but the time still counts.
        samples.add(2, GhostSample(14.001, 121.0, 20.0))
        val route = GhostRoute.of(samples)!!
        assertEquals(3, route.points.size)
        assertEquals(50.0, route.points[1].atSec, 1e-9)
        val stretched = GhostRoute.of(northRun(3), durationSec = 120)!!
        assertEquals(120.0, stretched.totalSec, 1e-9)
        // A session time shorter than the legs never squeezes them.
        assertEquals(60.0, GhostRoute.of(northRun(3), durationSec = 10)!!.totalSec, 1e-9)
    }

    @Test fun routeNeedsTwoPlacesAndSomeTime() {
        assertNull(GhostRoute.of(emptyList()))
        assertNull(GhostRoute.of(listOf(GhostSample(14.0, 121.0, 0.0))))
        assertNull(GhostRoute.of(listOf(GhostSample(14.0, 121.0, 0.0), GhostSample(14.0, 121.0, 10.0))))
        assertNull(GhostRoute.of(northRun(3, secondsPerLeg = 0.0)))
        assertNull(GhostRoute.of(listOf(GhostSample(95.0, 121.0, 0.0), GhostSample(14.0, 121.0, 10.0))))
    }

    @Test fun aheadAndBehindAtTheSameDistance() {
        val tracker = GhostTracker(GhostRoute.of(northRun())!!)
        val start = tracker.update(at(14.0), 0.0, 0.0, paused = false)
        assertEquals(GhostStatus.RACING, start.status)
        assertEquals(0, start.deltaSec)
        // Half way (555 m) in 120 s; the ghost took 150 s to get there.
        val ahead = tracker.update(at(14.005), 5 * legM, 120.0, paused = false)
        assertEquals(GhostStatus.RACING, ahead.status)
        assertEquals(-30, ahead.deltaSec)
        assertTrue(ahead.ahead)
        // The ghost is where it was 120 s in: 4 legs along.
        assertEquals(14.004, ahead.ghost!!.lat, 1e-9)
        val behind = tracker.update(at(14.006), 6 * legM, 200.0, paused = false)
        assertEquals(20, behind.deltaSec)
        assertFalse(behind.ahead)
    }

    @Test fun theRaceClockStartsAtTheRouteStart() {
        val tracker = GhostTracker(GhostRoute.of(northRun())!!)
        // Walking to the start from 400 m south: not on the route, nothing to compare.
        assertEquals(GhostStatus.WAITING, tracker.update(at(13.9964), 0.0, 0.0, false).status)
        assertNull(tracker.update(at(13.9964), 0.0, 0.0, false).ghost)
        val locked = tracker.update(at(14.0), 400.0, 300.0, false)
        assertEquals(GhostStatus.RACING, locked.status)
        assertEquals(0, locked.deltaSec)
        assertEquals(300.0, tracker.lockOffsetSec!!, 1e-6)
        // One leg in 30 s more: level, though 330 s have passed.
        assertEquals(0, tracker.update(at(14.001), 400.0 + legM, 330.0, false).deltaSec)
    }

    @Test fun aRaceNeverStartsHalfway() {
        val tracker = GhostTracker(GhostRoute.of(northRun())!!)
        // Joining the route at 555 m isn't the start, so the race waits.
        assertEquals(GhostStatus.WAITING, tracker.update(at(14.005), 0.0, 10.0, false).status)
        assertFalse(tracker.started)
    }

    @Test fun offRouteKeepsTheLastGapAndRejoins() {
        val tracker = GhostTracker(GhostRoute.of(northRun())!!)
        tracker.update(at(14.0), 0.0, 0.0, false)
        tracker.update(at(14.002), 2 * legM, 50.0, false)
        val east = at(14.003, 121.003) // about 320 m off the line
        var reading: GhostReading? = null
        repeat(GHOST_OFF_ROUTE_MISSES - 1) {
            reading = tracker.update(east, 2 * legM + 300, 60.0 + it, false)
            assertEquals("one bad fix shouldn't flag it", GhostStatus.RACING, reading!!.status)
        }
        reading = tracker.update(east, 2 * legM + 300, 70.0, false)
        assertEquals(GhostStatus.OFF_ROUTE, reading!!.status)
        assertEquals(-10, reading!!.deltaSec)
        assertNotNull(reading!!.ghost)
        // Far outside the route's box it's off route too, without searching it.
        assertEquals(GhostStatus.OFF_ROUTE, tracker.update(at(15.0, 122.0), 50_000.0, 80.0, false).status)
        val back = tracker.update(at(14.004), 4 * legM + 300, 140.0, false)
        assertEquals(GhostStatus.RACING, back.status)
        assertEquals(20, back.deltaSec)
    }

    @Test fun pausesHoldTheGap() {
        val tracker = GhostTracker(GhostRoute.of(northRun())!!)
        assertEquals(GhostStatus.WAITING, tracker.update(at(14.0), 0.0, 0.0, paused = true).status)
        tracker.update(at(14.0), 0.0, 0.0, false)
        tracker.update(at(14.003), 3 * legM, 80.0, false)
        val paused = tracker.update(at(14.003), 3 * legM, 80.0, paused = true)
        assertEquals(GhostStatus.PAUSED, paused.status)
        assertEquals(-10, paused.deltaSec)
    }

    @Test fun finishingEndsTheRace() {
        val tracker = GhostTracker(GhostRoute.of(northRun())!!)
        tracker.update(at(14.0), 0.0, 0.0, false)
        tracker.update(at(14.005), 5 * legM, 140.0, false)
        val done = tracker.update(at(14.0099), 10 * legM, 290.0, false)
        assertEquals(GhostStatus.FINISHED, done.status)
        assertTrue(done.deltaSec!! < 0)
        // It stays finished, with the same gap, whatever comes next.
        val after = tracker.update(at(14.02), 12 * legM, 400.0, false)
        assertEquals(GhostStatus.FINISHED, after.status)
        assertEquals(done.deltaSec, after.deltaSec)
        assertEquals(done.deltaSec, ghostSpokenGap(done))
    }

    @Test fun outAndBackFollowsThePassThatIsDue() {
        // Out 5 legs north and back 5 legs south along the same line: a place is passed twice.
        val out = (0..5).map { GhostSample(14.0 + it * step, 121.0, if (it == 0) 0.0 else 30.0) }
        val back = (4 downTo 0).map { GhostSample(14.0 + it * step, 121.0, 30.0) }
        val tracker = GhostTracker(GhostRoute.of(out + back)!!)
        tracker.update(at(14.0), 0.0, 0.0, false)
        var meters = 0.0
        for (i in 1..5) {
            meters += legM
            tracker.update(at(14.0 + i * step), meters, i * 30.0, false)
        }
        meters += legM
        // At 14.004 again, on the way back: 6 legs along, not 4.
        val returning = tracker.update(at(14.004), meters, 180.0, false)
        assertEquals(6 * legM, returning.alongM, 1.0)
        assertEquals(0, returning.deltaSec)
        for (i in 3 downTo 0) {
            meters += legM
            tracker.update(at(14.0 + i * step), meters, 180.0 + (4 - i) * 30.0, false)
        }
        assertEquals(GhostStatus.FINISHED, tracker.update(at(14.0), meters, 300.0, false).status)
    }

    @Test fun aLoopDoesNotFinishAtTheStart() {
        // A square loop that ends where it starts.
        val corners = listOf(at(14.0), at(14.002), at(14.002, 121.002), at(14.0, 121.002), at(14.0))
        val samples = corners.mapIndexed { i, c -> GhostSample(c.lat, c.lon, if (i == 0) 0.0 else 60.0) }
        val tracker = GhostTracker(GhostRoute.of(samples)!!)
        val start = tracker.update(at(14.0), 0.0, 0.0, false)
        assertEquals(GhostStatus.RACING, start.status)
        assertTrue(start.alongM < 50)
    }

    @Test fun aRestartedRaceFindsItsPlaceFromTheDistanceRecorded() {
        val route = GhostRoute.of(northRun())!!
        val tracker = GhostTracker(route)
        tracker.restore(offsetSec = 20.0)
        assertTrue(tracker.started)
        // 7 legs recorded, 230 s on the clock, 210 s of race: the ghost took 210 s too.
        val reading = tracker.update(at(14.007), 7 * legM, 230.0, false)
        assertEquals(GhostStatus.RACING, reading.status)
        assertEquals(7 * legM, reading.alongM, 1.0)
        assertEquals(0, reading.deltaSec)
    }

    private fun candidate(id: Long, seconds: Int, route: List<RouteCoordinate>, type: String = "jogging", startAt: Long = id) =
        GhostCandidate(id, type, startAt, seconds, 1_000.0, route.first(), resampleRoute(route))

    private val north = (0..10).map { at(14.0 + it * step) }
    private val east = (0..10).map { at(14.0, 121.0 + it * step) }

    @Test fun theTrailOpponentIsTheFastestOnThatTrail() {
        val candidates = listOf(
            candidate(1, 600, north),
            candidate(2, 540, north),
            candidate(3, 400, east),
            candidate(4, 300, north, type = "hiking"),
            candidate(5, 0, north),
        )
        assertEquals(2L, fastestOnTrail(north, "jogging", candidates)?.sessionId)
        assertNull(fastestOnTrail(north, "cycling", candidates))
        assertNull(fastestOnTrail(emptyList(), "jogging", candidates))
        // A tie goes to the earlier session.
        val tie = listOf(candidate(7, 500, north, startAt = 20), candidate(8, 500, north, startAt = 10))
        assertEquals(8L, fastestOnTrail(north, "jogging", tie)?.sessionId)
    }

    @Test fun theNearbyOfferIsTheMostRunRoutesBest() {
        val candidates = listOf(
            candidate(1, 600, north),
            candidate(2, 650, north),
            candidate(3, 620, north),
            candidate(4, 300, east),
            candidate(5, 200, east, type = "cycling"),
        )
        // North was run three times, east once: the offer is north's best.
        assertEquals(1L, nearbyOpponent(at(14.0), "jogging", candidates)?.sessionId)
        assertEquals(5L, nearbyOpponent(at(14.0), "cycling", candidates)?.sessionId)
        // Nothing starts 2 km away.
        assertNull(nearbyOpponent(at(14.02), "jogging", candidates))
        assertNull(nearbyOpponent(at(14.0), "jogging", emptyList()))
        // Equal counts go to the route run most recently.
        val even = listOf(candidate(1, 600, north, startAt = 1), candidate(2, 300, east, startAt = 2))
        assertEquals(2L, nearbyOpponent(at(14.0), "jogging", even)?.sessionId)
    }

    @Test fun resultsRoundTripAndSkipBadEntries() {
        val results = listOf(
            GhostResult(10, 3, -72, true, 2_400.0),
            GhostResult(11, 3, 41, false, 1_200.4),
        )
        val decoded = decodeGhostResults(encodeGhostResults(results))
        assertEquals(results[0], decoded[0])
        assertEquals(1_200.0, decoded[1].meters, 1e-9)
        assertEquals(41, decoded[1].deltaSec)
        assertTrue(decodeGhostResults(null).isEmpty())
        assertTrue(decodeGhostResults("").isEmpty())
        assertEquals(1, decodeGhostResults("x;1,2,3;5,6,-7,1,100;5,6,7,2,100;5,6,7,1,-3").size)
        val replaced = withGhostResult(results, GhostResult(10, 4, 5, true, 2_400.0))
        assertEquals(2, replaced.size)
        assertEquals(4L, replaced.last { it.sessionId == 10L }.opponentId)
        val many = (1..300L).fold(emptyList<GhostResult>()) { all, id -> withGhostResult(all, GhostResult(id, 1, 0, true, 0.0)) }
        assertEquals(200, many.size)
        assertEquals(101L, many.first().sessionId)
    }

    @Test fun onlyARaceInProgressIsSpoken() {
        assertNull(ghostSpokenGap(null))
        assertNull(ghostSpokenGap(GhostReading(GhostStatus.WAITING)))
        assertNull(ghostSpokenGap(GhostReading(GhostStatus.OFF_ROUTE, 12)))
        assertNull(ghostSpokenGap(GhostReading(GhostStatus.PAUSED, 12)))
        assertEquals(-20, ghostSpokenGap(GhostReading(GhostStatus.RACING, -20)))
    }
}

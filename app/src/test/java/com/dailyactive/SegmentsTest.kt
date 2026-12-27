package com.dailyactive

import com.dailyactive.domain.EffortTime
import com.dailyactive.domain.Medal
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.TimedPoint
import com.dailyactive.domain.averageGrade
import com.dailyactive.domain.climb
import com.dailyactive.domain.effortRanks
import com.dailyactive.domain.effortTrend
import com.dailyactive.domain.formatGrade
import com.dailyactive.domain.formatSegmentPace
import com.dailyactive.domain.formatSegmentSpeed
import com.dailyactive.domain.matchSegment
import com.dailyactive.domain.medalFor
import com.dailyactive.domain.rankEfforts
import com.dailyactive.domain.routeDistances
import com.dailyactive.domain.segmentBox
import com.dailyactive.domain.selectRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.math.cos
import kotlin.random.Random

class SegmentsTest {
    private val lat0 = 10.3157
    private val lon0 = 123.8854
    private val perDegree = 111_195.0
    private val t0 = 1_700_000_000_000L

    /** A coordinate [east] and [north] meters from the origin. */
    private fun at(east: Double, north: Double) =
        RouteCoordinate(lat0 + north / perDegree, lon0 + east / (perDegree * cos(Math.toRadians(lat0))))

    /** Walks [legs] of (east, north) targets from the origin at [speed] m/s, a point every [step] meters. */
    private fun track(vararg legs: Pair<Double, Double>, speed: Double = 1.0, step: Double = 5.0, jitter: Double = 0.0): List<TimedPoint> {
        val random = Random(7)
        val out = mutableListOf<TimedPoint>()
        var x = 0.0
        var y = 0.0
        var seconds = 0.0
        fun add() {
            val c = at(x + random.nextDouble(-jitter, jitter.coerceAtLeast(1e-9)), y + random.nextDouble(-jitter, jitter.coerceAtLeast(1e-9)))
            out += TimedPoint(c.lat, c.lon, t0 + (seconds * 1000).toLong())
        }
        add()
        for ((tx, ty) in legs) {
            val dx = tx - x
            val dy = ty - y
            val length = kotlin.math.hypot(dx, dy)
            val count = kotlin.math.ceil(length / step).toInt()
            val sx = x
            val sy = y
            for (i in 1..count) {
                val f = i.toDouble() / count
                x = sx + dx * f
                y = sy + dy * f
                seconds += length / count / speed
                add()
            }
        }
        return out
    }

    private fun line(fromEast: Double, toEast: Double, north: Double = 0.0, step: Double = 10.0) =
        generateSequence(fromEast) { it + step }.takeWhile { it <= toEast + 1e-9 }.map { at(it, north) }.toList()

    @Test fun timesOnePassFromStartToEnd() {
        val matches = matchSegment(line(100.0, 600.0), track(1000.0 to 0.0))
        assertEquals(1, matches.size)
        assertEquals(500.0, matches.single().seconds, 1.0)
        assertEquals((t0 + 100_000).toDouble(), matches.single().startMs.toDouble(), 1_000.0)
    }

    @Test fun theOtherDirectionNeverMatches() {
        val reversed = track(1000.0 to 0.0).let { forward ->
            forward.reversed().mapIndexed { i, p -> p.copy(timeMs = t0 + i * 5_000L) }
        }
        assertTrue(matchSegment(line(100.0, 600.0), reversed).isEmpty())
    }

    @Test fun countsEveryPassInOneSession() {
        // East along the road, back west on a street 120 m north, then east along the road again.
        val laps = track(1000.0 to 0.0, 1000.0 to 120.0, 0.0 to 120.0, 0.0 to 0.0, 1000.0 to 0.0)
        val matches = matchSegment(line(100.0, 600.0), laps)
        assertEquals(2, matches.size)
        matches.forEach { assertEquals(500.0, it.seconds, 1.0) }
        assertTrue(matches[0].endMs < matches[1].startMs)
    }

    @Test fun leavingTheCorridorBreaksTheEffort() {
        // A 150 m detour 80 m off the line in the middle of a 500 m segment.
        val detour = track(275.0 to 0.0, 275.0 to 80.0, 425.0 to 80.0, 425.0 to 0.0, 1000.0 to 0.0)
        assertTrue(matchSegment(line(100.0, 600.0), detour).isEmpty())
    }

    @Test fun aShortWobbleStillCounts() {
        // 80 m of a 500 m segment taken 35 m to the side: only a few sampled points fall outside.
        val wobble = track(300.0 to 0.0, 300.0 to 35.0, 380.0 to 35.0, 380.0 to 0.0, 1000.0 to 0.0)
        assertEquals(1, matchSegment(line(100.0, 600.0), wobble).size)
    }

    @Test fun stoppingShortOfTheEndIsNoEffort() {
        assertTrue(matchSegment(line(100.0, 600.0), track(560.0 to 0.0, 560.0 to 300.0)).isEmpty())
    }

    @Test fun startingPastTheStartIsNoEffort() {
        val late = track(0.0 to 200.0, 160.0 to 200.0, 160.0 to 0.0, 1000.0 to 0.0)
        assertTrue(matchSegment(line(100.0, 600.0), late).isEmpty())
    }

    @Test fun farAwayRoutesAreSkippedByTheBoundingBox() {
        val far = track(1000.0 to 0.0).map { it.copy(lat = it.lat + 1.0) }
        assertTrue(matchSegment(line(100.0, 600.0), far).isEmpty())
        val box = segmentBox(line(100.0, 600.0))!!
        assertTrue(box.expanded(30.0).intersects(box))
        assertTrue(!box.contains(lat0 + 1, lon0))
    }

    @Test fun noisyGpsStillTimesTheEffort() {
        // A fix every 10 m, each up to 5 m off in any direction.
        val noisy = track(1000.0 to 0.0, step = 10.0, jitter = 5.0)
        val matches = matchSegment(line(100.0, 600.0), noisy)
        assertEquals(1, matches.size)
        assertEquals(500.0, matches.single().seconds, 15.0)
    }

    @Test fun sparseFixesAreInterpolated() {
        // A ride at 10 m/s with a fix every 45 m: the start and end fall between fixes.
        val ride = track(2000.0 to 0.0, speed = 10.0, step = 45.0)
        val matches = matchSegment(line(130.0, 1230.0), ride)
        assertEquals(1, matches.size)
        assertEquals(110.0, matches.single().seconds, 1.0)
    }

    @Test fun aLoopSegmentCountsEachLap() {
        val loop = listOf(at(0.0, 0.0), at(300.0, 0.0), at(300.0, 200.0), at(0.0, 200.0), at(0.0, 0.0))
        val square = arrayOf(300.0 to 0.0, 300.0 to 200.0, 0.0 to 200.0, 0.0 to 0.0)
        val matches = matchSegment(loop, track(*square, *square))
        assertEquals(2, matches.size)
        matches.forEach { assertEquals(1000.0, it.seconds, 2.0) }
    }

    @Test fun gapsWithoutTimesAreIgnored() {
        val untimed = track(1000.0 to 0.0).map { it.copy(timeMs = 0) }
        assertTrue(matchSegment(line(100.0, 600.0), untimed).isEmpty())
        assertTrue(matchSegment(line(100.0, 600.0), emptyList()).isEmpty())
        assertTrue(matchSegment(listOf(at(0.0, 0.0)), track(100.0 to 0.0)).isEmpty())
    }

    @Test fun aSegmentMadeFromASessionMatchesThatSession() {
        val route = track(800.0 to 0.0, 800.0 to 400.0, speed = 2.0)
        val distances = routeDistances(route)
        assertEquals(1200.0, distances.last(), 1.0)
        val picked = selectRoute(route, distances, 250.0, 1050.0)!!
        assertEquals(800.0, picked.distanceM, 1e-6)
        assertTrue(picked.longEnough)
        val matches = matchSegment(picked.points, route)
        assertEquals(1, matches.size)
        assertEquals(400.0, matches.single().seconds, 1.0)
    }

    @Test fun selectionInterpolatesItsEndsAndClimb() {
        val hill = track(400.0 to 0.0, step = 10.0).mapIndexed { i, p -> p.copy(altitude = 20.0 + i) }
        val distances = routeDistances(hill)
        val picked = selectRoute(hill, distances, 105.0, 305.0)!!
        assertEquals(200.0, picked.distanceM, 1e-6)
        assertEquals(at(105.0, 0.0).lon, picked.start.lon, 1e-6)
        assertEquals(at(305.0, 0.0).lon, picked.end.lon, 1e-6)
        assertEquals(20.0, picked.elevationGainM!!, 0.1)
        assertEquals(20.0, picked.elevationDeltaM!!, 0.1)
        assertEquals(10.0, averageGrade(picked.elevationDeltaM, picked.distanceM)!!, 0.1)
        val short = selectRoute(hill, distances, 0.0, 150.0)!!
        assertTrue(!short.longEnough)
        // Handles past the ends are clamped to the route.
        assertEquals(400.0, selectRoute(hill, distances, -50.0, 900.0)!!.distanceM, 1.0)
        assertNull(selectRoute(hill.take(1), DoubleArray(1), 0.0, 10.0))
    }

    @Test fun withoutAltitudeThereIsNoClimbOrGrade() {
        val flat = track(400.0 to 0.0)
        val picked = selectRoute(flat, routeDistances(flat), 0.0, 300.0)!!
        assertNull(picked.elevationGainM)
        assertNull(averageGrade(picked.elevationDeltaM, picked.distanceM))
    }

    @Test fun climbIgnoresSmallWobbles() {
        assertEquals(0.0, climb(listOf(10.0, 11.0, 10.0, 12.0, 10.5)), 1e-9)
        assertEquals(20.0, climb(listOf(10.0, 20.0, 15.0, 25.0)), 1e-9)
        assertEquals(0.0, climb(emptyList()), 1e-9)
    }

    @Test fun leaderboardRanksFastestFirstAndHandsOutMedals() {
        val efforts = listOf(
            EffortTime(1, 300.0, 1_000),
            EffortTime(2, 280.0, 2_000),
            EffortTime(3, 280.0, 3_000),
            EffortTime(4, 320.0, 4_000),
        )
        assertEquals(listOf(2L, 3L, 1L, 4L), rankEfforts(efforts).map { it.id })
        val ranks = effortRanks(efforts)
        assertEquals(1, ranks[2L])
        assertEquals(4, ranks[4L])
        assertEquals(Medal.Gold, medalFor(1))
        assertEquals(Medal.Silver, medalFor(2))
        assertEquals(Medal.Bronze, medalFor(3))
        assertNull(medalFor(4))
    }

    @Test fun trendRisesAsEffortsGetFaster() {
        val trend = effortTrend(listOf(EffortTime(1, 300.0, 3), EffortTime(2, 400.0, 1), EffortTime(3, 350.0, 2)))
        assertEquals(listOf(0f, 0.5f, 1f), trend)
        assertEquals(listOf(0.5f), effortTrend(listOf(EffortTime(1, 300.0, 1))))
        assertTrue(effortTrend(emptyList()).isEmpty())
    }

    @Test fun formatsPaceSpeedAndGrade() {
        val locale = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try {
            assertEquals("5:00 /km", formatSegmentPace(1000.0, 300.0, miles = false))
            assertEquals("36.0 km/h", formatSegmentSpeed(1000.0, 100.0, miles = false))
            assertEquals("+4.2%", formatGrade(4.2))
            assertEquals("-1.0%", formatGrade(-1.0))
            assertNull(formatSegmentPace(0.0, 300.0, miles = true))
            assertNotNull(formatSegmentSpeed(1609.344, 360.0, miles = true))
        } finally {
            Locale.setDefault(locale)
        }
    }
}

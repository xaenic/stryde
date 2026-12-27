package com.dailyactive

import com.dailyactive.domain.MatchRank
import com.dailyactive.domain.MatchedEffort
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.RouteSummary
import com.dailyactive.domain.englishOrdinal
import com.dailyactive.domain.haversine
import com.dailyactive.domain.matchCandidates
import com.dailyactive.domain.matchDelta
import com.dailyactive.domain.matchRank
import com.dailyactive.domain.matchingRoutes
import com.dailyactive.domain.rankEfforts
import com.dailyactive.domain.resampleRoute
import com.dailyactive.domain.routeSummary
import com.dailyactive.domain.routesSimilar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchedActivitiesTest {
    /** About 1.1 m per 0.00001°: a straight line north from (14, 121), [steps] points [stepDeg] apart. */
    private fun north(steps: Int = 40, stepDeg: Double = 0.0005, lon: Double = 121.0, lat: Double = 14.0) =
        (0..steps).map { RouteCoordinate(lat + it * stepDeg, lon) }

    /** A loop: north then east then back south then west. */
    private fun loop(offsetLon: Double = 0.0): List<RouteCoordinate> {
        val side = 20
        val d = 0.0005
        val out = mutableListOf<RouteCoordinate>()
        for (i in 0..side) out += RouteCoordinate(14.0 + i * d, 121.0 + offsetLon)
        for (i in 1..side) out += RouteCoordinate(14.0 + side * d, 121.0 + offsetLon + i * d)
        for (i in 1..side) out += RouteCoordinate(14.0 + (side - i) * d, 121.0 + offsetLon + side * d)
        for (i in 1..side) out += RouteCoordinate(14.0, 121.0 + offsetLon + (side - i) * d)
        return out
    }

    private fun length(points: List<RouteCoordinate>) =
        points.zipWithNext().sumOf { (a, b) -> haversine(a.lat, a.lon, b.lat, b.lon) }

    private fun summary(id: Long, points: List<RouteCoordinate>, typeId: String = "jogging", meters: Double = length(points)) =
        routeSummary(id, typeId, meters, points)!!

    @Test fun resamplingSpacesPointsEvenlyAndKeepsTheEnds() {
        // Uneven input: a dense first half, one long hop at the end.
        val points = (0..20).map { RouteCoordinate(14.0 + it * 0.0001, 121.0) } + RouteCoordinate(14.004, 121.0)
        val resampled = resampleRoute(points, 50)
        assertEquals(50, resampled.size)
        assertEquals(points.first(), resampled.first())
        assertEquals(points.last().lat, resampled.last().lat, 1e-9)
        val gaps = resampled.zipWithNext().map { (a, b) -> haversine(a.lat, a.lon, b.lat, b.lon) }
        assertTrue(gaps.max() - gaps.min() < 0.5)
        assertEquals(1, resampleRoute(listOf(RouteCoordinate(1.0, 1.0)), 50).size)
    }

    @Test fun sameRouteMatchesEvenWithGpsNoise() {
        val a = resampleRoute(loop())
        val noisy = loop().mapIndexed { i, p -> RouteCoordinate(p.lat + if (i % 2 == 0) 0.00012 else -0.00012, p.lon) }
        assertTrue(routesSimilar(a, resampleRoute(noisy)))
        // The same loop 400 m to the east is a different route.
        assertFalse(routesSimilar(a, resampleRoute(loop(offsetLon = 0.0037))))
    }

    @Test fun anOutAndBackDoesNotMatchALoopWithTheSameEnds() {
        val loop = loop()
        val outAndBack = north(steps = 40, stepDeg = 0.0005).let { it + it.reversed().drop(1) }
        assertFalse(routesSimilar(resampleRoute(loop), resampleRoute(outAndBack)))
    }

    @Test fun prefilterNeedsTheSameTypeEndsAndDistance() {
        val route = loop()
        val target = summary(1, route)
        val same = summary(2, route)
        val otherType = summary(3, route, typeId = "cycling")
        val tooLong = summary(4, route, meters = target.distanceM * 1.2)
        val withinTen = summary(5, route, meters = target.distanceM * 1.09)
        // Starts 300 m away.
        val shifted = summary(6, route.map { RouteCoordinate(it.lat + 0.0027, it.lon) })
        // Same start, finishes 200 m short.
        val shortEnd = summary(7, route.dropLast(4), meters = target.distanceM)
        val candidates = matchCandidates(target, listOf(target, same, otherType, tooLong, withinTen, shifted, shortEnd))
        assertEquals(setOf(2L, 5L), candidates.map { it.sessionId }.toSet())
    }

    @Test fun prefilterIsCappedAndClosestStartsComeFirst() {
        val route = loop()
        val target = summary(0, route)
        val others = (1L..1000L).map { id ->
            val nudge = (id % 10) * 0.00001
            summary(id, route.map { RouteCoordinate(it.lat + nudge, it.lon) }, meters = target.distanceM)
        }
        val candidates = matchCandidates(target, others, limit = 120)
        assertEquals(120, candidates.size)
        assertTrue(candidates.take(50).all { it.sessionId % 10 == 0L || it.sessionId % 10 == 1L })
    }

    @Test fun matchingRoutesRunsTheFullCompareOnlyOnCandidates() {
        val route = loop()
        val target = summary(1, route)
        val farLoop = loop(offsetLon = 0.0037)
        // Starts and ends where the target does but wanders 400 m east in the middle.
        val detour = route.mapIndexed { i, p -> if (i in 25..55) RouteCoordinate(p.lat, p.lon + 0.0037) else p }
        val routes = mapOf(2L to route, 3L to detour, 4L to farLoop)
        val candidates = matchCandidates(target, listOf(summary(2, route), summary(3, detour, meters = target.distanceM), summary(4, farLoop)))
        val asked = mutableListOf<Long>()
        val matches = matchingRoutes(route, candidates) { id -> asked += id; routes.getValue(id) }
        assertEquals(listOf(2L), matches)
        assertFalse(4L in asked)
    }

    @Test fun routeSummaryNeedsAPathWithLength() {
        assertNull(routeSummary(1, "jogging", 100.0, listOf(RouteCoordinate(14.0, 121.0))))
        assertNull(routeSummary(1, "jogging", 0.0, north()))
    }

    private val efforts = listOf(
        MatchedEffort(1, startAt = 100, durationSec = 1_500, distanceM = 5_000.0),
        MatchedEffort(2, startAt = 200, durationSec = 1_400, distanceM = 4_800.0),
        MatchedEffort(3, startAt = 300, durationSec = 1_600, distanceM = 5_200.0),
        MatchedEffort(4, startAt = 50, durationSec = 1_500, distanceM = 5_000.0),
    )

    @Test fun rankingByTimeAndBySpeed() {
        assertEquals(listOf(2L, 4L, 1L, 3L), rankEfforts(efforts, bySpeed = false).map { it.sessionId })
        // 3: 3.25 m/s, 2: 3.43, 1 and 4: 3.33 (4 is earlier).
        assertEquals(listOf(2L, 4L, 1L, 3L), rankEfforts(efforts, bySpeed = true).map { it.sessionId })
        assertEquals(MatchRank(3, 4), matchRank(efforts, 1, bySpeed = false))
        assertNull(matchRank(efforts, 99, bySpeed = false))
    }

    @Test fun deltasAreSignedSoGreenMeansFaster() {
        val me = efforts[0]
        val slower = matchDelta(efforts[2], me, bySpeed = false)
        assertEquals(100.0, slower.value, 0.0)
        assertFalse(slower.faster)
        val quicker = matchDelta(efforts[1], me, bySpeed = false)
        assertTrue(quicker.faster)
        assertTrue(matchDelta(efforts[3], me, bySpeed = false).same)
        assertTrue(matchDelta(efforts[1], me, bySpeed = true).faster)
        assertFalse(matchDelta(efforts[2], me, bySpeed = true).faster)
    }

    @Test fun englishOrdinals() {
        assertEquals(listOf("1st", "2nd", "3rd", "4th", "11th", "12th", "13th", "21st", "22nd", "101st", "111th"),
            listOf(1, 2, 3, 4, 11, 12, 13, 21, 22, 101, 111).map(::englishOrdinal))
    }
}

class MatchedFormatTest {
    @Test fun elapsedAndDeltas() {
        org.junit.Assert.assertEquals("25:03", com.dailyactive.domain.formatElapsed(1_503))
        org.junit.Assert.assertEquals("1:02:03", com.dailyactive.domain.formatElapsed(3_723))
        org.junit.Assert.assertEquals("+0:53", com.dailyactive.domain.formatTimeDelta(53))
        org.junit.Assert.assertEquals("−1:05", com.dailyactive.domain.formatTimeDelta(-65))
        org.junit.Assert.assertEquals("±0:00", com.dailyactive.domain.formatTimeDelta(0))
        val locale = java.util.Locale.getDefault()
        java.util.Locale.setDefault(java.util.Locale.US)
        try {
            org.junit.Assert.assertEquals("+3.6 km/h", com.dailyactive.domain.formatSpeedDelta(1.0, miles = false))
            org.junit.Assert.assertEquals("−2.2 mi/h", com.dailyactive.domain.formatSpeedDelta(-1.0, miles = true))
        } finally {
            java.util.Locale.setDefault(locale)
        }
    }
}

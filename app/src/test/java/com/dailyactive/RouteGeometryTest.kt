package com.dailyactive

import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.RouteVertex
import com.dailyactive.domain.TrailMatcher
import com.dailyactive.domain.offlineTiles
import com.dailyactive.domain.routeBounds
import com.dailyactive.domain.routeSections
import com.dailyactive.domain.simplifyRoute
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class RouteGeometryTest {
    @Test fun fitsAntimeridianAndHandlesSingleFix() {
        val west = RouteCoordinate(5.0, 179.8)
        val east = RouteCoordinate(5.1, -179.7)
        val bounds = routeBounds(listOf(west, east))!!
        val camera = bounds.fit(400, 300, 40, 256, 17.0)
        assertEquals(0.5, bounds.east - bounds.west, 1e-6)
        assertTrue(abs(camera.center.lon) > 179.8)
        assertTrue(camera.zoom > 8)
        assertTrue(bounds.fit(400, 300, 90, 256, 17.0).zoom < camera.zoom)
        assertEquals(17.0, routeBounds(listOf(west))!!.fit(400, 300, 40, 256, 17.0).zoom, 1e-6)
        assertNull(routeBounds(emptyList()))
    }

    @Test fun splitsRecordingGapsAndSimplifiesWithinSections() {
        val a = RouteCoordinate(0.0, 0.0)
        val b = RouteCoordinate(0.0, 0.001)
        val c = RouteCoordinate(0.0, 0.002)
        val d = RouteCoordinate(0.001, 0.003)
        val sections = routeSections(listOf(RouteVertex(a, false), RouteVertex(b, true), RouteVertex(c, true), RouteVertex(d, false)))
        assertEquals(listOf(listOf(a, b, c), listOf(d)), sections)
        assertEquals(listOf(a, c), simplifyRoute(sections.first(), 4.0))
        assertEquals(listOf(a, b, d), simplifyRoute(listOf(a, b, d), 4.0))
    }

    @Test fun reportsProgressAndRetainsItOffRouteWithoutCountingGaps() {
        val a = RouteCoordinate(0.0, 0.0)
        val b = RouteCoordinate(0.0, 0.001)
        val c = RouteCoordinate(0.0, 0.01)
        val d = RouteCoordinate(0.0, 0.011)
        val matcher = TrailMatcher(listOf(listOf(a, b), listOf(c, d)))
        assertEquals(222.4, matcher.lengthM, 0.2)
        val first = matcher.match(RouteCoordinate(0.0, 0.0005), null, 0.0)
        assertEquals(55.6, first.meters, 0.1)
        assertFalse(first.offRoute)
        val lost = matcher.match(RouteCoordinate(0.001, 0.0006), first, 15.0)
        assertTrue(lost.offRoute)
        assertEquals(first.meters, lost.meters, 0.0)
        val resumed = matcher.match(RouteCoordinate(0.0, 0.0104), first, 100.0)
        assertEquals(155.7, resumed.meters, 0.2)
    }

    @Test fun aLoopMatchesTheNearbyLegAtItsCrossing() {
        val start = RouteCoordinate(0.0, 0.0)
        val matcher = TrailMatcher(listOf(listOf(
            start, RouteCoordinate(0.0, 0.002), RouteCoordinate(0.002, 0.002),
            RouteCoordinate(0.002, 0.0), start,
        )))
        val beginning = matcher.match(start, null, 0.0)
        val end = matcher.match(start, com.dailyactive.domain.TrailProgress(matcher.lengthM - 50), 50.0)
        assertEquals(0.0, beginning.meters, 0.0)
        assertEquals(matcher.lengthM, end.meters, 0.01)
    }

    @Test fun boundedTileCoverageWrapsAndRejectsLargeAreas() {
        val across = routeBounds(listOf(RouteCoordinate(0.0, 179.999), RouteCoordinate(0.0, -179.999)))!!
        val tiles = across.offlineTiles(16, 256)!!
        assertEquals(setOf(0, 65535), tiles.filter { it.zoom == 16 }.map { it.x }.toSet())
        assertEquals(tiles.distinct(), tiles)
        val large = routeBounds(listOf(RouteCoordinate(20.0, 100.0), RouteCoordinate(-20.0, 120.0)))!!
        assertNull(large.offlineTiles(16, 256))
    }
}

package com.dailyactive

import com.dailyactive.domain.MAX_ROUTE_WAYPOINTS
import com.dailyactive.domain.ROUTE_HISTORY_LIMIT
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.RouteHistory
import com.dailyactive.domain.RouteVertex
import com.dailyactive.domain.ScreenPoint
import com.dailyactive.domain.closeLoop
import com.dailyactive.domain.deleteWaypoint
import com.dailyactive.domain.estimateTrail
import com.dailyactive.domain.haversine
import com.dailyactive.domain.insertWaypoint
import com.dailyactive.domain.isLoop
import com.dailyactive.domain.legAt
import com.dailyactive.domain.moveWaypoint
import com.dailyactive.domain.outAndBack
import com.dailyactive.domain.plannedVertices
import com.dailyactive.domain.routeLength
import com.dailyactive.domain.routeSections
import com.dailyactive.domain.waypointAt
import com.dailyactive.domain.waypointsOf
import com.dailyactive.domain.withWaypoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteBuilderTest {
    private val a = RouteCoordinate(14.0, 121.0)
    private val b = RouteCoordinate(14.01, 121.0)
    private val c = RouteCoordinate(14.01, 121.01)
    private val d = RouteCoordinate(14.0, 121.01)

    @Test fun waypointsAddMoveInsertAndDelete() {
        val route = emptyList<RouteCoordinate>().withWaypoint(a).withWaypoint(c)
        assertEquals(listOf(a, c), route)
        assertEquals(listOf(a, b, c), route.insertWaypoint(1, b))
        assertEquals(listOf(b, a, c), route.insertWaypoint(0, b))
        assertEquals(listOf(a, c, b), route.insertWaypoint(2, b))
        assertEquals(listOf(a, d), route.moveWaypoint(1, d))
        assertEquals(listOf(c), route.deleteWaypoint(0))
        assertEquals(emptyList<RouteCoordinate>(), listOf(a).deleteWaypoint(0))
    }

    @Test fun outOfRangeAndUnusableEditsChangeNothing() {
        val route = listOf(a, b)
        assertSame(route, route.insertWaypoint(5, c))
        assertSame(route, route.moveWaypoint(-1, c))
        assertSame(route, route.deleteWaypoint(2))
        assertSame(route, route.withWaypoint(RouteCoordinate(95.0, 0.0)))
        assertSame(route, route.moveWaypoint(0, RouteCoordinate(0.0, 200.0)))
    }

    @Test fun aRouteStopsGrowingAtTheLimit() {
        val full = List(MAX_ROUTE_WAYPOINTS) { RouteCoordinate(10.0 + it * 0.001, 120.0) }
        assertSame(full, full.withWaypoint(a))
        assertSame(full, full.insertWaypoint(1, a))
    }

    @Test fun closingALoopReturnsToTheStartOnce() {
        val loop = listOf(a, b, c).closeLoop()
        assertEquals(listOf(a, b, c, a), loop)
        assertTrue(loop.isLoop())
        assertSame(loop, loop.closeLoop())
        assertEquals(listOf(a), listOf(a).closeLoop())
        assertEquals(listOf(a, b, a), listOf(a, b).closeLoop())
        assertFalse(listOf(a, b).isLoop())
    }

    @Test fun aLoopStaysClosedWhenItsStartMovesOrGoes() {
        val loop = listOf(a, b, c, a)
        assertEquals(listOf(d, b, c, d), loop.moveWaypoint(0, d))
        assertEquals(listOf(d, b, c, d), loop.moveWaypoint(3, d))
        assertEquals(listOf(a, d, c, a), loop.moveWaypoint(1, d))
        assertEquals(listOf(b, c, b), loop.deleteWaypoint(0))
        assertEquals(listOf(a, c, a), loop.deleteWaypoint(1))
        assertEquals(listOf(b), listOf(a, b, a).deleteWaypoint(0))
    }

    @Test fun outAndBackMirrorsTheWayHome() {
        assertEquals(listOf(a, b, c, b, a), listOf(a, b, c).outAndBack())
        assertEquals(listOf(a), listOf(a).outAndBack())
        val length = routeLength(listOf(a, b, c))
        assertEquals(2 * length, routeLength(listOf(a, b, c).outAndBack()), 1e-6)
    }

    @Test fun distanceIsTheSumOfHaversineLegs() {
        assertEquals(0.0, routeLength(emptyList()), 0.0)
        assertEquals(0.0, routeLength(listOf(a)), 0.0)
        val leg = haversine(a.lat, a.lon, b.lat, b.lon)
        // 0.01° of latitude is about 1.11 km anywhere.
        assertEquals(1112.0, leg, 2.0)
        assertEquals(leg + haversine(b.lat, b.lon, c.lat, c.lon), routeLength(listOf(a, b, c)), 1e-9)
    }

    @Test fun savedVerticesAreOneSectionWithoutRepeats() {
        val vertices = plannedVertices(listOf(a, a, b, c, b, a))
        assertEquals(listOf(a, b, c, b, a), vertices.map { it.coordinate })
        assertFalse(vertices.first().connects)
        assertTrue(vertices.drop(1).all { it.connects })
        assertEquals(1, routeSections(vertices).size)
        assertTrue(plannedVertices(emptyList()).isEmpty())
        // The out-and-back's turn point would be a zero-length leg.
        assertEquals(5, plannedVertices(listOf(a, b, c).outAndBack()).size)
    }

    @Test fun aSavedRouteReopensPointForPoint() {
        val route = listOf(a, b, c, d)
        assertEquals(route, waypointsOf(plannedVertices(route)))
        val recorded = List(2_000) { RouteVertex(RouteCoordinate(14.0 + it * 0.00001, 121.0 + (it % 7) * 0.000001), it > 0) }
        val reopened = waypointsOf(recorded)
        assertTrue(reopened.size <= MAX_ROUTE_WAYPOINTS)
        assertEquals(recorded.first().coordinate, reopened.first())
        assertEquals(recorded.last().coordinate, reopened.last())
    }

    @Test fun touchesFindTheNearestWaypointOrLeg() {
        val screen = listOf(ScreenPoint(0.0, 0.0), ScreenPoint(100.0, 0.0), ScreenPoint(100.0, 100.0))
        assertEquals(1, waypointAt(screen, ScreenPoint(96.0, 3.0), 20.0))
        assertNull(waypointAt(screen, ScreenPoint(50.0, 50.0), 20.0))
        assertEquals(1, legAt(screen, ScreenPoint(50.0, 6.0), 12.0))
        assertEquals(2, legAt(screen, ScreenPoint(104.0, 50.0), 12.0))
        assertNull(legAt(screen, ScreenPoint(50.0, 40.0), 12.0))
        assertNull(legAt(screen.take(1), ScreenPoint(0.0, 0.0), 12.0))
    }

    @Test fun undoAndRedoStepThroughEdits() {
        var history = RouteHistory()
        assertFalse(history.canUndo || history.canRedo)
        history = history.commit(listOf(a)).commit(listOf(a, b))
        assertSame(history, history.commit(listOf(a, b)))
        history = history.undo()
        assertEquals(listOf(a), history.present)
        assertTrue(history.canRedo)
        history = history.redo()
        assertEquals(listOf(a, b), history.present)
        history = history.undo().commit(listOf(a, c))
        assertFalse("a new edit clears redo", history.canRedo)
        assertEquals(listOf(a), history.undo().present)
        assertEquals(emptyList<RouteCoordinate>(), history.undo().undo().present)
        val empty = RouteHistory()
        assertSame(empty, empty.undo())
        assertSame(empty, empty.redo())
    }

    @Test fun aDragIsOneUndoStep() {
        val before = listOf(a, b)
        var history = RouteHistory(before)
        history = history.preview(before.moveWaypoint(1, c)).preview(before.moveWaypoint(1, d))
        assertFalse(history.canUndo)
        history = history.settle(before)
        assertEquals(listOf(a, d), history.present)
        assertEquals(before, history.undo().present)
        assertFalse("a drag that ends where it began is not a step", RouteHistory(before).settle(before).canUndo)
    }

    @Test fun historyKeepsTheLatestEdits() {
        var history = RouteHistory()
        repeat(ROUTE_HISTORY_LIMIT + 20) { history = history.commit(listOf(RouteCoordinate(1.0 + it * 0.01, 1.0))) }
        var steps = 0
        while (history.canUndo) { history = history.undo(); steps++ }
        assertEquals(ROUTE_HISTORY_LIMIT, steps)
    }

    @Test fun aPlannedRouteGetsAnEstimateWithoutHistory() {
        val meters = routeLength(listOf(a, b, c))
        val estimate = estimateTrail(meters, null, "hiking", emptyList())
        assertEquals(0, estimate.personalSessions)
        assertTrue(estimate.seconds > 0)
    }
}

package com.dailyactive

import com.dailyactive.domain.MapStyle
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.RouteProfile
import com.dailyactive.domain.RouteVertex
import com.dailyactive.domain.TrackSample
import com.dailyactive.domain.applyColorMatrix
import com.dailyactive.domain.bearing
import com.dailyactive.domain.darkTileMatrix
import com.dailyactive.domain.elevationSeries
import com.dailyactive.domain.gradientStop
import com.dailyactive.domain.liveHeading
import com.dailyactive.domain.paceColouring
import com.dailyactive.domain.routeSplits
import com.dailyactive.domain.scrubFraction
import com.dailyactive.domain.scrubMeters
import com.dailyactive.domain.sheetSettle
import com.dailyactive.domain.speedSeries
import com.dailyactive.domain.splitBar
import com.dailyactive.domain.splitMarkers
import com.dailyactive.domain.thumbnailPath
import com.dailyactive.domain.valueAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteAnalysisTest {
    /** ~111 m per 0.001° of latitude: a straight run north with one sample every 0.001°. */
    private fun northRun(count: Int, secondsPerLeg: (Int) -> Double = { 30.0 }, altitude: (Int) -> Double? = { null }) =
        (0 until count).map { i ->
            TrackSample(
                lat = 14.0 + i * 0.001, lon = 121.0,
                segmentMeters = if (i == 0) 0.0 else 111.195, segmentSeconds = if (i == 0) 0.0 else secondsPerLeg(i),
                altitude = altitude(i),
            )
        }

    @Test fun profileAccumulatesDistanceAndTime() {
        val profile = RouteProfile(northRun(11))
        assertEquals(1111.95, profile.totalMeters, 1e-6)
        assertEquals(300.0, profile.totalSeconds, 1e-6)
        assertEquals(5, profile.indexAt(556.0))
        assertEquals(0, profile.indexAt(-10.0))
        assertEquals(10, profile.indexAt(99_999.0))
    }

    @Test fun coordinateAtInterpolatesBetweenSamples() {
        val profile = RouteProfile(northRun(3))
        val half = profile.coordinateAt(111.195 / 2)!!
        assertEquals(14.0005, half.lat, 1e-9)
        assertEquals(RouteCoordinate(14.0, 121.0), profile.coordinateAt(0.0))
        assertEquals(RouteCoordinate(14.002, 121.0), profile.coordinateAt(1e9))
        assertNull(RouteProfile(emptyList()).coordinateAt(10.0))
    }

    @Test fun paceColouringRunsSlowToFastAndIgnoresStops() {
        val speeds = doubleArrayOf(0.0, 2.0, 3.0, 4.0, 5.0, 6.0)
        val colouring = paceColouring(speeds, 0.0, 1.0)
        assertEquals(2.0, colouring.slow, 1e-9)
        assertEquals(6.0, colouring.fast, 1e-9)
        assertEquals(0f, colouring.fractions[0])
        assertEquals(0f, colouring.fractions[1])
        assertEquals(0.5f, colouring.fractions[3], 1e-6f)
        assertEquals(1f, colouring.fractions[5])
    }

    @Test fun paceColouringIsNeutralForAnEvenOrEmptyRoute() {
        assertTrue(paceColouring(doubleArrayOf(3.0, 3.0, 3.0)).fractions.all { it == 0.5f })
        assertTrue(paceColouring(doubleArrayOf(0.0, 0.0)).fractions.all { it == 0.5f })
    }

    @Test fun percentilesKeepASpikeFromFlatteningTheGradient() {
        val speeds = DoubleArray(100) { 2.0 + it * 0.02 } + doubleArrayOf(80.0)
        val colouring = paceColouring(speeds)
        assertTrue("fast end ignores the spike: ${colouring.fast}", colouring.fast < 5.0)
        assertTrue(colouring.fractions[50] in 0.3f..0.7f)
    }

    @Test fun gradientStopsSplitTheRange() {
        assertEquals(0 to 0f, gradientStop(0f, 3))
        assertEquals(0 to 0.5f, gradientStop(0.25f, 3))
        assertEquals(1 to 0f, gradientStop(0.5f, 3))
        assertEquals(1 to 1f, gradientStop(1f, 3))
        assertEquals(1 to 1f, gradientStop(7f, 3))
    }

    @Test fun splitMarkersLandOnEveryWholeUnit() {
        val profile = RouteProfile(northRun(21)) // 2,223.9 m
        val markers = splitMarkers(profile, 1000.0)
        assertEquals(listOf(1, 2), markers.map { it.number })
        assertEquals(14.0 + 1000 / 111_195.0, markers[0].coordinate.lat, 1e-6)
        assertTrue(splitMarkers(RouteProfile(northRun(5)), 1000.0).isEmpty())
    }

    @Test fun splitsCarryPaceAndElevationChange() {
        val profile = RouteProfile(northRun(21, secondsPerLeg = { if (it <= 9) 30.0 else 60.0 }, altitude = { 100.0 + it * 2 }))
        val splits = routeSplits(profile, 1000.0)
        assertEquals(3, splits.size)
        assertTrue(splits[0].complete && splits[1].complete && !splits[2].complete)
        assertTrue("second km is slower", splits[1].pace!! > splits[0].pace!!)
        assertEquals(18.0, splits[0].elevationChange!!, 2.5)
        assertEquals(1f, splitBar(splits[0], splits))
        assertTrue(splitBar(splits[1], splits) < 1f)
    }

    @Test fun splitsWithoutAltitudeHaveNoElevation() {
        val splits = routeSplits(RouteProfile(northRun(12)), 1000.0)
        assertTrue(splits.all { it.elevationChange == null })
    }

    @Test fun seriesResampleEvenlyAndScrubbingRoundTrips() {
        val profile = RouteProfile(northRun(11, altitude = { 50.0 + it }))
        val elevation = elevationSeries(profile, buckets = 11)
        assertEquals(11, elevation.values.size)
        assertEquals(50.0, elevation.min!!, 1e-9)
        assertEquals(60.0, elevation.max!!, 1e-9)
        assertEquals(55.0, elevation.valueAt(0.5f)!!, 1e-9)

        val speed = speedSeries(profile, buckets = 5)
        assertTrue(speed.values.all { it != null && kotlin.math.abs(it - 111.195 / 30) < 1e-6 })

        val meters = scrubMeters(0.25f, profile.totalMeters)
        assertEquals(0.25f, scrubFraction(meters, profile.totalMeters), 1e-6f)
        assertEquals(0f, scrubFraction(10.0, 0.0))
        assertEquals(profile.totalMeters, scrubMeters(3f, profile.totalMeters), 1e-9)
        assertTrue(!elevationSeries(RouteProfile(northRun(4))).hasData)
    }

    @Test fun valueAtSkipsGaps() {
        val series = com.dailyactive.domain.ChartSeries(listOf(1.0, null, null, 4.0), 100.0)
        assertEquals(1.0, series.valueAt(0.34f)!!, 1e-9)
    }

    @Test fun bearingsPointTheRightWay() {
        val here = RouteCoordinate(0.0, 0.0)
        assertEquals(0.0, bearing(here, RouteCoordinate(1.0, 0.0)), 1e-6)
        assertEquals(90.0, bearing(here, RouteCoordinate(0.0, 1.0)), 1e-6)
        assertEquals(180.0, bearing(here, RouteCoordinate(-1.0, 0.0)), 1e-6)
        assertEquals(270.0, bearing(here, RouteCoordinate(0.0, -1.0)), 1e-6)
    }

    @Test fun liveHeadingWaitsForRealMovement() {
        assertNull(liveHeading(northRun(1)))
        val jitter = listOf(
            TrackSample(14.0, 121.0, 0.0, 0.0),
            TrackSample(14.00001, 121.0, 1.1, 1.0),
        )
        assertNull(liveHeading(jitter))
        assertEquals(0.0, liveHeading(northRun(3))!!, 1e-6)
        val east = listOf(TrackSample(0.0, 0.0, 0.0, 0.0), TrackSample(0.0, 0.001, 111.0, 30.0))
        assertEquals(90.0, liveHeading(east)!!, 1e-6)
    }

    @Test fun sheetSettlesOnFlingOrNearestEnd() {
        assertEquals(0f, sheetSettle(400f, -2000f, 500f))
        assertEquals(500f, sheetSettle(10f, 2000f, 500f))
        assertEquals(500f, sheetSettle(300f, 0f, 500f))
        assertEquals(0f, sheetSettle(200f, 0f, 500f))
        assertEquals(0f, sheetSettle(200f, 0f, 0f))
    }

    @Test fun thumbnailsFitAUnitSquareAndKeepGaps() {
        val vertices = listOf(
            RouteVertex(RouteCoordinate(0.0, 0.0), false),
            RouteVertex(RouteCoordinate(0.0, 0.01), true),
            RouteVertex(RouteCoordinate(0.005, 0.01), true),
            RouteVertex(RouteCoordinate(0.005, 0.0), false),
            RouteVertex(RouteCoordinate(0.0, 0.0), true),
        )
        val path = thumbnailPath(vertices)
        assertEquals(2, path.size)
        val all = path.flatten()
        assertTrue(all.all { (x, y) -> x in 0f..1f && y in 0f..1f })
        assertEquals(0f, all.minOf { it.first }, 1e-6f)
        assertEquals(1f, all.maxOf { it.first }, 1e-6f)
        // The route is half as tall as it is wide, so it's centred vertically.
        assertEquals(0.25f, all.minOf { it.second }, 1e-3f)
        assertTrue(thumbnailPath(vertices.take(1)).isEmpty())
        val outline = com.dailyactive.domain.routeOutline(vertices)
        val (fx, fy) = outline.project(RouteCoordinate(0.005, 0.01))
        assertEquals(1f, fx, 1e-6f)
        assertEquals(0.25f, fy, 1e-3f)
        assertEquals(listOf(0, 1, 2), outline.sections[0].map { it.index })
        val long = (0 until 5000).map { RouteVertex(RouteCoordinate(it * 1e-5, it * 1e-5), it > 0) }
        assertTrue(thumbnailPath(long, 100).single().size <= 110)
    }

    @Test fun darkMatrixInvertsBrightnessIntoThePalette() {
        val dark = 0x0B0D10
        val light = 0xB8BCC4
        val matrix = darkTileMatrix(dark, light, floor = 150f)
        assertEquals(dark, applyColorMatrix(matrix, 0xFFFFFF))
        val atFloor = applyColorMatrix(matrix, 0x969696)
        assertEquals((light shr 16 and 0xFF).toDouble(), (atFloor shr 16 and 0xFF).toDouble(), 1.0)
        val label = applyColorMatrix(matrix, 0x333333)
        assertTrue("labels come out bright", (label and 0xFF) > 0xC0)
        assertEquals(1f, matrix[18])
    }

    @Test fun mapStylesDefaultToDark() {
        assertEquals(MapStyle.DARK, MapStyle.fromId(null))
        assertEquals(MapStyle.DARK, MapStyle.fromId("unknown"))
        assertEquals(MapStyle.TOPO, MapStyle.fromId("topo"))
        MapStyle.entries.forEach { assertEquals(it, MapStyle.fromId(it.id)) }
    }
}

package com.dailyactive

import com.dailyactive.domain.ANALYSIS_MIN_POINTS
import com.dailyactive.domain.RouteProfile
import com.dailyactive.domain.TrackSample
import com.dailyactive.domain.analysisAltitudes
import com.dailyactive.domain.analysisSplits
import com.dailyactive.domain.averageSpeed
import com.dailyactive.domain.elevationProfile
import com.dailyactive.domain.fastestRouteSplit
import com.dailyactive.domain.formatAltitude
import com.dailyactive.domain.formatScrubGrade
import com.dailyactive.domain.formatLoss
import com.dailyactive.domain.hasEnoughForAnalysis
import com.dailyactive.domain.movingMedian
import com.dailyactive.domain.smoothSeries
import com.dailyactive.domain.speedRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionAnalysisTest {
    /** A straight run north, 100 m per leg. */
    private fun run(count: Int, seconds: (Int) -> Double = { 30.0 }) = RouteProfile(
        (0 until count).map { i ->
            TrackSample(14.0 + i * 0.0009, 121.0, if (i == 0) 0.0 else 100.0, if (i == 0) 0.0 else seconds(i))
        },
    )

    @Test fun movingMedianRemovesASpikeAndKeepsGaps() {
        val out = movingMedian(listOf(10.0, 11.0, 90.0, 12.0, 13.0, null, 14.0))
        assertEquals(12.0, out[2]!!, 1e-9)
        assertNull(out[5])
        assertEquals(13.5, out[6]!!, 1e-9)
        // A lone value is its own median.
        assertEquals(5.0, movingMedian(listOf(5.0))[0]!!, 1e-9)
    }

    @Test fun altitudesPreferTheRecordersSmoothingAndFallBackToTheMedian() {
        val raw = listOf(100.0, 101.0, 180.0, 102.0, 103.0)
        val smoothed = listOf(null, null, 101.5, 102.0, 102.5)
        val out = analysisAltitudes(raw, smoothed)
        assertEquals(101.5, out[2]!!, 1e-9)
        // No smoothed value on the first fix: the raw median, untouched by the spike at index 2.
        assertEquals(101.0, out[0]!!, 1e-9)
        assertEquals(listOf<Double?>(null, null), analysisAltitudes(listOf(null, null), listOf(null, null)))
    }

    @Test fun profileHasGainLossMinMaxAndInterpolates() {
        val route = run(5)
        val profile = elevationProfile(route, listOf(100.0, 110.0, 120.0, 115.0, 105.0))!!
        assertEquals(20.0, profile.gain, 1e-9)
        assertEquals(15.0, profile.loss, 1e-9)
        assertEquals(100.0, profile.min, 1e-9)
        assertEquals(120.0, profile.max, 1e-9)
        assertEquals(105.0, profile.altitudeAt(50.0), 1e-9)
        assertEquals(100.0, profile.altitudeAt(-10.0), 1e-9)
        assertEquals(105.0, profile.altitudeAt(1_000.0), 1e-9)
        assertEquals(5, profile.resample(5).size)
        assertEquals(120.0, profile.resample(5)[2], 1e-9)
    }

    @Test fun jitterUnderTheDeadbandAddsNoClimb() {
        val route = run(8)
        val profile = elevationProfile(route, listOf(50.0, 51.0, 50.0, 51.5, 50.5, 51.0, 50.0, 51.0))!!
        assertEquals(0.0, profile.gain, 1e-9)
        assertEquals(0.0, profile.loss, 1e-9)
    }

    @Test fun gradeIsRiseOverRunAndShiftsInwardAtTheEnds() {
        val route = run(5)
        // 10 m up every 100 m: 10%.
        val profile = elevationProfile(route, listOf(0.0, 10.0, 20.0, 30.0, 40.0))!!
        assertEquals(10.0, profile.gradeAt(200.0)!!, 1e-9)
        assertEquals(10.0, profile.gradeAt(0.0)!!, 1e-9)
        assertEquals(10.0, profile.gradeAt(400.0)!!, 1e-9)
        val downhill = elevationProfile(route, listOf(40.0, 30.0, 20.0, 10.0, 0.0))!!
        assertTrue(downhill.gradeAt(200.0)!! < 0)
    }

    @Test fun gradeIsNullOnATinyProfile() {
        val route = RouteProfile(listOf(TrackSample(0.0, 0.0, 0.0, 0.0), TrackSample(0.0, 0.0001, 10.0, 5.0)))
        assertNull(elevationProfile(route, listOf(1.0, 2.0))!!.gradeAt(5.0))
    }

    @Test fun noAltitudeMeansNoProfile() {
        val route = run(5)
        assertNull(elevationProfile(route, List(5) { null }))
        assertNull(elevationProfile(route, listOf(10.0, null, null, null, null)))
    }

    @Test fun profileSkipsFixesWithoutAltitude() {
        val route = run(5)
        val profile = elevationProfile(route, listOf(10.0, null, 30.0, null, 50.0))!!
        assertEquals(20.0, profile.altitudeAt(100.0), 1e-9)
        assertEquals(400.0, profile.totalMeters, 1e-9)
    }

    @Test fun splitsCarryTheSmoothedElevationChangeAndAPartialLast() {
        val route = run(26) // 2.5 km
        val altitudes = (0 until 26).map { it * 2.0 }
        val splits = analysisSplits(route, elevationProfile(route, altitudes), 1_000.0)
        assertEquals(3, splits.size)
        assertTrue(splits[0].complete && splits[1].complete)
        assertFalse(splits[2].complete)
        assertEquals(500.0, splits[2].meters, 1e-6)
        assertEquals(20.0, splits[0].elevationChange!!, 1e-6)
        assertEquals(10.0, splits[2].elevationChange!!, 1e-6)
        assertNull(analysisSplits(route, null, 1_000.0)[0].elevationChange)
        assertTrue(analysisSplits(RouteProfile(emptyList()), null, 1_000.0).isEmpty())
    }

    @Test fun fastestSplitIgnoresTheShortLastOne() {
        // The first km is slow, the second fast, and the final 300 m faster still but partial.
        val route = run(24) { i -> when { i <= 10 -> 40.0; i <= 20 -> 25.0; else -> 10.0 } }
        val splits = analysisSplits(route, null, 1_000.0)
        assertEquals(2, fastestRouteSplit(splits))
        assertNull(fastestRouteSplit(emptyList()))
    }

    @Test fun seriesSmoothingAveragesNeighboursAndKeepsGaps() {
        val out = smoothSeries(listOf(1.0, 3.0, 5.0, null, 7.0), radius = 1)
        assertEquals(2.0, out[0]!!, 1e-9)
        assertEquals(3.0, out[1]!!, 1e-9)
        assertEquals(4.0, out[2]!!, 1e-9)
        assertNull(out[3])
        assertEquals(7.0, out[4]!!, 1e-9)
    }

    @Test fun speedRangeIgnoresASpikeAndContainsTheAverage() {
        val values = List(98) { 3.0 } + listOf(40.0, null)
        val range = speedRange(values, 3.2)!!
        assertTrue(range.endInclusive < 10)
        assertTrue(3.2 in range)
        assertNull(speedRange(listOf(null, 0.0), 0.0))
    }

    @Test fun averageSpeedIsDistanceOverTime() {
        assertEquals(100.0 / 30.0, averageSpeed(run(5)), 1e-9)
        assertEquals(0.0, averageSpeed(RouteProfile(emptyList())), 1e-9)
    }

    @Test fun analysisNeedsEnoughPointsAndDistance() {
        assertTrue(hasEnoughForAnalysis(run(ANALYSIS_MIN_POINTS)))
        assertFalse(hasEnoughForAnalysis(run(ANALYSIS_MIN_POINTS - 1)))
        val standing = RouteProfile(List(30) { TrackSample(1.0, 1.0, 0.0, 1.0) })
        assertFalse(hasEnoughForAnalysis(standing))
    }

    @Test fun formatting() {
        assertEquals("+6.0%", formatScrubGrade(6.0))
        assertEquals("−2.5%", formatScrubGrade(-2.5))
        assertEquals("+12%", formatScrubGrade(12.3))
        assertEquals("0.0%", formatScrubGrade(-0.01))
        assertEquals("412 m", formatAltitude(412.4, false))
        assertEquals("1352 ft", formatAltitude(412.0, true))
        assertEquals("−84 m", formatLoss(84.0, false))
        assertNotNull(formatScrubGrade(0.0))
    }
}

package com.dailyactive

import com.dailyactive.domain.Elevation
import com.dailyactive.domain.GeoFix
import com.dailyactive.domain.GeoLeg
import com.dailyactive.domain.TrackRecorder
import com.dailyactive.domain.fastestSplit
import com.dailyactive.domain.haversine
import com.dailyactive.domain.shouldAutoPause
import com.dailyactive.domain.toMeters
import com.dailyactive.domain.trackSplits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoTest {
    private fun fix(east: Double, at: Long, accuracy: Double = 3.0, speed: Double? = null) =
        GeoFix(0.0, east / 111_195.0, null, accuracy, at, speed)

    @Test fun haversineHandlesSamePointAntimeridianAndAntipodes() {
        assertEquals(0.0, haversine(14.0, 121.0, 14.0, 121.0), 0.0)
        assertEquals(111_195.0, haversine(0.0, 0.0, 0.0, 1.0), 1.0)
        assertEquals(222.39, haversine(0.0, 179.999, 0.0, -179.999), 0.01)
        assertEquals(20_015_086.8, haversine(0.0, 0.0, 0.0, 180.0), 0.1)
    }

    @Test fun recordRejectsInaccurateInvalidStaleAndImplausibleSamples() {
        val recorder = TrackRecorder(0, false)
        assertNull(recorder.record(fix(1.0, 1000, accuracy = 40.0)))
        assertNull(recorder.record(fix(1.0, 1000).copy(latitude = 91.0)))
        assertNull(recorder.record(fix(1.0, 1000, accuracy = Double.NaN)))
        assertNotNull(recorder.record(fix(0.0, 2000)))
        assertNull(recorder.record(fix(20.0, 1000)))
        assertNull(recorder.record(fix(40.0, 2500, accuracy = 20.0)))
        assertNull(recorder.record(fix(500.0, 3000)))
        assertNull(recorder.record(fix(1.0, 4000)))
        assertEquals(0.0, recorder.stats(4500).meters, 0.0)
        assertEquals(6.0, recorder.record(fix(6.0, 5000))!!.leg.meters, 0.01)
    }

    @Test fun speedSmoothingAndAverageUseAcceptedMovement() {
        val recorder = TrackRecorder(0, false)
        recorder.record(fix(0.0, 1000))
        recorder.record(fix(10.0, 3000))
        recorder.record(fix(30.0, 5000))
        val stats = recorder.stats(6000)
        assertEquals(30.0, stats.meters, 0.01)
        assertEquals(4.0, stats.movingSeconds, 0.0)
        assertEquals(7.0, stats.currentSpeed, 0.01)
        assertEquals(7.5, stats.averageSpeed, 0.01)
        assertEquals(0.0, recorder.stats(15_000).currentSpeed, 0.0)
    }

    @Test fun jitterDoesNotResetAutoPauseAndMovementResumesClock() {
        val recorder = TrackRecorder(0, true)
        recorder.record(fix(0.0, 1000))
        recorder.record(fix(6.0, 3000))
        assertNull(recorder.record(fix(7.0, 12_000)))
        assertFalse(recorder.stats(12_999).autoPaused)
        assertTrue(recorder.stats(13_000).autoPaused)
        assertEquals(13_000L, recorder.stats(18_000).elapsedMs)
        recorder.record(fix(30.0, 19_000, speed = 4.0))
        val resumed = recorder.stats(20_000)
        assertFalse(resumed.autoPaused)
        assertEquals(14_000L, resumed.elapsedMs)
        assertEquals(8.0, resumed.movingSeconds, 0.001)
    }

    @Test fun manualPausesAndSignalGapsBreakDistanceAndAltitudeContinuity() {
        val recorder = TrackRecorder(0, true)
        recorder.record(fix(0.0, 1000))
        recorder.record(fix(9.0, 3000))
        recorder.setPaused(true, 4000)
        assertNull(recorder.record(fix(100.0, 8000)))
        assertEquals(4000L, recorder.stats(8000).elapsedMs)
        recorder.setPaused(false, 9000)
        assertEquals(0.0, recorder.record(fix(500.0, 10_000))!!.leg.meters, 0.0)
        assertEquals(0.0, recorder.record(fix(900.0, 50_000))!!.leg.meters, 0.0)
        assertEquals(9.0, recorder.stats(50_000).meters, 0.01)
        recorder.record(fix(906.0, 52_000))
        assertEquals(15.0, recorder.stats(52_000).meters, 0.01)
        assertFalse(recorder.stats(52_000).autoPaused)
    }

    @Test fun autoPauseCanBeDisabledAndEnablingStartsAFreshWindow() {
        assertFalse(shouldAutoPause(9999, 0, true))
        assertTrue(shouldAutoPause(10_000, 0, true))
        assertFalse(shouldAutoPause(50_000, 0, false))
        val recorder = TrackRecorder(0, true)
        assertTrue(recorder.stats(15_000).autoPaused)
        recorder.setAutoPause(false, 15_000)
        assertEquals(30_000L, recorder.stats(35_000).elapsedMs)
        recorder.setAutoPause(true, 35_000)
        assertFalse(recorder.stats(44_999).autoPaused)
        assertTrue(recorder.stats(45_000).autoPaused)
        assertEquals(40_000L, recorder.stats(50_000).elapsedMs)
    }

    @Test fun elevationRejectsNoiseAndSpikesAndTracksMultipleClimbs() {
        val elevation = Elevation()
        assertNull(elevation.add(null))
        assertNull(elevation.add(Double.NaN))
        assertNull(elevation.gain)
        listOf(100.0, 100.0, 100.0, 300.0, 99.0, 100.0, 101.0).forEach(elevation::add)
        assertEquals(0.0, elevation.gain!!, 0.0)
        listOf(104.0, 105.0, 108.0, 110.0, 110.0, 110.0).forEach(elevation::add)
        assertEquals(10.0, elevation.gain!!, 0.0)
        listOf(104.0, 103.0, 103.0, 103.0, 107.0, 108.0, 109.0, 109.0, 109.0).forEach(elevation::add)
        assertEquals(16.0, elevation.gain!!, 0.0)
        elevation.breakSegment()
        repeat(5) { elevation.add(500.0) }
        assertEquals(16.0, elevation.gain!!, 0.0)
    }

    @Test fun splitsInterpolateAcrossMultipleBoundariesAndRankCompleteSplits() {
        val splits = trackSplits(listOf(GeoLeg(700.0, 350.0), GeoLeg(), GeoLeg(1500.0, 150.0)), 1000.0)
        assertEquals(listOf(1000.0, 1000.0, 200.0), splits.map { it.meters })
        assertEquals(listOf(380.0, 100.0, 20.0), splits.map { it.seconds })
        assertEquals(listOf(true, true, false), splits.map { it.complete })
        assertEquals(1, fastestSplit(splits))
    }

    @Test fun splitsHandleExactMilesPartialOnlyAndEmptyTrack() {
        val mile = toMeters(1.0, miles = true)
        val exact = trackSplits(listOf(GeoLeg(mile / 2, 100.0), GeoLeg(mile / 2, 120.0)), mile)
        assertEquals(1, exact.size)
        assertEquals(220.0, exact.single().seconds, 0.0)
        assertTrue(exact.single().complete)
        val partial = trackSplits(listOf(GeoLeg(20.0, 10.0)), mile)
        assertFalse(partial.single().complete)
        assertEquals(0, fastestSplit(partial))
        assertTrue(trackSplits(listOf(GeoLeg(), GeoLeg(Double.NaN, 1.0)), mile).isEmpty())
        assertNull(fastestSplit(emptyList()))
    }
}

package com.dailyactive

import com.dailyactive.domain.ReplaySpeed
import com.dailyactive.domain.ReplayTimeline
import com.dailyactive.domain.TrackSample
import com.dailyactive.domain.advanceReplay
import com.dailyactive.domain.replayDurationMs
import com.dailyactive.domain.splitsPassed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteReplayTest {
    /** Ten 100 m legs north, 20 s each, with a pause (a leg that doesn't connect) after the fifth. */
    private fun route(): List<TrackSample> = (0..10).map { i ->
        val connects = i > 0 && i != 6
        TrackSample(14.0 + i * 0.0009, 121.0, if (connects) 100.0 else 0.0, if (connects) 20.0 else 0.0, altitude = 10.0 + i)
    }

    @Test fun pausesTakeNoReplayTime() {
        val timeline = ReplayTimeline(route())
        assertEquals(9 * 20.0, timeline.totalSeconds, 1e-9)
        assertEquals(900.0, timeline.totalMeters, 1e-9)
        // The pause sits between sample 5 and 6: both at 100 s, and the replay jumps straight across.
        assertEquals(timeline.seconds[5], timeline.seconds[6], 1e-9)
        assertEquals(6, timeline.indexAt(100.0))
        assertEquals(6, timeline.frameAt(100.0)!!.index)
    }

    @Test fun timeMapsToTheRightPointAndInterpolates() {
        val timeline = ReplayTimeline(route())
        assertEquals(0, timeline.indexAt(-5.0))
        assertEquals(0, timeline.indexAt(10.0))
        assertEquals(1, timeline.indexAt(20.0))
        assertEquals(10, timeline.indexAt(1_000.0))
        val frame = timeline.frameAt(30.0)!!
        assertEquals(1, frame.index)
        assertEquals(0.5, frame.fraction, 1e-9)
        assertEquals(150.0, frame.meters, 1e-9)
        assertEquals(14.0 + 1.5 * 0.0009, frame.coordinate.lat, 1e-9)
        assertEquals(11.5, frame.altitude!!, 1e-9)
        val end = timeline.frameAt(10_000.0)!!
        assertEquals(10, end.index)
        assertEquals(900.0, end.meters, 1e-9)
    }

    @Test fun speedIsMeasuredOverMovingTime() {
        val timeline = ReplayTimeline(route())
        assertEquals(5.0, timeline.speedAt(60.0), 1e-9)
        // Across the pause there is no stop in the replay, so the speed doesn't dip.
        assertEquals(5.0, timeline.speedAt(110.0), 1e-9)
        assertEquals(0.0, timeline.speedAt(0.0), 1e-9)
    }

    @Test fun legsWithoutDurationUseWallClockAndLongStopsAreCapped() {
        val samples = listOf(
            TrackSample(14.0, 121.0, 0.0, 0.0),
            TrackSample(14.001, 121.0, 100.0, 0.0),
            TrackSample(14.002, 121.0, 100.0, 0.0),
        )
        val timeline = ReplayTimeline(samples, listOf(0L, 15_000L, 600_000L))
        assertEquals(15.0, timeline.seconds[1], 1e-9)
        assertEquals(15.0 + 30.0, timeline.totalSeconds, 1e-9)
    }

    @Test fun emptyAndSinglePointRoutesAreSafe() {
        assertNull(ReplayTimeline(emptyList()).frameAt(0.0))
        assertEquals(-1, ReplayTimeline(emptyList()).indexAt(3.0))
        val one = ReplayTimeline(listOf(TrackSample(1.0, 2.0, 0.0, 0.0)))
        assertTrue(one.isEmpty)
        assertEquals(0, one.frameAt(50.0)!!.index)
    }

    @Test fun durationScalesWithLengthBetweenTenAndThirtySeconds() {
        assertEquals(10_000L, replayDurationMs(0.0))
        assertEquals(10_000L, replayDurationMs(Double.NaN))
        assertEquals(20_000L, replayDurationMs(5_000.0))
        assertEquals(30_000L, replayDurationMs(120_000.0))
    }

    @Test fun speedScalesPlayback() {
        assertEquals(0.1, advanceReplay(0.0, 100, 1_000, ReplaySpeed.X1), 1e-9)
        assertEquals(0.4, advanceReplay(0.0, 100, 1_000, ReplaySpeed.X4), 1e-9)
        assertEquals(1.0, advanceReplay(0.95, 100, 1_000, ReplaySpeed.X2), 1e-9)
        // A long frame (the app was in the background) doesn't skip the whole route.
        assertEquals(0.25, advanceReplay(0.0, 60_000, 1_000, ReplaySpeed.X1), 1e-9)
        assertEquals(ReplaySpeed.X2, ReplaySpeed.X1.next())
        assertEquals(ReplaySpeed.X1, ReplaySpeed.X4.next())
    }

    @Test fun splitsPassCountWholeUnits() {
        assertEquals(0, splitsPassed(999.0, 1_000.0))
        assertEquals(1, splitsPassed(1_000.0, 1_000.0))
        assertEquals(3, splitsPassed(3_200.0, 1_000.0))
        assertEquals(0, splitsPassed(500.0, 0.0))
    }
}

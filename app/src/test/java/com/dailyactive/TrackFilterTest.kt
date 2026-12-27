package com.dailyactive

import com.dailyactive.domain.FixFilter
import com.dailyactive.domain.FixVerdict
import com.dailyactive.domain.GeoFix
import com.dailyactive.domain.GpsSignal
import com.dailyactive.domain.PositionSmoother
import com.dailyactive.domain.TrackRecorder
import com.dailyactive.domain.gpsSignal
import com.dailyactive.domain.trackSampling
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.random.Random

class TrackFilterTest {
    private val metersPerDegree = 111_320.0

    private fun fix(north: Double, east: Double, accuracy: Double, ms: Long, speed: Double? = null) = GeoFix(
        14.0 + north / metersPerDegree,
        121.0 + east / (metersPerDegree * cos(Math.toRadians(14.0))),
        null, accuracy, ms, speed,
    )

    /** The filter, smoother and recorder chained as TrackingService chains them. Returns metres recorded. */
    private fun record(fixes: List<GeoFix>, typeId: String): Double {
        val sampling = trackSampling(typeId)
        val filter = FixFilter(sampling, 0)
        val smoother = PositionSmoother(sampling.processNoise)
        val recorder = TrackRecorder(0, autoPause = true, smoothed = true)
        for (raw in fixes) {
            if (filter.check(raw) != FixVerdict.ACCEPT) continue
            val smoothed = smoother.smooth(raw)
            if (smoother.settled) recorder.record(smoothed)
        }
        return recorder.stats(fixes.last().elapsedMs).meters
    }

    @Test fun jitterWhileStandingStillAddsNoDistance() {
        for (seed in 1..20) {
            val random = Random(seed)
            // Ten minutes of 8 m fixes scattered with a 6 m spread, some with a jittery reported speed.
            val noisy = (1..600).map { i ->
                val speed = if (seed % 2 == 0) null else random.nextDouble() * 0.4
                fix(random.nextGaussian() * 6, random.nextGaussian() * 6, 8.0, i * 1_000L, speed = speed)
            }
            val meters = record(noisy, "walking")
            assertTrue("seed $seed recorded $meters m standing still", meters < 1.0)
        }
    }

    @Test fun walkingStillCountsTheRealDistance() {
        val random = Random(7)
        // 1.4 m/s for ten minutes: 840 m, with 4 m of noise.
        val walk = (1..600).map { i ->
            fix(i * 1.4 + random.nextGaussian() * 4, random.nextGaussian() * 4, 6.0, i * 1_000L, speed = 1.4)
        }
        val meters = record(walk, "walking")
        assertTrue("walked $meters m of 840", meters in 760.0..900.0)
    }

    @Test fun poorAccuracyIsDroppedAndWarmUpIsStricter() {
        val filter = FixFilter(trackSampling("jogging"), 0)
        assertEquals(FixVerdict.INACCURATE, filter.check(fix(0.0, 0.0, 50.0, 1_000)))
        assertEquals(FixVerdict.WARMING_UP, filter.check(fix(0.0, 0.0, 28.0, 2_000)))
        repeat(3) { assertEquals(FixVerdict.ACCEPT, filter.check(fix(it * 3.0, 0.0, 8.0, 3_000L + it * 1_000))) }
        assertTrue(filter.warm)
        assertEquals(FixVerdict.ACCEPT, filter.check(fix(12.0, 0.0, 28.0, 7_000)))
    }

    @Test fun warmUpEndsAfterThirtySecondsEvenWithAMediocreSignal() {
        val filter = FixFilter(trackSampling("hiking"), 0)
        assertEquals(FixVerdict.WARMING_UP, filter.check(fix(0.0, 0.0, 30.0, 29_000)))
        assertEquals(FixVerdict.ACCEPT, filter.check(fix(0.0, 0.0, 30.0, 31_000)))
    }

    @Test fun impossibleJumpsAreRejectedPerActivity() {
        val walk = FixFilter(trackSampling("walking"), -60_000)
        assertEquals(FixVerdict.ACCEPT, walk.check(fix(0.0, 0.0, 5.0, 0)))
        // 200 m in 5 s is 40 m/s: not a walk.
        assertEquals(FixVerdict.JUMP, walk.check(fix(200.0, 0.0, 5.0, 5_000)))
        assertEquals(FixVerdict.ACCEPT, walk.check(fix(6.0, 0.0, 5.0, 6_000)))

        val ride = FixFilter(trackSampling("motorcycle"), -60_000)
        assertEquals(FixVerdict.ACCEPT, ride.check(fix(0.0, 0.0, 5.0, 0)))
        assertEquals(FixVerdict.ACCEPT, ride.check(fix(200.0, 0.0, 5.0, 5_000)))
    }

    @Test fun aRunOfAgreeingFixesOverrulesAWrongAnchor() {
        val filter = FixFilter(trackSampling("walking"), -60_000)
        filter.check(fix(0.0, 0.0, 5.0, 0))
        val verdicts = (1..6).map { filter.check(fix(500.0 + it, 0.0, 5.0, it * 1_000L)) }
        assertEquals(FixVerdict.JUMP, verdicts.first())
        assertTrue(FixVerdict.ACCEPT in verdicts)
    }

    @Test fun smootherFollowsMovementAndResetsAfterAGap() {
        val smoother = PositionSmoother(3.0)
        val first = fix(0.0, 0.0, 5.0, 0)
        assertEquals(first, smoother.smooth(first))
        val nudged = smoother.smooth(fix(20.0, 0.0, 5.0, 1_000))
        assertTrue(nudged.latitude > first.latitude && nudged.latitude < fix(20.0, 0.0, 5.0, 0).latitude)
        assertEquals(5.0, nudged.accuracy, 1e-9)
        val far = fix(900.0, 0.0, 5.0, 120_000)
        assertEquals(far.latitude, smoother.smooth(far).latitude, 1e-12)
    }

    @Test fun samplingIsSlowerOnFootAndFasterOnWheels() {
        assertTrue(trackSampling("hiking").intervalMs > trackSampling("jogging").intervalMs)
        assertTrue(trackSampling("walking").intervalMs > trackSampling("cycling").intervalMs)
        assertTrue(trackSampling("motorcycle").intervalMs <= trackSampling("cycling").intervalMs)
        assertTrue(trackSampling("motorcycle").maxSpeed > trackSampling("cycling").maxSpeed)
        assertEquals(100.0, trackSampling("custom-kayak").maxSpeed, 1e-9)
    }

    @Test fun signalBarsFollowAccuracy() {
        assertEquals(GpsSignal.NONE, gpsSignal(null))
        assertEquals(GpsSignal.NONE, gpsSignal(Double.POSITIVE_INFINITY))
        assertEquals(GpsSignal.STRONG, gpsSignal(4.0))
        assertEquals(GpsSignal.OK, gpsSignal(18.0))
        assertEquals(GpsSignal.WEAK, gpsSignal(40.0))
    }
}

private fun Random.nextGaussian(): Double {
    // Box-Muller, so the test stays on kotlin.random and reproducible per seed.
    val u = nextDouble().coerceAtLeast(1e-12)
    val v = nextDouble()
    return kotlin.math.sqrt(-2 * kotlin.math.ln(u)) * cos(2 * Math.PI * v)
}

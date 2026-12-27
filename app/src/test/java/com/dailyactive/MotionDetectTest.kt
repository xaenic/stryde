package com.dailyactive

import com.dailyactive.domain.MotionDetector
import com.dailyactive.domain.MotionKind
import com.dailyactive.domain.motionFor
import com.dailyactive.domain.suggestedType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MotionDetectTest {
    private val all = setOf("hiking", "jogging", "walking", "cycling", "motorcycle", "gym")

    private fun detector(seconds: Int, speed: (Int) -> Double) = MotionDetector().apply {
        for (s in 0..seconds) add(s * 1_000L, speed(s))
    }

    @Test fun needsAMinuteOfMovingFirst() {
        assertNull(detector(40) { 3.0 }.kind())
        assertEquals(MotionKind.RUN, detector(70) { 3.0 }.kind())
    }

    @Test fun stopsDoNotCount() {
        // Two minutes at a red light then 30 s riding: not enough moving time yet.
        assertNull(detector(150) { if (it < 120) 0.1 else 15.0 }.kind())
    }

    @Test fun namesEachMotion() {
        assertEquals(MotionKind.WALK, detector(80) { 1.3 }.kind())
        assertEquals(MotionKind.RUN, detector(80) { 2.9 }.kind())
        assertEquals(MotionKind.CYCLE, detector(80) { 5.5 }.kind())
        assertEquals(MotionKind.MOTOR, detector(80) { 16.0 }.kind())
    }

    @Test fun cityRideWithSlowStretchesIsStillAMotor() {
        // Mostly crawling in traffic, but a fifth of the time at 50 km/h.
        assertEquals(MotionKind.MOTOR, detector(90) { if (it % 5 == 0) 14.0 else 5.0 }.kind())
    }

    @Test fun onlyTheLast90SecondsCount() {
        // A long ride, then walking: the old riding falls out of the window.
        assertEquals(MotionKind.WALK, detector(400) { if (it < 250) 15.0 else 1.4 }.kind())
    }

    @Test fun thresholds() {
        assertEquals(MotionKind.WALK, motionFor(median = 1.9, fast = 2.4))
        assertEquals(MotionKind.RUN, motionFor(median = 3.5, fast = 4.5))
        assertEquals(MotionKind.CYCLE, motionFor(median = 3.8, fast = 7.5))
        assertEquals(MotionKind.MOTOR, motionFor(median = 6.0, fast = 13.0))
    }

    @Test fun suggestsOnlyClearMismatches() {
        assertEquals("motorcycle", suggestedType("jogging", MotionKind.MOTOR, all))
        assertEquals("cycling", suggestedType("hiking", MotionKind.CYCLE, all))
        assertEquals("jogging", suggestedType("walking", MotionKind.RUN, all))
        assertEquals("walking", suggestedType("motorcycle", MotionKind.WALK, all))
        assertEquals("walking", suggestedType("cycling", MotionKind.WALK, all))
        // Fits, or close enough to leave alone.
        assertNull(suggestedType("jogging", MotionKind.RUN, all))
        assertNull(suggestedType("hiking", MotionKind.WALK, all))
        assertNull(suggestedType("jogging", MotionKind.WALK, all))
        assertNull(suggestedType("motorcycle", MotionKind.CYCLE, all))
        assertNull(suggestedType("cycling", MotionKind.RUN, all))
        // Custom or non-GPS types, no detection yet, or no such type to switch to.
        assertNull(suggestedType("gym", MotionKind.MOTOR, all))
        assertNull(suggestedType("paddle-board", MotionKind.CYCLE, all))
        assertNull(suggestedType("jogging", null, all))
        assertNull(suggestedType("jogging", MotionKind.CYCLE, all - "cycling"))
        assertEquals("hiking", suggestedType("motorcycle", MotionKind.WALK, all - "walking"))
    }
}

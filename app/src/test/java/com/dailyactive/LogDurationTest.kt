package com.dailyactive

import com.dailyactive.domain.MAX_LOG_MINUTES
import com.dailyactive.domain.stepDuration
import org.junit.Assert.assertEquals
import org.junit.Test

class LogDurationTest {
    @Test fun fiveMinuteStepsUpToAnHourThenQuarters() {
        assertEquals(35, stepDuration(30, up = true))
        assertEquals(25, stepDuration(30, up = false))
        assertEquals(60, stepDuration(55, up = true))
        assertEquals(75, stepDuration(60, up = true))
        assertEquals(55, stepDuration(60, up = false))
        assertEquals(60, stepDuration(75, up = false))
    }

    @Test fun oddValuesLandOnARoundNumber() {
        assertEquals(40, stepDuration(37, up = true))
        assertEquals(35, stepDuration(37, up = false))
        assertEquals(90, stepDuration(82, up = true))
        assertEquals(75, stepDuration(82, up = false))
    }

    @Test fun staysInRange() {
        assertEquals(5, stepDuration(5, up = false))
        assertEquals(5, stepDuration(0, up = false))
        assertEquals(MAX_LOG_MINUTES, stepDuration(MAX_LOG_MINUTES, up = true))
    }
}

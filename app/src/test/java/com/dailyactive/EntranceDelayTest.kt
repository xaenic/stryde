package com.dailyactive

import com.dailyactive.domain.entranceDelay
import org.junit.Assert.assertEquals
import org.junit.Test

class EntranceDelayTest {
    @Test fun pickerStaggerStopsAfterSixSteps() {
        assertEquals(0, entranceDelay(0, 25))
        assertEquals(25, entranceDelay(1, 25))
        assertEquals(150, entranceDelay(6, 25))
        assertEquals(150, entranceDelay(80, 25))
    }

    @Test fun weekDotsEachGetTheirOwnBeat() {
        assertEquals(listOf(0, 35, 70, 105, 140, 175, 210), (0..6).map { entranceDelay(it, 35) })
    }
}

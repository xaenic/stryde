package com.dailyactive

import com.dailyactive.domain.IntervalPlan
import com.dailyactive.domain.IntervalPosition
import com.dailyactive.domain.IntervalTimer
import com.dailyactive.domain.PhaseKind
import com.dailyactive.domain.intervalPresets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IntervalsTest {
    @Test fun presetsHaveExpectedWorkAndRest() {
        val tabata = intervalPresets.first()
        assertEquals(8, tabata.phases().count { it.kind == PhaseKind.WORK })
        assertEquals(240, tabata.phases().sumOf { it.seconds })
        assertEquals((1..8).toList(), tabata.phases().filter { it.kind == PhaseKind.REST }.map { it.round })
        val fourByFour = intervalPresets[1].phases()
        assertEquals(3, fourByFour.count { it.kind == PhaseKind.REST })
        assertEquals(PhaseKind.COOLDOWN, fourByFour.last().kind)
        assertFalse(tabata.copy(work = 0).valid)
        assertFalse(tabata.copy(rounds = 100).valid)
    }

    @Test fun monotonicTimerCatchesUpAndEndsAtScheduledDuration() {
        val plan = IntervalPlan("Intervals", 2, 4, 1, 2, 2, restAfterLast = false)
        val timer = IntervalTimer(plan, startedAt = 1000)
        assertEquals(IntervalPosition(0, 1, 1999), timer.advance(2999))
        assertEquals(IntervalPosition(1, 4000, 2000), timer.advance(3000))
        assertEquals(IntervalPosition(3, 3000, 8000), timer.advance(9000))
        assertEquals(IntervalPosition(5, 0, 13000), timer.advance(30_000))
    }

    @Test fun pauseAndSkipDoNotCountIdleOrSkippedTime() {
        val timer = IntervalTimer(IntervalPlan("Intervals", 0, 10, 5, 1, 0), startedAt = 0)
        timer.toggle(4000)
        assertTrue(timer.paused)
        assertEquals(IntervalPosition(0, 6000, 4000), timer.advance(20_000))
        timer.skip(20_000)
        assertEquals(IntervalPosition(1, 5000, 4000), timer.advance(50_000))
        timer.toggle(50_000)
        assertFalse(timer.paused)
        assertEquals(IntervalPosition(1, 2000, 7000), timer.advance(53_000))
        assertEquals(IntervalPosition(2, 0, 9000), timer.advance(60_000))
    }
}

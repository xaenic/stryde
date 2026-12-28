package com.dailyactive

import com.dailyactive.domain.HoldLength
import com.dailyactive.domain.StretchFirstPrepSec
import com.dailyactive.domain.StretchPrepSec
import com.dailyactive.domain.StretchRoutines
import com.dailyactive.domain.StretchRun
import com.dailyactive.domain.StretchSide
import com.dailyactive.domain.Stretches
import com.dailyactive.domain.planSeconds
import com.dailyactive.domain.stepStartMs
import com.dailyactive.domain.stretchPlan
import com.dailyactive.domain.stretchPosition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StretchingTest {
    private val routine = StretchRoutines.afterRun
    private val plan = stretchPlan(routine)

    @Test fun twoSidedStretchesBecomeALeftAndARightStep() {
        // Five two-sided stretches and child's pose.
        assertEquals(11, plan.size)
        assertEquals(listOf(StretchSide.Left, StretchSide.Right), plan.take(2).map { it.side })
        assertEquals(Stretches.calf, plan[1].stretch)
        assertEquals(null, plan.last().side)
        assertEquals(StretchFirstPrepSec, plan.first().prepSec)
        assertTrue(plan.drop(1).all { it.prepSec == StretchPrepSec })
        // First prep, ten side/next preps, ten 30 s holds and one 40 s hold.
        assertEquals(8 + 10 * 5 + 10 * 30 + 40, planSeconds(plan))
    }

    @Test fun holdLengthScalesToTidyTimesAndNeverBelowTen() {
        val quick = stretchPlan(routine, HoldLength.Quick)
        assertEquals(20, quick.first().holdSec)
        assertEquals(25, quick.last().holdSec) // 40 * 2/3 = 26.7 -> nearest 5
        val long = stretchPlan(routine, HoldLength.Long)
        assertEquals(45, long.first().holdSec)
        assertEquals(60, long.last().holdSec)
        assertEquals(HoldLength.Standard, HoldLength.of("nope"))
        assertEquals(HoldLength.Long, HoldLength.of("long"))
    }

    @Test fun positionWalksThroughPrepThenHold() {
        val start = stretchPosition(plan, 0)
        assertEquals(0, start.index)
        assertTrue(start.preparing)
        assertEquals(8_000, start.remainingMs)

        val holding = stretchPosition(plan, 18_000)
        assertFalse(holding.preparing)
        assertEquals(20_000, holding.remainingMs)
        assertEquals(1f / 3f, holding.phaseFraction, 0.001f)

        val second = stretchPosition(plan, stepStartMs(plan, 1))
        assertEquals(1, second.index)
        assertTrue(second.preparing)
        assertEquals(5_000, second.remainingMs)

        assertTrue(stretchPosition(plan, planSeconds(plan) * 1000L).done)
        assertFalse(stretchPosition(plan, planSeconds(plan) * 1000L - 1).done)
        assertTrue(stretchPosition(emptyList(), 0).done)
    }

    @Test fun pausingStopsTheClock() {
        var run = StretchRun(startedAt = 1_000)
        run = run.pause(11_000)
        assertEquals(10_000, run.position(50_000))
        run = run.resume(50_000)
        assertEquals(15_000, run.position(55_000))
        assertEquals(run, run.resume(60_000))
        assertEquals(15, run.loggedSeconds(55_200))
    }

    @Test fun skippingMovesOnWithoutLoggingTheSkippedTime() {
        var run = StretchRun(startedAt = 0)
        run = run.next(plan, 2_000)
        assertEquals(stepStartMs(plan, 1), run.position(2_000))
        assertEquals(2, run.loggedSeconds(2_000))
        // Skipping past the last step finishes the routine.
        run = run.seek(plan, plan.size, 3_000)
        assertTrue(stretchPosition(plan, run.position(3_000)).done)
    }

    @Test fun previousRestartsTheStepOrStepsBackWhenItHasJustBegun() {
        var run = StretchRun(startedAt = 0).seek(plan, 2, 0)
        // 1 s into step 2: back to step 1.
        assertEquals(stepStartMs(plan, 1), run.previous(plan, 1_000).position(1_000))
        // 10 s into step 2: restart step 2.
        assertEquals(stepStartMs(plan, 2), run.previous(plan, 10_000).position(10_000))
        // The first step can only restart.
        run = StretchRun(startedAt = 0)
        assertEquals(0, run.previous(plan, 1_000).position(1_000))
    }

    @Test fun routinesAndSuggestions() {
        assertEquals(4, StretchRoutines.all.map { it.id }.toSet().size)
        assertEquals(Stretches.all.size, Stretches.all.map { it.id }.toSet().size)
        assertTrue(StretchRoutines.all.all { r -> r.stretches.all { it in Stretches.all } })
        assertEquals(StretchRoutines.afterRide, StretchRoutines.suggestedAfter("motorcycle"))
        assertEquals(StretchRoutines.afterRun, StretchRoutines.suggestedAfter("hiking"))
        assertEquals(StretchRoutines.morning, StretchRoutines.suggestedAfter(null))
        assertEquals(StretchRoutines.afterRun, StretchRoutines.of("gone"))
        // Ids are stable; the UI and saved state rely on them.
        assertEquals("after-run", StretchRoutines.afterRun.id)
        assertEquals("childs-pose", Stretches.childsPose.id)
    }
}

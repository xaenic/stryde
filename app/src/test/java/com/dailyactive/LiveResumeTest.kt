package com.dailyactive

import com.dailyactive.domain.GeoFix
import com.dailyactive.domain.IntervalCheckpoint
import com.dailyactive.domain.IntervalPlan
import com.dailyactive.domain.IntervalResumePlan
import com.dailyactive.domain.IntervalTimer
import com.dailyactive.domain.IntervalTimerState
import com.dailyactive.domain.LiveResume
import com.dailyactive.domain.LiveTrackCheckpoint
import com.dailyactive.domain.OemBattery
import com.dailyactive.domain.TrackRecorder
import com.dailyactive.domain.TrackResumePlan
import com.dailyactive.domain.TrackStats
import com.dailyactive.domain.checkpoint
import com.dailyactive.domain.planIntervalResume
import com.dailyactive.domain.planTrackResume
import com.dailyactive.domain.shouldAskBatteryOnStart
import com.dailyactive.domain.shouldNotifyUpdate
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveResumeTest {
    private val t0 = 1_800_000_000_000L
    private val running = LiveTrackCheckpoint(
        typeId = "hiking", name = "Hiking", startedAt = t0, savedAt = t0 + 600_000, miles = false,
        autoPause = true, trailId = 4, targetPaceSeconds = 360, elapsedMs = 600_000, movingSeconds = 540.0,
        meters = 1_500.0, elevationGain = 42.0,
    )

    @Test fun checkpointRoundTripsThroughJsonAndKeepsEveryChoice() {
        val json = Json { encodeDefaults = true }
        val back = json.decodeFromString<LiveTrackCheckpoint>(json.encodeToString(running))
        assertEquals(running, back)
        // Older or newer builds may add fields: unknown keys are ignored, missing ones default.
        val lenient = Json { ignoreUnknownKeys = true }
        val minimal = lenient.decodeFromString<LiveTrackCheckpoint>(
            """{"typeId":"jogging","name":"Jog","startedAt":1,"savedAt":2,"future":true}""",
        )
        assertEquals(0.0, minimal.meters, 0.0)
        assertTrue(minimal.autoPause)
        assertNull(minimal.trailId)
    }

    @Test fun statsCheckpointCopiesTotalsAndPauseState() {
        val stats = TrackStats(elapsedMs = 90_000, movingSeconds = 80.0, meters = 250.0, elevationGain = 3.0, autoPaused = true)
        val saved = stats.checkpoint(running, paused = false, nowWall = t0 + 99)
        assertEquals(90_000, saved.elapsedMs)
        assertEquals(250.0, saved.meters, 0.0)
        assertTrue(saved.autoPaused)
        assertFalse(saved.paused)
        assertEquals(t0 + 99, saved.savedAt)
        assertEquals(running.startedAt, saved.startedAt)
        assertEquals(4L, saved.trailId)
    }

    @Test fun shortKillWhileRunningCountsTheGap() {
        val plan = planTrackResume(running, running.savedAt + 45_000)
        assertEquals(TrackResumePlan.Continue(645_000, paused = false, creditedMs = 45_000, heldPaused = false), plan)
    }

    @Test fun longGapResumesPausedWithoutInventingTime() {
        val plan = planTrackResume(running, running.savedAt + LiveResume.MAX_CREDIT_MS + 1)
        assertEquals(TrackResumePlan.Continue(600_000, paused = true, creditedMs = 0, heldPaused = true), plan)
    }

    @Test fun pausedOrAutoPausedTracksGetNoCredit() {
        val paused = planTrackResume(running.copy(paused = true), running.savedAt + 60_000)
        assertEquals(TrackResumePlan.Continue(600_000, paused = true, creditedMs = 0, heldPaused = false), paused)
        val idle = planTrackResume(running.copy(autoPaused = true), running.savedAt + 60_000)
        assertEquals(TrackResumePlan.Continue(600_000, paused = false, creditedMs = 0, heldPaused = false), idle)
    }

    @Test fun clockSetBackwardsIsNoGap() {
        assertEquals(
            TrackResumePlan.Continue(600_000, paused = false, creditedMs = 0, heldPaused = false),
            planTrackResume(running, running.savedAt - 3_600_000),
        )
    }

    @Test fun staleRecordingIsSavedOrDroppedNotResumed() {
        val later = running.savedAt + LiveResume.STALE_MS + 1
        assertEquals(TrackResumePlan.Finish(600_000), planTrackResume(running, later))
        val trivial = running.copy(elapsedMs = 20_000, meters = 10.0)
        assertEquals(TrackResumePlan.Discard, planTrackResume(trivial, later))
        // A short but real distance is still worth keeping.
        assertEquals(TrackResumePlan.Finish(20_000), planTrackResume(trivial.copy(meters = 150.0), later))
    }

    @Test fun restoredRecorderCarriesTotalsAndStartsANewLeg() {
        val recorder = TrackRecorder(0, autoPause = false)
        recorder.restore(600_000, 1_500.0, 540.0, 42.0, paused = false, nowMs = 50_000)
        val start = recorder.stats(50_000)
        assertEquals(600_000, start.elapsedMs)
        assertEquals(1_500.0, start.meters, 0.0)
        assertEquals(42.0, start.elevationGain!!, 0.0)
        assertEquals(610_000, recorder.stats(60_000).elapsedMs)
        // The first fix after a restart anchors a new leg instead of jumping from the old position.
        val first = recorder.record(GeoFix(10.0, 123.0, null, 5.0, 61_000, 1.5))
        assertEquals(0.0, first!!.leg.meters, 0.0)
        val second = recorder.record(GeoFix(10.0001, 123.0, null, 5.0, 69_000, 1.5))
        assertTrue(second!!.leg.meters > 5)
        assertTrue(recorder.stats(69_000).meters > 1_505)
    }

    @Test fun restoredPausedRecorderKeepsItsClockStill() {
        val recorder = TrackRecorder(0, autoPause = true)
        recorder.restore(300_000, 800.0, 290.0, null, paused = true, nowMs = 1_000)
        assertTrue(recorder.paused)
        assertEquals(300_000, recorder.stats(500_000).elapsedMs)
        recorder.setPaused(false, 500_000)
        assertEquals(305_000, recorder.stats(505_000).elapsedMs)
    }

    private val plan = IntervalPlan("Test", warmup = 60, work = 30, rest = 30, rounds = 3, cooldown = 0)

    @Test fun intervalTimerStateRoundTripsOnANewClock() {
        val timer = IntervalTimer(plan, 1_000)
        timer.advance(1_000 + 75_000) // warm-up done, 15 s into the first work phase
        val state = timer.state(1_000 + 75_000)
        assertEquals(IntervalTimerState(1, 15_000, 60_000, paused = false), state)
        val restored = IntervalTimer.restore(plan, state, 9_000_000)
        assertEquals(timer.advance(76_000 + 5_000), restored.advance(9_005_000))
    }

    @Test fun pausedIntervalTimerStaysPausedAfterRestore() {
        val timer = IntervalTimer(plan, 0)
        timer.toggle(10_000)
        val restored = IntervalTimer.restore(plan, timer.state(50_000), 0)
        assertTrue(restored.paused)
        assertEquals(50_000, restored.advance(1_000_000).remainingMs)
    }

    private fun interval(state: IntervalTimerState) = IntervalCheckpoint(plan, "jogging", t0, t0 + 100_000, state)

    @Test fun intervalResumeCreditsShortGapsAndRollsIntoNextPhase() {
        val saved = interval(IntervalTimerState(1, 25_000, 60_000, paused = false))
        val plan = planIntervalResume(saved, saved.savedAt + 10_000) as IntervalResumePlan.Continue
        assertFalse(plan.heldPaused)
        val timer = IntervalTimer.restore(this.plan, plan.timer, 0)
        // 25 s + 10 s into a 30 s work phase: 5 s into the rest that follows.
        val position = timer.advance(0)
        assertEquals(2, position.index)
        assertEquals(25_000, position.remainingMs)
    }

    @Test fun intervalResumeHoldsPausedAfterLongGapAndFinishesWhenStale() {
        val saved = interval(IntervalTimerState(1, 25_000, 60_000, paused = false))
        val held = planIntervalResume(saved, saved.savedAt + LiveResume.MAX_CREDIT_MS + 1) as IntervalResumePlan.Continue
        assertTrue(held.heldPaused)
        assertTrue(held.timer.paused)
        assertEquals(25_000, held.timer.phaseElapsedMs)
        assertEquals(IntervalResumePlan.Finish(85_000), planIntervalResume(saved, saved.savedAt + LiveResume.STALE_MS + 1))
        val early = interval(IntervalTimerState(0, 20_000, 0, paused = false))
        assertEquals(IntervalResumePlan.Discard, planIntervalResume(early, early.savedAt + LiveResume.STALE_MS + 1))
    }

    @Test fun oemBrandsMapToTheirBatterySettings() {
        assertEquals(OemBattery.XIAOMI, OemBattery.of("Xiaomi", "Redmi"))
        assertEquals(OemBattery.XIAOMI, OemBattery.of("unknown", "POCO"))
        assertEquals(OemBattery.ONEPLUS, OemBattery.of("OnePlus", "OnePlus"))
        assertEquals(OemBattery.REALME, OemBattery.of("realme", "realme"))
        assertEquals(OemBattery.OPPO, OemBattery.of("OPPO", "OPPO"))
        assertEquals(OemBattery.VIVO, OemBattery.of("vivo", "iQOO"))
        assertEquals(OemBattery.SAMSUNG, OemBattery.of("samsung", "samsung"))
        assertNull(OemBattery.of("Google", "google"))
        assertNull(OemBattery.of(null, null))
    }

    @Test fun batteryIsAskedOnceAndUpdatesNotifiedOncePerVersion() {
        assertTrue(shouldAskBatteryOnStart(alreadyAsked = false, ignoringOptimizations = false))
        assertFalse(shouldAskBatteryOnStart(alreadyAsked = true, ignoringOptimizations = false))
        assertFalse(shouldAskBatteryOnStart(alreadyAsked = false, ignoringOptimizations = true))
        assertTrue(shouldNotifyUpdate(availableCode = 12, installedCode = 11, lastNotifiedCode = 0))
        assertFalse(shouldNotifyUpdate(availableCode = 12, installedCode = 11, lastNotifiedCode = 12))
        assertFalse(shouldNotifyUpdate(availableCode = 11, installedCode = 11, lastNotifiedCode = 0))
    }
}

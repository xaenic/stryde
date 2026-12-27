package com.dailyactive

import android.Manifest
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.dailyactive.coach.IntervalPlaybackControl
import com.dailyactive.coach.IntervalService
import com.dailyactive.data.TrackPoint
import com.dailyactive.domain.IntervalCheckpoint
import com.dailyactive.domain.IntervalPlan
import com.dailyactive.domain.IntervalTimerState
import com.dailyactive.domain.LiveTrackCheckpoint
import com.dailyactive.platform.background.LiveSessionStore
import com.dailyactive.platform.background.UPDATE_WORK
import com.dailyactive.platform.background.scheduleUpdateCheck
import com.dailyactive.platform.tracking.Tracking
import com.dailyactive.platform.tracking.TrackingService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A restarted service (Android's sticky restart, or Stryde reopened) picks up the saved session. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackgroundRestoreTest {
    private val app get() = ApplicationProvider.getApplicationContext<DailyActiveApp>()

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    @After fun tearDown() {
        LiveSessionStore.clearTrack(app)
        LiveSessionStore.clearInterval(app)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun waitFor(what: String, check: () -> Boolean) {
        val until = System.currentTimeMillis() + 10_000
        while (!check()) {
            assertTrue("timed out waiting for $what", System.currentTimeMillis() < until)
            idle()
            Thread.sleep(20)
        }
    }

    @Test fun stickyRestartResumesTheSavedRecording() {
        val now = System.currentTimeMillis()
        LiveSessionStore.saveTrack(
            app,
            LiveTrackCheckpoint(
                typeId = "hiking", name = "Morning hike", startedAt = now - 700_000, savedAt = now - 5_000,
                autoPause = false, trailId = 7, targetPaceSeconds = 420,
                elapsedMs = 600_000, movingSeconds = 550.0, meters = 1_500.0, elevationGain = 30.0,
            ),
            now = true,
        )
        // Android restarts a START_STICKY service with a null intent.
        val controller = Robolectric.buildService(TrackingService::class.java, null).create()
        assertEquals(android.app.Service.START_STICKY, controller.get().onStartCommand(null, 0, 1))
        idle()

        val live = Tracking.live.value
        assertNotNull("service didn't resume the recording", live)
        assertEquals("hiking", live!!.typeId)
        assertEquals("Morning hike", live.name)
        assertEquals(7L, live.trailId)
        assertEquals(420, live.targetPace?.seconds)
        assertFalse(live.autoPause)
        assertFalse(live.paused)
        assertEquals(1_500.0, live.stats.meters, 0.01)
        // Ten minutes recorded plus the five seconds the process was gone.
        assertTrue("elapsed ${live.stats.elapsedMs}", live.stats.elapsedMs >= 605_000)
        assertEquals(301, shadowOf(controller.get()).lastForegroundNotificationId)

        // Killed again without a stop: the checkpoint stays for the next restart.
        controller.destroy()
        val kept = LiveSessionStore.loadTrack(app)
        assertNotNull(kept)
        assertTrue(kept!!.elapsedMs >= 605_000)
        assertNull(Tracking.live.value)
    }

    @Test fun staleRecordingIsSavedWithItsRoute() {
        runBlocking {
            app.graph.types.ensureBuiltIns()
            app.graph.db.tracks().clearStaged()
            app.graph.db.tracks().insert(
                listOf(
                    TrackPoint(lat = 10.0, lon = 123.0, altitude = null, accuracy = 5.0, time = 1, segmentMeters = 0.0, segmentSeconds = 0.0, smoothedAltitude = null),
                    TrackPoint(lat = 10.01, lon = 123.0, altitude = null, accuracy = 5.0, time = 2, segmentMeters = 1_100.0, segmentSeconds = 600.0, smoothedAltitude = null),
                ),
            )
        }
        val old = System.currentTimeMillis() - 10 * 3600_000L
        LiveSessionStore.saveTrack(
            app,
            LiveTrackCheckpoint(
                typeId = "jogging", name = "Jogging", startedAt = old - 900_000, savedAt = old,
                elapsedMs = 900_000, movingSeconds = 850.0, meters = 2_000.0,
            ),
            now = true,
        )
        val controller = Robolectric.buildService(TrackingService::class.java, Intent().setAction("com.dailyactive.tracking.RESUME"))
            .create().startCommand(0, 1)
        waitFor("the interrupted session to be saved") { Tracking.completed.value != null }
        val id = Tracking.completed.value!!
        Tracking.consumeCompletion(app, id)
        val saved = runBlocking { app.graph.sessions.all.first() }.map { it.session }.single { it.id == id }
        assertEquals("jogging", saved.typeId)
        assertEquals("gps", saved.source)
        assertEquals(900, saved.durationSec)
        assertEquals(2_000.0, saved.distanceM!!, 0.01)
        assertEquals(2, runBlocking { app.graph.db.tracks().observe(id).first() }.size)
        assertNull(LiveSessionStore.loadTrack(app))
        controller.destroy()
    }

    @Test fun intervalTimerResumesWhereItWas() {
        val plan = IntervalPlan("Hill repeats", warmup = 0, work = 60, rest = 30, rounds = 4, cooldown = 0)
        val now = System.currentTimeMillis()
        LiveSessionStore.saveInterval(
            app, IntervalCheckpoint(plan, "jogging", now - 200_000, now, IntervalTimerState(2, 10_000, 150_000, paused = true)), now = true,
        )
        val controller = Robolectric.buildService(IntervalService::class.java, null).create()
        controller.get().onStartCommand(null, 0, 1)
        idle()
        val state = IntervalPlaybackControl.state.value
        assertNotNull("interval timer didn't resume", state)
        assertEquals("Hill repeats", state!!.plan.name)
        assertEquals(2, state.phaseIndex)
        assertTrue(state.paused)
        assertEquals(50_000, state.remainingMs)
        controller.destroy()
        IntervalPlaybackControl.publish(null)
        assertNotNull(LiveSessionStore.loadInterval(app))
    }

    @Test fun updateCheckIsOneUniqueJob() {
        scheduleUpdateCheck(app)
        scheduleUpdateCheck(app)
        val jobs = WorkManager.getInstance(app).getWorkInfosForUniqueWork(UPDATE_WORK).get()
        assertEquals(1, jobs.size)
    }
}

package com.dailyactive

import android.Manifest
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.dailyactive.data.TrackPoint
import com.dailyactive.domain.LiveTrackCheckpoint
import com.dailyactive.platform.background.LiveSessionStore
import com.dailyactive.platform.tracking.Tracking
import com.dailyactive.platform.tracking.TrackingService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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

/** Discarding a recording leaves nothing behind: no session, no staged route, no checkpoint. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiscardRecordingTest {
    private val app get() = ApplicationProvider.getApplicationContext<DailyActiveApp>()
    private val tracks get() = app.graph.db.tracks()

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        runBlocking {
            app.graph.types.ensureBuiltIns()
            tracks.clearStaged()
            tracks.insert(
                (0 until 5).map { i ->
                    TrackPoint(lat = 10.0 + i * 0.001, lon = 123.0, altitude = null, accuracy = 5.0, time = i * 1_000L,
                        segmentMeters = if (i == 0) 0.0 else 110.0, segmentSeconds = if (i == 0) 0.0 else 40.0, smoothedAltitude = null)
                },
            )
        }
        val now = System.currentTimeMillis()
        LiveSessionStore.saveTrack(
            app,
            LiveTrackCheckpoint(
                typeId = "jogging", name = "Evening jog", startedAt = now - 300_000, savedAt = now - 2_000,
                elapsedMs = 290_000, movingSeconds = 160.0, meters = 440.0,
            ),
            now = true,
        )
    }

    @After fun tearDown() {
        LiveSessionStore.clearTrack(app)
        Tracking.update(null)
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

    private fun staged() = runBlocking { tracks.observeStaged().first() }
    private fun sessions() = runBlocking { app.graph.sessions.all.first() }

    private fun assertNothingLeft() {
        waitFor("the staged route to be cleared") { staged().isEmpty() }
        assertNull(LiveSessionStore.loadTrack(app))
        assertTrue("a session was saved", sessions().none { it.session.source == "gps" })
        assertNull(Tracking.live.value)
        assertNull(Tracking.completed.value)
    }

    @Test fun discardingALiveRecordingSavesNothing() {
        val before = sessions().size
        val controller = Robolectric.buildService(TrackingService::class.java, Intent().setAction("com.dailyactive.tracking.RESUME"))
            .create().startCommand(0, 1)
        idle()
        assertNotNull("the recording didn't resume", Tracking.live.value)

        controller.withIntent(Intent().setAction("com.dailyactive.tracking.DISCARD")).startCommand(0, 2)
        idle()
        assertNothingLeft()
        assertEquals(before, sessions().size)
        // Destroying the stopped service must not write the checkpoint back.
        controller.destroy()
        assertNull(LiveSessionStore.loadTrack(app))
    }

    @Test fun discardIsSafeWhenTheServiceAlreadyDied() {
        assertNull(Tracking.live.value)
        val controller = Robolectric.buildService(TrackingService::class.java, Intent().setAction("com.dailyactive.tracking.DISCARD"))
            .create().startCommand(0, 1)
        idle()
        assertNothingLeft()
        controller.destroy()
    }

    @Test fun storedStateIsClearedWithoutTheService() {
        runBlocking { Tracking.discardStored(app) }
        assertNothingLeft()
    }
}

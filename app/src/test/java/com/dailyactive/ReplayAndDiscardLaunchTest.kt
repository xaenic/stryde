package com.dailyactive

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.Session
import com.dailyactive.data.TrackPoint
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.TrackStats
import com.dailyactive.platform.background.LiveSessionStore
import com.dailyactive.platform.tracking.LiveTrack
import com.dailyactive.platform.tracking.Tracking
import com.dailyactive.platform.tracking.TrackingService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Route replay from session detail (motion on and off), and discarding a recording from the UI. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReplayAndDiscardLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<DailyActiveApp>()
    private val graph get() = context.graph

    @Before fun setUp() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(context)
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = 0f) }
            com.dailyactive.ui.map.saveTileUrl(context, "https://127.0.0.1:1/{z}/{x}/{y}.png")
        }
    }

    @After fun tearDown() {
        Tracking.update(null)
        Tracking.askDiscard(false)
        LiveSessionStore.clearTrack(context)
    }

    private fun advance(ms: Long) = compose.mainClock.advanceTimeBy(ms)

    private fun awaitText(label: String, substring: Boolean = false) = compose.waitUntil(5_000) {
        advance(32)
        compose.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(label: String, substring: Boolean = false, last: Boolean = false) {
        awaitText(label, substring)
        val nodes = compose.onAllNodesWithText(label, substring = substring)
        nodes[if (last) nodes.fetchSemanticsNodes().lastIndex else 0].performSemanticsAction(SemanticsActions.OnClick)
        advance(1_500)
    }

    private fun awaitDescription(label: String) = compose.waitUntil(5_000) {
        advance(32)
        compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
    }

    private fun clickDescription(label: String) {
        awaitDescription(label)
        compose.onAllNodesWithContentDescription(label)[0].performSemanticsAction(SemanticsActions.OnClick)
        advance(1_500)
    }

    private fun scrollToKey(key: String) {
        var done = false
        compose.waitUntil(10_000) {
            advance(32)
            val lists = compose.onAllNodes(hasScrollToKeyAction())
            done = (0 until lists.fetchSemanticsNodes().size).any { runCatching { lists[it].performScrollToKey(key) }.isSuccess }
            done
        }
        advance(500)
    }

    /** A 2.3 km jog with a pause in the middle (a leg that doesn't connect). */
    private fun seedSession(place: String): Long = runBlocking {
        val id = graph.sessions.save(
            Session(typeId = "jogging", startAt = System.currentTimeMillis(), epochDay = 0,
                durationSec = 900, distanceM = 2_300.0, place = place, source = "gps"),
            emptyList(),
        )
        graph.db.tracks().insert((0 until 22).map { i ->
            val connects = i != 0 && i != 11
            TrackPoint(sessionId = id, lat = 14.0 + i * 0.001, lon = 121.0, altitude = 20.0 + i, accuracy = 4.0,
                time = i * 30_000L, segmentMeters = if (connects) 111.0 else 0.0, segmentSeconds = if (connects) 25.0 + i else 0.0,
                smoothedAltitude = 20.0 + i)
        })
        id
    }

    @Test fun replayShowsTheWholeRouteAndAScrubberWithMotionOff() {
        seedSession("Harbour Loop")
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            click("History")
            click("Harbour Loop", substring = true)
            click("Replay")
            awaitText("Motion is off", substring = true)
            awaitText("ELEVATION")
            awaitDescription("Replay position")
            // Nothing plays by itself, so there is no play button.
            assertTrue(compose.onAllNodesWithContentDescription("Pause").fetchSemanticsNodes().isEmpty())
            clickDescription("Restart")
            clickDescription("Back")
            compose.waitUntil(5_000) {
                advance(32)
                compose.onAllNodesWithText("Motion is off", substring = true).fetchSemanticsNodes().isEmpty()
            }
            awaitText("Replay")
        }
    }

    @Test fun replayPlaysThroughAndCanBeRestarted() {
        seedSession("Ridge Run")
        runBlocking { graph.settings.update { it.copy(animationSpeed = 1f) } }
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            click("History")
            click("Ridge Run", substring = true)
            click("Replay")
            // It starts playing at once...
            awaitDescription("Pause")
            clickDescription("Playback speed 1x")
            awaitDescription("Playback speed 2x")
            // ...and a 2.3 km route takes under 15 s at 1x, so well under that at 2x.
            advance(20_000)
            awaitDescription("Play")
            awaitText("Split 2", substring = true)
            clickDescription("Restart")
            awaitDescription("Pause")
            clickDescription("Pause")
            awaitDescription("Play")
        }
    }

    @Test fun discardFromTheLiveRecordingSavesNothingAndGoesBack() {
        runBlocking {
            graph.db.tracks().clearStaged()
            graph.db.tracks().insert(listOf(
                TrackPoint(lat = 14.0, lon = 121.0, altitude = null, accuracy = 5.0, time = 0, segmentMeters = 0.0, segmentSeconds = 0.0, smoothedAltitude = null),
            ))
            // A pin dropped during the recording goes with it.
            graph.pins.drop(com.dailyactive.domain.PinKind.WATER, "", RouteCoordinate(14.0, 121.0), null)
        }
        val sessionsBefore = runBlocking { graph.sessions.all.first() }.size
        Tracking.update(
            LiveTrack(
                "jogging", "Jogging",
                stats = TrackStats(elapsedMs = 65_000, movingSeconds = 60.0, meters = 1_200.0, currentSpeed = 3.0),
                position = RouteCoordinate(14.0, 121.0), accuracy = 6.0, locating = false,
            ),
        )
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            scrollToKey("start-tracking")
            click("View tracking")
            awaitText("GPS strong")
            // Changing your mind keeps the recording.
            click("Discard")
            awaitText("Discard this recording?")
            click("Keep recording")
            assertTrue(compose.onAllNodesWithText("Discard this recording?").fetchSemanticsNodes().isEmpty())
            assertEquals("Jogging", Tracking.live.value?.name)

            click("Discard")
            awaitText("Discard this recording?")
            click("Discard", last = true)
            // The UI asked the service; run that command the way Android would.
            val intent = shadowOf(context).nextStartedService
            assertEquals(TrackingService.DISCARD, intent.action)
            org.robolectric.Robolectric.buildService(TrackingService::class.java, intent).create().startCommand(0, 1).destroy()
            compose.waitUntil(10_000) {
                advance(32)
                runBlocking { graph.db.tracks().observeStaged().first() }.isEmpty()
            }
            awaitText("Recording discarded")
            // Back where it started.
            awaitText("Start activity")
        }
        assertNull(Tracking.live.value)
        assertNull(LiveSessionStore.loadTrack(context))
        assertEquals(sessionsBefore, runBlocking { graph.sessions.all.first() }.size)
        assertTrue(runBlocking { graph.db.pins().observeStaged().first() }.isEmpty())
    }

    @Test fun aJustFinishedRecordingCanStillBeDiscarded() {
        val id = seedSession("Second Thoughts")
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            Tracking.finished(id)
            click("Discard recording")
            awaitText("Discard this recording?")
            click("Discard", last = true)
            compose.waitUntil(10_000) {
                advance(32)
                runBlocking { graph.sessions.get(id) } == null
            }
        }
        assertTrue(runBlocking { graph.db.tracks().observe(id).first() }.isEmpty())
        assertFalse(runBlocking { graph.sessions.all.first() }.any { it.session.id == id })
    }
}

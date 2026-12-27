package com.dailyactive

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.AppSettings
import com.dailyactive.data.Session
import com.dailyactive.data.TrackPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Stats → Segments, and making a segment from a session's route through to its leaderboard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SegmentsLaunchTest {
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

    @After fun resetSettings() = runBlocking { graph.settings.update { AppSettings() } }

    private fun advance(ms: Long) = compose.mainClock.advanceTimeBy(ms)

    private fun has(label: String, substring: Boolean = false) =
        compose.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun awaitText(label: String, substring: Boolean = false) = compose.waitUntil(10_000) {
        advance(32)
        has(label, substring)
    }

    private fun click(label: String, substring: Boolean = false) {
        awaitText(label, substring)
        compose.onAllNodesWithText(label, substring = substring)[0].performSemanticsAction(SemanticsActions.OnClick)
        advance(1_500)
    }

    private fun typeInto(text: String) {
        compose.waitUntil(10_000) {
            advance(32)
            compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement(text)
        advance(300)
    }

    private fun clickDescription(label: String) {
        compose.waitUntil(10_000) {
            advance(32)
            compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithContentDescription(label)[0].performSemanticsAction(SemanticsActions.OnClick)
        advance(1_000)
    }

    private fun scrollToKey(key: String) {
        compose.waitUntil(10_000) {
            advance(32)
            val lists = compose.onAllNodes(hasScrollToKeyAction())
            (0 until lists.fetchSemanticsNodes().size).any { runCatching { lists[it].performScrollToKey(key) }.isSuccess }
        }
        advance(500)
    }

    private fun dismissCelebrations() {
        repeat(20) {
            val label = listOf("Tap to continue", "Next (", "Continue").firstOrNull { has(it, substring = it != "Continue") } ?: return
            compose.onAllNodesWithText(label, substring = label != "Continue")[0].performSemanticsAction(SemanticsActions.OnClick)
            advance(1_200)
        }
    }

    /** A 2.3 km jog north, a fix every 111 m. */
    private fun seedSession(place: String, daysAgo: Int, secondsPerPoint: Int): Long = runBlocking {
        val start = System.currentTimeMillis() - daysAgo * 86_400_000L
        val id = graph.sessions.save(
            Session(typeId = "jogging", startAt = start, epochDay = 0, durationSec = 21 * secondsPerPoint,
                distanceM = 2_331.0, place = place, source = "gps"),
            emptyList(),
        )
        graph.db.tracks().insert((0 until 22).map { i ->
            TrackPoint(sessionId = id, lat = 14.0 + i * 0.001, lon = 121.0, altitude = 20.0 + i * 2, accuracy = 4.0,
                time = start + i * secondsPerPoint * 1_000L, segmentMeters = if (i == 0) 0.0 else 111.0,
                segmentSeconds = if (i == 0) 0.0 else secondsPerPoint.toDouble(), smoothedAltitude = 20.0 + i * 2)
        })
        id
    }

    @Test fun statsOpensAnEmptySegmentsList() {
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            dismissCelebrations()
            compose.onAllNodesWithText("Stats")[0].performSemanticsAction(SemanticsActions.OnClick)
            advance(1_500)
            dismissCelebrations()
            scrollToKey("route-maps")
            click("Segments")
            awaitText("No segments yet")
            assertTrue(has("Create segment", substring = true))
        }
    }

    @Test fun createASegmentFromASessionAndSeeItsLeaderboard() = runSegmentFlow(motion = 0f)

    @Test fun theSegmentFlowWorksWithMotionOn() = runSegmentFlow(motion = 1f)

    private fun runSegmentFlow(motion: Float) {
        runBlocking { graph.settings.update { it.copy(animationSpeed = motion) } }
        seedSession("Slow Seawall Jog", daysAgo = 3, secondsPerPoint = 40)
        val fast = seedSession("Quick Seawall Jog", daysAgo = 1, secondsPerPoint = 30)
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            advance(3_000)
            dismissCelebrations()
            click("History")
            click("Quick Seawall Jog", substring = true)
            scrollToKey("segments")
            click("Create segment")
            awaitText("Save segment")
            awaitText("Drag the two handles", substring = true)
            typeInto("Seawall sprint")
            click("Save segment")

            // The segment screen: its facts, then both efforts once the background match lands.
            awaitText("Seawall sprint")
            awaitText("Average grade")
            awaitText("Your best")
            assertTrue(compose.onAllNodesWithContentDescription("Gold medal").fetchSemanticsNodes().isNotEmpty())
            scrollToKey("trend")
            awaitText("Effort times")
            scrollToKey("efforts-header")
            awaitText("PR")
            val segment = runBlocking { graph.db.segments().all().single() }
            assertEquals("jogging", segment.typeId)
            assertEquals(2, runBlocking { graph.db.segments().observeEfforts(segment.id).first() }.size)

            // Back on the session it came from, the effort is listed with its place.
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            advance(1_500)
            awaitText("Quick Seawall Jog", substring = true)
            scrollToKey("segments")
            awaitText("#1 of 2", substring = true)
            assertTrue(has("Seawall sprint"))
            assertTrue(runBlocking { graph.db.segments().observeBoardsFor(fast).first() }.size == 2)

            // Rename from the segment screen.
            click("Seawall sprint")
            awaitText("Your best")
            clickDescription("Rename segment")
            typeInto("Seawall dash")
            click("Save")
            awaitText("Seawall dash")

            // Delete it: the leaderboard goes, the sessions stay.
            clickDescription("Delete segment")
            click("Delete")
            compose.waitUntil(10_000) { advance(32); runBlocking { graph.db.segments().all().isEmpty() } }
            assertTrue(runBlocking { graph.db.sessions().get(fast) } != null)
        }
    }
}

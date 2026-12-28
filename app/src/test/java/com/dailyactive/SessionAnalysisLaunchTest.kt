package com.dailyactive

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.AppSettings
import com.dailyactive.data.Session
import com.dailyactive.data.TrackPoint
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.sin

/** Session detail's Analysis row opens the analysis screen, which scrubs, with motion on and off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SessionAnalysisLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<DailyActiveApp>()
    private val graph get() = app.graph

    @Before fun setUp() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app)
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = 0f) }
            // A local address that refuses connections keeps the map offline.
            com.dailyactive.ui.map.saveTileUrl(app, "https://127.0.0.1:1/{z}/{x}/{y}.png")
        }
    }

    @After fun reset() = runBlocking { graph.settings.update { AppSettings() } }

    @Test fun analysisOpensWithMotionOn() = tour(1f)

    @Test fun analysisOpensWithMotionOff() = tour(0f)

    @Test fun shortRoutesHaveNoAnalysisRow() {
        seed("Short Loop", points = 8)
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            click("History")
            click("Short Loop", substring = true)
            scrollToKey("extras")
            awaitText("Route")
            assertTrue(compose.onAllNodesWithText("Splits & charts").fetchSemanticsNodes().isEmpty())
        }
    }

    private fun tour(speed: Float) {
        runBlocking { graph.settings.update { it.copy(onboardingDone = true, animationSpeed = speed) } }
        seed("Hill Loop", points = 40)
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            click("History")
            click("Hill Loop", substring = true)
            scrollToKey("extras")
            click("Splits & charts")
            awaitText("Analysis")
            awaitText("GAIN")
            awaitText("HIGHEST")
            awaitText("Drag along a chart", substring = true)
            dismissCelebrations()
            compose.onAllNodesWithTag("analysis-elevation-chart")[0].performTouchInput { swipeRight() }
            advance(500)
            awaitText("grade", substring = true)
            clickDescription("Clear map marker")
            awaitText("Drag along a chart", substring = true)
            scrollToKey("analysis-splits")
            awaitText("Splits")
            scrollToKey("analysis-pace")
            awaitText("Avg", substring = true)
            clickDescription("Back")
            // Back restores the detail list where it was; bring the row into view again.
            advance(1_500)
            scrollToKey("extras")
            awaitText("Splits & charts")
        }
    }

    /** A jog north over a hill: 100 m legs, altitude rising and falling. */
    private fun seed(place: String, points: Int) = runBlocking {
        val id = graph.sessions.save(
            Session(typeId = "jogging", startAt = System.currentTimeMillis(), epochDay = 0,
                durationSec = points * 30, distanceM = (points - 1) * 100.0, place = place, source = "gps"),
            emptyList(),
        )
        graph.db.tracks().insert((0 until points).map { i ->
            val altitude = 50.0 + 40 * sin(i / 6.0)
            TrackPoint(sessionId = id, lat = 14.0 + i * 0.0009, lon = 121.0, altitude = altitude, accuracy = 4.0,
                time = i * 30_000L, segmentMeters = if (i == 0) 0.0 else 100.0,
                segmentSeconds = if (i == 0) 0.0 else 25.0 + (i % 5), smoothedAltitude = if (i < 2) null else altitude)
        })
    }

    /** The first-session badges pop up over the screen; a real touch would land on them. */
    private fun dismissCelebrations() {
        val labels = listOf("Tap to continue", "Next (", "Continue")
        repeat(20) {
            advance(300)
            val label = labels.firstOrNull { compose.onAllNodesWithText(it, substring = true).fetchSemanticsNodes().isNotEmpty() } ?: return
            compose.onAllNodesWithText(label, substring = true)[0].performClick()
            advance(1_200)
        }
    }

    private fun advance(ms: Long) = compose.mainClock.advanceTimeBy(ms)

    private fun visibleTexts(): List<String> =
        compose.onAllNodes(androidx.compose.ui.test.isRoot().not()).fetchSemanticsNodes().mapNotNull { node ->
            node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString()
        }

    private fun awaitText(label: String, substring: Boolean = false) = try {
        compose.waitUntil(10_000) {
            advance(32)
            compose.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
        throw AssertionError("'$label' not shown; on screen: ${visibleTexts().take(40)}", e)
    }

    private fun click(label: String, substring: Boolean = false) {
        awaitText(label, substring)
        compose.onAllNodesWithText(label, substring = substring)[0].performSemanticsAction(SemanticsActions.OnClick)
        advance(1_500)
    }

    private fun clickDescription(label: String) {
        compose.waitUntil(5_000) {
            advance(32)
            compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithContentDescription(label)[0].performSemanticsAction(SemanticsActions.OnClick)
        advance(1_500)
    }

    private fun scrollToKey(key: String) {
        var done = false
        compose.waitUntil(10_000) {
            advance(32)
            val lists = compose.onAllNodes(hasScrollToKeyAction())
            done = (0 until lists.fetchSemanticsNodes().size).any { index ->
                runCatching { lists[index].performScrollToKey(key) }.isSuccess
            }
            done
        }
        assertTrue("no list holds $key", done)
        advance(500)
    }
}

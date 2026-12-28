package com.dailyactive

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.Session
import com.dailyactive.data.TrackPoint
import com.dailyactive.domain.MapStyle
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.TrackStats
import com.dailyactive.platform.tracking.LiveTrack
import com.dailyactive.platform.tracking.Tracking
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

/** The Strava-style maps on the JVM: live recording map, session hero map and charts, map style. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StravaMapsLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val graph get() = ApplicationProvider.getApplicationContext<DailyActiveApp>().graph
    private val context get() = ApplicationProvider.getApplicationContext<DailyActiveApp>()

    @Before fun setUp() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(context)
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = 0f) }
            // A local address that refuses connections keeps the test offline.
            com.dailyactive.ui.map.saveTileUrl(context, "https://127.0.0.1:1/{z}/{x}/{y}.png")
        }
    }

    @After fun tearDown() {
        Tracking.update(null)
    }

    private fun advance(ms: Long) = compose.mainClock.advanceTimeBy(ms)

    private fun awaitText(label: String, substring: Boolean = false) = compose.waitUntil(5_000) {
        advance(32)
        compose.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty()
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

    /** Scrolls whichever lazy list holds [key]; by key is direct, unlike searching by text with a paused clock. */
    private fun scrollToKey(key: String) {
        // Route analysis is computed off the main thread, so its items can arrive a moment later.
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

    @Test fun recordingShowsTheFullScreenMapWithASheetAndAStatsView() {
        Tracking.update(
            LiveTrack(
                "jogging", "Jogging",
                stats = TrackStats(elapsedMs = 65_000, movingSeconds = 60.0, meters = 1_200.0, currentSpeed = 3.0, elevationGain = 12.0),
                position = RouteCoordinate(14.0, 121.0),
            ),
        )
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            scrollToKey("start-tracking")
            click("View tracking")
            awaitText("RECORDING")
            awaitText("Hold to finish")
            awaitText("Avg pace")
            clickDescription("Map style")
            click("Topo")
            clickDescription("Show stats only")
            awaitText("Moving time")
            click("Live map")
            awaitText("Hold to finish")
        }
        assertEquals(MapStyle.TOPO, runBlocking { com.dailyactive.ui.map.mapStyles(context).first() })
    }

    @Test fun sessionDetailShowsTheHeroMapSplitsAndLinkedCharts() {
        runBlocking {
            val id = graph.sessions.save(
                Session(typeId = "jogging", startAt = System.currentTimeMillis(), epochDay = 0,
                    durationSec = 900, distanceM = 2_300.0, place = "River Loop", source = "gps"),
                emptyList(),
            )
            graph.db.tracks().insert((0 until 22).map { i ->
                TrackPoint(sessionId = id, lat = 14.0 + i * 0.001, lon = 121.0, altitude = 20.0 + i, accuracy = 4.0,
                    time = i * 30_000L, segmentMeters = if (i == 0) 0.0 else 111.0, segmentSeconds = if (i == 0) 0.0 else 25.0 + i,
                    smoothedAltitude = 20.0 + i)
            })
        }
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            click("History")
            click("River Loop", substring = true)
            clickDescription("Expand map")
            awaitText("Route map")
            awaitText("Drag across a chart", substring = true)
            clickDescription("Back")
            scrollToKey("extras")
            click("Splits & charts")
            awaitText("Drag along a chart", substring = true)
            scrollToKey("analysis-splits")
            awaitText("Splits")
        }
    }

    @Test fun settingsHasOneMapStyleChoice() {
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            click("Settings")
            scrollToKey("map-style")
            click("Standard")
        }
        assertEquals(MapStyle.STANDARD, runBlocking { com.dailyactive.ui.map.mapStyles(context).first() })
    }
}

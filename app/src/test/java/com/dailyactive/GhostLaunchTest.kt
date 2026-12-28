package com.dailyactive

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.Session
import com.dailyactive.data.TrackPoint
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.TrackStats
import com.dailyactive.domain.haversine
import com.dailyactive.platform.background.LiveSessionStore
import com.dailyactive.platform.tracking.LiveTrack
import com.dailyactive.platform.tracking.Tracking
import com.dailyactive.ui.ghost.GhostChoice
import com.dailyactive.ui.ghost.GhostRace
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

/**
 * Racing a past activity end to end: picking it from the start screen's Options, the live pill
 * as the recording moves along the route, and the quiet result line on the saved session.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GhostLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<DailyActiveApp>()
    private val graph get() = context.graph
    private val legM = haversine(14.0, 121.0, 14.001, 121.0)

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
        GhostRace.choose(GhostChoice.Auto)
        LiveSessionStore.clearTrack(context)
    }

    private fun advance(ms: Long) = compose.mainClock.advanceTimeBy(ms)

    private fun awaitText(label: String, substring: Boolean = false, timeout: Long = 10_000) = compose.waitUntil(timeout) {
        advance(32)
        compose.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(label: String, substring: Boolean = false) {
        awaitText(label, substring)
        compose.onAllNodesWithText(label, substring = substring)[0].performSemanticsAction(SemanticsActions.OnClick)
        advance(1_500)
    }

    private fun scrollToKey(key: String) {
        compose.waitUntil(10_000) {
            advance(32)
            val lists = compose.onAllNodes(hasScrollToKeyAction())
            (0 until lists.fetchSemanticsNodes().size).any { runCatching { lists[it].performScrollToKey(key) }.isSuccess }
        }
        advance(500)
    }

    /** A 1.1 km jog north from (14, 121): ten legs of 111 m. */
    private fun seedRun(place: String, durationSec: Int, startAt: Long): Long = runBlocking {
        val id = graph.sessions.save(
            Session(typeId = "jogging", startAt = startAt, epochDay = 0, durationSec = durationSec,
                distanceM = 10 * legM, place = place, source = "gps"),
            emptyList(),
        )
        graph.db.tracks().insert((0..10).map { i ->
            TrackPoint(sessionId = id, lat = 14.0 + i * 0.001, lon = 121.0, altitude = null, accuracy = 4.0,
                time = i * 30_000L, segmentMeters = if (i == 0) 0.0 else legM, segmentSeconds = if (i == 0) 0.0 else durationSec / 10.0,
                smoothedAltitude = null)
        })
        id
    }

    private fun live(lat: Double, meters: Double, elapsedSec: Int) = LiveTrack(
        "jogging", "Jogging",
        stats = TrackStats(elapsedMs = elapsedSec * 1000L, movingSeconds = elapsedSec.toDouble(), meters = meters, currentSpeed = 3.0),
        position = RouteCoordinate(lat, 121.0), accuracy = 5.0, locating = false,
    )

    @Test fun raceAPastActivityFromOptionsThenSeeTheResult() {
        val now = System.currentTimeMillis()
        seedRun("Seawall Jog", durationSec = 900, startAt = now - 3 * 86_400_000L)
        seedRun("Seawall Best", durationSec = 600, startAt = now - 86_400_000L)
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            scrollToKey("start-tracking")
            click("Start activity")
            click("Jogging")
            click("Options")
            click("Race a past activity")
            // The sheet lists both runs, newest first, with a default and a way out.
            awaitText("Your best on this route")
            awaitText("Don't race")
            awaitText("10:00", substring = true)
            awaitText("15:00", substring = true)
            click("10:00", substring = true)
            awaitText("Racing 10:00", substring = true)
            assertTrue(GhostRace.choice.value is GhostChoice.Race)

            // Start as the start button would, without the GPS service.
            GhostRace.arm(context)
            Tracking.update(live(14.0, 0.0, 0))
            awaitText("Level with your best")
            // 555 m in 4:00; the best got there in 5:00.
            Tracking.update(live(14.005, 5 * legM, 240))
            awaitText("−1:00 ahead")
            // Slowing to 7:00 for 777 m, where the best took 7:00: level...
            Tracking.update(live(14.007, 7 * legM, 440))
            awaitText("+0:20 behind")
            Tracking.update(live(14.010, 10 * legM, 560))
            awaitText("Beat it by", substring = true)

            // Saving: the result lands on the new session.
            val saved = runBlocking {
                graph.sessions.save(
                    Session(typeId = "jogging", startAt = now, epochDay = 0, durationSec = 560,
                        distanceM = 10 * legM, place = "Seawall Race", source = "gps"),
                    emptyList(),
                )
            }
            Tracking.update(null)
            Tracking.finished(saved)
            compose.waitUntil(10_000) {
                advance(32)
                runBlocking { com.dailyactive.ui.ghost.GhostStore(context).results.first() }.any { it.sessionId == saved }
            }
            val result = runBlocking { com.dailyactive.ui.ghost.GhostStore(context).results.first() }.single()
            assertTrue(result.completed)
            assertEquals(-40, result.deltaSec)
            // The choice is used up: the next recording starts from the default again.
            assertEquals(GhostChoice.Auto, GhostRace.choice.value)
            Tracking.consumeCompletion(context, saved)
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            click("History")
            click("Seawall Race", substring = true)
            scrollToKey("ghost-result")
            awaitText("Beat your best by 0:40")
        }
    }

    @Test fun startingWhereAPastRouteStartedOffersARace() {
        val now = System.currentTimeMillis()
        seedRun("Harbour Jog", durationSec = 720, startAt = now - 86_400_000L)
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            GhostRace.arm(context)
            Tracking.update(live(14.0, 0.0, 0))
            scrollToKey("start-tracking")
            click("View tracking")
            awaitText("Race your best here?")
            awaitText("Best 12:00")
            click("Race")
            awaitText("Level with your best")
        }
    }
}

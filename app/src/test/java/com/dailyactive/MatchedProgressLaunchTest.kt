package com.dailyactive

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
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
import java.time.LocalDate
import java.time.ZoneId

/** Matched activities on a session and its full list, and the Progress screen from Stats, with motion on and off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MatchedProgressLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<DailyActiveApp>()
    private val graph get() = app.graph

    @Before fun setUp() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app)
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
    }

    @After fun reset() = runBlocking { graph.settings.update { AppSettings() } }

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

    private fun dismissCelebrations() {
        repeat(20) {
            val label = listOf("Tap to continue", "Next (", "Continue").firstOrNull {
                compose.onAllNodesWithText(it, substring = true).fetchSemanticsNodes().isNotEmpty()
            } ?: return
            compose.onAllNodesWithText(label, substring = true)[0].performSemanticsAction(SemanticsActions.OnClick)
            advance(1_200)
        }
    }

    private fun scrollToKey(key: String) {
        var done = false
        compose.waitUntil(10_000) {
            advance(32)
            val lists = compose.onAllNodes(hasScrollToKeyAction())
            done = (0 until lists.fetchSemanticsNodes().size).any { runCatching { lists[it].performScrollToKey(key) }.isSuccess }
            done
        }
        assertTrue("no list holds $key", done)
        advance(600)
    }

    /** The same 2.2 km line north, recorded twice with a little GPS wobble, plus a manual session last year. */
    private fun seed(speed: Float) = runBlocking {
        graph.types.ensureBuiltIns()
        graph.settings.update { it.copy(onboardingDone = true, name = "Tester", animationSpeed = speed) }
        val zone = ZoneId.systemDefault()
        listOf(Triple("Ridge loop A", 2L, 1_500), Triple("Ridge loop B", 1L, 1_440)).forEachIndexed { run, (place, daysAgo, seconds) ->
            val start = LocalDate.now().minusDays(daysAgo).atTime(6, 0).atZone(zone).toInstant().toEpochMilli()
            val id = graph.sessions.save(
                Session(typeId = "jogging", startAt = start, epochDay = 0, durationSec = seconds, distanceM = 2_220.0, place = place, source = "gps"),
                emptyList(),
            )
            graph.db.tracks().insert((0..20).map { i ->
                TrackPoint(sessionId = id, lat = 14.0 + i * 0.001 + if (run == 1) 0.00005 else 0.0, lon = 121.0, altitude = 20.0, accuracy = 4.0,
                    time = start + i * 70_000L, segmentMeters = if (i == 0) 0.0 else 111.0, segmentSeconds = if (i == 0) 0.0 else 70.0,
                    smoothedAltitude = 20.0)
            })
        }
        val lastYear = LocalDate.now().minusYears(1).withDayOfYear(1).atTime(7, 0).atZone(zone).toInstant().toEpochMilli()
        graph.sessions.save(Session(typeId = "hiking", startAt = lastYear, epochDay = 0, durationSec = 3_600, distanceM = 6_000.0, place = "Old hill"), emptyList())
    }

    @Test fun withMotionOn() = tour(1f)

    @Test fun withMotionOff() = tour(0f)

    private fun tour(speed: Float) {
        seed(speed)
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            dismissCelebrations()
            click("History")
            dismissCelebrations()
            click("Ridge loop B", substring = true)
            scrollToKey("matched")
            awaitText("Your fastest of 2")
            click("See all 2")
            awaitText("This one")
            awaitText("+1:00")
            // A row opens that session.
            click("25:00")
            awaitText("25 min · 2.2 km", substring = true)
            it.onActivity { a -> a.onBackPressedDispatcher.onBackPressed() }
            advance(1_500)
            it.onActivity { a -> a.onBackPressedDispatcher.onBackPressed() }
            advance(1_500)
            it.onActivity { a -> a.onBackPressedDispatcher.onBackPressed() }
            advance(1_500)

            dismissCelebrations()
            click("Stats")
            dismissCelebrations()
            scrollToKey("progress-entry")
            click("Progress")
            awaitText("Running total by week")
            awaitText("${LocalDate.now().year} to date".uppercase())
            click("Distance")
            click("Sessions")
            // Both runs are this year unless today is 1 or 2 January.
            if (LocalDate.now().dayOfYear > 2) awaitText("2 sessions")
            click("All activities")
            click("Hiking")
            // The only hike was on 1 January last year.
            awaitText("vs 1 session by this date", substring = true)
        }
    }
}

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
import com.dailyactive.data.AppSettings
import com.dailyactive.data.HomeLayoutStore
import com.dailyactive.data.Session
import com.dailyactive.domain.HomeCard
import com.dailyactive.domain.HomeGroup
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
import java.time.LocalDate
import java.time.ZoneId

/**
 * Every tab and the main screens open, and come back, with motion on (speed 1, so the sliding
 * transitions really run) and with motion off (speed 0). Also drives the Customize Today sheet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScreensAtEverySpeedTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<DailyActiveApp>()
    private val graph get() = app.graph
    private val layoutStore get() = HomeLayoutStore(app)

    @Before fun initWorkManager() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app)
        // The tour visits every Today card, so all of them are on (Today starts minimal).
        runBlocking { layoutStore.save(com.dailyactive.domain.HomeLayout(hidden = emptySet())) }
    }

    /** DataStore outlives a test in this process: put everything back for the tests after us. */
    @After fun reset() = runBlocking {
        graph.settings.update { AppSettings() }
        layoutStore.reset()
    }

    @Test fun everyScreenOpensWithMotionOn() = tour(1f)

    @Test fun everyScreenOpensWithMotionOff() = tour(0f)

    private fun advance(ms: Long) = compose.mainClock.advanceTimeBy(ms)

    private fun visibleTexts(): List<String> =
        compose.onAllNodes(androidx.compose.ui.test.isRoot().not()).fetchSemanticsNodes().mapNotNull { node ->
            node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString()
        }

    private fun awaitText(label: String, substring: Boolean = false) = try {
        compose.waitUntil(5_000) {
            advance(32)
            compose.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
        throw AssertionError("'$label' not shown; on screen: ${visibleTexts().take(40)}", e)
    }

    private fun click(label: String) {
        awaitText(label)
        compose.onAllNodesWithText(label)[0].performSemanticsAction(SemanticsActions.OnClick)
        advance(1_500)
    }

    private fun clickDescribed(description: String) {
        compose.waitUntil(5_000) {
            advance(32)
            compose.onAllNodesWithContentDescription(description).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithContentDescription(description)[0].performSemanticsAction(SemanticsActions.OnClick)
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
        compose.waitUntil(5_000) {
            advance(32)
            compose.onAllNodes(hasScrollToKeyAction()).fetchSemanticsNodes().isNotEmpty()
        }
        val lists = compose.onAllNodes(hasScrollToKeyAction())
        val done = (0 until lists.fetchSemanticsNodes().size).any { runCatching { lists[it].performScrollToKey(key) }.isSuccess }
        assertTrue("no list holds $key", done)
        advance(600)
    }

    private fun tour(speed: Float) {
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, name = "Tester", animationSpeed = speed) }
            layoutStore.save(com.dailyactive.domain.HomeLayout(hidden = emptySet()))
            val zone = ZoneId.systemDefault()
            listOf("hiking" to 4, "jogging" to 2, "jogging" to 0).forEach { (type, daysAgo) ->
                val start = LocalDate.now().minusDays(daysAgo.toLong()).atTime(7, 30).atZone(zone).toInstant().toEpochMilli()
                graph.sessions.save(Session(typeId = type, startAt = start, epochDay = 0, durationSec = 40 * 60, distanceM = 5200.0, place = "Ridge"), emptyList())
            }
        }
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            advance(3_000) // splash
            // Tabs both ways, so both slide directions run.
            for (tab in listOf("Stats", "History", "Settings", "Today", "Settings", "Stats", "Today")) {
                dismissCelebrations()
                click(tab)
            }

            // Today: grouped cards with headers, and the hero up top.
            dismissCelebrations()
            scrollToKey("group-Today")
            awaitText("YOUR DAY")
            scrollToKey("group-Goals")
            awaitText("GOALS & PROGRESS")

            // Customize Today: move Quick log above interval training; the new order is saved and shown.
            scrollToKey("customize")
            click("Customize Today")
            awaitText("SHORTCUTS")
            clickDescribed("Move Quick log up")
            compose.waitUntil(5_000) {
                advance(32)
                Thread.sleep(10)
                runBlocking { layoutStore.layout.first() }.inGroup(HomeGroup.Shortcuts).first() == HomeCard.Quick
            }
            click("Done")
            assertEquals(HomeCard.Quick, runBlocking { layoutStore.layout.first() }.visible(HomeGroup.Shortcuts).first())

            // Forward and back: the log form, then interval training.
            clickDescribed("Log activity")
            compose.waitUntil(5_000) {
                advance(32)
                visibleTexts().any { "Save activity" in it || "Log activity" in it }
            }
            clickDescribed("Back")
            dismissCelebrations()
            scrollToKey("intervals")
            click("Interval training")
            awaitText("Workout setup")
            clickDescribed("Back")

            // Settings has the same sheet.
            dismissCelebrations()
            click("Settings")
            scrollToKey("home-layout")
            click("TODAY SCREEN")
            awaitText("SHORTCUTS")
            click("Done")

            // A screen pushed from a tab, then back to the tab bar.
            dismissCelebrations()
            click("Stats")
            click("YEAR IN REVIEW")
            advance(2_000)
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            advance(1_500)
            dismissCelebrations()
            awaitText("Today")
        }
    }
}

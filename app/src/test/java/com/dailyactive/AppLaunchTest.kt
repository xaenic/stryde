package com.dailyactive

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.Session
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * Smoke test of the real app on the JVM: launches MainActivity (splash, onboarding, Home), then
 * visits every tab and the log screen with some history in the database. Catches crashes on start
 * and on each main screen without an emulator.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    /** Robolectric doesn't run androidx.startup, which initializes WorkManager on real devices. */
    @org.junit.Before fun initWorkManager() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext())
    }

    private val graph get() = ApplicationProvider.getApplicationContext<DailyActiveApp>().graph

    private fun advance(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
    }

    @Test fun firstLaunchShowsOnboardingWithoutCrashing() {
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            assertTrue(compose.onAllNodesWithText("Stryde", substring = true, ignoreCase = true).fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodesWithText("2027", substring = true).fetchSemanticsNodes().isNotEmpty())
        }
    }

    @Test fun everyTabOpensWithHistory() {
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, name = "Tester") }
            val zone = ZoneId.systemDefault()
            listOf("hiking" to 5, "jogging" to 3, "motorcycle" to 1, "jogging" to 0).forEach { (type, daysAgo) ->
                val start = LocalDate.now().minusDays(daysAgo.toLong()).atTime(7, 30).atZone(zone).toInstant().toEpochMilli()
                graph.sessions.save(
                    Session(typeId = type, startAt = start, epochDay = 0, durationSec = 45 * 60, distanceM = 6200.0, notes = "Trail", place = "Ridge"),
                    emptyList(),
                )
            }
        }
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000) // splash
            for (tab in listOf("History", "Stats", "Settings", "Today")) {
                compose.onAllNodesWithText(tab).fetchSemanticsNodes().let { assertTrue("tab $tab missing", it.isNotEmpty()) }
                compose.onAllNodesWithText(tab)[0].performClick()
                advance(1_500)
            }
            // The seeded history earns badges and a level-up: tap through those celebrations first.
            repeat(10) {
                val tap = compose.onAllNodesWithText("Tap to continue", substring = true).fetchSemanticsNodes()
                if (tap.isNotEmpty()) {
                    compose.onAllNodesWithText("Tap to continue", substring = true)[0].performClick()
                    advance(1_200)
                }
            }
            compose.onNodeWithContentDescription("Log activity").performClick()
            advance(1_500)
            val texts: List<String> = compose.onAllNodes(androidx.compose.ui.test.isRoot().not()).fetchSemanticsNodes()
                .mapNotNull { node ->
                    node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString()
                }
            assertTrue("log screen not shown; on screen: ${texts.take(40)}", texts.any { "Log activity" in it || "Save activity" in it })
        }
    }

    /** Settings → Health Connect opens even though this "phone" has no Health Connect to talk to. */
    @Test fun healthConnectScreenOpens() {
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, name = "Tester") }
        }
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            compose.onAllNodesWithText("Settings")[0].performClick()
            advance(1_500)
            compose.onNode(androidx.compose.ui.test.hasScrollAction())
                .performScrollToNode(androidx.compose.ui.test.hasText("Set up Health Connect"))
            advance(500)
            compose.onAllNodesWithText("Set up Health Connect")[0].performClick()
            advance(2_000)
            assertTrue(
                "Health Connect screen not shown",
                compose.onAllNodesWithText("Your watch, in Stryde").fetchSemanticsNodes().isNotEmpty(),
            )
        }
    }
}

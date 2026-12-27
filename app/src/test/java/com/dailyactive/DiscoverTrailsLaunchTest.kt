package com.dailyactive

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Stats → Discover trails opens on its intro without touching the network, and switches activity. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiscoverTrailsLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val graph get() = ApplicationProvider.getApplicationContext<DailyActiveApp>().graph

    @org.junit.Before fun initWorkManager() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext())
    }

    private fun advance(ms: Long) = compose.mainClock.advanceTimeBy(ms)

    private fun has(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun dismissCelebrations() {
        repeat(20) {
            val label = listOf("Tap to continue", "Next (", "Continue").firstOrNull {
                compose.onAllNodesWithText(it, substring = it != "Continue").fetchSemanticsNodes().isNotEmpty()
            } ?: return
            compose.onAllNodesWithText(label, substring = label != "Continue")[0].performClick()
            advance(1_200)
        }
    }

    @Test fun discoverOpensFromStatsAndTrails() {
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = 0f) }
        }
        compose.mainClock.autoAdvance = false
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                advance(3_000)
                dismissCelebrations()
                compose.onAllNodesWithText("Stats")[0].performSemanticsAction(SemanticsActions.OnClick)
                advance(1_500)
                dismissCelebrations()
                compose.onAllNodes(hasScrollToKeyAction())[0].performScrollToKey("route-maps")
                advance(600)
                compose.onAllNodesWithText("Discover trails")[0].performSemanticsAction(SemanticsActions.OnClick)
                advance(1_500)
                assertTrue("intro missing", has("Trails from OpenStreetMap"))
                assertTrue("categories missing", has("Hiking") && has("Running") && has("Cycling") && has("Rides"))
                // Changing activity before a place is chosen must not start a search.
                compose.onAllNodesWithText("Running")[0].performSemanticsAction(SemanticsActions.OnClick)
                advance(600)
                assertTrue(has("Trails from OpenStreetMap"))
                compose.onAllNodes(hasScrollToKeyAction())[0].performScrollToKey("other-apps")
                advance(300)
                assertTrue("GPX route for other apps missing", has("Import a GPX file"))
            }
        } finally {
            runBlocking { graph.settings.update { com.dailyactive.data.AppSettings() } }
        }
    }
}

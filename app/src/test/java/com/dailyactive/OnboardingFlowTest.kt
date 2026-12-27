package com.dailyactive

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * First launch: Today must not be built (or show) under the welcome tour, and a hard swipe moves
 * exactly one page instead of flying through every page.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OnboardingFlowTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val graph get() = ApplicationProvider.getApplicationContext<DailyActiveApp>().graph

    @org.junit.Before fun initWorkManager() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext())
    }

    private fun advance(ms: Long) = compose.mainClock.advanceTimeBy(ms)
    private fun exists(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    // Page labels are drawn as eyebrows (upper case). Pages outside the viewport report clipped
    // bounds at the left edge, so "on screen" is a label sitting at the page's content inset.
    private val labels = listOf("WELCOME TO STRYDE", "1 OF 3 · ABOUT YOU", "2 OF 3 · YOUR ACTIVITIES", "3 OF 3 · YOUR GOALS")

    private fun page(): String = labels.filter { label ->
        compose.onAllNodesWithText(label, ignoreCase = true).fetchSemanticsNodes().any { it.boundsInRoot.left >= 8f }
    }.joinToString()

    private fun dump(): String = compose.onAllNodes(androidx.compose.ui.test.isRoot().not(), useUnmergedTree = true).fetchSemanticsNodes()
        .mapNotNull { n -> n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString()?.let { "$it@${n.boundsInRoot.left.toInt()}" } }
        .joinToString(" | ")

    /** A swipe across the whole width; 60 ms makes it a hard fling. */
    private fun swipe(durationMillis: Long) {
        compose.onRoot().performTouchInput {
            swipe(androidx.compose.ui.geometry.Offset(right - 8f, centerY), androidx.compose.ui.geometry.Offset(left + 8f, centerY), durationMillis)
        }
        advance(2_000)
    }

    private fun fling() = swipe(durationMillis = 60)

    @Test fun homeStaysHiddenAndEachSwipeMovesOnePage() {
        runBlocking { graph.settings.update { com.dailyactive.data.AppSettings(animationSpeed = 1f) } }
        compose.mainClock.autoAdvance = false
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                // Every frame from launch through the splash and the welcome: no Today underneath.
                repeat(40) {
                    advance(150)
                    assertTrue("Today was built under onboarding at ${it * 150} ms", !exists("day streak"))
                }
                assertTrue("onboarding missing", exists("Get started"))

                assertTrue("start: ${page()}", page() == labels[0])
                fling()
                assertTrue("one fling must move one page: ${page()}\n${dump()}", page() == labels[1])
                assertTrue(!exists("day streak"))
                fling()
                assertTrue("second fling: ${page()}", page() == labels[2])
                // An ordinary swipe here: Robolectric drops a 60 ms fling on this page's tiles.
                swipe(durationMillis = 400)
                assertTrue("third swipe: ${page()}\n${dump()}", page() == labels[3])
                fling()
                assertTrue("no page past the last: ${page()}", page() == labels[3])
                assertTrue("Today showed before the tour finished", !exists("day streak"))

                compose.onNodeWithText("Start moving").performClick()
                // Saving the answers goes through DataStore and Room on real threads.
                repeat(80) {
                    if (exists("day streak") && !exists("Start moving")) return@repeat
                    advance(100)
                    Thread.sleep(25)
                }
                assertTrue("Today didn't appear after finishing: ${dump()}", exists("day streak"))
                assertTrue("onboarding stayed up", !exists("Start moving"))
            }
        } finally {
            runBlocking { graph.settings.update { com.dailyactive.data.AppSettings() } }
        }
    }
}

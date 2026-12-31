package com.dailyactive

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings → Reminders shows smart timing under the daily reminder, and it explains itself once on. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SmartReminderLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<DailyActiveApp>()
    private val graph get() = app.graph

    @Before fun setUp() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app)
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = 0f, dailyReminderEnabled = true) }
        }
    }

    @After fun tearDown() = runBlocking { graph.settings.update { com.dailyactive.data.AppSettings() } }

    private fun advance(ms: Long) = compose.mainClock.advanceTimeBy(ms)

    private fun awaitText(label: String, substring: Boolean = false) = try {
        compose.waitUntil(10_000) {
            advance(32)
            compose.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty()
        }
    } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
        throw AssertionError("\"$label\" not shown", e)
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
        advance(500)
    }

    @Test fun smartTimingShowsUnderTheDailyReminder() {
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            awaitText("Settings")
            compose.onAllNodesWithText("Settings")[0].performSemanticsAction(SemanticsActions.OnClick)
            advance(1_000)
            scrollToKey("reminders")
            awaitText("Smart timing")
            // No history yet, so it keeps the chosen time.
            awaitText("Learns when you usually move", substring = true)
            runBlocking { graph.settings.update { it.copy(smartDailyReminder = true) } }
            awaitText("No nudge on days you’re already active.")
            assertTrue(runBlocking { graph.settings.settings.first().smartDailyReminder })
        }
    }
}

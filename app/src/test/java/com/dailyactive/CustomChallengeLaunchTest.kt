package com.dailyactive

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.HomeLayoutStore
import com.dailyactive.domain.ChallengeMetric
import com.dailyactive.domain.HomeLayout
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

/** Today → Challenges → Create your own: the sheet saves a challenge that shows up as joined. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CustomChallengeLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<DailyActiveApp>()
    private val graph get() = app.graph
    private val layoutStore get() = HomeLayoutStore(app)

    @Before fun setUp() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app)
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = 0f) }
            layoutStore.save(HomeLayout(hidden = emptySet()))
        }
    }

    @After fun tearDown() = runBlocking {
        graph.db.challenges().clearCustom()
        graph.settings.update { com.dailyactive.data.AppSettings() }
        layoutStore.reset()
    }

    private fun advance(ms: Long) = compose.mainClock.advanceTimeBy(ms)

    private fun awaitText(label: String) = try {
        compose.waitUntil(10_000) {
            advance(32)
            compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
        }
    } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
        throw AssertionError("\"$label\" not shown", e)
    }

    private fun click(label: String) {
        awaitText(label)
        compose.onAllNodesWithText(label)[0].performSemanticsAction(SemanticsActions.OnClick)
        advance(1_000)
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

    @Test fun createYourOwnChallengeFromTheChallengesScreen() {
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            scrollToKey("challenges")
            click("Take on a challenge")
            click("Create your own challenge")
            awaitText("Set your own challenge")
            click("Sessions")
            click("Start challenge")
            awaitText("Yours")
            val saved = runBlocking { graph.db.challenges().allCustom() }
            assertEquals(1, saved.size)
            assertEquals(ChallengeMetric.Sessions.name, saved.single().metric)
            // No history yet: the gentle default of 8, named for the month.
            assertEquals(8.0, saved.single().target, 1e-9)
            assertTrue(saved.single().title, saved.single().title.startsWith("8 sessions in "))
            awaitText(saved.single().title)
        }
    }
}

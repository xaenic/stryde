package com.dailyactive

import android.Manifest
import android.app.NotificationManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.domain.EmergencyInfo
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.SafetyContact
import com.dailyactive.domain.TrackStats
import com.dailyactive.platform.background.LiveSessionStore
import com.dailyactive.platform.tracking.LiveTrack
import com.dailyactive.platform.tracking.Tracking
import com.dailyactive.safety.SafetyCheckIn
import com.dailyactive.safety.SafetyShare
import com.dailyactive.safety.SafetyStore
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Settings → Safety, the live recording's safety menu and emergency card, and the check-in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SafetyLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<DailyActiveApp>()
    private val graph get() = context.graph
    private val store get() = SafetyStore(context)

    @Before fun setUp() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(context)
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = 0f) }
            com.dailyactive.ui.map.saveTileUrl(context, "https://127.0.0.1:1/{z}/{x}/{y}.png")
        }
    }

    @After fun tearDown() = runBlocking {
        Tracking.update(null)
        LiveSessionStore.clearTrack(context)
        store.saveContacts(emptyList())
        store.saveEmergency(EmergencyInfo())
        store.saveCheckIn(0)
        graph.settings.update { com.dailyactive.data.AppSettings() }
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
        throw AssertionError("\"$label\" not shown: ${visibleTexts()}", e)
    }

    private fun click(label: String, substring: Boolean = false) {
        awaitText(label, substring)
        compose.onAllNodesWithText(label, substring = substring)[0].performSemanticsAction(SemanticsActions.OnClick)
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

    private fun field(label: String) = compose.onAllNodes(hasSetTextAction() and (hasText(label) or androidx.compose.ui.test.hasAnyDescendant(hasText(label))), useUnmergedTree = true)[0]

    private fun jogging() = LiveTrack(
        "jogging", "Jogging",
        stats = TrackStats(elapsedMs = 65_000, movingSeconds = 60.0, meters = 1_200.0, currentSpeed = 3.0),
        position = RouteCoordinate(14.5995, 120.9842), accuracy = 6.0, locating = false,
    )

    @Test fun safetySettingsAddAContactAndShowTheEmergencyCard() {
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            click("Settings")
            scrollToKey("safety")
            click("Safety")
            awaitText("Nothing leaves your phone", substring = true)
            awaitText("No contacts yet.")

            click("Type a number")
            awaitText("Phone number")
            field("Name").performTextInput("Ana")
            field("Phone number").performTextInput("+63 917 555 0100")
            click("Add")
            awaitText("+639175550100")
            assertEquals(listOf(SafetyContact("Ana", "+639175550100")), runBlocking { store.contacts.first() })

            scrollToKey("emergency")
            awaitText("Blood type")
            field("Blood type").performTextInput("O+")
            advance(500)
            compose.waitUntil(5_000) { advance(32); runBlocking { store.emergency.first() }.bloodType == "O+" }
            click("Show emergency card")
            awaitText("EMERGENCY INFO")
            awaitText("O+")
            awaitText("EMERGENCY CONTACTS")
            compose.onAllNodesWithContentDescription("Close")[0].performSemanticsAction(SemanticsActions.OnClick)
            advance(500)
        }
    }

    @Test fun liveRecordingMenuOpensTheEmergencyCard() {
        runBlocking { store.saveEmergency(EmergencyInfo(name = "Sam Cruz", bloodType = "AB-")) }
        Tracking.update(jogging())
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            scrollToKey("start-tracking")
            click("View tracking")
            compose.waitUntil(10_000) { advance(32); compose.onAllNodesWithContentDescription("Safety").fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodesWithContentDescription("Safety")[0].performSemanticsAction(SemanticsActions.OnClick)
            advance(500)
            awaitText("Share location")
            click("Emergency info")
            awaitText("Sam Cruz")
            awaitText("AB-")
        }
    }

    @Test fun startScreenOffersBackByInOptions() {
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            scrollToKey("start-tracking")
            click("Start activity")
            click("Options")
            awaitText("Back by")
            awaitText("Not set")
        }
    }

    @Test fun messageCarriesTheActivityAndAMapLink() = runBlocking {
        Tracking.update(jogging())
        val text = SafetyShare.message(context)
        assertTrue(text, text.startsWith("I'm out for jogging with Stryde, started "))
        assertTrue(text, text.endsWith("Last position: https://www.openstreetmap.org/?mlat=14.59950&mlon=120.98420#map=16/14.59950/120.98420"))
    }

    @Test fun checkInNotifiesOnlyWhileStillRecording() = runBlocking {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))

        // Finished in time: nothing to ask.
        store.saveCheckIn(System.currentTimeMillis() - 1_000)
        SafetyCheckIn.check(context)
        assertTrue(notifications.allNotifications.none { it.channelId == "safety-check-in" })
        assertEquals(0L, store.checkInAt.first())

        // Still out after Back by + 15 min: one "Are you OK?".
        Tracking.update(jogging())
        store.saveCheckIn(System.currentTimeMillis() - 1_000)
        SafetyCheckIn.check(context)
        val posted = notifications.allNotifications.single { it.channelId == "safety-check-in" }
        assertEquals("Are you OK?", shadowOf(posted).contentTitle)
        assertEquals(0L, store.checkInAt.first())
    }
}

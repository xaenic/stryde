package com.dailyactive

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.domain.PairingCode
import com.dailyactive.domain.WatchWorkout
import com.dailyactive.ui.theme.DailyActiveTheme
import com.dailyactive.zepp.BridgeStatus
import com.dailyactive.zepp.WatchesSettings
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Zepp bridge inside the real app: importing into Room, and Settings → Watches. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ZeppBridgeAppTest {
    @get:Rule val compose = createComposeRule()

    @org.junit.Before fun initWorkManager() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext())
    }

    private val graph get() = ApplicationProvider.getApplicationContext<DailyActiveApp>().graph

    @Test fun importSavesZeppSessionsOnceAndAcknowledgesRepeats() = runBlocking {
        graph.types.ensureBuiltIns()
        val start = System.currentTimeMillis() - 2 * 3_600_000
        val w = WatchWorkout("z1", "jogging", startAt = start, endAt = start + 1_800_000, durationSec = 1800, distanceM = 4100.0, avgHr = 140, maxHr = 170)
        val unknownType = WatchWorkout("z2", "kayak", startAt = start - 86_400_000, durationSec = 900)

        assertEquals(listOf("z1", "z2"), graph.zepp.import(listOf(w, unknownType)))
        // The watch retries when it missed the reply: acknowledged again, saved once.
        assertEquals(listOf("z1"), graph.zepp.import(listOf(w)))

        val zepp = graph.sessions.all.first().map { it.session }.filter { it.source == "zepp" }
        assertEquals(2, zepp.size)
        val jog = zepp.first { it.startAt == start }
        assertEquals("jogging", jog.typeId)
        assertEquals(1800, jog.durationSec)
        assertEquals(4100.0, jog.distanceM!!, 0.01)
        assertEquals("walking", zepp.first { it.startAt != start }.typeId)
        assertEquals(2, graph.zepp.prefs.first().lastImported)
    }

    @Test fun enablingTheBridgeMakesACodeAndListens() = runBlocking {
        graph.zepp.setEnabled(true)
        // install() reacts to the switch: it creates a code, then starts the loopback server.
        repeat(50) {
            if (graph.zepp.status.value != BridgeStatus.Off) return@repeat
            Thread.sleep(50)
        }
        val prefs = graph.zepp.prefs.first()
        assertEquals(8, prefs.code.length)
        assertTrue(graph.zepp.status.value != BridgeStatus.Off)
        graph.zepp.setEnabled(false)
    }

    /** Settings → Watches with motion off (speed 0), switched off and then on. */
    @Test fun watchesGroupShowsTheCodeWhenOn() {
        compose.setContent { DailyActiveTheme(speed = 0f) { WatchesSettings() } }
        compose.onNodeWithText("Zepp watch").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("PAIRING CODE").fetchSemanticsNodes().isEmpty())

        runBlocking { graph.zepp.setEnabled(true) }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("PAIRING CODE").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(5_000) { runBlocking { graph.zepp.prefs.first().code }.isNotEmpty() }
        val code = runBlocking { graph.zepp.prefs.first().code }
        compose.waitUntil(5_000) { compose.onAllNodesWithText(PairingCode.grouped(code)).fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText("New code").performClick()
        compose.waitUntil(5_000) { runBlocking { graph.zepp.prefs.first().code } != code }
        runBlocking { graph.zepp.setEnabled(false) }
    }
}

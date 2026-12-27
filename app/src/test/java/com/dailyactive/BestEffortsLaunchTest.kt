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
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Automatic titles in History and a GPS run's ranked best efforts on the session detail. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BestEffortsLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<DailyActiveApp>()
    private val graph get() = context.graph

    @Before fun setUp() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(context)
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = 0f) }
            com.dailyactive.ui.map.saveTileUrl(context, "https://127.0.0.1:1/{z}/{x}/{y}.png")
        }
    }

    private fun advance(ms: Long) = compose.mainClock.advanceTimeBy(ms)

    private fun awaitText(label: String, substring: Boolean = false) = compose.waitUntil(10_000) {
        advance(32)
        compose.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(label: String, substring: Boolean = false) {
        awaitText(label, substring)
        compose.onAllNodesWithText(label, substring = substring)[0].performSemanticsAction(SemanticsActions.OnClick)
        advance(1_500)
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

    /** A 1.2 km GPS run [daysAgo] at 07:00 (or 18:00), at [secPer100m] for every 100 m. */
    private suspend fun gpsRun(daysAgo: Long, hour: Int, secPer100m: Double, place: String): Long {
        val start = LocalDate.now().minusDays(daysAgo).atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val id = graph.sessions.save(
            Session(typeId = "jogging", startAt = start, epochDay = 0, durationSec = (12 * secPer100m).toInt(), distanceM = 1_200.0, place = place, source = "gps"),
            emptyList(),
        )
        graph.db.tracks().insert((0..12).map { i ->
            TrackPoint(sessionId = id, lat = 14.0 + i * 0.0009, lon = 121.0, altitude = 20.0, accuracy = 4.0, time = start + (i * secPer100m * 1000).toLong(),
                segmentMeters = if (i == 0) 0.0 else 100.0, segmentSeconds = if (i == 0) 0.0 else secPer100m, smoothedAltitude = 20.0)
        })
        return id
    }

    @Test fun historyShowsTitlesAndDetailRanksBestEfforts() {
        runBlocking {
            gpsRun(daysAgo = 3, hour = 18, secPer100m = 36.0, place = "Slow Loop")
            gpsRun(daysAgo = 0, hour = 7, secPer100m = 30.0, place = "Fast Loop")
        }
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            click("History")
            awaitText("Morning Run")
            awaitText("Evening Run")
            click("Fast Loop", substring = true)
            scrollToKey("best-efforts")
            awaitText("BEST EFFORTS")
            awaitText("400 m")
            awaitText("PR")
        }
    }
}

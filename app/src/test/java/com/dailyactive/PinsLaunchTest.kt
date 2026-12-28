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
import com.dailyactive.data.Pin
import com.dailyactive.data.Session
import com.dailyactive.data.TrackPoint
import com.dailyactive.data.savedTrail
import com.dailyactive.domain.ImportMode
import com.dailyactive.domain.PinKind
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.TrackStats
import com.dailyactive.platform.background.LiveSessionStore
import com.dailyactive.platform.tracking.LiveTrack
import com.dailyactive.platform.tracking.Tracking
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

/** Map pins end to end: dropping one while recording, the session's list and sheet, the maps that show them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PinsLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context get() = ApplicationProvider.getApplicationContext<DailyActiveApp>()
    private val graph get() = context.graph
    private fun s(id: Int) = context.getString(id)

    @Before fun setUp() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(context)
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = 0f) }
            com.dailyactive.ui.map.saveTileUrl(context, "https://127.0.0.1:1/{z}/{x}/{y}.png")
            graph.db.pins().clearStaged()
            graph.db.tracks().clearStaged()
        }
    }

    @After fun tearDown() {
        Tracking.update(null)
        LiveSessionStore.clearTrack(context)
    }

    private fun advance(ms: Long) = compose.mainClock.advanceTimeBy(ms)

    private fun awaitText(label: String, substring: Boolean = false) = compose.waitUntil(5_000) {
        advance(32)
        compose.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(label: String, substring: Boolean = false, last: Boolean = false) {
        awaitText(label, substring)
        val nodes = compose.onAllNodesWithText(label, substring = substring)
        nodes[if (last) nodes.fetchSemanticsNodes().lastIndex else 0].performSemanticsAction(SemanticsActions.OnClick)
        advance(1_500)
    }

    private fun clickDescription(label: String) {
        compose.waitUntil(5_000) {
            advance(32)
            compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithContentDescription(label)[0].performSemanticsAction(SemanticsActions.OnClick)
        advance(1_500)
    }

    private fun scrollToKey(key: String) {
        compose.waitUntil(10_000) {
            advance(32)
            val lists = compose.onAllNodes(hasScrollToKeyAction())
            (0 until lists.fetchSemanticsNodes().size).any { runCatching { lists[it].performScrollToKey(key) }.isSuccess }
        }
        advance(500)
    }

    private fun route(sessionId: Long?) = (0 until 22).map { i ->
        TrackPoint(sessionId = sessionId, lat = 14.0 + i * 0.001, lon = 121.0, altitude = 20.0 + i, accuracy = 4.0,
            time = START + i * 30_000L, segmentMeters = if (i == 0) 0.0 else 111.0, segmentSeconds = if (i == 0) 0.0 else 30.0,
            smoothedAltitude = 20.0 + i)
    }

    /** A hike with two pins on its route. */
    private fun seedHike(place: String): Long = runBlocking {
        val id = graph.sessions.save(
            Session(typeId = "hiking", startAt = START, epochDay = 0, durationSec = 630, distanceM = 2_331.0, place = place, source = "gps"),
            emptyList(),
        )
        graph.db.tracks().insert(route(id))
        graph.db.pins().insertAll(listOf(
            Pin(sessionId = id, lat = 14.005, lon = 121.0, kind = PinKind.WATER.id, note = "Cold spring", atMillis = START + 150_000),
            Pin(sessionId = id, lat = 14.015, lon = 121.0, kind = PinKind.VIEWPOINT.id, atMillis = START + 450_000, altitude = 35.0),
        ))
        id
    }

    @Test fun aSessionListsItsPinsAndOneCanBeEditedAndDeleted() {
        val id = seedHike("Pinned Ridge")
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            click(s(R.string.tab_history))
            click("Pinned Ridge", substring = true)
            scrollToKey("pins")
            awaitText(s(R.string.pins_title).uppercase())
            awaitText("Cold spring")
            click(s(R.string.pins_kind_water))
            // The sheet: kind, time and note, with edit and delete for the session's own pin.
            click(s(R.string.pins_edit))
            click(s(R.string.pins_kind_hazard))
            click(s(R.string.action_save))
            compose.waitUntil(5_000) {
                advance(32)
                runBlocking { graph.db.pins().forSession(id) }.any { it.pinKind == PinKind.HAZARD && it.note == "Cold spring" }
            }
            click(s(R.string.pins_kind_hazard))
            click(s(R.string.pins_delete))
            awaitText(s(R.string.pins_delete_title))
            click(s(R.string.action_delete), last = true)
            compose.waitUntil(5_000) {
                advance(32)
                runBlocking { graph.db.pins().forSession(id) }.size == 1
            }
            // The replay shows the pins too.
            scrollToKey("hero")
            click(s(R.string.replay_title))
            advance(2_000)
            clickDescription(s(R.string.action_back))
            // So does the full-screen map.
            clickDescription(s(R.string.maps_expand_map))
            awaitText(s(R.string.map_route_map))
            clickDescription(s(R.string.action_back))
        }
        assertEquals(listOf(PinKind.VIEWPOINT), runBlocking { graph.db.pins().forSession(id) }.map { it.pinKind })
    }

    @Test fun aPinDroppedWhileRecordingIsStagedForTheSession() {
        runBlocking { graph.db.tracks().insert(route(null).take(3)) }
        Tracking.update(
            LiveTrack(
                "hiking", "Hiking",
                stats = TrackStats(elapsedMs = 65_000, movingSeconds = 60.0, meters = 222.0, currentSpeed = 0.0, autoPaused = true),
                position = RouteCoordinate(14.002, 121.0), accuracy = 6.0, locating = false,
            ),
        )
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            scrollToKey("start-tracking")
            click(s(R.string.track_view_tracking))
            // Auto-paused, and it still works.
            clickDescription(s(R.string.pins_drop_title))
            awaitText(s(R.string.pins_drop_body))
            click(s(R.string.pins_kind_water))
            compose.waitUntil(5_000) {
                advance(32)
                runBlocking { graph.db.pins().observeStaged().first() }.isNotEmpty()
            }
        }
        val staged = runBlocking { graph.db.pins().observeStaged().first() }.single()
        assertEquals(PinKind.WATER, staged.pinKind)
        assertEquals(RouteCoordinate(14.002, 121.0), staged.coordinate)
        assertEquals(22.0, staged.altitude!!, 1e-9)
    }

    @Test fun aSavedTrailShowsPinsFromEarlierHikes() {
        val id = seedHike("Trail Source")
        runBlocking {
            val session = graph.sessions.get(id)!!.session
            graph.db.trails().insert(savedTrail("Pinned Trail", session, graph.db.tracks().observe(id).first()))
        }
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            scrollToKey("start-tracking")
            click(s(R.string.home_start_activity))
            click(s(R.string.track_trails))
            awaitText("Pinned Trail")
            click(s(R.string.trails_follow_this_trail))
            awaitText("Pinned Trail")
        }
        val trail = runBlocking { graph.db.trails().observeAll().first() }.first { it.name == "Pinned Trail" }
        assertEquals(2, runBlocking { graph.pins.observeNear(trail.route()).first() }.size)
    }

    @Test fun pinsSurviveABackupAndAnUndoneDelete() = runBlocking {
        val id = seedHike("Backed Up")
        val backup = com.dailyactive.data.Backup(graph)
        val snapshot = backup.snapshot()
        assertTrue(snapshot.pins.count { it.sessionId == id } == 2)
        // Undo after deleting the session brings its pins back.
        val deleted = graph.sessions.trash(id)!!
        assertTrue(graph.db.pins().forSession(id).isEmpty())
        val back = graph.sessions.untrash(deleted)
        assertEquals(2, graph.db.pins().forSession(back).size)
        // Restoring replaces; merging the same file again doesn't double them.
        backup.restoreData(com.dailyactive.domain.decodeBackup(com.dailyactive.domain.encodeBackup(snapshot)), ImportMode.Replace)
        val restored = graph.sessions.all.first().first { it.session.place == "Backed Up" }.session.id
        assertEquals(listOf("water", "viewpoint"), graph.db.pins().forSession(restored).map { it.kind })
        backup.restoreData(snapshot, ImportMode.Merge)
        assertEquals(2, graph.db.pins().forSession(restored).size)
    }

    private companion object {
        val START = System.currentTimeMillis() - 3_600_000
    }
}

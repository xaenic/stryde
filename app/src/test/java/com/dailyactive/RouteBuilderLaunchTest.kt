package com.dailyactive

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.AppSettings
import com.dailyactive.data.SavedTrail
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.plannedVertices
import com.dailyactive.domain.routeLength
import com.dailyactive.ui.routes.markPlanned
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Trails → Plan a route opens the builder without location permission or tiles, and a planned
 * trail reopens from its card with Edit route, takes an out-and-back and saves over itself.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RouteBuilderLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<DailyActiveApp>()
    private val graph get() = app.graph

    @Before fun initWorkManager() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app)
    }

    @After fun reset() = runBlocking { graph.settings.update { AppSettings() } }

    @Test fun plansAndEditsARouteWithMotionOn() = tour(1f)

    @Test fun plansAndEditsARouteWithMotionOff() = tour(0f)

    private fun advance(ms: Long) = compose.mainClock.advanceTimeBy(ms)

    private fun visibleTexts(): List<String> =
        compose.onAllNodes(androidx.compose.ui.test.isRoot().not()).fetchSemanticsNodes().mapNotNull { node ->
            node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString()
        }

    private fun has(text: String, substring: Boolean = true) =
        compose.onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()

    private fun awaitText(label: String, substring: Boolean = true) = try {
        compose.waitUntil(5_000) { advance(32); has(label, substring) }
    } catch (e: ComposeTimeoutException) {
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

    /** Stats may not have its list yet, and other lists can come first, so try each until one holds the key. */
    private fun scrollToKey(key: String) {
        var done = false
        compose.waitUntil(10_000) {
            advance(32)
            val lists = compose.onAllNodes(hasScrollToKeyAction())
            done = (0 until lists.fetchSemanticsNodes().size).any { runCatching { lists[it].performScrollToKey(key) }.isSuccess }
            done
        }
        assertTrue("no list holds $key", done)
        advance(600)
    }

    private fun dismissCelebrations() {
        repeat(20) {
            val label = listOf("Tap to continue", "Next (", "Continue").firstOrNull { has(it) } ?: return
            compose.onAllNodesWithText(label, substring = true)[0].performSemanticsAction(SemanticsActions.OnClick)
            advance(1_200)
        }
    }

    private fun tour(speed: Float) {
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        val route = listOf(RouteCoordinate(14.0, 121.0), RouteCoordinate(14.01, 121.0), RouteCoordinate(14.01, 121.01))
        val name = "Planned ridge $speed"
        val id = runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = speed) }
            com.dailyactive.ui.map.saveTileUrl(app, "https://127.0.0.1:1/{z}/{x}/{y}.png")
            graph.db.trails().insert(
                SavedTrail(
                    name = name, typeId = "hiking", distanceM = routeLength(route), elevationGainM = null,
                    routeJson = Json.encodeToString(plannedVertices(route)),
                ),
            ).also { markPlanned(app, it) }
        }
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            dismissCelebrations()
            click("Stats")
            dismissCelebrations()
            scrollToKey("route-maps")
            click("Favourite trails")
            awaitText(name)

            // A new plan: no permission and no tiles, but the builder and its panel are there.
            clickDescribed("Plan a route")
            awaitText("Tap the map to add your first point")
            assertTrue(has("Save route") && has("Close loop") && has("Out and back"))
            clickDescribed("Back")
            awaitText(name)

            click("Edit route")
            awaitText("Edit route")
            awaitText("3", substring = false)
            click("Out and back")
            awaitText("5", substring = false)
            clickDescribed("Undo")
            awaitText("3", substring = false)
            clickDescribed("Redo")
            awaitText("5", substring = false)
            click("Save route")
            awaitText("Name this route")
            click("Save")
            awaitText(name)
            assertTrue("back on Trails", has("Favourite trails"))
        }
        val saved = runBlocking { graph.db.trails().observe(id).first() }!!
        assertEquals(name, saved.name)
        assertEquals(2 * routeLength(route), saved.distanceM, 1e-6)
        assertEquals(5, saved.route().size)
        runBlocking { graph.db.trails().delete(id) }
    }
}

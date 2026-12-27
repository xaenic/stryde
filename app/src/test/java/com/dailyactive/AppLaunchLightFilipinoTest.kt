package com.dailyactive

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.AppSettings
import com.dailyactive.data.Session
import com.dailyactive.ui.i18n.tr
import com.dailyactive.ui.theme.ThemeState
import java.time.LocalDate
import java.time.ZoneId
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

/**
 * AppLaunchTest's tab tour on a Filipino phone with the light theme: every label is looked up
 * through resources, so a missing translation or a theme crash shows up here.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "fil")
class AppLaunchLightFilipinoTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<DailyActiveApp>()
    private val graph get() = app.graph
    private fun s(id: Int) = app.getString(id)

    @Before fun initWorkManager() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app)
    }

    /** DataStore outlives a test in this process: put the settings back for the tests after us. */
    @After fun resetSettings() = runBlocking { graph.settings.update { AppSettings() } }

    private fun advance(ms: Long) = compose.mainClock.advanceTimeBy(ms)

    private fun visibleTexts(): List<String> =
        compose.onAllNodes(androidx.compose.ui.test.isRoot().not()).fetchSemanticsNodes().mapNotNull { node ->
            node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString()
        }

    private fun dismissCelebrations() {
        val labels = listOf(s(R.string.celebrate_tap_to_continue), s(R.string.action_continue))
        repeat(20) {
            val label = labels.firstOrNull { compose.onAllNodesWithText(it, substring = true).fetchSemanticsNodes().isNotEmpty() } ?: return
            compose.onAllNodesWithText(label, substring = true)[0].performClick()
            advance(1_200)
        }
    }

    @Test fun everyTabOpensInLightThemeAndFilipino() {
        assertEquals("Kasaysayan", s(R.string.tab_history))
        assertEquals("Paglalakad", com.dailyactive.ui.i18n.builtInTypeName(app, "walking"))
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, name = "Tester", animationSpeed = 1f, theme = "light", accent = "sky") }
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
            dismissCelebrations()
            assertTrue("light palette not applied", ThemeState.palette.isLight)
            for (tab in listOf(R.string.tab_history, R.string.tab_stats, R.string.tab_settings, R.string.tab_today)) {
                dismissCelebrations()
                val label = s(tab)
                assertTrue("tab $label missing: ${visibleTexts().take(30)}", compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty())
                compose.onAllNodesWithText(label)[0].performClick()
                advance(1_500)
            }
            // Unrenamed built-in types show their Filipino name ("Motorcycle ride" is "Motorsiklo").
            dismissCelebrations()
            compose.onNodeWithContentDescription(s(R.string.log_activity_shortcut)).performSemanticsAction(SemanticsActions.OnClick)
            advance(1_500)
            val texts = visibleTexts()
            assertTrue("log screen not in Filipino: ${texts.take(40)}", texts.any { s(R.string.log_title) in it || s(R.string.log_save_activity) in it })
            // The activity picker lists every type.
            compose.onAllNodesWithContentDescription(s(R.string.log_change_activity))[0].performSemanticsAction(SemanticsActions.OnClick)
            advance(1_500)
            val picker = visibleTexts()
            assertTrue("built-in type names not translated: ${picker.take(40)}", picker.any { "Motorsiklo" in it })
        }
        // Domain text: numbers are carried into the translated template.
        assertEquals("Panatilihin ang 7-araw na streak.", tr("Keep a 7-day streak going."))
        assertEquals("Unknown English stays English.", tr("Unknown English stays English."))
    }
}

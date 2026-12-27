package com.dailyactive

import android.content.res.Configuration
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.view.WindowCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The phone's own light mode must not give dark status bar icons on Stryde's dark theme: 1.0.0
 * followed the system setting, so the clock and icons were unreadable on light-mode phones.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "notnight")
class StatusBarTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val graph get() = ApplicationProvider.getApplicationContext<DailyActiveApp>().graph

    @org.junit.Before fun initWorkManager() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext())
    }

    @Test fun darkThemeKeepsLightIconsOnALightModePhone() {
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = 0f) }
        }
        compose.mainClock.autoAdvance = false
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                compose.mainClock.advanceTimeBy(4_000)
                scenario.onActivity { activity ->
                    val night = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                    check(night != Configuration.UI_MODE_NIGHT_YES) { "test needs a light-mode phone" }
                    val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
                    assertFalse("dark status bar icons on the dark theme", bars.isAppearanceLightStatusBars)
                    assertFalse("dark navigation bar icons on the dark theme", bars.isAppearanceLightNavigationBars)
                }
            }
        } finally {
            runBlocking { graph.settings.update { com.dailyactive.data.AppSettings() } }
        }
    }
}

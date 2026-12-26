package com.dailyactive.wear

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.wear.data.WatchSummary
import com.dailyactive.wear.data.WatchToday
import com.dailyactive.wear.data.WatchType
import com.dailyactive.wear.data.WatchWeek
import com.dailyactive.wear.data.WearCodec
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Launches the watch app on the JVM: home before and after a sync, the activity list, a timer-only workout. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w227dp-h227dp-round-watch")
class WearLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<StrydeWearApp>()

    @Test fun homeBeforeTheFirstSync() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Open Stryde on your phone to sync").assertExists()
            compose.onNodeWithText("Start").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("Hiking").assertExists()
        }
    }

    @Test fun syncedHomeAndATimerWorkout() {
        val summary = WatchSummary(
            generatedAt = System.currentTimeMillis(),
            today = WatchToday(12, 30),
            streak = 7,
            week = WatchWeek(List(7) { false }, (java.time.LocalDate.now().dayOfWeek.value - 1)),
            useMiles = false,
            types = listOf(WatchType("gym", "Gym", 0xB18CFF, tracksDistance = false, countsAsActive = true)),
        )
        app.store.saveSummary(WearCodec.encode(summary))
        // Robolectric can't answer the permission dialog; granted, Health Services is tried and
        // (absent on the JVM) the workout falls back to timer only, like a watch without sensors.
        org.robolectric.Shadows.shadowOf(app).grantPermissions(
            android.Manifest.permission.BODY_SENSORS,
            android.Manifest.permission.ACTIVITY_RECOGNITION,
            android.Manifest.permission.POST_NOTIFICATIONS,
        )
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("7").assertExists()
            compose.onNodeWithText("12 / 30 min").assertExists()
            compose.onNodeWithText("Start").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("Gym").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("Pause").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("Finish").performClick()
            compose.waitForIdle()
            // Under a minute: nothing is saved.
            compose.onNodeWithText("Under a minute, so it wasn't saved.").assertExists()
            compose.onNodeWithText("Done").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("Start").assertExists()
        }
    }
}

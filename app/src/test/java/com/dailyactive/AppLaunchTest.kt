package com.dailyactive

import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.dailyactive.data.Session
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/**
 * Smoke test of the real app on the JVM: launches MainActivity (splash, onboarding, Home), then
 * visits every tab and the log screen with some history in the database. Catches crashes on start
 * and on each main screen without an emulator.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppLaunchTest {
    @get:Rule val compose = createEmptyComposeRule()

    /** Robolectric doesn't run androidx.startup, which initializes WorkManager on real devices. */
    @org.junit.Before fun initWorkManager() {
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(ApplicationProvider.getApplicationContext())
        // These tests walk every Today card, so they turn all of them on (Today starts minimal).
        kotlinx.coroutines.runBlocking {
            com.dailyactive.data.HomeLayoutStore(ApplicationProvider.getApplicationContext())
                .save(com.dailyactive.domain.HomeLayout(hidden = emptySet()))
        }
    }

    @org.junit.After fun resetHomeLayout() = kotlinx.coroutines.runBlocking {
        com.dailyactive.data.HomeLayoutStore(ApplicationProvider.getApplicationContext()).reset()
    }

    private val graph get() = ApplicationProvider.getApplicationContext<DailyActiveApp>().graph

    private fun advance(ms: Long) {
        compose.mainClock.advanceTimeBy(ms)
    }

    private fun visibleTexts(): List<String> =
        compose.onAllNodes(androidx.compose.ui.test.isRoot().not()).fetchSemanticsNodes()
            .mapNotNull { node ->
                node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString()
            }

    private fun dismissCelebrations() {
        repeat(20) {
            val button = listOf("Tap to continue", "Next (", "Continue").firstOrNull { label ->
                compose.onAllNodesWithText(label, substring = label != "Continue").fetchSemanticsNodes().isNotEmpty()
            } ?: return
            compose.onAllNodesWithText(button, substring = button != "Continue")[0].performClick()
            advance(1_200)
        }
    }

    @Test fun firstLaunchShowsOnboardingWithoutCrashing() {
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            assertTrue(compose.onAllNodesWithText("Stryde", substring = true, ignoreCase = true).fetchSemanticsNodes().isNotEmpty() ||
                compose.onAllNodesWithText("2027", substring = true).fetchSemanticsNodes().isNotEmpty())
        }
    }

    @Test fun cloudScreenOpensFromSettingsWhenConfigured() {
        runBlocking {
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = 0f) }
        }
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(
            "https://strydetest.supabase.co", "sb_publishable_stryde_test",
        ))
        compose.mainClock.autoAdvance = false
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                advance(3_000)
                dismissCelebrations()
                compose.onNodeWithText("Settings").performSemanticsAction(SemanticsActions.OnClick)
                advance(1_500)
                val cloudEntry = compose.onAllNodesWithText("Cloud & friends", substring = true)
                assertTrue("Cloud entry missing (configured=${graph.cloud.configuration.value != null}): ${visibleTexts()}",
                    cloudEntry.fetchSemanticsNodes().isNotEmpty())
                cloudEntry[0].performSemanticsAction(SemanticsActions.OnClick)
                advance(1_500)
                assertTrue(compose.onAllNodesWithText("Sign in to Stryde", ignoreCase = true).fetchSemanticsNodes().isNotEmpty())
            }
        } finally {
            graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        }
    }

    @Test fun mapsAndSavedTrailsOpenWithGpsHistory() {
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = 0f) }
            com.dailyactive.ui.map.saveTileUrl(
                ApplicationProvider.getApplicationContext(), "https://127.0.0.1:1/{z}/{x}/{y}.png",
            )
            val id = graph.sessions.save(
                Session(typeId = "hiking", startAt = System.currentTimeMillis(), epochDay = 0,
                    durationSec = 90, distanceM = 120.0, place = "GPS Ridge", source = "gps"),
                emptyList(),
            )
            val points = listOf(
                com.dailyactive.data.TrackPoint(sessionId = id, lat = 14.0, lon = 121.0,
                    altitude = null, accuracy = 4.0, time = 0, segmentMeters = 0.0,
                    segmentSeconds = 0.0, smoothedAltitude = null),
                com.dailyactive.data.TrackPoint(sessionId = id, lat = 14.001, lon = 121.0,
                    altitude = null, accuracy = 4.0, time = 10, segmentMeters = 120.0,
                    segmentSeconds = 10.0, smoothedAltitude = null),
            )
            graph.db.tracks().insert(points)
        }
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            fun awaitText(label: String, substring: Boolean = false) {
                compose.waitUntil(5_000) {
                    advance(32)
                    compose.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty()
                }
            }
            fun click(label: String, substring: Boolean = false) {
                awaitText(label, substring)
                compose.onNodeWithText(label, substring = substring).performSemanticsAction(SemanticsActions.OnClick)
                advance(1_500)
            }
            fun scrollToDetailsRoute() {
                compose.waitUntil(5_000) {
                    advance(32)
                    compose.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().isNotEmpty()
                }
                // The seeded session has a hero, statistics and place before its GPS route.
                compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToIndex(3)
                advance(1_500)
            }

            advance(3_000)
            dismissCelebrations()
            click("History")
            compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToNode(hasText("GPS Ridge", substring = true))
            click("GPS Ridge", substring = true)
            scrollToDetailsRoute()
            click("Full-screen map")
            awaitText("Route map")
            clickBack()
            scrollToDetailsRoute()
            click("Save trail")
            awaitText("Save favourite trail")
            click("Save")
            compose.waitUntil(5_000) {
                advance(32)
                compose.onAllNodesWithText("Save favourite trail").fetchSemanticsNodes().isEmpty()
            }
            clickBack()
            click("Stats")
            click("Route heatmap")
            awaitText("All years")
            click("Hiking")
            clickBack()
            click("Favourite trails")
            awaitText("GPS Ridge")
            awaitText("Easy")
            awaitText("About 1 min at a typical pace")
            click("Offline maps")
            awaitText("Tile server URL")
            click("Cancel")
            click("Follow this trail")
            compose.onNodeWithText("GPS tracking").assertExists()
            awaitText("GPS Ridge")
        }
    }

    @Test fun garageOpensFromHomeAlertAndSettings() {
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = 0f) }
            val today = LocalDate.now().toEpochDay()
            val bike = graph.garage.saveVehicle(com.dailyactive.data.Vehicle(name = "Scrambler", make = "Ducati", year = 2022, odometerM = 5_000_000.0, odometerDay = today))
            graph.garage.saveServiceItem(com.dailyactive.data.ServiceItem(vehicleId = bike, kind = "oil", name = "Oil change", intervalM = 1_000_000.0, baseDay = today, baseOdometerM = 0.0))
            graph.garage.saveFill(com.dailyactive.data.FuelFillEntity(vehicleId = bike, epochDay = today - 10, odometerM = 4_700_000.0, litres = 9.0, cost = 540.0))
            graph.garage.saveFill(com.dailyactive.data.FuelFillEntity(vehicleId = bike, epochDay = today - 2, odometerM = 5_000_000.0, litres = 10.0, cost = 600.0))
            graph.garage.saveGear(com.dailyactive.data.Gear(name = "Road helmet", kind = "helmet", defaultTypes = "motorcycle"))
            val ride = graph.sessions.save(
                Session(typeId = "motorcycle", startAt = System.currentTimeMillis(), epochDay = 0, durationSec = 3600, distanceM = 80_000.0, place = "Coast road"),
                emptyList(),
            )
            graph.db.garage().assign(ride, bike, emptySet())
        }
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            fun awaitText(label: String, substring: Boolean = false) {
                compose.waitUntil(5_000) {
                    advance(32)
                    compose.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty()
                }
            }
            fun click(label: String, substring: Boolean = false) {
                awaitText(label, substring)
                compose.onAllNodesWithText(label, substring = substring)[0].performSemanticsAction(SemanticsActions.OnClick)
                advance(1_500)
            }
            // Scrolls whichever lazy list holds [key]; scrolling by key is direct, unlike searching by text.
            fun scrollToKey(key: String) {
                compose.waitUntil(5_000) {
                    advance(32)
                    compose.onAllNodes(hasScrollToKeyAction()).fetchSemanticsNodes().isNotEmpty()
                }
                val lists = compose.onAllNodes(hasScrollToKeyAction())
                val done = (0 until lists.fetchSemanticsNodes().size).any { index ->
                    runCatching { lists[index].performScrollToKey(key) }.isSuccess
                }
                assertTrue("no list holds $key", done)
                advance(500)
            }

            advance(3_000)
            dismissCelebrations()
            scrollToKey("garage")
            click("Oil change overdue", substring = true)
            awaitText("MAINTENANCE")
            // Today's reading already includes today's ride.
            awaitText("5,000 km", substring = true)
            click("Done it")
            awaitText("Log oil change")
            click("Cancel")
            scrollToKey("fuel-h")
            click("Log fill-up")
            awaitText("Filled to the top")
            click("Cancel")
            clickBack()

            click("Settings")
            scrollToKey("garage")
            click("Garage & gear")
            awaitText("Scrambler")
            click("Gear")
            awaitText("Road helmet")
            click("Rides")
            awaitText("LONGEST RIDE")
            click("Vehicles")
            click("Add vehicle")
            awaitText("Odometer today (km)")
            clickBack()
            clickBack()

            click("Today")
            compose.onNodeWithContentDescription("Log activity").performSemanticsAction(SemanticsActions.OnClick)
            advance(1_500)
            // The activity is one card now; its picker sheet lists every type.
            compose.onAllNodesWithContentDescription("Change activity")[0].performSemanticsAction(SemanticsActions.OnClick)
            advance(1_500)
            click("Motorcycle ride")
            awaitText("VEHICLE")
            awaitText("Road helmet")
        }
    }

    /** History → Calendar shows the year, opens today's sessions from the month grid, then logs on that date. */
    @Test fun historyCalendarOpensADay() {
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        val today = LocalDate.now()
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, goalYear = today.year, animationSpeed = 1f) }
            val zone = ZoneId.systemDefault()
            listOf("jogging" to "Calendar loop", "motorcycle" to "Calendar ride").forEach { (type, place) ->
                graph.sessions.save(
                    Session(typeId = type, startAt = today.atTime(0, 30).atZone(zone).toInstant().toEpochMilli(),
                        epochDay = 0, durationSec = 40 * 60, place = place),
                    emptyList(),
                )
            }
        }
        compose.mainClock.autoAdvance = false
        try { ActivityScenario.launch(MainActivity::class.java).use {
            fun awaitText(label: String) = compose.waitUntil(5_000) {
                advance(32)
                compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
            }
            advance(3_000)
            dismissCelebrations()
            compose.onAllNodesWithText("History")[0].performClick()
            advance(1_500)
            compose.onNodeWithText("Calendar").performSemanticsAction(SemanticsActions.OnClick)
            advance(1_500)
            awaitText("Your year".uppercase())
            assertTrue("year switcher missing", compose.onAllNodesWithText(today.year.toString()).fetchSemanticsNodes().isNotEmpty())
            compose.onAllNodes(hasScrollToKeyAction())[0].performScrollToKey("ycal-grid")
            advance(800)
            compose.onNode(androidx.compose.ui.test.hasTestTag("ycal-day-${today.toEpochDay()}"))
                .performSemanticsAction(SemanticsActions.OnClick)
            advance(1_500)
            awaitText("Log activity")
            assertTrue("day sheet sessions missing: ${visibleTexts().take(40)}",
                compose.onAllNodesWithText("Jogging", substring = true).fetchSemanticsNodes().isNotEmpty())
            compose.onAllNodesWithText("Log activity")[0].performSemanticsAction(SemanticsActions.OnClick)
            advance(1_500)
            compose.waitUntil(5_000) {
                advance(32)
                visibleTexts().any { "Save activity" in it }
            }
        } } finally {
            runBlocking { graph.settings.update { com.dailyactive.data.AppSettings() } }
        }
    }

    /** History's export/import menu: CSV export shares, a picked GPX becomes a session, and its route exports as GPX. */
    @Test fun historyExportsCsvAndImportsGpx() {
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        val gpx = java.io.File(ApplicationProvider.getApplicationContext<DailyActiveApp>().cacheDir, "ridge.gpx").apply {
            writeText(
                """<?xml version="1.0"?><gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1"><trk><name>Imported ridge</name><trkseg>""" +
                    (0 until 50).joinToString("") { "<trkpt lat=\"${14 + it * 0.0002}\" lon=\"121\"><ele>${100 + it}</ele><time>2026-06-0${1}T06:${"%02d".format(it)}:00Z</time></trkpt>" } +
                    "</trkseg></trk></gpx>",
            )
        }
        // Skip the real update check: its prompt, answered from the network, would cover the menu.
        ApplicationProvider.getApplicationContext<DailyActiveApp>().getSharedPreferences("updates", 0)
            .edit().putLong("checked_at", System.currentTimeMillis()).commit()
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = 0f) }
            graph.sessions.save(
                Session(typeId = "jogging", startAt = System.currentTimeMillis(), epochDay = 0, durationSec = 600, place = "Manual loop"),
                emptyList(),
            )
        }
        compose.mainClock.autoAdvance = false
        try { ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun awaitText(label: String, substring: Boolean = false) = compose.waitUntil(10_000) {
                advance(32)
                Thread.sleep(5)
                compose.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty()
            }
            fun click(label: String, substring: Boolean = false) {
                awaitText(label, substring)
                compose.onAllNodesWithText(label, substring = substring)[0].performSemanticsAction(SemanticsActions.OnClick)
                advance(1_500)
            }
            fun exportGpx() {
                runCatching { compose.waitUntil(10_000) {
                    advance(32)
                    compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Export GPX")).fetchSemanticsNodes().isNotEmpty()
                } }.onFailure { throw AssertionError("no session screen: ${visibleTexts().take(40)}", it) }
                compose.onNodeWithContentDescription("Export GPX").performSemanticsAction(SemanticsActions.OnClick)
            }
            fun openMenu() {
                compose.onNodeWithContentDescription("Export and import").performSemanticsAction(SemanticsActions.OnClick)
                advance(800)
            }
            // The written file is the check: Robolectric's FileProvider can't map Windows temp paths, so the share sheet may not open here.
            val exports = java.io.File(ApplicationProvider.getApplicationContext<DailyActiveApp>().cacheDir, "shared-exports")
            fun awaitExport(extension: String, contains: String) = compose.waitUntil(10_000) {
                advance(32)
                Thread.sleep(5)
                exports.walkTopDown().any { it.extension == extension && contains in it.readText() }
            }

            advance(3_000)
            dismissCelebrations()
            click("History")
            openMenu()
            awaitText("Import GPX")
            click("Export CSV · all sessions")
            awaitExport("csv", "Manual loop")
            openMenu()
            click("Import GPX")
            var picker: android.content.Intent? = null
            scenario.onActivity { picker = org.robolectric.Shadows.shadowOf(it).peekNextStartedActivityForResult()?.intent }
            assertTrue("file picker not opened", picker?.action == android.content.Intent.ACTION_OPEN_DOCUMENT)
            scenario.onActivity {
                org.robolectric.Shadows.shadowOf(it).receiveResult(
                    picker!!, android.app.Activity.RESULT_OK, android.content.Intent().setData(android.net.Uri.fromFile(gpx)),
                )
            }
            awaitText("Past session")
            awaitText("50 points", substring = true)
            click("Import")
            awaitText("Imported ridge")
            compose.waitUntil(10_000) {
                advance(32)
                Thread.sleep(5)
                runBlocking { graph.sessions.all.first().any { it.session.source == "gpx" } }
            }
            val imported = runBlocking { graph.sessions.all.first().first { it.session.source == "gpx" }.session }
            assertTrue(imported.durationSec == 49 * 60 && (imported.distanceM ?: 0.0) > 1_000)
            assertTrue(runBlocking { graph.db.tracks().observe(imported.id).first().size } == 50)

            // The import opens the new session.
            exportGpx()
            awaitExport("gpx", "<trkpt lat=\"14.0098000\" lon=\"121.0000000\"><ele>149.0</ele><time>2026-06-01T06:49:00Z</time>")
            clickBack()
            click("Manual loop", substring = true)
            exportGpx()
            awaitText("This session has no GPS route", substring = true)
        } } finally {
            runBlocking { graph.settings.update { com.dailyactive.data.AppSettings() } }
        }
    }

    private fun clickBack() {
        compose.onNodeWithContentDescription("Back").performSemanticsAction(SemanticsActions.OnClick)
        advance(1_500)
    }

    @Test fun everyTabOpensWithHistory() {
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, name = "Tester", animationSpeed = 1f) }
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
            for (tab in listOf("History", "Stats", "Settings", "Today")) {
                dismissCelebrations()
                compose.onAllNodesWithText(tab).fetchSemanticsNodes().let { assertTrue("tab $tab missing", it.isNotEmpty()) }
                compose.onAllNodesWithText(tab)[0].performClick()
                advance(1_500)
                if (tab == "Settings") compose.onNodeWithText("Cloud & friends").assertDoesNotExist()
            }
            dismissCelebrations()
            // Today is grouped now: the interval shortcut sits below the hero card, so scroll to it.
            compose.onAllNodes(hasScrollToKeyAction())[0].performScrollToKey("intervals")
            advance(600)
            compose.onAllNodesWithText("Interval training")[0].performClick()
            advance(1_500)
            assertTrue("interval editor not shown", compose.onAllNodesWithText("Workout setup").fetchSemanticsNodes().isNotEmpty())
            compose.onNodeWithContentDescription("Back").performClick()
            advance(1_500)
            compose.onNodeWithContentDescription("Log activity").performSemanticsAction(SemanticsActions.OnClick)
            advance(1_500)
            val texts = visibleTexts()
            assertTrue("log screen not shown; on screen: ${texts.take(40)}", texts.any { "Log activity" in it || "Save activity" in it })
        }
    }
    @Test fun recoveryCardsOpenReadinessWaterAndSleep() {
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = 1f) }
            val zone = ZoneId.systemDefault()
            (1..20).forEach { daysAgo ->
                val start = LocalDate.now().minusDays(daysAgo.toLong()).atTime(7, 0).atZone(zone).toInstant().toEpochMilli()
                graph.sessions.save(
                    Session(typeId = "jogging", startAt = start, epochDay = 0, durationSec = 40 * 60, effort = 6, mood = 4),
                    emptyList(),
                )
            }
            graph.hydration.add(500)
            val (bed, wake) = com.dailyactive.domain.nightTimes(LocalDate.now(), java.time.LocalTime.of(23, 0), java.time.LocalTime.of(6, 30), zone)
            graph.sleep.save(bed, wake, 4)
        }
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            fun awaitText(label: String) = compose.waitUntil(5_000) {
                advance(32)
                compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
            }
            fun openFromHome(eyebrow: String) {
                dismissCelebrations()
                compose.waitUntil(5_000) {
                    advance(32)
                    compose.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().isNotEmpty()
                }
                // Jump to the card by its LazyColumn key: Home grows with every feature, so swiping can overshoot.
                compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToKey(eyebrow.lowercase())
                advance(600)
                compose.onAllNodesWithText(eyebrow)[0].performSemanticsAction(SemanticsActions.OnClick)
                advance(1_500)
            }

            advance(3_000)
            openFromHome("READINESS")
            awaitText("Readiness")
            assertTrue("no advice shown: ${visibleTexts().take(30)}", visibleTexts().any {
                it == "Go hard today" || it == "Easy day" || it == "Rest day suggested"
            })
            clickBack()
            openFromHome("WATER")
            awaitText("Water")
            awaitText("500 ml")
            compose.onAllNodesWithText("+250 ml")[0].performClick()
            compose.waitUntil(5_000) {
                advance(32)
                Thread.sleep(10)
                compose.onAllNodesWithText("750 ml").fetchSemanticsNodes().isNotEmpty()
            }
            clickBack()
            openFromHome("SLEEP")
            awaitText("LAST TWO WEEKS")
            compose.onNode(
                androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasAnyDescendant(hasText("Log sleep")),
                useUnmergedTree = true,
            ).performSemanticsAction(SemanticsActions.OnClick)
            advance(1_500)
            awaitText("Log a night")
        }
    }

    private fun openReviewFromStats() {
        advance(3_000)
        dismissCelebrations()
        compose.onAllNodesWithText("Stats")[0].performClick()
        advance(1_500)
        dismissCelebrations()
        val entry = compose.onAllNodesWithText("YEAR IN REVIEW")
        assertTrue("review entry missing on Stats: ${visibleTexts().take(30)}", entry.fetchSemanticsNodes().isNotEmpty())
        entry[0].performClick()
        // The story loads history off the main thread: let it land before looking.
        repeat(60) {
            if (compose.onAllNodesWithText("IN REVIEW", substring = true).fetchSemanticsNodes().size > 1 ||
                compose.onAllNodesWithText("Not enough data yet").fetchSemanticsNodes().isNotEmpty()
            ) return
            advance(100)
            Thread.sleep(25)
        }
    }

    /** DataStore outlives a test in this process: put the settings back for the tests after us. */
    private fun resetSettings() = runBlocking { graph.settings.update { com.dailyactive.data.AppSettings() } }

    @org.junit.After fun restoreSettingsAfterReviewTests() {
        if (reviewTest) resetSettings()
    }

    private var reviewTest = false

    @Test fun yearReviewPlaysEverySlideFromStats() {
        reviewTest = true
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        val year = LocalDate.now().year
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, goalYear = year, animationSpeed = 1f) }
            val zone = ZoneId.systemDefault()
            val first = LocalDate.of(year, 1, 1)
            listOf("hiking" to 0, "jogging" to 1, "jogging" to 2, "hiking" to 40, "motorcycle" to 41, "jogging" to 90, "hiking" to 91).forEach { (type, day) ->
                val start = first.plusDays(day.toLong()).atTime(6, 15).atZone(zone).toInstant().toEpochMilli()
                graph.sessions.save(
                    Session(typeId = type, startAt = start, epochDay = 0, durationSec = 50 * 60, distanceM = 7400.0, place = "Ridge", elevationGainM = 320.0),
                    emptyList(),
                )
            }
        }
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            openReviewFromStats()
            val next = compose.onNode(androidx.compose.ui.test.SemanticsMatcher("click label Next slide") { it.config.getOrElseNullable(SemanticsActions.OnClick) { null }?.label == "Next slide" })
            val seen = mutableSetOf<String>()
            repeat(16) {
                seen += visibleTexts()
                next.performSemanticsAction(SemanticsActions.OnClick)
                advance(2_500)
            }
            seen += visibleTexts()
            assertTrue("intro missing: ${seen.take(40)}", seen.any { "YOUR YEAR IN REVIEW" in it })
            assertTrue("top activity missing", seen.any { "YOUR TOP ACTIVITY" in it })
            assertTrue("streak missing", seen.any { "LONGEST STREAK" in it })
            assertTrue("persona missing", seen.any { "IN ONE WORD" in it })
            assertTrue("summary missing: ${visibleTexts()}", visibleTexts().any { "ON STRYDE" in it })
            compose.onNodeWithText("Share my year").assertExists()
            compose.onNodeWithContentDescription("Close review").performClick()
            advance(1_500)
            assertTrue(compose.onAllNodesWithText("YEAR IN REVIEW").fetchSemanticsNodes().isNotEmpty())
        }
    }

    @Test fun yearReviewWithoutDataShowsTheEmptyState() {
        reviewTest = true
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, goalYear = LocalDate.now().year + 1, animationSpeed = 0f) }
        }
        compose.mainClock.autoAdvance = false
        ActivityScenario.launch(MainActivity::class.java).use {
            openReviewFromStats()
            assertTrue("empty state missing: ${visibleTexts()}", compose.onAllNodesWithText("Not enough data yet").fetchSemanticsNodes().isNotEmpty())
            compose.onNodeWithText("Share").assertDoesNotExist()
        }
    }

    /** A faster run is celebrated on save; Stats opens Records, and a record opens its session's "New PR". */
    @Test fun recordsOpenFromStatsAndCelebrateANewPr() {
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, name = "Tester", animationSpeed = 0f) }
            val zone = ZoneId.systemDefault()
            fun start(daysAgo: Long) = LocalDate.now().minusDays(daysAgo).atTime(7, 0).atZone(zone).toInstant().toEpochMilli()
            graph.sessions.save(Session(typeId = "jogging", startAt = start(3), epochDay = 0, durationSec = 30 * 60, distanceM = 5000.0), emptyList())
            graph.sessions.save(Session(typeId = "hiking", startAt = start(2), epochDay = 0, durationSec = 90 * 60, distanceM = 8000.0, elevationGainM = 420.0), emptyList())
            val before = graph.records.snapshot()
            val id = graph.sessions.save(Session(typeId = "jogging", startAt = start(1), epochDay = 0, durationSec = 25 * 60, distanceM = 5000.0), emptyList())
            graph.records.checkSaved(id, before)
            val pr = graph.gamification.celebrations.value.filterIsInstance<com.dailyactive.data.Celebration.NewRecords>().singleOrNull()
            assertTrue("no PR celebration queued", pr != null && pr.sessionId == id && pr.records.any { it.kind == com.dailyactive.domain.PrKind.Fastest5k })
            // Saving it again isn't a second PR.
            graph.gamification.dismiss(pr!!.key)
            graph.records.checkSaved(id, graph.records.snapshot())
            assertTrue("PR celebrated twice", graph.gamification.celebrations.value.none { it is com.dailyactive.data.Celebration.NewRecords })
            graph.gamification.celebrate(pr)
        }
        compose.mainClock.autoAdvance = false
        try { ActivityScenario.launch(MainActivity::class.java).use {
            fun awaitText(label: String) = try {
                compose.waitUntil(5_000) {
                    advance(32)
                    compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
                }
            } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
                throw AssertionError("'$label' not shown; on screen: ${visibleTexts().take(40)}", e)
            }
            advance(3_000)
            // The save's celebration uses the shared overlay, after the badges the seeded history earned.
            repeat(20) {
                if (compose.onAllNodesWithText("NEW PR").fetchSemanticsNodes().isNotEmpty()) return@repeat
                compose.onAllNodesWithText("Next (", substring = true).fetchSemanticsNodes().takeIf { it.isNotEmpty() }
                    ?.let { compose.onAllNodesWithText("Next (", substring = true)[0].performClick() }
                advance(600)
            }
            awaitText("NEW PR")
            awaitText("25:00 · Jogging")
            dismissCelebrations()
            compose.onAllNodesWithText("Stats")[0].performClick()
            advance(1_500)
            dismissCelebrations()
            awaitText("All-time records")
            compose.onAllNodesWithText("All-time records")[0].performSemanticsAction(SemanticsActions.OnClick)
            advance(1_500)
            awaitText("Fastest 5 km")
            // Types are grouped in type order: hiking first, then jogging further down.
            compose.onAllNodes(hasScrollToKeyAction())[0].performScrollToKey("r-jogging-Fastest5k")
            advance(500)
            awaitText("25:00")
            compose.onAllNodesWithText("25:00")[0].performClick()
            advance(1_500)
            compose.waitUntil(5_000) { advance(32); compose.onAllNodes(hasScrollToKeyAction()).fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodes(hasScrollToKeyAction())[0].performScrollToKey("records")
            advance(500)
            awaitText("NEW PR")
            compose.onAllNodesWithText("Fastest 5 km")[0].assertExists()
        } } finally {
            runBlocking { graph.settings.update { com.dailyactive.data.AppSettings() } }
        }
    }

    /** Settings → Health Connect opens even though this "phone" has no Health Connect to talk to. */
    @Test fun healthConnectScreenOpens() {
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, name = "Tester", animationSpeed = 0f) }
        }
        compose.mainClock.autoAdvance = false
        try { ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            dismissCelebrations()
            compose.onNodeWithText("Settings").performSemanticsAction(SemanticsActions.OnClick)
            advance(1_500)
            // Settings is one LazyColumn; its Health Connect item has the key "health".
            compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToKey("health")
            advance(500)
            compose.onAllNodesWithText("Set up Health Connect")[0].performSemanticsAction(SemanticsActions.OnClick)
            advance(2_000)
            assertTrue(
                "Health Connect screen not shown: ${visibleTexts()}",
                compose.onAllNodesWithText("Your watch, in Stryde").fetchSemanticsNodes().isNotEmpty(),
            )
        } } finally {
            // DataStore is shared by every test in this JVM: leave first-launch state for the others.
            runBlocking { graph.settings.update { com.dailyactive.data.AppSettings() } }
        }
    }

    /** Settings → Background shows battery status and the watch link switch, which needs the Zepp bridge. */
    @Test fun backgroundSettingsShow() {
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, name = "Tester", animationSpeed = 0f) }
        }
        compose.mainClock.autoAdvance = false
        try { ActivityScenario.launch(MainActivity::class.java).use {
            advance(3_000)
            dismissCelebrations()
            compose.onNodeWithText("Settings").performSemanticsAction(SemanticsActions.OnClick)
            advance(1_500)
            compose.onAllNodes(hasScrollToIndexAction())[0].performScrollToKey("background")
            advance(500)
            assertTrue(
                "Background group not shown: ${visibleTexts()}",
                compose.onAllNodesWithText("Battery optimisation").fetchSemanticsNodes().isNotEmpty() &&
                    compose.onAllNodesWithText("Turn on Zepp watch under Watches first.").fetchSemanticsNodes().isNotEmpty(),
            )
        } } finally {
            runBlocking { graph.settings.update { com.dailyactive.data.AppSettings() } }
        }
    }

    @Test fun stretchRoutinePlaysAndLogsWithMotionOn() = stretchTour(1f)

    @Test fun stretchRoutinePlaysAndLogsWithMotionOff() = stretchTour(0f)

    /** Today's Stretch card: pick a routine and hold length, play, skip, pause, end and log it. */
    private fun stretchTour(speed: Float) {
        graph.cloud.acceptConfiguration(com.dailyactive.cloud.CloudConfig(enabled = false))
        runBlocking {
            graph.types.ensureBuiltIns()
            graph.settings.update { it.copy(onboardingDone = true, animationSpeed = speed) }
        }
        compose.mainClock.autoAdvance = false
        try { ActivityScenario.launch(MainActivity::class.java).use {
            fun awaitText(label: String, substring: Boolean = false) = try {
                compose.waitUntil(10_000) {
                    advance(32)
                    compose.onAllNodesWithText(label, substring = substring).fetchSemanticsNodes().isNotEmpty()
                }
            } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
                throw AssertionError("'$label' not shown; on screen: ${visibleTexts().take(40)}", e)
            }
            fun click(label: String, substring: Boolean = false) {
                awaitText(label, substring)
                compose.onAllNodesWithText(label, substring = substring)[0].performSemanticsAction(SemanticsActions.OnClick)
                advance(1_500)
            }
            fun clickIcon(description: String) {
                compose.onAllNodesWithContentDescription(description)[0].performSemanticsAction(SemanticsActions.OnClick)
                advance(600)
            }
            fun scrollToStretchKey(key: String) {
                compose.waitUntil(10_000) {
                    advance(32)
                    val lists = compose.onAllNodes(hasScrollToKeyAction())
                    (0 until lists.fetchSemanticsNodes().size).any { runCatching { lists[it].performScrollToKey(key) }.isSuccess }
                }
                advance(600)
            }
            advance(3_000)
            dismissCelebrations()
            scrollToStretchKey("stretch")
            click("Stretch and mobility")
            awaitText("Start routine")
            // Nothing logged today, so the morning routine is suggested; pick another and the long holds.
            awaitText("SUGGESTED")
            awaitText("Morning mobility")
            scrollToStretchKey("routine-after-run")
            click("Post-run legs")
            scrollToStretchKey("hero")
            click("Long")
            scrollToStretchKey("step-after-run-calf")
            awaitText("45 s each side")
            scrollToStretchKey("hero")
            click("Start routine")
            awaitText("GET INTO POSITION")
            awaitText("Calf stretch")
            awaitText("Left side")
            // The player runs on the wall clock, so skip instead of waiting out the hold.
            clickIcon("Skip")
            awaitText("SWITCH SIDES")
            awaitText("Right side")
            click("Pause")
            awaitText("PAUSED")
            click("Resume")
            click("End")
            awaitText("Nice stretch")
            click("Log it")
            awaitText("Log activity")
        } } finally {
            runBlocking { graph.settings.update { com.dailyactive.data.AppSettings() } }
        }
    }
}

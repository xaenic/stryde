package com.dailyactive

import com.dailyactive.data.ActivityType
import com.dailyactive.data.Session
import com.dailyactive.domain.BuiltInTypes
import com.dailyactive.domain.HEALTH_SOURCE
import com.dailyactive.domain.HcWorkout
import com.dailyactive.domain.ImportDecision
import com.dailyactive.domain.LinkKind
import com.dailyactive.domain.LinkState
import com.dailyactive.domain.RoutePoint
import com.dailyactive.domain.SessionSpan
import com.dailyactive.domain.SkipReason
import com.dailyactive.domain.TypeTarget
import com.dailyactive.domain.decideImport
import com.dailyactive.domain.exerciseKeyFor
import com.dailyactive.domain.findOverlap
import com.dailyactive.domain.healthSourceName
import com.dailyactive.domain.mergeInto
import com.dailyactive.domain.overlapFraction
import com.dailyactive.domain.preferredSteps
import com.dailyactive.domain.resolveType
import com.dailyactive.domain.routeLegs
import com.dailyactive.domain.sessionFromWorkout
import com.dailyactive.domain.shouldDeleteOnRemoteDeletion
import com.dailyactive.domain.shouldExport
import com.dailyactive.domain.syncedAgo
import com.dailyactive.domain.targetTypeFor
import com.dailyactive.domain.updateFromWorkout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HealthMappingTest {
    private val own = "com.dailyactive"
    private val zepp = "com.huami.watch.hmwatchmanager"
    private val min = 60_000L

    private fun workout(start: Long = 0, end: Long = 30 * min, origin: String = zepp, key: String = "running", modified: Long = 100) =
        HcWorkout("rec-1", origin, key, start, end, modified, distanceM = 5000.0, calories = 320.4, avgHr = 140, maxHr = 171)

    // ---- types ----

    @Test fun builtInExercisesMapToStrydeTypes() {
        assertEquals(TypeTarget.BuiltIn("hiking"), targetTypeFor("hiking"))
        assertEquals(TypeTarget.BuiltIn("jogging"), targetTypeFor("running"))
        assertEquals(TypeTarget.BuiltIn("jogging"), targetTypeFor("running_treadmill"))
        assertEquals(TypeTarget.BuiltIn("walking"), targetTypeFor("walking"))
        assertEquals(TypeTarget.BuiltIn("cycling"), targetTypeFor("biking"))
        assertEquals(TypeTarget.BuiltIn("cycling"), targetTypeFor("biking_stationary"))
        assertEquals(TypeTarget.BuiltIn("swimming"), targetTypeFor("swimming_open_water"))
        assertEquals(TypeTarget.BuiltIn("gym"), targetTypeFor("strength_training"))
        assertEquals(TypeTarget.BuiltIn("gym"), targetTypeFor("weightlifting"))
    }

    @Test fun otherExercisesGetACustomType() {
        val yoga = targetTypeFor("yoga") as TypeTarget.Custom
        assertEquals("hc-yoga", yoga.id)
        assertEquals("Yoga", yoga.name)
        assertEquals("yoga", yoga.icon)
        assertFalse(yoga.tracksDistance)
        assertTrue((targetTypeFor("rowing") as TypeTarget.Custom).tracksDistance)
        // Unknown keys still get a readable name.
        assertEquals("Frisbee disc", (targetTypeFor("frisbee_disc") as TypeTarget.Custom).name)
        assertEquals("hc-other_workout", (targetTypeFor("") as TypeTarget.Custom).id)
    }

    @Test fun resolveReusesTypesAndCreatesMissingOnes() {
        val types = BuiltInTypes.all
        // Walking is off by default: importing a walk switches it on.
        val walking = resolveType(TypeTarget.BuiltIn("walking"), types)
        assertEquals("walking", walking.id)
        assertTrue(walking.toSave!!.enabled)
        assertNull(resolveType(TypeTarget.BuiltIn("hiking"), types).toSave)

        val created = resolveType(targetTypeFor("yoga"), types)
        assertEquals("hc-yoga", created.id)
        assertEquals("Yoga", created.toSave!!.name)
        assertTrue(created.toSave!!.sortOrder > types.maxOf { it.sortOrder })

        // A type the user made with the same name is reused instead of adding a duplicate.
        val mine = ActivityType("custom-1", "yoga ", icon = "yoga", color = 0xFF00FF00)
        val reused = resolveType(targetTypeFor("yoga"), types + mine)
        assertEquals("custom-1", reused.id)
        assertNull(reused.toSave)
    }

    @Test fun exportUsesMatchingExerciseKeys() {
        assertEquals("running", exerciseKeyFor(BuiltInTypes.jogging))
        assertEquals("biking", exerciseKeyFor(BuiltInTypes.cycling))
        assertEquals("yoga", exerciseKeyFor(ActivityType("hc-yoga", "Yoga", "yoga", 0)))
        assertEquals("paddling", exerciseKeyFor(ActivityType("k", "Kayak", "kayaking", 0)))
        assertEquals("other_workout", exerciseKeyFor(ActivityType("x", "Chores", "bolt", 0)))
        assertEquals("other_workout", exerciseKeyFor(null))
    }

    // ---- sources ----

    @Test fun sourceNames() {
        assertEquals("Zepp", healthSourceName(zepp))
        assertEquals("Samsung Health", healthSourceName("com.sec.android.app.shealth"))
        assertEquals("Fit", healthSourceName("com.google.android.apps.fitness"))
        assertEquals("Cool Watch", healthSourceName("com.example.watch", "Cool Watch"))
        assertEquals("com.example.watch", healthSourceName("com.example.watch", " "))
    }

    // ---- dedupe ----

    @Test fun overlapIsShareOfTheShorterSpan() {
        assertEquals(1.0, overlapFraction(0, 10, 2, 8), 1e-9)
        assertEquals(0.5, overlapFraction(0, 10, 5, 15), 1e-9)
        assertEquals(0.0, overlapFraction(0, 10, 10, 20), 1e-9)
        assertEquals(0.0, overlapFraction(0, 10, 20, 30), 1e-9)
        assertEquals(1.0, overlapFraction(5, 5, 0, 10), 1e-9)
    }

    @Test fun findOverlapPicksTheBestMatchAboveThreshold() {
        val w = workout(start = 0, end = 60 * min)
        val spans = listOf(
            SessionSpan(1, 50 * min, 120 * min), // 10 min of 60: too little
            SessionSpan(2, 5 * min, 55 * min), // fully inside
            SessionSpan(3, 20 * min, 90 * min), // 40 of 60
        )
        assertEquals(2L, findOverlap(w, spans))
        assertNull(findOverlap(w, listOf(spans[0])))
    }

    @Test fun ownRecordsAreNeverImported() {
        assertEquals(ImportDecision.Skip(SkipReason.OwnRecord), decideImport(workout(origin = own), own, null, emptySet(), emptyList()))
    }

    @Test fun linkedRecordsAreUpdatedOnlyWhenChanged() {
        val link = LinkState(sessionId = 7, kind = LinkKind.IMPORT, version = 100)
        assertEquals(ImportDecision.Skip(SkipReason.AlreadyImported), decideImport(workout(modified = 100), own, link, emptySet(), emptyList()))
        assertEquals(ImportDecision.Update(7), decideImport(workout(modified = 200), own, link, emptySet(), emptyList()))
        // Merged into a hand-logged session: the user's session wins, never overwritten.
        val merged = link.copy(kind = LinkKind.MERGE)
        assertEquals(ImportDecision.Skip(SkipReason.AlreadyImported), decideImport(workout(modified = 200), own, merged, emptySet(), emptyList()))
    }

    @Test fun deletedInStrydeStaysDeleted() {
        val tombstone = LinkState(sessionId = null, kind = LinkKind.IMPORT, version = 100)
        assertEquals(ImportDecision.Skip(SkipReason.DeletedInStryde), decideImport(workout(modified = 999), own, tombstone, emptySet(), emptyList()))
    }

    @Test fun pausedSourcesAndTinyWorkoutsAreSkipped() {
        assertEquals(ImportDecision.Skip(SkipReason.SourceOff), decideImport(workout(), own, null, setOf(zepp), emptyList()))
        assertEquals(ImportDecision.Skip(SkipReason.TooShort), decideImport(workout(end = 30_000), own, null, emptySet(), emptyList()))
    }

    @Test fun overlappingManualSessionIsMergedNotDuplicated() {
        val manual = listOf(SessionSpan(42, 2 * min, 28 * min))
        assertEquals(ImportDecision.Merge(42), decideImport(workout(), own, null, emptySet(), manual))
        assertEquals(ImportDecision.Create, decideImport(workout(), own, null, emptySet(), emptyList()))
    }

    // ---- sessions ----

    @Test fun workoutBecomesAHealthSession() {
        val s = sessionFromWorkout(workout().copy(title = "Morning run", notes = "Felt good"), "jogging", now = 5)
        assertEquals("jogging", s.typeId)
        assertEquals(30 * 60, s.durationSec)
        assertEquals(5000.0, s.distanceM!!, 1e-9)
        assertEquals(320, s.calories)
        assertEquals(HEALTH_SOURCE, s.source)
        assertEquals("Morning run\nFelt good", s.notes)
    }

    @Test fun updateKeepsWhatTheUserAdded() {
        val mine = sessionFromWorkout(workout(), "jogging").copy(id = 3, notes = "Hill reps", mood = 4, tags = "trail")
        val updated = updateFromWorkout(mine, workout(end = 40 * min).copy(distanceM = 6000.0, title = "Run"), "jogging")
        assertEquals(40 * 60, updated.durationSec)
        assertEquals(6000.0, updated.distanceM!!, 1e-9)
        assertEquals("Hill reps", updated.notes)
        assertEquals(4, updated.mood)
        assertEquals("trail", updated.tags)
    }

    @Test fun mergeFillsOnlyGaps() {
        val manual = Session(id = 1, typeId = "jogging", startAt = 0, epochDay = 0, durationSec = 1800, distanceM = 4800.0)
        val merged = mergeInto(manual, workout())!!
        assertEquals(4800.0, merged.distanceM!!, 1e-9) // the user's own value is kept
        assertEquals(320, merged.calories)
        assertNull(mergeInto(merged, workout()))
    }

    @Test fun remoteDeletionOnlyRemovesUntouchedImports() {
        val link = LinkState(sessionId = 1, kind = LinkKind.IMPORT, version = 1, linkedAt = 1_000)
        assertTrue(shouldDeleteOnRemoteDeletion(link, sessionUpdatedAt = 900))
        assertFalse(shouldDeleteOnRemoteDeletion(link, sessionUpdatedAt = 2_000))
        assertFalse(shouldDeleteOnRemoteDeletion(link.copy(kind = LinkKind.MERGE), 900))
    }

    @Test fun onlyRealStrydeActivityIsExported() {
        val base = Session(typeId = "jogging", startAt = 0, epochDay = 0, durationSec = 600)
        assertTrue(shouldExport(base, BuiltInTypes.jogging))
        assertTrue(shouldExport(base.copy(source = "gps"), BuiltInTypes.jogging))
        assertFalse(shouldExport(base.copy(source = HEALTH_SOURCE), BuiltInTypes.jogging))
        assertFalse(shouldExport(base.copy(durationSec = 0), BuiltInTypes.jogging))
        assertFalse(shouldExport(base, BuiltInTypes.motorcycle))
    }

    // ---- steps, routes, status ----

    @Test fun healthConnectStepsWin() {
        assertEquals(9000, preferredSteps(9000, 4000))
        assertEquals(4000, preferredSteps(null, 4000))
        assertNull(preferredSteps(null, null))
    }

    @Test fun routeLegsMeasureFromThePreviousPoint() {
        val legs = routeLegs(listOf(RoutePoint(0.0, 0.0, 0), RoutePoint(0.0, 0.001, 10_000), RoutePoint(0.0, 0.002, 25_000)))
        assertEquals(0.0, legs[0].meters, 1e-9)
        assertEquals(111.2, legs[1].meters, 0.5)
        assertEquals(15.0, legs[2].seconds, 1e-9)
    }

    @Test fun syncedAgoText() {
        assertEquals("Never", syncedAgo(0, 1_000))
        assertEquals("Just now", syncedAgo(1_000, 30_000))
        assertEquals("12 min ago", syncedAgo(0 + 1, 12 * min + 1))
        assertEquals("3 h ago", syncedAgo(1, 3 * 60 * min + 1))
        assertEquals("2 days ago", syncedAgo(1, 2 * 24 * 60 * min + 1))
    }
}

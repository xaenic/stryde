package com.dailyactive

import com.dailyactive.data.Session
import com.dailyactive.domain.BuiltInTypes
import com.dailyactive.domain.DateRange
import com.dailyactive.domain.SessionQuery
import com.dailyactive.domain.Stopwatch
import com.dailyactive.domain.canDelete
import com.dailyactive.domain.duplicateSession
import com.dailyactive.domain.filterSessions
import com.dailyactive.domain.formatClock
import com.dailyactive.domain.formatElevation
import com.dailyactive.domain.formatTags
import com.dailyactive.domain.matchesText
import com.dailyactive.domain.newTypeId
import com.dailyactive.domain.parseTags
import com.dailyactive.domain.suggestTags
import com.dailyactive.domain.tagsByUse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class TagsTest {
    @Test fun formatNormalizesAndDedupes() {
        assertEquals("trail,early start,rain", formatTags(listOf(" Trail", "early   START", "trail", "", "Rain")))
    }

    @Test fun parseRoundTripsAndSkipsBlanks() {
        assertEquals(listOf("a", "b c"), parseTags("a,, B C ,a"))
        assertEquals(emptyList<String>(), parseTags(""))
    }

    @Test fun commasInsideATagSplitNothing() {
        assertEquals("a b", formatTags(listOf("a,b")))
    }

    @Test fun mostUsedTagsComeFirst() {
        assertEquals(listOf("trail", "rain", "solo"), tagsByUse(listOf("trail,solo", "trail,rain", "rain,trail", "")))
        // Ties sort alphabetically.
        assertEquals(listOf("rain", "trail", "solo"), tagsByUse(listOf("trail,solo", "trail,rain", "rain", "")))
    }

    @Test fun suggestionsPreferPrefixThenContainsAndSkipChosen() {
        val known = listOf("trail", "rain", "train", "mountain", "track")
        assertEquals(listOf("trail", "train", "track"), suggestTags(known, "TR", chosen = emptySet()))
        assertEquals(listOf("rain", "mountain"), suggestTags(known, "ain", chosen = setOf("train")))
        assertEquals(listOf("trail", "rain"), suggestTags(known, "", chosen = emptySet(), limit = 2))
    }
}

class SessionFilterTest {
    private val today = LocalDate.of(2027, 3, 10) // Wednesday

    private fun s(day: LocalDate, notes: String = "", place: String = "", tags: String = "", type: String = "jogging") =
        Session(typeId = type, startAt = 0, epochDay = day.toEpochDay(), durationSec = 1800, notes = notes, place = place, tags = tags)

    @Test fun textMatchesNotesPlaceAndTagsCaseInsensitively() {
        val x = s(today, notes = "Foggy morning", place = "Mt. Pulag", tags = "summit,cold")
        assertTrue(x.matchesText("fog"))
        assertTrue(x.matchesText("PULAG"))
        assertTrue(x.matchesText("summit"))
        assertTrue(x.matchesText("  cold   foggy "))
        assertFalse(x.matchesText("cold beach"))
        assertTrue(x.matchesText(""))
    }

    @Test fun rangesUseMondayWeeksAndCalendarMonthsAndYears() {
        assertEquals(LocalDate.of(2027, 3, 8)..LocalDate.of(2027, 3, 14), DateRange.ThisWeek.bounds(today))
        assertEquals(LocalDate.of(2027, 3, 1)..LocalDate.of(2027, 3, 31), DateRange.ThisMonth.bounds(today))
        assertEquals(LocalDate.of(2027, 1, 1)..LocalDate.of(2027, 12, 31), DateRange.ThisYear.bounds(today))
        assertNull(DateRange.All.bounds(today))
        val reversed = DateRange.Custom(today, today.minusDays(3)).bounds(today)
        assertEquals(today.minusDays(3)..today, reversed)
    }

    @Test fun filtersCombine() {
        val list = listOf(
            s(today, tags = "trail", type = "hiking"),
            s(today.minusDays(1), tags = "trail"),
            s(today.minusDays(30), tags = "trail", type = "hiking"),
            s(today, notes = "trail run notes", type = "hiking"),
        )
        val q = SessionQuery(typeId = "hiking", tag = "trail", range = DateRange.ThisWeek)
        assertEquals(listOf(list[0]), list.filterSessions(q, today) { it })
        assertEquals(list, list.filterSessions(SessionQuery(), today) { it })
        assertEquals(3, list.filterSessions(SessionQuery(text = "trail", typeId = "hiking"), today) { it }.size)
    }
}

class StopwatchTest {
    @Test fun countsWallClockTimeMinusPauses() {
        var w = Stopwatch().start(1_000)
        assertTrue(w.running)
        assertEquals(4_000, w.elapsedMs(5_000))
        w = w.pause(5_000)
        assertTrue(w.paused)
        assertEquals(4_000, w.elapsedMs(60_000)) // frozen while paused
        w = w.resume(65_000)
        assertEquals(5_000, w.elapsedMs(66_000))
        w = w.pause(70_000).resume(80_000)
        assertEquals(10_000, w.elapsedMs(81_000))
    }

    @Test fun pauseAndResumeAreIdempotent() {
        val w = Stopwatch().start(1_000).pause(1_010).pause(1_020)
        assertEquals(1_010, w.pausedAt)
        assertEquals(w.resume(1_030), w.resume(1_030).resume(1_040))
        assertEquals(Stopwatch(), Stopwatch().pause(5).resume(9))
    }

    @Test fun idleIsZeroAndClockSkewNeverGoesNegative() {
        assertEquals(0, Stopwatch().elapsedMs(1_000))
        assertEquals(0, Stopwatch().start(10_000).elapsedMs(5_000))
    }

    @Test fun loggedSecondsRoundsToMinutesWithAFloorOfOne() {
        val t0 = 1_000_000L
        val w = Stopwatch().start(t0)
        assertEquals(60, w.loggedSeconds(t0 + 10_000))
        assertEquals(25 * 60, w.loggedSeconds(t0 + 25 * 60_000 + 29_000))
        assertEquals(26 * 60, w.loggedSeconds(t0 + 25 * 60_000 + 31_000))
    }

    @Test fun clockFormat() {
        assertEquals("0:07", formatClock(7_400))
        assertEquals("12:05", formatClock((12 * 60 + 5) * 1000L))
        assertEquals("1:02:09", formatClock((3600 + 2 * 60 + 9) * 1000L))
    }
}

class SessionOpsTest {
    @Test fun duplicateIsANewManualSessionStartingNow() {
        val original = Session(
            id = 7, typeId = "hiking", startAt = 100, epochDay = 1, durationSec = 3600, distanceM = 5000.0,
            notes = "great", effort = 8, mood = 5, tags = "trail", place = "Ridge", calories = 400, source = "gps",
        )
        val copy = duplicateSession(original, now = 9_000)
        assertEquals(0L, copy.id)
        assertEquals(9_000L, copy.startAt)
        assertEquals("hiking", copy.typeId)
        assertEquals(3600, copy.durationSec)
        assertEquals(5000.0, copy.distanceM!!, 0.0)
        assertEquals("trail", copy.tags)
        assertEquals("Ridge", copy.place)
        assertEquals("", copy.notes)
        assertNull(copy.effort)
        assertNull(copy.mood)
        assertEquals("manual", copy.source)
    }

    @Test fun typeIdsAreSlugsThatNeverClash() {
        assertEquals("custom-rock-climbing", newTypeId("Rock Climbing!", emptySet()))
        assertEquals("custom-cafe-run", newTypeId("Café run", emptySet()))
        assertEquals("custom-type", newTypeId("🏄", emptySet()))
        assertEquals("custom-yoga-3", newTypeId("Yoga", setOf("custom-yoga", "custom-yoga-2")))
    }

    @Test fun elevationFollowsUnits() {
        assertEquals("+350 m", formatElevation(350.4, miles = false))
        assertEquals("+1148 ft", formatElevation(350.0, miles = true))
    }

    @Test fun builtInsCannotBeDeleted() {
        assertFalse(BuiltInTypes.hiking.canDelete())
        assertTrue(BuiltInTypes.hiking.copy(id = "custom-x", builtIn = false).canDelete())
    }
}

package com.dailyactive.wear

import com.dailyactive.wear.data.WatchSummary
import com.dailyactive.wear.data.WatchToday
import com.dailyactive.wear.data.WatchType
import com.dailyactive.wear.data.WatchWeek
import com.dailyactive.wear.data.WearWorkout
import com.dailyactive.wear.data.prunePending
import com.dailyactive.wear.data.watchHome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class WatchHomeTest {
    private val zone = ZoneOffset.UTC
    private val thursday = LocalDate.of(2027, 1, 7)
    private fun at(day: LocalDate, hour: Int) = day.atTime(hour, 0).toInstant(zone)

    private fun summary(day: LocalDate = thursday, minutes: Int = 18, streak: Int = 4, days: List<Boolean> = listOf(true, true, true, false, false, false, false)) =
        WatchSummary(
            generatedAt = at(day, 9).toEpochMilli(),
            today = WatchToday(minutes, 30),
            streak = streak,
            week = WatchWeek(days, (day.dayOfWeek.value - 1)),
            useMiles = false,
            types = listOf(
                WatchType("hiking", "Hiking", 0x7BD88F, true, true),
                WatchType("motorcycle", "Motorcycle ride", 0xFF8A3D, true, false),
            ),
        )

    private fun workout(id: String, startHour: Int, minutes: Int, typeId: String = "hiking", day: LocalDate = thursday) = WearWorkout(
        id = id, typeId = typeId,
        startAt = at(day, startHour).toEpochMilli(),
        endAt = at(day, startHour).toEpochMilli() + minutes * 60_000L,
        durationSec = minutes * 60,
    )

    @Test fun showsThePhoneSummaryForToday() {
        val home = watchHome(summary(), emptyList(), at(thursday, 12), zone)
        assertEquals(18, home.todayMinutes)
        assertEquals(30, home.goalMinutes)
        assertEquals(4, home.streak)
        assertEquals(3, home.todayIndex)
        assertEquals(0.6f, home.fraction, 0.001f)
        assertTrue(home.synced)
        assertFalse(home.stale)
        assertTrue(home.atRisk)
        assertEquals(12, home.remaining)
    }

    @Test fun watchWorkoutsAfterTheSummaryCountAtOnce() {
        val home = watchHome(summary(), listOf(workout("a", 10, 15)), at(thursday, 12), zone)
        assertEquals(33, home.todayMinutes)
        assertTrue(home.reached)
        assertEquals(5, home.streak) // the goal was reached on the watch: the streak grows now
        assertTrue(home.week[3])
    }

    @Test fun workoutsTheSummaryAlreadyIncludesAreNotCountedTwice() {
        val home = watchHome(summary(), listOf(workout("a", 7, 15)), at(thursday, 12), zone)
        assertEquals(18, home.todayMinutes)
    }

    @Test fun motorcycleRidesAreLoggedButNotCounted() {
        val home = watchHome(summary(), listOf(workout("a", 10, 40, typeId = "motorcycle")), at(thursday, 12), zone)
        assertEquals(18, home.todayMinutes)
    }

    @Test fun aNewDayStartsAtZeroWithoutThePhone() {
        val friday = thursday.plusDays(1)
        val home = watchHome(summary(days = listOf(true, true, true, true, false, false, false)), emptyList(), at(friday, 8), zone)
        assertEquals(0, home.todayMinutes)
        assertEquals(4, home.todayIndex)
        assertEquals(listOf(true, true, true, true, false, false, false), home.week)
        assertEquals(4, home.streak)
        assertFalse(home.stale)
    }

    @Test fun aNewWeekClearsTheDots() {
        val monday = LocalDate.of(2027, 1, 11)
        val home = watchHome(summary(thursday.plusDays(3)), emptyList(), at(monday, 8), zone)
        assertEquals(List(7) { false }, home.week)
        assertEquals(0, home.todayIndex)
    }

    @Test fun oldSummariesAreMarkedStale() {
        val home = watchHome(summary(), emptyList(), at(thursday.plusDays(3), 8), zone)
        assertTrue(home.stale)
        // A goal reached this long after the last sync can't be added to a streak we can't see.
        val reached = watchHome(summary(), listOf(workout("a", 8, 40, day = thursday.plusDays(3))), at(thursday.plusDays(3), 10), zone)
        assertEquals(4, reached.streak)
    }

    @Test fun alreadyActiveTodayDoesNotGrowTheStreakAgain() {
        val active = summary(minutes = 35, streak = 5, days = listOf(true, true, true, true, false, false, false))
        val home = watchHome(active, listOf(workout("a", 10, 20)), at(thursday, 12), zone)
        assertEquals(55, home.todayMinutes)
        assertEquals(5, home.streak)
    }

    @Test fun worksBeforeTheFirstSync() {
        val home = watchHome(null, listOf(workout("a", 10, 12)), at(thursday, 12), zone)
        assertFalse(home.synced)
        assertEquals(12, home.todayMinutes)
        assertEquals(30, home.goalMinutes)
        assertEquals(0, home.streak)
        assertFalse(home.atRisk)
    }

    @Test fun prunesWeekOldPendingWorkouts() {
        val now = at(thursday, 12).toEpochMilli()
        val kept = prunePending(listOf(workout("new", 10, 5), workout("old", 10, 5, day = thursday.minusDays(8))), now)
        assertEquals(listOf("new"), kept.map { it.id })
    }
}

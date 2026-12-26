package com.dailyactive.wear

import com.dailyactive.wear.data.HrStats
import com.dailyactive.wear.data.WearFormat
import com.dailyactive.wear.data.WearPaths
import com.dailyactive.wear.workout.ActiveWorkout
import com.dailyactive.wear.workout.ExerciseKind
import com.dailyactive.wear.workout.WorkoutClock
import com.dailyactive.wear.workout.exerciseKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkoutLogicTest {
    @Test fun clockExcludesPauses() {
        var c = WorkoutClock(startedAt = 0)
        assertEquals(60_000, c.activeMs(60_000))
        c = c.pause(60_000)
        assertEquals(60_000, c.activeMs(600_000))
        c = c.pause(90_000) // a second pause doesn't move the start of the first
        c = c.resume(120_000)
        assertEquals(90_000, c.activeMs(150_000))
        assertEquals(c, c.resume(200_000))
    }

    @Test fun clockNeverGoesNegative() {
        assertEquals(0, WorkoutClock(startedAt = 10_000).activeMs(5_000))
    }

    @Test fun heartRateStatsIgnoreBadReadings() {
        var hr = HrStats()
        listOf(0.0, 120.0, 140.4, 300.0, 160.0).forEach { hr = hr.add(it) }
        assertEquals(3, hr.count)
        assertEquals(140, hr.average)
        assertEquals(160, hr.maximum)
        assertEquals(160, hr.latest)
        assertNull(HrStats().average)
    }

    @Test fun finishBuildsTheRecord() {
        val w = ActiveWorkout(
            id = "x", typeId = "jogging", typeName = "Jogging", tracksDistance = true,
            clock = WorkoutClock(startedAt = 1_000_000), distanceM = 3_210.0, calories = 250.4,
        ).withHr(HrStats().add(130.0).add(150.0))
        val done = w.finish(1_000_000 + 20 * 60_000L)!!
        assertEquals(1_200, done.durationSec)
        assertEquals(3_210.0, done.distanceM!!, 0.0)
        assertEquals(140, done.avgHr)
        assertEquals(150, done.maxHr)
        assertEquals(250, done.calories)
        assertEquals(1_000_000 + 20 * 60_000L, done.endAt)
    }

    @Test fun shortOrDistanceFreeWorkouts() {
        val gym = ActiveWorkout("g", "gym", "Gym", tracksDistance = false, clock = WorkoutClock(0), distanceM = 900.0)
        assertNull(gym.finish(59_000))
        val done = gym.finish(30 * 60_000L)!!
        assertNull(done.distanceM)
        assertNull(done.avgHr)
        assertNull(done.calories)
    }

    @Test fun formatsForTheWatch() {
        assertEquals("12:34", WearFormat.clock(754))
        assertEquals("1:02:03", WearFormat.clock(3_723))
        assertEquals("0:00", WearFormat.clock(-5))
        assertEquals("12 min", WearFormat.minutes(754))
        assertEquals("1 h 2 min", WearFormat.minutes(3_723))
        assertEquals("5.23 km", WearFormat.distance(5_230.0, miles = false))
        assertEquals("1.00 mi", WearFormat.distance(1_609.344, miles = true))
        assertEquals("5'00\" /km", WearFormat.pace(1_500, 5_000.0, miles = false))
        assertNull(WearFormat.pace(60, 20.0, miles = false))
    }

    @Test fun mapsTypesToExercises() {
        assertEquals(ExerciseKind.Running, exerciseKind("jogging"))
        assertEquals(ExerciseKind.Hiking, exerciseKind("hiking"))
        assertEquals(ExerciseKind.Other, exerciseKind("motorcycle"))
        assertEquals(ExerciseKind.Other, exerciseKind("custom-123"))
    }

    @Test fun workoutPaths() {
        assertEquals("/stryde/workout/abc", WearPaths.workout("abc"))
        assertEquals("abc", WearPaths.workoutId("/stryde/workout/abc"))
        assertNull(WearPaths.workoutId("/stryde/workout/"))
        assertNull(WearPaths.workoutId("/stryde/summary"))
    }
}

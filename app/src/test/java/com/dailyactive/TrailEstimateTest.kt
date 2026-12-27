package com.dailyactive

import com.dailyactive.data.Session
import com.dailyactive.domain.TrailDifficulty
import com.dailyactive.domain.effortMeters
import com.dailyactive.domain.estimateTrail
import com.dailyactive.domain.trailDifficulty
import org.junit.Assert.assertEquals
import org.junit.Test

class TrailEstimateTest {
    private fun hike(km: Double, minutes: Int, gain: Double? = null, at: Long = 0, type: String = "hiking") =
        Session(typeId = type, startAt = at, epochDay = 0, durationSec = minutes * 60, distanceM = km * 1000, elevationGainM = gain)

    @Test fun climbingCountsLikeNaismith() {
        // 600 m of ascent costs about as much as 5 km on the flat.
        assertEquals(10_000.0, effortMeters(5_000.0, 600.0, "hiking"), 1e-6)
        assertEquals(5_000.0, effortMeters(5_000.0, 600.0, "motorcycle"), 1e-6)
        assertEquals(5_000.0, effortMeters(5_000.0, null, "hiking"), 1e-6)
    }

    @Test fun ranksByTypicalHoursAndBumpsSteepTrails() {
        assertEquals(TrailDifficulty.Easy, trailDifficulty(4_000.0, 20.0, "hiking"))
        assertEquals(TrailDifficulty.Moderate, trailDifficulty(10_000.0, 100.0, "hiking"))
        assertEquals(TrailDifficulty.Hard, trailDifficulty(18_000.0, 200.0, "hiking"))
        assertEquals(TrailDifficulty.Strenuous, trailDifficulty(22_000.0, 900.0, "hiking"))
        // Short but steep: 400 m up in 3 km is a 13 % grade.
        assertEquals(TrailDifficulty.Hard, trailDifficulty(3_000.0, 400.0, "hiking"))
        // The same distance is easier on a bike than on foot.
        assertEquals(TrailDifficulty.Easy, trailDifficulty(18_000.0, 100.0, "cycling"))
    }

    @Test fun usesTypicalPaceWithoutHistory() {
        // 10 km at 5 km/h is two hours.
        val estimate = estimateTrail(10_000.0, null, "hiking", emptyList())
        assertEquals(7_200, estimate.seconds)
        assertEquals(0, estimate.personalSessions)
    }

    @Test fun learnsPaceFromRecentLongEnoughSessionsOfTheSameType() {
        val history = listOf(
            hike(6.0, 60, at = 3),              // 6 km/h
            hike(4.0, 40, at = 2),              // 6 km/h
            hike(0.2, 30, at = 5),              // too short to trust
            hike(10.0, 50, at = 4, type = "jogging"),
        )
        val estimate = estimateTrail(9_000.0, null, "hiking", history)
        assertEquals(2, estimate.personalSessions)
        assertEquals(5_400, estimate.seconds)
    }

    @Test fun ignoresImplausiblePaceAndRoundsEstimates() {
        // 10 km in 5 minutes is a typo, not a pace.
        val typo = estimateTrail(10_000.0, null, "hiking", listOf(hike(10.0, 5)))
        assertEquals(0, typo.personalSessions)
        assertEquals(7_200, typo.seconds)
        // 0.5 km at 5 km/h is 6 minutes; a tiny trail is still at least a minute.
        assertEquals(360, estimateTrail(500.0, null, "hiking", emptyList()).seconds)
        assertEquals(60, estimateTrail(10.0, null, "hiking", emptyList()).seconds)
        // 7.3 km is 1 h 27.6 min: rounded to the nearest five minutes.
        assertEquals(5_400, estimateTrail(7_300.0, null, "hiking", emptyList()).seconds)
    }
}

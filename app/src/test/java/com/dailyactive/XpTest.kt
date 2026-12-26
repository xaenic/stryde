package com.dailyactive

import com.dailyactive.data.Session
import com.dailyactive.domain.BuiltInTypes
import com.dailyactive.domain.Tier
import com.dailyactive.domain.activityXp
import com.dailyactive.domain.badgeBonusXp
import com.dailyactive.domain.effortMultiplier
import com.dailyactive.domain.levelFor
import com.dailyactive.domain.sessionXp
import com.dailyactive.domain.xpForLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XpTest {
    private val types = BuiltInTypes.all.associateBy { it.id }
    private fun session(minutes: Int, type: String = "jogging", effort: Int? = null) =
        Session(typeId = type, startAt = 0, epochDay = 0, durationSec = minutes * 60, effort = effort)

    @Test fun unratedSessionEarnsOneXpPerMinute() {
        assertEquals(45, sessionXp(session(45), BuiltInTypes.jogging))
    }

    @Test fun effortScalesXp() {
        assertEquals(0.8, effortMultiplier(1), 1e-9)
        assertEquals(1.0, effortMultiplier(5), 1e-9)
        assertEquals(1.25, effortMultiplier(10), 1e-9)
        assertEquals(50, sessionXp(session(40, effort = 10), BuiltInTypes.jogging))
    }

    @Test fun motorcycleEarnsNothing() {
        assertEquals(0, sessionXp(session(120, "motorcycle"), BuiltInTypes.motorcycle))
        assertEquals(30, activityXp(listOf(session(120, "motorcycle"), session(30)), types))
    }

    @Test fun badgeBonusesAddUp() {
        assertEquals(50 + 100 + 250 + 500, badgeBonusXp(Tier.entries))
    }

    @Test fun levelCurveGrowsEachStep() {
        assertEquals(0, xpForLevel(1))
        assertEquals(100, xpForLevel(2))
        assertEquals(250, xpForLevel(3))
        assertEquals(450, xpForLevel(4))
        for (l in 2..50) assertTrue(xpForLevel(l + 1) - xpForLevel(l) > xpForLevel(l) - xpForLevel(l - 1))
    }

    @Test fun levelForXp() {
        assertEquals(1, levelFor(0).level)
        assertEquals(1, levelFor(99).level)
        assertEquals(2, levelFor(100).level)
        val info = levelFor(300)
        assertEquals(3, info.level)
        assertEquals(50, info.xpIntoLevel)
        assertEquals(200, info.xpForNext)
        assertEquals(150, info.toNext)
        assertEquals(0.25f, info.fraction, 1e-6f)
    }
}

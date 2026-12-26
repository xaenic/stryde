package com.dailyactive.ui.recovery

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.HydrationSettings
import com.dailyactive.data.SleepEntry
import com.dailyactive.data.WaterEntry
import com.dailyactive.domain.LoadSession
import com.dailyactive.domain.Readiness
import com.dailyactive.domain.SleepNight
import com.dailyactive.domain.defaultWaterGoalMl
import com.dailyactive.domain.readiness
import com.dailyactive.domain.sleepNights
import com.dailyactive.domain.waterByDay
import com.dailyactive.domain.waterGoalMl
import com.dailyactive.ui.Overview
import com.dailyactive.ui.appGraph
import java.time.LocalDate
import java.time.ZoneId

/** Water for the card and the screen, derived once from the entries, the settings and today's activity. */
class HydrationData(
    val entries: List<WaterEntry>,
    val settings: HydrationSettings,
    val weightKg: Double?,
    val overview: Overview,
) {
    val today: LocalDate = overview.today
    val byDay: Map<Long, Int> = waterByDay(entries.map { it.epochDay to it.ml })
    val todayMl: Int = byDay[today.toEpochDay()] ?: 0
    val todayEntries: List<WaterEntry> = entries.filter { it.epochDay == today.toEpochDay() }.sortedByDescending { it.at }
    val suggestedMl: Int = defaultWaterGoalMl(weightKg)
    val usesWeight: Boolean = weightKg != null && settings.goalOverrideMl <= 0
    fun goalOn(day: LocalDate): Int = waterGoalMl(weightKg, settings.goalOverrideMl, day in overview.activeDays, settings.activeExtraMl)
    val goalMl: Int = goalOn(today)
    val activeBonus: Boolean = overview.todayActive && settings.activeExtraMl > 0
}

/** Null until both the water log and the overview have loaded. */
@Composable
fun rememberHydration(overview: Overview): HydrationData? {
    val graph = appGraph()
    val entries by graph.hydration.all.collectAsStateWithLifecycle(null)
    val settings by graph.hydration.settings.collectAsStateWithLifecycle(null)
    val weights by graph.weights.all.collectAsStateWithLifecycle(null)
    val e = entries ?: return null
    val s = settings ?: return null
    val w = weights ?: return null
    if (!overview.loaded) return null
    return remember(e, s, w, overview) { HydrationData(e, s, w.maxByOrNull { it.at }?.kg, overview) }
}

class SleepData(val entries: List<SleepEntry>, today: LocalDate) {
    val nights: List<SleepNight> = sleepNights(entries.map { it.span() }, ZoneId.systemDefault())
    val lastNight: SleepNight? = nights.firstOrNull { it.wakeDay == today }
}

@Composable
fun rememberSleep(today: LocalDate): SleepData? {
    val graph = appGraph()
    val entries by graph.sleep.all.collectAsStateWithLifecycle(null)
    val e = entries ?: return null
    return remember(e, today) { SleepData(e, today) }
}

/** Countable sessions (motorcycle rides and other non-active types left out) as the load model sees them. */
fun Overview.loadSessions(): List<LoadSession> = sessions.mapNotNull { item ->
    val s = item.session
    if (typesById[s.typeId]?.countsAsActive == false) null
    else LoadSession(s.epochDay, s.durationSec / 60, s.effort, s.mood)
}

@Composable
fun rememberReadiness(overview: Overview, sleep: SleepData?): Readiness? {
    if (!overview.loaded || sleep == null) return null
    return remember(overview, sleep) {
        readiness(
            overview.loadSessions(), overview.today, sleep.lastNight,
            overview.freezes.streak, overview.todayActive, overview.settings.activeDayMinutes,
        )
    }
}

package com.dailyactive.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dailyactive.AppGraph
import com.dailyactive.DailyActiveApp
import com.dailyactive.data.ActivityType
import com.dailyactive.data.AppSettings
import com.dailyactive.data.SessionWithPhotos
import com.dailyactive.domain.FreezeStreak
import com.dailyactive.domain.WeekProgress
import com.dailyactive.domain.activeDays
import com.dailyactive.domain.activeMinutesByDay
import com.dailyactive.domain.bestStreak
import com.dailyactive.domain.currentStreak
import com.dailyactive.domain.currentStreakWithFreezes
import com.dailyactive.domain.weekProgress
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate

/** The process-wide dependency container, from any composable. */
@Composable
fun appGraph(): AppGraph = (LocalContext.current.applicationContext as DailyActiveApp).graph

/** A ViewModel built from the [AppGraph], without a DI framework. */
@Composable
inline fun <reified VM : ViewModel> graphViewModel(key: String? = null, crossinline create: (AppGraph) -> VM): VM {
    val graph = appGraph()
    return viewModel(key = key) { create(graph) }
}

/** Everything the main tabs derive from sessions, types and settings, computed once. */
data class Overview(
    val loaded: Boolean = false,
    val settings: AppSettings = AppSettings(),
    val types: List<ActivityType> = emptyList(),
    val sessions: List<SessionWithPhotos> = emptyList(),
    val minutesByDay: Map<LocalDate, Int> = emptyMap(),
    val activeDays: Set<LocalDate> = emptySet(),
    val streak: Int = 0,
    val bestStreak: Int = 0,
    val week: WeekProgress = WeekProgress(0, 4, 0, 150),
    val today: LocalDate = LocalDate.now(),
    /** The streak with freezes applied (domain/Freezes.kt): bridged days, banked freezes. */
    val freezes: FreezeStreak = FreezeStreak(),
) {
    val typesById: Map<String, ActivityType> by lazy { types.associateBy { it.id } }
    val enabledTypes: List<ActivityType> get() = types.filter { it.enabled }
    val todayActive: Boolean get() = today in activeDays

    /** Sessions in [year]. */
    fun inYear(year: Int) = sessions.filter { LocalDate.ofEpochDay(it.session.epochDay).year == year }
}

class OverviewViewModel(graph: AppGraph) : ViewModel() {
    val state: StateFlow<Overview> = combine(graph.sessions.all, graph.types.all, graph.settings.settings) { sessions, types, settings ->
        val today = LocalDate.now()
        val byId = types.associateBy { it.id }
        val minutes = activeMinutesByDay(sessions.map { it.session }, byId)
        val active = activeDays(minutes, settings.activeDayMinutes)
        Overview(
            loaded = true,
            settings = settings,
            types = types,
            sessions = sessions,
            minutesByDay = minutes,
            activeDays = active,
            streak = currentStreak(active, today),
            bestStreak = bestStreak(active),
            week = weekProgress(minutes, settings.activeDayMinutes, today, settings.weeklyGoalDays, settings.weeklyGoalMinutes),
            today = today,
            freezes = currentStreakWithFreezes(active, today),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Overview())
}

/** One [OverviewViewModel] scoped to the activity, so every tab and screen shares the same instance. */
@Composable
fun overviewViewModel(): OverviewViewModel {
    val graph = appGraph()
    val owner = LocalActivity.current as ComponentActivity
    return viewModel(viewModelStoreOwner = owner) { OverviewViewModel(graph) }
}

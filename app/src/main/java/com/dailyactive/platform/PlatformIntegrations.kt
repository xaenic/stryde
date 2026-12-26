package com.dailyactive.platform

import androidx.work.ExistingWorkPolicy
import com.dailyactive.DailyActiveApp
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

fun installPlatformIntegrations(app: DailyActiveApp) {
    val graph = app.graph
    graph.sessions.onSessionsChanged = { refreshPlatform(app) }
    Reminders.createChannels(app)

    graph.scope.launch {
        combine(graph.types.all, graph.settings.settings.map {
            Triple(it.activeDayMinutes, it.weeklyGoalDays, it.weeklyGoalMinutes)
        }.distinctUntilChanged()) { _, _ -> Unit }.collect { refreshPlatform(app) }
    }

    for (kind in ReminderKind.entries) {
        graph.scope.launch {
            var initial = true
            graph.settings.settings.map(kind::minute).distinctUntilChanged().collect { minute ->
                Reminders.schedule(app, kind, minute, if (initial) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE)
                initial = false
            }
        }
    }
}

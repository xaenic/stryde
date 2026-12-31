package com.dailyactive.platform

import androidx.work.ExistingWorkPolicy
import com.dailyactive.DailyActiveApp
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

fun installPlatformIntegrations(app: DailyActiveApp) {
    val graph = app.graph
    graph.sessions.onSessionsChanged = {
        refreshPlatform(app)
        // A new session can move the learned time, so smart timing is worked out again.
        graph.scope.launch {
            val settings = graph.settings.settings.first()
            if (settings.smartDailyReminder) {
                Reminders.schedule(app, ReminderKind.Daily, ReminderKind.Daily.minute(settings), ExistingWorkPolicy.REPLACE)
            }
        }
    }
    Reminders.createChannels(app)

    graph.scope.launch {
        combine(graph.types.all, graph.settings.settings.map {
            Triple(it.activeDayMinutes, it.weeklyGoalDays, it.weeklyGoalMinutes)
        }.distinctUntilChanged()) { _, _ -> Unit }.collect { refreshPlatform(app) }
    }

    for (kind in ReminderKind.entries) {
        graph.scope.launch {
            var initial = true
            // Smart timing changes when the reminder fires, not its minute, so it reschedules too.
            graph.settings.settings.map { kind.minute(it) to (kind == ReminderKind.Daily && it.smartDailyReminder) }
                .distinctUntilChanged().collect { (minute, _) ->
                Reminders.schedule(app, kind, minute, if (initial) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE)
                initial = false
            }
        }
    }
}

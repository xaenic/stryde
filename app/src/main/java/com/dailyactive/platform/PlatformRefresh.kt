package com.dailyactive.platform

import android.content.Context
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.glance.appwidget.updateAll
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dailyactive.DailyActiveApp
import com.dailyactive.R
import com.dailyactive.domain.shortcutTypes
import kotlinx.coroutines.flow.first

fun refreshPlatform(context: Context) {
    WorkManager.getInstance(context).enqueueUniqueWork(
        "refresh-widget-shortcuts",
        ExistingWorkPolicy.REPLACE,
        OneTimeWorkRequestBuilder<PlatformRefreshWorker>().build(),
    )
}

class PlatformRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val context = applicationContext
        val graph = (context as DailyActiveApp).graph
        DailyActiveWidget().updateAll(context)

        val types = graph.types.all.first()
        val sessions = graph.sessions.all.first().map { it.session }
        val slots = (ShortcutManagerCompat.getMaxShortcutCountPerActivity(context) - 1).coerceIn(0, 3)
        val shortcuts = shortcutTypes(types, sessions, slots).mapIndexed { rank, type ->
            ShortcutInfoCompat.Builder(context, "log-${type.id}")
                .setIcon(IconCompat.createWithResource(context, R.drawable.ic_log_activity))
                .setShortLabel("Log ${type.name}")
                .setRank(rank)
                .setIntent(logIntent(context, type.id))
                .build()
        }
        val published = ShortcutManagerCompat.getDynamicShortcuts(context).sortedBy { it.rank }
        val unchanged = published.map { it.id to it.shortLabel } == shortcuts.map { it.id to it.shortLabel }
        return if (unchanged || ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)) Result.success() else Result.retry()
    }
}

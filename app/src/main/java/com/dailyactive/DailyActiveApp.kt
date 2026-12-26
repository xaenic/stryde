package com.dailyactive

import android.app.Application
import com.dailyactive.data.ActivityTypeRepository
import com.dailyactive.data.AppDatabase
import com.dailyactive.data.PhotoStore
import com.dailyactive.data.SessionRepository
import com.dailyactive.data.SettingsRepository
import com.dailyactive.platform.installPlatformIntegrations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Hand-written dependency container: one instance per process, reached through [DailyActiveApp.graph]. */
class AppGraph(app: Application) {
    val scope = CoroutineScope(SupervisorJob())
    val db = AppDatabase.build(app)
    val photos = PhotoStore(app)
    val types = ActivityTypeRepository(db)
    val sessions = SessionRepository(db, photos)
    val settings = SettingsRepository(app)
}

class DailyActiveApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        installPlatformIntegrations(this)
        graph.scope.launch { graph.types.ensureBuiltIns() }
    }
}

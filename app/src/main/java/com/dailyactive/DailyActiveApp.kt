package com.dailyactive

import android.app.Application
import com.dailyactive.data.ActivityTypeRepository
import com.dailyactive.data.AppDatabase
import com.dailyactive.data.Gamification
import com.dailyactive.data.PhotoStore
import com.dailyactive.data.SessionRepository
import com.dailyactive.data.SettingsRepository
import com.dailyactive.data.TemplateRepository
import com.dailyactive.data.TimerRepository
import com.dailyactive.data.WeightRepository
import com.dailyactive.platform.installPlatformIntegrations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Hand-written dependency container: one instance per process, reached through [DailyActiveApp.graph]. */
class AppGraph(app: Application) {
    /** App-wide background work. A failure in one job (widget refresh, badges…) is logged, never fatal. */
    val scope = CoroutineScope(
        SupervisorJob() + kotlinx.coroutines.CoroutineExceptionHandler { _, e -> android.util.Log.e("DailyActive", "Background job failed", e) },
    )
    val db = AppDatabase.build(app)
    val photos = PhotoStore(app)
    val types = ActivityTypeRepository(db, { id -> com.dailyactive.ui.i18n.builtInTypeName(app, id) }, com.dailyactive.platform.AppLanguage.changes)
    val sessions = SessionRepository(db, photos)
    val settings = SettingsRepository(app)
    val templates = TemplateRepository(db)
    val timer = TimerRepository(app)
    val gamification = Gamification(db, sessions, types, settings, scope)
    val weights = WeightRepository(db)
    val garage = com.dailyactive.data.GarageRepository(db)
    val cloud = com.dailyactive.cloud.CloudService(app, this)
    val zepp = com.dailyactive.zepp.ZeppBridge(app, this)
    val health by lazy { com.dailyactive.health.HealthSync(app, db, sessions, types) }
    val wear = com.dailyactive.wear.WearSync(app, this)
    val hydration = com.dailyactive.data.HydrationRepository(app, db)
    val sleep = com.dailyactive.data.SleepRepository(db)
    val records by lazy { com.dailyactive.records.PersonalRecordsStore(db, sessions, types, settings, gamification) }
    val segments = com.dailyactive.data.SegmentRepository(app, db, scope)
    val pins = com.dailyactive.data.PinRepository(db)
}

class DailyActiveApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(com.dailyactive.platform.AppLanguage.wrap(base))
        com.dailyactive.ui.i18n.AppStrings.install(this)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        com.dailyactive.platform.AppLanguage.notifyChanged()
    }

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        installPlatformIntegrations(this)
        com.dailyactive.platform.WaterReminders.install(this)
        graph.cloud.start()
        com.dailyactive.health.installHealthSync(this)
        graph.scope.launch { graph.types.ensureBuiltIns() }
        graph.zepp.install()
        com.dailyactive.garage.installGarage(this)
        graph.wear.install()
        com.dailyactive.platform.background.installBackground(this)
        graph.segments.install()
    }
}

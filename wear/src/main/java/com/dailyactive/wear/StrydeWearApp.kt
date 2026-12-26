package com.dailyactive.wear

import android.app.Application
import android.content.ComponentName
import android.util.Log
import androidx.wear.tiles.TileService
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceUpdateRequester
import com.dailyactive.wear.complication.StreakComplicationService
import com.dailyactive.wear.complication.TodayComplicationService
import com.dailyactive.wear.data.PhoneLink
import com.dailyactive.wear.data.WearStore
import com.dailyactive.wear.data.WearWorkout
import com.dailyactive.wear.tile.StrydeTileService
import com.dailyactive.wear.workout.WorkoutEngine
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class StrydeWearApp : Application() {
    val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, e -> Log.e("StrydeWear", "Background job failed", e) },
    )
    lateinit var store: WearStore
        private set
    lateinit var phone: PhoneLink
        private set
    val workouts: WorkoutEngine by lazy { WorkoutEngine(this, store, scope) }

    override fun onCreate() {
        super.onCreate()
        store = WearStore(this)
        phone = PhoneLink(this)
    }

    /** Pulls the phone's summary (for a fresh install) and asks for a newer one. */
    fun sync() {
        scope.launch {
            phone.pullSummary()?.let {
                store.saveSummary(it)
                refreshSurfaces()
            }
            phone.requestRefresh()
        }
    }

    /** Saves locally at once (the ring counts it) and queues it for the phone. */
    fun save(workout: WearWorkout) {
        store.addPending(workout)
        refreshSurfaces()
        scope.launch { phone.sendWorkout(workout) }
    }

    /** The tile and complications read the store; tell the system they're out of date. */
    fun refreshSurfaces() {
        quietly("Tile update") { TileService.getUpdater(this).requestUpdate(StrydeTileService::class.java) }
        for (service in listOf(StreakComplicationService::class.java, TodayComplicationService::class.java)) {
            quietly("Complication update") { ComplicationDataSourceUpdateRequester.create(this, ComponentName(this, service)).requestUpdateAll() }
        }
    }
}

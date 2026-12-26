package com.dailyactive.wear

import com.dailyactive.DailyActiveApp
import com.dailyactive.domain.WearProtocol
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.runBlocking

/**
 * Woken by Play services when the watch sends a workout or asks for a refresh. Only ever bound on
 * phones with Play services, so phones without it never run this.
 */
class WearListenerService : WearableListenerService() {
    private val sync get() = (application as DailyActiveApp).graph.wear

    override fun onDataChanged(events: DataEventBuffer) {
        // Copy out first: the buffer is released when this method returns.
        val workouts = events
            .filter { it.type == DataEvent.TYPE_CHANGED && WearProtocol.isWorkoutPath(it.dataItem.uri.path) }
            .map { it.dataItem.uri to DataMapItem.fromDataItem(it.dataItem).dataMap.getString(WearProtocol.KEY_JSON) }
        if (workouts.isEmpty()) return
        // Listener callbacks run on a background thread, so blocking keeps the service alive until saved.
        runBlocking {
            workouts.forEach { (uri, json) -> sync.importWorkout(uri, json) }
            sync.publish()
        }
    }

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path == WearProtocol.REFRESH_PATH) runBlocking { sync.publish() }
    }
}

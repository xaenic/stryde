package com.dailyactive.wear.data

import com.dailyactive.wear.StrydeWearApp
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService

/** Receives the phone's summary, and the deletions that confirm a workout was saved there. */
class PhoneListenerService : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        val app = application as StrydeWearApp
        var changed = false
        events.forEach { event ->
            val path = event.dataItem.uri.path
            when {
                path == WearPaths.SUMMARY && event.type == DataEvent.TYPE_CHANGED -> {
                    DataMapItem.fromDataItem(event.dataItem).dataMap.getString(WearPaths.KEY_JSON)?.let {
                        app.store.saveSummary(it)
                        changed = true
                    }
                }
                event.type == DataEvent.TYPE_DELETED -> WearPaths.workoutId(path)?.let {
                    app.store.removePending(it)
                    changed = true
                }
            }
        }
        if (changed) app.refreshSurfaces()
    }
}

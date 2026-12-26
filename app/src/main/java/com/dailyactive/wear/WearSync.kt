package com.dailyactive.wear

import android.content.Context
import android.net.Uri
import android.util.Log
import com.dailyactive.AppGraph
import com.dailyactive.domain.WearProtocol
import com.dailyactive.domain.WearWorkout
import com.dailyactive.domain.ZeppBridgeProtocol
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.time.Instant
import java.time.ZoneId

/**
 * The phone's half of the Wear OS sync: publishes the streak, today and week (and the enabled
 * types) as a DataItem whenever they change, and saves workouts the watch sends as Sessions.
 *
 * Everything is a no-op without Google Play services (Huawei phones, de-Googled ROMs, Robolectric)
 * and quietly gives up when no watch is paired: the Data Layer is never required.
 */
class WearSync(private val context: Context, private val graph: AppGraph) {
    private val importLock = Mutex()

    val available: Boolean by lazy {
        try {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
        } catch (e: Throwable) {
            false
        }
    }

    /** Called once from DailyActiveApp.onCreate. */
    @OptIn(FlowPreview::class)
    fun install() {
        if (!available) return
        graph.scope.launch {
            combine(graph.sessions.all, graph.types.all, graph.settings.settings) { _, _, _ -> }
                .debounce(1_500)
                .collect { publish() }
        }
    }

    /** Sends the current summary to every connected watch. Skipped when none is connected. */
    suspend fun publish() {
        if (!available) return
        try {
            if (Wearable.getNodeClient(context).connectedNodes.await().isEmpty()) return
            val summary = ZeppBridgeProtocol.summary(
                sessions = graph.sessions.all.first().map { it.session },
                types = graph.types.all.first(),
                settings = graph.settings.settings.first(),
                now = Instant.now(),
                zone = ZoneId.systemDefault(),
            )
            val request = PutDataMapRequest.create(WearProtocol.SUMMARY_PATH).apply {
                dataMap.putString(WearProtocol.KEY_JSON, ZeppBridgeProtocol.encode(summary))
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(context).putDataItem(request).await()
        } catch (e: Exception) {
            // ApiException when the Wearable API is missing (no Wear OS app on the phone): nothing to sync to.
            Log.i(TAG, "Wear summary not sent: ${e.message}")
        }
    }

    /**
     * Saves a watch workout and deletes its DataItem, which tells the watch it's safe. Unreadable
     * records are deleted too, so one bad item can't be redelivered forever.
     */
    suspend fun importWorkout(uri: Uri, json: String?) {
        importLock.withLock {
            val workout = WearProtocol.parseWorkout(json)
            if (workout != null) save(workout)
            try {
                Wearable.getDataClient(context).deleteDataItems(uri).await()
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't acknowledge ${uri.path}", e)
            }
        }
    }

    private suspend fun save(w: WearWorkout) {
        val types = graph.types.all.first()
        val known = types.map { it.id }.toSet()
        val fallback = if ("walking" in known) "walking" else types.firstOrNull { it.countsAsActive }?.id ?: "walking"
        val session = WearProtocol.toSession(w, known, fallback)
        val day = Instant.ofEpochMilli(w.startAt).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        val existing = graph.sessions.range(day - 1, day + 1).first().map { it.session }
        if (!WearProtocol.isDuplicate(session, existing)) graph.sessions.save(session, emptyList())
    }

    private companion object { const val TAG = "Stryde" }
}

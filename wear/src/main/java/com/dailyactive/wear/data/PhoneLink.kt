package com.dailyactive.wear.data

import android.content.Context
import android.util.Log
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await

/**
 * The watch's half of the Data Layer. Every call swallows failures: the watch must keep working
 * with no phone in reach (the Data Layer queues DataItems and delivers them on reconnect).
 */
class PhoneLink(private val context: Context) {

    /** Queues [workout] for the phone. Delivered whenever the phone is next connected. */
    suspend fun sendWorkout(workout: WearWorkout): Boolean = try {
        val request = PutDataMapRequest.create(WearPaths.workout(workout.id)).apply {
            dataMap.putString(WearPaths.KEY_JSON, WearCodec.encode(workout))
        }.asPutDataRequest().setUrgent()
        Wearable.getDataClient(context).putDataItem(request).await()
        true
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't queue workout ${workout.id}", e)
        false
    }

    /** Asks the phone for a fresh summary. Returns false when no phone with Stryde is reachable. */
    suspend fun requestRefresh(): Boolean = try {
        val nodes = Wearable.getCapabilityClient(context)
            .getCapability(WearPaths.PHONE_CAPABILITY, CapabilityClient.FILTER_REACHABLE).await().nodes
        nodes.forEach { Wearable.getMessageClient(context).sendMessage(it.id, WearPaths.REFRESH, ByteArray(0)).await() }
        nodes.isNotEmpty()
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't reach the phone", e)
        false
    }

    /** Reads the current summary DataItem, for a fresh install that missed the change event. */
    suspend fun pullSummary(): String? = try {
        val items = Wearable.getDataClient(context).dataItems.await()
        try {
            items.firstOrNull { it.uri.path == WearPaths.SUMMARY }?.let {
                com.google.android.gms.wearable.DataMapItem.fromDataItem(it).dataMap.getString(WearPaths.KEY_JSON)
            }
        } finally {
            items.release()
        }
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't read the summary", e)
        null
    }

    private companion object { const val TAG = "StrydeWear" }
}

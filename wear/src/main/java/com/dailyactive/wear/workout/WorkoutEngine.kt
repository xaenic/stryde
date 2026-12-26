package com.dailyactive.wear.workout

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.concurrent.futures.await
import androidx.core.content.ContextCompat
import androidx.health.services.client.ExerciseClient
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.data.LocationAvailability
import com.dailyactive.wear.data.WatchType
import com.dailyactive.wear.quietly
import com.dailyactive.wear.data.WearStore
import com.dailyactive.wear.data.WearWorkout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/** Heart rate needs the new per-type permission on Wear OS 6 (API 36), body sensors before. */
val heartRatePermission: String =
    if (Build.VERSION.SDK_INT >= 36) "android.permission.health.READ_HEART_RATE" else Manifest.permission.BODY_SENSORS

fun Context.granted(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/**
 * Runs one workout at a time. Health Services records heart rate, distance and calories when the
 * watch has the sensors and the permissions were granted; otherwise it's a plain timer, which
 * still saves the minutes. One per process, owned by StrydeWearApp.
 */
class WorkoutEngine(
    private val context: Context,
    private val store: WearStore,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(store.active?.let { LiveWorkout(it) })
    val state: StateFlow<LiveWorkout?> = _state.asStateFlow()

    private val client: ExerciseClient? by lazy {
        runCatching { HealthServices.getClient(context).exerciseClient }.getOrNull()
    }

    private val callback = object : ExerciseUpdateCallback {
        override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
            val live = _state.value ?: return
            val metrics = update.latestMetrics
            var hr = live.workout.hr
            metrics.getData(DataType.HEART_RATE_BPM).forEach { hr = hr.add(it.value) }
            val distance = metrics.getData(DataType.DISTANCE_TOTAL)?.total
            val calories = metrics.getData(DataType.CALORIES_TOTAL)?.total
            val workout = live.workout.withHr(hr).copy(
                distanceM = distance ?: live.workout.distanceM,
                calories = calories ?: live.workout.calories,
            )
            publish(live.copy(workout = workout, heartRate = hr.latest ?: live.heartRate))
        }

        override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit
        override fun onRegistered() = Unit
        override fun onRegistrationFailed(throwable: Throwable) {
            Log.w(TAG, "Health Services callback failed", throwable)
        }

        override fun onAvailabilityChanged(dataType: DataType<*, *>, availability: Availability) {
            val live = _state.value ?: return
            if (availability !is LocationAvailability) return
            val gps = when (availability) {
                LocationAvailability.ACQUIRED_TETHERED, LocationAvailability.ACQUIRED_UNTETHERED -> GpsState.Ready
                LocationAvailability.ACQUIRING -> GpsState.Searching
                else -> GpsState.Lost
            }
            _state.value = live.copy(gps = gps)
        }
    }

    init {
        // The process was restarted mid-workout: Health Services kept recording, listen again.
        val restored = _state.value
        if (restored != null) {
            if (restored.workout.usesHealthServices) {
                quietly("Health Services listen") { client?.setUpdateCallback(callback) }
            }
            WorkoutService.start(context, restored.workout)
        }
    }

    fun start(type: WatchType) {
        if (_state.value != null) return
        val workout = ActiveWorkout(
            id = UUID.randomUUID().toString(),
            typeId = type.id,
            typeName = type.name,
            tracksDistance = type.tracksDistance,
            clock = WorkoutClock(System.currentTimeMillis()),
        )
        publish(LiveWorkout(workout))
        WorkoutService.start(context, workout)
        scope.launch {
            val gps = startHealthServices(type) ?: return@launch
            val live = _state.value ?: return@launch
            publish(live.copy(workout = live.workout.copy(usesHealthServices = true), gps = if (gps) GpsState.Searching else GpsState.Off))
            WorkoutService.start(context, live.workout)
        }
    }

    fun pause() = update { it.copy(clock = it.clock.pause(System.currentTimeMillis())) }.also {
        if (it?.usesHealthServices == true) scope.launch { quietly("Pause") { client?.pauseExerciseAsync()?.await() } }
    }

    fun resume() = update { it.copy(clock = it.clock.resume(System.currentTimeMillis())) }.also {
        if (it?.usesHealthServices == true) scope.launch { quietly("Resume") { client?.resumeExerciseAsync()?.await() } }
    }

    /** Ends the workout. Returns what to save, or null when it was under a minute. */
    fun finish(): WearWorkout? {
        val live = _state.value ?: return null
        val result = live.workout.finish(System.currentTimeMillis())
        if (live.workout.usesHealthServices) {
            scope.launch {
                quietly("End exercise") { client?.endExerciseAsync()?.await() }
                quietly("Clear callback") { client?.clearUpdateCallbackAsync(callback)?.await() }
            }
        }
        store.active = null
        _state.value = null
        WorkoutService.stop(context)
        return result
    }

    private fun update(change: (ActiveWorkout) -> ActiveWorkout): ActiveWorkout? {
        val live = _state.value ?: return null
        val next = change(live.workout)
        publish(live.copy(workout = next))
        return next
    }

    private fun publish(live: LiveWorkout) {
        if (_state.value?.workout != live.workout) store.active = live.workout
        _state.value = live
    }

    /** Null when Health Services can't record this workout (missing, unsupported or no permission). */
    private suspend fun startHealthServices(type: WatchType): Boolean? {
        val client = client ?: return null
        return try {
            val capabilities = client.getCapabilitiesAsync().await()
            val exerciseType = exerciseType(exerciseKind(type.id))
            if (exerciseType !in capabilities.supportedExerciseTypes) return null
            val supported = capabilities.getExerciseTypeCapabilities(exerciseType).supportedDataTypes
            val hr = context.granted(heartRatePermission)
            val motion = context.granted(Manifest.permission.ACTIVITY_RECOGNITION)
            val location = context.granted(Manifest.permission.ACCESS_FINE_LOCATION)
            val wanted = buildSet<DataType<*, *>> {
                if (hr) add(DataType.HEART_RATE_BPM)
                if (type.tracksDistance && (motion || location)) add(DataType.DISTANCE_TOTAL)
                if (hr || motion) add(DataType.CALORIES_TOTAL)
            }.filter { it in supported }.toSet()
            val gps = type.tracksDistance && location && DataType.LOCATION in supported
            if (wanted.isEmpty() && !gps) return null
            val config = ExerciseConfig.builder(exerciseType)
                .setDataTypes(wanted)
                .setIsGpsEnabled(gps)
                .setIsAutoPauseAndResumeEnabled(false)
                .build()
            client.setUpdateCallback(callback)
            client.startExerciseAsync(config).await()
            gps
        } catch (e: Exception) {
            Log.w(TAG, "Health Services unavailable, recording time only", e)
            null
        }
    }

    private fun exerciseType(kind: ExerciseKind): ExerciseType = when (kind) {
        ExerciseKind.Hiking -> ExerciseType.HIKING
        ExerciseKind.Running -> ExerciseType.RUNNING
        ExerciseKind.Walking -> ExerciseType.WALKING
        ExerciseKind.Biking -> ExerciseType.BIKING
        ExerciseKind.Strength -> ExerciseType.STRENGTH_TRAINING
        ExerciseKind.Swimming -> ExerciseType.SWIMMING_POOL
        ExerciseKind.Other -> ExerciseType.WORKOUT
    }

    private companion object { const val TAG = "StrydeWear" }
}

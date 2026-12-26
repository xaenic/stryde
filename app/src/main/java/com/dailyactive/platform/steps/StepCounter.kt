package com.dailyactive.platform.steps

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dailyactive.domain.StepDay
import com.dailyactive.domain.advanceSteps
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/*
 * Today's steps from Sensor.TYPE_STEP_COUNTER (steps since boot). The day's baseline lives in its
 * own small DataStore; domain/Steps.kt turns readings into today's count, and a daily job reads the
 * counter just after midnight so the count resets close to the day boundary.
 */

private val Context.stepStore by preferencesDataStore("steps")

class StepsStore(private val context: Context) {
    private object K {
        val day = longPreferencesKey("day")
        val base = longPreferencesKey("base")
        val last = longPreferencesKey("last")
        val carried = longPreferencesKey("carried")
    }

    private fun Preferences.toDay(): StepDay? {
        val day = this[K.day] ?: return null
        return StepDay(day, this[K.base] ?: 0, this[K.last] ?: 0, this[K.carried] ?: 0)
    }

    val day: Flow<StepDay?> = context.stepStore.data.map { it.toDay() }

    suspend fun record(raw: Long, today: LocalDate = LocalDate.now()): StepDay {
        var result: StepDay? = null
        context.stepStore.edit { p ->
            val next = advanceSteps(p.toDay(), raw, today.toEpochDay())
            p[K.day] = next.epochDay
            p[K.base] = next.base
            p[K.last] = next.last
            p[K.carried] = next.carried
            result = next
        }
        return result!!
    }
}

fun hasStepSensor(context: Context): Boolean =
    (context.getSystemService(Context.SENSOR_SERVICE) as SensorManager).getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

/** Below Android 10 the step counter needs no runtime permission. */
fun hasStepPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

/** The permission to request, or null when none is needed. */
val stepPermission: String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Manifest.permission.ACTIVITY_RECOGNITION else null

/** One counter reading: the sensor reports its current value right after registering. */
suspend fun readStepCounter(context: Context, timeoutMs: Long = 10_000): Long? {
    val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    val sensor = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return null
    return withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { cont ->
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    manager.unregisterListener(this)
                    if (cont.isActive) cont.resume(event.values[0].toLong())
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
            cont.invokeOnCancellation { manager.unregisterListener(listener) }
        }
    }
}

/** Reads the counter once a day just after midnight, so the new day's baseline is taken on time. */
class StepsMidnightWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!hasStepSensor(applicationContext) || !hasStepPermission(applicationContext)) return Result.success()
        val raw = readStepCounter(applicationContext) ?: return Result.success()
        StepsStore(applicationContext).record(raw)
        return Result.success()
    }
}

/** Idempotent: keeps an already scheduled job. */
fun scheduleStepsMidnight(context: Context) {
    val now = LocalDateTime.now()
    val firstRun = now.toLocalDate().plusDays(1).atStartOfDay().plusMinutes(2)
    val request = PeriodicWorkRequestBuilder<StepsMidnightWorker>(1, TimeUnit.DAYS)
        .setInitialDelay(Duration.between(now, firstRun).toMillis(), TimeUnit.MILLISECONDS)
        .build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork("steps-midnight", ExistingPeriodicWorkPolicy.KEEP, request)
}

sealed interface StepsState {
    /** No step counter on this device. */
    data object Unsupported : StepsState
    data object NeedsPermission : StepsState
    data class Counting(val steps: Int) : StepsState
}

/**
 * Today's steps, live while the screen is started. [loaded] turns true once the stored count is
 * known; [refreshPermission] re-checks after a permission request.
 */
class StepsHandle(val state: StepsState, val loaded: Boolean, val refreshPermission: () -> Unit)

private class Stored(val day: StepDay?)

@Composable
fun rememberSteps(): StepsHandle {
    val context = LocalContext.current
    val store = remember(context) { StepsStore(context.applicationContext) }
    val supported = remember(context) { hasStepSensor(context) }
    var granted by remember { mutableStateOf(hasStepPermission(context)) }
    val scope = rememberCoroutineScope()
    val storedFlow = remember(store) { store.day.map { Stored(it) } }
    val stored by storedFlow.collectAsStateWithLifecycle(null)

    LifecycleResumeEffect(context) {
        granted = hasStepPermission(context)
        onPauseOrDispose { }
    }

    LifecycleStartEffect(supported, granted) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val raw = event.values[0].toLong()
                scope.launch { store.record(raw) }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        if (supported && granted && sensor != null) {
            manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
            scheduleStepsMidnight(context.applicationContext)
        }
        onStopOrDispose { manager.unregisterListener(listener) }
    }

    val today = LocalDate.now().toEpochDay()
    val state = when {
        !supported -> StepsState.Unsupported
        !granted -> StepsState.NeedsPermission
        else -> StepsState.Counting(stored?.day?.takeIf { it.epochDay == today }?.steps ?: 0)
    }
    return StepsHandle(state, loaded = stored != null) { granted = hasStepPermission(context) }
}

package com.dailyactive.wear

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.wear.ambient.AmbientLifecycleObserver
import com.dailyactive.wear.ui.LocalSpeed
import com.dailyactive.wear.ui.StrydeWearTheme
import com.dailyactive.wear.ui.WearNav
import com.dailyactive.wear.ui.systemSpeed
import com.dailyactive.wear.workout.heartRatePermission

class MainActivity : ComponentActivity() {
    private val ambient = mutableStateOf(false)
    private val ambientTick = mutableIntStateOf(0)
    /** Bumped when the tile's Start button reopens a running activity. */
    private val startRequests = mutableIntStateOf(0)

    private val ambientCallback = object : AmbientLifecycleObserver.AmbientLifecycleCallback {
        override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) { ambient.value = true }
        override fun onExitAmbient() { ambient.value = false }
        override fun onUpdateAmbient() { ambientTick.intValue++ }
    }

    private var afterPermissions: (() -> Unit)? = null
    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // Whatever was granted, the workout starts: without sensors it records time only.
        afterPermissions?.invoke()
        afterPermissions = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Ambient support comes from the watch's system library; without it (an emulator image
        // missing it, or a JVM test) the app simply has no ambient mode.
        runCatching { lifecycle.addObserver(AmbientLifecycleObserver(this, ambientCallback)) }
            .onFailure { android.util.Log.w("StrydeWear", "No ambient support", it) }
        val app = application as StrydeWearApp
        if (intent.getBooleanExtra(EXTRA_START, false)) startRequests.intValue++
        setContent {
            CompositionLocalProvider(LocalSpeed provides systemSpeed()) {
                StrydeWearTheme {
                    WearNav(
                        app = app,
                        ambient = ambient.value,
                        ambientTick = ambientTick.intValue,
                        startRequests = startRequests.intValue,
                        withPermissions = ::withPermissions,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_START, false)) startRequests.intValue++
    }

    override fun onResume() {
        super.onResume()
        (application as StrydeWearApp).sync()
    }

    /** Asks for what a workout can use (heart rate, motion, GPS for distance types), then runs [then]. */
    private fun withPermissions(tracksDistance: Boolean, then: () -> Unit) {
        val wanted = buildList {
            add(heartRatePermission)
            add(Manifest.permission.ACTIVITY_RECOGNITION)
            if (tracksDistance) add(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (wanted.isEmpty()) return then()
        afterPermissions = then
        runCatching { permissions.launch(wanted.toTypedArray()) }.onFailure { afterPermissions = null; then() }
    }

    companion object {
        const val EXTRA_START = "start"
    }
}

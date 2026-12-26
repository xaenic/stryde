package com.dailyactive.ui.track

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.scaleUp

@Composable
internal fun TrackPermissions(enabled: Boolean, start: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val location = Manifest.permission.ACCESS_FINE_LOCATION
    val notifications = Manifest.permission.POST_NOTIFICATIONS
    fun granted(permission: String) = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    fun locationOn() = LocationManagerCompat.isLocationEnabled(context.getSystemService(LocationManager::class.java))
    fun canAskAgain(permission: String) = activity?.let {
        ActivityCompat.shouldShowRequestPermissionRationale(it, permission)
    } == true
    fun appSettings() {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
    }

    var fine by rememberSaveable { mutableStateOf(granted(location)) }
    var notified by rememberSaveable { mutableStateOf(Build.VERSION.SDK_INT < 33 || granted(notifications)) }
    var locationEnabled by rememberSaveable { mutableStateOf(locationOn()) }
    var locationAsked by rememberSaveable { mutableStateOf(false) }
    var notificationsAsked by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        fine = granted(location)
        notified = Build.VERSION.SDK_INT < 33 || granted(notifications)
        locationEnabled = locationOn()
    }
    val requestLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        locationAsked = true
        fine = granted(location)
    }
    val requestNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationsAsked = true
        notified = it
    }

    DACard(Modifier.fillMaxWidth().scaleUp("track-permissions")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when {
                !fine -> {
                    Text("Precise location", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "Daily Active uses precise location to record your route, distance and pace during a session. " +
                            "Tracking can continue with the screen off and ends when you stop the session.",
                        color = DA.text2,
                    )
                    if (locationAsked && !canAskAgain(location)) {
                        Text("Enable precise location in app settings to continue.", color = DA.sunrise)
                        Button({ appSettings() }) { Text("Open app settings") }
                    } else {
                        if (locationAsked) Text("Tracking needs precise location to continue.", color = DA.sunrise)
                        Button({ requestLocation.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, location)) }) {
                            Text("Allow precise location")
                        }
                    }
                }
                !locationEnabled -> {
                    Text("Turn on device location", style = MaterialTheme.typography.titleLarge)
                    Button({ context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) {
                        Text("Open location settings")
                    }
                }
                !notified -> {
                    Text("Tracking notifications", style = MaterialTheme.typography.titleLarge)
                    Text("See live stats and pause or stop from the notification while tracking.", color = DA.text2)
                    if (notificationsAsked && !canAskAgain(notifications)) {
                        OutlinedButton({ appSettings() }) { Text("Open app settings") }
                    } else {
                        OutlinedButton({ requestNotifications.launch(notifications) }) { Text("Allow notifications") }
                    }
                    if (notificationsAsked) {
                        Button(start, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text("Start without notifications") }
                    }
                }
                else -> Button(start, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text("Start tracking") }
            }
        }
    }
}

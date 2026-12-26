package com.dailyactive.ui.garage

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.GaragePick
import com.dailyactive.data.Session
import com.dailyactive.domain.VehicleActivityTypes
import com.dailyactive.domain.VehicleKind
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideIn

/** A GPS session saved in the last half hour still gets the pick made on the track screen. */
private const val FRESH_GPS_MS = 30 * 60 * 1000L

/**
 * Vehicle and gear chips on the log form. New sessions start from the defaults (last vehicle used
 * for the type, the type's default gear); the choice is saved with the session by
 * [com.dailyactive.data.GarageRepository.commit]. Hidden when the garage has nothing to offer.
 */
@Composable
fun SessionGaragePicker(formSessionId: Long, typeId: String?, existing: Session?) {
    val garage = appGraph().garage
    val freshGps = existing?.source == "gps" && System.currentTimeMillis() - existing.createdAt < FRESH_GPS_MS
    LaunchedEffect(formSessionId, typeId) { garage.prepare(formSessionId, typeId, freshGps) }
    val activity = LocalActivity.current
    val id by rememberUpdatedState(formSessionId)
    DisposableEffect(Unit) {
        onDispose { if (activity?.isChangingConfigurations != true) garage.discard(id) }
    }
    val pick by garage.pick.collectAsStateWithLifecycle()
    val current = pick?.takeIf { it.sessionId == formSessionId } ?: return
    PickerCard(current, typeId, "picker-$formSessionId") { vehicle, gear -> garage.choose(vehicle, gear) }
}

/** The same chips on the track screen, applied to the session when tracking finishes. */
@Composable
fun TrackGaragePicker(typeId: String?) {
    val garage = appGraph().garage
    LaunchedEffect(typeId) { garage.prepareTrack(typeId) }
    val pick by garage.trackPick.collectAsStateWithLifecycle()
    val current = pick ?: return
    PickerCard(current, typeId, "track-picker") { vehicle, gear -> garage.chooseTrack(vehicle, gear) }
}

@Composable
private fun PickerCard(pick: GaragePick, typeId: String?, id: String, choose: (Long?, Set<Long>) -> Unit) {
    val snapshot = rememberGarage()
    val vehicles = if (typeId in VehicleActivityTypes) {
        snapshot.vehicles.filter { (!it.vehicle.archived && typeId in VehicleKind.of(it.vehicle.kind).activityTypes) || it.vehicle.id == pick.vehicleId }
    } else emptyList()
    val gear = snapshot.gear.filter { !it.gear.retired || it.gear.id in pick.gearIds }
    if (vehicles.isEmpty() && gear.isEmpty()) return
    DACard(Modifier.fillMaxWidth().scaleUp(id)) {
        if (vehicles.isNotEmpty()) {
            Text(stringResource(R.string.garage_vehicle_eyebrow), style = Eyebrow)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item("none") {
                    FilterChip(pick.vehicleId == null, { choose(null, pick.gearIds) }, label = { Text(stringResource(R.string.garage_none)) }, modifier = Modifier.pop(pick.vehicleId == null))
                }
                items(vehicles, key = { it.vehicle.id }) { v ->
                    val on = v.vehicle.id == pick.vehicleId
                    FilterChip(
                        on, { choose(v.vehicle.id, pick.gearIds) }, label = { Text(v.vehicle.name) },
                        leadingIcon = { Icon(vehicleIcon(v.kind), null, Modifier.size(18.dp)) },
                        modifier = Modifier.slideIn("pv-${v.vehicle.id}").pop(on),
                    )
                }
            }
        }
        if (vehicles.isNotEmpty() && gear.isNotEmpty()) Spacer(Modifier.height(12.dp))
        if (gear.isNotEmpty()) {
            Text(stringResource(R.string.garage_gear_eyebrow), style = Eyebrow)
            Spacer(Modifier.height(6.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(gear, key = { it.gear.id }) { g ->
                    val on = g.gear.id in pick.gearIds
                    FilterChip(
                        on, { choose(pick.vehicleId, if (on) pick.gearIds - g.gear.id else pick.gearIds + g.gear.id) },
                        label = { Text(g.gear.name) }, modifier = Modifier.slideIn("pg-${g.gear.id}").pop(on),
                    )
                }
            }
        }
    }
}

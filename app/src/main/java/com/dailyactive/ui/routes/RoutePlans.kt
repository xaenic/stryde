package com.dailyactive.ui.routes

import android.content.Context
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dailyactive.domain.RouteCoordinate
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

/*
 * What the route builder remembers outside the trails table, in its own DataStore file so the
 * schema stays as it is: which saved trails were planned here (only those reopen in the builder,
 * a recorded track has too many points to edit by hand) and the last area the map showed.
 * Every key is missing on existing installs, which means "no planned trails" and "no area yet".
 */
private val Context.routePlans by preferencesDataStore("route_plans")
private val plannedKey = stringSetPreferencesKey("planned_trail_ids")
private val latKey = doublePreferencesKey("camera_lat")
private val lonKey = doublePreferencesKey("camera_lon")
private val zoomKey = doublePreferencesKey("camera_zoom")

internal data class PlannerCamera(val center: RouteCoordinate, val zoom: Double)

private fun Context.safePlans() = routePlans.data.catch { if (it is IOException) emit(emptyPreferences()) else throw it }

internal fun plannedTrailIds(context: Context): Flow<Set<Long>> =
    context.safePlans().map { prefs -> prefs[plannedKey].orEmpty().mapNotNull(String::toLongOrNull).toSet() }

internal suspend fun markPlanned(context: Context, id: Long) {
    context.routePlans.edit { it[plannedKey] = it[plannedKey].orEmpty() + id.toString() }
}

internal suspend fun lastCamera(context: Context): PlannerCamera? {
    val prefs = context.safePlans().first()
    val lat = prefs[latKey] ?: return null
    val lon = prefs[lonKey] ?: return null
    val center = RouteCoordinate(lat, lon).takeIf { it.usable } ?: return null
    return PlannerCamera(center, (prefs[zoomKey] ?: 13.0).coerceIn(2.0, 19.0))
}

internal suspend fun saveCamera(context: Context, camera: PlannerCamera) {
    try {
        context.routePlans.edit {
            it[latKey] = camera.center.lat
            it[lonKey] = camera.center.lon
            it[zoomKey] = camera.zoom
        }
    } catch (_: IOException) {
        // Only a convenience: next time the map opens on the default view instead.
    }
}

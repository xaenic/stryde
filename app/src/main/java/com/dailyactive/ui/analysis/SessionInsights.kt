package com.dailyactive.ui.analysis

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.dailyactive.data.TrackPoint
import com.dailyactive.domain.ElevationProfile
import com.dailyactive.domain.RouteProfile
import com.dailyactive.domain.RouteSplit
import com.dailyactive.domain.analysisAltitudes
import com.dailyactive.domain.analysisSplits
import com.dailyactive.domain.averageSpeed
import com.dailyactive.domain.elevationProfile
import com.dailyactive.domain.fastestRouteSplit
import com.dailyactive.domain.hasEnoughForAnalysis
import com.dailyactive.domain.smoothSeries
import com.dailyactive.domain.speedRange
import com.dailyactive.domain.speedSeries
import com.dailyactive.domain.toMeters
import com.dailyactive.ui.map.sample
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Everything the analysis screen draws, computed once off the main thread. */
internal class SessionInsights(
    val route: RouteProfile,
    /** Null when the recording had no usable altitude: the elevation parts hide. */
    val elevation: ElevationProfile?,
    val splits: List<RouteSplit>,
    val fastest: Int?,
    /** Smoothed m/s in evenly spaced columns from 0 to the route's length; null where stopped. */
    val speed: List<Double?>,
    val speedRange: ClosedFloatingPointRange<Double>?,
    val averageSpeed: Double,
    val miles: Boolean,
) {
    val totalMeters get() = route.totalMeters
}

/** Null for routes too short to say anything (see [hasEnoughForAnalysis]). */
internal fun insightsOf(points: List<TrackPoint>, miles: Boolean): SessionInsights? {
    val route = RouteProfile(points.map { it.sample() })
    if (!hasEnoughForAnalysis(route)) return null
    // Some devices report a constant altitude (often 0) when they have none: treat that as none.
    val elevation = elevationProfile(route, analysisAltitudes(points.map { it.altitude }, points.map { it.smoothedAltitude }))
        ?.takeIf { it.max - it.min >= 0.5 }
    val splits = analysisSplits(route, elevation, toMeters(1.0, miles))
    val speed = smoothSeries(speedSeries(route, 100).values, radius = 2)
    val average = averageSpeed(route)
    return SessionInsights(route, elevation, splits, fastestRouteSplit(splits), speed, speedRange(speed, average), average, miles)
}

/** [done] turns true once the points have loaded and been analysed; [insights] is null for short routes. */
internal data class InsightsState(val done: Boolean = false, val insights: SessionInsights? = null)

@Composable
internal fun rememberInsights(points: List<TrackPoint>?, miles: Boolean): InsightsState {
    val state by produceState(InsightsState(), points, miles) {
        if (points == null) return@produceState
        value = InsightsState(true, withContext(Dispatchers.Default) { insightsOf(points, miles) })
    }
    return state
}

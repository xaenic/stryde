package com.dailyactive.wear.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.Text
import com.dailyactive.wear.R
import com.dailyactive.wear.data.WatchHome
import com.dailyactive.wear.data.WearFormat
import com.dailyactive.wear.workout.GpsState
import com.dailyactive.wear.workout.LiveWorkout
import kotlinx.coroutines.delay

/**
 * The running workout. Interactive mode ticks every second and shows the today ring including this
 * workout; ambient mode is black and white, without seconds, and redraws on [ambientTick].
 */
@Composable
fun WorkoutScreen(
    live: LiveWorkout,
    home: WatchHome,
    useMiles: Boolean,
    ringColor: androidx.compose.ui.graphics.Color,
    ambient: Boolean,
    ambientTick: Int,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
) {
    val workout = live.workout
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(ambient, ambientTick, workout.clock.paused) {
        now = System.currentTimeMillis()
        while (!ambient && !workout.clock.paused) {
            delay(1000 - now % 1000)
            now = System.currentTimeMillis()
        }
    }
    val activeSec = workout.clock.activeMs(now) / 1000
    val goalSec = home.goalMinutes * 60f
    val todayFraction = if (goalSec <= 0f) 1f else ((home.todayMinutes * 60 + activeSec) / goalSec).coerceIn(0f, 1f)

    Box(Modifier.fillMaxSize().background(DA.bg), contentAlignment = Alignment.Center) {
        if (!ambient) BezelRing(todayFraction, Modifier.fillMaxSize(), color = ringColor)
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(
                if (workout.clock.paused) stringResource(R.string.paused) else workout.typeName.uppercase(),
                style = WearText.eyebrow,
                color = if (ambient) DA.text2 else if (workout.clock.paused) DA.sunrise else DA.volt,
                maxLines = 1,
            )
            Text(
                if (ambient) WearFormat.minutes(activeSec) else WearFormat.clock(activeSec),
                style = if (ambient) WearText.big else WearText.hero,
                color = DA.text,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (live.heartRate != null) {
                    Icon(painterResource(R.drawable.ic_heart), null, tint = if (ambient) DA.ivory else DA.ember, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text(live.heartRate.toString(), style = WearText.title, color = DA.text, modifier = Modifier.pop(live.heartRate / 10))
                }
                if (workout.tracksDistance && workout.distanceM > 0) {
                    if (live.heartRate != null) Spacer(Modifier.width(10.dp))
                    Text(WearFormat.distance(workout.distanceM, useMiles), style = WearText.title, color = DA.text)
                }
            }
            if (workout.tracksDistance && !ambient) {
                val pace = WearFormat.pace(activeSec, workout.distanceM, useMiles)
                val gpsLine = when (live.gps) {
                    GpsState.Searching -> stringResource(R.string.gps_searching)
                    GpsState.Lost -> stringResource(R.string.gps_lost)
                    else -> null
                }
                (pace ?: gpsLine)?.let { Text(it, style = WearText.body, color = DA.text2) }
            }
            if (!ambient) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (workout.clock.paused) {
                        Button(
                            onClick = onResume,
                            modifier = Modifier.height(40.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                            label = { Text(stringResource(R.string.resume), style = WearText.title) },
                        )
                        Button(
                            onClick = onFinish,
                            modifier = Modifier.height(40.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = DA.sunrise, contentColor = DA.bg),
                            label = { Text(stringResource(R.string.finish), style = WearText.title) },
                        )
                    } else {
                        Button(
                            onClick = onPause,
                            modifier = Modifier.height(40.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(),
                            label = { Text(stringResource(R.string.pause), style = WearText.title) },
                        )
                    }
                }
            }
        }
    }
}

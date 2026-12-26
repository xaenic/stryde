package com.dailyactive.wear.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.dailyactive.wear.R
import com.dailyactive.wear.data.WearFormat
import com.dailyactive.wear.data.WearWorkout

/** After Finish: what was recorded, then Save (queued for the phone) or Discard. */
@Composable
fun SummaryScreen(workout: WearWorkout?, typeName: String, useMiles: Boolean, onSave: () -> Unit, onDiscard: () -> Unit) {
    val state = rememberScalingLazyListState()
    ScreenScaffold(scrollState = state) { padding ->
        ScalingLazyColumn(state = state, contentPadding = padding, modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            item { Text(typeName.uppercase(), style = WearText.eyebrow, color = DA.volt) }
            if (workout == null) {
                item {
                    Text(stringResource(R.string.too_short), style = WearText.body, color = DA.text2, textAlign = TextAlign.Center, modifier = Modifier.padding(8.dp))
                }
                item {
                    Button(onClick = onDiscard, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.done), style = WearText.title) })
                }
                return@ScalingLazyColumn
            }
            item { Text(WearFormat.clock(workout.durationSec.toLong()), style = WearText.hero, color = DA.text, modifier = Modifier.scaleUp("sum-${workout.id}")) }
            workout.distanceM?.let { item { Stat(WearFormat.distance(it, useMiles)) } }
            workout.avgHr?.let { avg -> item { Stat(stringResource(R.string.avg_hr, avg, workout.maxHr ?: avg)) } }
            workout.calories?.let { item { Stat(stringResource(R.string.kcal, it)) } }
            item {
                Button(
                    onClick = onSave,
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                    label = { Text(stringResource(R.string.save), style = WearText.title) },
                )
            }
            item {
                Button(
                    onClick = onDiscard,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.filledTonalButtonColors(),
                    label = { Text(stringResource(R.string.discard), style = WearText.title) },
                )
            }
        }
    }
}

@Composable
private fun Stat(text: String) {
    Text(text, style = WearText.title, color = DA.text2)
}

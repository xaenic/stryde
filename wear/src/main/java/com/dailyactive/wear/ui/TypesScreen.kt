package com.dailyactive.wear.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import com.dailyactive.wear.R
import com.dailyactive.wear.data.WatchType

/** Built-in types for a watch that hasn't synced yet. Ids match app/.../domain/BuiltInTypes.kt. */
val fallbackTypes = listOf(
    WatchType("hiking", "Hiking", 0x7BD88F, tracksDistance = true, countsAsActive = true),
    WatchType("jogging", "Jogging", 0xC4F24A, tracksDistance = true, countsAsActive = true),
    WatchType("walking", "Walking", 0x4AC8F2, tracksDistance = true, countsAsActive = true),
    WatchType("cycling", "Cycling", 0xFFD23F, tracksDistance = true, countsAsActive = true),
    WatchType("gym", "Gym", 0xB18CFF, tracksDistance = false, countsAsActive = true),
)

@Composable
fun TypesScreen(types: List<WatchType>, onPick: (WatchType) -> Unit) {
    val state = rememberScalingLazyListState()
    ScreenScaffold(scrollState = state) { padding ->
        ScalingLazyColumn(state = state, contentPadding = padding, modifier = Modifier.fillMaxWidth()) {
            item { ListHeader { Text(stringResource(R.string.start_activity), style = WearText.title) } }
            items(types, key = { it.id }) { type ->
                Button(
                    onClick = { onPick(type) },
                    modifier = Modifier.fillMaxWidth().scaleUp("type-${type.id}"),
                    colors = ButtonDefaults.filledTonalButtonColors(),
                    icon = { TypeDot(DA.type(type.color)) },
                    label = { Text(type.name, style = WearText.title, maxLines = 1) },
                    secondaryLabel = if (!type.countsAsActive) {
                        { Text(stringResource(R.string.not_counted), style = WearText.body, color = DA.muted) }
                    } else null,
                )
            }
        }
    }
}

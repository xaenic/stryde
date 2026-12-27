package com.dailyactive.ui.map

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.R
import com.dailyactive.domain.MapStyle
import com.dailyactive.ui.settings.Group
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import kotlinx.coroutines.launch
import java.io.IOException

@Composable
internal fun MapStyle.label(): String = when (this) {
    MapStyle.DARK -> stringResource(R.string.maps_style_dark)
    MapStyle.STANDARD -> stringResource(R.string.maps_style_standard)
    MapStyle.TOPO -> stringResource(R.string.maps_style_topo)
}

/** The saved style plus a setter; the setter ignores a failed write (the map keeps its current look). */
@Composable
internal fun rememberMapStyle(): Pair<MapStyle, (MapStyle) -> Unit> {
    val context = LocalContext.current.applicationContext
    val flow = remember(context) { mapStyles(context) }
    val style by flow.collectAsStateWithLifecycle(initialValue = MapStyle.DARK)
    val scope = rememberCoroutineScope()
    return style to { chosen ->
        scope.launch {
            try {
                saveMapStyle(context, chosen)
            } catch (_: IOException) {
            }
        }
    }
}

/** A layers button over a map that switches between Dark, Standard and Topo. */
@Composable
internal fun MapStyleButton(modifier: Modifier = Modifier) {
    val (style, choose) = rememberMapStyle()
    var open by rememberSaveable { mutableStateOf(false) }
    IconButton(
        { open = true }, modifier.pop(style),
        colors = IconButtonDefaults.iconButtonColors(containerColor = DA.bg.copy(alpha = 0.78f), contentColor = DA.text),
    ) {
        Icon(Icons.Rounded.Layers, stringResource(R.string.maps_style))
        DropdownMenu(open, { open = false }) {
            MapStyle.entries.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label()) },
                    onClick = { open = false; choose(option) },
                    trailingIcon = { if (option == style) Icon(Icons.Rounded.Check, null, tint = DA.volt) },
                )
            }
        }
    }
}

/** The one Settings entry for maps. */
@Composable
fun MapStyleSettings(modifier: Modifier = Modifier) {
    val (style, choose) = rememberMapStyle()
    Group(stringResource(R.string.maps_style), modifier) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            MapStyle.entries.forEachIndexed { index, option ->
                SegmentedButton(
                    option == style, { choose(option) },
                    SegmentedButtonDefaults.itemShape(index, MapStyle.entries.size),
                ) { Text(option.label()) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.maps_style_body), style = MaterialTheme.typography.bodySmall, color = DA.text2)
    }
}

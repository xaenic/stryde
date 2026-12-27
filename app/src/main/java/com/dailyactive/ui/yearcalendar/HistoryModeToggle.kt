package com.dailyactive.ui.yearcalendar

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.dailyactive.R
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.LocalSpeed
import com.dailyactive.ui.theme.MoveEasing
import com.dailyactive.ui.theme.ms
import com.dailyactive.ui.theme.pop

/** The List / Calendar switch at the top of History. */
@Composable
fun HistoryModeToggle(calendar: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(50)).background(DA.surface2).padding(3.dp).selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModeOption(stringResource(R.string.ycal_mode_list), Icons.AutoMirrored.Rounded.ViewList, !calendar) { onChange(false) }
        ModeOption(stringResource(R.string.ycal_mode_calendar), Icons.Rounded.CalendarMonth, calendar) { onChange(true) }
    }
}

@Composable
private fun ModeOption(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val speed = LocalSpeed.current
    val background by animateColorAsState(
        if (selected) DA.volt else DA.surface2, tween(speed.ms(220), easing = MoveEasing), label = "mode",
    )
    val content = if (selected) DA.voltInk else DA.text2
    Row(
        Modifier.pop(selected, selected).clip(RoundedCornerShape(50)).background(background)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.padding(end = 4.dp).size(16.dp), tint = content)
        Text(label, style = MaterialTheme.typography.labelMedium, color = content, maxLines = 1)
    }
}

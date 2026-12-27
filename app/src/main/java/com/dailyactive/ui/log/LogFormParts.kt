package com.dailyactive.ui.log

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dailyactive.R
import com.dailyactive.data.ActivityType
import com.dailyactive.ui.components.ActivityBadge
import com.dailyactive.ui.components.tint
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.RollingText
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.pressClickable
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.components.tabular
import java.time.LocalDate
import java.time.LocalTime

/** The chosen activity, big, in its colour. Tapping it opens [ActivityPickerSheet]. */
@Composable
internal fun ActivityCard(type: ActivityType?, onClick: () -> Unit) {
    val tint = type?.tint ?: DA.muted
    val shape = RoundedCornerShape(24.dp)
    Row(
        Modifier.fillMaxWidth().scaleUp("log-activity").clip(shape).background(tint.copy(alpha = 0.12f))
            .border(1.dp, tint.copy(alpha = 0.45f), shape)
            .pressClickable(onClickLabel = stringResource(R.string.log_change_activity), onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ActivityBadge(type, size = 52.dp, modifier = Modifier.pop(type?.id ?: ""))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.home_activity).uppercase(), style = Eyebrow, color = tint)
            RollingText(
                type?.name ?: stringResource(R.string.log_pick_activity),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Icon(Icons.Rounded.ExpandMore, stringResource(R.string.log_change_activity), tint = DA.text2)
    }
}

/** Every activity as a big round icon; one tap picks it and closes the sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ActivityPickerSheet(types: List<ActivityType>, selected: String?, onPick: (ActivityType) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = DA.surface) {
        Column(Modifier.padding(horizontal = 20.dp).navigationBarsPadding()) {
            Text(stringResource(R.string.log_pick_activity), style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.size(16.dp))
            LazyVerticalGrid(
                GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.heightIn(max = 520.dp).padding(bottom = 20.dp),
            ) {
                itemsIndexed(types, key = { _, type -> type.id }) { index, t ->
                    val on = t.id == selected
                    val shape = RoundedCornerShape(20.dp)
                    Column(
                        Modifier.scaleUp("pick-${t.id}", index).clip(shape)
                            .background(if (on) t.tint.copy(alpha = 0.16f) else DA.surface2)
                            .border(if (on) 2.dp else 0.dp, if (on) t.tint else DA.surface2, shape)
                            .pressClickable(onClickLabel = t.name) { onPick(t) }
                            .padding(vertical = 14.dp, horizontal = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        ActivityBadge(t, size = 46.dp)
                        Spacer(Modifier.size(8.dp))
                        Text(
                            t.name, style = MaterialTheme.typography.labelLarge, maxLines = 2, textAlign = TextAlign.Center,
                            color = if (on) DA.text else DA.text2,
                        )
                    }
                }
            }
        }
    }
}

/**
 * The duration as one big number between − and +. Tapping the number opens the exact picker, for
 * anything the steps don't reach.
 */
@Composable
internal fun DurationStepper(label: String, seconds: Int, onStep: (up: Boolean) -> Unit, onExact: () -> Unit) {
    Column(Modifier.fillMaxWidth().scaleUp("log-duration"), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.log_duration).uppercase(), style = Eyebrow)
        Spacer(Modifier.size(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            StepButton(Icons.Rounded.Remove, stringResource(R.string.log_less_time)) { onStep(false) }
            RollingText(
                label, value = seconds,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                    .pressClickable(onClickLabel = stringResource(R.string.log_exact_duration), onClick = onExact)
                    .padding(vertical = 6.dp),
                style = MaterialTheme.typography.displaySmall.tabular(), centered = true, maxLines = 1,
            )
            StepButton(Icons.Rounded.Add, stringResource(R.string.log_more_time)) { onStep(true) }
        }
    }
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(56.dp).pressClickable(onClickLabel = label, pressed = 0.90f, onClick = onClick)
            .clip(CircleShape).background(DA.surface2),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = DA.volt) }
}

/** "Today · 23:33" as two quiet buttons on one line. */
@Composable
internal fun WhenRow(date: LocalDate, time: LocalTime, onDate: () -> Unit, onTime: () -> Unit) {
    val today = LocalDate.now()
    val day = when (date) {
        today -> stringResource(R.string.log_today)
        today.minusDays(1) -> stringResource(R.string.log_yesterday)
        else -> date.format(com.dailyactive.ui.i18n.localDate("EEE d MMM"))
    }
    Row(Modifier.fillMaxWidth().scaleUp("log-when"), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        QuietField(Icons.Rounded.CalendarMonth, day, Modifier.weight(1f), onDate)
        QuietField(Icons.Rounded.Schedule, time.format(com.dailyactive.ui.i18n.localDate("HH:mm")), Modifier.weight(1f), onTime)
    }
}

@Composable
private fun QuietField(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 52.dp).clip(RoundedCornerShape(16.dp)).background(DA.surface)
            .pressClickable(onClickLabel = text, onClick = onClick).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = DA.text2, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.titleSmall)
    }
}

/** Distance typed straight into a big number, unit beside it: no boxed text field. */
@Composable
internal fun DistanceRow(value: String, unit: String, onChange: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().scaleUp("log-distance").heightIn(min = 60.dp).clip(RoundedCornerShape(16.dp))
            .background(DA.surface).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.log_distance_label), style = MaterialTheme.typography.titleSmall, color = DA.text2, modifier = Modifier.weight(1f))
        Box(contentAlignment = Alignment.CenterEnd) {
            if (value.isEmpty()) Text("0", style = MaterialTheme.typography.headlineSmall.tabular(), color = DA.muted)
            BasicTextField(
                value, { v -> onChange(v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(7)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineSmall.tabular().copy(color = DA.text, textAlign = TextAlign.End),
                cursorBrush = SolidColor(DA.volt),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.width(120.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(unit, style = MaterialTheme.typography.titleSmall, color = DA.text2)
    }
}

package com.dailyactive.ui.recovery

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dailyactive.domain.formatWater
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.wellness.rememberHaptics
import kotlinx.coroutines.launch

private val Presets = listOf(150, 330, 750, 1000)

/** Pick any amount: presets, ±50 ml steppers or typed. Calls [onAdd] with millilitres. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WaterAmountSheet(start: Int, onDismiss: () -> Unit, onAdd: (Int) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    var text by rememberSaveable { mutableStateOf(start.toString()) }
    var nudges by rememberSaveable { mutableIntStateOf(0) }
    val ml = text.toIntOrNull()?.takeIf { it in 10..3000 }

    fun set(value: Int) {
        text = value.coerceIn(10, 3000).toString()
        nudges++
        haptics.tick()
    }

    fun save() {
        val value = ml ?: return
        scope.launch {
            sheet.hide()
            onAdd(value)
        }
    }

    ModalBottomSheet(onDismiss, sheetState = sheet, containerColor = DA.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().imePadding()) {
            Text(stringResource(R.string.rec_water_eyebrow), style = Eyebrow)
            Text(stringResource(R.string.rec_add_a_drink), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Presets.forEach { p ->
                    FilterChip(
                        selected = ml == p, onClick = { set(p) }, label = { Text(formatWater(p)) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = DA.sky.copy(alpha = 0.2f), selectedLabelColor = DA.sky),
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                FilledTonalIconButton({ set((ml ?: start) - 50) }, Modifier.size(52.dp)) { Icon(Icons.Rounded.Remove, stringResource(R.string.action_less)) }
                Spacer(Modifier.width(16.dp))
                OutlinedTextField(
                    text, { text = it.filter(Char::isDigit).take(4) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.displaySmall.copy(textAlign = TextAlign.Center),
                    suffix = { Text("ml", color = DA.muted) },
                    isError = ml == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = DA.sky, cursorColor = DA.sky),
                    modifier = Modifier.width(170.dp).pop(nudges),
                )
                Spacer(Modifier.width(16.dp))
                FilledTonalIconButton({ set((ml ?: start) + 50) }, Modifier.size(52.dp)) { Icon(Icons.Rounded.Add, stringResource(R.string.action_more)) }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                if (ml == null) stringResource(R.string.rec_water_range) else stringResource(R.string.rec_logged_now),
                style = MaterialTheme.typography.bodySmall, color = if (ml == null) DA.bad else DA.muted,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Button(
                ::save, enabled = ml != null,
                colors = ButtonDefaults.buttonColors(containerColor = DA.sky, contentColor = DA.bg),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(ml?.let { stringResource(R.string.rec_add_amount, formatWater(it)) } ?: stringResource(R.string.rec_add_amount_2), style = MaterialTheme.typography.titleMedium) }
            Spacer(Modifier.height(16.dp))
        }
    }
}

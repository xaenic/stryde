package com.dailyactive.ui.wellness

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
import com.dailyactive.domain.fromKg
import com.dailyactive.domain.parseWeight
import com.dailyactive.domain.weightUnit
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import kotlinx.coroutines.launch
import java.util.Locale

/** Quick add: starts at the last weigh-in, nudged with ±0.1 steppers or typed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeightSheet(lastKg: Double?, lb: Boolean, onDismiss: () -> Unit) {
    val graph = appGraph()
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    fun show(kg: Double) = String.format(Locale.US, "%.1f", fromKg(kg, lb))
    var text by rememberSaveable { mutableStateOf(show(lastKg ?: 70.0)) }
    val kg = parseWeight(text, lb)
    var nudges by rememberSaveable { mutableIntStateOf(0) }

    fun nudge(by: Double) {
        val current = text.replace(',', '.').toDoubleOrNull() ?: fromKg(lastKg ?: 70.0, lb)
        text = String.format(Locale.US, "%.1f", (current + by).coerceAtLeast(0.0))
        nudges++
        haptics.tick()
    }

    fun save() {
        val value = kg ?: return
        scope.launch {
            graph.weights.add(value)
            haptics.confirm()
            sheet.hide()
            onDismiss()
        }
    }

    ModalBottomSheet(onDismiss, sheetState = sheet, containerColor = DA.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).navigationBarsPadding().imePadding()) {
            Text(stringResource(R.string.well_body_weight), style = Eyebrow)
            Text(stringResource(R.string.well_log_todays_weight), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                FilledTonalIconButton({ nudge(-0.1) }, Modifier.size(52.dp)) { Icon(Icons.Rounded.Remove, stringResource(R.string.action_less)) }
                Spacer(Modifier.width(16.dp))
                OutlinedTextField(
                    text, { text = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.displaySmall.copy(textAlign = TextAlign.Center),
                    suffix = { Text(weightUnit(lb), color = DA.muted) },
                    isError = kg == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = DA.volt, cursorColor = DA.volt),
                    modifier = Modifier.width(170.dp).pop(nudges),
                )
                Spacer(Modifier.width(16.dp))
                FilledTonalIconButton({ nudge(0.1) }, Modifier.size(52.dp)) { Icon(Icons.Rounded.Add, stringResource(R.string.action_more)) }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                if (kg == null) stringResource(R.string.well_weight_range, show(20.0), show(400.0), weightUnit(lb)) else stringResource(R.string.well_saved_with_date),
                style = MaterialTheme.typography.bodySmall, color = if (kg == null) DA.bad else DA.muted,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Button(
                ::save, enabled = kg != null,
                colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text(stringResource(R.string.well_save_weight), style = MaterialTheme.typography.titleMedium) }
            Spacer(Modifier.height(16.dp))
        }
    }
}

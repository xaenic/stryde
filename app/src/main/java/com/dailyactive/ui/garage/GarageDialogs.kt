package com.dailyactive.ui.garage

import com.dailyactive.ui.i18n.tr
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dailyactive.data.FuelFillEntity
import com.dailyactive.data.ServiceItem
import com.dailyactive.data.ServiceRecord
import com.dailyactive.domain.ServicePreset
import com.dailyactive.domain.distanceUnit
import com.dailyactive.domain.fromMeters
import com.dailyactive.domain.parseAmount
import com.dailyactive.domain.toMeters
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** A number field that only accepts digits and one decimal mark. */
@Composable
fun NumberField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, decimal: Boolean = true) {
    OutlinedTextField(
        value, { v -> onChange(v.filter { it.isDigit() || (decimal && (it == '.' || it == ',')) }.take(12)) },
        label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        modifier = modifier.fillMaxWidth(),
    )
}

/** A date chip that opens the Material date picker. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(day: Long, onChange: (Long) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Text(
        dayText(day), style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(DA.surface2)
            .clickable(onClickLabel = stringResource(R.string.garage_change_date)) { open = true }.padding(horizontal = 14.dp, vertical = 12.dp),
    )
    if (open) {
        val state = rememberDatePickerState(LocalDate.ofEpochDay(day).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton({
                    state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toEpochDay()) }
                    open = false
                }) { Text(stringResource(R.string.action_ok)) }
            },
            dismissButton = { TextButton({ open = false }) { Text(stringResource(R.string.action_cancel)) } },
        ) { DatePicker(state) }
    }
}

@Composable
fun FillUpDialog(
    vehicleId: Long,
    existing: FuelFillEntity?,
    odometerM: Double,
    miles: Boolean,
    onSave: (FuelFillEntity) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var day by rememberSaveable { mutableStateOf(existing?.epochDay ?: LocalDate.now().toEpochDay()) }
    var odometer by rememberSaveable { mutableStateOf(typed(fromMeters(existing?.odometerM ?: odometerM, miles), 1)) }
    var litres by rememberSaveable { mutableStateOf(typed(existing?.litres)) }
    var cost by rememberSaveable { mutableStateOf(typed(existing?.cost)) }
    var full by rememberSaveable { mutableStateOf(existing?.fullTank ?: true) }
    val odo = parseAmount(odometer)
    val l = parseAmount(litres)?.takeIf { it > 0 }
    val c = parseAmount(cost)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) stringResource(R.string.garage_log_fill_up) else stringResource(R.string.garage_edit_fill_up)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DateField(day) { day = it }
                NumberField(odometer, { odometer = it }, stringResource(R.string.garage_odometer, distanceUnit(miles)))
                NumberField(litres, { litres = it }, stringResource(R.string.garage_litres))
                NumberField(cost, { cost = it }, stringResource(R.string.garage_total_paid))
                if (l != null && c != null && l > 0) {
                    Text(stringResource(R.string.garage_per_litre, money(c / l)), style = MaterialTheme.typography.labelMedium, color = DA.muted)
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { full = !full }) {
                    Checkbox(full, { full = it }, colors = CheckboxDefaults.colors(checkedColor = DA.volt, checkmarkColor = DA.voltInk), modifier = Modifier.pop(full))
                    Column {
                        Text(stringResource(R.string.garage_filled_to_the_top), style = MaterialTheme.typography.bodyLarge)
                        Text(stringResource(R.string.garage_full_tank_note), style = MaterialTheme.typography.bodySmall, color = DA.muted)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                {
                    onSave(FuelFillEntity(existing?.id ?: 0, vehicleId, day, toMeters(odo!!, miles), l!!, c ?: 0.0, full))
                },
                enabled = odo != null && l != null,
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onDelete) { Text(stringResource(R.string.action_delete), color = DA.bad) }
                TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

/** Add or edit a service item: preset, name and interval in distance and/or months. */
@Composable
fun ServiceItemDialog(
    vehicleId: Long,
    existing: ServiceItem?,
    odometerM: Double,
    miles: Boolean,
    usedKinds: Set<String>,
    onSave: (ServiceItem) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val firstPreset = ServicePreset.entries.firstOrNull { it.id !in usedKinds } ?: ServicePreset.Custom
    var preset by rememberSaveable { mutableStateOf(existing?.kind ?: firstPreset.id) }
    var name by rememberSaveable { mutableStateOf(existing?.name ?: tr(firstPreset.label).takeIf { firstPreset != ServicePreset.Custom }.orEmpty()) }
    var every by rememberSaveable {
        mutableStateOf((existing?.intervalM ?: firstPreset.everyKm?.let { it * 1000.0 })?.let { typed(fromMeters(it, miles), 0) }.orEmpty())
    }
    var months by rememberSaveable { mutableStateOf(existing?.intervalMonths?.toString() ?: firstPreset.everyMonths?.toString().orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) stringResource(R.string.garage_add_service_item) else stringResource(R.string.garage_edit_service_item)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ServicePreset.entries, key = { it.id }) { p ->
                        FilterChip(
                            preset == p.id,
                            {
                                preset = p.id
                                if (p != ServicePreset.Custom) {
                                    name = tr(p.label)
                                    every = p.everyKm?.let { km -> typed(fromMeters(km * 1000.0, miles), 0) }.orEmpty()
                                    months = p.everyMonths?.toString().orEmpty()
                                }
                            },
                            label = { Text(tr(p.label)) },
                            modifier = Modifier.pop(preset == p.id),
                        )
                    }
                }
                OutlinedTextField(name, { name = it.take(40) }, label = { Text(stringResource(R.string.session_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                NumberField(every, { every = it }, stringResource(R.string.garage_every, distanceUnit(miles)), decimal = false)
                NumberField(months, { months = it }, stringResource(R.string.garage_every_months), decimal = false)
                Text(stringResource(R.string.garage_interval_note), style = MaterialTheme.typography.bodySmall, color = DA.muted)
            }
        },
        confirmButton = {
            val intervalM = parseAmount(every)?.takeIf { it > 0 }?.let { toMeters(it, miles) }
            val intervalMonths = months.toIntOrNull()?.takeIf { it > 0 }
            TextButton(
                {
                    onSave(
                        (existing ?: ServiceItem(vehicleId = vehicleId, kind = preset, name = "", baseDay = LocalDate.now().toEpochDay(), baseOdometerM = odometerM))
                            .copy(kind = preset, name = name.trim(), intervalM = intervalM, intervalMonths = intervalMonths),
                    )
                },
                enabled = name.isNotBlank(),
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onDelete) { Text(stringResource(R.string.action_delete), color = DA.bad) }
                TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        },
    )
}

@Composable
fun LogServiceDialog(item: ServiceItem, odometerM: Double, miles: Boolean, onSave: (ServiceRecord) -> Unit, onDismiss: () -> Unit) {
    var day by rememberSaveable { mutableStateOf(LocalDate.now().toEpochDay()) }
    var odometer by rememberSaveable { mutableStateOf(typed(fromMeters(odometerM, miles), 1)) }
    var cost by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    val odo = parseAmount(odometer)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.garage_log_item, item.name.lowercase())) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DateField(day) { day = it }
                NumberField(odometer, { odometer = it }, stringResource(R.string.garage_odometer, distanceUnit(miles)))
                NumberField(cost, { cost = it }, stringResource(R.string.garage_cost_optional))
                OutlinedTextField(notes, { notes = it.take(200) }, label = { Text(stringResource(R.string.log_notes)) }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            TextButton(
                { onSave(ServiceRecord(itemId = item.id, epochDay = day, odometerM = toMeters(odo!!, miles), cost = parseAmount(cost), notes = notes.trim())) },
                enabled = odo != null,
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

package com.dailyactive.ui.garage

import com.dailyactive.ui.i18n.tr
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.dailyactive.data.Gear
import com.dailyactive.data.Vehicle
import com.dailyactive.domain.GearKind
import com.dailyactive.domain.VehicleKind
import com.dailyactive.domain.distanceUnit
import com.dailyactive.domain.fromMeters
import com.dailyactive.domain.parseAmount
import com.dailyactive.domain.toMeters
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideIn
import com.dailyactive.ui.wellness.rememberHaptics
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

@Composable
private fun FormPage(
    title: String,
    nav: Nav,
    canSave: Boolean,
    onSave: () -> Unit,
    onDelete: (() -> Unit)?,
    deleteText: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    val haptics = rememberHaptics()
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        GarageTopBar(title, { nav.back() }) {
            if (onDelete != null) TextButton({ confirm = true }) { Text(stringResource(R.string.action_delete), color = DA.bad) }
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
        Button(
            { haptics.confirm(); onSave() }, enabled = canSave,
            colors = ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
            modifier = Modifier.fillMaxWidth().padding(20.dp).height(56.dp),
        ) { Text(stringResource(R.string.action_save), style = MaterialTheme.typography.titleMedium) }
    }
    if (confirm && onDelete != null) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.garage_delete_named)) },
        text = { Text(deleteText) },
        confirmButton = { TextButton({ confirm = false; onDelete() }) { Text(stringResource(R.string.action_delete), color = DA.bad) } },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun Label(text: String) = Text(text.uppercase(), style = Eyebrow)

@Composable
private fun SwitchRow(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    DACard(Modifier.fillMaxWidth().scaleUp("switch-$title"), padding = 14.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(body, style = MaterialTheme.typography.bodySmall, color = DA.muted)
            }
            Switch(
                checked, onChange, modifier = Modifier.pop(checked),
                colors = SwitchDefaults.colors(checkedTrackColor = DA.volt, checkedThumbColor = DA.voltInk),
            )
        }
    }
}

@Composable
fun EditVehicleScreen(nav: Nav, id: Long) {
    val graph = appGraph()
    val scope = rememberCoroutineScope()
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles
    var loaded by rememberSaveable { mutableStateOf(id == 0L) }
    var original by remember0<Vehicle?>()
    var name by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(VehicleKind.Motorcycle.id) }
    var make by rememberSaveable { mutableStateOf("") }
    var model by rememberSaveable { mutableStateOf("") }
    var year by rememberSaveable { mutableStateOf("") }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    var odometer by rememberSaveable { mutableStateOf("") }
    var archived by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(id, overview.loaded) {
        if (id == 0L || loaded || !overview.loaded) return@LaunchedEffect
        val v = graph.garage.vehicle(id).first() ?: return@LaunchedEffect
        original = v
        name = v.name; kind = v.kind; make = v.make; model = v.model; year = v.year?.toString().orEmpty()
        photo = v.photoPath; odometer = typed(fromMeters(v.odometerM, miles), 1); archived = v.archived
        loaded = true
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { graph.photos.import(uri)?.let { photo = it } }
    }
    val yearValue = year.toIntOrNull()?.takeIf { it in 1885..LocalDate.now().year + 1 }

    FormPage(
        if (id == 0L) stringResource(R.string.garage_add_vehicle) else stringResource(R.string.garage_edit_vehicle), nav,
        canSave = loaded && name.isNotBlank() && (year.isBlank() || yearValue != null),
        onSave = {
            scope.launch {
                val typedOdo = parseAmount(odometer)?.let { toMeters(it, miles) } ?: 0.0
                val base = original ?: Vehicle(name = "")
                val odoChanged = original == null || typed(fromMeters(base.odometerM, miles), 1) != odometer
                graph.garage.saveVehicle(
                    base.copy(
                        name = name.trim(), kind = kind, make = make.trim(), model = model.trim(), year = yearValue, photoPath = photo,
                        odometerM = if (odoChanged) typedOdo else base.odometerM,
                        odometerDay = if (odoChanged) LocalDate.now().toEpochDay() else base.odometerDay,
                        archived = archived,
                    ),
                )
                original?.photoPath?.takeIf { it != photo }?.let(graph.photos::delete)
                nav.back()
            }
        },
        onDelete = original?.let { v ->
            {
                scope.launch {
                    graph.garage.deleteVehicle(v.id)
                    v.photoPath?.let(graph.photos::delete)
                    nav.back(); nav.back()
                }
            }
        },
        deleteText = stringResource(R.string.garage_delete_vehicle_body),
    ) {
        Box(
            Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(22.dp)).background(DA.surface)
                .clickable(onClickLabel = stringResource(R.string.garage_choose_photo)) { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                .scaleUp("vehicle-photo"),
            contentAlignment = Alignment.Center,
        ) {
            val p = photo
            if (p != null) AsyncImage(File(p), stringResource(R.string.garage_vehicle_photo), contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Rounded.AddPhotoAlternate, null, tint = DA.volt, modifier = Modifier.size(32.dp))
                Text(stringResource(R.string.garage_add_a_photo), style = MaterialTheme.typography.labelLarge, color = DA.text2)
            }
        }
        Label(stringResource(R.string.garage_kind))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(VehicleKind.entries, key = { it.id }) { k ->
                FilterChip(
                    kind == k.id, { kind = k.id }, label = { Text(tr(k.label)) },
                    leadingIcon = { Icon(vehicleIcon(k), null, Modifier.size(18.dp)) },
                    modifier = Modifier.slideIn("kind-${k.id}").pop(kind == k.id),
                )
            }
        }
        OutlinedTextField(name, { name = it.take(40) }, label = { Text(stringResource(R.string.session_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(make, { make = it.take(40) }, label = { Text(stringResource(R.string.garage_make)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(model, { model = it.take(40) }, label = { Text(stringResource(R.string.garage_model)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        NumberField(year, { year = it.take(4) }, stringResource(R.string.garage_year), decimal = false)
        NumberField(odometer, { odometer = it }, stringResource(R.string.garage_odometer_today, distanceUnit(miles)))
        if (id != 0L) SwitchRow(stringResource(R.string.garage_archived), stringResource(R.string.garage_archived_body), archived) { archived = it }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun <T> remember0() = androidx.compose.runtime.remember { mutableStateOf<T?>(null) }

@Composable
fun EditGearScreen(nav: Nav, id: Long) {
    val graph = appGraph()
    val scope = rememberCoroutineScope()
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles
    var loaded by rememberSaveable { mutableStateOf(id == 0L) }
    var original by remember0<Gear?>()
    var name by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(GearKind.Shoes.id) }
    var defaults by rememberSaveable { mutableStateOf(listOf<String>()) }
    var retireDistance by rememberSaveable { mutableStateOf(typed(fromMeters(600_000.0, false), 0)) }
    var retireHours by rememberSaveable { mutableStateOf("") }
    var start by rememberSaveable { mutableStateOf("") }
    var retired by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(id, overview.loaded) {
        if (id == 0L || loaded || !overview.loaded) return@LaunchedEffect
        val g = graph.garage.gear.first().firstOrNull { it.id == id } ?: return@LaunchedEffect
        original = g
        name = g.name; kind = g.kind; defaults = g.defaultTypeIds.toList()
        retireDistance = g.retireAtM?.let { typed(fromMeters(it, miles), 0) }.orEmpty()
        retireHours = typed(g.retireAtHours, 1)
        start = typed(fromMeters(g.startM, miles), 1).takeIf { g.startM > 0 }.orEmpty()
        retired = g.retired
        loaded = true
    }
    // A new pair of shoes suggests 600 km in the user's unit.
    LaunchedEffect(miles) { if (id == 0L && original == null && kind == GearKind.Shoes.id) retireDistance = typed(fromMeters(600_000.0, miles), 0) }

    FormPage(
        if (id == 0L) stringResource(R.string.garage_add_gear) else stringResource(R.string.garage_edit_gear), nav,
        canSave = loaded && name.isNotBlank(),
        onSave = {
            scope.launch {
                val base = original ?: Gear(name = "", kind = kind)
                graph.garage.saveGear(
                    base.copy(
                        name = name.trim(), kind = kind, defaultTypes = defaults.joinToString(","),
                        retireAtM = parseAmount(retireDistance)?.takeIf { it > 0 }?.let { toMeters(it, miles) },
                        retireAtHours = parseAmount(retireHours)?.takeIf { it > 0 },
                        startM = parseAmount(start)?.let { toMeters(it, miles) } ?: 0.0,
                        retired = retired,
                    ),
                )
                nav.back()
            }
        },
        onDelete = original?.let { g -> { scope.launch { graph.garage.deleteGear(g.id); nav.back() } } },
        deleteText = stringResource(R.string.garage_delete_gear_body),
    ) {
        Label(stringResource(R.string.garage_kind))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(GearKind.entries, key = { it.id }) { k ->
                FilterChip(
                    kind == k.id,
                    {
                        kind = k.id
                        if (original == null) {
                            retireDistance = k.retireKm?.let { km -> typed(fromMeters(km * 1000.0, miles), 0) }.orEmpty()
                            retireHours = k.retireHours?.toString().orEmpty()
                        }
                    },
                    label = { Text(tr(k.label)) }, modifier = Modifier.slideIn("gear-kind-${k.id}").pop(kind == k.id),
                )
            }
        }
        OutlinedTextField(name, { name = it.take(40) }, label = { Text(stringResource(R.string.session_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Label(stringResource(R.string.garage_use_by_default_for))
        val types = overview.types.filter { it.enabled || it.id in defaults }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(types, key = { it.id }) { t ->
                val on = t.id in defaults
                FilterChip(
                    on, { defaults = if (on) defaults - t.id else defaults + t.id }, label = { Text(t.name) },
                    modifier = Modifier.slideIn("gear-type-${t.id}").pop(on),
                )
            }
        }
        Label(stringResource(R.string.garage_retire_at))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            NumberField(retireDistance, { retireDistance = it }, distanceUnit(miles), Modifier.weight(1f), decimal = false)
            NumberField(retireHours, { retireHours = it }, "hours", Modifier.weight(1f))
        }
        Text(stringResource(R.string.garage_retire_blank_note), style = MaterialTheme.typography.bodySmall, color = DA.muted)
        NumberField(start, { start = it }, stringResource(R.string.garage_already_used, distanceUnit(miles)))
        if (id != 0L) SwitchRow(stringResource(R.string.garage_retired), stringResource(R.string.garage_retired_body), retired) { retired = it }
        Spacer(Modifier.height(4.dp))
    }
}

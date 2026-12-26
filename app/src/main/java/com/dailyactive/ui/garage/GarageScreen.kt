package com.dailyactive.ui.garage

import com.dailyactive.ui.i18n.tr
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Hiking
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.dailyactive.domain.DueState
import com.dailyactive.domain.GearKind
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.formatOdometer
import com.dailyactive.garage.GearView
import com.dailyactive.garage.VehicleView
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.EmptyState
import com.dailyactive.ui.components.ProgressBar
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.components.StatTile
import com.dailyactive.ui.components.TileRow
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import java.io.File
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun GarageScreen(nav: Nav) {
    val garage = rememberGarage()
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(stringResource(R.string.garage_vehicles), stringResource(R.string.garage_gear), stringResource(R.string.garage_rides))

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        GarageTopBar(stringResource(R.string.garage_garage), { nav.back() }) {
            when (tab) {
                0 -> TextButton({ nav.to(Routes.EditVehicle()) }) { Text(stringResource(R.string.garage_add_vehicle)) }
                1 -> TextButton({ nav.to(Routes.EditGear()) }) { Text(stringResource(R.string.garage_add_gear)) }
            }
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp).slideUp("garage-tabs")) {
            tabs.forEachIndexed { i, label ->
                SegmentedButton(tab == i, { tab = i }, SegmentedButtonDefaults.itemShape(i, tabs.size)) { Text(label) }
            }
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = BottomBarClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!garage.loaded) return@LazyColumn
            when (tab) {
                0 -> {
                    if (garage.vehicles.isEmpty()) item("no-vehicles") {
                        EmptyState(Icons.Rounded.TwoWheeler, stringResource(R.string.garage_your_garage_is_empty), stringResource(R.string.garage_vehicles_empty_body))
                        AddButton(stringResource(R.string.garage_add_a_vehicle)) { nav.to(Routes.EditVehicle()) }
                    }
                    items(garage.vehicles, key = { "v-${it.vehicle.id}" }) { v ->
                        VehicleCard(v, miles, Modifier.scaleUp("vehicle-${v.vehicle.id}")) { nav.to(Routes.Vehicle(v.vehicle.id)) }
                    }
                }
                1 -> {
                    if (garage.gear.isEmpty()) item("no-gear") {
                        EmptyState(Icons.Rounded.Hiking, stringResource(R.string.garage_no_gear_yet), stringResource(R.string.garage_gear_empty_body))
                        AddButton(stringResource(R.string.garage_add_gear)) { nav.to(Routes.EditGear()) }
                    }
                    items(garage.gear, key = { "g-${it.gear.id}" }) { g ->
                        GearCard(g, miles, overview.typesById.mapValues { it.value.name }, Modifier.scaleUp("gear-${g.gear.id}")) {
                            nav.to(Routes.EditGear(g.gear.id))
                        }
                    }
                }
                else -> rides(garage, miles, nav)
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.rides(garage: com.dailyactive.garage.GarageSnapshot, miles: Boolean, nav: Nav) {
    val stats = garage.rides
    if (stats.perVehicle.isEmpty()) {
        item("no-rides") {
            EmptyState(
                Icons.Rounded.TwoWheeler, stringResource(R.string.garage_no_rides_assigned_yet),
                stringResource(R.string.garage_rides_empty_body),
            )
        }
        return
    }
    item("ride-totals") {
        TileRow {
            StatTile("${stats.perVehicle.values.sumOf { it.rides }}", stringResource(R.string.garage_rides_label), Modifier.weight(1f).scaleUp("ride-count"))
            StatTile(formatDistance(stats.perVehicle.values.sumOf { it.meters }, miles), stringResource(R.string.garage_ridden_label), Modifier.weight(1f).scaleUp("ride-km"), accent = DA.volt)
        }
    }
    stats.longest?.let { longest ->
        item("longest") {
            val name = garage.vehicles.firstOrNull { it.vehicle.id == longest.vehicleId }?.vehicle?.name ?: stringResource(R.string.garage_vehicle)
            DACard(Modifier.fillMaxWidth().scaleUp("longest"), onClick = { nav.sessionDetail(longest.sessionId) }) {
                Text(stringResource(R.string.garage_longest_ride), style = com.dailyactive.ui.theme.Eyebrow)
                Text(formatDistance(longest.meters, miles), style = MaterialTheme.typography.headlineMedium, color = DA.sunrise)
                Text("$name · ${dayText(longest.epochDay)} · ${formatDuration(longest.durationSec)}", style = MaterialTheme.typography.bodySmall, color = DA.text2)
            }
        }
    }
    item("per-month") {
        DACard(Modifier.fillMaxWidth().scaleUp("per-month")) {
            SectionHeader(stringResource(R.string.garage_rides_per_month), stringResource(R.string.garage_last_12_months))
            Spacer(Modifier.height(12.dp))
            GarageBarChart(
                stats.perMonth.map { (m, n) -> m.month.getDisplayName(TextStyle.NARROW, Locale.getDefault()) to n.toDouble() },
                DA.sunrise, { "${it.toInt()}" },
                stringResource(R.string.garage_rides_chart_a11y, stats.perMonth.sumOf { it.second }),
            )
        }
    }
    item("per-vehicle-h") { SectionHeader(stringResource(R.string.garage_by_vehicle), modifier = Modifier.slideUp("per-vehicle-h")) }
    items(garage.vehicles.filter { stats.perVehicle.containsKey(it.vehicle.id) }, key = { "rv-${it.vehicle.id}" }) { v ->
        val s = stats.perVehicle.getValue(v.vehicle.id)
        DACard(Modifier.fillMaxWidth().scaleUp("rv-${v.vehicle.id}"), onClick = { nav.to(Routes.Vehicle(v.vehicle.id)) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                VehicleThumb(v, 40)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(v.vehicle.name, style = MaterialTheme.typography.titleMedium)
                    Text(pluralStringResource(R.plurals.garage_rides_duration, s.rides, s.rides, formatDuration(s.seconds.toInt())), style = MaterialTheme.typography.bodySmall, color = DA.muted)
                }
                Text(formatDistance(s.meters, miles), style = MaterialTheme.typography.titleMedium, color = DA.volt)
            }
        }
    }
}

@Composable
private fun AddButton(label: String, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        androidx.compose.material3.Button(
            onClick,
            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = DA.volt, contentColor = DA.voltInk),
        ) {
            Icon(Icons.Rounded.Add, null)
            Spacer(Modifier.width(6.dp))
            Text(label)
        }
    }
}

@Composable
fun VehicleThumb(v: VehicleView, sizeDp: Int) {
    val path = v.vehicle.photoPath
    if (path != null) {
        AsyncImage(File(path), v.vehicle.name, contentScale = ContentScale.Crop, modifier = Modifier.size(sizeDp.dp).clip(CircleShape))
    } else {
        Box(Modifier.size(sizeDp.dp).clip(CircleShape).background(DA.sunrise.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Icon(vehicleIcon(v.kind), null, tint = DA.sunrise, modifier = Modifier.size((sizeDp * 0.55f).dp))
        }
    }
}

@Composable
private fun VehicleCard(v: VehicleView, miles: Boolean, modifier: Modifier, onClick: () -> Unit) {
    DACard(modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            VehicleThumb(v, 52)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(v.vehicle.name, style = MaterialTheme.typography.titleMedium)
                val sub = listOfNotNull(v.vehicle.year?.toString(), v.vehicle.make.ifBlank { null }, v.vehicle.model.ifBlank { null }).joinToString(" ")
                Text(sub.ifBlank { tr(v.kind.label) }, style = MaterialTheme.typography.bodySmall, color = DA.text2)
                Text(formatOdometer(v.odometerM, miles), style = MaterialTheme.typography.labelMedium, color = DA.muted)
            }
            if (v.vehicle.archived) Text(stringResource(R.string.garage_archived), style = MaterialTheme.typography.labelMedium, color = DA.muted)
            else if (v.worst != DueState.Ok) StatusPill(v.worst)
        }
    }
}

@Composable
fun StatusPill(state: DueState, text: String = dueLabel(state)) {
    val color = dueColor(state)
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = color,
        modifier = Modifier.pop(state).clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.14f)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
private fun GearCard(g: GearView, miles: Boolean, typeNames: Map<String, String>, modifier: Modifier, onClick: () -> Unit) {
    val gear = g.gear
    val wear = g.wear
    DACard(modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(gear.name, style = MaterialTheme.typography.titleMedium)
                val defaults = gear.defaultTypeIds.mapNotNull { typeNames[it] }
                Text(
                    com.dailyactive.ui.i18n.tr(GearKind.of(gear.kind).label) + if (defaults.isNotEmpty()) stringResource(R.string.garage_default_for, defaults.joinToString()) else "",
                    style = MaterialTheme.typography.bodySmall, color = DA.text2,
                )
            }
            when {
                gear.retired -> Text(stringResource(R.string.garage_retired), style = MaterialTheme.typography.labelMedium, color = DA.muted)
                wear.state == DueState.Overdue -> StatusPill(DueState.Overdue, stringResource(R.string.garage_retire))
                wear.state == DueState.DueSoon -> StatusPill(DueState.DueSoon, stringResource(R.string.garage_soon))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            pluralStringResource(R.plurals.garage_wear_summary, wear.sessions, formatDistance(wear.meters, miles), String.format(Locale.getDefault(), "%.1f", wear.hours), wear.sessions),
            style = MaterialTheme.typography.labelLarge,
        )
        wear.used?.let { used ->
            Spacer(Modifier.height(8.dp))
            ProgressBar(used.toFloat(), color = if (gear.retired) DA.muted else dueColor(wear.state))
            val limit = listOfNotNull(gear.retireAtM?.let { formatDistance(it, miles) }, gear.retireAtHours?.let { "${typed(it, 0)} h" }).joinToString(stringResource(R.string.garage_or))
            Text(stringResource(R.string.garage_retire_at_limit, limit), style = MaterialTheme.typography.labelSmall, color = DA.muted, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

package com.dailyactive.ui.garage

import com.dailyactive.ui.i18n.tr
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.domain.DueState
import com.dailyactive.domain.costPerUnit
import com.dailyactive.domain.distanceUnit
import com.dailyactive.domain.formatDistance
import com.dailyactive.domain.formatDuration
import com.dailyactive.domain.formatEconomy
import com.dailyactive.domain.formatOdometer
import com.dailyactive.domain.formatPer100
import com.dailyactive.domain.monthlyFuelSpend
import com.dailyactive.domain.FuelFill
import com.dailyactive.garage.ServiceView
import com.dailyactive.garage.VehicleView
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.ProgressBar
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.components.StatTile
import com.dailyactive.ui.components.TileRow
import com.dailyactive.ui.home.BottomBarClearance
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.overviewViewModel
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import com.dailyactive.ui.wellness.rememberHaptics
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

@Composable
fun VehicleScreen(nav: Nav, id: Long) {
    val garage = rememberGarage()
    val overview by overviewViewModel().state.collectAsStateWithLifecycle()
    val miles = overview.settings.useMiles
    val repo = appGraph().garage
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    // Ids survive rotation; 0 means "new".
    var fillDialog by rememberSaveable { mutableStateOf<Long?>(null) }
    var itemDialog by rememberSaveable { mutableStateOf<Long?>(null) }
    var serviceDialog by rememberSaveable { mutableStateOf<Long?>(null) }
    val v = garage.vehicles.firstOrNull { it.vehicle.id == id }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        GarageTopBar(v?.vehicle?.name ?: stringResource(R.string.garage_vehicle), { nav.back() }) {
            if (v != null) TextButton({ nav.to(Routes.EditVehicle(id)) }) { Text(stringResource(R.string.action_edit)) }
        }
        if (garage.loaded && v == null) {
            Text(stringResource(R.string.garage_vehicle_removed), color = DA.text2, modifier = Modifier.padding(20.dp))
            return@Column
        }
        if (v == null) return@Column
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = BottomBarClearance),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("hero") { Hero(v, miles, Modifier.slideUp("vehicle-hero-$id")) }
            item("maintenance-h") {
                SectionHeader(stringResource(R.string.garage_maintenance), modifier = Modifier.slideUp("maint-h")) {
                    TextButton({ itemDialog = 0 }) { Text(stringResource(R.string.garage_add_item)) }
                }
            }
            if (v.services.isEmpty()) item("no-services") {
                Text(
                    stringResource(R.string.garage_maintenance_empty),
                    style = MaterialTheme.typography.bodyMedium, color = DA.text2,
                )
            }
            items(v.services, key = { "s-${it.item.id}" }) { s ->
                ServiceCard(s, miles, Modifier.scaleUp("service-${s.item.id}"), edit = { itemDialog = s.item.id }) { serviceDialog = s.item.id }
            }
            if (v.kind.usesFuel) fuel(v, miles, overview.today) { fillDialog = it }
            rides(v, miles, nav)
        }
    }

    fillDialog?.let { fillId ->
        val existing = v?.fills?.firstOrNull { it.id == fillId }
        FillUpDialog(
            id, existing, v?.odometerM ?: 0.0, miles,
            onSave = { fill -> haptics.confirm(); scope.launch { repo.saveFill(fill) }; fillDialog = null },
            onDelete = existing?.let { { scope.launch { repo.deleteFill(it.id) }; fillDialog = null } },
            onDismiss = { fillDialog = null },
        )
    }
    itemDialog?.let { itemId ->
        val existing = v?.services?.firstOrNull { it.item.id == itemId }?.item
        ServiceItemDialog(
            id, existing, v?.odometerM ?: 0.0, miles, v?.services.orEmpty().map { it.item.kind }.toSet(),
            onSave = { item -> scope.launch { repo.saveServiceItem(item) }; itemDialog = null },
            onDelete = existing?.let { { scope.launch { repo.deleteServiceItem(it.id) }; itemDialog = null } },
            onDismiss = { itemDialog = null },
        )
    }
    serviceDialog?.let { itemId ->
        val item = v?.services?.firstOrNull { it.item.id == itemId }?.item
        if (item != null) LogServiceDialog(
            item, v.odometerM, miles,
            onSave = { record -> haptics.confirm(); scope.launch { repo.logService(record) }; serviceDialog = null },
            onDismiss = { serviceDialog = null },
        )
    }
}

@Composable
private fun Hero(v: VehicleView, miles: Boolean, modifier: Modifier) {
    DACard(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            VehicleThumb(v, 72)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                val sub = listOfNotNull(v.vehicle.year?.toString(), v.vehicle.make.ifBlank { null }, v.vehicle.model.ifBlank { null }).joinToString(" ")
                Text(sub.ifBlank { tr(v.kind.label) }, style = MaterialTheme.typography.bodyMedium, color = DA.text2)
                Text(formatOdometer(v.odometerM, miles), style = MaterialTheme.typography.headlineMedium)
                Text(stringResource(R.string.garage_odometer_note), style = MaterialTheme.typography.labelSmall, color = DA.muted)
            }
        }
    }
}

@Composable
private fun ServiceCard(s: ServiceView, miles: Boolean, modifier: Modifier, edit: () -> Unit, log: () -> Unit) {
    val due = s.due
    DACard(modifier.fillMaxWidth(), onClick = edit) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.item.name, style = MaterialTheme.typography.titleMedium)
                val parts = buildList {
                    due.remainingM?.let { add(if (it >= 0) stringResource(R.string.garage_left, formatDistance(it, miles)) else stringResource(R.string.garage_over, formatDistance(abs(it), miles))) }
                    due.dueDate?.let { add(stringResource(R.string.garage_due, it.format(dayFormat))) }
                }
                Text(parts.joinToString(" · ").ifBlank { stringResource(R.string.garage_no_interval_set) }, style = MaterialTheme.typography.bodySmall, color = DA.text2)
            }
            StatusPill(due.state)
        }
        if (due.remainingM != null || due.dueDate != null) {
            Spacer(Modifier.height(10.dp))
            ProgressBar(due.used.toFloat(), color = dueColor(due.state))
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                s.last?.let { stringResource(R.string.garage_last_done, dayText(it.epochDay)) + (it.cost?.let { c -> " · ${money(c)}" } ?: "") } ?: stringResource(R.string.garage_not_logged_yet),
                style = MaterialTheme.typography.labelMedium, color = DA.muted, modifier = Modifier.weight(1f),
            )
            TextButton(log) { Text(if (due.state == DueState.Ok) stringResource(R.string.garage_log_service) else stringResource(R.string.garage_done_it), color = DA.volt) }
        }
        if (s.history.size > 1) {
            Text(stringResource(R.string.garage_history_eyebrow), style = Eyebrow, modifier = Modifier.padding(top = 4.dp))
            s.history.take(5).forEach { r ->
                Text(
                    "${dayText(r.epochDay)} · ${formatOdometer(r.odometerM, miles)}" + (r.notes.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall, color = DA.text2,
                )
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.fuel(v: VehicleView, miles: Boolean, today: LocalDate, open: (Long) -> Unit) {
    item("fuel-h") {
        SectionHeader(stringResource(R.string.garage_fuel), modifier = Modifier.slideUp("fuel-h")) { TextButton({ open(0) }) { Text(stringResource(R.string.garage_log_fill_up)) } }
    }
    val fuel = v.fuel
    if (v.fills.isEmpty()) {
        item("no-fuel") {
            Text(stringResource(R.string.garage_fuel_empty), color = DA.text2, style = MaterialTheme.typography.bodyMedium)
        }
        return
    }
    item("fuel-tiles") {
        TileRow {
            StatTile(fuel.kmPerLitre?.let { formatEconomy(it, miles) } ?: "—", stringResource(R.string.garage_average_label), Modifier.weight(1f).scaleUp("fuel-avg"), accent = DA.sky)
            StatTile(fuel.litresPer100Km?.let { formatPer100(it) } ?: "—", stringResource(R.string.garage_consumption_label), Modifier.weight(1f).scaleUp("fuel-100"))
        }
    }
    item("fuel-tiles-2") {
        TileRow {
            StatTile(fuel.costPerKm?.let { money(costPerUnit(it, miles)) } ?: "—", stringResource(R.string.garage_per_unit, distanceUnit(miles)), Modifier.weight(1f).scaleUp("fuel-cost"), accent = DA.sunrise)
            StatTile(money(fuel.totalCost), stringResource(R.string.garage_total_litres, typed(fuel.totalLitres, 1)), Modifier.weight(1f).scaleUp("fuel-total"))
        }
    }
    if (fuel.segments.size >= 2) item("consumption-chart") {
        DACard(Modifier.fillMaxWidth().scaleUp("consumption-chart")) {
            SectionHeader(stringResource(R.string.garage_consumption), stringResource(R.string.garage_tank_by_tank))
            Spacer(Modifier.height(12.dp))
            ConsumptionChart(
                fuel.segments.map { it.kmPerLitre }, { formatEconomy(it, miles) },
                pluralStringResource(R.plurals.garage_consumption_a11y, fuel.segments.size, fuel.segments.size, formatEconomy(fuel.segments.last().kmPerLitre, miles)),
            )
        }
    }
    item("spend-chart") {
        val spend = monthlyFuelSpend(v.fills.map { FuelFill(it.id, it.epochDay, it.odometerM, it.litres, it.cost, it.fullTank) }, today)
        DACard(Modifier.fillMaxWidth().scaleUp("spend-chart")) {
            SectionHeader(stringResource(R.string.garage_fuel_spend), stringResource(R.string.garage_per_month))
            Spacer(Modifier.height(12.dp))
            GarageBarChart(
                spend.map { (m, c) -> m.month.getDisplayName(TextStyle.SHORT, Locale.getDefault()) to c },
                DA.sunrise, ::money, stringResource(R.string.garage_spend_a11y, money(spend.sumOf { it.second })),
            )
        }
    }
    items(v.fills.take(20), key = { "f-${it.id}" }) { f ->
        Row(
            Modifier.fillMaxWidth().clickable(onClickLabel = stringResource(R.string.garage_edit_fill_up)) { open(f.id) }.padding(vertical = 6.dp).scaleUp("fill-${f.id}"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.LocalGasStation, null, tint = if (f.fullTank) DA.sky else DA.muted)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("${typed(f.litres)} L · ${money(f.cost)}", style = MaterialTheme.typography.titleSmall)
                Text("${dayText(f.epochDay)} · ${formatOdometer(f.odometerM, miles)}${if (f.fullTank) "" else " · top-up"}", style = MaterialTheme.typography.bodySmall, color = DA.muted)
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.rides(v: VehicleView, miles: Boolean, nav: Nav) {
    val stats = v.rideStats ?: return
    item("rides-h") { SectionHeader(stringResource(R.string.garage_rides), modifier = Modifier.slideUp("rides-h")) }
    item("ride-tiles") {
        TileRow {
            StatTile("${stats.rides}", stringResource(R.string.garage_rides_label), Modifier.weight(1f).scaleUp("v-rides"))
            StatTile(formatDistance(stats.meters, miles), formatDuration(stats.seconds.toInt()), Modifier.weight(1f).scaleUp("v-km"), accent = DA.volt)
        }
    }
    stats.longest?.let { longest ->
        item("v-longest") {
            DACard(Modifier.fillMaxWidth().scaleUp("v-longest"), onClick = { nav.sessionDetail(longest.sessionId) }) {
                Text(stringResource(R.string.garage_longest_ride), style = Eyebrow)
                Text(formatDistance(longest.meters, miles), style = MaterialTheme.typography.titleLarge, color = DA.sunrise)
                Text(dayText(longest.epochDay), style = MaterialTheme.typography.bodySmall, color = DA.muted)
            }
        }
    }
}

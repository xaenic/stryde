package com.dailyactive.ui.garage

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dailyactive.AppGraph
import com.dailyactive.domain.DueState
import com.dailyactive.domain.VehicleKind
import com.dailyactive.garage.GarageSnapshot
import com.dailyactive.garage.snapshot
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.theme.DA
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class GarageViewModel(graph: AppGraph) : ViewModel() {
    val state: StateFlow<GarageSnapshot> =
        graph.garage.snapshot().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GarageSnapshot())
}

/** The garage, shared by every garage screen and card (one ViewModel per back-stack entry). */
@Composable
fun rememberGarage(): GarageSnapshot {
    val vm = graphViewModel(key = "garage") { GarageViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    return state
}

/** Money in the phone's currency. There's no currency setting: fill-ups are in whatever you pay in. */
fun money(amount: Double): String = NumberFormat.getCurrencyInstance().format(amount)

/** Plain number for a text field: "4.5", never "4.50000001". */
fun typed(value: Double?, decimals: Int = 2): String =
    value?.let { String.format(java.util.Locale.US, "%.${decimals}f", it).trimEnd('0').trimEnd('.') } ?: ""

val dayFormat: DateTimeFormatter get() = com.dailyactive.ui.i18n.localDate("d MMM yyyy")
fun dayText(epochDay: Long): String = LocalDate.ofEpochDay(epochDay).format(dayFormat)

fun vehicleIcon(kind: VehicleKind): ImageVector = when (kind) {
    VehicleKind.Motorcycle -> Icons.Rounded.TwoWheeler
    VehicleKind.Bicycle -> Icons.AutoMirrored.Rounded.DirectionsBike
    VehicleKind.Car -> Icons.Rounded.DirectionsCar
    VehicleKind.Other -> Icons.Rounded.Build
}

fun dueColor(state: DueState): Color = when (state) {
    DueState.Ok -> DA.good
    DueState.DueSoon -> DA.sunrise
    DueState.Overdue -> DA.bad
}

fun dueLabel(state: DueState): String = when (state) {
    DueState.Ok -> appString(R.string.action_ok)
    DueState.DueSoon -> appString(R.string.garage_due_soon)
    DueState.Overdue -> appString(R.string.garage_overdue)
}

/** Back arrow, title and optional actions: the header every garage sub-screen shares. */
@Composable
fun GarageTopBar(title: String, onBack: () -> Unit, actions: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1)
        actions()
    }
}

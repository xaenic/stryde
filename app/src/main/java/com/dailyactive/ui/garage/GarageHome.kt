package com.dailyactive.ui.garage

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.dailyactive.domain.DueState
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.pop

/** Home card, shown only when a service is due or gear should be retired. */
@Composable
fun GarageHomeCard(nav: Nav, modifier: Modifier = Modifier) {
    val garage = rememberGarage()
    val alerts = garage.alerts
    if (alerts.isEmpty()) return
    val worst = alerts.first().state
    val color = dueColor(worst)
    val target = alerts.mapNotNull { it.vehicleId }.distinct().singleOrNull()
        ?.takeIf { alerts.all { a -> a.vehicleId == it } }
    DACard(modifier.fillMaxWidth(), onClick = { nav.to(if (target != null) Routes.Vehicle(target) else Routes.Garage) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(color.copy(alpha = 0.16f)).pop(alerts.size), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Build, null, tint = color)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(if (worst == DueState.Overdue) stringResource(R.string.garage_alert_overdue) else stringResource(R.string.garage_alert_due_soon), style = Eyebrow, color = color)
                alerts.take(3).forEach { a ->
                    Text("${a.title} · ${a.body}", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                }
                if (alerts.size > 3) Text(stringResource(R.string.garage_and_more, alerts.size - 3), style = MaterialTheme.typography.bodySmall, color = DA.muted)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = DA.muted)
        }
    }
}

/** Settings entry into the garage, with a one-line summary. */
@Composable
fun GarageSettingsEntry(nav: Nav, modifier: Modifier = Modifier) {
    val garage = rememberGarage()
    DACard(modifier.fillMaxWidth(), onClick = { nav.to(Routes.Garage) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape).background(DA.sunrise.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.TwoWheeler, null, tint = DA.sunrise)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(stringResource(R.string.garage_title_and_gear), style = MaterialTheme.typography.titleMedium)
                val v = garage.vehicles.count { !it.vehicle.archived }
                val g = garage.gear.count { !it.gear.retired }
                Text(
                    if (garage.isEmpty) stringResource(R.string.garage_entry_body)
                    else pluralStringResource(R.plurals.garage_vehicle_gear_summary, v, v, g),
                    style = MaterialTheme.typography.bodySmall, color = DA.muted,
                )
            }
            if (garage.alerts.isNotEmpty()) StatusPill(garage.alerts.first().state, "${garage.alerts.size}")
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = DA.muted)
        }
    }
}

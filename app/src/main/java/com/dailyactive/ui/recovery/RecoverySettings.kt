package com.dailyactive.ui.recovery

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.settings.Group
import com.dailyactive.ui.theme.DA

/** Settings → Recovery: the water goal and reminders, the sleep log and the readiness explainer. */
@Composable
fun RecoverySettings(nav: Nav, modifier: Modifier = Modifier) {
    Group("Recovery", modifier) {
        TextButton({ nav.to(Routes.Hydration) }, Modifier.fillMaxWidth()) { Text("Water goal and reminders", color = DA.volt) }
        TextButton({ nav.to(Routes.Sleep) }, Modifier.fillMaxWidth()) { Text("Sleep log", color = DA.volt) }
        TextButton({ nav.to(Routes.Recovery) }, Modifier.fillMaxWidth()) { Text("How readiness works", color = DA.volt) }
    }
}

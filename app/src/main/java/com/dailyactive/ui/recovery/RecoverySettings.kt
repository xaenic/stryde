package com.dailyactive.ui.recovery

import androidx.compose.ui.res.stringResource
import com.dailyactive.R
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
    Group(stringResource(R.string.rec_recovery), modifier) {
        TextButton({ nav.to(Routes.Hydration) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.rec_water_goal_and_reminders), color = DA.volt) }
        TextButton({ nav.to(Routes.Sleep) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.rec_sleep_log), color = DA.volt) }
        TextButton({ nav.to(Routes.Recovery) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.rec_how_readiness_works), color = DA.volt) }
    }
}

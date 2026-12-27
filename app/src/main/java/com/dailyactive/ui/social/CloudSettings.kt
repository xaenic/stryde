package com.dailyactive.ui.social

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.cloud.SyncStatus
import com.dailyactive.data.Session
import com.dailyactive.ui.appGraph
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.nav.Routes
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun CloudSettings(nav: Nav) {
    val cloud = appGraph().cloud
    val configuration by cloud.configuration.collectAsStateWithLifecycle()
    if (configuration == null) return
    val account by cloud.account.collectAsStateWithLifecycle()
    val status by cloud.status.collectAsStateWithLifecycle()
    DACard(Modifier.fillMaxWidth().scaleUp("cloud-settings"), onClick = { nav.to(Routes.Cloud()) }) {
        Text(stringResource(R.string.social_cloud_friends), style = MaterialTheme.typography.titleMedium)
        Text(cloudStatus(account != null, status), color = DA.muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun SessionCloudSharing(session: Session?) {
    val cloud = appGraph().cloud
    val configuration by cloud.configuration.collectAsStateWithLifecycle()
    if (session == null || configuration == null) return
    val scope = rememberCoroutineScope()
    val privacy = remember(session.id, session.createdAt) { cloud.sharing(session) }
    val share by privacy.collectAsStateWithLifecycle(initialValue = null)
    var saving by remember(session.id) { mutableStateOf(false) }
    var error by remember(session.id) { mutableStateOf<String?>(null) }
    DACard(Modifier.fillMaxWidth().scaleUp("sharing-${session.id}")) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.social_share_with_friends), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.social_share_activity_body), color = DA.muted, style = MaterialTheme.typography.bodySmall)
            }
            Switch(
                checked = share != 0L,
                enabled = !saving,
                onCheckedChange = { enabled ->
                    saving = true
                    error = null
                    scope.launch {
                        try {
                            cloud.share(session, enabled)
                        } catch (failure: CancellationException) {
                            throw failure
                        } catch (failure: Exception) {
                            error = failure.cloudMessage()
                        } finally {
                            saving = false
                        }
                    }
                },
                modifier = Modifier.pop(share != 0L),
                colors = com.dailyactive.ui.theme.daSwitchColors(),
            )
        }
        error?.let { Text(it, color = DA.sunrise, style = MaterialTheme.typography.bodySmall) }
    }
}

internal fun cloudStatus(signedIn: Boolean, status: SyncStatus): String = if (!signedIn) {
    appString(R.string.social_cloud_body)
} else when (status) {
    SyncStatus.Waiting -> appString(R.string.social_waiting)
    SyncStatus.Syncing -> appString(R.string.social_syncing)
    SyncStatus.Retry -> appString(R.string.social_sync_delayed)
    is SyncStatus.UpToDate -> appString(R.string.social_last_synced, com.dailyactive.ui.i18n.localDate("MMM d, HH:mm")
        .withZone(ZoneId.systemDefault()).format(status.at))
}

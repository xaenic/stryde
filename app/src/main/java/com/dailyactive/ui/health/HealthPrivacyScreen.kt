package com.dailyactive.ui.health

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.Eyebrow
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp

private val sections get() = listOf(
    appString(R.string.health_what_stryde_reads) to appString(R.string.health_privacy_reads),
    appString(R.string.health_why) to appString(R.string.health_privacy_why),
    appString(R.string.health_what_stryde_writes) to appString(R.string.health_privacy_writes),
    appString(R.string.health_where_it_goes) to appString(R.string.health_privacy_where),
    appString(R.string.health_your_control) to appString(R.string.health_privacy_control),
)

/** The privacy policy Health Connect links to from Stryde's permission screen. */
@Composable
fun HealthPrivacyScreen(onClose: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = DA.bg) {
        LazyColumn(
            Modifier.fillMaxSize().safeDrawingPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item("bar") {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_close)) }
                }
            }
            item("title") {
                androidx.compose.foundation.layout.Column(Modifier.slideUp("privacy-title")) {
                    Text(stringResource(R.string.rec_health_connect_eyebrow), style = Eyebrow)
                    Text(stringResource(R.string.health_privacy_title), style = MaterialTheme.typography.headlineMedium)
                }
            }
            sections.forEachIndexed { i, (title, body) ->
                item(title) {
                    DACard(Modifier.fillMaxWidth().scaleUp("privacy-$i")) {
                        Text(title, style = MaterialTheme.typography.titleMedium, color = DA.volt)
                        Spacer(Modifier.height(4.dp))
                        Text(body, style = MaterialTheme.typography.bodyMedium, color = DA.text2)
                    }
                }
            }
        }
    }
}

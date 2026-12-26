package com.dailyactive.ui.health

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

private val sections = listOf(
    "What Stryde reads" to "Workouts (exercise sessions) with their distance, active calories, elevation gained, heart rate and route; your resting heart rate; and today's steps. Only the kinds you allow are read.",
    "Why" to "To log workouts recorded by your watch or another app as Stryde sessions, so they count toward your streaks and goals, to show heart rate on a session, and to show today's steps.",
    "What Stryde writes" to "Sessions you log or track in Stryde, as exercise sessions with distance and active calories, so other health apps can see them. You can turn writing, distance and calories off.",
    "Where it goes" to "Nowhere else. Stryde has no account and no server: what it reads is stored only in the app on this phone. It isn't sold, shared, or used for ads.",
    "Your control" to "Change or remove Stryde's access at any time in Health Connect, or tap Disconnect in Stryde's settings. Disconnecting keeps the sessions already in Stryde; delete them there if you want them gone.",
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
                    IconButton(onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close") }
                }
            }
            item("title") {
                androidx.compose.foundation.layout.Column(Modifier.slideUp("privacy-title")) {
                    Text("HEALTH CONNECT", style = Eyebrow)
                    Text("How Stryde uses your health data", style = MaterialTheme.typography.headlineMedium)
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

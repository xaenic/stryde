package com.dailyactive.health

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.dailyactive.ui.health.HealthPrivacyScreen
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.ui.theme.DailyActiveTheme
import com.dailyactive.ui.theme.appearanceChoice

/**
 * Health Connect opens this when someone taps "Read privacy policy" on Stryde's permission screen
 * (ACTION_SHOW_PERMISSIONS_RATIONALE), and on Android 14+ from Settings through the
 * VIEW_PERMISSION_USAGE activity-alias in the manifest. Health Connect refuses to show the
 * permission dialog to apps without it.
 */
class HealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val settings = (application as com.dailyactive.DailyActiveApp).graph.settings.settings
        setContent {
            val loaded by settings.collectAsStateWithLifecycle<com.dailyactive.data.AppSettings?>(null)
            DailyActiveTheme(appearance = loaded?.appearanceChoice()) {
                com.dailyactive.ui.theme.SystemBarsFollowTheme()
                HealthPrivacyScreen(onClose = { finish() })
            }
        }
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.dailyactive.platform.AppLanguage.wrap(newBase))
    }
}

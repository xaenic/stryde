package com.dailyactive.health

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.dailyactive.ui.health.HealthPrivacyScreen
import com.dailyactive.ui.theme.DailyActiveTheme

/**
 * Health Connect opens this when someone taps "Read privacy policy" on Stryde's permission screen
 * (ACTION_SHOW_PERMISSIONS_RATIONALE), and on Android 14+ from Settings through the
 * VIEW_PERMISSION_USAGE activity-alias in the manifest. Health Connect refuses to show the
 * permission dialog to apps without it.
 */
class HealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            DailyActiveTheme { HealthPrivacyScreen(onClose = { finish() }) }
        }
    }
}

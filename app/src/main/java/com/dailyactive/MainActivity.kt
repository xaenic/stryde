package com.dailyactive

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.AppSettings
import com.dailyactive.ui.nav.AppNav
import com.dailyactive.ui.splash.Intro
import com.dailyactive.ui.splash.SplashOverlay
import com.dailyactive.ui.theme.DailyActiveTheme
import com.dailyactive.ui.theme.appBackground

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = (application as DailyActiveApp).graph
        setContent {
            val settings by graph.settings.settings.collectAsStateWithLifecycle(AppSettings())
            DailyActiveTheme(speed = settings.animationSpeed) {
                var intro by remember { mutableStateOf(!Intro.played) }
                Box(Modifier.fillMaxSize().appBackground()) {
                    AppNav()
                    if (intro) SplashOverlay(onDone = { intro = false })
                }
            }
        }
    }
}

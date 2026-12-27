package com.dailyactive

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.data.AppSettings
import com.dailyactive.platform.LOG_ACTION
import com.dailyactive.platform.LOG_TYPE
import com.dailyactive.platform.LocalLogRequest
import com.dailyactive.platform.LogRequest
import com.dailyactive.ui.nav.AppNav
import com.dailyactive.ui.onboarding.OnboardingHost
import com.dailyactive.ui.splash.Intro
import com.dailyactive.ui.splash.SplashOverlay
import com.dailyactive.ui.theme.DailyActiveTheme
import com.dailyactive.ui.theme.appBackground
import com.dailyactive.ui.theme.appearanceChoice

class MainActivity : ComponentActivity() {
    private var logRequest by mutableStateOf<LogRequest?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        // Light icons from the first frame: the default style follows the phone's light/dark
        // setting, which gave dark icons on Stryde's dark screen when the phone was in light mode.
        // SystemBarsFollowTheme switches to dark icons once a light theme is chosen.
        val transparent = android.graphics.Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(transparent),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(transparent),
        )
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null || savedInstanceState.getBoolean("pendingLogRequest")) handleLogIntent(intent)
        val graph = (application as DailyActiveApp).graph
        com.dailyactive.platform.background.LiveSessionRestore.onAppOpened(this)
        setContent {
            val settings by graph.settings.settings.collectAsStateWithLifecycle(AppSettings())
            val loaded by graph.settings.settings.collectAsStateWithLifecycle<AppSettings?>(null)
            DailyActiveTheme(speed = settings.animationSpeed, appearance = loaded?.appearanceChoice()) {
                var intro by remember { mutableStateOf(!Intro.played) }
                com.dailyactive.ui.theme.SystemBarsFollowTheme(forceDark = intro)
                Box(Modifier.fillMaxSize().appBackground()) {
                    // Today is only built once DataStore says onboarding is done. Before that it
                    // would flash under the tour and take the swipes meant for it.
                    if (loaded?.onboardingDone == true) {
                        CompositionLocalProvider(LocalLogRequest provides logRequest) {
                            AppNav()
                        }
                    }
                    OnboardingHost(introPlaying = intro)
                    // Prompts wait until the welcome tour is over, so they never cover it.
                    if (!intro && loaded?.onboardingDone == true) com.dailyactive.ui.update.UpdatePrompt()
                    if (!intro && loaded?.onboardingDone == true) com.dailyactive.platform.background.BatteryPrompt()
                    if (intro) SplashOverlay(onDone = { intro = false })
                }
            }
        }
    }

    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.dailyactive.platform.AppLanguage.wrap(newBase))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLogIntent(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("pendingLogRequest", logRequest != null)
        super.onSaveInstanceState(outState)
    }

    private fun handleLogIntent(intent: Intent) {
        (application as DailyActiveApp).graph.cloud.receiveGoogleResult(intent)
        if (intent.action == LOG_ACTION) {
            logRequest = LogRequest(intent.getStringExtra(LOG_TYPE)) {
                if (this.intent === intent) logRequest = null
            }
        }
    }
}

package com.dailyactive.platform

import android.app.Activity
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import com.dailyactive.domain.AppLanguages
import java.util.Locale

/**
 * Per-app language. On Android 13+ this is the system's per-app locale (LocaleManager, also
 * reachable from system Settings → Apps → Stryde → Language, declared in res/xml/locales_config).
 * Older versions have no such setting, so the choice is kept in a small SharedPreferences file
 * that is read synchronously in attachBaseContext, before any string is loaded.
 */
object AppLanguage {
    private const val PREFS = "app_language"
    private const val KEY = "tag"

    private val changed = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** Ticks whenever the app's language changes, so cached display text can be rebuilt. */
    val changes: kotlinx.coroutines.flow.Flow<Int> get() = changed

    /** Call from Application.onConfigurationChanged and after a language switch. */
    fun notifyChanged() {
        changed.value++
    }

    /** The chosen language tag, or "" to follow the system. */
    fun current(context: Context): String {
        if (Build.VERSION.SDK_INT >= 33) {
            val locales = runCatching { context.getSystemService(LocaleManager::class.java)?.applicationLocales }.getOrNull()
            return if (locales == null || locales.isEmpty) "" else AppLanguages.normalize(locales[0].toLanguageTag())
        }
        return AppLanguages.normalize(prefs(context).getString(KEY, "") ?: "")
    }

    /** Switches the app's language; the activity is recreated so every screen reloads its strings. */
    fun set(activity: Activity, tag: String) {
        val clean = AppLanguages.normalize(tag)
        if (Build.VERSION.SDK_INT >= 33) {
            val manager = activity.getSystemService(LocaleManager::class.java) ?: return
            // The system recreates the activity itself when the locale changes.
            manager.applicationLocales = if (clean.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(clean)
        } else {
            prefs(activity).edit().putString(KEY, clean).commit()
            val locale = if (clean.isEmpty()) systemLocale() else localeFor(clean)
            Locale.setDefault(locale)
            // Text built outside composition reads the application's resources: switch them too.
            val app = activity.applicationContext.resources
            @Suppress("DEPRECATION")
            app.updateConfiguration(Configuration(app.configuration).apply { setLocales(LocaleList(locale)) }, app.displayMetrics)
            notifyChanged()
            activity.recreate()
        }
    }

    /** Wraps [base] in the chosen locale on Android 12 and older; a no-op on 13+, where the system does it. */
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = AppLanguages.normalize(prefs(base).getString(KEY, "") ?: "")
        if (tag.isEmpty()) return base
        val locale = localeFor(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration).apply { setLocales(LocaleList(locale)) }
        return base.createConfigurationContext(config)
    }

    private fun systemLocale(): Locale = android.content.res.Resources.getSystem().configuration.locales[0]

    private fun localeFor(tag: String): Locale = if (tag.isEmpty()) Locale.getDefault() else Locale.forLanguageTag(tag)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

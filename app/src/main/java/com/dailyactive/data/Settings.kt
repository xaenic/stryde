package com.dailyactive.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable

@Serializable
data class AppSettings(
    val name: String = "",
    /** Animation duration multiplier: 0 = off, 0.5, 1, 1.5. */
    val animationSpeed: Float = 1f,
    val useMiles: Boolean = false,
    /** A day is active once its countable sessions reach this many minutes. */
    val activeDayMinutes: Int = 20,
    val weeklyGoalDays: Int = 4,
    val weeklyGoalMinutes: Int = 150,
    val yearGoalDays: Int = 200,
    val yearGoalKm: Int = 1000,
    /** The year the goals and stats are about. */
    val goalYear: Int = 2027,
    val dailyReminderEnabled: Boolean = false,
    val dailyReminderMinute: Int = 9 * 60,
    /** Daily reminder follows your usual workout time and skips days you were already active. */
    val smartDailyReminder: Boolean = false,
    val streakReminderEnabled: Boolean = false,
    val streakReminderMinute: Int = 19 * 60 + 30,
    /** Sunday-evening recap of the week; off until the user turns it on. */
    val weeklySummaryEnabled: Boolean = false,
    val weeklySummaryMinute: Int = 19 * 60,
    /** False until the first-launch onboarding is finished. */
    val onboardingDone: Boolean = false,
    val stepGoal: Int = 8_000,
    val hapticsEnabled: Boolean = true,
    /** Settings → Appearance: a ThemeMode id ("dark", "amoled", "light", "system"). */
    val theme: String = "dark",
    /** An Accent id; volt is the brand colour. */
    val accent: String = "volt",
)

private val Context.store by preferencesDataStore("settings")

class SettingsRepository(private val context: Context) {
    private object K {
        val name = stringPreferencesKey("name")
        val speed = floatPreferencesKey("animation_speed")
        val miles = booleanPreferencesKey("use_miles")
        val activeMin = intPreferencesKey("active_day_minutes")
        val weekDays = intPreferencesKey("weekly_goal_days")
        val weekMin = intPreferencesKey("weekly_goal_minutes")
        val yearDays = intPreferencesKey("year_goal_days")
        val yearKm = intPreferencesKey("year_goal_km")
        val year = intPreferencesKey("goal_year")
        val dailyReminderEnabled = booleanPreferencesKey("daily_reminder_enabled")
        val dailyReminderMinute = intPreferencesKey("daily_reminder_minute")
        val smartDailyReminder = booleanPreferencesKey("smart_daily_reminder")
        val streakReminderEnabled = booleanPreferencesKey("streak_reminder_enabled")
        val streakReminderMinute = intPreferencesKey("streak_reminder_minute")
        val weeklySummaryEnabled = booleanPreferencesKey("weekly_summary_enabled")
        val weeklySummaryMinute = intPreferencesKey("weekly_summary_minute")
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val stepGoal = intPreferencesKey("step_goal")
        val haptics = booleanPreferencesKey("haptics_enabled")
        val theme = stringPreferencesKey("theme")
        val accent = stringPreferencesKey("accent")
    }

    val settings: Flow<AppSettings> = context.store.data.map { it.toSettings() }

    private fun Preferences.toSettings() = AppSettings().let { d ->
        AppSettings(
            name = this[K.name] ?: d.name,
            animationSpeed = this[K.speed] ?: d.animationSpeed,
            useMiles = this[K.miles] ?: d.useMiles,
            activeDayMinutes = this[K.activeMin] ?: d.activeDayMinutes,
            weeklyGoalDays = this[K.weekDays] ?: d.weeklyGoalDays,
            weeklyGoalMinutes = this[K.weekMin] ?: d.weeklyGoalMinutes,
            yearGoalDays = this[K.yearDays] ?: d.yearGoalDays,
            yearGoalKm = this[K.yearKm] ?: d.yearGoalKm,
            goalYear = this[K.year] ?: d.goalYear,
            dailyReminderEnabled = this[K.dailyReminderEnabled] ?: d.dailyReminderEnabled,
            dailyReminderMinute = this[K.dailyReminderMinute] ?: d.dailyReminderMinute,
            smartDailyReminder = this[K.smartDailyReminder] ?: d.smartDailyReminder,
            streakReminderEnabled = this[K.streakReminderEnabled] ?: d.streakReminderEnabled,
            streakReminderMinute = this[K.streakReminderMinute] ?: d.streakReminderMinute,
            weeklySummaryEnabled = this[K.weeklySummaryEnabled] ?: d.weeklySummaryEnabled,
            weeklySummaryMinute = this[K.weeklySummaryMinute] ?: d.weeklySummaryMinute,
            onboardingDone = this[K.onboardingDone] ?: d.onboardingDone,
            stepGoal = this[K.stepGoal] ?: d.stepGoal,
            hapticsEnabled = this[K.haptics] ?: d.hapticsEnabled,
            theme = this[K.theme] ?: d.theme,
            accent = this[K.accent] ?: d.accent,
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.store.edit { p ->
            val s = transform(p.toSettings())
            p[K.name] = s.name
            p[K.speed] = s.animationSpeed
            p[K.miles] = s.useMiles
            p[K.activeMin] = s.activeDayMinutes
            p[K.weekDays] = s.weeklyGoalDays
            p[K.weekMin] = s.weeklyGoalMinutes
            p[K.yearDays] = s.yearGoalDays
            p[K.yearKm] = s.yearGoalKm
            p[K.year] = s.goalYear
            p[K.dailyReminderEnabled] = s.dailyReminderEnabled
            p[K.dailyReminderMinute] = s.dailyReminderMinute
            p[K.smartDailyReminder] = s.smartDailyReminder
            p[K.streakReminderEnabled] = s.streakReminderEnabled
            p[K.streakReminderMinute] = s.streakReminderMinute
            p[K.weeklySummaryEnabled] = s.weeklySummaryEnabled
            p[K.weeklySummaryMinute] = s.weeklySummaryMinute
            p[K.onboardingDone] = s.onboardingDone
            p[K.stepGoal] = s.stepGoal
            p[K.haptics] = s.hapticsEnabled
            p[K.theme] = s.theme
            p[K.accent] = s.accent
        }
    }
}

package com.dailyactive.ui.i18n

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes

/**
 * Strings for code that runs outside composition: click handlers, list builders, view models,
 * notifications. Composables use stringResource so they recompose on a language change; this
 * reads the application's resources, which follow the per-app language (see AppLanguage).
 */
object AppStrings {
    internal lateinit var context: Context

    internal val app: Context? get() = if (::context.isInitialized) context else null

    fun install(app: Context) {
        context = app
    }
}

fun appString(@StringRes id: Int): String = AppStrings.context.getString(id)

fun appString(@StringRes id: Int, vararg args: Any?): String = AppStrings.context.getString(id, *args)

fun appPlural(@PluralsRes id: Int, count: Int, vararg args: Any?): String =
    AppStrings.context.resources.getQuantityString(id, count, *args)

/** A built-in activity type's name in the app language (res/values/strings_types.xml). */
fun builtInTypeName(context: Context, id: String): String? = when (id) {
    "hiking" -> com.dailyactive.R.string.type_hiking
    "jogging" -> com.dailyactive.R.string.type_jogging
    "motorcycle" -> com.dailyactive.R.string.type_motorcycle
    "walking" -> com.dailyactive.R.string.type_walking
    "cycling" -> com.dailyactive.R.string.type_cycling
    "gym" -> com.dailyactive.R.string.type_gym
    "swimming" -> com.dailyactive.R.string.type_swimming
    else -> null
}?.let(context::getString)

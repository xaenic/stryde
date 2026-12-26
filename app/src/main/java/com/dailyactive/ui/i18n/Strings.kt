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

    fun install(app: Context) {
        context = app
    }
}

fun appString(@StringRes id: Int): String = AppStrings.context.getString(id)

fun appString(@StringRes id: Int, vararg args: Any?): String = AppStrings.context.getString(id, *args)

fun appPlural(@PluralsRes id: Int, count: Int, vararg args: Any?): String =
    AppStrings.context.resources.getQuantityString(id, count, *args)

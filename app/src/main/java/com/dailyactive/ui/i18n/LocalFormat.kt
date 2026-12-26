package com.dailyactive.ui.i18n

import android.text.format.DateFormat
import com.dailyactive.domain.dateSkeleton
import com.dailyactive.domain.keepsDesignedPattern
import java.text.NumberFormat
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A date formatter for [pattern] in the current language. English uses [pattern] as written;
 * Filipino and Spanish get the same fields in their own order and wording
 * ("Saturday, 26 December" → "sábado, 26 de diciembre"). Build it where it's used, not in a
 * top-level val, so a language change is picked up.
 */
fun localDate(pattern: String): DateTimeFormatter {
    val locale = Locale.getDefault()
    if (keepsDesignedPattern(locale.language)) return DateTimeFormatter.ofPattern(pattern, locale)
    val best = runCatching { DateFormat.getBestDateTimePattern(locale, dateSkeleton(pattern)) }.getOrNull() ?: pattern
    return DateTimeFormatter.ofPattern(best, locale)
}

/** A number with the current language's separators ("1,234.5" or "1.234,5"). */
fun localNumber(value: Double, maxDecimals: Int = 1, minDecimals: Int = 0): String =
    NumberFormat.getNumberInstance(Locale.getDefault()).apply {
        maximumFractionDigits = maxDecimals
        minimumFractionDigits = minDecimals
    }.format(value)

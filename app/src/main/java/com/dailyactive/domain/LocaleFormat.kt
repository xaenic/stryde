package com.dailyactive.domain

/**
 * The skeleton of a date pattern: its fields without punctuation or literals, as Android's
 * DateFormat.getBestDateTimePattern expects ("EEEE, d MMMM" → "EEEEdMMMM").
 */
fun dateSkeleton(pattern: String): String {
    val out = StringBuilder()
    var quoted = false
    for (c in pattern) {
        when {
            c == '\'' -> quoted = !quoted
            !quoted && c.isLetter() -> out.append(c)
        }
    }
    return out.toString()
}

/** English keeps the patterns Stryde was designed with; other languages reorder to their own style. */
fun keepsDesignedPattern(language: String): Boolean = language.isEmpty() || language == "en"

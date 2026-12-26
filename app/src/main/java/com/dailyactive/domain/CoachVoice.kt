package com.dailyactive.domain

/**
 * The language the voice coach speaks: the explicit choice ([choiceTag], "" for "app language"),
 * else the app's language, else the phone's when Stryde is translated into it, else English.
 */
fun coachVoiceTag(choiceTag: String, appTag: String, systemTag: String): String =
    AppLanguages.normalize(choiceTag)
        .ifEmpty { AppLanguages.normalize(appTag) }
        .ifEmpty { AppLanguages.normalize(systemTag) }
        .ifEmpty { "en" }

/**
 * Which language to actually speak, given the offline voices installed ([installed] as normalized
 * tags): the wanted one, else English rather than silence, else nothing.
 */
fun spokenCoachLanguage(wanted: String, installed: Set<String>): String? = when {
    wanted in installed -> wanted
    "en" in installed -> "en"
    else -> null
}

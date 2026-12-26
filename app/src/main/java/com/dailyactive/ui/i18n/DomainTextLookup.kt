package com.dailyactive.ui.i18n

import com.dailyactive.domain.DomainText
import java.util.concurrent.ConcurrentHashMap

private val ids = ConcurrentHashMap<String, Int>()

/** [english] domain text in the app language (see [DomainText]); unchanged when there's no translation. */
fun tr(english: String): String {
    val app = AppStrings.app ?: return english
    if (english.isBlank() || app.resources.configuration.locales[0].language == "en") return english
    val (name, numbers) = DomainText.key(english)
    // getIdentifier is slow, so each name is resolved once. 0 means "no translation".
    @Suppress("DiscouragedApi")
    val id = ids.getOrPut(name) { app.resources.getIdentifier(name, "string", app.packageName) }
    if (id == 0) return english
    return runCatching { app.getString(id, *numbers.toTypedArray()) }.getOrDefault(english)
}

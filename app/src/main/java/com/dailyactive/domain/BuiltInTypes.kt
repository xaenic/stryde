package com.dailyactive.domain

import com.dailyactive.data.ActivityType

/** Seeded on first launch. Ids are stable: never rename one, sessions point at it. */
object BuiltInTypes {
    val hiking = ActivityType("hiking", "Hiking", icon = "hiking", color = 0xFF7BD88F, builtIn = true, sortOrder = 0)
    val jogging = ActivityType("jogging", "Jogging", icon = "jogging", color = 0xFFC4F24A, builtIn = true, sortOrder = 1)
    val motorcycle = ActivityType(
        "motorcycle", "Motorcycle ride", icon = "motorcycle", color = 0xFFFF8A3D,
        countsAsActive = false, builtIn = true, sortOrder = 2,
    )
    val walking = ActivityType("walking", "Walking", icon = "walking", color = 0xFF4AC8F2, enabled = false, builtIn = true, sortOrder = 3)
    val cycling = ActivityType("cycling", "Cycling", icon = "cycling", color = 0xFFFFD23F, enabled = false, builtIn = true, sortOrder = 4)
    val gym = ActivityType("gym", "Gym", icon = "gym", color = 0xFFB18CFF, tracksDistance = false, enabled = false, builtIn = true, sortOrder = 5)
    val swimming = ActivityType("swimming", "Swimming", icon = "swimming", color = 0xFF3D8BFF, enabled = false, builtIn = true, sortOrder = 6)

    val all = listOf(hiking, jogging, motorcycle, walking, cycling, gym, swimming)
}

/** The English name a built-in type ships with, or null for custom types. */
fun builtInDefaultName(id: String): String? = BuiltInTypes.all.firstOrNull { it.id == id }?.name

/** Shows an unrenamed built-in type under its [localized] name; anything the user renamed stays as typed. */
fun localizeBuiltInName(type: ActivityType, localized: (String) -> String?): ActivityType {
    if (!type.builtIn || type.name != builtInDefaultName(type.id)) return type
    val name = localized(type.id)?.takeIf { it.isNotBlank() } ?: return type
    return type.copy(name = name)
}

/** The reverse of [localizeBuiltInName] before saving, so the database keeps the language-neutral default. */
fun storeBuiltInName(type: ActivityType, localized: (String) -> String?): ActivityType {
    val default = builtInDefaultName(type.id) ?: return type
    if (!type.builtIn || type.name == default) return type
    return if (type.name == localized(type.id)) type.copy(name = default) else type
}

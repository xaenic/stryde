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

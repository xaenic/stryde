package com.dailyactive.domain

/**
 * Colours a user can give an activity type. Stored as ARGB longs in ActivityType.color, like the
 * built-ins. All are bright mid-tones that read on the dark surfaces and sit next to volt, sunrise
 * and sky without clashing; the first seven are the built-in types' own colours.
 */
object TypeSwatches {
    val all: List<Long> = listOf(
        0xFFC4F24A, // volt
        0xFF7BD88F, // fern
        0xFF4AC8F2, // sky
        0xFF3D8BFF, // lake
        0xFFB18CFF, // dusk
        0xFFFFD23F, // sun
        0xFFFF8A3D, // sunrise
        0xFFFF5A36, // ember
        0xFFFF7EB6, // blossom
        0xFF3DDCC0, // lagoon
        0xFFE8C07D, // sand
        0xFF8C9EFF, // periwinkle
    )
}

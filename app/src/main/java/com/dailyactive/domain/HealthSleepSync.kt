package com.dailyactive.domain

/** How far back each sleep import reads. Records are keyed by id, so overlapping reads are harmless. */
const val SLEEP_IMPORT_DAYS = 30L

/**
 * Health Connect refuses reads from a background worker without the background permission, so a
 * worker needs both; in the foreground the sleep permission is enough.
 */
fun canImportSleep(granted: Set<String>, sleepPermission: String, backgroundPermission: String, background: Boolean): Boolean =
    sleepPermission in granted && (!background || backgroundPermission in granted)

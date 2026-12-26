package com.dailyactive.wear

import android.util.Log

/** Runs a best-effort platform call (tiles, Health Services, Data Layer): a failure is logged, never fatal. */
inline fun quietly(what: String, block: () -> Unit) {
    try {
        block()
    } catch (e: Exception) {
        Log.w("StrydeWear", "$what failed", e)
    }
}

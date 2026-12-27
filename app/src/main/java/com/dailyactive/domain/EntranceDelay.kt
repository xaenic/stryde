package com.dailyactive.domain

/** Keep the last items in long grids from waiting more than six beats. */
fun entranceDelay(index: Int, stepMs: Int): Int = index.coerceIn(0, 6) * stepMs

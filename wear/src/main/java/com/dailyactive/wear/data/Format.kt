package com.dailyactive.wear.data

import java.util.Locale
import kotlin.math.roundToInt

/** Watch-side display formatting. Values are stored in meters and seconds, like the phone. */
object WearFormat {
    private const val METERS_PER_MILE = 1609.344

    /** 754 -> "12:34", 3723 -> "1:02:03". */
    fun clock(seconds: Long): String {
        val s = seconds.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec) else String.format(Locale.US, "%d:%02d", m, sec)
    }

    /** For ambient mode, which redraws about once a minute: no seconds. */
    fun minutes(seconds: Long): String {
        val m = seconds.coerceAtLeast(0) / 60
        return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
    }

    fun distance(meters: Double, miles: Boolean): String {
        val v = if (miles) meters / METERS_PER_MILE else meters / 1000.0
        return String.format(Locale.US, "%.2f %s", v, if (miles) "mi" else "km")
    }

    /** Minutes per km (or mile), e.g. 5'32". Null while there's too little distance to be meaningful. */
    fun pace(seconds: Long, meters: Double, miles: Boolean): String? {
        if (meters < 50 || seconds <= 0) return null
        val unit = if (miles) METERS_PER_MILE else 1000.0
        val perUnit = (seconds / (meters / unit)).roundToInt()
        if (perUnit >= 100 * 60) return null
        return String.format(Locale.US, "%d'%02d\" /%s", perUnit / 60, perUnit % 60, if (miles) "mi" else "km")
    }
}

/** Running heart-rate stats from Health Services samples. Ignores 0 and implausible readings. */
data class HrStats(val count: Int = 0, val sum: Long = 0, val max: Int = 0, val latest: Int? = null) {
    fun add(bpm: Double): HrStats {
        val v = bpm.roundToInt()
        if (v !in 30..240) return this
        return HrStats(count + 1, sum + v, maxOf(max, v), v)
    }

    val average: Int? get() = if (count == 0) null else (sum.toDouble() / count).roundToInt()
    val maximum: Int? get() = if (count == 0) null else max
}

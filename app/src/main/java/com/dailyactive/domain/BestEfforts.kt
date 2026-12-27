package com.dailyactive.domain

/** The distances a session's best efforts are timed over. Where a [PrKind] covers one, it's [record]. */
enum class EffortDistance(val meters: Double, val record: PrKind? = null) {
    M400(400.0),
    K1(PrKind.Fastest1k.meters!!, PrKind.Fastest1k),
    Mile(PrKind.FastestMile.meters!!, PrKind.FastestMile),
    K5(PrKind.Fastest5k.meters!!, PrKind.Fastest5k),
    K10(PrKind.Fastest10k.meters!!, PrKind.Fastest10k),
    Half(PrKind.FastestHalf.meters!!, PrKind.FastestHalf),
    Marathon(PrKind.FastestMarathon.meters!!, PrKind.FastestMarathon),
}

/** Best efforts apply to GPS runs, walks and hikes (and custom types like them), never to rides. */
fun bestEffortsApply(typeId: String, countsAsActive: Boolean, tracksDistance: Boolean): Boolean =
    countsAsActive && tracksDistance && typeId !in setOf("cycling", "motorcycle")

/** One GPS session's fastest time, in moving seconds, over each distance its track covers. */
data class TrackEfforts(val sessionId: Long, val startAt: Long, val seconds: Map<EffortDistance, Double>)

/** Times every [EffortDistance] within one track, with [bestEffortSeconds] from the records. */
fun trackEfforts(sessionId: Long, startAt: Long, legs: List<GeoLeg>): TrackEfforts {
    val total = legs.sumOf { if (it.meters > 0 && it.seconds >= 0) it.meters else 0.0 }
    val seconds = EffortDistance.entries
        // Skip the scan for distances the whole track can't cover.
        .filter { it.meters <= total + 1e-6 }
        .mapNotNull { d -> bestEffortSeconds(legs, d.meters)?.takeIf { it > 0 }?.let { d to it } }
        .toMap()
    return TrackEfforts(sessionId, startAt, seconds)
}

enum class Medal { Gold, Silver, Bronze }

/**
 * A best effort and where it ranked among the same distance in every earlier GPS session of the
 * type, this one included: [rank] 1 is the fastest of [of] efforts.
 */
data class RankedEffort(val distance: EffortDistance, val seconds: Double, val rank: Int, val of: Int) {
    /** Gold (a PR), silver or bronze for the top three, once there's something to beat. */
    val medal: Medal? get() = if (of < 2) null else when (rank) {
        1 -> Medal.Gold
        2 -> Medal.Silver
        3 -> Medal.Bronze
        else -> null
    }

    /** Seconds per km, or per mile when [miles]. */
    fun pace(miles: Boolean): Double = seconds / fromMeters(distance.meters, miles)
}

/**
 * Ranks [current]'s best efforts against [others], counting only sessions that started before
 * it, as the efforts stood that day. A tie goes to the earlier session, which set the time first.
 * Distances [current] doesn't cover are left out; so are sessions too short for a distance.
 */
fun rankBestEfforts(current: TrackEfforts, others: List<TrackEfforts>): List<RankedEffort> {
    val before = others.filter {
        it.sessionId != current.sessionId &&
            (it.startAt < current.startAt || (it.startAt == current.startAt && it.sessionId < current.sessionId))
    }
    return EffortDistance.entries.mapNotNull { d ->
        val mine = current.seconds[d] ?: return@mapNotNull null
        val times = before.mapNotNull { it.seconds[d] }
        RankedEffort(d, mine, rank = 1 + times.count { it <= mine }, of = times.size + 1)
    }
}

package com.dailyactive.domain

/** How someone is moving, judged from GPS speed alone, so it works with no internet. */
enum class MotionKind(val rank: Int) { WALK(0), RUN(1), CYCLE(2), MOTOR(3) }

private const val WINDOW_MS = 90_000L
private const val MIN_MOVING_MS = 60_000L
private const val MOVING_SPEED = 0.6

/**
 * Watches raw fix speeds (before the per-type fix filter, which would drop a motorcycle's fixes on a
 * jogging recording as impossible) and names the motion of the last 90 seconds. Stops don't count:
 * only time spent moving does, and it needs a full minute of it before it says anything.
 */
class MotionDetector {
    private class Leg(val atMs: Long, val ms: Long, val speed: Double)
    private val legs = ArrayDeque<Leg>()
    private var lastAt: Long? = null

    /** One fix at [timeMs] (elapsed realtime) moving at [speed] m/s. */
    fun add(timeMs: Long, speed: Double) {
        val previous = lastAt
        lastAt = timeMs
        if (previous == null || timeMs <= previous || !speed.isFinite() || speed < 0) return
        // A long gap (GPS lost) only counts as a few seconds, so one fix can't speak for minutes.
        legs.addLast(Leg(timeMs, (timeMs - previous).coerceAtMost(5_000), speed))
        while (legs.isNotEmpty() && timeMs - legs.first().atMs > WINDOW_MS) legs.removeFirst()
    }

    fun reset() {
        legs.clear()
        lastAt = null
    }

    fun kind(): MotionKind? {
        val moving = legs.filter { it.speed >= MOVING_SPEED }.sortedBy { it.speed }
        val total = moving.sumOf { it.ms }
        if (total < MIN_MOVING_MS) return null
        fun percentile(p: Double): Double {
            var seen = 0L
            for (leg in moving) {
                seen += leg.ms
                if (seen >= total * p) return leg.speed
            }
            return moving.last().speed
        }
        return motionFor(median = percentile(0.5), fast = percentile(0.85))
    }
}

/**
 * Speeds in m/s. Cruising at 45 km/h is a motor; a typical 17 km/h or bursts of 25 km/h is a bike;
 * a typical 7.5 km/h or more is a run. Walkers, hikers and runners overlap a little, cyclists and
 * runners barely, which is why [suggestedType] only speaks up for a clear mismatch.
 */
fun motionFor(median: Double, fast: Double): MotionKind = when {
    fast >= 12.5 -> MotionKind.MOTOR
    median >= 4.6 || fast >= 7.0 -> MotionKind.CYCLE
    median >= 2.1 -> MotionKind.RUN
    else -> MotionKind.WALK
}

/** Where a built-in GPS type sits on the walk-to-motor scale; null for anything else (gym, custom types). */
fun motionRank(typeId: String): Int? = when (typeId) {
    "walking", "hiking" -> 0
    "jogging", "running" -> 1
    "cycling" -> 2
    "motorcycle" -> 3
    else -> null
}

/**
 * The type to offer instead of [currentTypeId], or null when it fits. Faster than the type allows is
 * always a mismatch (nobody jogs at 30 km/h). Slower only counts when it's two steps slower, so
 * walking a bike up a hill or a jog's warm-up never nags. Custom types are left alone.
 */
fun suggestedType(currentTypeId: String, motion: MotionKind?, available: Set<String>): String? {
    motion ?: return null
    val rank = motionRank(currentTypeId) ?: return null
    if (motion.rank <= rank && motion.rank > rank - 2) return null
    val candidates = when (motion) {
        MotionKind.WALK -> listOf("walking", "hiking")
        MotionKind.RUN -> listOf("jogging", "running")
        MotionKind.CYCLE -> listOf("cycling")
        MotionKind.MOTOR -> listOf("motorcycle")
    }
    return candidates.firstOrNull { it in available && it != currentTypeId }
}

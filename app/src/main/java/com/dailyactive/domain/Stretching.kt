package com.dailyactive.domain

/**
 * Guided stretching and mobility routines. Stretch and routine ids are stable: the UI maps them to
 * translated names, so never rename one.
 */
data class Stretch(val id: String, val holdSec: Int, val bothSides: Boolean = false)

data class StretchRoutine(val id: String, val stretches: List<Stretch>)

enum class StretchSide { Left, Right }

/** How long each hold lasts compared with the routine's own times. */
enum class HoldLength(val id: String, val scale: Float) {
    Quick("quick", 2f / 3f),
    Standard("standard", 1f),
    Long("long", 1.5f);

    companion object {
        fun of(id: String?): HoldLength = entries.firstOrNull { it.id == id } ?: Standard
    }
}

/** One timed step: [prepSec] to get into position (or switch sides), then [holdSec] holding it. */
data class StretchStep(val stretch: Stretch, val side: StretchSide?, val prepSec: Int, val holdSec: Int) {
    val totalSec get() = prepSec + holdSec
}

object Stretches {
    val calf = Stretch("calf", 30, bothSides = true)
    val quad = Stretch("quad", 30, bothSides = true)
    val hamstring = Stretch("hamstring", 30, bothSides = true)
    val hipFlexor = Stretch("hip-flexor", 30, bothSides = true)
    val figureFour = Stretch("figure-four", 30, bothSides = true)
    val childsPose = Stretch("childs-pose", 40)
    val neck = Stretch("neck", 30)
    val shoulders = Stretch("shoulders", 30)
    val catCow = Stretch("cat-cow", 40)
    val worldsGreatest = Stretch("worlds-greatest", 30, bothSides = true)
    val hipCircles = Stretch("hip-circles", 30)
    val forwardFold = Stretch("forward-fold", 30)
    val spinalTwist = Stretch("spinal-twist", 30, bothSides = true)
    val butterfly = Stretch("butterfly", 40)
    val chestOpener = Stretch("chest-opener", 30)

    val all = listOf(calf, quad, hamstring, hipFlexor, figureFour, childsPose, neck, shoulders, catCow, worldsGreatest, hipCircles, forwardFold, spinalTwist, butterfly, chestOpener)
}

object StretchRoutines {
    val afterRun = StretchRoutine("after-run", with(Stretches) { listOf(calf, quad, hamstring, hipFlexor, figureFour, childsPose) })
    val morning = StretchRoutine("morning", with(Stretches) { listOf(neck, shoulders, catCow, worldsGreatest, hipCircles, forwardFold) })
    val hipsBack = StretchRoutine("hips-back", with(Stretches) { listOf(catCow, childsPose, figureFour, hipFlexor, spinalTwist, butterfly) })
    val afterRide = StretchRoutine("after-ride", with(Stretches) { listOf(neck, shoulders, chestOpener, hipFlexor, quad, forwardFold) })

    val all = listOf(afterRun, morning, hipsBack, afterRide)

    fun of(id: String?): StretchRoutine = all.firstOrNull { it.id == id } ?: afterRun

    /** The routine that suits what was just done: legs after a run or hike, a reset after a ride. */
    fun suggestedAfter(typeId: String?): StretchRoutine = when (typeId) {
        "cycling", "motorcycle" -> afterRide
        "jogging", "hiking", "walking" -> afterRun
        else -> morning
    }
}

/** The first step gives a little longer to get down on the mat than a side switch does. */
const val StretchFirstPrepSec = 8
const val StretchPrepSec = 5

/** Expands [routine] into timed steps, one per side for two-sided stretches. Holds never drop below 10 s. */
fun stretchPlan(routine: StretchRoutine, length: HoldLength = HoldLength.Standard): List<StretchStep> {
    val steps = mutableListOf<StretchStep>()
    routine.stretches.forEach { s ->
        val hold = (s.holdSec * length.scale).let { Math.round(it / 5f) * 5 }.coerceAtLeast(10)
        val sides = if (s.bothSides) listOf(StretchSide.Left, StretchSide.Right) else listOf(null)
        sides.forEach { side ->
            steps += StretchStep(s, side, if (steps.isEmpty()) StretchFirstPrepSec else StretchPrepSec, hold)
        }
    }
    return steps
}

fun planSeconds(plan: List<StretchStep>): Int = plan.sumOf { it.totalSec }

/** Where [positionMs] falls in [plan]. [remainingMs] counts down the current phase (prep or hold). */
data class StretchPosition(
    val index: Int,
    val preparing: Boolean,
    val remainingMs: Long,
    /** 0..1 through the current phase. */
    val phaseFraction: Float,
    val done: Boolean,
)

fun stepStartMs(plan: List<StretchStep>, index: Int): Long =
    plan.take(index.coerceIn(0, plan.size)).sumOf { it.totalSec * 1000L }

fun stretchPosition(plan: List<StretchStep>, positionMs: Long): StretchPosition {
    if (plan.isEmpty()) return StretchPosition(0, false, 0, 1f, done = true)
    var start = 0L
    plan.forEachIndexed { i, step ->
        val prepEnd = start + step.prepSec * 1000L
        val end = prepEnd + step.holdSec * 1000L
        if (positionMs < end) {
            val at = positionMs.coerceAtLeast(start)
            return if (at < prepEnd) {
                StretchPosition(i, true, prepEnd - at, (at - start).toFloat() / (prepEnd - start), done = false)
            } else {
                StretchPosition(i, false, end - at, (at - prepEnd).toFloat() / (end - prepEnd), done = false)
            }
        }
        start = end
    }
    return StretchPosition(plan.lastIndex, false, 0, 1f, done = true)
}

/**
 * A play-through of one routine as plain numbers, so it survives recomposition and saved state.
 * [activeMs] is real time spent stretching (what gets logged); [offsetMs] is how far skipping has
 * moved the routine on, so skipping a stretch doesn't log time that wasn't spent.
 */
data class StretchRun(
    val startedAt: Long,
    val activeMs: Long = 0,
    val offsetMs: Long = 0,
    val runningSince: Long? = startedAt,
) {
    val running get() = runningSince != null

    fun active(now: Long): Long = activeMs + (runningSince?.let { (now - it).coerceAtLeast(0) } ?: 0)

    fun position(now: Long): Long = active(now) + offsetMs

    fun pause(now: Long) = if (running) copy(activeMs = active(now), runningSince = null) else this

    fun resume(now: Long) = if (running) this else copy(runningSince = now)

    /** Jumps to the start of step [index] without counting the jump as time spent. */
    fun seek(plan: List<StretchStep>, index: Int, now: Long): StretchRun {
        val target = stepStartMs(plan, index)
        return copy(offsetMs = target - active(now))
    }

    fun next(plan: List<StretchStep>, now: Long) = seek(plan, stretchPosition(plan, position(now)).index + 1, now)

    /** Back to the start of this step, or to the one before if this one has barely begun. */
    fun previous(plan: List<StretchStep>, now: Long): StretchRun {
        val at = position(now)
        val index = stretchPosition(plan, at).index
        val intoStep = at - stepStartMs(plan, index)
        return seek(plan, if (intoStep < 3_000 && index > 0) index - 1 else index, now)
    }

    /** Whole seconds to log, rounded to the nearest second. */
    fun loggedSeconds(now: Long): Int = ((active(now) + 500) / 1000).toInt()
}

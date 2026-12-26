package com.dailyactive.domain

/** A goal the onboarding steppers change: [step] per tap, clamped to [min]..[max]. */
data class GoalStep(val min: Int, val max: Int, val step: Int) {
    fun plus(value: Int) = (value + step).coerceIn(min, max)
    fun minus(value: Int) = (value - step).coerceIn(min, max)
    fun canPlus(value: Int) = value < max
    fun canMinus(value: Int) = value > min
}

/** The same ranges Settings uses, so onboarding can't set a goal Settings would refuse. */
object OnboardingGoals {
    val activeDayMinutes = GoalStep(5, 240, 5)
    val weeklyDays = GoalStep(1, 7, 1)
    val yearDays = GoalStep(10, 366, 10)
    val stepGoal = GoalStep(1_000, 50_000, 500)
}

/** Picks the enabled flag of each built-in type after onboarding: picked ids on, everything else off. */
fun onboardingEnabled(builtInIds: List<String>, picked: Set<String>): Map<String, Boolean> =
    builtInIds.associateWith { it in picked }

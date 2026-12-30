package com.dailyactive.domain

import com.dailyactive.data.ActivityType
import com.dailyactive.data.CustomChallenge
import com.dailyactive.data.Session
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.ceil
import kotlin.math.roundToInt

/*
 * Challenges people set for themselves, like "100 km in March". A stored [CustomChallenge] becomes
 * an ordinary [Challenge], so progress, status and days left work exactly like the presets.
 */

/** What the create sheet holds. [target] is in the metric's own unit (km for distance). */
data class ChallengeDraft(
    val metric: ChallengeMetric,
    val target: Double,
    val month: YearMonth,
    val typeId: String? = null,
    val title: String = "",
)

enum class DraftProblem { NoTarget, TooBig, Ended }

/** Upper bounds that catch a typo (an extra zero) without getting in anyone's way. */
fun maxChallengeTarget(metric: ChallengeMetric, month: YearMonth): Double = when (metric) {
    ChallengeMetric.ActiveDays -> month.lengthOfMonth().toDouble()
    ChallengeMetric.DistanceKm -> 10_000.0
    ChallengeMetric.Sessions -> 500.0
    ChallengeMetric.ActiveMinutes -> 30_000.0
}

fun draftProblem(draft: ChallengeDraft, today: LocalDate): DraftProblem? = when {
    !draft.target.isFinite() || draft.target <= 0.0 -> DraftProblem.NoTarget
    draft.target > maxChallengeTarget(draft.metric, draft.month) -> DraftProblem.TooBig
    draft.month.atEndOfMonth().isBefore(today) -> DraftProblem.Ended
    else -> null
}

/** Active days don't depend on the type, so a draft for them never keeps one. */
fun ChallengeDraft.toRow(title: String, now: Long = System.currentTimeMillis()) = CustomChallenge(
    title = title.trim().take(MAX_CHALLENGE_TITLE),
    metric = metric.name,
    target = target,
    startEpochDay = month.atDay(1).toEpochDay(),
    endEpochDay = month.atEndOfMonth().toEpochDay(),
    typeId = typeId.takeIf { metric != ChallengeMetric.ActiveDays },
    createdAt = now,
)

const val MAX_CHALLENGE_TITLE = 60
const val CUSTOM_CHALLENGE_PREFIX = "custom-"

/** A metric name this version doesn't know (from a newer backup) gives null, so the row is skipped. */
fun customMetric(name: String): ChallengeMetric? = ChallengeMetric.entries.firstOrNull { it.name == name }

fun CustomChallenge.isValid(): Boolean =
    customMetric(metric) != null && target.isFinite() && target > 0 && endEpochDay >= startEpochDay &&
        startEpochDay in LocalDate.MIN.toEpochDay()..LocalDate.MAX.toEpochDay() &&
        endEpochDay in LocalDate.MIN.toEpochDay()..LocalDate.MAX.toEpochDay()

/** Rows that mean the same challenge; backups merge on this so restoring twice doesn't double one. */
fun CustomChallenge.sameAs(other: CustomChallenge) =
    title == other.title && metric == other.metric && target == other.target &&
        startEpochDay == other.startEpochDay && endEpochDay == other.endEpochDay && typeId == other.typeId

fun customChallenge(row: CustomChallenge, types: Map<String, ActivityType>): Challenge? {
    val metric = customMetric(row.metric) ?: return null
    if (!row.isValid()) return null
    val icon = row.typeId?.let { types[it]?.icon } ?: when (metric) {
        ChallengeMetric.ActiveDays -> "calendar"
        ChallengeMetric.DistanceKm -> "route"
        ChallengeMetric.Sessions -> "flame"
        ChallengeMetric.ActiveMinutes -> "sunrise"
    }
    return Challenge(
        id = CUSTOM_CHALLENGE_PREFIX + row.id,
        title = row.title,
        description = "",
        icon = icon,
        metric = metric,
        target = row.target,
        start = LocalDate.ofEpochDay(row.startEpochDay),
        end = LocalDate.ofEpochDay(row.endEpochDay),
        typeId = row.typeId,
        customId = row.id,
    )
}

/** The months a challenge can be set for: this one and the [count] - 1 after it. */
fun challengeMonths(today: LocalDate, count: Int = 12): List<YearMonth> =
    (0 until count).map { YearMonth.from(today).plusMonths(it.toLong()) }

/** How many days of history [suggestChallengeTarget] looks back over. */
const val SUGGEST_LOOKBACK_DAYS = 90

/**
 * A target a little above what the last [SUGGEST_LOOKBACK_DAYS] days were on pace for: the same
 * daily rate over [month], plus 10%, rounded to a friendly number. With no history it's a gentle start.
 * Null [typeId] means every type that counts as active, as in [challengeProgress].
 */
fun suggestChallengeTarget(
    metric: ChallengeMetric,
    month: YearMonth,
    typeId: String?,
    sessions: List<Session>,
    types: Map<String, ActivityType>,
    activeDays: Set<LocalDate>,
    today: LocalDate,
): Double {
    val total = recentTotal(metric, typeId, sessions, types, activeDays, today)
    val days = month.lengthOfMonth()
    val paced = total / SUGGEST_LOOKBACK_DAYS * days * 1.1
    val max = maxChallengeTarget(metric, month)
    return when (metric) {
        ChallengeMetric.ActiveDays -> if (paced <= 0) 12.0 else ceil(paced).coerceIn(1.0, days.toDouble())
        ChallengeMetric.DistanceKm -> if (paced <= 0) 50.0 else (((paced / 5).roundToInt() * 5).coerceAtLeast(5)).toDouble().coerceAtMost(max)
        ChallengeMetric.Sessions -> if (paced <= 0) 8.0 else ceil(paced).coerceIn(1.0, max)
        ChallengeMetric.ActiveMinutes -> if (paced <= 0) 600.0 else (((paced / 30).roundToInt() * 30).coerceAtLeast(30)).toDouble().coerceAtMost(max)
    }
}

/** True when [suggestChallengeTarget] had history to go on, rather than the gentle default. */
fun hasSuggestionHistory(
    metric: ChallengeMetric, typeId: String?, sessions: List<Session>, types: Map<String, ActivityType>,
    activeDays: Set<LocalDate>, today: LocalDate,
): Boolean = recentTotal(metric, typeId, sessions, types, activeDays, today) > 0

private fun recentTotal(
    metric: ChallengeMetric, typeId: String?, sessions: List<Session>, types: Map<String, ActivityType>,
    activeDays: Set<LocalDate>, today: LocalDate,
): Double {
    val window = Challenge(
        "recent", "", "", "", metric, 1.0, today.minusDays(SUGGEST_LOOKBACK_DAYS - 1L), today,
        typeId.takeIf { metric != ChallengeMetric.ActiveDays },
    )
    return challengeProgress(window, sessions, types, activeDays)
}

/**
 * What's still needed per remaining day (today included) to finish a live challenge on time, in
 * the metric's unit. Null once it's done, not running yet, or over.
 */
fun challengePerDayNeeded(challenge: Challenge, progress: Double, today: LocalDate): Double? {
    if (progress >= challenge.target || today.isBefore(challenge.start) || today.isAfter(challenge.end)) return null
    val daysLeft = challengeDaysLeft(challenge, today)
    if (daysLeft <= 0) return null
    return (challenge.target - progress) / daysLeft
}

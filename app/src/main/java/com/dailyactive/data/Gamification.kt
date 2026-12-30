package com.dailyactive.data

import com.dailyactive.domain.Achievement
import com.dailyactive.domain.AchievementProgress
import com.dailyactive.domain.Challenge
import com.dailyactive.domain.ChallengeDraft
import com.dailyactive.domain.ChallengeStatus
import com.dailyactive.domain.FreezeStreak
import com.dailyactive.domain.LevelInfo
import com.dailyactive.domain.TypeGoalProgress
import com.dailyactive.domain.WeekProgress
import com.dailyactive.domain.WeeklyPlan
import com.dailyactive.domain.achievementStats
import com.dailyactive.domain.achievements
import com.dailyactive.domain.activeDays
import com.dailyactive.domain.activeMinutesByDay
import com.dailyactive.domain.activityXp
import com.dailyactive.domain.badgeBonusXp
import com.dailyactive.domain.challengeDaysLeft
import com.dailyactive.domain.challengeProgress
import com.dailyactive.domain.challengeStatus
import com.dailyactive.domain.crossedMilestone
import com.dailyactive.domain.currentStreakWithFreezes
import com.dailyactive.domain.customChallenge
import com.dailyactive.domain.levelFor
import com.dailyactive.domain.presetChallenges
import com.dailyactive.domain.toRow
import com.dailyactive.domain.typeGoalProgress
import com.dailyactive.domain.weekProgress
import com.dailyactive.domain.weekStart
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

data class AchievementStatus(val progress: AchievementProgress, val unlockedAt: Long?) {
    val achievement: Achievement get() = progress.achievement
    val unlocked get() = unlockedAt != null
}

data class ChallengeState(
    val challenge: Challenge,
    val progress: Double,
    val status: ChallengeStatus,
    val daysLeft: Int,
    val joined: Boolean,
) {
    val fraction get() = (progress / challenge.target).coerceIn(0.0, 1.0).toFloat()
}

/** Everything the gamification screens show, derived from history plus the few rows this feature stores. */
data class GameState(
    val loaded: Boolean = false,
    val today: LocalDate = LocalDate.now(),
    val achievements: List<AchievementStatus> = emptyList(),
    val level: LevelInfo = levelFor(0),
    val challenges: List<ChallengeState> = emptyList(),
    /** Per-type goals as set in Settings, including ones whose type is now disabled. */
    val typeGoalSettings: Map<String, Int> = emptyMap(),
    val typeGoals: List<TypeGoalProgress> = emptyList(),
    val plan: WeeklyPlan = WeeklyPlan(),
) {
    val unlockedCount get() = achievements.count { it.unlocked }
    val latestUnlock get() = achievements.filter { it.unlocked }.maxByOrNull { it.unlockedAt!! }
    val joinedChallenges get() = challenges.filter { it.joined }
}

/** One moment for the celebration overlay. [key] is unique per moment. */
sealed interface Celebration {
    val key: String

    data class Badge(val achievement: Achievement) : Celebration { override val key get() = "badge-${achievement.id}" }
    data class WeekGoal(val weekStart: LocalDate, val days: Int) : Celebration { override val key get() = "week-$weekStart" }
    data class Streak(val days: Int, val at: Long = System.nanoTime()) : Celebration { override val key get() = "streak-$days-$at" }
    data class LevelUp(val level: Int) : Celebration { override val key get() = "level-$level" }
    data class NewRecords(val sessionId: Long, val typeName: String, val records: List<com.dailyactive.domain.PersonalRecord>, val miles: Boolean) : Celebration {
        override val key get() = "pr-$sessionId-${records.joinToString { it.kind.name + it.value }}"
    }
}

/**
 * Watches sessions, types and settings; stores newly earned badges; and queues [Celebration]s
 * for the overlay when a change (normally a saved session) earns something. The first look after
 * launch is only a baseline, so nothing already earned is celebrated again.
 */
class Gamification(
    private val db: AppDatabase,
    sessions: SessionRepository,
    types: ActivityTypeRepository,
    settings: SettingsRepository,
    scope: CoroutineScope,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private class Derived(
        val today: LocalDate,
        val typesLoaded: Boolean,
        val settings: AppSettings,
        val sessions: List<Session>,
        val types: Map<String, ActivityType>,
        val active: Set<LocalDate>,
        val freezes: FreezeStreak,
        val week: WeekProgress,
        val progress: List<AchievementProgress>,
        val activityXp: Int,
    )

    private val derived = combine(sessions.all, types.all, settings.settings) { all, typeList, s ->
        val today = LocalDate.now()
        val plain = all.map { it.session }
        val byId = typeList.associateBy { it.id }
        val minutes = activeMinutesByDay(plain, byId)
        val active = activeDays(minutes, s.activeDayMinutes)
        val freezes = currentStreakWithFreezes(active, today)
        val stats = achievementStats(
            plain, byId, active, freezes.best, s.goalYear, s.weeklyGoalDays,
            photoCounts = all.associate { it.session.id to it.photos.size }, zone = zone(),
        )
        Derived(
            today, typeList.isNotEmpty(), s, plain, byId, active, freezes,
            weekProgress(minutes, s.activeDayMinutes, today, s.weeklyGoalDays, s.weeklyGoalMinutes),
            achievements(s.goalYear).map { it.progress(stats) },
            activityXp(plain, byId),
        )
    }.shareIn(scope, SharingStarted.Eagerly, replay = 1)

    private val extras = combine(
        db.achievements().observeAll(), db.challenges().observeAll(), db.goals().observeTypeGoals(), db.goals().observePlan(),
        db.challenges().observeCustom(),
    ) { unlocks, joined, typeGoals, plan, custom ->
        Extras(unlocks.associate { it.id to it.unlockedAt }, joined.map { it.id }.toSet(), typeGoals, plan, custom)
    }

    private data class Extras(
        val unlocks: Map<String, Long>, val joined: Set<String>, val typeGoals: List<TypeWeeklyGoal>, val plan: List<PlannedDay>,
        val custom: List<CustomChallenge>,
    )

    val state: StateFlow<GameState> = combine(derived, extras) { d, x ->
        val statuses = d.progress.map { AchievementStatus(it, x.unlocks[it.achievement.id]) }
        val tiers = statuses.filter { it.unlocked }.map { it.achievement.tier }
        val goalSettings = x.typeGoals.associate { it.typeId to it.perWeek }
        val enabledGoals = goalSettings.filterKeys { d.types[it]?.enabled ?: false }
        val year = d.settings.goalYear
        GameState(
            loaded = true,
            today = d.today,
            achievements = statuses,
            level = levelFor(d.activityXp + badgeBonusXp(tiers)),
            // The user's own come first (newest first) and are always joined.
            challenges = (x.custom.mapNotNull { customChallenge(it, d.types) } + presetChallenges(year)).map { c ->
                val p = challengeProgress(c, d.sessions, d.types, d.active)
                ChallengeState(c, p, challengeStatus(c, p, d.today), challengeDaysLeft(c, d.today), c.custom || c.id in x.joined)
            },
            typeGoalSettings = goalSettings,
            typeGoals = typeGoalProgress(enabledGoals, d.sessions, d.today),
            plan = WeeklyPlan(x.plan.associate { DayOfWeek.of(it.dayOfWeek) to it.typeId }),
        )
    }.stateIn(scope, SharingStarted.Eagerly, GameState())

    private val queue = MutableStateFlow<List<Celebration>>(emptyList())

    /** Pending celebrations, oldest first. The overlay shows the head and calls [dismiss]. */
    val celebrations: StateFlow<List<Celebration>> = queue.asStateFlow()

    fun dismiss(key: String) = queue.update { list -> list.filterNot { it.key == key } }

    /** Queues a celebration from outside the engine (e.g. a new personal record). */
    fun celebrate(c: Celebration) = queue.update { list -> if (list.any { it.key == c.key }) list else list + c }

    // Only touched by the single collector below. Declared before init so they exist when it starts.
    private var baselined = false
    private var lastStreak = 0

    init {
        // One collector, so evaluations never overlap and nothing is celebrated twice. A failed
        // evaluation (e.g. a database error) skips that change instead of crashing the app.
        scope.launch {
            derived.collect { d ->
                try {
                    evaluate(d)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("Gamification", "Could not evaluate achievements", e)
                }
            }
        }
    }

    private suspend fun evaluate(d: Derived) {
        // Until the built-in types are seeded every type looks countable; don't unlock anything on that.
        if (!d.typesLoaded) return
        val now = System.currentTimeMillis()
        val dao = db.achievements()
        val existing = dao.getAll().associate { it.id to it.unlockedAt }
        val fresh = d.progress.filter { it.met && it.achievement.id !in existing }.map { it.achievement }
            .filter { dao.insert(AchievementUnlock(it.id, now)) != -1L }
        val unlockedIds = existing.keys + fresh.map { it.id }
        val tiers = d.progress.map { it.achievement }.filter { it.id in unlockedIds }.map { it.tier }
        val level = levelFor(d.activityXp + badgeBonusXp(tiers)).level
        val goals = db.goals()
        val weekKey = weekStart(d.today).toEpochDay()
        val weekReached = d.week.activeDays >= d.week.goalDays

        if (!baselined) {
            baselined = true
            lastStreak = d.freezes.streak
            if (weekReached) goals.setMark(GameMark(MARK_WEEK_GOAL, weekKey))
            if ((goals.mark(MARK_LEVEL) ?: 0L) < level) goals.setMark(GameMark(MARK_LEVEL, level.toLong()))
            return
        }

        val out = mutableListOf<Celebration>()
        fresh.forEach { out += Celebration.Badge(it) }
        if (weekReached && goals.mark(MARK_WEEK_GOAL) != weekKey) {
            goals.setMark(GameMark(MARK_WEEK_GOAL, weekKey))
            out += Celebration.WeekGoal(weekStart(d.today), d.week.goalDays)
        }
        crossedMilestone(lastStreak, d.freezes.streak)?.let { days ->
            // A first-time streak badge already says it.
            if (fresh.none { it.id == "streak_$days" }) out += Celebration.Streak(days)
        }
        lastStreak = d.freezes.streak
        if (level > (goals.mark(MARK_LEVEL) ?: 1L)) {
            goals.setMark(GameMark(MARK_LEVEL, level.toLong()))
            out += Celebration.LevelUp(level)
        }
        if (out.isNotEmpty()) queue.update { it + out }
    }

    // ---- edits --------------------------------------------------------------------------------------

    suspend fun join(id: String) = db.challenges().join(JoinedChallenge(id))
    suspend fun leave(id: String) = db.challenges().leave(id)

    /** Saves the user's own challenge. A blank [title] is replaced by [fallbackTitle]. */
    suspend fun create(draft: ChallengeDraft, fallbackTitle: String): Long =
        db.challenges().insertCustom(draft.toRow(draft.title.ifBlank { fallbackTitle }))

    suspend fun deleteCustom(id: Long) = db.challenges().deleteCustom(id)

    /** [perWeek] of 0 removes the goal. */
    suspend fun setTypeGoal(typeId: String, perWeek: Int) =
        if (perWeek <= 0) db.goals().deleteTypeGoal(typeId) else db.goals().upsertTypeGoal(TypeWeeklyGoal(typeId, perWeek))

    /** Plans [day] (with an optional type) or, with planned = false, makes it a rest day. */
    suspend fun setPlanned(day: DayOfWeek, planned: Boolean, typeId: String? = null) =
        if (planned) db.goals().upsertPlannedDay(PlannedDay(day.value, typeId)) else db.goals().deletePlannedDay(day.value)

    private companion object {
        const val MARK_WEEK_GOAL = "week_goal_celebrated"
        const val MARK_LEVEL = "level_celebrated"
    }
}

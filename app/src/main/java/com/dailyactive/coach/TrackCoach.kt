package com.dailyactive.coach

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.StringRes
import com.dailyactive.R
import android.os.PowerManager
import com.dailyactive.domain.CoachSplit
import com.dailyactive.domain.MAX_TRACK_ACCURACY_METERS
import com.dailyactive.domain.PaceAlerts
import com.dailyactive.domain.PaceBand
import com.dailyactive.domain.PaceTarget
import com.dailyactive.domain.SplitCoach
import com.dailyactive.domain.coachUnitMeters
import com.dailyactive.domain.paceSeconds
import com.dailyactive.platform.tracking.LiveTrack
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal class TrackCoach(private val context: Context, private val miles: Boolean) : AutoCloseable {
    private var speech: CoachSpeech? = null
    private var schedule: SplitCoach? = null
    private var settings = CoachPreferences()
    private var autoPaused = false
    private val alerts = PaceAlerts()
    private var wakeLock: PowerManager.WakeLock? = null
    private var renewWakeAt = 0L

    // The race against a past session runs beside the recording; its gap joins each split cue.
    init { com.dailyactive.ui.ghost.GhostRace.start(context) }

    fun configure(next: CoachPreferences, track: LiveTrack?) {
        if (next.voice && speech == null) speech = CoachSpeech(context)
        if (!next.voice && settings.voice) speech?.silence()
        if (schedule == null || next.byDistance != settings.byDistance || next.minutes != settings.minutes) {
            schedule = SplitCoach(coachUnitMeters(miles).takeIf { next.byDistance }, next.minutes.coerceIn(1, 120))
            track?.let { schedule?.update(it.stats, miles) }
        }
        settings = next
    }

    fun update(track: LiveTrack, now: Long, haptics: Boolean) {
        updateWakeLock(!track.saving && !track.paused && (settings.voice || track.targetPace != null), now)
        if (track.saving) {
            speech?.silence()
            return
        }
        val stats = track.stats
        val split = schedule?.update(stats, miles)
        val band = trackPaceBand(track)
        val alert = alerts.update(band, now)
        if (alert != null && haptics) coachVibrate(context)
        val pauseChanged = stats.autoPaused != autoPaused && !track.paused
        val autoPausedNow = stats.autoPaused
        val voice = settings.voice
        autoPaused = stats.autoPaused
        if (!pauseChanged && (split == null || !voice) && alert == null) return
        if (voice || alert != null) {
            if (speech == null && alert != null) speech = CoachSpeech(context)
            val chosen = settings
            speech?.say(chosen) { words ->
                buildList {
                    if (pauseChanged) add(words.text(if (autoPausedNow) R.string.coach_say_auto_paused else R.string.coach_say_resumed))
                    if (split != null && voice) add(words.split(split, miles, chosen.stats))
                    if (split != null && voice) com.dailyactive.domain.ghostSpokenGap(com.dailyactive.ui.ghost.GhostRace.live.value?.reading)
                        ?.let { add(words.ghost(it)) }
                    when (alert) {
                        PaceBand.FAST -> add(words.text(R.string.coach_say_too_fast))
                        PaceBand.SLOW -> add(words.text(R.string.coach_say_too_slow))
                        else -> Unit
                    }
                }.filter { it.isNotBlank() }.joinToString(". ")
            }
        }
    }

    private fun updateWakeLock(keepAwake: Boolean, now: Long) {
        if (keepAwake && wakeLock == null) {
            wakeLock = context.getSystemService(PowerManager::class.java)?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "Stryde:gps-coach",
            )?.apply { setReferenceCounted(false) }
        }
        val lock = wakeLock ?: return
        // Renew from the tracking loop so the lock expires if updates stop unexpectedly.
        if (keepAwake && (!lock.isHeld || now >= renewWakeAt)) {
            if (lock.isHeld) lock.release()
            lock.acquire(30_000L)
            renewWakeAt = now + 20_000L
        }
        if (!keepAwake && lock.isHeld) lock.release()
    }

    override fun close() {
        updateWakeLock(false, 0L)
        speech?.close()
    }
}

internal fun trackPaceBand(track: LiveTrack): PaceBand {
    val target = track.targetPace ?: return PaceBand.WAITING
    if (track.paused || track.stats.autoPaused || track.saving ||
        track.accuracy == null || track.accuracy > MAX_TRACK_ACCURACY_METERS
    ) return PaceBand.WAITING
    return target.band(track.stats.currentSpeed)
}

/** Spoken cue text in one language, from the strings_coach_voice.xml resources. */
internal class CoachWords(context: Context, tag: String) {
    private val locale = Locale.forLanguageTag(tag)
    private val resources = context.createConfigurationContext(
        Configuration(context.resources.configuration).apply { setLocale(locale) },
    ).resources

    fun text(@StringRes id: Int, vararg args: Any): String = resources.getString(id, *args)

    private fun duration(seconds: Int): String {
        val hours = seconds / 3600
        val minutes = seconds / 60 % 60
        val remainder = seconds % 60
        return buildList {
            if (hours != 0) add(resources.getQuantityString(R.plurals.coach_say_hours, hours, hours))
            if (minutes != 0) add(resources.getQuantityString(R.plurals.coach_say_minutes, minutes, minutes))
            if (remainder != 0 || isEmpty()) add(resources.getQuantityString(R.plurals.coach_say_seconds, remainder, remainder))
        }.joinToString(" ")
    }

    private fun pace(speed: Double, miles: Boolean): String =
        paceSeconds(speed, miles)?.let { duration(it.roundToInt()) + " " + perUnit(miles) }
            ?: text(R.string.coach_say_unavailable)

    private fun perUnit(miles: Boolean) = text(if (miles) R.string.coach_say_per_mile else R.string.coach_say_per_kilometer)

    /** "You're ahead of your best by 20 seconds", from a race gap (positive = behind). */
    fun ghost(gapSec: Int): String = when {
        gapSec < 0 -> text(R.string.ghost_say_ahead, duration(-gapSec))
        gapSec > 0 -> text(R.string.ghost_say_behind, duration(gapSec))
        else -> text(R.string.ghost_say_level)
    }

    fun split(split: CoachSplit, miles: Boolean, stats: Set<CoachStat>) = buildList {
        val totals = split.totals
        if (CoachStat.DISTANCE in stats) {
            val distance = String.format(locale, "%.2f", totals.meters / coachUnitMeters(miles))
            add(text(if (miles) R.string.coach_say_miles else R.string.coach_say_kilometers, distance))
        }
        if (CoachStat.TIME in stats) add(text(R.string.coach_say_time, duration((totals.elapsedMs / 1000).toInt())))
        if (CoachStat.CURRENT in stats) add(text(R.string.coach_say_current_pace, pace(totals.currentSpeed, miles)))
        if (CoachStat.AVERAGE in stats) add(text(R.string.coach_say_average_pace, pace(totals.averageSpeed, miles)))
        val change = split.paceChangeSeconds
        if (CoachStat.COMPARISON in stats && change != null) {
            add(
                if (abs(change) < 1) text(R.string.coach_say_same_pace)
                else text(
                    if (change < 0) R.string.coach_say_faster else R.string.coach_say_slower,
                    duration(abs(change).roundToInt()) + " " + perUnit(miles),
                ),
            )
        }
    }.joinToString(". ")
}

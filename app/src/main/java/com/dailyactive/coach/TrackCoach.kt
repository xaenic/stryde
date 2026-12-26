package com.dailyactive.coach

import android.content.Context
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
        val words = CoachWords(settings.language)
        val split = schedule?.update(stats, miles)
        val band = trackPaceBand(track)
        val alert = alerts.update(band, now)
        if (alert != null && haptics) coachVibrate(context)
        val cue = buildList {
            if (stats.autoPaused != autoPaused && !track.paused) {
                add(if (stats.autoPaused) words.pick("Auto-paused", "Pausa automática") else words.pick("Resumed", "Actividad reanudada"))
            }
            if (split != null && settings.voice) add(words.split(split, miles, settings.stats))
            when (alert) {
                PaceBand.FAST -> add(words.pick("Too fast. Slow down", "Demasiado rápido. Reduce el ritmo"))
                PaceBand.SLOW -> add(words.pick("Too slow. Pick up the pace", "Demasiado lento. Aumenta el ritmo"))
                else -> Unit
            }
        }
        autoPaused = stats.autoPaused
        if (settings.voice || alert != null) {
            if (speech == null && alert != null) speech = CoachSpeech(context)
            speech?.say(cue.filter { it.isNotBlank() }.joinToString(". "), settings)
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

internal class CoachWords(language: CoachLanguage) {
    private val spanish = language == CoachLanguage.SPANISH
    private val locale = Locale.forLanguageTag(language.tag)
    fun pick(english: String, translated: String) = if (spanish) translated else english

    private fun duration(seconds: Int): String {
        val hours = seconds / 3600
        val minutes = seconds / 60 % 60
        val remainder = seconds % 60
        return buildList {
            if (hours != 0) add("$hours " + if (hours == 1) pick("hour", "hora") else pick("hours", "horas"))
            if (minutes != 0) add("$minutes " + if (minutes == 1) pick("minute", "minuto") else pick("minutes", "minutos"))
            if (remainder != 0 || isEmpty()) add("$remainder " + if (remainder == 1) pick("second", "segundo") else pick("seconds", "segundos"))
        }.joinToString(" ")
    }

    private fun pace(speed: Double, miles: Boolean): String =
        paceSeconds(speed, miles)?.let { duration(it.roundToInt()) + " " + perUnit(miles) }
            ?: pick("unavailable", "no disponible")

    private fun perUnit(miles: Boolean) =
        if (miles) pick("per mile", "por milla") else pick("per kilometer", "por kilómetro")

    fun split(split: CoachSplit, miles: Boolean, stats: Set<CoachStat>) = buildList {
        val totals = split.totals
        if (CoachStat.DISTANCE in stats) {
            val distance = totals.meters / coachUnitMeters(miles)
            val unit = if (miles) pick("miles", "millas") else pick("kilometers", "kilómetros")
            add(String.format(locale, "%.2f %s", distance, unit))
        }
        if (CoachStat.TIME in stats) add(pick("Time", "Tiempo") + " " + duration((totals.elapsedMs / 1000).toInt()))
        if (CoachStat.CURRENT in stats) add(pick("Current pace", "Ritmo actual") + " " + pace(totals.currentSpeed, miles))
        if (CoachStat.AVERAGE in stats) add(pick("Average pace", "Ritmo medio") + " " + pace(totals.averageSpeed, miles))
        val change = split.paceChangeSeconds
        if (CoachStat.COMPARISON in stats && change != null) {
            add(
                if (abs(change) < 1) pick("Same pace as last split", "Mismo ritmo que el parcial anterior")
                else duration(abs(change).roundToInt()) + " " + perUnit(miles) + " " +
                    if (change < 0) pick("faster than last split", "más rápido que el parcial anterior")
                    else pick("slower than last split", "más lento que el parcial anterior"),
            )
        }
    }.joinToString(". ")
}

package com.dailyactive.coach

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.dailyactive.domain.AppLanguages
import com.dailyactive.domain.coachVoiceTag
import com.dailyactive.domain.spokenCoachLanguage
import com.dailyactive.platform.AppLanguage

internal class CoachSpeech(private val context: Context) : AutoCloseable {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener({ change ->
            if (change < 0) silence()
        }, main)
        .build()
    private var ready = false
    private var closed = false
    private var utterance = 0L
    private var focusHeld = false
    private var pending: Pair<CoachPreferences, (CoachWords) -> String>? = null
    private val engine = runCatching {
        TextToSpeech(context.applicationContext) { status ->
            main.post {
                if (!closed) {
                    ready = status == TextToSpeech.SUCCESS
                    val next = pending
                    pending = null
                    if (ready && next != null) say(next.first, next.second)
                }
            }
        }
    }.getOrNull()

    init {
        engine?.setAudioAttributes(attributes)
        engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) = Unit
            override fun onDone(id: String?) = finish(id)
            @Deprecated("Required by Android's TTS listener")
            override fun onError(id: String?) = finish(id)
            override fun onStop(id: String?, interrupted: Boolean) = finish(id)

            private fun finish(id: String?) {
                main.post { if (id == utterance.toString()) releaseFocus() }
            }
        })
    }

    /**
     * Speaks [cue] in the coach language (the app's unless one was chosen), falling back to English
     * when no offline voice for it is installed. The text is built once the voice is known.
     */
    fun say(settings: CoachPreferences, cue: (CoachWords) -> String) {
        val tts = engine ?: return
        if (closed) return
        if (!ready) {
            pending = settings to cue
            return
        }
        val wanted = coachVoiceTag(
            settings.language.tag, AppLanguage.current(context),
            android.content.res.Resources.getSystem().configuration.locales[0].toLanguageTag(),
        )
        val voices = runCatching { tts.voices.orEmpty().filter { !it.isNetworkConnectionRequired } }.getOrNull().orEmpty()
        val byLanguage = voices.groupBy { AppLanguages.normalize(it.locale.toLanguageTag()) }
        val spoken = spokenCoachLanguage(wanted, byLanguage.keys) ?: return
        val voice = byLanguage.getValue(spoken).first()
        val text = cue(CoachWords(context, spoken))
        if (text.isBlank()) return
        val id = (++utterance).toString()
        tts.stop()
        releaseFocus()
        if (tts.setVoice(voice) != TextToSpeech.SUCCESS) return
        if (settings.duck) {
            focusHeld = audio?.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            if (!focusHeld) return
        }
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) releaseFocus()
    }

    private fun releaseFocus() {
        if (focusHeld) audio?.abandonAudioFocusRequest(focus)
        focusHeld = false
    }

    fun silence() {
        pending = null
        utterance++
        engine?.stop()
        releaseFocus()
    }

    override fun close() {
        closed = true
        silence()
        engine?.shutdown()
    }
}

internal class CoachTones : AutoCloseable {
    private val tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 60) }.getOrNull()

    fun beep(last: Boolean = false) {
        tone?.startTone(if (last) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_BEEP, 130)
    }

    override fun close() {
        tone?.release()
    }
}

internal fun coachVibrate(context: Context) {
    val vibrator = if (Build.VERSION.SDK_INT >= 31) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        context.getSystemService(Vibrator::class.java)
    }
    if (vibrator?.hasVibrator() == true) {
        vibrator.vibrate(VibrationEffect.createOneShot(150, VibrationEffect.DEFAULT_AMPLITUDE))
    }
}

package com.dailyactive.safety

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.dailyactive.DailyActiveApp
import com.dailyactive.R
import com.dailyactive.domain.RouteCoordinate
import com.dailyactive.domain.SafetyContact
import com.dailyactive.domain.SafetyWords
import com.dailyactive.domain.safetyMessage
import com.dailyactive.domain.smsRecipients
import com.dailyactive.platform.background.LiveSessionStore
import com.dailyactive.platform.tracking.Tracking
import com.dailyactive.ui.i18n.localDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Builds the "where I am" text and hands it to an SMS or share app. Stryde never sends anything
 * itself: the user always reviews the message and taps send in the other app.
 */
object SafetyShare {
    /** The message for the recording in progress, with its newest known position. */
    suspend fun message(context: Context): String {
        val live = Tracking.live.value
        val saved = LiveSessionStore.loadTrack(context)
        val name = live?.name ?: saved?.name ?: context.getString(R.string.safety_activity_fallback)
        val startedAt = saved?.startedAt ?: (System.currentTimeMillis() - (live?.stats?.elapsedMs ?: 0))
        val started = localDate("HH:mm").format(Instant.ofEpochMilli(startedAt).atZone(ZoneId.systemDefault()))
        return safetyMessage(words(context), name.lowercase(Locale.getDefault()), started, lastPosition(context))
    }

    private suspend fun lastPosition(context: Context): RouteCoordinate? {
        Tracking.live.value?.position?.let { return it }
        // After a restart the service may not have a fix yet: the newest staged point is the last place seen.
        return try {
            (context.applicationContext as DailyActiveApp).graph.db.tracks().observeStaged().first()
                .lastOrNull()?.let { RouteCoordinate(it.lat, it.lon) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun words(context: Context) = SafetyWords(
        intro = context.getString(R.string.safety_message_intro),
        position = context.getString(R.string.safety_message_position),
        noPosition = context.getString(R.string.safety_message_no_position),
    )

    /**
     * Opens the SMS app addressed to [contacts] with [text] filled in, or the share sheet when
     * there are no contacts or no SMS app (tablets). Returns false if nothing could open.
     */
    fun open(context: Context, text: String, contacts: List<SafetyContact>, toContacts: Boolean): Boolean {
        val recipients = smsRecipients(contacts)
        if (toContacts && recipients.isNotEmpty()) {
            val sms = Intent(Intent.ACTION_SENDTO, "smsto:$recipients".toUri()).putExtra("sms_body", text)
            if (start(context, sms)) return true
        }
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        return start(context, Intent.createChooser(send, context.getString(R.string.safety_share_title)))
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    /** Builds the message now, so the position is the freshest one, then opens [open]. */
    suspend fun shareNow(context: Context, toContacts: Boolean): Boolean {
        val contacts = SafetyStore(context).currentContacts()
        return open(context, message(context), contacts, toContacts)
    }
}

/**
 * Where the "Are you OK?" notification leads: a window-less activity that builds the message
 * with the newest position at tap time, opens the SMS app (or share sheet) and closes.
 */
class SafetyShareActivity : androidx.activity.ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CheckInNotifications.dismiss(this)
        if (savedInstanceState != null) { finish(); return }
        lifecycleScope.launch {
            SafetyShare.shareNow(this@SafetyShareActivity, toContacts = true)
            finish()
        }
    }
}

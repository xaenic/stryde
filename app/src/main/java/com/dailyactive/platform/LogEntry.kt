package com.dailyactive.platform

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.staticCompositionLocalOf
import com.dailyactive.MainActivity

const val LOG_ACTION = "com.dailyactive.action.LOG_ACTIVITY"
const val LOG_TYPE = "com.dailyactive.extra.ACTIVITY_TYPE"

class LogRequest(val typeId: String?, val consume: () -> Unit)

val LocalLogRequest = staticCompositionLocalOf<LogRequest?> { null }

fun logIntent(context: Context, typeId: String? = null): Intent =
    Intent(context, MainActivity::class.java)
        .setAction(LOG_ACTION)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .apply { if (typeId != null) putExtra(LOG_TYPE, typeId) }

fun logPendingIntent(context: Context): PendingIntent =
    PendingIntent.getActivity(context, 0, logIntent(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

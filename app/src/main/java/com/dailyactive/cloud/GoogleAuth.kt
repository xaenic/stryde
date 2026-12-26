package com.dailyactive.cloud

import android.net.Uri
import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

internal const val GOOGLE_CALLBACK = "stryde://oauth/callback"

@Serializable
internal data class GoogleAttempt(val project: String, val verifier: String, val expiresAt: Long) {
    fun authorizationUrl(): Uri {
        val challenge = base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.encodeToByteArray()))
        return Uri.parse("$project/auth/v1/authorize").buildUpon()
            .appendQueryParameter("provider", "google")
            .appendQueryParameter("redirect_to", GOOGLE_CALLBACK)
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "s256")
            .build()
    }

    companion object {
        fun create(project: String): GoogleAttempt {
            val verifier = ByteArray(32).apply { SecureRandom().nextBytes(this) }
            return GoogleAttempt(project, base64Url(verifier), System.currentTimeMillis() + 10 * 60_000)
        }
    }
}

private fun base64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

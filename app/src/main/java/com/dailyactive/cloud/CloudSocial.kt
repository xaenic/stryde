package com.dailyactive.cloud

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate

@Serializable
data class SocialProfile(
    val userId: String,
    val handle: String,
    val name: String,
    val avatar: String,
    val relation: String,
    val streak: Int,
    val minutes: Long,
    val days: Int,
    val km: Double,
)

@Serializable
data class FriendChallenge(
    val id: String,
    val ownerId: String,
    val title: String,
    val target: Int,
    val startDay: Long,
    val endDay: Long,
    val accepted: Boolean,
    val progress: List<ChallengeProgress>,
)

@Serializable
data class ChallengeProgress(val userId: String, val name: String, val minutes: Long)

class CloudSocial internal constructor(private val service: CloudService) {
    suspend fun profiles(): List<SocialProfile> = cloudJson.decodeFromString(
        service.rpc("stryde_social_snapshot", JsonObject(mapOf("p_today" to JsonPrimitive(LocalDate.now().toEpochDay())))),
    )

    suspend fun challenges(): List<FriendChallenge> =
        cloudJson.decodeFromString(service.rpc("stryde_challenge_snapshot", JsonObject(emptyMap())))

    suspend fun saveProfile(handle: String, name: String, avatar: String) {
        service.rpc("save_stryde_profile", fields("p_handle" to handle, "p_name" to name, "p_avatar" to avatar))
    }

    suspend fun requestFriend(handle: String) {
        service.rpc("request_stryde_friend", fields("p_handle" to handle))
    }

    suspend fun answerFriend(other: String, accept: Boolean) {
        service.rpc("answer_stryde_friend",
            JsonObject(mapOf("p_other" to JsonPrimitive(other), "p_accept" to JsonPrimitive(accept))))
    }

    suspend fun createChallenge(title: String, target: Int) {
        service.rpc("create_stryde_challenge",
            JsonObject(mapOf("p_title" to JsonPrimitive(title), "p_target" to JsonPrimitive(target))))
    }

    suspend fun invite(challenge: String, friend: String) {
        service.rpc("invite_stryde_challenge", fields("p_challenge" to challenge, "p_friend" to friend))
    }

    suspend fun answerChallenge(challenge: String, accept: Boolean) {
        service.rpc("answer_stryde_challenge",
            JsonObject(mapOf("p_challenge" to JsonPrimitive(challenge), "p_accept" to JsonPrimitive(accept))))
    }
}

package com.dailyactive.ui.social

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dailyactive.AppGraph
import com.dailyactive.cloud.CloudHttpError
import com.dailyactive.cloud.FriendChallenge
import com.dailyactive.cloud.SocialProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class SocialState(
    val loading: Boolean = false,
    val loadedFor: String? = null,
    val codeSent: Boolean = false,
    val profiles: List<SocialProfile> = emptyList(),
    val challenges: List<FriendChallenge> = emptyList(),
    val notice: String? = null,
) {
    val ownProfile get() = profiles.firstOrNull { it.relation == "self" }
    val friends get() = profiles.filter { it.relation == "friend" }
}

internal class SocialViewModel(graph: AppGraph) : ViewModel() {
    val cloud = graph.cloud
    private val stateFlow = MutableStateFlow(SocialState())
    val state = stateFlow.asStateFlow()

    private suspend fun loadSocial() {
        val owner = cloud.account.value?.userId ?: return
        val profiles = cloud.social.profiles()
        val challenges = cloud.social.challenges()
        if (cloud.account.value?.userId == owner) {
            stateFlow.update { it.copy(loadedFor = owner, profiles = profiles, challenges = challenges) }
        }
    }

    fun refresh() = action { loadSocial() }

    fun sendCode(email: String) = action("Check your email for your sign-in code.") {
        cloud.requestCode(email)
        stateFlow.update { it.copy(codeSent = true) }
    }

    fun verify(email: String, code: String) = action {
        cloud.verifyCode(email, code)
        stateFlow.update { it.copy(codeSent = false) }
        loadSocial()
    }

    fun signOut() = action {
        cloud.signOut()
        stateFlow.value = SocialState()
    }

    fun delete() = action("Your Stryde cloud account was deleted.") {
        cloud.deleteAccount()
        stateFlow.value = SocialState()
    }

    fun change(notice: String? = null, operation: suspend () -> Unit) = action(notice) {
        operation()
        loadSocial()
    }

    private fun action(notice: String? = null, operation: suspend () -> Unit) {
        if (stateFlow.value.loading) return
        stateFlow.update { it.copy(loading = true, notice = null) }
        viewModelScope.launch {
            try {
                operation()
                stateFlow.update { it.copy(notice = notice) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                stateFlow.update { it.copy(notice = error.cloudMessage()) }
            } finally {
                stateFlow.update { it.copy(loading = false) }
            }
        }
    }
}

internal fun Exception.cloudMessage(): String = when {
    this is CloudHttpError && code == "23505" -> "That handle is already taken."
    this is CloudHttpError && code == "P0002" -> "No Stryde profile matches that handle."
    this is CloudHttpError && code == "otp_expired" -> "That code is incorrect or expired. Try again or request a new code."
    this is CloudHttpError && status == 429 -> "Too many requests. Wait a minute and try again."
    this is CloudHttpError && status in listOf(401, 403) -> "Stryde couldn’t authorize this request. Check your account and try again."
    else -> "Stryde couldn’t reach or update the cloud. Check your connection and try again."
}

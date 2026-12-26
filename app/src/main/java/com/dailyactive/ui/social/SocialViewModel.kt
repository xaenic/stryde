package com.dailyactive.ui.social

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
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

    fun sendCode(email: String) = action(appString(R.string.social_check_email)) {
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

    fun delete() = action(appString(R.string.social_account_deleted)) {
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
    this is CloudHttpError && code == "23505" -> appString(R.string.social_err_handle_taken)
    this is CloudHttpError && code == "P0002" -> appString(R.string.social_err_no_profile)
    this is CloudHttpError && code == "otp_expired" -> appString(R.string.social_err_bad_code)
    this is CloudHttpError && status == 429 -> appString(R.string.social_err_rate_limit)
    this is CloudHttpError && status in listOf(401, 403) -> appString(R.string.social_err_unauthorized)
    else -> appString(R.string.social_err_network)
}

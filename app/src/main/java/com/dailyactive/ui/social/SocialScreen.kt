package com.dailyactive.ui.social

import com.dailyactive.ui.i18n.tr
import com.dailyactive.ui.i18n.appPlural
import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailyactive.cloud.CloudAccount
import com.dailyactive.cloud.FriendChallenge
import com.dailyactive.cloud.SocialProfile
import com.dailyactive.domain.friendHandle
import com.dailyactive.ui.components.DACard
import com.dailyactive.ui.components.SectionHeader
import com.dailyactive.ui.graphViewModel
import com.dailyactive.ui.nav.Nav
import com.dailyactive.ui.theme.DA
import com.dailyactive.ui.theme.pop
import com.dailyactive.ui.theme.scaleUp
import com.dailyactive.ui.theme.slideUp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneOffset
import java.text.NumberFormat

@Composable
fun SocialScreen(nav: Nav, invite: String?) {
    val vm = graphViewModel { SocialViewModel(it) }
    val config by vm.cloud.configuration.collectAsStateWithLifecycle()
    val account by vm.cloud.account.collectAsStateWithLifecycle()
    val status by vm.cloud.status.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.cloud.refreshConfig() }
    LaunchedEffect(account?.userId) { if (account != null && state.loadedFor != account?.userId) vm.refresh() }

    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("header") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.slideUp("cloud-title")) {
                IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
                Text(stringResource(R.string.social_cloud_friends), style = MaterialTheme.typography.headlineMedium)
            }
        }
        if (config == null) {
            item { Text(stringResource(R.string.social_cloud_unavailable), color = DA.muted) }
            return@LazyColumn
        }
        state.notice?.let { notice ->
            item("message") { Text(notice, color = DA.sunrise, modifier = Modifier.pop(notice)) }
        }
        val user = account
        if (user == null) {
            item("sign-in") { SignInCard(vm, state, config?.googleEnabled == true) }
            item("privacy") { PrivacyCard() }
        } else {
            item("status") { AccountCard(user, cloudStatus(true, status), vm, state.loading) }
            if (state.loadedFor != user.userId) {
                item("loading") {
                    TextButton(vm::refresh, enabled = !state.loading) {
                        Text(if (state.loading) stringResource(R.string.social_loading_friends) else stringResource(R.string.social_load_friends_and_challenges))
                    }
                }
            } else {
                item("profile") { ProfileCard(vm, state.ownProfile, state.loading) }
                if (state.ownProfile != null) {
                    item("friends") { FriendsCard(vm, state, invite) }
                    item("leaderboard") { Leaderboard(state.profiles.filter { it.relation in setOf("self", "friend") }) }
                    item("new-challenge") { CreateChallenge(vm, state.loading) }
                    items(state.challenges, key = { it.id }) { challenge ->
                        ChallengeCard(challenge, user, vm, state)
                    }
                }
            }
            item("privacy") { PrivacyCard() }
        }
    }
}

@Composable
private fun SignInCard(vm: SocialViewModel, state: SocialState, googleEnabled: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val googleStatus by vm.cloud.googleStatus.collectAsStateWithLifecycle()
    var browserError by rememberSaveable { mutableStateOf(false) }
    var email by rememberSaveable { mutableStateOf("") }
    var sentTo by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    SocialCard("sign-in", stringResource(R.string.social_sign_in_to_stryde)) {
        Text(stringResource(R.string.social_sign_in_body))
        Field(email, { email = it.take(254) }, stringResource(R.string.social_email), KeyboardType.Email)
        if (state.codeSent && sentTo == email.trim()) {
            Field(code, { code = it.filter(Char::isDigit).take(10) }, stringResource(R.string.social_email_code), KeyboardType.Number)
            Button({ vm.verify(sentTo, code) }, enabled = !state.loading && code.length >= 6) { Text(stringResource(R.string.social_verify_code)) }
        }
        TextButton(
            { sentTo = email.trim(); code = ""; vm.sendCode(sentTo) },
            enabled = !state.loading && '@' in email,
        ) { Text(if (state.codeSent) stringResource(R.string.social_send_another_code) else stringResource(R.string.social_email_me_a_code)) }
        if (googleEnabled) {
            TextButton(
                {
                    browserError = false
                    scope.launch {
                        try {
                            val uri = vm.cloud.beginGoogleSignIn()
                            context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                        } catch (error: CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            browserError = true
                        }
                    }
                },
                enabled = !state.loading,
            ) { Text(stringResource(R.string.social_continue_with_google)) }
            val notice = if (browserError) stringResource(R.string.social_google_failed) else googleStatus
            notice?.let { Text(it, color = DA.sunrise) }
        }
    }
}

@Composable
private fun AccountCard(account: CloudAccount, status: String, vm: SocialViewModel, busy: Boolean) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    SocialCard("account", stringResource(R.string.social_your_account)) {
        Text(account.email)
        Text(status, color = DA.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(vm.cloud::enqueue, enabled = !busy) { Text(stringResource(R.string.health_sync_now)) }
            TextButton(vm::refresh, enabled = !busy) { Text(stringResource(R.string.social_refresh_friends)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(vm::signOut, enabled = !busy) { Text(stringResource(R.string.social_sign_out)) }
            TextButton({ confirmDelete = true }, enabled = !busy) { Text(stringResource(R.string.social_delete_cloud_account), color = DA.sunrise) }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(stringResource(R.string.social_delete_title)) },
        text = { Text(stringResource(R.string.social_delete_body)) },
        confirmButton = {
            TextButton({ confirmDelete = false; vm.delete() }, enabled = !busy) { Text(stringResource(R.string.social_delete_account), color = DA.sunrise) }
        },
        dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun ProfileCard(vm: SocialViewModel, profile: SocialProfile?, busy: Boolean) {
    var handle by rememberSaveable(profile?.handle) { mutableStateOf(profile?.handle.orEmpty()) }
    var name by rememberSaveable(profile?.name) { mutableStateOf(profile?.name.orEmpty()) }
    var avatar by rememberSaveable(profile?.avatar) { mutableStateOf(profile?.avatar ?: "⚡") }
    val canonical = friendHandle(handle)
    SocialCard("profile", stringResource(R.string.social_your_profile)) {
        Field(handle, { handle = it.take(25) }, stringResource(R.string.social_handle))
        Field(name, { name = it.take(40) }, stringResource(R.string.social_display_name))
        Field(avatar, { if (it.codePointCount(0, it.length) <= 16) avatar = it }, stringResource(R.string.social_avatar_emoji))
        Button(
            { vm.change(appString(R.string.social_profile_saved)) { vm.cloud.social.saveProfile(checkNotNull(canonical), name, avatar.trim()) } },
            enabled = !busy && canonical != null && name.isNotBlank() && avatar.isNotBlank(),
        ) { Text(stringResource(R.string.social_save_profile)) }
    }
}

@Composable
private fun FriendsCard(vm: SocialViewModel, state: SocialState, invite: String?) {
    val context = LocalContext.current
    var query by rememberSaveable(invite) { mutableStateOf(invite?.let(::friendHandle)?.let { "@$it" }.orEmpty()) }
    val handle = friendHandle(query)
    SocialCard("friends", stringResource(R.string.social_friends)) {
        Field(query, { query = it.take(100) }, stringResource(R.string.social_handle_hint))
        Button(
            {
                vm.change(appString(R.string.social_friend_request_sent)) { vm.cloud.social.requestFriend(checkNotNull(handle)) }
                query = ""
            },
            enabled = !state.loading && handle != null && handle != state.ownProfile?.handle,
        ) { Text(stringResource(R.string.social_send_friend_request)) }
        state.ownProfile?.let { profile ->
            TextButton({
                val message = appString(R.string.social_invite_text, profile.handle, profile.handle)
                val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message)
                context.startActivity(Intent.createChooser(intent, appString(R.string.social_share_stryde_invite)))
            }) { Text(stringResource(R.string.social_share_my_invite_link)) }
        }
        if (state.friends.isEmpty()) Text(stringResource(R.string.social_friends_empty), color = DA.muted)
        state.profiles.filter { it.relation != "self" }.forEach { peer ->
            Column(Modifier.fillMaxWidth().scaleUp("friend-${peer.userId}")) {
                Text("${peer.avatar} ${peer.name}  @${peer.handle}", style = MaterialTheme.typography.titleSmall)
                when (peer.relation) {
                    "friend" -> {
                        Text(stringResource(R.string.social_peer_summary, peer.streak, peer.minutes), color = DA.muted)
                        TextButton({ vm.change { vm.cloud.social.answerFriend(peer.userId, false) } }, enabled = !state.loading) {
                            Text(stringResource(R.string.social_remove_friend))
                        }
                    }
                    "incoming" -> Row {
                        TextButton({ vm.change { vm.cloud.social.answerFriend(peer.userId, true) } }, enabled = !state.loading) {
                            Text(stringResource(R.string.social_accept))
                        }
                        TextButton({ vm.change { vm.cloud.social.answerFriend(peer.userId, false) } }, enabled = !state.loading) {
                            Text(stringResource(R.string.social_decline))
                        }
                    }
                    "outgoing" -> {
                        Text(stringResource(R.string.social_request_sent), color = DA.muted)
                        TextButton({ vm.change { vm.cloud.social.answerFriend(peer.userId, false) } }, enabled = !state.loading) {
                            Text(stringResource(R.string.social_withdraw_request))
                        }
                    }
                }
            }
        }
    }
}

private enum class Ranking(@androidx.annotation.StringRes val label: Int, val value: (SocialProfile) -> Double) {
    Minutes(R.string.log_minutes, { it.minutes.toDouble() }),
    Days(R.string.social_active_days, { it.days.toDouble() }),
    Distance(R.string.home_distance, { it.km }),
}

@Composable
private fun Leaderboard(peers: List<SocialProfile>) {
    var ranking by rememberSaveable { mutableStateOf(Ranking.Minutes) }
    val ranked = peers.sortedWith(compareByDescending(ranking.value).thenBy { it.handle })
    val getValue = { peer: SocialProfile ->
        when (ranking) {
            Ranking.Minutes -> appString(R.string.settings_minutes_value, peer.minutes)
            Ranking.Days -> appPlural(R.plurals.social_days, peer.days, peer.days)
            Ranking.Distance -> NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(peer.km) + " km"
        }
    }
    SocialCard("leaderboard", stringResource(R.string.social_weekly_leaderboard)) {
        Row {
            Ranking.entries.forEach { metric ->
                TextButton({ ranking = metric }, modifier = Modifier.weight(1f).pop(ranking == metric)) {
                    Text(stringResource(metric.label), color = if (ranking == metric) DA.volt else DA.muted)
                }
            }
        }
        if (peers.size < 2) Text(stringResource(R.string.social_leaderboard_empty), color = DA.muted)
        else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                for (place in listOf(1, 0, 2)) {
                    val peer = ranked.getOrNull(place)
                    Column(
                        Modifier.weight(1f).scaleUp("podium-$ranking-$place-${peer?.userId}"),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (peer != null) {
                            Text(peer.avatar, style = MaterialTheme.typography.headlineSmall)
                            Text(peer.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(getValue(peer), style = MaterialTheme.typography.labelSmall)
                            val color = listOf(DA.volt, DA.sky, DA.sunrise)[place]
                            Box(
                                Modifier.fillMaxWidth().padding(top = 4.dp).height((72 - place * 14).dp)
                                    .background(color.copy(alpha = 0.17f), RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)),
                                contentAlignment = Alignment.Center,
                            ) { Text("${place + 1}", color = color, style = MaterialTheme.typography.titleLarge) }
                        }
                    }
                }
            }
            ranked.drop(3).forEachIndexed { index, peer ->
                Text("${index + 4}. ${peer.name} · ${getValue(peer)}", color = DA.muted)
            }
        }
    }
}

@Composable
private fun CreateChallenge(vm: SocialViewModel, busy: Boolean) {
    var title by rememberSaveable { mutableStateOf("") }
    var target by rememberSaveable { mutableStateOf("") }
    val minutes = target.toIntOrNull()
    SocialCard("create-challenge", stringResource(R.string.social_friend_challenges)) {
        Text(stringResource(R.string.social_challenges_body))
        Field(title, { title = it.take(60) }, stringResource(R.string.social_challenge_name))
        Field(target, { target = it.filter(Char::isDigit).take(5) }, stringResource(R.string.social_minutes_per_person), KeyboardType.Number)
        Button(
            {
                val challengeTitle = title
                vm.change(appString(R.string.social_challenge_created)) { vm.cloud.social.createChallenge(challengeTitle, checkNotNull(minutes)) }
                title = ""
                target = ""
            },
            enabled = !busy && title.isNotBlank() && minutes != null && minutes in 1..10080,
        ) { Text(stringResource(R.string.social_create_challenge)) }
    }
}

@Composable
private fun ChallengeCard(challenge: FriendChallenge, user: CloudAccount, vm: SocialViewModel, state: SocialState) {
    val end = LocalDate.ofEpochDay(challenge.endDay)
    val completed = LocalDate.now(ZoneOffset.UTC).isAfter(end)
    SocialCard("challenge-${challenge.id}", tr(challenge.title)) {
        Text(stringResource(if (completed) R.string.social_challenge_ended else R.string.social_challenge_ends, challenge.target, end), color = DA.muted)
        if (challenge.accepted) {
            challenge.progress.forEach { progress ->
                Text(stringResource(R.string.social_challenge_progress, progress.name, progress.minutes, challenge.target))
            }
            if (challenge.ownerId == user.userId && !completed) {
                state.friends.filter { peer -> challenge.progress.none { it.userId == peer.userId } }.forEach { friend ->
                    TextButton(
                        { vm.change(appString(R.string.social_challenge_invite_sent)) { vm.cloud.social.invite(challenge.id, friend.userId) } },
                        enabled = !state.loading,
                    ) { Text(stringResource(R.string.social_invite_friend, friend.handle)) }
                }
            }
        } else {
            Row {
                TextButton({ vm.change { vm.cloud.social.answerChallenge(challenge.id, true) } }, enabled = !state.loading && !completed) {
                    Text(stringResource(R.string.social_join_challenge))
                }
                TextButton({ vm.change { vm.cloud.social.answerChallenge(challenge.id, false) } }, enabled = !state.loading) {
                    Text(stringResource(R.string.social_decline))
                }
            }
        }
    }
}

@Composable
private fun PrivacyCard() {
    SocialCard("privacy", stringResource(R.string.social_privacy)) {
        Text(stringResource(R.string.social_privacy_backup))
        Text(stringResource(R.string.social_privacy_friends))
        Text(stringResource(R.string.social_privacy_sign_out), color = DA.muted)
    }
}

@Composable
private fun SocialCard(id: String, title: String, content: @Composable () -> Unit) {
    DACard(Modifier.fillMaxWidth().scaleUp("social-$id")) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionHeader(title)
            content()
        }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, type: KeyboardType = KeyboardType.Text) {
    OutlinedTextField(
        value, onChange, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        modifier = Modifier.fillMaxWidth(),
    )
}

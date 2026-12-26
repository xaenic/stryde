package com.dailyactive.ui.social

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
                IconButton({ nav.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                Text("Cloud & friends", style = MaterialTheme.typography.headlineMedium)
            }
        }
        if (config == null) {
            item { Text("Stryde Cloud is currently unavailable.", color = DA.muted) }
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
                        Text(if (state.loading) "Loading friends…" else "Load friends and challenges")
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
    SocialCard("sign-in", "Sign in to Stryde") {
        Text("Signing in turns on cloud backup for the activity already on this phone and any new activity.")
        Field(email, { email = it.take(254) }, "Email", KeyboardType.Email)
        if (state.codeSent && sentTo == email.trim()) {
            Field(code, { code = it.filter(Char::isDigit).take(10) }, "Email code", KeyboardType.Number)
            Button({ vm.verify(sentTo, code) }, enabled = !state.loading && code.length >= 6) { Text("Verify code") }
        }
        TextButton(
            { sentTo = email.trim(); code = ""; vm.sendCode(sentTo) },
            enabled = !state.loading && '@' in email,
        ) { Text(if (state.codeSent) "Send another code" else "Email me a code") }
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
            ) { Text("Continue with Google") }
            val notice = if (browserError) "Stryde couldn’t open Google sign-in." else googleStatus
            notice?.let { Text(it, color = DA.sunrise) }
        }
    }
}

@Composable
private fun AccountCard(account: CloudAccount, status: String, vm: SocialViewModel, busy: Boolean) {
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    SocialCard("account", "Your account") {
        Text(account.email)
        Text(status, color = DA.muted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(vm.cloud::enqueue, enabled = !busy) { Text("Sync now") }
            TextButton(vm::refresh, enabled = !busy) { Text("Refresh friends") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(vm::signOut, enabled = !busy) { Text("Sign out") }
            TextButton({ confirmDelete = true }, enabled = !busy) { Text("Delete cloud account", color = DA.sunrise) }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete your cloud account?") },
        text = { Text("Stryde will permanently delete your server backup, profile, friendships and challenges you created. Your activity on this device stays.") },
        confirmButton = {
            TextButton({ confirmDelete = false; vm.delete() }, enabled = !busy) { Text("Delete account", color = DA.sunrise) }
        },
        dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancel") } },
    )
}

@Composable
private fun ProfileCard(vm: SocialViewModel, profile: SocialProfile?, busy: Boolean) {
    var handle by rememberSaveable(profile?.handle) { mutableStateOf(profile?.handle.orEmpty()) }
    var name by rememberSaveable(profile?.name) { mutableStateOf(profile?.name.orEmpty()) }
    var avatar by rememberSaveable(profile?.avatar) { mutableStateOf(profile?.avatar ?: "⚡") }
    val canonical = friendHandle(handle)
    SocialCard("profile", "Your profile") {
        Field(handle, { handle = it.take(25) }, "@handle")
        Field(name, { name = it.take(40) }, "Display name")
        Field(avatar, { if (it.codePointCount(0, it.length) <= 16) avatar = it }, "Avatar emoji")
        Button(
            { vm.change("Profile saved.") { vm.cloud.social.saveProfile(checkNotNull(canonical), name, avatar.trim()) } },
            enabled = !busy && canonical != null && name.isNotBlank() && avatar.isNotBlank(),
        ) { Text("Save profile") }
    }
}

@Composable
private fun FriendsCard(vm: SocialViewModel, state: SocialState, invite: String?) {
    val context = LocalContext.current
    var query by rememberSaveable(invite) { mutableStateOf(invite?.let(::friendHandle)?.let { "@$it" }.orEmpty()) }
    val handle = friendHandle(query)
    SocialCard("friends", "Friends") {
        Field(query, { query = it.take(100) }, "@handle or invite link")
        Button(
            {
                vm.change("Friend request sent.") { vm.cloud.social.requestFriend(checkNotNull(handle)) }
                query = ""
            },
            enabled = !state.loading && handle != null && handle != state.ownProfile?.handle,
        ) { Text("Send friend request") }
        state.ownProfile?.let { profile ->
            TextButton({
                val message = "Add me on Stryde as @${profile.handle}\nstryde://friend/${profile.handle}"
                val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message)
                context.startActivity(Intent.createChooser(intent, "Share Stryde invite"))
            }) { Text("Share my invite link") }
        }
        if (state.friends.isEmpty()) Text("Your accepted friends will appear here.", color = DA.muted)
        state.profiles.filter { it.relation != "self" }.forEach { peer ->
            Column(Modifier.fillMaxWidth().scaleUp("friend-${peer.userId}")) {
                Text("${peer.avatar} ${peer.name}  @${peer.handle}", style = MaterialTheme.typography.titleSmall)
                when (peer.relation) {
                    "friend" -> {
                        Text("${peer.streak}-day streak · ${peer.minutes} min this week", color = DA.muted)
                        TextButton({ vm.change { vm.cloud.social.answerFriend(peer.userId, false) } }, enabled = !state.loading) {
                            Text("Remove friend")
                        }
                    }
                    "incoming" -> Row {
                        TextButton({ vm.change { vm.cloud.social.answerFriend(peer.userId, true) } }, enabled = !state.loading) {
                            Text("Accept")
                        }
                        TextButton({ vm.change { vm.cloud.social.answerFriend(peer.userId, false) } }, enabled = !state.loading) {
                            Text("Decline")
                        }
                    }
                    "outgoing" -> {
                        Text("Request sent", color = DA.muted)
                        TextButton({ vm.change { vm.cloud.social.answerFriend(peer.userId, false) } }, enabled = !state.loading) {
                            Text("Withdraw request")
                        }
                    }
                }
            }
        }
    }
}

private enum class Ranking(val label: String, val value: (SocialProfile) -> Double) {
    Minutes("Minutes", { it.minutes.toDouble() }),
    Days("Active days", { it.days.toDouble() }),
    Distance("Distance", { it.km }),
}

@Composable
private fun Leaderboard(peers: List<SocialProfile>) {
    var ranking by rememberSaveable { mutableStateOf(Ranking.Minutes) }
    val ranked = peers.sortedWith(compareByDescending(ranking.value).thenBy { it.handle })
    val getValue = { peer: SocialProfile ->
        when (ranking) {
            Ranking.Minutes -> "${peer.minutes} min"
            Ranking.Days -> "${peer.days} days"
            Ranking.Distance -> NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }.format(peer.km) + " km"
        }
    }
    SocialCard("leaderboard", "Weekly leaderboard") {
        Row {
            Ranking.entries.forEach { metric ->
                TextButton({ ranking = metric }, modifier = Modifier.weight(1f).pop(ranking == metric)) {
                    Text(metric.label, color = if (ranking == metric) DA.volt else DA.muted)
                }
            }
        }
        if (peers.size < 2) Text("Add a friend to compare shared activity this week.", color = DA.muted)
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
    SocialCard("create-challenge", "Friend challenges") {
        Text("Set a shared activity target for the next seven days.")
        Field(title, { title = it.take(60) }, "Challenge name")
        Field(target, { target = it.filter(Char::isDigit).take(5) }, "Minutes per person", KeyboardType.Number)
        Button(
            {
                val challengeTitle = title
                vm.change("Challenge created.") { vm.cloud.social.createChallenge(challengeTitle, checkNotNull(minutes)) }
                title = ""
                target = ""
            },
            enabled = !busy && title.isNotBlank() && minutes != null && minutes in 1..10080,
        ) { Text("Create challenge") }
    }
}

@Composable
private fun ChallengeCard(challenge: FriendChallenge, user: CloudAccount, vm: SocialViewModel, state: SocialState) {
    val end = LocalDate.ofEpochDay(challenge.endDay)
    val completed = LocalDate.now(ZoneOffset.UTC).isAfter(end)
    SocialCard("challenge-${challenge.id}", challenge.title) {
        Text("${challenge.target} min per person · ${if (completed) "Ended" else "Ends"} $end (UTC)", color = DA.muted)
        if (challenge.accepted) {
            challenge.progress.forEach { progress ->
                Text("${progress.name} · ${progress.minutes} / ${challenge.target} min")
            }
            if (challenge.ownerId == user.userId && !completed) {
                state.friends.filter { peer -> challenge.progress.none { it.userId == peer.userId } }.forEach { friend ->
                    TextButton(
                        { vm.change("Challenge invite sent.") { vm.cloud.social.invite(challenge.id, friend.userId) } },
                        enabled = !state.loading,
                    ) { Text("Invite @${friend.handle}") }
                }
            }
        } else {
            Row {
                TextButton({ vm.change { vm.cloud.social.answerChallenge(challenge.id, true) } }, enabled = !state.loading && !completed) {
                    Text("Join challenge")
                }
                TextButton({ vm.change { vm.cloud.social.answerChallenge(challenge.id, false) } }, enabled = !state.loading) {
                    Text("Decline")
                }
            }
        }
    }
}

@Composable
private fun PrivacyCard() {
    SocialCard("privacy", "Privacy") {
        Text("Stryde backs up sessions, activity types, goals and settings to your account. Private notes and place names in sessions are included. GPS tracks and photos stay on this device.")
        Text("Accepted friends see your profile, shared streak, weekly totals and challenge progress. Sessions contribute by default. Turn off Share with friends on an activity to exclude it after sync.")
        Text("Signing out stops sync. Delete your cloud account to erase its server data. Your local activity stays on this device.", color = DA.muted)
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

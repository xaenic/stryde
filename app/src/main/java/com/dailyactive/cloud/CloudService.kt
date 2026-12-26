package com.dailyactive.cloud

import com.dailyactive.ui.i18n.appString
import androidx.compose.ui.res.stringResource
import com.dailyactive.R
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.util.AtomicFile
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dailyactive.AppGraph
import com.dailyactive.BuildConfig
import com.dailyactive.DailyActiveApp
import com.dailyactive.data.GameMark
import com.dailyactive.data.Session
import com.dailyactive.domain.SyncRecord
import com.dailyactive.domain.mergeSyncRecords
import com.dailyactive.platform.refreshPlatform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement
import java.io.File
import java.time.Instant
import java.util.concurrent.TimeUnit

private const val CONFIG_URL = "https://github.com/xaenic/stryde/releases/latest/download/config.json"
private const val CONFIG_INTERVAL = 6 * 60 * 60 * 1000L
private const val PAGE_SIZE = 100

internal fun fields(vararg pairs: Pair<String, String>) = JsonObject(pairs.associate { (key, value) ->
    key to JsonPrimitive(value)
})

@Serializable
private data class TokenResponse(
    @SerialName("access_token") val access: String,
    @SerialName("refresh_token") val refresh: String,
    @SerialName("expires_in") val expiresIn: Long,
    val user: User,
) {
    @Serializable
    data class User(val id: String, val email: String = "")
}

@Serializable
private data class Credentials(
    val project: String,
    val userId: String,
    val email: String,
    val access: String,
    val refresh: String,
    val expiresAt: Long,
) {
    val account get() = "$project/$userId"
}

data class CloudAccount(val userId: String, val email: String)

sealed interface SyncStatus {
    data object Waiting : SyncStatus
    data object Syncing : SyncStatus
    data class UpToDate(val at: Instant) : SyncStatus
    data object Retry : SyncStatus
}

class CloudService(private val app: Application, private val graph: AppGraph) {
    private val prefs = app.getSharedPreferences("stryde_cloud_config", Application.MODE_PRIVATE)
    private val authFile = AtomicFile(File(app.noBackupFilesDir, "stryde-cloud-auth.json"))
    private val googleFile = AtomicFile(File(app.noBackupFilesDir, "stryde-google-auth.json"))
    private val fallback = CloudConfig(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY).validated()
    private val configLock = Mutex()
    private val authLock = Mutex()
    private val syncLock = Mutex()
    private val captureLock = Mutex()
    private val local = CloudLocal(graph)

    private val configState = MutableStateFlow(readConfig())
    val configuration = configState.asStateFlow()
    private val credentials = MutableStateFlow(readAuth())
    private val accountState = MutableStateFlow(currentAccount())
    val account = accountState.asStateFlow()
    private val statusState = MutableStateFlow<SyncStatus>(SyncStatus.Waiting)
    val status = statusState.asStateFlow()
    val social = CloudSocial(this)
    private val googleStatusState = MutableStateFlow<String?>(null)
    val googleStatus = googleStatusState.asStateFlow()
    private val googleReturnState = MutableStateFlow(false)
    val googleReturn = googleReturnState.asStateFlow()

    suspend fun beginGoogleSignIn(): Uri = authLock.withLock {
        val config = requireConfig()
        check(config.googleEnabled && currentAccount() == null)
        googleStatusState.value = null
        val attempt = GoogleAttempt.create(config.supabaseUrl)
        writePrivate(googleFile, cloudJson.encodeToString(attempt))
        attempt.authorizationUrl()
    }

    fun receiveGoogleResult(intent: Intent) {
        val uri = intent.data ?: return
        if (intent.action != Intent.ACTION_VIEW || uri.scheme != "stryde" ||
            uri.host != "oauth" || uri.path != "/callback") return
        graph.scope.launch {
            authLock.withLock {
                try {
                    val config = requireConfig()
                    check(config.googleEnabled && currentAccount() == null)
                    val attempt = withContext(Dispatchers.IO) {
                        cloudJson.decodeFromString<GoogleAttempt>(googleFile.readFully().decodeToString())
                    }
                    if (attempt.project != config.supabaseUrl || attempt.expiresAt < System.currentTimeMillis()) return@withLock
                    googleReturnState.value = true
                    val code = checkNotNull(uri.getQueryParameter("code"))
                    val token = cloudRequest(
                        "${config.supabaseUrl}/auth/v1/token?grant_type=pkce",
                        fields("auth_code" to code, "code_verifier" to attempt.verifier), config,
                    )
                    saveAuth(config, cloudJson.decodeFromString(token))
                    withContext(Dispatchers.IO) { googleFile.delete() }
                    googleStatusState.value = null
                    schedule()
                    enqueue()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    googleStatusState.value = appString(R.string.cloud_google_failed)
                }
            }
        }
    }

    fun consumeGoogleReturn() { googleReturnState.value = false }

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    fun start() {
        graph.scope.launch {
            combine(configuration, credentials) { config, auth -> auth?.account?.takeIf { auth.project == config?.supabaseUrl } }
                .distinctUntilChanged()
                .flatMapLatest { account ->
                    if (account == null) flowOf(null) else combine(
                        graph.sessions.all, graph.types.all, graph.settings.settings,
                        graph.db.goals().observeTypeGoals(), graph.db.goals().observePlan(),
                    ) { _, _, _, _, _ -> account }
                }
                .filterNotNull()
                .debounce(750)
                .collect { account ->
                    try {
                        captureLock.withLock {
                            if (credentials.value?.account == account && currentAccount() != null) local.collect(account)
                        }
                        enqueue()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        statusState.value = SyncStatus.Retry
                    }
                }
        }
        if (account.value != null) schedule()
    }

    suspend fun refreshConfig() = configLock.withLock {
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("checked", 0) in 0 until CONFIG_INTERVAL) return@withLock
        val config = try {
            cloudJson.decodeFromString<CloudConfig>(cloudRequest(CONFIG_URL))
        } catch (error: CancellationException) {
            throw error
        } catch (error: CloudHttpError) {
            if (error.status == 404) CloudConfig() else return@withLock
        } catch (_: Exception) {
            return@withLock
        }
        acceptConfiguration(config)
    }

    internal fun acceptConfiguration(config: CloudConfig) {
        prefs.edit().putString("config", cloudJson.encodeToString(config))
            .putLong("checked", System.currentTimeMillis()).apply()
        configState.value = if (config.enabled) config.validated() ?: fallback else null
        accountState.value = currentAccount()
        if (account.value != null) schedule()
    }

    suspend fun requestCode(email: String) {
        val config = requireConfig()
        cloudRequest(
            "${config.supabaseUrl}/auth/v1/otp",
            JsonObject(mapOf("email" to JsonPrimitive(email), "create_user" to JsonPrimitive(true))),
            config,
        )
    }

    suspend fun verifyCode(email: String, code: String) = authLock.withLock {
        val config = requireConfig()
        val body = fields("email" to email, "token" to code, "type" to "email")
        val response = cloudRequest("${config.supabaseUrl}/auth/v1/verify", body, config)
        saveAuth(config, cloudJson.decodeFromString(response))
        statusState.value = SyncStatus.Waiting
        schedule()
        enqueue()
    }

    suspend fun signOut() = syncLock.withLock {
        authLock.withLock { clearAuth() }
    }

    suspend fun deleteAccount() = syncLock.withLock {
        val account = credentials.value?.account ?: error(appString(R.string.cloud_sign_in_first))
        rpc("delete_stryde_account", JsonObject(emptyMap()))
        authLock.withLock { clearAuth() }
        captureLock.withLock { graph.db.cloudLedger().clear(account) }
    }

    fun sharing(session: Session) = graph.db.cloudLedger().observePrivacy(privacyKey(session))

    suspend fun share(session: Session, enabled: Boolean) {
        captureLock.withLock {
            graph.db.goals().setMark(GameMark(privacyKey(session), if (enabled) 1L else 0L))
            credentials.value?.account?.takeIf { currentAccount() != null }?.let { local.collect(it) }
        }
        enqueue()
    }

    fun enqueue() {
        if (currentAccount() == null) return
        work()?.enqueueUniqueWork(
            "stryde-cloud-sync", ExistingWorkPolicy.KEEP,
            OneTimeWorkRequestBuilder<CloudWorker>().setConstraints(network).build(),
        )
    }

    internal suspend fun sync(): Boolean {
        refreshConfig()
        return syncLock.withLock {
            val auth = credentials.value?.takeIf { it.project == configState.value?.supabaseUrl } ?: return@withLock true
            statusState.value = SyncStatus.Syncing
            try {
                val remote = pull()
                val device = local.collect(auth.account)
                val onServer = remote.associateBy { it.key }
                val changes = mergeSyncRecords(device, remote).filter { it != onServer[it.key] }
                val winners = changes.chunked(40).flatMap { batch ->
                    readRecords(rpc("write_stryde_records", JsonObject(mapOf("p_records" to cloudJson.encodeToJsonElement(batch)))))
                }
                val all = mergeSyncRecords(remote, winners)
                if (!local.apply(auth.account, all)) {
                    statusState.value = SyncStatus.Retry
                    return@withLock false
                }
                refreshPlatform(app)
                statusState.value = SyncStatus.UpToDate(Instant.now())
                true
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                statusState.value = SyncStatus.Retry
                currentAccount() == null
            }
        }
    }

    private suspend fun pull(): List<SyncRecord> = buildList {
        var cursor = ""
        do {
            val page = readRecords(rpc("read_stryde_records", fields("p_after" to cursor)))
            addAll(page)
            cursor = page.lastOrNull()?.key ?: cursor
        } while (page.size == PAGE_SIZE)
    }

    private fun readRecords(json: String) = cloudJson.decodeFromString<List<SyncRecord>>(json)

    internal suspend fun rpc(name: String, body: JsonElement): String {
        val config = requireConfig()
        val auth = validAuth(config)
        return try {
            cloudRequest("${config.supabaseUrl}/rest/v1/rpc/$name", body, config, auth.access)
        } catch (error: CloudHttpError) {
            if (error.status != 401) throw error
            val renewed = validAuth(config, rejectedToken = auth.access)
            cloudRequest("${config.supabaseUrl}/rest/v1/rpc/$name", body, config, renewed.access)
        }
    }

    private suspend fun validAuth(config: CloudConfig, rejectedToken: String? = null) = authLock.withLock {
        val auth = credentials.value?.takeIf { it.project == config.supabaseUrl && configState.value == config }
            ?: error(appString(R.string.cloud_sign_in_first))
        if (auth.expiresAt > System.currentTimeMillis() + 60_000 && auth.access != rejectedToken) return@withLock auth
        try {
            val response = cloudRequest(
                "${config.supabaseUrl}/auth/v1/token?grant_type=refresh_token",
                fields("refresh_token" to auth.refresh), config,
            )
            saveAuth(config, cloudJson.decodeFromString(response))
        } catch (error: CloudHttpError) {
            if (error.status in listOf(400, 401, 403)) clearAuth()
            throw error
        }
    }

    private suspend fun saveAuth(config: CloudConfig, token: TokenResponse): Credentials {
        val auth = Credentials(config.supabaseUrl, token.user.id, token.user.email, token.access, token.refresh,
            System.currentTimeMillis() + token.expiresIn * 1000)
        writePrivate(authFile, cloudJson.encodeToString(auth))
        credentials.value = auth
        accountState.value = currentAccount()
        return auth
    }

    private suspend fun writePrivate(file: AtomicFile, content: String) = withContext(Dispatchers.IO) {
        val output = file.startWrite()
        try {
            output.write(content.encodeToByteArray())
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }

    private suspend fun clearAuth() {
        withContext(Dispatchers.IO) {
            authFile.delete()
            googleFile.delete()
        }
        credentials.value = null
        accountState.value = null
        statusState.value = SyncStatus.Waiting
        work()?.cancelUniqueWork("stryde-cloud-periodic")
    }

    private fun readAuth() = runCatching { cloudJson.decodeFromString<Credentials>(authFile.readFully().decodeToString()) }.getOrNull()

    private fun readConfig(): CloudConfig? {
        val cached = prefs.getString("config", null)?.let { runCatching { cloudJson.decodeFromString<CloudConfig>(it) }.getOrNull() }
        return if (cached?.enabled == false) null else cached?.validated() ?: fallback
    }

    private fun currentAccount() = credentials.value
        ?.takeIf { it.project == configState.value?.supabaseUrl }
        ?.let { CloudAccount(it.userId, it.email) }

    private fun requireConfig() = checkNotNull(configState.value) { appString(R.string.cloud_cloud_is_unavailable) }

    private fun work() = runCatching { WorkManager.getInstance(app) }.getOrNull()

    private fun schedule() {
        work()?.enqueueUniquePeriodicWork(
            "stryde-cloud-periodic", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<CloudWorker>(15, TimeUnit.MINUTES).setConstraints(network).build(),
        )
    }

    private companion object {
        val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
    }
}

class CloudWorker(context: android.content.Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result =
        if ((applicationContext as DailyActiveApp).graph.cloud.sync()) Result.success() else Result.retry()
}

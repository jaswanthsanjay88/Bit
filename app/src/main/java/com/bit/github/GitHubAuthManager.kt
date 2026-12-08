package com.bit.github

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.bit.BuildConfig
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Manages GitHub authentication lifecycle, Device Authorization Grant,
 * Keystore-backed encrypted token storage, and automatic token refresh.
 */
class GitHubAuthManager(
    private val context: Context,
    val apiClient: GitHubApiClient = GitHubApiClient(),
    val clientIdProvider: () -> String = { BuildConfig.GITHUB_CLIENT_ID }
) {
    companion object {
        private const val TAG = "GitHubAuthManager"
        private const val PREFS_FILE = "bit_github_keystore"
        private const val KEY_CREDENTIAL_JSON = "credential_json"

        @Volatile
        private var instance: GitHubAuthManager? = null

        fun getInstance(context: Context): GitHubAuthManager {
            return instance ?: synchronized(this) {
                instance ?: GitHubAuthManager(context.applicationContext).also { instance = it }
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val prefs: SharedPreferences by lazy {
        try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                PREFS_FILE,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize EncryptedSharedPreferences, fallback to standard private", e)
            context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
        }
    }

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<GitHubConnectionState> = _state.asStateFlow()

    val isOAuthConfigured: Boolean
        get() = clientIdProvider().trim().isNotBlank()

    private var pollingJob: Job? = null
    private var activeDeviceCode: GitHubDeviceCode? = null

    private fun loadInitialState(): GitHubConnectionState {
        val cred = loadCredential()
        return if (cred != null) {
            GitHubConnectionState(
                login = cred.login,
                avatarUrl = cred.avatarUrl,
                isConnected = true,
                isBusy = false,
                message = "Connected as @${cred.login}"
            )
        } else {
            GitHubConnectionState()
        }
    }

    fun loadCredential(): GitHubCredential? {
        val raw = prefs.getString(KEY_CREDENTIAL_JSON, null) ?: return null
        return try {
            json.decodeFromString<GitHubCredential>(raw)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to deserialize GitHubCredential: ${e.message}")
            null
        }
    }

    private fun saveCredential(credential: GitHubCredential?) {
        if (credential == null) {
            prefs.edit().remove(KEY_CREDENTIAL_JSON).apply()
        } else {
            prefs.edit().putString(KEY_CREDENTIAL_JSON, json.encodeToString(credential)).apply()
        }
    }

    fun startDeviceFlow(workflow: Boolean = false) {
        cancelSignIn()
        val clientId = clientIdProvider().trim()
        if (clientId.isBlank()) {
            _state.value = _state.value.copy(
                error = "GitHub sign-in is unavailable in this build. Use a Personal Access Token instead.",
                isBusy = false
            )
            return
        }

        pollingJob = scope.launch {
            _state.value = _state.value.copy(
                isBusy = true,
                error = null,
                message = "Requesting device code from GitHub…"
            )
            try {
                val code = apiClient.requestDeviceCode(clientId, workflow)
                activeDeviceCode = code
                _state.value = _state.value.copy(
                    isBusy = false,
                    deviceCode = code,
                    message = "Enter code ${code.userCode} on GitHub to approve access."
                )

                pollForToken(clientId, code)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Device flow error: ${e.message}")
                _state.value = _state.value.copy(
                    isBusy = false,
                    deviceCode = null,
                    error = redactGitHubSecrets(e.message ?: "Failed to start GitHub authorization")
                )
            }
        }
    }

    private suspend fun pollForToken(clientId: String, code: GitHubDeviceCode) {
        val deadline = System.currentTimeMillis() + (code.expiresIn * 1000L)
        var intervalMs = code.interval * 1000L

        while (System.currentTimeMillis() < deadline && currentCoroutineContext().isActive) {
            delay(intervalMs)
            if (System.currentTimeMillis() >= deadline) break

            when (val resp = apiClient.pollDeviceToken(clientId, code.deviceCode)) {
                is GitHubApiClient.DeviceTokenResponse.Success -> {
                    // Token acquired! Fetch user profile
                    val profile = apiClient.getUserProfile(resp.accessToken)
                    val now = System.currentTimeMillis()
                    val credential = GitHubCredential(
                        token = resp.accessToken,
                        login = profile.login,
                        avatarUrl = profile.avatarUrl,
                        oauth = true,
                        refreshToken = resp.refreshToken,
                        expiresAt = now + (resp.expiresInSeconds * 1000L),
                        refreshExpiresAt = now + (resp.refreshExpiresInSeconds * 1000L),
                        scopes = resp.scopes,
                        clientId = clientId
                    )
                    mutex.withLock {
                        saveCredential(credential)
                    }
                    activeDeviceCode = null
                    _state.value = GitHubConnectionState(
                        login = profile.login,
                        avatarUrl = profile.avatarUrl,
                        isConnected = true,
                        isBusy = false,
                        deviceCode = null,
                        message = "Connected as @${profile.login}"
                    )
                    return
                }
                is GitHubApiClient.DeviceTokenResponse.Error -> {
                    when (resp.error) {
                        "authorization_pending" -> {
                            // User hasn't finished typing the code yet, keep waiting
                        }
                        "slow_down" -> {
                            intervalMs = maxOf(intervalMs + 5000L, resp.interval * 1000L)
                        }
                        "expired_token" -> {
                            activeDeviceCode = null
                            _state.value = _state.value.copy(
                                isBusy = false,
                                deviceCode = null,
                                error = "The authorization code expired. Please request a new code."
                            )
                            return
                        }
                        "access_denied" -> {
                            activeDeviceCode = null
                            _state.value = _state.value.copy(
                                isBusy = false,
                                deviceCode = null,
                                error = "GitHub authorization was declined."
                            )
                            return
                        }
                        else -> {
                            activeDeviceCode = null
                            _state.value = _state.value.copy(
                                isBusy = false,
                                deviceCode = null,
                                error = "GitHub sign-in error: ${resp.description.ifBlank { resp.error }}"
                            )
                            return
                        }
                    }
                }
            }
        }

        activeDeviceCode = null
        _state.value = _state.value.copy(
            isBusy = false,
            deviceCode = null,
            error = "Sign-in timed out. Please try again."
        )
    }

    fun checkDeviceFlowOnResume() {
        val code = activeDeviceCode ?: return
        val clientId = clientIdProvider().trim()
        if (clientId.isBlank()) return

        scope.launch {
            try {
                val resp = apiClient.pollDeviceToken(clientId, code.deviceCode)
                if (resp is GitHubApiClient.DeviceTokenResponse.Success) {
                    val profile = apiClient.getUserProfile(resp.accessToken)
                    val now = System.currentTimeMillis()
                    val credential = GitHubCredential(
                        token = resp.accessToken,
                        login = profile.login,
                        avatarUrl = profile.avatarUrl,
                        oauth = true,
                        refreshToken = resp.refreshToken,
                        expiresAt = now + (resp.expiresInSeconds * 1000L),
                        refreshExpiresAt = now + (resp.refreshExpiresInSeconds * 1000L),
                        scopes = resp.scopes,
                        clientId = clientId
                    )
                    mutex.withLock {
                        saveCredential(credential)
                    }
                    cancelSignIn()
                    _state.value = GitHubConnectionState(
                        login = profile.login,
                        avatarUrl = profile.avatarUrl,
                        isConnected = true,
                        isBusy = false,
                        deviceCode = null,
                        message = "Connected as @${profile.login}"
                    )
                }
            } catch (e: Exception) {
                Log.d(TAG, "Resume check poll: ${e.message}")
            }
        }
    }

    fun refreshConnection() {
        scope.launch {
            _state.value = _state.value.copy(isBusy = true, error = null)
            try {
                val token = getValidAccessToken()
                if (token != null) {
                    val profile = apiClient.getUserProfile(token)
                    val cred = loadCredential()
                    if (cred != null) {
                        saveCredential(cred.copy(login = profile.login, avatarUrl = profile.avatarUrl))
                    }
                    _state.value = GitHubConnectionState(
                        login = profile.login,
                        avatarUrl = profile.avatarUrl,
                        isConnected = true,
                        isBusy = false,
                        message = "Connection refreshed for @${profile.login}"
                    )
                } else {
                    _state.value = GitHubConnectionState(
                        isConnected = false,
                        isBusy = false,
                        error = "No active GitHub connection to refresh."
                    )
                }
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    isBusy = false,
                    error = redactGitHubSecrets(e.message ?: "Failed to refresh connection")
                )
            }
        }
    }

    fun connectWithPat(pat: String) {
        val clean = pat.trim()
        if (clean.isBlank()) {
            _state.value = _state.value.copy(error = "Personal access token cannot be empty.")
            return
        }
        cancelSignIn()
        scope.launch {
            _state.value = _state.value.copy(isBusy = true, error = null)
            try {
                val profile = apiClient.getUserProfile(clean)
                val credential = GitHubCredential(
                    token = clean,
                    login = profile.login,
                    avatarUrl = profile.avatarUrl,
                    oauth = false,
                    scopes = "repo"
                )
                mutex.withLock {
                    saveCredential(credential)
                }
                _state.value = GitHubConnectionState(
                    login = profile.login,
                    avatarUrl = profile.avatarUrl,
                    isConnected = true,
                    isBusy = false,
                    message = "Connected with Personal Access Token as @${profile.login}"
                )
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    isBusy = false,
                    error = redactGitHubSecrets("Invalid Personal Access Token: ${e.message}")
                )
            }
        }
    }

    fun disconnect() {
        cancelSignIn()
        scope.launch {
            mutex.withLock {
                saveCredential(null)
            }
            _state.value = GitHubConnectionState(
                isConnected = false,
                isBusy = false,
                message = "Disconnected from GitHub."
            )
        }
    }

    fun cancelSignIn() {
        pollingJob?.cancel()
        pollingJob = null
        activeDeviceCode = null
        _state.value = _state.value.copy(isBusy = false, deviceCode = null)
    }

    suspend fun getValidAccessToken(): String? = mutex.withLock {
        var cred = loadCredential() ?: return null
        val now = System.currentTimeMillis()

        // If OAuth and expiring within 60s, refresh using refreshToken
        if (cred.oauth && cred.refreshToken != null && cred.expiresAt != null && cred.expiresAt <= (now + 60_000L)) {
            val clientId = cred.clientId.ifBlank { clientIdProvider() }
            if (clientId.isNotBlank()) {
                when (val resp = apiClient.refreshUserToken(clientId, cred.refreshToken)) {
                    is GitHubApiClient.DeviceTokenResponse.Success -> {
                        cred = cred.copy(
                            token = resp.accessToken,
                            refreshToken = resp.refreshToken ?: cred.refreshToken,
                            expiresAt = now + (resp.expiresInSeconds * 1000L),
                            refreshExpiresAt = now + (resp.refreshExpiresInSeconds * 1000L)
                        )
                        saveCredential(cred)
                    }
                    is GitHubApiClient.DeviceTokenResponse.Error -> {
                        Log.w(TAG, "Token refresh failed: ${resp.description}")
                    }
                }
            }
        }
        return cred.token
    }
}

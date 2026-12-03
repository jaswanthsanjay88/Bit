package com.bit.mcp

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.minutes

private const val TAG = "McpOAuthCoordinator"
private const val TOKEN_REFRESH_LEEWAY_MS = 60_000L
private val OAUTH_CALLBACK_TIMEOUT = 5.minutes
internal const val DEFAULT_MCP_REDIRECT_URI = "bit://oauth/callback"

/**
 * Coordinates OAuth 2.1 authorization, code redirects, token storage, and background token refresh.
 */
class McpOAuthCoordinator(
    private val oauthClient: McpOAuthClient = McpOAuthClient(),
    private val updateStatus: (String, McpStatus) -> Unit,
    private val onOAuthUpdated: suspend (String, McpOAuthState?) -> Unit,
    private val getCurrentConfig: (String) -> McpServerConfig?,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
    private val autoMarkConnectedOnAuth: Boolean = true,
) {
    private val authorizationJobs = ConcurrentHashMap<String, Job>()
    private val refreshLocks = ConcurrentHashMap<String, Mutex>()

    fun startAuthorization(config: McpServerConfig, context: Context) {
        authorizationJobs.remove(config.id)?.cancel()
        val job = scope.launch {
            updateStatus(config.id, McpStatus.Authorizing)
            try {
                authorize(config, context.applicationContext)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "OAuth authorization failed for ${config.name}", e)
                updateStatus(config.id, McpStatus.Error.from(e, fallbackMessage = "OAuth authorization failed"))
            }
        }
        authorizationJobs[config.id] = job
        job.invokeOnCompletion { authorizationJobs.remove(config.id, job) }
    }

    fun cancelAuthorization(configId: String) {
        authorizationJobs.remove(configId)?.cancel()
        updateStatus(configId, McpStatus.NeedsAuthorization())
    }

    fun forget(configId: String) {
        authorizationJobs.remove(configId)?.cancel()
        refreshLocks.remove(configId)
    }

    suspend fun clearAuthorization(config: McpServerConfig): McpServerConfig {
        onOAuthUpdated(config.id, null)
        return config.clone(commonOptions = config.commonOptions.copy(oauth = null))
    }

    /**
     * Serializes token refresh per server ID. Validates expiry with leeway and refreshes with AS.
     * When [forceRefresh] is true (e.g. after a 401 rejection), refreshes even if local expiry has not elapsed.
     */
    suspend fun ensureFreshToken(
        configInput: McpServerConfig,
        forceRefresh: Boolean = false,
    ): McpServerConfig {
        val lock = refreshLocks.computeIfAbsent(configInput.id) { Mutex() }
        return lock.withLock {
            val config = getCurrentConfig(configInput.id) ?: configInput
            val oauth = config.commonOptions.oauth ?: return@withLock config
            if (!oauth.enabled) return@withLock config

            val expired = oauth.expiresAt > 0 &&
                System.currentTimeMillis() >= oauth.expiresAt - TOKEN_REFRESH_LEEWAY_MS
            val needsRefresh = forceRefresh || expired || oauth.accessToken.isNullOrBlank()
            if (!needsRefresh) return@withLock config

            val refreshTokenValue = oauth.refreshToken
            val tokenEndpoint = oauth.tokenEndpoint
            val clientId = oauth.clientId
            if (refreshTokenValue.isNullOrBlank() || tokenEndpoint.isNullOrBlank() || clientId.isNullOrBlank()) {
                if (forceRefresh && !oauth.accessToken.isNullOrBlank()) {
                    val cleared = oauth.copy(accessToken = null, expiresAt = 0L)
                    onOAuthUpdated(config.id, cleared)
                    return@withLock config.clone(commonOptions = config.commonOptions.copy(oauth = cleared))
                }
                return@withLock config
            }

            runCatching {
                val token = oauthClient.refreshToken(
                    tokenEndpoint = tokenEndpoint,
                    clientId = clientId,
                    clientSecret = oauth.clientSecret,
                    refreshToken = refreshTokenValue,
                    resource = McpOAuthClient.canonicalResource(config.serverUrl),
                    scope = oauth.scope,
                )
                val updated = oauth.copy(
                    accessToken = token.accessToken,
                    refreshToken = token.refreshToken ?: refreshTokenValue,
                    expiresAt = computeExpiry(token.expiresIn),
                    scope = token.scope ?: oauth.scope,
                )
                onOAuthUpdated(config.id, updated)
                config.clone(commonOptions = config.commonOptions.copy(oauth = updated))
            }.getOrElse { err ->
                Log.w(TAG, "Token refresh failed for ${config.name}: ${err.message}")
                val isAuthGrantRejected = err.message?.contains("HTTP 400") == true ||
                    err.message?.contains("HTTP 401") == true
                if (isAuthGrantRejected || forceRefresh) {
                    val cleared = oauth.copy(
                        accessToken = null,
                        refreshToken = if (isAuthGrantRejected) null else oauth.refreshToken,
                        expiresAt = 0L
                    )
                    onOAuthUpdated(config.id, cleared)
                    config.clone(commonOptions = config.commonOptions.copy(oauth = cleared))
                } else {
                    config
                }
            }
        }
    }

    private suspend fun authorize(config: McpServerConfig, appContext: Context) {
        val serverUrl = config.serverUrl
        val existingOAuth = config.commonOptions.oauth
        var authEndpoint = existingOAuth?.authorizationEndpoint?.takeIf { it.isNotBlank() }
        var tokenEndpoint = existingOAuth?.tokenEndpoint?.takeIf { it.isNotBlank() }
        var regEndpoint = existingOAuth?.registrationEndpoint?.takeIf { it.isNotBlank() }
        var clientId = existingOAuth?.clientId?.takeIf { it.isNotBlank() }
        var clientSecret = existingOAuth?.clientSecret?.takeIf { it.isNotBlank() }
        var oauthScope = existingOAuth?.scope?.takeIf { it.isNotBlank() }
        val useLoopback = existingOAuth?.useLoopbackRedirect == true

        // 1. Metadata Discovery
        if (authEndpoint.isNullOrBlank() || tokenEndpoint.isNullOrBlank()) {
            val prm = runCatching { oauthClient.discoverProtectedResource(serverUrl) }.getOrNull()
            val asIssuer = prm?.authorizationServers?.firstOrNull() ?: serverUrl
            val asMeta = oauthClient.discoverAuthorizationServer(asIssuer)

            authEndpoint = authEndpoint ?: asMeta.authorizationEndpoint
                ?: error("Authorization server metadata missing authorization_endpoint")
            tokenEndpoint = tokenEndpoint ?: asMeta.tokenEndpoint
                ?: error("Authorization server metadata missing token_endpoint")
            regEndpoint = regEndpoint ?: asMeta.registrationEndpoint
            if (oauthScope.isNullOrBlank()) {
                oauthScope = prm?.scopesSupported?.joinToString(" ")
                    ?: asMeta.scopesSupported?.joinToString(" ")
            }
        }

        // Optionally start local 127.0.0.1 loopback HTTP receiver (RFC 8252) when custom bit:// redirects are unsupported
        val loopbackSocket = if (useLoopback) {
            withContext(Dispatchers.IO) {
                ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).apply {
                    soTimeout = OAUTH_CALLBACK_TIMEOUT.inWholeMilliseconds.toInt()
                }
            }
        } else null

        try {
            val redirectUri = if (loopbackSocket != null) {
                "http://127.0.0.1:${loopbackSocket.localPort}/callback"
            } else {
                DEFAULT_MCP_REDIRECT_URI
            }

            // 2. Dynamic Client Registration (RFC 7591) when no pre-registered clientId was provided
            if (clientId.isNullOrBlank()) {
                if (!regEndpoint.isNullOrBlank()) {
                    val reg = oauthClient.registerClient(
                        registrationEndpoint = regEndpoint,
                        clientName = config.name.ifBlank { "BIT Android" },
                        redirectUri = redirectUri,
                        scope = oauthScope,
                    )
                    clientId = reg.clientId
                    clientSecret = clientSecret ?: reg.clientSecret
                } else {
                    error("No client_id provided and authorization server does not support dynamic client registration")
                }
            }

            // 3. Construct PKCE & State
            val pkce = oauthClient.createPkce()
            val stateToken = UUID.randomUUID().toString()
            val canonicalRes = McpOAuthClient.canonicalResource(serverUrl)

            val authUrl = oauthClient.buildAuthorizationUrl(
                authorizationEndpoint = authEndpoint,
                clientId = clientId,
                redirectUri = redirectUri,
                scope = oauthScope,
                state = stateToken,
                pkce = pkce,
                resource = canonicalRes,
            )

            // Subscribe BEFORE launching browser to avoid missing fast/instant redirects
            val callbackDeferred = if (loopbackSocket != null) {
                scope.async(Dispatchers.IO) {
                    awaitLoopbackCallback(loopbackSocket, stateToken)
                }
            } else {
                scope.async(start = CoroutineStart.UNDISPATCHED) {
                    McpOAuthCallbackHub.results
                        .filterIsInstance<McpOAuthResult>()
                        .first {
                            when (it) {
                                is McpOAuthResult.Success -> it.state == stateToken
                                is McpOAuthResult.Error -> it.state == stateToken || it.state == null
                            }
                        }
                }
            }

            try {
                // 4. Launch Browser Intent
                withContext(Dispatchers.Main) {
                    val uri = Uri.parse(authUrl)
                    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    appContext.startActivity(intent)
                }

                // 5. Await Callback Result
                val result = withTimeoutOrNull(OAUTH_CALLBACK_TIMEOUT) {
                    callbackDeferred.await()
                } ?: error("OAuth authorization timed out (5 minutes)")

                val authCode = when (result) {
                    is McpOAuthResult.Success -> result.code
                    is McpOAuthResult.Error -> error("OAuth authorization error: ${result.error} (${result.errorDescription.orEmpty()})")
                }

                // 6. Token Exchange
                val token = oauthClient.exchangeCodeForToken(
                    tokenEndpoint = tokenEndpoint,
                    clientId = clientId,
                    clientSecret = clientSecret,
                    code = authCode,
                    redirectUri = redirectUri,
                    codeVerifier = pkce.verifier,
                    resource = canonicalRes,
                )

                val finalOAuth = McpOAuthState(
                    enabled = true,
                    clientId = clientId,
                    clientSecret = clientSecret,
                    authorizationEndpoint = authEndpoint,
                    tokenEndpoint = tokenEndpoint,
                    registrationEndpoint = regEndpoint,
                    scope = token.scope ?: oauthScope,
                    accessToken = token.accessToken,
                    refreshToken = token.refreshToken ?: existingOAuth?.refreshToken,
                    expiresAt = computeExpiry(token.expiresIn),
                    useLoopbackRedirect = useLoopback,
                )

                onOAuthUpdated(config.id, finalOAuth)
                if (autoMarkConnectedOnAuth) {
                    updateStatus(config.id, McpStatus.Connected)
                }
                Log.i(TAG, "OAuth authorization completed successfully for ${config.name}")
            } finally {
                callbackDeferred.cancel()
            }
        } finally {
            runCatching { loopbackSocket?.close() }
        }
    }

    private fun awaitLoopbackCallback(serverSocket: ServerSocket, expectedState: String): McpOAuthResult {
        while (true) {
            val client = serverSocket.accept()
            client.use { sock ->
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                val requestLine = reader.readLine().orEmpty()
                val target = requestLine.split(" ").getOrNull(1) ?: "/"
                val parsed = parseLoopbackCallbackTarget(target)

                val html = if (parsed is McpOAuthResult.Success) {
                    "<html><body style=\"font-family:sans-serif;text-align:center;padding:48px\"><h2>Authorized</h2><p>You can close this tab and return to BIT.</p></body></html>"
                } else {
                    "<html><body style=\"font-family:sans-serif;text-align:center;padding:48px\"><h2>Authorization Failed</h2><p>You can close this tab and return to BIT.</p></body></html>"
                }
                val response = buildString {
                    append("HTTP/1.1 200 OK\r\n")
                    append("Content-Type: text/html; charset=utf-8\r\n")
                    append("Content-Length: ${html.toByteArray(Charsets.UTF_8).size}\r\n")
                    append("Connection: close\r\n\r\n")
                    append(html)
                }
                sock.getOutputStream().write(response.toByteArray(Charsets.UTF_8))
                sock.getOutputStream().flush()

                if (parsed != null) {
                    val matchesState = when (parsed) {
                        is McpOAuthResult.Success -> parsed.state == expectedState
                        is McpOAuthResult.Error -> parsed.state == expectedState || parsed.state == null
                    }
                    if (matchesState) return parsed
                }
            }
        }
    }

    internal companion object {
        fun parseLoopbackCallbackTarget(target: String): McpOAuthResult? {
            val httpUrl = "http://127.0.0.1$target".toHttpUrlOrNull() ?: return null
            val state = httpUrl.queryParameter("state")
            val code = httpUrl.queryParameter("code")
            val error = httpUrl.queryParameter("error")
            val errorDesc = httpUrl.queryParameter("error_description")
            return when {
                !code.isNullOrBlank() && !state.isNullOrBlank() -> McpOAuthResult.Success(state = state, code = code)
                !error.isNullOrBlank() -> McpOAuthResult.Error(state = state, error = error, errorDescription = errorDesc)
                else -> null
            }
        }
    }

    private fun computeExpiry(expiresInSec: Long?): Long {
        if (expiresInSec == null || expiresInSec <= 0L) return 0L
        return System.currentTimeMillis() + expiresInSec * 1000L
    }
}

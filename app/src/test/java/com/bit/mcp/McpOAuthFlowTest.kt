package com.bit.mcp

import androidx.compose.ui.graphics.Color
import com.bit.ui.icons.TnIcons
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

class McpOAuthFlowTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `discoverProtectedResource and discoverAuthorizationServer parse RFC 9728 and 8414 metadata`() = runBlocking {
        val baseUrl = server.url("/mcp").toString()
        val prmUrl = server.url("/.well-known/oauth-protected-resource/custom").toString()
        val asIssuer = server.url("").toString().trimEnd('/')

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/mcp" -> MockResponse()
                        .setResponseCode(401)
                        .addHeader("WWW-Authenticate", """Bearer resource_metadata="$prmUrl"""")
                    "/.well-known/oauth-protected-resource/custom" -> MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"resource":"$baseUrl","authorization_servers":["$asIssuer"],"scopes_supported":["mcp:tools","read"]}""")
                    "/.well-known/oauth-authorization-server" -> MockResponse()
                        .setResponseCode(200)
                        .setBody(
                            """{
                                "issuer":"$asIssuer",
                                "authorization_endpoint":"$asIssuer/authorize",
                                "token_endpoint":"$asIssuer/token",
                                "registration_endpoint":"$asIssuer/register",
                                "code_challenge_methods_supported":["S256"]
                            }""".trimIndent()
                        )
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = McpOAuthClient()
        val prm = client.discoverProtectedResource(baseUrl)
        assertEquals(listOf(asIssuer), prm.authorizationServers)
        assertEquals(listOf("mcp:tools", "read"), prm.scopesSupported)

        val asMeta = client.discoverAuthorizationServer(prm.authorizationServers.first())
        assertEquals("$asIssuer/authorize", asMeta.authorizationEndpoint)
        assertEquals("$asIssuer/token", asMeta.tokenEndpoint)
        assertEquals("$asIssuer/register", asMeta.registrationEndpoint)
    }

    @Test
    fun `dynamic client registration, PKCE S256 url, and code exchange work end-to-end`() = runBlocking {
        val baseUrl = server.url("").toString().trimEnd('/')
        var capturedTokenBody = ""

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/register" -> {
                        val reqBody = request.body.readUtf8()
                        assertTrue(reqBody.contains("bit://oauth/callback"))
                        MockResponse()
                            .setResponseCode(201)
                            .setBody("""{"client_id":"dyn_client_123"}""")
                    }
                    "/token" -> {
                        capturedTokenBody = request.body.readUtf8()
                        MockResponse()
                            .setResponseCode(200)
                            .setBody("""{"access_token":"tok_abc","token_type":"Bearer","expires_in":3600,"refresh_token":"ref_xyz","scope":"mcp:tools"}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val client = McpOAuthClient()
        val reg = client.registerClient(
            registrationEndpoint = "$baseUrl/register",
            clientName = "BIT Android",
            redirectUri = DEFAULT_MCP_REDIRECT_URI,
            scope = "mcp:tools"
        )
        assertEquals("dyn_client_123", reg.clientId)

        val pkce = client.createPkce()
        val expectedChallenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(pkce.verifier.toByteArray(Charsets.US_ASCII))
        )
        assertEquals(expectedChallenge, pkce.challenge)

        val authUrl = client.buildAuthorizationUrl(
            authorizationEndpoint = "$baseUrl/authorize",
            clientId = reg.clientId,
            redirectUri = DEFAULT_MCP_REDIRECT_URI,
            scope = "mcp:tools",
            state = "state-1",
            pkce = pkce,
            resource = "$baseUrl/mcp"
        )
        assertTrue(authUrl.contains("code_challenge=${pkce.challenge}"))
        assertTrue(authUrl.contains("code_challenge_method=S256"))
        assertTrue(authUrl.contains("state=state-1"))

        val token = client.exchangeCodeForToken(
            tokenEndpoint = "$baseUrl/token",
            clientId = reg.clientId,
            clientSecret = null,
            code = "auth_code_99",
            redirectUri = DEFAULT_MCP_REDIRECT_URI,
            codeVerifier = pkce.verifier,
            resource = "$baseUrl/mcp"
        )
        assertEquals("tok_abc", token.accessToken)
        assertEquals("ref_xyz", token.refreshToken)
        assertTrue(capturedTokenBody.contains("grant_type=authorization_code"))
        assertTrue(capturedTokenBody.contains("code=auth_code_99"))
        assertTrue(capturedTokenBody.contains("code_verifier=${pkce.verifier}"))
    }

    @Test
    fun `ensureFreshToken refreshes expired or forced tokens and clears rejected grants`() = runBlocking {
        val baseUrl = server.url("").toString().trimEnd('/')
        var failWith400 = false

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == "/token") {
                    if (failWith400) {
                        return MockResponse().setResponseCode(400).setBody("""{"error":"invalid_grant"}""")
                    }
                    return MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"access_token":"fresh_tok","refresh_token":"fresh_ref","expires_in":3600}""")
                }
                return MockResponse().setResponseCode(404)
            }
        }

        var persistedState: McpOAuthState? = McpOAuthState(
            enabled = true,
            clientId = "cid",
            tokenEndpoint = "$baseUrl/token",
            accessToken = "old_tok",
            refreshToken = "old_ref",
            expiresAt = System.currentTimeMillis() + 5_000L // within 60s leeway
        )
        val baseConfig = McpServerConfig.StreamableHTTPServer(
            id = "srv-1",
            url = "$baseUrl/mcp",
            commonOptions = McpCommonOptions(enable = true, name = "Test", oauth = persistedState)
        )

        val coordinator = McpOAuthCoordinator(
            oauthClient = McpOAuthClient(),
            updateStatus = { _, _ -> },
            onOAuthUpdated = { _, state -> persistedState = state },
            getCurrentConfig = {
                baseConfig.clone(commonOptions = baseConfig.commonOptions.copy(oauth = persistedState))
            },
            scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        )

        val refreshed = coordinator.ensureFreshToken(baseConfig)
        assertEquals("fresh_tok", refreshed.commonOptions.oauth?.accessToken)
        assertEquals("fresh_ref", persistedState?.refreshToken)

        // When token refresh grant is rejected with HTTP 400, credentials are cleared so UI prompts re-auth
        failWith400 = true
        val rejected = coordinator.ensureFreshToken(refreshed, forceRefresh = true)
        assertNull(rejected.commonOptions.oauth?.accessToken)
        assertNull(rejected.commonOptions.oauth?.refreshToken)
        assertFalse(rejected.commonOptions.oauth?.isAuthorized == true)
    }

    @Test
    fun `executeJsonRpc does not mask 401 with fallback 404 and sessionRegistry refreshes on 401`() = runBlocking {
        val baseUrl = server.url("").toString().trimEnd('/')
        var expectedBearer = "Bearer refreshed_token"

        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.path == "/token") {
                    return MockResponse()
                        .setResponseCode(200)
                        .setBody("""{"access_token":"refreshed_token","refresh_token":"ref_2","expires_in":3600}""")
                }
                if (request.path == "/mcp") {
                    if (request.getHeader("Authorization") != expectedBearer) {
                        return MockResponse().setResponseCode(401).setBody("Unauthorized")
                    }
                    val reqBody = request.body.readUtf8()
                    return if (reqBody.contains("initialize")) {
                        MockResponse().setResponseCode(200).setBody("""{"jsonrpc":"2.0","id":1,"result":{}}""")
                    } else {
                        MockResponse().setResponseCode(200).setBody(
                            """{"jsonrpc":"2.0","id":2,"result":{"tools":[{"name":"echo","description":"Echo tool"}]}}"""
                        )
                    }
                }
                return MockResponse().setResponseCode(404)
            }
        }

        // Direct unauth McpClient must throw McpUnauthorizedException cleanly (even if fallback URLs would 404)
        val unauthClient = McpClient(
            McpServerConfig.StreamableHTTPServer(
                id = "srv-401",
                url = "$baseUrl/mcp",
                commonOptions = McpCommonOptions(enable = true, name = "AuthSrv")
            )
        )
        assertThrows(McpUnauthorizedException::class.java) {
            runBlocking { unauthClient.listTools() }
        }

        // Session registry connects after refreshing expired token
        var latestOAuth: McpOAuthState? = McpOAuthState(
            enabled = true,
            clientId = "cid",
            tokenEndpoint = "$baseUrl/token",
            accessToken = "stale_token",
            refreshToken = "ref_1",
            expiresAt = System.currentTimeMillis() + 3_600_000L // server rejects early -> forceRefresh path
        )
        val config = McpServerConfig.StreamableHTTPServer(
            id = "srv-sync",
            url = "$baseUrl/mcp",
            commonOptions = McpCommonOptions(enable = true, name = "SyncSrv", oauth = latestOAuth)
        )
        val statusStore = McpStatusStore()
        var discoveredTools: List<McpTool> = emptyList()
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        val coordinator = McpOAuthCoordinator(
            oauthClient = McpOAuthClient(),
            updateStatus = statusStore::update,
            onOAuthUpdated = { _, state -> latestOAuth = state },
            getCurrentConfig = { config.clone(commonOptions = config.commonOptions.copy(oauth = latestOAuth)) },
            scope = scope,
            autoMarkConnectedOnAuth = false
        )
        val registry = McpSessionRegistry(
            oauthCoordinator = coordinator,
            statusStore = statusStore,
            onToolsDiscovered = { _, tools -> discoveredTools = tools },
            scope = scope
        )

        val syncRes = registry.syncServer(config)
        assertTrue(syncRes.isSuccess)
        assertEquals(listOf("echo"), discoveredTools.map { it.name })
        assertTrue(statusStore.status.value["srv-sync"] is McpStatus.Connected)
    }

    @Test
    fun `loopback callback parser and Boxicons light dark MCP icon vectors are valid`() {
        val ok = McpOAuthCoordinator.parseLoopbackCallbackTarget("/callback?code=c123&state=s456")
        assertEquals(McpOAuthResult.Success(state = "s456", code = "c123"), ok)

        val err = McpOAuthCoordinator.parseLoopbackCallbackTarget("/callback?error=access_denied&state=s456&error_description=Cancelled")
        assertEquals(
            McpOAuthResult.Error(state = "s456", error = "access_denied", errorDescription = "Cancelled"),
            err
        )

        assertNotNull(TnIcons.Mcp)
        assertNotNull(TnIcons.McpLight)
        assertNotNull(TnIcons.McpDark)
        assertEquals(24f, TnIcons.McpLight.viewportWidth)
        assertEquals(24f, TnIcons.McpLight.viewportHeight)
        val lightIcon = TnIcons.mcpVector(Color.Black)
        val darkIcon = TnIcons.mcpVector(Color.White)
        assertEquals(lightIcon.root.size, darkIcon.root.size)
        assertEquals(2, lightIcon.root.size)
    }
}

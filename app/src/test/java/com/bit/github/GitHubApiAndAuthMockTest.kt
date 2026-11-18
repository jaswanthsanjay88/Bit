package com.bit.github

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Mock server unit tests for GitHub OAuth Device Flow, Token Refresh,
 * error handling (slow_down, expired, access_denied), and security redaction.
 */
class GitHubApiAndAuthMockTest {

    private lateinit var server: MockWebServer
    private lateinit var apiClient: GitHubApiClient
    private lateinit var baseUrl: String

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        baseUrl = server.url("").toString().removeSuffix("/")
        apiClient = GitHubApiClient(
            authBaseUrl = baseUrl,
            apiBaseUrl = baseUrl
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun testSuccessfulDeviceCodeRequest() = runBlocking {
        val mockJson = """
            {
                "device_code": "3584d83530557fdd1f46af8289938c0f5ffceb37",
                "user_code": "WDJB-MJHT",
                "verification_uri": "https://github.com/login/device",
                "expires_in": 900,
                "interval": 5
            }
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody(mockJson))

        val result = apiClient.requestDeviceCode("test_client_id", workflow = false)
        assertEquals("WDJB-MJHT", result.userCode)
        assertEquals("3584d83530557fdd1f46af8289938c0f5ffceb37", result.deviceCode)
        assertEquals(900L, result.expiresIn)
        assertEquals(5L, result.interval)

        val recorded = server.takeRequest()
        assertEquals("/login/device/code", recorded.path)
        assertTrue(recorded.body.readUtf8().contains("client_id=test_client_id"))
    }

    @Test
    fun testSuccessfulTokenPolling() = runBlocking {
        val mockJson = """
            {
                "access_token": "ghu_16C7e42F292c6912E7710c838347Ae178B4a",
                "token_type": "bearer",
                "scope": "repo",
                "refresh_token": "ghr_1B4a2e77838347Ae178B4a16C7e42F292c6912E7",
                "expires_in": 28800,
                "refresh_token_expires_in": 15897600
            }
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody(mockJson))

        val resp = apiClient.pollDeviceToken("test_client_id", "dev_123")
        assertTrue(resp is GitHubApiClient.DeviceTokenResponse.Success)
        val success = resp as GitHubApiClient.DeviceTokenResponse.Success
        assertEquals("ghu_16C7e42F292c6912E7710c838347Ae178B4a", success.accessToken)
        assertEquals("ghr_1B4a2e77838347Ae178B4a16C7e42F292c6912E7", success.refreshToken)
        assertEquals(28800L, success.expiresInSeconds)
        assertEquals(15897600L, success.refreshExpiresInSeconds)
    }

    @Test
    fun testExpiredCodeHandling() = runBlocking {
        val mockJson = """
            {
                "error": "expired_token",
                "error_description": "The device code has expired.",
                "error_uri": "https://docs.github.com/developers/apps/authorizing-oauth-apps#error-codes-for-the-device-flow"
            }
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody(mockJson))

        val resp = apiClient.pollDeviceToken("test_client_id", "expired_dev_code")
        assertTrue(resp is GitHubApiClient.DeviceTokenResponse.Error)
        val err = resp as GitHubApiClient.DeviceTokenResponse.Error
        assertEquals("expired_token", err.error)
        assertTrue(err.description.contains("expired"))
    }

    @Test
    fun testSlowDownIntervalIncrease() = runBlocking {
        val mockJson = """
            {
                "error": "slow_down",
                "error_description": "Too many requests. Back off.",
                "interval": 10
            }
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody(mockJson))

        val resp = apiClient.pollDeviceToken("test_client_id", "dev_code")
        assertTrue(resp is GitHubApiClient.DeviceTokenResponse.Error)
        val err = resp as GitHubApiClient.DeviceTokenResponse.Error
        assertEquals("slow_down", err.error)
        assertEquals(10L, err.interval)
    }

    @Test
    fun testAccessDeniedHandling() = runBlocking {
        val mockJson = """
            {
                "error": "access_denied",
                "error_description": "The user canceled the authorization request."
            }
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody(mockJson))

        val resp = apiClient.pollDeviceToken("test_client_id", "dev_code")
        assertTrue(resp is GitHubApiClient.DeviceTokenResponse.Error)
        val err = resp as GitHubApiClient.DeviceTokenResponse.Error
        assertEquals("access_denied", err.error)
        assertTrue(err.description.contains("canceled") || err.description.contains("authorization"))
    }

    @Test
    fun testTokenRefreshGrant() = runBlocking {
        val mockJson = """
            {
                "access_token": "ghu_NEW_TOKEN_12345",
                "token_type": "bearer",
                "scope": "repo",
                "refresh_token": "ghr_NEW_REFRESH_TOKEN_67890",
                "expires_in": 28800,
                "refresh_token_expires_in": 15897600
            }
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody(mockJson))

        val resp = apiClient.refreshUserToken("test_client_id", "ghr_OLD_REFRESH")
        assertTrue(resp is GitHubApiClient.DeviceTokenResponse.Success)
        val success = resp as GitHubApiClient.DeviceTokenResponse.Success
        assertEquals("ghu_NEW_TOKEN_12345", success.accessToken)
        assertEquals("ghr_NEW_REFRESH_TOKEN_67890", success.refreshToken)

        val recorded = server.takeRequest()
        val reqBody = recorded.body.readUtf8()
        assertTrue(reqBody.contains("grant_type=refresh_token"))
        assertTrue(reqBody.contains("refresh_token=ghr_OLD_REFRESH"))
    }

    @Test
    fun testGetUserProfile() = runBlocking {
        val mockJson = """
            {
                "login": "octocat",
                "id": 1,
                "avatar_url": "https://github.com/images/error/octocat_happy.gif",
                "name": "monalisa octocat",
                "email": "octocat@github.com"
            }
        """.trimIndent()

        server.enqueue(MockResponse().setResponseCode(200).setBody(mockJson))

        val profile = apiClient.getUserProfile("test_token")
        assertEquals("octocat", profile.login)
        assertEquals("https://github.com/images/error/octocat_happy.gif", profile.avatarUrl)
        assertEquals("monalisa octocat", profile.name)

        val recorded = server.takeRequest()
        assertEquals("/user", recorded.path)
        assertEquals("Bearer test_token", recorded.getHeader("Authorization"))
    }

    @Test
    fun testRedactGitHubSecrets() {
        val raw1 = "Cloning with token ghu_16C7e42F292c6912E7710c838347Ae178B4a into dir"
        assertEquals("Cloning with token [hidden] into dir", redactGitHubSecrets(raw1))

        val raw2 = "Using classic PAT ghp_abc123xyz456 for authentication"
        assertEquals("Using classic PAT [hidden] for authentication", redactGitHubSecrets(raw2))

        val raw3 = "Remote origin url https://ghp_secretToken@github.com/user/repo.git"
        assertEquals("Remote origin url https://github.com/user/repo.git", redactGitHubSecrets(raw3))

        val raw4 = "Fine grained token github_pat_11AAAAAAA_abcdef123456"
        assertEquals("Fine grained token [hidden]", redactGitHubSecrets(raw4))
    }

    @Test
    fun testCleanOriginUrlValidation() {
        val url = parseGitHubRepoUrl("https://github.com/facebook/react")
        assertEquals("https://github.com/facebook/react.git", url)

        val shortUrl = parseGitHubRepoUrl("facebook/react")
        assertEquals("https://github.com/facebook/react.git", shortUrl)

        assertFalse(url.contains("@"))
        assertFalse(url.contains("token"))
    }
}

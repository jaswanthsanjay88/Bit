package com.bit.agent.harness.tools

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Base64

class PortedGitHubAndRemoteToolsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer

    @Before
    fun setup() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun teardown() {
        server.shutdown()
    }

    @Test
    fun secretRedactor_scrubsTokensPasswordsAndUrlsWithoutCorruptingCommits() {
        val raw = """
            Authorization: Bearer ghp_AbCdEfGhIjKlMnOpQrStUvWxYz123456
            OPENAI_API_KEY=sk-proj-1234567890abcdef1234
            url: https://alice:supersecret99@github.com/org/repo.git
            commit a1b2c3d4e5f60718293a4b5c6d7e8f9a0b1c2d3e
        """.trimIndent()
        val scrubbed = SecretRedactor.redact(raw)
        assertFalse(scrubbed.contains("ghp_"))
        assertFalse(scrubbed.contains("sk-proj-"))
        assertFalse(scrubbed.contains("supersecret99"))
        assertTrue(scrubbed.contains("https://github.com/org/repo.git"))
        assertTrue(scrubbed.contains("a1b2c3d4e5f60718293a4b5c6d7e8f9a0b1c2d3e"))
    }

    @Test
    fun gitRemoteTools_pushSetsUpstreamPullHandlesModesCheckoutAndBranchManage() = runBlocking {
        val recordedCalls = mutableListOf<Pair<List<String>, String?>>()
        val fakeExecutor = object : GitCommandExecutor {
            override suspend fun runGit(args: List<String>, askPassToken: String?, timeoutMillis: Long): GitExecResult {
                recordedCalls += args to askPassToken
                return when {
                    args == listOf("symbolic-ref", "--short", "HEAD") -> GitExecResult(0, "feat/login\n")
                    args == listOf("config", "--get", "remote.origin.url") -> GitExecResult(0, "https://github.com/acme/app.git\n")
                    args == listOf("config", "--get", "branch.feat/login.merge") -> GitExecResult(1, "")
                    args.firstOrNull() == "push" -> GitExecResult(0, "Branch 'feat/login' set up to track 'origin/feat/login'.\n")
                    args.firstOrNull() == "pull" -> GitExecResult(0, "Already up to date.\n")
                    else -> GitExecResult(0, "")
                }
            }

            override suspend fun runShellProbe(script: String, timeoutMillis: Long) = GitExecResult(0, "")
        }

        val push = GitPushTool(executor = fakeExecutor, tokenProvider = { "gho_test_token_123456" })
        val pushObs = push.execute("{}")
        assertTrue(pushObs.isSuccess)
        assertTrue(pushObs.payload?.contains("-u") == true)
        val pushCall = recordedCalls.last { it.first.firstOrNull() == "push" }
        assertEquals(listOf("push", "-u", "origin", "feat/login"), pushCall.first)
        assertEquals("gho_test_token_123456", pushCall.second)

        val pull = GitPullTool(executor = fakeExecutor, tokenProvider = { "gho_test_token_123456" })
        assertTrue(pull.execute("""{"mode":"rebase"}""").isSuccess)
        assertEquals(listOf("pull", "--rebase", "origin"), recordedCalls.last().first)
        assertFalse(pull.execute("""{"mode":"invalid"}""").isSuccess)

        val checkout = GitCheckoutTool(executor = fakeExecutor)
        assertTrue(checkout.execute("""{"branch":"feat/new","create":true}""").isSuccess)
        assertEquals(listOf("checkout", "-b", "feat/new"), recordedCalls.last().first)

        val branchManage = GitBranchManageTool(executor = fakeExecutor)
        assertTrue(branchManage.execute("""{"action":"create","name":"topic-a"}""").isSuccess)
        assertEquals(listOf("branch", "topic-a"), recordedCalls.last().first)
        assertTrue(branchManage.execute("""{"action":"delete","name":"topic-a","force":true}""").isSuccess)
        assertEquals(listOf("branch", "-D", "topic-a"), recordedCalls.last().first)
    }

    @Test
    fun githubApiSearchFileAndDoctorWorkAgainstMockServer() = runBlocking {
        val baseUrl = server.url("").toString().trimEnd('/')
        val client = OkHttpClient()

        // 1. github_api
        server.enqueue(MockResponse().setBody("""{"full_name":"acme/bit","stargazers_count":42}"""))
        val apiObs = GitHubApiTool(client = client, apiBaseUrl = baseUrl, tokenProvider = { "tok_123" })
            .execute("""{"path":"/repos/acme/bit"}""")
        assertTrue(apiObs.isSuccess)
        assertTrue(apiObs.payload?.contains("acme/bit") == true)
        val req1 = server.takeRequest()
        assertEquals("Bearer tok_123", req1.getHeader("Authorization"))

        // 2. github_search
        server.enqueue(MockResponse().setBody("""{"total_count":1,"items":[{"full_name":"acme/bit","stargazers_count":42,"language":"Kotlin","html_url":"https://github.com/acme/bit"}]}"""))
        val searchObs = GitHubSearchTool(client = client, apiBaseUrl = baseUrl, tokenProvider = { null })
            .execute("""{"query":"bit","kind":"repositories","limit":5}""")
        assertTrue(searchObs.isSuccess)
        assertTrue(searchObs.payload?.contains("acme/bit · 42 stars · Kotlin") == true)

        // 3. github_file
        val b64 = Base64.getEncoder().encodeToString("hello from github\n".toByteArray())
        server.enqueue(MockResponse().setBody("""{"type":"file","size":18,"encoding":"base64","content":"$b64"}"""))
        val fileObs = GitHubFileTool(client = client, apiBaseUrl = baseUrl, tokenProvider = { "tok_123" })
            .execute("""{"repository":"acme/bit","path":"README.md"}""")
        assertTrue(fileObs.isSuccess)
        assertTrue(fileObs.payload?.contains("hello from github") == true)

        // 4. doctor
        server.enqueue(MockResponse().setBody("""{"login":"octocat","type":"User","plan":{"name":"free"}}""").addHeader("X-OAuth-Scopes", "repo"))
        server.enqueue(MockResponse().setBody("""[{"full_name":"octocat/secret-repo"}]"""))
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"message":"Upgrade to GitHub Pro"}"""))
        val fakeGit = object : GitCommandExecutor {
            override suspend fun runGit(args: List<String>, askPassToken: String?, timeoutMillis: Long) = GitExecResult(0, "")
            override suspend fun runShellProbe(script: String, timeoutMillis: Long) =
                GitExecResult(0, "git-ok=git version 2.43.0\nshell-ok=/bin/sh\norigin=https://github.com/octocat/secret-repo.git\n")
        }
        val docObs = DoctorTool(executor = fakeGit, httpClient = client, apiBaseUrl = baseUrl, tokenProvider = { "tok_123" })
            .execute("""{"github":true}""")
        assertTrue(docObs.isSuccess)
        assertTrue(docObs.payload?.contains("authenticated as octocat") == true)
        assertTrue(docObs.payload?.contains("free-plan trap") == true)
    }

    @Test
    fun githubCreatePullRequestOpensPrWithGeneratedBody() = runBlocking {
        val baseUrl = server.url("").toString().trimEnd('/')
        val fakeGit = object : GitCommandExecutor {
            override suspend fun runGit(args: List<String>, askPassToken: String?, timeoutMillis: Long): GitExecResult {
                return when {
                    args == listOf("config", "--get", "remote.origin.url") -> GitExecResult(0, "https://github.com/acme/bit.git\n")
                    args == listOf("symbolic-ref", "--quiet", "--short", "HEAD") -> GitExecResult(0, "feat/tools\n")
                    args == listOf("rev-parse", "--verify", "HEAD") -> GitExecResult(0, "deadbeef123456\n")
                    args.take(3) == listOf("ls-remote", "--exit-code", "origin") -> GitExecResult(0, "deadbeef123456\trefs/heads/feat/tools\n")
                    args.firstOrNull() == "fetch" -> GitExecResult(0, "")
                    args == listOf("rev-parse", "--verify", "FETCH_HEAD") -> GitExecResult(0, "00001111base\n")
                    args.firstOrNull() == "rev-list" -> GitExecResult(0, "2\n")
                    args.firstOrNull() == "log" -> GitExecResult(0, "Add remote git\nAdd PR tool\n")
                    args.firstOrNull() == "diff" -> GitExecResult(0, " GitRemoteTools.kt | 10 +++\n")
                    else -> GitExecResult(0, "")
                }
            }

            override suspend fun runShellProbe(script: String, timeoutMillis: Long) = GitExecResult(0, "")
        }

        server.enqueue(MockResponse().setBody("""{"default_branch":"main"}"""))
        server.enqueue(MockResponse().setBody("""[]"""))
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"number":17,"html_url":"https://github.com/acme/bit/pull/17","title":"Port tools"}"""))

        val prTool = GitHubCreatePullRequestTool(
            executor = fakeGit,
            client = OkHttpClient(),
            apiBaseUrl = baseUrl,
            tokenProvider = { "gho_pr_token" }
        )
        val obs = prTool.execute("""{"title":"Port tools","summary":"Adds remote git and PR tools."}""")
        assertTrue(obs.isSuccess)
        assertTrue(obs.payload?.contains("https://github.com/acme/bit/pull/17") == true)
        assertTrue(obs.payload?.contains("number=17") == true)
    }

    @Test
    fun httpRequestTool_executesSafeLoopbackInTestModeAndBlocksSsrfByDefault() = runBlocking {
        // Blocked loopback by default WebSecurityPolicy
        val blocked = HttpRequestTool().execute("""{"url":"http://127.0.0.1:8080/secret"}""")
        assertFalse(blocked.isSuccess)

        // Allowed test endpoint with MockWebServer
        val testUrl = server.url("/hello").toString()
        server.enqueue(MockResponse().setBody("""{"ok":true,"token":"ghp_shouldbehidden1234567890"}""").addHeader("Set-Cookie", "sid=xyz"))
        val obs = HttpRequestTool(
            client = OkHttpClient(),
            allowTestLoopbackUrl = testUrl
        ).execute("""{"url":"$testUrl","method":"POST","body":"{\"ping\":1}"}""")
        assertTrue(obs.isSuccess)
        assertTrue(obs.payload?.contains("HTTP 200") == true)
        assertFalse(obs.payload?.contains("ghp_shouldbehidden1234567890") == true)
        assertTrue(obs.payload?.contains("Set-Cookie: [redacted]") == true)
    }

    @Test
    fun gitHubCreateRepo_createsRepoAndExplains403ForAppToken() = runBlocking {
        val baseUrl = server.url("").toString().trimEnd('/')
        server.enqueue(
            MockResponse()
                .setResponseCode(201)
                .setBody("""{"full_name":"octocat/ipl-auction","html_url":"https://github.com/octocat/ipl-auction","clone_url":"https://github.com/octocat/ipl-auction.git","private":false,"default_branch":"main"}""")
        )
        val okTool = GitHubCreateRepoTool(
            client = OkHttpClient(),
            apiBaseUrl = baseUrl,
            tokenProvider = { "ghp_classic_pat_token_1234567890" }
        )
        val okObs = okTool.execute("""{"name":"ipl-auction","description":"IPL Auction app"}""")
        assertTrue(okObs.isSuccess)
        assertTrue(okObs.payload?.contains("https://github.com/octocat/ipl-auction.git") == true)

        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setBody("""{"message":"Resource not accessible by integration"}""")
                .addHeader("X-Accepted-GitHub-Permissions", "metadata:read; contents:read")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"installations":[{"permissions":{"contents":"write","metadata":"read"}}]}""")
        )
        val appTokenTool = GitHubCreateRepoTool(
            client = OkHttpClient(),
            apiBaseUrl = baseUrl,
            tokenProvider = { "ghu_github_app_user_token_1234567890" }
        )
        val failObs = appTokenTool.execute("""{"name":"ipl-auction"}""")
        assertFalse(failObs.isSuccess)
        // Full error (status, body, accepted-permissions header) is surfaced to the model.
        val hint = failObs.recoveryHint.orEmpty()
        assertTrue(hint.contains("403"))
        assertTrue(hint.contains("Resource not accessible by integration"))
        assertTrue(hint.contains("X-Accepted-GitHub-Permissions"))
        assertTrue(hint.contains("metadata:read"))
        // 403 user-facing guidance about accepting new permissions and reconnecting.
        assertTrue(failObs.recoveryHint?.contains("Accept the new permissions for the BIT app at github.com/settings/installations") == true)
        assertTrue(failObs.recoveryHint?.contains("reconnect GitHub") == true)
        assertFalse(failObs.recoveryHint?.contains("A personal access token is not required") == true)
        assertFalse(failObs.recoveryHint?.contains("ghu_github_app_user_token_1234567890") == true)

        server.enqueue(
            MockResponse()
                .setResponseCode(403)
                .setBody("""{"message":"Resource not accessible by integration"}""")
                .addHeader("X-Accepted-GitHub-Permissions", "metadata:read; contents:read")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"installations":[{"permissions":{"repository_creation":"write","contents":"write"}}]}""")
        )
        val grantedObs = appTokenTool.execute("""{"name":"ipl-auction"}""")
        assertFalse(grantedObs.isSuccess)
        val grantedHint = grantedObs.recoveryHint.orEmpty()
        assertTrue(grantedHint.contains("Accept the new permissions for the BIT app at github.com/settings/installations"))
        assertTrue(grantedHint.contains("includes Repository creation"))
    }

    @Test
    fun gitPushTool_passesSubfolderCwdAndAskPassRedactsRuntimeSecrets() = runBlocking {
        val cwds = mutableListOf<String?>()
        val fakeExecutor = object : GitCommandExecutor {
            override suspend fun runGit(args: List<String>, askPassToken: String?, timeoutMillis: Long) =
                runGitInDir(args, null, askPassToken, timeoutMillis)

            override suspend fun runGitInDir(
                args: List<String>,
                cwd: String?,
                askPassToken: String?,
                timeoutMillis: Long
            ): GitExecResult {
                cwds += cwd
                return when {
                    args == listOf("symbolic-ref", "--short", "HEAD") -> GitExecResult(0, "main\n")
                    args == listOf("config", "--get", "remote.origin.url") -> GitExecResult(0, "https://github.com/octocat/ipl-auction.git\n")
                    args == listOf("config", "--get", "branch.main.merge") -> GitExecResult(1, "")
                    args.firstOrNull() == "push" -> GitExecResult(0, "Branch 'main' set up to track 'origin/main'.\n")
                    else -> GitExecResult(0, "")
                }
            }

            override suspend fun runShellProbe(script: String, timeoutMillis: Long) = GitExecResult(0, "")
        }

        val push = GitPushTool(executor = fakeExecutor, tokenProvider = { "custom_secret_token_xyz_987654" })
        val obs = push.execute("""{"cwd":"ipl-auction"}""")
        assertTrue(obs.isSuccess)
        assertTrue(cwds.all { it == "ipl-auction" })
        val scrubbed = SecretRedactor.redact("leaked custom_secret_token_xyz_987654 in stderr")
        assertFalse(scrubbed.contains("custom_secret_token_xyz_987654"))
        assertTrue(ShellGitAuthInjector.buildAskPassScriptText("tok").contains("x-access-token"))
    }
}

package com.bit.github

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class GitHubApiClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build(),
    private val authBaseUrl: String = "https://github.com",
    private val apiBaseUrl: String = "https://api.github.com"
) {

    suspend fun requestDeviceCode(clientId: String, workflow: Boolean = false): GitHubDeviceCode = withContext(Dispatchers.IO) {
        val scope = if (workflow) "repo workflow" else "repo"
        val body = FormBody.Builder()
            .add("client_id", clientId)
            .add("scope", scope)
            .build()

        val request = Request.Builder()
            .url("$authBaseUrl/login/device/code")
            .header("Accept", "application/json")
            .post(body)
            .build()

        client.newCall(request).execute().use { response ->
            val responseBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("GitHub returned HTTP ${response.code}: $responseBody")
            }
            val json = JSONObject(responseBody)
            if (json.has("error")) {
                val err = json.optString("error")
                val desc = json.optString("error_description", err)
                throw IOException("Device authorization request failed: $desc")
            }
            GitHubDeviceCode(
                deviceCode = json.getString("device_code"),
                userCode = json.getString("user_code"),
                verificationUri = json.optString("verification_uri", "https://github.com/login/device"),
                expiresIn = json.optLong("expires_in", 900L),
                interval = json.optLong("interval", 5L).coerceAtLeast(5L)
            )
        }
    }

    suspend fun pollDeviceToken(clientId: String, deviceCode: String): DeviceTokenResponse = withContext(Dispatchers.IO) {
        val body = FormBody.Builder()
            .add("client_id", clientId)
            .add("device_code", deviceCode)
            .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
            .build()

        val request = Request.Builder()
            .url("$authBaseUrl/login/oauth/access_token")
            .header("Accept", "application/json")
            .post(body)
            .build()

        client.newCall(request).execute().use { response ->
            val responseBody = response.body?.string().orEmpty()
            val json = JSONObject(responseBody)

            if (json.has("error")) {
                val error = json.getString("error")
                val errorDesc = json.optString("error_description", "")
                val interval = json.optLong("interval", 0L)
                return@withContext DeviceTokenResponse.Error(error, errorDesc, interval)
            }

            val accessToken = json.getString("access_token")
            val refreshToken = json.optString("refresh_token").takeIf { it.isNotBlank() }
            val expiresIn = json.optLong("expires_in", 28800L) // 8 hours
            val refreshExpiresIn = json.optLong("refresh_token_expires_in", 15897600L) // 6 months
            val scopes = json.optString("scope", "")

            DeviceTokenResponse.Success(
                accessToken = accessToken,
                refreshToken = refreshToken,
                expiresInSeconds = expiresIn,
                refreshExpiresInSeconds = refreshExpiresIn,
                scopes = scopes
            )
        }
    }

    suspend fun refreshUserToken(clientId: String, refreshToken: String): DeviceTokenResponse = withContext(Dispatchers.IO) {
        val body = FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .build()

        val request = Request.Builder()
            .url("$authBaseUrl/login/oauth/access_token")
            .header("Accept", "application/json")
            .post(body)
            .build()

        client.newCall(request).execute().use { response ->
            val responseBody = response.body?.string().orEmpty()
            val json = JSONObject(responseBody)

            if (json.has("error")) {
                val error = json.getString("error")
                val errorDesc = json.optString("error_description", "")
                return@withContext DeviceTokenResponse.Error(error, errorDesc, 0L)
            }

            val accessToken = json.getString("access_token")
            val newRefreshToken = json.optString("refresh_token").takeIf { it.isNotBlank() } ?: refreshToken
            val expiresIn = json.optLong("expires_in", 28800L)
            val refreshExpiresIn = json.optLong("refresh_token_expires_in", 15897600L)

            DeviceTokenResponse.Success(
                accessToken = accessToken,
                refreshToken = newRefreshToken,
                expiresInSeconds = expiresIn,
                refreshExpiresInSeconds = refreshExpiresIn,
                scopes = json.optString("scope", "")
            )
        }
    }

    suspend fun getUserProfile(token: String): UserProfile = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("$apiBaseUrl/user")
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Failed to fetch user profile (HTTP ${response.code}): $body")
            }
            val json = JSONObject(body)
            UserProfile(
                login = json.getString("login"),
                avatarUrl = json.optString("avatar_url").takeIf { it.isNotBlank() },
                name = json.optString("name").takeIf { it.isNotBlank() },
                email = json.optString("email").takeIf { it.isNotBlank() }
            )
        }
    }

    suspend fun listUserRepositories(token: String?, page: Int = 1, perPage: Int = 30): List<GitHubRepositoryItem> = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url("$apiBaseUrl/user/repos?sort=updated&per_page=$perPage&page=$page")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        val request = builder.get().build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Failed to list repositories (HTTP ${response.code}): $body")
            }
            val array = JSONArray(body)
            val items = mutableListOf<GitHubRepositoryItem>()
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val ownerObj = item.optJSONObject("owner")
                val owner = ownerObj?.optString("login") ?: ""
                val updatedAtStr = item.optString("updated_at")
                val updatedTimestamp = parseIso8601(updatedAtStr)
                items.add(
                    GitHubRepositoryItem(
                        id = item.getLong("id"),
                        name = item.getString("name"),
                        fullName = item.getString("full_name"),
                        owner = owner,
                        isPrivate = item.optBoolean("private", false),
                        htmlUrl = item.getString("html_url"),
                        cloneUrl = item.optString("clone_url", "https://github.com/${item.getString("full_name")}.git"),
                        defaultBranch = item.optString("default_branch", "main"),
                        updatedAt = updatedTimestamp,
                        description = item.optString("description").takeIf { it.isNotBlank() },
                        sizeKb = item.optLong("size", 0L)
                    )
                )
            }
            items
        }
    }

    suspend fun listBranches(token: String?, owner: String, repo: String): List<String> = withContext(Dispatchers.IO) {
        val builder = Request.Builder()
            .url("$apiBaseUrl/repos/$owner/$repo/branches")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        val request = builder.get().build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                return@withContext listOf("main", "master")
            }
            val array = JSONArray(body)
            val branches = mutableListOf<String>()
            for (i in 0 until array.length()) {
                val b = array.getJSONObject(i)
                branches.add(b.getString("name"))
            }
            branches
        }
    }

    private fun parseIso8601(iso: String): Long {
        if (iso.isBlank()) return System.currentTimeMillis()
        return try {
            val format = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
            format.timeZone = java.util.TimeZone.getTimeZone("UTC")
            format.parse(iso)?.time ?: System.currentTimeMillis()
        } catch (_: Exception) {
            System.currentTimeMillis()
        }
    }

    sealed class DeviceTokenResponse {
        data class Success(
            val accessToken: String,
            val refreshToken: String?,
            val expiresInSeconds: Long,
            val refreshExpiresInSeconds: Long,
            val scopes: String
        ) : DeviceTokenResponse()

        data class Error(
            val error: String,
            val description: String,
            val interval: Long
        ) : DeviceTokenResponse()
    }

    data class UserProfile(
        val login: String,
        val avatarUrl: String?,
        val name: String?,
        val email: String?
    )
}

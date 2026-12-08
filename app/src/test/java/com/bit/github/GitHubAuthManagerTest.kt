package com.bit.github

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class GitHubAuthManagerTest {

    private fun dummyContext(): Context {
        val prefsHandler = java.lang.reflect.InvocationHandler { _, method, args ->
            when (method.name) {
                "getString" -> args?.getOrNull(1)
                "edit" -> Proxy.newProxyInstance(
                    SharedPreferences.Editor::class.java.classLoader,
                    arrayOf(SharedPreferences.Editor::class.java)
                ) { proxy, m, _ ->
                    when (m.name) {
                        "apply", "commit" -> Unit
                        else -> proxy
                    }
                }
                else -> null
            }
        }
        val prefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
            prefsHandler
        ) as SharedPreferences

        return object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
            override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
        }
    }

    @Test
    fun isOAuthConfiguredReflectsClientIdAndStartDeviceFlowReportsCleanErrorWhenBlank() {
        val unconfigured = GitHubAuthManager(
            context = dummyContext(),
            clientIdProvider = { "   " }
        )
        assertFalse(unconfigured.isOAuthConfigured)

        unconfigured.startDeviceFlow()
        val error = unconfigured.state.value.error.orEmpty()
        assertTrue(error.contains("Personal Access Token"))
        assertFalse(error.contains("local.properties"))

        val configured = GitHubAuthManager(
            context = dummyContext(),
            clientIdProvider = { "Iv1_test_client_id" }
        )
        assertTrue(configured.isOAuthConfigured)
        assertEquals("GitHub sign-in is unavailable in this build. Use a Personal Access Token instead.", error)
    }
}

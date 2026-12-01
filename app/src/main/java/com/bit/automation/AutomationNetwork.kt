package com.bit.automation

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Ported from AndroidHarness (com.androidharness.app.automation.AutomationNetwork, MIT License).
 * Application-owned connectivity observer tracking validated internet & unmetered status across VPN changes.
 */
data class AutomationConnectionState(
    val connected: Boolean = false,
    val unmetered: Boolean = false
) {
    fun allows(task: AutomationTask): Boolean =
        connected && (task.connection != AutomationConnection.UNMETERED || unmetered)

    fun waitingMessage(task: AutomationTask): String =
        if (task.connection == AutomationConnection.UNMETERED) {
            "Waiting for unmetered internet"
        } else {
            "Waiting for internet"
        }
}

class AutomationNetwork(context: Context) {
    private val manager = runCatching {
        context.applicationContext.getSystemService(ConnectivityManager::class.java)
    }.getOrNull()

    private val mutable = MutableStateFlow(snapshot())
    val state: StateFlow<AutomationConnectionState> = mutable

    init {
        runCatching {
            manager?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { refresh() }
                override fun onLost(network: Network) { refresh() }
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    refresh()
                }
            })
        }
    }

    fun refresh() {
        mutable.value = snapshot()
    }

    private fun snapshot(): AutomationConnectionState {
        val mgr = manager ?: return AutomationConnectionState(connected = true, unmetered = false)
        val caps = runCatching { mgr.getNetworkCapabilities(mgr.activeNetwork) }.getOrNull()
        return AutomationConnectionState(
            connected = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
            unmetered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
        )
    }
}

class AutomationConnectionLost : RuntimeException("Required network connection lost during automation run")

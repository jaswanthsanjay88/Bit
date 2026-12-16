package com.bit.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Collections

object NetworkMonitor {
    private val _isConnected = MutableStateFlow(true)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    @Volatile
    private var registered = false

    @Volatile
    private var connectivityManager: ConnectivityManager? = null

    private val validNetworks: MutableSet<Network> =
        Collections.synchronizedSet(mutableSetOf())

    fun init(context: Context) {
        if (registered) {
            refreshNow(context)
            return
        }
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        connectivityManager = cm
        refreshFromManager(cm)

        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                validNetworks.add(network)
                refreshFromManager(cm)
            }

            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                if (networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                    validNetworks.add(network)
                } else {
                    validNetworks.remove(network)
                }
                refreshFromManager(cm)
            }

            override fun onLost(network: Network) {
                validNetworks.remove(network)
                refreshFromManager(cm)
            }

            override fun onUnavailable() {
                refreshFromManager(cm)
            }
        }

        try {
            cm.registerDefaultNetworkCallback(callback)
            registered = true
        } catch (_: Exception) {
            try {
                cm.registerNetworkCallback(request, callback)
                registered = true
            } catch (_: Exception) {
                _isConnected.value = true
            }
        }
    }

    fun refreshNow(context: Context? = null): Boolean {
        val cm = connectivityManager
            ?: (context?.applicationContext?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.also {
                connectivityManager = it
            }
            ?: return _isConnected.value
        return refreshFromManager(cm)
    }

    private fun refreshFromManager(cm: ConnectivityManager): Boolean {
        val online = runCatching {
            val activeCaps = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }
            val activeHasInternet = activeCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                (activeCaps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ||
                    activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                    activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                    activeCaps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
            activeHasInternet || validNetworks.any { net ->
                cm.getNetworkCapabilities(net)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
            }
        }.getOrDefault(true)
        _isConnected.value = online
        return online
    }
}

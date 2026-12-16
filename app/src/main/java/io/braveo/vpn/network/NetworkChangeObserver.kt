/*
 * BraveO — GPLv3 (https://www.gnu.org/licenses/gpl-3.0.html)
 * Lifecycle-safe ConnectivityManager.NetworkCallback observer for Wi-Fi <-> cellular handovers.
 */
package io.braveo.vpn.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.util.concurrent.atomic.AtomicBoolean

enum class NetworkTransportKind {
    NONE,
    WIFI,
    CELLULAR,
    OTHER
}

class NetworkChangeObserver(
    context: Context,
    private val onTransportChanged: (kind: NetworkTransportKind, hasInternet: Boolean) -> Unit
) {
    private val connectivityManager =
        context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val registered = AtomicBoolean(false)
    @Volatile
    private var lastKind: NetworkTransportKind = NetworkTransportKind.NONE

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
            val hasInternet = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val kind = when {
                networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTransportKind.WIFI
                networkCapabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkTransportKind.CELLULAR
                else -> NetworkTransportKind.OTHER
            }
            if (kind != lastKind) {
                lastKind = kind
                onTransportChanged(kind, hasInternet)
            }
        }

        override fun onLost(network: Network) {
            lastKind = NetworkTransportKind.NONE
            onTransportChanged(NetworkTransportKind.NONE, false)
        }
    }

    fun start() {
        val cm = connectivityManager ?: return
        if (!registered.compareAndSet(false, true)) return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching {
            cm.registerNetworkCallback(request, callback)
        }.onFailure {
            registered.set(false)
        }
    }

    fun stop() {
        val cm = connectivityManager ?: return
        if (!registered.compareAndSet(true, false)) return
        runCatching {
            cm.unregisterNetworkCallback(callback)
        }
        lastKind = NetworkTransportKind.NONE
    }

    fun isRegistered(): Boolean = registered.get()
}

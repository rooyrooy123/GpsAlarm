package com.gpsalarm.app.presence

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull

data class WifiState(val enabled: Boolean, val connected: Boolean, val ssid: String?, val rssi: Int?)

object WifiMonitor {
    private fun wm(c: Context) = c.applicationContext.getSystemService(WifiManager::class.java)
    private fun cm(c: Context) = c.applicationContext.getSystemService(ConnectivityManager::class.java)

    fun isEnabled(c: Context): Boolean = runCatching { wm(c).isWifiEnabled }.getOrDefault(false)

    private fun cleanSsid(raw: String?): String? {
        val s = raw?.trim()?.removeSurrounding("\"") ?: return null
        if (s.isEmpty() || s == WifiManager.UNKNOWN_SSID.removeSurrounding("\"") || s == "<unknown ssid>") return null
        return s
    }

    @Suppress("DEPRECATION")
    fun rssi(c: Context): Int? = runCatching {
        val info = wm(c).connectionInfo ?: return null
        if (info.networkId == -1) null else info.rssi.takeIf { it > -127 && it < 0 }
    }.getOrNull()

    fun watch(c: Context, onChange: (WifiState) -> Unit): () -> Unit {
        val ctx = c.applicationContext
        val nets = HashMap<Network, String?>()
        val cb = object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val info = caps.transportInfo as? WifiInfo
                nets[network] = cleanSsid(info?.ssid)
                emit()
            }

            override fun onLost(network: Network) {
                nets.remove(network)
                emit()
            }

            fun emit() {
                val ssid = nets.values.firstOrNull { it != null }
                onChange(WifiState(isEnabled(ctx), nets.isNotEmpty(), ssid, if (nets.isNotEmpty()) rssi(ctx) else null))
            }
        }
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        val handler = Handler(Looper.getMainLooper())
        val ok = runCatching {
            cm(ctx).registerNetworkCallback(req, cb, handler)
        }.isSuccess
        var stopped = false
        handler.postDelayed({
            if (!stopped && nets.isEmpty()) onChange(WifiState(isEnabled(ctx), false, null, null))
        }, 1500)
        val unregister: () -> Unit = {
            stopped = true
            if (ok) runCatching { cm(ctx).unregisterNetworkCallback(cb) }
        }
        return unregister
    }

    suspend fun currentState(c: Context): WifiState? {
        val got = CompletableDeferred<WifiState>()
        val stop = watch(c) { s -> got.complete(s) }
        val r = withTimeoutOrNull(3000) { got.await() }
        stop()
        return r ?: if (isEnabled(c)) WifiState(true, false, null, null) else null
    }

    suspend fun currentSsid(c: Context): String? {
        val got = CompletableDeferred<String?>()
        val stop = watch(c) { s -> if (s.ssid != null) got.complete(s.ssid) }
        val r = withTimeoutOrNull(3000) { got.await() }
        stop()
        if (r != null) return r
        @Suppress("DEPRECATION")
        return cleanSsid(runCatching { wm(c).connectionInfo?.ssid }.getOrNull())
    }
}

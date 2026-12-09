package com.gpsalarm.app.presence

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.SystemClock
import com.gpsalarm.app.data.Prefs
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

object LocationSource {
    fun hasForeground(c: Context): Boolean =
        c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasBackground(c: Context): Boolean =
        c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun current(context: Context, timeoutMs: Long = 15_000, maxAgeMs: Long = 120_000): Location? {
        if (!hasForeground(context)) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val all = lm.allProviders
        val providers = listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .filter { it in all && runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }
        if (providers.isEmpty()) return null

        val nowNs = SystemClock.elapsedRealtimeNanos()
        val recent = providers
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .filter { nowNs - it.elapsedRealtimeNanos < maxAgeMs * 1_000_000L }
            .minByOrNull { it.accuracy }
        if (recent != null) return recent

        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val cs = CancellationSignal()
                cont.invokeOnCancellation { cs.cancel() }
                try {
                    lm.getCurrentLocation(providers.first(), cs, context.mainExecutor) { loc ->
                        if (cont.isActive) cont.resume(loc)
                    }
                } catch (e: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    fun distanceFromHome(prefs: Prefs, loc: Location): Float? {
        if (!prefs.homeSet) return null
        val out = FloatArray(1)
        Location.distanceBetween(prefs.homeLat, prefs.homeLng, loc.latitude, loc.longitude, out)
        return out[0]
    }

    fun surelyHome(prefs: Prefs, loc: Location): Boolean {
        if (!prefs.homeSet) return false
        val out = FloatArray(1)
        Location.distanceBetween(prefs.homeLat, prefs.homeLng, loc.latitude, loc.longitude, out)
        val acc = if (loc.hasAccuracy()) loc.accuracy else 1000f
        return out[0] + acc <= prefs.radiusM
    }

    fun awayDistance(prefs: Prefs, loc: Location): Float? {
        if (!prefs.homeSet) return null
        val out = FloatArray(1)
        Location.distanceBetween(prefs.homeLat, prefs.homeLng, loc.latitude, loc.longitude, out)
        val d = out[0]
        val margin = if (loc.hasAccuracy()) loc.accuracy else 50f
        return if (d - margin > prefs.radiusM) d else null
    }
}

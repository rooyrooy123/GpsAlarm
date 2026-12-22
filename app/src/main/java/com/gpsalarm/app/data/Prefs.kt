package com.gpsalarm.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.time.LocalDate

class Prefs(context: Context) {
    private val volatileKeys = setOf("listFilter", "onboarded", "noClassDate", "noClassSkips", "onPcWifi", "homePressure", "homePressureAt", "recentRssi", "recentRssiAt", "skipDates")

    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var qrCode: String?
        get() = sp.getString("qrCode", null)
        set(v) = sp.edit { putString("qrCode", v) }

    var qrTimeoutSec: Int
        get() = sp.getInt("qrTimeoutSec", 60)
        set(v) = sp.edit { putInt("qrTimeoutSec", v) }

    var pre1Min: Int
        get() = sp.getInt("pre1Min", 30)
        set(v) = sp.edit { putInt("pre1Min", v) }

    var holdMaxSec: Int
        get() = sp.getInt("holdMaxSec", 180)
        set(v) = sp.edit { putInt("holdMaxSec", v) }

    var holdDropDb: Int
        get() = sp.getInt("holdDropDb", 4)
        set(v) = sp.edit { putInt("holdDropDb", v) }

    var holdStepSec: Int
        get() = sp.getInt("holdStepSec", 30)
        set(v) = sp.edit { putInt("holdStepSec", v) }

    var recentRssi: Int?
        get() = sp.getInt("recentRssi", 0).takeIf { it != 0 && System.currentTimeMillis() - sp.getLong("recentRssiAt", 0) < 20 * 60_000L }
        set(v) = sp.edit { if (v == null) remove("recentRssi") else putInt("recentRssi", v); putLong("recentRssiAt", System.currentTimeMillis()) }

    var skipDates: Set<LocalDate>
        get() = sp.getString("skipDates", "").orEmpty().split(',').mapNotNull { runCatching { LocalDate.parse(it) }.getOrNull() }.toSet()
        set(v) = sp.edit { putString("skipDates", v.sorted().joinToString(",")) }

    var skipLockMin: Int
        get() = sp.getInt("skipLockMin", 20)
        set(v) = sp.edit { putInt("skipLockMin", v) }

    var pre2Min: Int
        get() = sp.getInt("pre2Min", 3)
        set(v) = sp.edit { putInt("pre2Min", v) }

    val homeSet: Boolean get() = sp.contains("homeLat")
    val homeLat: Double get() = Double.fromBits(sp.getLong("homeLat", 0))
    val homeLng: Double get() = Double.fromBits(sp.getLong("homeLng", 0))

    fun setHome(lat: Double, lng: Double) = sp.edit {
        putLong("homeLat", lat.toRawBits())
        putLong("homeLng", lng.toRawBits())
    }

    fun clearHome() = sp.edit { remove("homeLat"); remove("homeLng") }

    var radiusM: Int
        get() = sp.getInt("radiusM", 300)
        set(v) = sp.edit { putInt("radiusM", v) }

    var gpsBeforeMin: Int
        get() = sp.getInt("gpsBeforeMin", 15)
        set(v) = sp.edit { putInt("gpsBeforeMin", v) }

    var homeSsid: String?
        get() = sp.getString("homeSsid", null)
        set(v) = sp.edit { putString("homeSsid", v) }

    var wifiWeakDbm: Int
        get() = sp.getInt("wifiWeakDbm", -85)
        set(v) = sp.edit { putInt("wifiWeakDbm", v) }

    var wifiSustainSec: Int
        get() = sp.getInt("wifiSustainSec", 30)
        set(v) = sp.edit { putInt("wifiSustainSec", v) }

    var wifiLostMeansAway: Boolean
        get() = sp.getBoolean("wifiLostMeansAway", false)
        set(v) = sp.edit { putBoolean("wifiLostMeansAway", v) }

    var baroEnabled: Boolean
        get() = sp.getBoolean("baroEnabled", true)
        set(v) = sp.edit { putBoolean("baroEnabled", v) }

    var baroDiff10: Int
        get() = sp.getInt("baroDiff10", 10)
        set(v) = sp.edit { putInt("baroDiff10", v) }

    var baroMaxAgeMin: Int
        get() = sp.getInt("baroMaxAgeMin", 180)
        set(v) = sp.edit { putInt("baroMaxAgeMin", v) }

    val homePressure: Float get() = sp.getFloat("homePressure", 0f)
    val homePressureAt: Long get() = sp.getLong("homePressureAt", 0L)
    fun setHomePressure(hpa: Float, at: Long) = sp.edit { putFloat("homePressure", hpa); putLong("homePressureAt", at) }

    var taskCount: Int
        get() = sp.getInt("taskCount", 5)
        set(v) = sp.edit { putInt("taskCount", v) }

    var taskIdleSec: Int
        get() = sp.getInt("taskIdleSec", 30)
        set(v) = sp.edit { putInt("taskIdleSec", v) }

    var watchMin: Int
        get() = sp.getInt("watchMin", 15)
        set(v) = sp.edit { putInt("watchMin", v) }

    var stillSec: Int
        get() = sp.getInt("stillSec", 180)
        set(v) = sp.edit { putInt("stillSec", v) }

    var dayOffDate: String?
        get() = sp.getString("noClassDate", null)
        set(v) = sp.edit { putString("noClassDate", v) }

    fun dayOffToday(): Boolean = dayOffDate == LocalDate.now().toString()

    var dayOffSkips: String
        get() = sp.getString("noClassSkips", "") ?: ""
        set(v) = sp.edit { putString("noClassSkips", v) }

    var taskCountDayOff: Int
        get() = sp.getInt("taskCountDayOff", 15)
        set(v) = sp.edit { putInt("taskCountDayOff", v) }

    var taskCountLeave: Int
        get() = sp.getInt("taskCountLeave", 20)
        set(v) = sp.edit { putInt("taskCountLeave", v) }

    var leaveGraceSec: Int
        get() = sp.getInt("leaveGraceSec", 180)
        set(v) = sp.edit { putInt("leaveGraceSec", v) }

    var leaveExtendSec: Int
        get() = sp.getInt("leaveExtendSec", 120)
        set(v) = sp.edit { putInt("leaveExtendSec", v) }

    var leaveDropDb: Int
        get() = sp.getInt("leaveDropDb", 8)
        set(v) = sp.edit { putInt("leaveDropDb", v) }

    var leaveMaxSec: Int
        get() = sp.getInt("leaveMaxSec", 900)
        set(v) = sp.edit { putInt("leaveMaxSec", v) }

    var pcToneVolume: Int
        get() = sp.getInt("pcToneVolume", 50)
        set(v) = sp.edit { putInt("pcToneVolume", v) }

    var pcCheckEnabled: Boolean
        get() = sp.getBoolean("pcCheckEnabled", true)
        set(v) = sp.edit { putBoolean("pcCheckEnabled", v) }

    var pcSsid: String?
        get() = sp.getString("pcSsid", null)
        set(v) = sp.edit { putString("pcSsid", v) }

    var onPcWifi: Boolean
        get() = sp.getBoolean("onPcWifi", false)
        set(v) = sp.edit { putBoolean("onPcWifi", v) }

    var pcVoice: String
        get() = sp.getString("pcVoice", "Ayumi") ?: "Ayumi"
        set(v) = sp.edit { putString("pcVoice", v) }

    var pcTtsVolume: Int
        get() = sp.getInt("pcTtsVolume", 140)
        set(v) = sp.edit { putInt("pcTtsVolume", v) }

    var pcAddress: String
        get() = sp.getString("pcAddress", "") ?: ""
        set(v) = sp.edit { putString("pcAddress", v) }

    var pcToken: String
        get() = sp.getString("pcToken", "") ?: ""
        set(v) = sp.edit { putString("pcToken", v) }

    var pcMinVolume: Int
        get() = sp.getInt("pcMinVolume", 10)
        set(v) = sp.edit { putInt("pcMinVolume", v) }

    fun snapshot(): Map<String, Any?> = sp.all.filterKeys { it !in volatileKeys }

    fun restore(snap: Map<String, Any?>) = sp.edit {
        for (k in sp.all.keys) if (k !in volatileKeys && k !in snap) remove(k)
        for ((k, v) in snap) when (v) {
            is Int -> putInt(k, v)
            is Long -> putLong(k, v)
            is Boolean -> putBoolean(k, v)
            is Float -> putFloat(k, v)
            is String -> putString(k, v)
            null -> remove(k)
        }
    }

    var bubbleEnabled: Boolean
        get() = sp.getBoolean("bubbleEnabled", false)
        set(v) = sp.edit { putBoolean("bubbleEnabled", v) }

    var bubbleLeadSec: Int
        get() = sp.getInt("bubbleLeadSec", 90)
        set(v) = sp.edit { putInt("bubbleLeadSec", v) }

    var onboarded: Boolean
        get() = sp.getBoolean("onboarded", false)
        set(v) = sp.edit { putBoolean("onboarded", v) }

    var listFilter: String
        get() = sp.getString("listFilter", "all") ?: "all"
        set(v) = sp.edit { putString("listFilter", v) }

    var maxVolume: Boolean
        get() = sp.getBoolean("maxVolume", true)
        set(v) = sp.edit { putBoolean("maxVolume", v) }
}

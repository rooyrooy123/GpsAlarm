package com.gpsalarm.app.presence

import android.content.Context
import android.location.Location
import com.gpsalarm.app.data.Prefs

enum class Verdict { GOOD, BAD, UNSURE, NONE }

enum class HomeJudge { HOME, AWAY, UNKNOWN }

data class Prediction(val rings: Boolean, val start: String, val during: String)

object Presence {
    fun wifiVerdict(c: Context, prefs: Prefs, s: WifiState?, rssi: Int?): Verdict {
        val home = prefs.homeSsid ?: return Verdict.NONE
        if (!WifiMonitor.isEnabled(c) || s == null) return Verdict.NONE
        if (!s.connected) return Verdict.BAD
        if (s.ssid == null) return Verdict.NONE
        if (s.ssid != home) return Verdict.BAD
        return if (rssi != null && rssi <= prefs.wifiWeakDbm) Verdict.BAD else Verdict.GOOD
    }

    fun gpsVerdict(prefs: Prefs, loc: Location?): Verdict {
        if (!prefs.homeSet || loc == null) return Verdict.NONE
        if (LocationSource.awayDistance(prefs, loc) != null) return Verdict.BAD
        if (LocationSource.surelyHome(prefs, loc)) return Verdict.GOOD
        return Verdict.UNSURE
    }

    fun judge(wv: Verdict, gv: Verdict, bv: Verdict = Verdict.NONE, lostAway: Boolean = false): HomeJudge = when (wv) {
        Verdict.GOOD -> HomeJudge.HOME
        Verdict.BAD -> when {
            lostAway -> HomeJudge.AWAY
            bv == Verdict.GOOD -> HomeJudge.HOME
            bv == Verdict.BAD -> HomeJudge.AWAY
            gv == Verdict.GOOD -> HomeJudge.HOME
            else -> HomeJudge.AWAY
        }
        else -> when (gv) {
            Verdict.BAD -> HomeJudge.AWAY
            Verdict.GOOD -> HomeJudge.HOME
            else -> HomeJudge.UNKNOWN
        }
    }

    fun baroVerdict(prefs: Prefs, current: Float?): Verdict {
        val ref = Barometer.homeRef(prefs) ?: return Verdict.NONE
        if (current == null) return Verdict.NONE
        return if (kotlin.math.abs(current - ref) >= prefs.baroDiff10 / 10f) Verdict.BAD else Verdict.GOOD
    }

    fun baro(prefs: Prefs, current: Float?): String {
        if (!prefs.baroEnabled) return ""
        if (current == null) return "気圧: 読めない"
        val ref = Barometer.homeRef(prefs) ?: return "気圧: %.1f hPa (家の高さの記録なし)".format(current)
        val d = current - ref
        val m = (-d / 0.12f).toInt()
        val floor = if (kotlin.math.abs(d) >= prefs.baroDiff10 / 10f) "別の階" else "家と同じ階"
        return "気圧: %.1f hPa 家との差 %+.1f (約 %+d m) %s".format(current, d, m, floor)
    }

    fun reason(wv: Verdict, gv: Verdict, bv: Verdict = Verdict.NONE, lostAway: Boolean = false): String = when (wv) {
        Verdict.GOOD -> "家の Wi-Fi 圏内"
        Verdict.BAD -> when {
            lostAway -> "家の Wi-Fi が切れている・弱い"
            bv == Verdict.GOOD -> "Wi-Fi は弱いが気圧では家と同じ階"
            bv == Verdict.BAD -> "家の Wi-Fi が切れていて、気圧でも別の階"
            gv == Verdict.GOOD -> "Wi-Fi は弱いが GPS では家の中"
            else -> "家の Wi-Fi が切れている・弱い"
        }
        else -> when (gv) {
            Verdict.BAD -> "GPS で家の外"
            Verdict.GOOD -> "GPS で家の中"
            Verdict.UNSURE -> "GPS の誤差が大きく判断できない"
            Verdict.NONE -> "家にいるか判断できない"
        }
    }

    fun predict(c: Context, prefs: Prefs, s: WifiState?, rssi: Int?, loc: Location?, pressure: Float? = null): Prediction {
        val wv = wifiVerdict(c, prefs, s, rssi)
        val gv = gpsVerdict(prefs, loc)
        val bv = baroVerdict(prefs, pressure)
        val why = reason(wv, gv, bv, prefs.wifiLostMeansAway)
        val sec = prefs.wifiSustainSec
        return when (judge(wv, gv, bv, prefs.wifiLostMeansAway)) {
            HomeJudge.AWAY -> Prediction(false, "鳴らない: $why", "")
            HomeJudge.HOME -> Prediction(true, "鳴る: $why", "家の Wi-Fi が $sec 秒切れたら止まります")
            HomeJudge.UNKNOWN -> Prediction(true, "鳴る: $why", "")
        }
    }

    private fun level(rssi: Int): String = when {
        rssi >= -60 -> "強い"
        rssi >= -70 -> "ふつう"
        rssi >= -80 -> "やや弱い"
        else -> "弱い"
    }

    fun wifi(c: Context, prefs: Prefs, s: WifiState?, rssi: Int?): String {
        val home = prefs.homeSsid
        if (!WifiMonitor.isEnabled(c)) return "Wi-Fi: オフ (Wi-Fi では判定しない)"
        if (s == null) return "Wi-Fi: 確認中…"
        if (!s.connected) return "Wi-Fi: 圏外"
        val power = rssi?.let { "$it dBm ${level(it)}" } ?: "強さ不明"
        if (s.ssid == null) return "Wi-Fi: $power (名前が読めない)"
        if (home == null) return "Wi-Fi: 「${s.ssid}」 $power"
        if (s.ssid != home) return "Wi-Fi: 「${s.ssid}」 $power (家の Wi-Fi ではない)"
        return "Wi-Fi: 家「$home」 $power"
    }

    fun gps(prefs: Prefs, loc: Location?): String {
        if (!prefs.homeSet) return "GPS: 自宅未登録"
        if (loc == null) return "GPS: 位置が取れない"
        val d = LocationSource.distanceFromHome(prefs, loc) ?: return "GPS: 自宅未登録"
        val acc = if (loc.hasAccuracy()) "±${loc.accuracy.toInt()} m" else ""
        val judge = when {
            LocationSource.awayDistance(prefs, loc) != null -> "家の外"
            LocationSource.surelyHome(prefs, loc) -> "家の中"
            else -> "判断できない"
        }
        return "GPS: 自宅から ${d.toInt()} m $acc $judge"
    }
}

package com.gpsalarm.app.ui.settings

fun settingsDiff(old: Map<String, Any?>, new: Map<String, Any?>): List<Pair<String, String>> {
    fun sec(v: Any?) = (v as? Int)?.let { s ->
        when {
            s == 0 -> "0 秒"
            s < 60 -> "$s 秒"
            s % 60 == 0 -> "${s / 60} 分"
            else -> "${s / 60}分${s % 60}秒"
        }
    } ?: "初期値"
    fun min(v: Any?) = (v as? Int)?.let { if (it == 0) "なし" else "$it 分" } ?: "初期値"
    fun num(unit: String) = { v: Any? -> (v as? Int)?.let { "$it $unit" } ?: "初期値" }
    fun onOff(v: Any?) = when (v) { true -> "オン"; false -> "オフ"; else -> "初期値" }
    fun text(v: Any?) = (v as? String)?.ifBlank { null } ?: "未設定"
    fun reg(v: Any?) = if (v == null || v == "") "未登録" else "登録済み"

    val labels: List<Triple<String, String, (Any?) -> String>> = listOf(
        Triple("homeSsid", "家の Wi-Fi", ::text),
        Triple("radiusM", "家の範囲", num("m")),
        Triple("wifiWeakDbm", "Wi-Fi の弱さの基準", num("dBm")),
        Triple("wifiSustainSec", "Wi-Fi が切れてから止めるまで", { v -> if (v == 0) "すぐ" else sec(v) }),
        Triple("gpsBeforeMin", "鳴る前の外出チェック", ::min),
        Triple("holdMaxSec", "外出中かもしれないとき様子を見る", { v -> if (v == 0) "しない" else sec(v) }),
        Triple("holdDropDb", "弱まったとみなす幅", num("dB")),
        Triple("holdStepSec", "1 回に延ばす時間", ::sec),
        Triple("wifiLostMeansAway", "Wi-Fi が切れたら家を出たとみなす", ::onOff),
        Triple("baroEnabled", "気圧で階を見分ける", ::onOff),
        Triple("baroDiff10", "別の階とみなす気圧の差", { v -> (v as? Int)?.let { "%.1f hPa".format(it / 10f) } ?: "初期値" }),
        Triple("baroMaxAgeMin", "家の高さの記録を使う時間", num("分")),
        Triple("leaveGraceSec", "家を出るまで待つ時間", ::sec),
        Triple("leaveExtendSec", "Wi-Fi が弱まるたびに延ばす", ::sec),
        Triple("leaveDropDb", "急に弱まったとみなす幅", num("dB")),
        Triple("leaveMaxSec", "待つ時間の上限", ::sec),
        Triple("pre1Min", "鳴る前の通知 1 回目", ::min),
        Triple("pre2Min", "鳴る前の通知 2 回目", ::min),
        Triple("skipLockMin", "解除できるのは", { v -> (v as? Int)?.let { if (it == 0) "いつでも" else "$it 分前まで" } ?: "初期値" }),
        Triple("bubbleEnabled", "バブル", ::onOff),
        Triple("bubbleLeadSec", "バブルを出す", ::sec),
        Triple("qrCode", "QR コード", ::reg),
        Triple("qrTimeoutSec", "読み取りの猶予", ::sec),
        Triple("taskCount", "計算問題", num("問")),
        Triple("taskCountLeave", "家を出るアラームの計算問題", num("問")),
        Triple("taskCountDayOff", "「今日は休み」の計算問題", num("問")),
        Triple("taskIdleSec", "手を止めたら鳴るまで", ::sec),
        Triple("watchMin", "二度寝チェック", ::min),
        Triple("stillSec", "置いたままで二度寝", ::sec),
        Triple("maxVolume", "最大音量", ::onOff),
        Triple("pcToneVolume", "PC の合成音の大きさ", num("%")),
        Triple("pcTtsVolume", "PC の読み上げの大きさ", num("%")),
        Triple("pcVoice", "PC の読み上げの声", { v -> (v as? String) ?: "Ayumi" }),
        Triple("pcCheckEnabled", "PC で鳴らせるか前もって確認", ::onOff),
        Triple("pcAddress", "PC のアドレス", ::text),
        Triple("pcToken", "PC の合言葉", ::reg),
        Triple("pcMinVolume", "PC の最低音量", num("%")),
    )
    val out = mutableListOf<Pair<String, String>>()
    if (old["homeLat"] != new["homeLat"] || old["homeLng"] != new["homeLng"]) {
        val before = if (old["homeLat"] == null) "未登録" else "登録済み"
        val after = if (new["homeLat"] == null) "未登録" else "新しい位置"
        out += "自宅の位置" to "$before から $after"
    }
    for ((key, label, fmt) in labels) {
        if (old[key] != new[key]) out += label to "${fmt(old[key])} から ${fmt(new[key])}"
    }
    return out
}

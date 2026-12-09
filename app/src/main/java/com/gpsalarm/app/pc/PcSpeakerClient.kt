package com.gpsalarm.app.pc

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import com.gpsalarm.app.data.Prefs
import com.gpsalarm.app.presence.WifiMonitor
import com.gpsalarm.app.ringing.Tones
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

object PcSpeakerClient {
    private const val DISCOVER_PORT = 47834

    data class Check(val ok: Boolean, val reason: String, val name: String = "", val volume: Int = 0)

    private fun url(prefs: Prefs, path: String, extra: String = ""): URL {
        val t = URLEncoder.encode(prefs.pcToken, "UTF-8")
        return URL("http://${prefs.pcAddress.trim()}$path?t=$t$extra")
    }

    private fun request(u: URL, method: String = "GET", body: ByteArray? = null, timeoutMs: Int = 2000): Pair<Int, String> {
        val c = u.openConnection() as HttpURLConnection
        c.connectTimeout = timeoutMs
        c.readTimeout = timeoutMs * 2
        c.requestMethod = method
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "audio/wav")
            c.setFixedLengthStreamingMode(body.size)
            c.outputStream.use { it.write(body) }
        }
        val code = c.responseCode
        val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        c.disconnect()
        return code to text
    }

    fun configured(prefs: Prefs) = prefs.pcToken.isNotBlank()

    suspend fun discover(ctx: Context, timeoutMs: Int = 1500): String? = withContext(Dispatchers.IO) {
        runCatching {
            DatagramSocket().use { s ->
                s.broadcast = true
                s.soTimeout = timeoutMs
                val msg = "GPSALARM_DISCOVER".toByteArray()
                val targets = (listOf("255.255.255.255") + subnetBroadcasts(ctx)).distinct()
                for (t in targets) {
                    runCatching { s.send(DatagramPacket(msg, msg.size, InetAddress.getByName(t), DISCOVER_PORT)) }
                }
                val buf = ByteArray(128)
                val p = DatagramPacket(buf, buf.size)
                s.receive(p)
                val text = String(buf, 0, p.length)
                if (!text.startsWith("GPSALARM_HERE")) return@use null
                val port = text.substringAfter(' ').trim().toIntOrNull() ?: 47833
                "${p.address.hostAddress}:$port"
            }
        }.getOrNull()
    }

    suspend fun pair(ctx: Context, prefs: Prefs): String? {
        val addr = discover(ctx) ?: return "PC が見つかりません。PC で受け口が動いているか、同じ Wi-Fi か確かめてください"
        return withContext(Dispatchers.IO) {
            try {
                val name = URLEncoder.encode(Build.MODEL ?: "スマホ", "UTF-8")
                val (code, text) = request(URL("http://$addr/pair?name=$name"), timeoutMs = 60_000)
                when (code) {
                    200 -> {
                        prefs.pcAddress = addr
                        prefs.pcToken = JSONObject(text).getString("token")
                        WifiMonitor.currentSsid(ctx)?.let { prefs.pcSsid = it; prefs.onPcWifi = true }
                        null
                    }
                    403 -> "PC で「いいえ」が押されました"
                    else -> "PC の受け口が古い可能性があります (受け口を起動し直してください)"
                }
            } catch (e: Exception) {
                "PC で「はい」が押されないまま時間切れになりました"
            }
        }
    }

    private fun subnetBroadcasts(ctx: Context): List<String> {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        val out = mutableListOf<String>()
        for (n in cm.allNetworks) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
            val lp = cm.getLinkProperties(n) ?: continue
            for (la in lp.linkAddresses) {
                val a = la.address as? Inet4Address ?: continue
                val ip = ByteBuffer.wrap(a.address).int
                val mask = if (la.prefixLength == 0) 0 else -1 shl (32 - la.prefixLength)
                val b = ip or mask.inv()
                out += InetAddress.getByAddress(ByteBuffer.allocate(4).putInt(b).array()).hostAddress ?: continue
            }
        }
        return out
    }

    private suspend fun status(prefs: Prefs): Check = withContext(Dispatchers.IO) {
        if (prefs.pcAddress.isBlank()) return@withContext Check(false, "PC が見つからない")
        try {
            val (code, text) = request(url(prefs, "/status"))
            if (code == 403) return@withContext Check(false, "PC の合言葉が違う")
            if (code != 200) return@withContext Check(false, "PC の受け口がエラー")
            val j = JSONObject(text)
            val name = j.optString("name")
            val vol = (j.optDouble("volume", 0.0) * 100).toInt()
            when {
                j.optString("kind") == "headphones" -> Check(false, "PC の出力がヘッドホン ($name)", name, vol)
                j.optBoolean("muted") -> Check(false, "PC がミュート", name, vol)
                vol < prefs.pcMinVolume -> Check(false, "PC の音量が $vol%", name, vol)
                else -> Check(true, "", name, vol)
            }
        } catch (e: Exception) {
            Check(false, "PC につながらない (電源オフか別のネットワーク)")
        }
    }

    suspend fun check(ctx: Context, prefs: Prefs): Check {
        if (!configured(prefs)) return Check(false, "PC が未設定")
        val first = status(prefs)
        if (first.ok) return first
        val unreachable = first.reason.startsWith("PC につながらない") || first.reason == "PC が見つからない"
        if (!unreachable) return first
        val found = discover(ctx) ?: return first
        if (found == prefs.pcAddress) return first
        prefs.pcAddress = found
        return status(prefs)
    }

    suspend fun play(prefs: Prefs, toneId: String, tts: Boolean, combo: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val gain = "%.2f".format(Locale.US, prefs.pcTtsVolume / 100.0) + "&voice=" + URLEncoder.encode(prefs.pcVoice, "UTF-8")
            if (tts) {
                request(url(prefs, "/play", "&mode=tts&gain=$gain"), "POST", ByteArray(0)).first == 200
            } else if (combo) {
                val pcm = scale(Tones.onceBuffer(toneId), prefs.pcToneVolume / 100.0)
                request(url(prefs, "/play", "&mode=combo&gain=$gain"), "POST", wav(pcm), timeoutMs = 4000).first == 200
            } else {
                val pcm = scale(Tones.buffer(toneId), prefs.pcToneVolume / 100.0)
                request(url(prefs, "/play", "&mode=wav"), "POST", wav(pcm), timeoutMs = 4000).first == 200
            }
        }.getOrDefault(false)
    }

    suspend fun keep(prefs: Prefs): Boolean = withContext(Dispatchers.IO) {
        runCatching { request(url(prefs, "/keep")).first == 200 }.getOrDefault(false)
    }

    suspend fun stop(prefs: Prefs) = withContext(Dispatchers.IO) {
        runCatching { request(url(prefs, "/stop")) }
    }

    private fun scale(pcm: ShortArray, k: Double): ShortArray =
        ShortArray(pcm.size) { (pcm[it] * k).toInt().coerceIn(-32768, 32767).toShort() }

    private fun wav(pcm: ShortArray): ByteArray {
        val dataLen = pcm.size * 2
        val bb = ByteBuffer.allocate(44 + dataLen).order(ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()); bb.putInt(36 + dataLen); bb.put("WAVE".toByteArray())
        bb.put("fmt ".toByteArray()); bb.putInt(16); bb.putShort(1); bb.putShort(1)
        bb.putInt(44100); bb.putInt(44100 * 2); bb.putShort(2); bb.putShort(16)
        bb.put("data".toByteArray()); bb.putInt(dataLen)
        for (s in pcm) bb.putShort(s)
        return bb.array()
    }
}

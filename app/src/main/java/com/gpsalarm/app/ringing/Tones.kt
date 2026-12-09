package com.gpsalarm.app.ringing

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

object Tones {
    data class Tone(val id: String, val name: String, val gentle: Boolean)

    val all = listOf(
        Tone("breeze", "やさしいチャイム", true),
        Tone("birds", "小鳥", true),
        Tone("bell", "鐘", true),
        Tone("beep", "電子音", false),
        Tone("siren", "サイレン", false),
        Tone("klaxon", "非常ベル", false),
        Tone("bakuon", "爆音", false),
    )

    fun find(id: String?): Tone? = all.firstOrNull { it.id == id }

    private const val RATE = 44100

    fun buffer(id: String): ShortArray {
        val f = when (id) {
            "breeze" -> breeze()
            "birds" -> birds()
            "bell" -> bell()
            "siren" -> siren()
            "klaxon" -> klaxon()
            "bakuon" -> bakuon()
            else -> beep()
        }
        val level = if (find(id)?.gentle == true) 32760f else 32760f * 0.7f
        return ShortArray(f.size) { (f[it].coerceIn(-1f, 1f) * level).toInt().toShort() }
    }

    private fun sq(freq: Double, t: Double): Double = if (sin(2 * PI * freq * t) >= 0) 1.0 else -1.0

    private fun seconds(s: Double) = FloatArray((RATE * s).toInt())

    private fun FloatArray.note(start: Double, freq: Double, len: Double, amp: Double, decay: Double, partials: List<Pair<Double, Double>> = listOf(1.0 to 1.0)) {
        val s0 = (start * RATE).toInt()
        val n = (len * RATE).toInt()
        for (i in 0 until n) {
            val idx = s0 + i
            if (idx >= size) break
            val t = i.toDouble() / RATE
            val attack = (t / 0.01).coerceAtMost(1.0)
            val env = attack * exp(-t * decay)
            var v = 0.0
            for ((mul, a) in partials) v += a * sin(2 * PI * freq * mul * t)
            this[idx] += (amp * env * v).toFloat()
        }
    }

    private fun breeze(): FloatArray {
        val b = seconds(3.6)
        val notes = listOf(523.25, 659.25, 783.99, 1046.5)
        notes.forEachIndexed { i, f -> b.note(i * 0.42, f, 2.0, 0.28, 2.2, listOf(1.0 to 1.0, 2.0 to 0.15)) }
        return b
    }

    private fun birds(): FloatArray {
        val b = seconds(2.6)
        fun chirp(start: Double, f0: Double, f1: Double, len: Double) {
            val s0 = (start * RATE).toInt()
            val n = (len * RATE).toInt()
            var phase = 0.0
            for (i in 0 until n) {
                val t = i.toDouble() / n
                val f = f0 + (f1 - f0) * t
                phase += 2 * PI * f / RATE
                val env = sin(PI * t)
                b[s0 + i] += (0.35 * env * sin(phase)).toFloat()
            }
        }
        chirp(0.00, 2600.0, 4200.0, 0.09); chirp(0.14, 2800.0, 4400.0, 0.08)
        chirp(0.60, 3000.0, 3600.0, 0.12); chirp(0.80, 2400.0, 4000.0, 0.07); chirp(0.92, 2500.0, 4100.0, 0.07)
        return b
    }

    private fun bell(): FloatArray {
        val b = seconds(3.0)
        b.note(0.0, 392.0, 3.0, 0.32, 1.1, listOf(1.0 to 1.0, 2.76 to 0.5, 5.40 to 0.25, 8.93 to 0.1))
        return b
    }

    private fun beep(): FloatArray {
        val b = seconds(0.62)
        for (k in 0 until 5) {
            val s0 = (k * 0.1 * RATE).toInt()
            val n = (0.065 * RATE).toInt()
            for (i in 0 until n) {
                val t = i.toDouble() / RATE
                b[s0 + i] = sq(3150.0, t).toFloat()
            }
        }
        return b
    }

    private fun siren(): FloatArray {
        val b = seconds(1.2)
        var phase = 0.0
        for (i in b.indices) {
            val t = i.toDouble() / b.size
            val u = if (t < 0.75) t / 0.75 else (1 - t) / 0.25
            val f = 600 + 1150 * u
            phase += 2 * PI * f / RATE
            b[i] = (3.0 * sin(phase)).toFloat()
        }
        return b
    }

    private fun klaxon(): FloatArray {
        val b = seconds(0.5)
        for (i in b.indices) {
            val t = i.toDouble() / RATE
            if ((t % 0.1) >= 0.075) continue
            b[i] = (0.7 * (sq(740.0, t) + sq(784.0, t) + sq(1109.0, t))).toFloat()
        }
        return b
    }

    private fun bakuon(): FloatArray {
        val b = seconds(1.0)
        val rnd = Random(7)
        for (i in b.indices) {
            val t = i.toDouble() / RATE
            val v = when ((t / 0.125).toInt() % 4) {
                0 -> sq(2900.0, t)
                1 -> sq(700.0, t) * 0.6 + sq(1050.0, t) * 0.6
                2 -> sq(3300.0, t)
                else -> rnd.nextDouble() * 2 - 1 + sq(440.0, t) * 0.5
            }
            b[i] = (1.4 * v).toFloat()
        }
        return b
    }

    fun onceBuffer(id: String, minSec: Double = 3.0): ShortArray {
        val one = buffer(id)
        val times = kotlin.math.ceil(minSec * RATE / one.size).toInt().coerceAtLeast(1)
        val out = ShortArray(one.size * times)
        for (k in 0 until times) System.arraycopy(one, 0, out, k * one.size, one.size)
        return out
    }

    fun playOnce(id: String, usage: Int): Pair<AudioTrack, Long> {
        val data = onceBuffer(id)
        return track(data, usage, loop = false) to data.size * 1000L / RATE
    }

    fun play(id: String, usage: Int, loop: Boolean): AudioTrack = track(buffer(id), usage, loop)

    private fun track(data: ShortArray, usage: Int, loop: Boolean): AudioTrack {
        val attrs = AudioAttributes.Builder()
            .setUsage(usage)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val track = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(data.size * 2)
            .build()
        track.write(data, 0, data.size)
        if (loop) track.setLoopPoints(0, data.size, -1)
        track.play()
        return track
    }
}

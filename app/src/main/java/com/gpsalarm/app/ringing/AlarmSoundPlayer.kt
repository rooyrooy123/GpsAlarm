package com.gpsalarm.app.ringing

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.gpsalarm.app.data.Alarm
import com.gpsalarm.app.data.Prefs
import com.gpsalarm.app.pc.PcSpeakerClient
import java.time.LocalTime
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class AlarmSoundPlayer(
    private val context: Context,
    private val scope: CoroutineScope,
    private val prefs: Prefs,
    private val onOutputNote: (String) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private var alarm: Alarm? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var ttsSeq = 0
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var savedVolume = -1
    private var focus: AudioFocusRequest? = null
    private var sounding = false

    private val alarmAttrs: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    fun release() {
        stop()
        tts?.shutdown()
        tts = null
    }

    private var pcJob: Job? = null
    private var pcPlaying = false
    private var phoneSounding = false

    fun start(alarm: Alarm?) {
        this.alarm = alarm
        if (sounding) return
        sounding = true
        val a = alarm
        if (a?.vibrate != false) startVibrate()
        val mode = a?.output ?: Alarm.OUT_PHONE
        if (mode == Alarm.OUT_PHONE) { startPhoneSound(); return }
        if (a?.sound == Alarm.SOUND_RINGTONE) {
            onOutputNote("端末のアラーム音はスマホで鳴らしています")
            startPhoneSound()
            return
        }
        if (!PcSpeakerClient.configured(prefs)) {
            onOutputNote("PC が未設定のためスマホで鳴らしています")
            startPhoneSound()
            return
        }
        pcJob?.cancel()
        pcJob = scope.launch {
            val c = PcSpeakerClient.check(context, prefs)
            if (!sounding) return@launch
            if (!c.ok) {
                onOutputNote("${c.reason}のためスマホで鳴らしています")
                startPhoneSound()
                return@launch
            }
            val sound = a?.sound ?: Alarm.SOUND_TTS
            val toneId = if (sound.startsWith(Alarm.SOUND_TONE_PREFIX)) sound.removePrefix(Alarm.SOUND_TONE_PREFIX) else "beep"
            val ok = PcSpeakerClient.play(prefs, toneId, tts = sound == Alarm.SOUND_TTS, combo = a?.combo() == true)
            if (!sounding) { if (ok) pcStopLater(); return@launch }
            if (!ok) {
                onOutputNote("PC で鳴らせなかったのでスマホで鳴らしています")
                startPhoneSound()
                return@launch
            }
            pcPlaying = true
            onOutputNote(if (mode == Alarm.OUT_BOTH) "PC とスマホで鳴らしています" else "PC で鳴らしています")
            if (mode == Alarm.OUT_BOTH) startPhoneSound()
            while (isActive && sounding && pcPlaying) {
                delay(15_000)
                if (!sounding) break
                if (!PcSpeakerClient.keep(prefs)) {
                    pcPlaying = false
                    onOutputNote("PC との接続が切れたのでスマホで鳴らしています")
                    if (!phoneSounding) startPhoneSound()
                }
            }
        }
    }

    private fun pcStopLater() {
        val p = prefs
        pcScope.launch { PcSpeakerClient.stop(p) }
    }

    private val pcScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun startPhoneSound() {
        if (phoneSounding || !sounding) return
        phoneSounding = true
        val a = alarm
        if (prefs.maxVolume) {
            runCatching {
                if (savedVolume < 0) savedVolume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
                audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            }
        }
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(alarmAttrs)
            .build()
            .also { runCatching { audio.requestAudioFocus(it) } }

        val sound = a?.sound ?: Alarm.SOUND_TTS
        when {
            a?.combo() == true -> startCombo(sound)
            sound == Alarm.SOUND_TTS -> startTts()
            sound.startsWith(Alarm.SOUND_TONE_PREFIX) -> startTone(sound.removePrefix(Alarm.SOUND_TONE_PREFIX))
            else -> startPlayer()
        }
    }

    private var comboJob: Job? = null
    private var comboMode = false
    private var utterDone: CompletableDeferred<Unit>? = null
    private var ttsFailed = false

    private fun startCombo(sound: String) {
        comboMode = true
        ensureTts()
        val toneId = if (sound.startsWith(Alarm.SOUND_TONE_PREFIX)) sound.removePrefix(Alarm.SOUND_TONE_PREFIX) else null
        val gentle = toneId != null && Tones.find(toneId)?.gentle == true
        val start = System.currentTimeMillis()
        comboJob?.cancel()
        comboJob = scope.launch {
            while (isActive && sounding) {
                if (toneId != null) {
                    val played = runCatching { Tones.playOnce(toneId, AudioAttributes.USAGE_ALARM) }.getOrNull()
                    if (played != null) {
                        val (t, ms) = played
                        if (gentle) t.setVolume((0.15f + 0.85f * (System.currentTimeMillis() - start) / 45_000f).coerceAtMost(1f))
                        toneTrack = t
                        delay(ms + 600)
                        toneTrack?.let { runCatching { it.stop() }; it.release() }
                        toneTrack = null
                    }
                } else {
                    ringtoneOnce()
                }
                if (!sounding) break
                speakOnce()
                delay(300)
            }
        }
    }

    private suspend fun ringtoneOnce() {
        val uris = listOfNotNull(
            alarm?.ringtoneUri?.let { Uri.parse(it) },
            RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM),
            Settings.System.DEFAULT_ALARM_ALERT_URI,
        )
        for (uri in uris) {
            val mp = try {
                MediaPlayer().apply {
                    setAudioAttributes(alarmAttrs)
                    setDataSource(context, uri)
                    isLooping = false
                    prepare()
                }
            } catch (e: Exception) { continue }
            val done = CompletableDeferred<Unit>()
            mp.setOnCompletionListener { done.complete(Unit) }
            player = mp
            mp.start()
            val len = mp.duration.toLong().takeIf { it > 0 } ?: 10_000L
            kotlinx.coroutines.withTimeoutOrNull(minOf(len, 10_000L) + 200) { done.await() }
            runCatching { mp.stop() }
            mp.release()
            player = null
            return
        }
        delay(3000)
    }

    private suspend fun speakOnce() {
        if (ttsFailed) return
        kotlinx.coroutines.withTimeoutOrNull(4000) { while (!ttsReady && !ttsFailed) delay(100) } ?: return
        if (!ttsReady) return
        val d = CompletableDeferred<Unit>()
        utterDone = d
        speakNow()
        kotlinx.coroutines.withTimeoutOrNull(8000) { d.await() }
        utterDone = null
    }

    private var toneTrack: AudioTrack? = null
    private var rampJob: Job? = null

    private fun startTone(id: String) {
        val tone = Tones.find(id)
        val track = runCatching { Tones.play(tone?.id ?: "beep", AudioAttributes.USAGE_ALARM, loop = true) }.getOrNull()
        if (track == null) { startPlayer(); return }
        toneTrack = track
        rampJob?.cancel()
        if (tone?.gentle == true) {
            track.setVolume(0.15f)
            rampJob = scope.launch {
                for (i in 1..45) {
                    delay(1000)
                    toneTrack?.setVolume((0.15f + 0.85f * i / 45f).coerceAtMost(1f))
                }
            }
        }
    }

    fun stop() {
        sounding = false
        phoneSounding = false
        val pcMaybe = pcPlaying || pcJob?.isActive == true
        pcJob?.cancel()
        pcPlaying = false
        if (pcMaybe) pcStopLater()
        ttsSeq++
        comboJob?.cancel()
        comboMode = false
        utterDone?.cancel()
        utterDone = null
        rampJob?.cancel()
        toneTrack?.let { runCatching { it.stop() }; it.release() }
        toneTrack = null
        runCatching { tts?.stop() }
        player?.let { runCatching { it.stop() }; it.release() }
        player = null
        vibrator?.cancel()
        if (savedVolume >= 0) {
            runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0) }
            savedVolume = -1
        }
        focus?.let { runCatching { audio.abandonAudioFocusRequest(it) } }
        focus = null
    }

    private fun startTts() {
        if (tts != null) {
            if (ttsReady) speakNow()
            return
        }
        ensureTts()
    }

    private fun ensureTts() {
        if (tts != null) return
        tts = TextToSpeech(context.applicationContext) { status ->
            main.post {
                val engine = tts ?: return@post
                if (status != TextToSpeech.SUCCESS) {
                    Log.w(TAG, "TTS 初期化失敗 → 通常の音")
                    ttsFailed = true
                    if (sounding && !comboMode) startPlayer()
                    return@post
                }
                val r = engine.setLanguage(Locale.JAPAN)
                if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                    Log.w(TAG, "日本語の音声データが無い → 通常の音")
                    ttsFailed = true
                    if (sounding && !comboMode) startPlayer()
                    return@post
                }
                engine.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) = Unit
                    override fun onDone(utteranceId: String?) = again(utteranceId)
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) = again(utteranceId)
                    override fun onError(utteranceId: String?, errorCode: Int) = again(utteranceId)
                })
                ttsReady = true
                if (sounding && !comboMode) speakNow()
            }
        }
    }

    private fun again(utteranceId: String?) {
        if (comboMode) {
            main.post { utterDone?.complete(Unit) }
            return
        }
        main.postDelayed({
            if (sounding && utteranceId == "t$ttsSeq") speakNow()
        }, 600)
    }

    private fun speakNow() {
        val engine = tts ?: return
        if (!sounding || !ttsReady || player != null) return
        val now = LocalTime.now()
        val text = if (now.minute == 0) "${now.hour}時ちょうど" else "${now.hour}時${now.minute}分"
        ttsSeq++
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1f) }
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, "t$ttsSeq")
    }

    private fun startPlayer() {
        if (!sounding || player != null) return
        val candidates = listOfNotNull(
            alarm?.ringtoneUri?.let { Uri.parse(it) },
            RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM),
            Settings.System.DEFAULT_ALARM_ALERT_URI,
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
        )
        for (uri in candidates) {
            try {
                player = MediaPlayer().apply {
                    setAudioAttributes(alarmAttrs)
                    setDataSource(context, uri)
                    isLooping = true
                    prepare()
                    start()
                }
                return
            } catch (e: Exception) {
                Log.w(TAG, "再生失敗 $uri", e)
                player?.release()
                player = null
            }
        }
    }

    private fun startVibrate() {
        val v = context.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
        vibrator = v
        val effect = VibrationEffect.createWaveform(longArrayOf(0, 800, 600), 0)
        if (Build.VERSION.SDK_INT >= 33) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(effect, alarmAttrs)
        }
    }

    private companion object {
        const val TAG = "AlarmSoundPlayer"
    }
}

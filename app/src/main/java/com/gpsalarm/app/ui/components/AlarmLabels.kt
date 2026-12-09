package com.gpsalarm.app.ui.components

import android.content.Context
import android.media.RingtoneManager
import android.net.Uri
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.ui.graphics.vector.ImageVector
import com.gpsalarm.app.data.Alarm
import com.gpsalarm.app.ringing.Tones

fun soundName(ctx: Context, a: Alarm): String = baseSoundName(ctx, a) + if (a.combo()) " + 読み上げ" else ""

private fun baseSoundName(ctx: Context, a: Alarm): String = when {
    a.sound == Alarm.SOUND_TTS -> "時刻を読み上げ"
    a.sound.startsWith(Alarm.SOUND_TONE_PREFIX) ->
        Tones.find(a.sound.removePrefix(Alarm.SOUND_TONE_PREFIX))?.name ?: "電子音"
    else -> a.ringtoneUri?.let {
        runCatching { RingtoneManager.getRingtone(ctx, Uri.parse(it))?.getTitle(ctx) }.getOrNull()
    } ?: "端末のアラーム音"
}

fun soundIcon(a: Alarm): ImageVector =
    if (a.sound == Alarm.SOUND_TTS) Icons.Default.RecordVoiceOver else Icons.Default.MusicNote

fun stopName(m: String): String = when (m) {
    Alarm.STOP_QR -> "QR コード"
    Alarm.STOP_LEAVE -> "家を出る"
    else -> "停止ボタン"
}

fun stopIcon(m: String): ImageVector = when (m) {
    Alarm.STOP_QR -> Icons.Default.QrCode2
    Alarm.STOP_LEAVE -> Icons.AutoMirrored.Filled.DirectionsWalk
    else -> Icons.Default.TouchApp
}

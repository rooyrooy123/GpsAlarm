package com.gpsalarm.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.DayOfWeek

@Entity(tableName = "alarms")
data class Alarm(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val hour: Int = 7,
    val minute: Int = 0,
    val days: Int = 0b0011111,
    val enabled: Boolean = true,
    val label: String = "",
    val sound: String = SOUND_TTS,
    val ringtoneUri: String? = null,
    val vibrate: Boolean = true,
    val qrRequired: Boolean = false,
    val gpsAutoDismiss: Boolean = true,
    val skipTimes: String = "",
    @ColumnInfo(defaultValue = "0") val onceFrom: Long = 0,
    @ColumnInfo(defaultValue = "0") val untilLeave: Boolean = false,
    @ColumnInfo(defaultValue = "'phone'") val output: String = OUT_PHONE,
    @ColumnInfo(defaultValue = "0") val speakTime: Boolean = false,
) {
    fun combo(): Boolean = speakTime && sound != SOUND_TTS

    fun isOneShot(): Boolean = days == 0

    fun stopMethod(): String = when {
        untilLeave -> STOP_LEAVE
        qrRequired -> STOP_QR
        else -> STOP_BUTTON
    }

    fun withStopMethod(m: String): Alarm = copy(
        qrRequired = m == STOP_QR,
        untilLeave = m == STOP_LEAVE,
        gpsAutoDismiss = if (m == STOP_LEAVE) true else gpsAutoDismiss,
    )

    fun ringsOn(day: DayOfWeek): Boolean = days == 0 || ((days shr (day.value - 1)) and 1) == 1

    fun skipSet(): Set<Long> =
        skipTimes.split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()

    fun withSkips(set: Collection<Long>): Alarm = copy(skipTimes = set.sorted().joinToString(","))

    fun timeText(): String = "%d:%02d".format(hour, minute)

    fun daysText(): String {
        if (days == 0) return "1回だけ"
        if (days == 0b1111111) return "毎日"
        if (days == 0b0011111) return "平日"
        if (days == 0b1100000) return "土日"
        return DayOfWeek.entries.filter { ringsOn(it) }.joinToString(" ") { dayName(it) }
    }

    companion object {
        const val SOUND_TTS = "tts"
        const val SOUND_RINGTONE = "ringtone"
        const val SOUND_TONE_PREFIX = "tone:"

        const val OUT_PHONE = "phone"
        const val OUT_PC = "pc"
        const val OUT_BOTH = "both"

        const val STOP_BUTTON = "button"
        const val STOP_QR = "qr"
        const val STOP_LEAVE = "leave"

        fun dayName(d: DayOfWeek): String = when (d) {
            DayOfWeek.MONDAY -> "月"
            DayOfWeek.TUESDAY -> "火"
            DayOfWeek.WEDNESDAY -> "水"
            DayOfWeek.THURSDAY -> "木"
            DayOfWeek.FRIDAY -> "金"
            DayOfWeek.SATURDAY -> "土"
            DayOfWeek.SUNDAY -> "日"
        }
    }
}

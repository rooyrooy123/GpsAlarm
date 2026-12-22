package com.gpsalarm.app.schedule

import com.gpsalarm.app.data.Alarm
import com.gpsalarm.app.data.ReservedDays
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object AlarmTime {
    private val zone: ZoneId get() = ZoneId.systemDefault()

    fun firstAfter(alarm: Alarm, afterMs: Long): Long? {
        val start = Instant.ofEpochMilli(afterMs).atZone(zone).toLocalDate()
        for (d in 0..8) {
            val date = start.plusDays(d.toLong())
            if (!alarm.ringsOn(date.dayOfWeek)) continue
            val t = date.atTime(alarm.hour, alarm.minute).atZone(zone).toInstant().toEpochMilli()
            if (t > afterMs) return t
        }
        return null
    }

    fun nextTrigger(alarm: Alarm, nowMs: Long = System.currentTimeMillis()): Long? {
        if (!alarm.enabled) return null
        val skips = alarm.skipSet()
        val reserved = if (alarm.isOneShot()) emptySet() else ReservedDays.current
        var t = firstAfter(alarm, nowMs) ?: return null
        repeat(400) {
            if (t !in skips && dateOf(t) !in reserved) return t
            if (alarm.isOneShot()) return null
            t = firstAfter(alarm, t) ?: return null
        }
        return null
    }

    fun onDate(alarm: Alarm, date: LocalDate): Long? {
        if (!alarm.ringsOn(date.dayOfWeek)) return null
        return date.atTime(alarm.hour, alarm.minute).atZone(zone).toInstant().toEpochMilli()
    }

    fun today(): LocalDate = LocalDate.now(zone)

    fun dateOf(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

    private val fmt = DateTimeFormatter.ofPattern("M/d(E) H:mm", Locale.JAPANESE)
    private val hm = DateTimeFormatter.ofPattern("H:mm", Locale.JAPANESE)

    fun format(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone).format(fmt)
    fun formatHm(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone).format(hm)

    fun pruneSkips(alarm: Alarm, nowMs: Long = System.currentTimeMillis()): Alarm {
        val s = alarm.skipSet()
        val kept = s.filter { it > nowMs - 3_600_000 }
        return if (kept.size == s.size) alarm else alarm.withSkips(kept)
    }

    fun hasFutureSkip(alarm: Alarm, nowMs: Long = System.currentTimeMillis()): Boolean =
        alarm.skipSet().any { it > nowMs }
}

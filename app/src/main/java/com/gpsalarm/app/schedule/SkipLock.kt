package com.gpsalarm.app.schedule

import android.content.Context
import com.gpsalarm.app.data.Alarm
import com.gpsalarm.app.data.Prefs

/** Once an alarm is this close, it can no longer be skipped, turned off or moved by hand. */
object SkipLock {
    fun minutes(context: Context): Int = Prefs(context).skipLockMin

    fun isLocked(context: Context, at: Long, nowMs: Long = System.currentTimeMillis()): Boolean {
        val lockMs = minutes(context) * 60_000L
        return lockMs > 0 && at > nowMs && at - nowMs <= lockMs
    }

    fun lockedOccurrence(context: Context, alarm: Alarm, nowMs: Long = System.currentTimeMillis()): Long? =
        AlarmTime.nextTrigger(alarm, nowMs)?.takeIf { isLocked(context, it, nowMs) }

    /** True when replacing [old] with [new] would drop an occurrence that is already locked. */
    fun blocksChange(context: Context, old: Alarm?, new: Alarm?): Boolean {
        val locked = old?.let { lockedOccurrence(context, it) } ?: return false
        return new == null || AlarmTime.nextTrigger(new) != locked
    }

    fun message(context: Context): String = "鳴る ${minutes(context)} 分前を過ぎたので、この回は解除できません"
}

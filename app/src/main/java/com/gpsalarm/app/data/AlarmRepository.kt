package com.gpsalarm.app.data

import android.content.Context
import com.gpsalarm.app.notification.Notifications
import com.gpsalarm.app.schedule.AlarmScheduler
import com.gpsalarm.app.schedule.AlarmTime
import com.gpsalarm.app.schedule.SkipLock
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object AlarmRepository {
    private fun dao(c: Context) = AppDatabase.get(c).alarmDao()

    suspend fun save(context: Context, alarm: Alarm): Alarm {
        if (alarm.onceFrom != 0L && !alarm.enabled && alarm.id != 0L) {
            delete(context, alarm)
            return alarm
        }
        val pruned = AlarmTime.pruneSkips(alarm)
        val newId = dao(context).upsert(pruned)
        val saved = if (pruned.id == 0L) pruned.copy(id = newId) else pruned
        AlarmScheduler.schedule(context, saved)
        return saved
    }

    suspend fun delete(context: Context, alarm: Alarm) {
        AlarmScheduler.cancel(context, alarm.id)
        dao(context).delete(alarm)
        Notifications.cancelPre(context, alarm.id)
    }

    data class OnceResult(val created: List<Alarm>, val already: Int, val overlap: Int)

    suspend fun useOnce(context: Context, ids: Collection<Long>): OnceResult {
        val all = dao(context).getAll()
        val created = mutableListOf<Alarm>()
        var already = 0
        var overlap = 0
        for (id in ids) {
            val src = all.firstOrNull { it.id == id } ?: continue
            if (all.any { it.onceFrom == src.id && it.enabled } || src.isOneShot()) { already++; continue }
            val once = save(
                context,
                src.copy(id = 0, days = 0, enabled = true, skipTimes = "", onceFrom = src.id),
            )
            created += once
            if (AlarmTime.nextTrigger(src) == AlarmTime.nextTrigger(once)) overlap++
        }
        return OnceResult(created, already, overlap)
    }

    suspend fun purgeUsedOnce(context: Context) = dao(context).purgeUsedOnce()

    suspend fun duplicate(context: Context, alarm: Alarm): Alarm =
        save(context, alarm.copy(id = 0, skipTimes = "", label = alarm.label))

    /** Saves a change made by hand, unless it would drop an occurrence that is already locked. */
    suspend fun saveByUser(context: Context, alarm: Alarm): Alarm? {
        val old = if (alarm.id != 0L) dao(context).get(alarm.id) else null
        if (SkipLock.blocksChange(context, old, alarm)) return null
        return save(context, alarm)
    }

    suspend fun deleteByUser(context: Context, alarm: Alarm): Boolean {
        if (SkipLock.blocksChange(context, dao(context).get(alarm.id), null)) return false
        delete(context, alarm)
        return true
    }

    suspend fun toggleSkipNext(context: Context, alarm: Alarm): String {
        if (AlarmTime.hasFutureSkip(alarm)) {
            val now = System.currentTimeMillis()
            save(context, alarm.withSkips(alarm.skipSet().filter { it <= now }))
            return "スキップを取り消しました"
        }
        if (SkipLock.lockedOccurrence(context, alarm) != null) return SkipLock.message(context)
        if (alarm.isOneShot()) {
            save(context, alarm.copy(enabled = false))
            return if (alarm.onceFrom != 0L) "使い捨ての 1 回だけを取りやめました" else "1回だけのアラームなのでオフにしました"
        }
        val next = AlarmTime.nextTrigger(alarm) ?: return "次に鳴る予定がありません"
        save(context, alarm.withSkips(alarm.skipSet() + next))
        Notifications.cancelPre(context, alarm.id)
        return "${AlarmTime.format(next)} をスキップします"
    }

    suspend fun skipOccurrenceByUser(context: Context, id: Long, at: Long): Boolean {
        if (SkipLock.isLocked(context, at)) return false
        skipOccurrence(context, id, at)
        return true
    }

    suspend fun skipOccurrence(context: Context, id: Long, at: Long) {
        val a = dao(context).get(id) ?: return
        if (a.isOneShot()) save(context, a.copy(enabled = false))
        else save(context, a.withSkips(a.skipSet() + at))
        Notifications.cancelPre(context, id)
    }

    data class DaySkip(val skipped: Int, val locked: Int)

    suspend fun skipDay(context: Context, date: LocalDate): DaySkip {
        val now = System.currentTimeMillis()
        var n = 0
        var locked = 0
        for (a in dao(context).getAll()) {
            if (!a.enabled) continue
            if (a.isOneShot()) {
                val t = AlarmTime.nextTrigger(a) ?: continue
                if (AlarmTime.dateOf(t) != date) continue
                if (SkipLock.isLocked(context, t, now)) { locked++; continue }
                save(context, a.copy(enabled = false)); n++
                continue
            }
            val t = AlarmTime.onDate(a, date) ?: continue
            if (t <= now || t in a.skipSet()) continue
            if (SkipLock.isLocked(context, t, now)) { locked++; continue }
            save(context, a.withSkips(a.skipSet() + t))
            Notifications.cancelPre(context, a.id)
            n++
        }
        return DaySkip(n, locked)
    }

    private val bg = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun rescheduleNow(context: Context) {
        val app = context.applicationContext
        bg.launch { AlarmScheduler.rescheduleAll(app) }
    }

    fun dayOffNow(context: Context, includeLocked: Boolean = false) {
        val app = context.applicationContext
        val prefs = Prefs(app)
        if (!prefs.dayOffToday()) prefs.dayOffSkips = ""
        prefs.dayOffDate = AlarmTime.today().toString()
        bg.launch { applyDayOff(app, includeLocked) }
    }

    fun undoDayOffNow(context: Context) {
        val app = context.applicationContext
        bg.launch { undoDayOff(app) }
    }

    suspend fun countRestOfToday(context: Context): Int {
        val now = System.currentTimeMillis()
        val today = AlarmTime.today()
        return dao(context).getAll().count { a ->
            if (!a.enabled) return@count false
            val t = if (a.isOneShot()) AlarmTime.nextTrigger(a)?.takeIf { AlarmTime.dateOf(it) == today }
            else AlarmTime.onDate(a, today)?.takeIf { it > now && it !in a.skipSet() }
            t != null && !SkipLock.isLocked(context, t, now)
        }
    }

    suspend fun countLockedToday(context: Context): Int {
        val today = AlarmTime.today()
        return dao(context).getAll().count { a ->
            a.enabled && SkipLock.lockedOccurrence(context, a)?.let { AlarmTime.dateOf(it) == today } == true
        }
    }

    private suspend fun applyDayOff(context: Context, includeLocked: Boolean) {
        val prefs = Prefs(context)
        val now = System.currentTimeMillis()
        val today = AlarmTime.today()
        val records = prefs.dayOffSkips.split(',').filter { it.isNotBlank() }.toMutableList()
        fun locked(t: Long) = !includeLocked && SkipLock.isLocked(context, t, now)
        for (a in dao(context).getAll()) {
            if (!a.enabled) continue
            if (a.isOneShot()) {
                val t = AlarmTime.nextTrigger(a) ?: continue
                if (AlarmTime.dateOf(t) != today || locked(t)) continue
                records += if (a.onceFrom != 0L) "once:${a.onceFrom}" else "off:${a.id}"
                save(context, a.copy(enabled = false))
            } else {
                val t = AlarmTime.onDate(a, today) ?: continue
                if (t <= now || t in a.skipSet() || locked(t)) continue
                save(context, a.withSkips(a.skipSet() + t))
                records += "skip:${a.id}:$t"
            }
            Notifications.cancelBefore(context, a.id)
        }
        prefs.dayOffSkips = records.joinToString(",")
    }

    suspend fun undoDayOff(context: Context) {
        val prefs = Prefs(context)
        val wasToday = prefs.dayOffToday()
        val records = prefs.dayOffSkips.split(',').filter { it.isNotBlank() }
        prefs.dayOffDate = null
        prefs.dayOffSkips = ""
        if (!wasToday) return
        val now = System.currentTimeMillis()
        val today = AlarmTime.today()
        for (r in records) {
            val p = r.split(':')
            when (p[0]) {
                "skip" -> {
                    val a = dao(context).get(p[1].toLong()) ?: continue
                    save(context, a.withSkips(a.skipSet() - p[2].toLong()))
                }
                "off" -> {
                    val a = dao(context).get(p[1].toLong()) ?: continue
                    val t = AlarmTime.firstAfter(a, now) ?: continue
                    if (AlarmTime.dateOf(t) == today) save(context, a.copy(enabled = true))
                }
                "once" -> {
                    val src = dao(context).get(p[1].toLong()) ?: continue
                    val t = AlarmTime.onDate(src.copy(days = 0), today) ?: continue
                    if (t > now) useOnce(context, listOf(src.id))
                }
            }
        }
    }

    suspend fun afterFired(context: Context, id: Long) {
        val a = dao(context).get(id) ?: return
        if (a.onceFrom != 0L) {
            AlarmScheduler.cancel(context, id)
            delay(5_000)
            delete(context, a)
            return
        }
        if (a.isOneShot()) save(context, a.copy(enabled = false)) else save(context, a)
    }
}

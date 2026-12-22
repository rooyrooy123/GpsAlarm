package com.gpsalarm.app.data

import android.content.Context
import com.gpsalarm.app.schedule.AlarmScheduler
import com.gpsalarm.app.schedule.AlarmTime
import com.gpsalarm.app.schedule.SkipLock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Days the user has booked off in advance. Repeating alarms do not ring on these days. */
object ReservedDays {
    private val days = MutableStateFlow<Set<LocalDate>>(emptySet())
    val flow: StateFlow<Set<LocalDate>> = days.asStateFlow()
    val current: Set<LocalDate> get() = days.value

    fun load(context: Context) {
        days.value = Prefs(context).skipDates
    }

    data class Change(val added: Int, val removed: Int, val locked: List<LocalDate>)

    /** Adds and removes days. Days that still have a locked occurrence are left as they are. */
    suspend fun update(context: Context, add: Set<LocalDate> = emptySet(), remove: Set<LocalDate> = emptySet()): Change {
        val today = AlarmTime.today()
        val alarms = AppDatabase.get(context).alarmDao().getAll()
        val lockedDays = alarms.mapNotNull { a -> SkipLock.lockedOccurrence(context, a)?.let(AlarmTime::dateOf) }.toSet()
        val before = days.value
        val toAdd = add.filter { it > today && it !in before }.toSet()
        val blocked = toAdd.filter { it in lockedDays }
        val next = (before + toAdd - blocked.toSet() - remove).filter { it > today }.toSortedSet()
        save(context, next)
        return Change(added = (next - before).size, removed = (before - next).size, locked = blocked.sorted())
    }

    fun prune(context: Context) {
        val today = AlarmTime.today()
        val kept = days.value.filter { it > today }.toSet()
        if (kept == days.value) return
        Prefs(context).skipDates = kept
        days.value = kept
    }

    private suspend fun save(context: Context, set: Set<LocalDate>) {
        Prefs(context).skipDates = set
        days.value = set
        AlarmScheduler.rescheduleAll(context)
    }

    /** Groups sorted days into runs of consecutive days. */
    fun runs(set: Collection<LocalDate>): List<ClosedRange<LocalDate>> {
        val out = mutableListOf<ClosedRange<LocalDate>>()
        var start: LocalDate? = null
        var end: LocalDate? = null
        for (d in set.sorted()) {
            if (end != null && d == end.plusDays(1)) {
                end = d
            } else {
                if (start != null && end != null) out += start..end
                start = d
                end = d
            }
        }
        if (start != null && end != null) out += start..end
        return out
    }

    private val dayFmt = DateTimeFormatter.ofPattern("M/d(E)", Locale.JAPANESE)

    fun rangeText(run: ClosedRange<LocalDate>): String =
        if (run.start == run.endInclusive) run.start.format(dayFmt)
        else "${run.start.format(dayFmt)}〜${run.endInclusive.format(dayFmt)}"

    fun alarmsOn(alarms: List<Alarm>, date: LocalDate): List<Alarm> =
        alarms.filter { it.enabled && !it.isOneShot() && it.ringsOn(date.dayOfWeek) }.sortedBy { it.hour * 60 + it.minute }
}

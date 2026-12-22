package com.gpsalarm.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.gpsalarm.app.data.AlarmRepository
import com.gpsalarm.app.data.ReservedDays
import com.gpsalarm.app.notification.Notifications
import com.gpsalarm.app.schedule.AlarmScheduler
import com.gpsalarm.app.schedule.AlarmTime
import com.gpsalarm.app.schedule.SkipLock
import java.time.LocalDate

class ActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_SKIP = "com.gpsalarm.app.SKIP_ONE"
        const val ACTION_UNRESERVE = "com.gpsalarm.app.UNRESERVE"
        const val EXTRA_FROM = "from"
        const val EXTRA_TO = "to"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_UNRESERVE) {
            val from = intent.getStringExtra(EXTRA_FROM)?.let(LocalDate::parse) ?: return
            val to = intent.getStringExtra(EXTRA_TO)?.let(LocalDate::parse) ?: return
            launchAsync {
                val days = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= to }.toSet()
                ReservedDays.update(context, remove = days)
                Notifications.cancelReservedNotice(context)
            }
            return
        }
        if (intent.action != ACTION_SKIP) return
        val id = intent.getLongExtra(AlarmScheduler.EXTRA_ID, -1)
        val at = intent.getLongExtra(AlarmScheduler.EXTRA_AT, 0)
        if (id < 0) return
        launchAsync {
            if (!AlarmRepository.skipOccurrenceByUser(context, id, at)) {
                Notifications.showInfo(context, id, "${AlarmTime.formatHm(at)} のアラームは解除できません", SkipLock.message(context))
            }
        }
    }
}

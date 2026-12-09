package com.gpsalarm.app.pc

import android.content.Context
import com.gpsalarm.app.data.AppDatabase
import com.gpsalarm.app.data.Prefs
import com.gpsalarm.app.notification.Notifications
import com.gpsalarm.app.schedule.AlarmTime

object PcReadiness {
    fun usesPc(a: com.gpsalarm.app.data.Alarm) =
        a.output != com.gpsalarm.app.data.Alarm.OUT_PHONE && a.sound != com.gpsalarm.app.data.Alarm.SOUND_RINGTONE

    suspend fun pcCheck(context: Context) {
        val now = System.currentTimeMillis()
        val times = AppDatabase.get(context).alarmDao().getAll()
            .filter { it.enabled && usesPc(it) }
            .mapNotNull { AlarmTime.nextTrigger(it) }
            .filter { it - now in 0..24 * 60 * 60 * 1000L }
            .sorted()
        if (times.isEmpty()) return
        val prefs = Prefs(context)
        val c = PcSpeakerClient.check(context, prefs)
        if (!c.ok) Notifications.showPcWarning(context, times, c.reason)
    }
}

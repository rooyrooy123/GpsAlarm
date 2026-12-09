package com.gpsalarm.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.gpsalarm.app.data.AlarmRepository
import com.gpsalarm.app.schedule.AlarmScheduler

class ActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_SKIP = "com.gpsalarm.app.SKIP_ONE"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_SKIP) return
        val id = intent.getLongExtra(AlarmScheduler.EXTRA_ID, -1)
        val at = intent.getLongExtra(AlarmScheduler.EXTRA_AT, 0)
        if (id < 0) return
        launchAsync {
            AlarmRepository.skipOccurrence(context, id, at)
        }
    }
}

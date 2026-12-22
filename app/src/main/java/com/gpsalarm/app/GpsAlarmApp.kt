package com.gpsalarm.app

import android.app.Application
import com.gpsalarm.app.data.ReservedDays
import com.gpsalarm.app.notification.Notifications

class GpsAlarmApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        ReservedDays.load(this)
    }
}

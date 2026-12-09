package com.gpsalarm.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.gpsalarm.app.data.Prefs
import com.gpsalarm.app.pc.PcReadiness
import com.gpsalarm.app.presence.WifiMonitor

class NetworkChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        launchAsync {
            val prefs = Prefs(context)
            if (!prefs.pcCheckEnabled) return@launchAsync
            val target = prefs.pcSsid ?: prefs.homeSsid ?: return@launchAsync
            val s = WifiMonitor.currentState(context) ?: run { prefs.onPcWifi = false; return@launchAsync }
            if (s.connected && s.ssid == null) return@launchAsync
            val onPc = s.connected && s.ssid == target
            if (onPc && !prefs.onPcWifi) {
                prefs.onPcWifi = true
                kotlinx.coroutines.delay(8_000)
                PcReadiness.pcCheck(context)
            } else if (!onPc) {
                prefs.onPcWifi = false
            }
        }
    }
}

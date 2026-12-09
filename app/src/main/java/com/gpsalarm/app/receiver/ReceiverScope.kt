package com.gpsalarm.app.receiver

import android.content.BroadcastReceiver
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

internal fun BroadcastReceiver.launchAsync(block: suspend () -> Unit) {
    val pending = goAsync()
    receiverScope.launch {
        try {
            block()
        } catch (e: Exception) {
            Log.e("GpsAlarm", "receiver error", e)
        } finally {
            pending.finish()
        }
    }
}

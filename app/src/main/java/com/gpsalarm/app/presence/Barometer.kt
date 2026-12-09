package com.gpsalarm.app.presence

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.gpsalarm.app.data.Prefs
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

object Barometer {
    fun available(c: Context): Boolean =
        c.getSystemService(SensorManager::class.java)?.getDefaultSensor(Sensor.TYPE_PRESSURE) != null

    suspend fun read(c: Context, timeoutMs: Long = 3000): Float? {
        val sm = c.getSystemService(SensorManager::class.java) ?: return null
        val sensor = sm.getDefaultSensor(Sensor.TYPE_PRESSURE) ?: return null
        return withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val values = mutableListOf<Float>()
                val l = object : SensorEventListener {
                    override fun onSensorChanged(e: SensorEvent) {
                        values += e.values[0]
                        if (values.size >= 5 && cont.isActive) {
                            sm.unregisterListener(this)
                            cont.resume(values.average().toFloat())
                        }
                    }
                    override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
                }
                sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_FASTEST)
                cont.invokeOnCancellation { sm.unregisterListener(l) }
            }
        }
    }

    fun recordHome(prefs: Prefs, hpa: Float?) {
        if (hpa == null) return
        val now = System.currentTimeMillis()
        if (now - prefs.homePressureAt < 120_000) return
        prefs.setHomePressure(hpa, now)
    }

    suspend fun recordHomeNow(c: Context, prefs: Prefs) {
        if (!prefs.baroEnabled) return
        if (System.currentTimeMillis() - prefs.homePressureAt < 120_000) return
        recordHome(prefs, read(c))
    }

    fun homeRef(prefs: Prefs): Float? {
        if (!prefs.baroEnabled || prefs.homePressureAt == 0L) return null
        val age = System.currentTimeMillis() - prefs.homePressureAt
        if (age > prefs.baroMaxAgeMin * 60_000L) return null
        return prefs.homePressure
    }
}

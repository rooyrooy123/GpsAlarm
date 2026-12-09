package com.gpsalarm.app.ui.components

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.os.SystemClock
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Height
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gpsalarm.app.data.Prefs
import com.gpsalarm.app.presence.LocationSource
import com.gpsalarm.app.presence.Presence
import com.gpsalarm.app.presence.Verdict
import com.gpsalarm.app.presence.WifiMonitor
import com.gpsalarm.app.presence.WifiState
import com.gpsalarm.app.ui.LocalResumeTick
import kotlinx.coroutines.delay

@Composable
fun PresenceCard(startExpanded: Boolean) {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    var wifi by remember { mutableStateOf<WifiState?>(null) }
    var rssi by remember { mutableStateOf<Int?>(null) }
    var loc by remember { mutableStateOf<Location?>(null) }
    var pressure by remember { mutableStateOf<Float?>(null) }
    var gpsBusy by remember { mutableStateOf(true) }
    var gpsTick by remember { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf(startExpanded) }
    LocalResumeTick.current

    DisposableEffect(Unit) {
        val sm = ctx.getSystemService(SensorManager::class.java)
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_PRESSURE)
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) { pressure = e.values[0] }
            override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
        }
        if (sensor != null && prefs.baroEnabled) sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        onDispose { sm?.unregisterListener(l) }
    }
    LaunchedEffect(wifi, rssi, pressure) {
        if (Presence.wifiVerdict(ctx, prefs, wifi, rssi) == Verdict.GOOD) com.gpsalarm.app.presence.Barometer.recordHome(prefs, pressure)
    }
    DisposableEffect(Unit) {
        val stop = WifiMonitor.watch(ctx) { wifi = it }
        onDispose { stop() }
    }
    LaunchedEffect(Unit) {
        while (true) {
            rssi = if (wifi?.connected == true) WifiMonitor.rssi(ctx) else null
            delay(3000)
        }
    }
    LaunchedEffect(gpsTick) {
        while (true) {
            gpsBusy = true
            val fresh = LocationSource.current(ctx, 15_000, maxAgeMs = 15_000)
            loc = fresh ?: loc?.takeIf {
                SystemClock.elapsedRealtimeNanos() - it.elapsedRealtimeNanos < 60_000_000_000L
            }
            gpsBusy = false
            delay(20_000)
        }
    }

    val p = Presence.predict(ctx, prefs, wifi, rssi, loc, pressure)
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (p.rings) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.errorContainer,
        ),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 10.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable { expanded = !expanded },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (p.rings) Icons.Default.NotificationsActive else Icons.Default.NotificationsOff,
                    contentDescription = null,
                    tint = if (p.rings) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (p.rings) "今なら鳴る" else "今なら鳴らない",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(p.start.substringAfter(": "), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "たたむ" else "Wi-Fi と GPS を見る",
                    modifier = Modifier.padding(12.dp),
                )
            }

            if (expanded) {
                if (p.during.isNotEmpty()) {
                    Text(p.during, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 12.dp))
                }
                if (prefs.homeSsid != null) {
                    Spacer(Modifier.height(12.dp))
                    Heading(Icons.Default.Wifi, Presence.wifi(ctx, prefs, wifi, rssi).removePrefix("Wi-Fi: "))
                    Gauge(
                        min = -100f, max = -30f,
                        value = rssi?.toFloat()?.takeIf { wifi?.connected == true },
                        threshold = prefs.wifiWeakDbm.toFloat(),
                        thresholdLabel = "基準 ${prefs.wifiWeakDbm}",
                        ticks = listOf(-100f to "-100", -80f to "-80", -60f to "-60", -40f to "-40 dBm"),
                        verdict = Presence.wifiVerdict(ctx, prefs, wifi, rssi),
                    )
                }
                val baroText = Presence.baro(prefs, pressure)
                if (baroText.isNotEmpty() && prefs.homeSsid != null) {
                    Spacer(Modifier.height(12.dp))
                    Heading(Icons.Default.Height, baroText.removePrefix("気圧: "))
                }
                if (prefs.homeSet) {
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Heading(Icons.Default.LocationOn, Presence.gps(prefs, loc).removePrefix("GPS: "))
                        }
                        IconButton(onClick = { gpsTick++ }, enabled = !gpsBusy) {
                            Icon(Icons.Default.Refresh, contentDescription = "GPS を取り直す")
                        }
                    }
                    val l = loc
                    if (l != null) {
                        val d = LocationSource.distanceFromHome(prefs, l) ?: 0f
                        val acc = if (l.hasAccuracy()) l.accuracy else 0f
                        val r = prefs.radiusM.toFloat()
                        val max = maxOf(r * 2f, (d + acc) * 1.15f, 50f)
                        Gauge(
                            min = 0f, max = max, value = d, threshold = r,
                            thresholdLabel = "家の範囲 ${prefs.radiusM} m",
                            ticks = listOf(0f to "0", max to "${max.toInt()} m"),
                            verdict = Presence.gpsVerdict(prefs, l),
                            band = (d - acc).coerceAtLeast(0f)..(d + acc),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Heading(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 12.dp)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
    }
}

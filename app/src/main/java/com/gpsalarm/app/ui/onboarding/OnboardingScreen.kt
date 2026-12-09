package com.gpsalarm.app.ui.onboarding

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.AlarmOn
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.gpsalarm.app.data.Prefs
import com.gpsalarm.app.presence.LocationSource
import com.gpsalarm.app.presence.WifiMonitor
import com.gpsalarm.app.schedule.AlarmScheduler
import com.gpsalarm.app.ui.LocalResumeTick
import com.gpsalarm.app.ui.Permissions
import com.gpsalarm.app.ui.components.LocationDisclosureLines
import kotlinx.coroutines.launch

private enum class Step { Welcome, Notifications, Alarms, Location, BackgroundLocation, Battery, Home }

private fun Step.done(c: Context): Boolean = when (this) {
    Step.Welcome -> false
    Step.Notifications -> Permissions.notifications(c)
    Step.Alarms -> Permissions.exactAlarm(c) && Permissions.fullScreen(c)
    Step.Location -> Permissions.location(c)
    Step.BackgroundLocation -> Permissions.backgroundLocation(c)
    Step.Battery -> Permissions.batteryUnrestricted(c)
    Step.Home -> false
}

@Composable
fun OnboardingScreen(onFinish: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(ctx) }
    val resume = LocalResumeTick.current
    var index by rememberSaveable { mutableIntStateOf(0) }
    var locationDeclined by rememberSaveable { mutableStateOf(false) }
    var permTick by remember { mutableIntStateOf(0) }
    val steps = Step.entries

    fun next() {
        var i = index + 1
        while (i < steps.size) {
            val s = steps[i]
            val skip = s.done(ctx) ||
                (s == Step.BackgroundLocation && (locationDeclined || !Permissions.location(ctx))) ||
                (s == Step.Home && locationDeclined)
            if (!skip) break
            i++
        }
        if (i >= steps.size) {
            scope.launch { AlarmScheduler.rescheduleAll(ctx) }
            onFinish()
        } else index = i
    }

    val requestOne = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permTick++ }
    val requestMany = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permTick++ }
    fun open(i: Intent) {
        runCatching { ctx.startActivity(i) }.onFailure { ctx.startActivity(Permissions.appSettings(ctx)) }
    }

    val step = steps[index]
    LaunchedEffect(resume, permTick, index) {
        if (step != Step.Welcome && step != Step.Home && step.done(ctx)) next()
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp, vertical = 16.dp),
        ) {
            LinearProgressIndicator(
                progress = { (index + 1f) / steps.size },
                modifier = Modifier.fillMaxWidth(),
            )
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(top = 48.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                when (step) {
                    Step.Welcome -> {
                        StepHeader(Icons.Default.AlarmOn, "GPS目覚まし")
                        Line(Icons.Default.AlarmOn, "決めた時刻に、止めるまで鳴らします")
                        Line(Icons.AutoMirrored.Filled.DirectionsWalk, "家を出たら自動で止まります")
                        Line(Icons.Default.QrCode2, "QR コードや計算問題で、二度寝を防ぎます")
                        Text(
                            "このあと、鳴らすのに必要な許可を順にお願いします。",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Step.Notifications -> {
                        StepHeader(Icons.Default.Notifications, "通知")
                        Text("鳴る前のお知らせと、鳴っているときの画面に使います。")
                    }
                    Step.Alarms -> {
                        StepHeader(Icons.Default.AlarmOn, "時刻どおりに鳴らす")
                        if (!Permissions.exactAlarm(ctx)) Text("「アラームとリマインダー」を許可してください。")
                        if (!Permissions.fullScreen(ctx)) Text("ロック中でも鳴っている画面を出せるように、全画面通知を許可してください。")
                    }
                    Step.Location -> {
                        StepHeader(Icons.Default.LocationOn, "位置情報")
                        LocationDisclosureLines()
                    }
                    Step.BackgroundLocation -> {
                        StepHeader(Icons.Default.LocationOn, "位置情報を常に許可")
                        Text("寝ているあいだも家にいるか確かめるため、次の画面で「常に許可」を選んでください。")
                    }
                    Step.Battery -> {
                        StepHeader(Icons.Default.BatteryChargingFull, "電池の最適化")
                        Text("機種によっては、省電力のためにアラームが遅れることがあります。このアプリを「制限なし」にしてください。")
                    }
                    Step.Home -> HomeStep(prefs)
                }
            }
            Spacer(Modifier.height(16.dp))
            val primary: Pair<String, () -> Unit> = when (step) {
                Step.Welcome -> "はじめる" to { next() }
                Step.Notifications -> "許可する" to {
                    if (Build.VERSION.SDK_INT >= 33) requestOne.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else open(Permissions.notificationSettings(ctx))
                }
                Step.Alarms -> "設定を開く" to {
                    if (!Permissions.exactAlarm(ctx)) open(Permissions.exactAlarmSettings(ctx))
                    else open(Permissions.fullScreenSettings(ctx))
                }
                Step.Location -> "同意して許可する" to {
                    requestMany.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }
                Step.BackgroundLocation -> "設定を開く" to {
                    requestOne.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                }
                Step.Battery -> "設定を開く" to { open(Permissions.batterySettings()) }
                Step.Home -> "完了" to { next() }
            }
            Button(onClick = primary.second, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text(primary.first) }
            if (step != Step.Welcome && step != Step.Home) {
                TextButton(
                    onClick = {
                        if (step == Step.Location) locationDeclined = true
                        next()
                    },
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                ) { Text(if (step == Step.Location) "位置情報を使わない" else "あとで") }
            }
        }
    }
}

@Composable
private fun HomeStep(prefs: Prefs) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var homeSet by remember { mutableStateOf(prefs.homeSet) }
    var ssid by remember { mutableStateOf(prefs.homeSsid) }
    var busy by remember { mutableStateOf(false) }

    StepHeader(Icons.Default.Home, "家を登録")
    Text("家にいるときに登録すると、家を出たらアラームが止まるようになります。あとから設定でも登録できます。")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (homeSet) "自宅の位置を登録しました" else "自宅の位置", Modifier.weight(1f))
        TextButton(enabled = !busy && !homeSet, onClick = {
            busy = true
            scope.launch {
                LocationSource.current(ctx, 30_000, maxAgeMs = 15_000)?.let {
                    prefs.setHome(it.latitude, it.longitude)
                    homeSet = true
                }
                busy = false
            }
        }) { Text("現在地にする") }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(ssid?.let { "家の Wi-Fi: $it" } ?: "家の Wi-Fi", Modifier.weight(1f))
        TextButton(enabled = !busy && ssid == null, onClick = {
            busy = true
            scope.launch {
                WifiMonitor.currentSsid(ctx)?.let { prefs.homeSsid = it; ssid = it }
                busy = false
            }
        }) { Text("今の Wi-Fi にする") }
    }
}

@Composable
private fun StepHeader(icon: ImageVector, title: String) {
    Icon(icon, contentDescription = null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
    Text(title, style = MaterialTheme.typography.headlineMedium)
}

@Composable
private fun Line(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.secondary)
        Spacer(Modifier.width(12.dp))
        Text(text, style = MaterialTheme.typography.bodyLarge)
    }
}

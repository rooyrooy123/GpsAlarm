package com.gpsalarm.app.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.gpsalarm.app.data.AlarmRepository
import com.gpsalarm.app.data.Prefs
import com.gpsalarm.app.notification.Notifications
import com.gpsalarm.app.presence.Barometer
import com.gpsalarm.app.presence.LocationSource
import com.gpsalarm.app.presence.WifiMonitor
import com.gpsalarm.app.schedule.AlarmScheduler
import com.gpsalarm.app.schedule.AlarmTime
import com.gpsalarm.app.ui.LocalResumeTick
import com.gpsalarm.app.ui.Permissions
import com.gpsalarm.app.ui.components.HelpLabel
import com.gpsalarm.app.ui.components.Missing
import com.gpsalarm.app.ui.components.PresenceCard
import com.gpsalarm.app.ui.components.SwitchRow
import com.gpsalarm.app.ui.components.rememberLocationRequest
import com.gpsalarm.app.ui.ringing.QrCaptureActivity
import com.gpsalarm.app.ui.theme.withTabular
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.journeyapps.barcodescanner.ScanContract
import java.util.UUID
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit, onAbout: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(ctx) }
    fun resched() = AlarmRepository.rescheduleNow(ctx)

    val snap = remember { prefs.snapshot() }
    var leaving by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    fun tryLeave() {
        val d = settingsDiff(snap, prefs.snapshot())
        if (d.isEmpty()) onBack() else leaving = d
    }
    BackHandler { tryLeave() }
    leaving?.let { changes ->
        AlertDialog(
            onDismissRequest = { leaving = null },
            title = { Text("変更を保存しますか？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((name, change) in changes) {
                        Column {
                            Text(name, style = MaterialTheme.typography.labelLarge)
                            Text(change, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { leaving = null; onBack() }) { Text("保存する") } },
            dismissButton = {
                TextButton(onClick = {
                    leaving = null
                    prefs.restore(snap)
                    resched()
                    onBack()
                }) { Text("保存しない", color = MaterialTheme.colorScheme.error) }
            },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("設定") },
                navigationIcon = {
                    IconButton(onClick = { tryLeave() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る") }
                },
                actions = { TextButton(onClick = onBack) { Text("保存する") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PermissionSection()

            Divider()
            Section("家")
            PresenceCard(startExpanded = true)
            HomeLocationRow(prefs, onChanged = { resched() })
            HomeWifiRow(prefs, onChanged = { resched() })
            Stepper(
                "家の範囲", prefs.radiusM, 10..5000, 50,
                stepOf = { if (it < 200) 10 else 50 }, format = { "$it m" },
                help = "自宅からこの距離より遠いと、GPS で「家の外」と判断します。GPS の誤差のぶんは差し引いて判断します。",
            ) { prefs.radiusM = it }
            Stepper(
                "Wi-Fi の弱さの基準", prefs.wifiWeakDbm, -95..-60, 5, format = { "$it dBm" },
                help = "家の Wi-Fi がこの強さ以下になったら「家を出た」側に数えます。数字が小さいほど弱い電波です (−50 で強い、−90 でほぼ圏外)。",
            ) { prefs.wifiWeakDbm = it }
            Stepper(
                "Wi-Fi が切れてから止めるまで", prefs.wifiSustainSec, 0..300, 10,
                stepOf = { if (it < 30) 5 else 10 }, format = { if (it == 0) "すぐ" else "$it 秒" },
                help = "家の Wi-Fi が切れるか基準より弱くなってから、この時間たったら家を出たと判断して止めます。「すぐ」なら待ちません。緊急停止の計算中と二度寝チェック中は、この設定に関係なくすぐ止めます。",
            ) { prefs.wifiSustainSec = it }
            var lostAway by remember { mutableStateOf(prefs.wifiLostMeansAway) }
            SwitchRow(
                "Wi-Fi が切れたら家を出たとみなす", lostAway,
                help = "オンにすると、家の Wi-Fi が切れた・弱くなったときは、気圧や GPS に関係なく家を出たと判断します。" +
                    "朝にルーターがたまたま落ちていると、家にいても鳴らなくなるので注意してください。" +
                    "オフなら、気圧 (記録が無いときは GPS) で家の中か確かめます。",
            ) { lostAway = it; prefs.wifiLostMeansAway = it }
            if (!lostAway && Barometer.available(ctx)) {
                var baroOn by remember { mutableStateOf(prefs.baroEnabled) }
                SwitchRow(
                    "気圧で階を見分ける", baroOn,
                    help = "GPS は高さが分からないので、マンションの別の階 (食堂など) でも「家の中」と出てしまいます。" +
                        "家の Wi-Fi に強くつながっているときの気圧を「家の高さ」として覚えておき、Wi-Fi が切れたときに今の気圧と比べて、同じ階なら家、違う階なら家を出たと判断します。" +
                        "家の高さの記録が無い・古いときは GPS で判断します。",
                ) { baroOn = it; prefs.baroEnabled = it }
                if (baroOn) {
                    Stepper(
                        "別の階とみなす気圧の差", prefs.baroDiff10, 3..40, 1,
                        format = { "%.1f hPa".format(it / 10f) },
                        help = "家の高さとの気圧の差がこれ以上なら別の階とみなします。1 階ぶん (約 3 m) で約 0.35 hPa、1.0 hPa で約 8 m (2〜3 階ぶん) です。",
                    ) { prefs.baroDiff10 = it }
                    Stepper(
                        "家の高さの記録を使う時間", prefs.baroMaxAgeMin, 30..720, 30,
                        format = { if (it % 60 == 0) "${it / 60} 時間" else "${it / 60}時間${it % 60}分" },
                        help = "天気で気圧は少しずつ変わるので、これより古い記録は使わず GPS で判断します。" +
                            "記録は、家の Wi-Fi に強くつながっているとき (鳴る前の通知・外出チェック・アプリを開いたとき・鳴っている間) に取り直します。",
                    ) { prefs.baroMaxAgeMin = it }
                    val at = prefs.homePressureAt
                    Text(
                        if (at == 0L) "家の高さ: まだ記録なし"
                        else "家の高さ: %.1f hPa (%s に記録)".format(prefs.homePressure, AlarmTime.format(at)),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Stepper(
                "鳴る前の外出チェック", prefs.gpsBeforeMin, 0..120, 5,
                format = { if (it == 0) "しない" else "$it 分前" },
                help = "鳴る時刻のこの時間前に、家にいるかを 1 回確かめます。もう家を出ていたら、その回は鳴らさずに解除します。",
            ) { prefs.gpsBeforeMin = it; resched() }
            var holdMax by remember { mutableIntStateOf(prefs.holdMaxSec) }
            Stepper(
                "外出中かもしれないとき様子を見る", prefs.holdMaxSec, 0..600, 30,
                format = { if (it == 0) "しない" else "最大 ${durationText(it)}" },
                help = "鳴る直前に家の Wi-Fi が弱まってきていたら、家を出ている途中かもしれないので、すぐには鳴らさずに様子を見ます。" +
                    "さらに弱まるたびに少しずつ延ばし、圏外になれば鳴らさずに解除します。弱まるのが止まったら鳴ります。",
            ) { prefs.holdMaxSec = it; holdMax = it }
            if (holdMax > 0) {
                Stepper(
                    "弱まったとみなす幅", prefs.holdDropDb, 2..20, 1, format = { "$it dB" },
                    help = "数分前に測った強さから、これだけ下がっていたら様子を見ます。",
                ) { prefs.holdDropDb = it }
                Stepper(
                    "1 回に延ばす時間", prefs.holdStepSec, 10..120, 10, format = { durationText(it) },
                ) { prefs.holdStepSec = it }
            }

            Divider()
            Section(
                "今から家を出る",
                help = "止め方が「家を出る」のアラームで「今から家を出る」を押すと、しばらく鳴らさずに待ちます。" +
                    "家の Wi-Fi が急に弱まるたびに待ち時間が延び、Wi-Fi が基準より弱くなる (ほぼ圏外になる) と家を出たと判断して止まります。" +
                    "待ち時間が切れたら再び鳴ります。",
            )
            Stepper("家を出るまで待つ時間", prefs.leaveGraceSec, 30..1800, 30, format = { durationText(it) }) { prefs.leaveGraceSec = it }
            Stepper(
                "Wi-Fi が弱まるたびに延ばす", prefs.leaveExtendSec, 5..600, 30,
                stepOf = { if (it < 60) 5 else 30 }, format = { "+${durationText(it)}" },
            ) { prefs.leaveExtendSec = it }
            Stepper(
                "急に弱まったとみなす幅", prefs.leaveDropDb, 3..40, 1, format = { "$it dB" },
                help = "家の Wi-Fi が、直前の一番強かったときからこれだけ下がったら「急に弱まった」として待ち時間を延ばします。",
            ) { prefs.leaveDropDb = it }
            Stepper(
                "待つ時間の上限", prefs.leaveMaxSec, 300..3600, 60, format = { durationText(it) },
                help = "延ばしても、押してからこの時間を超えたら再び鳴ります。",
            ) { prefs.leaveMaxSec = it }

            Divider()
            Section("鳴る前の通知")
            Stepper("1 回目", prefs.pre1Min, 0..180, 5, format = { if (it == 0) "なし" else "$it 分前" }) { prefs.pre1Min = it; resched() }
            Stepper("2 回目", prefs.pre2Min, 0..60, 1, format = { if (it == 0) "なし" else "$it 分前" }) { prefs.pre2Min = it; resched() }
            Stepper(
                "解除できるのは", prefs.skipLockMin, 0..60, 5, format = { if (it == 0) "いつでも" else "$it 分前まで" },
                help = "鳴る時刻のこの時間前を過ぎると、通知・一覧・バブルのどこからも、その回をスキップ・オフ・削除できなくなります。寝ぼけて解除して二度寝するのを防ぎます。「いつでも」にすると、鳴る直前まで解除できます。",
            ) { prefs.skipLockMin = it; resched() }
            BubbleRows(prefs, onChanged = { resched() })

            Divider()
            QrSection(prefs)

            Divider()
            Section("緊急停止と二度寝チェック")
            Stepper(
                "計算問題", prefs.taskCount, 1..20, 1, format = { "$it 問" },
                help = "緊急停止を押したときに解く問題の数です。",
            ) { prefs.taskCount = it }
            Stepper(
                "家を出るアラームの計算問題", prefs.taskCountLeave, 1..40, 1, format = { "$it 問" },
                help = "止め方が「家を出る」のアラームで緊急停止したときの問題の数です。",
            ) { prefs.taskCountLeave = it }
            Stepper(
                "「今日は休み」の計算問題", prefs.taskCountDayOff, 5..40, 5, format = { "$it 問" },
                help = "鳴っている画面で「今日は休み」を押したときに解く問題の数です。緊急停止より難しい問題が出ます。",
            ) { prefs.taskCountDayOff = it }
            Stepper(
                "手を止めたら鳴るまで", prefs.taskIdleSec, 10..180, 5, format = { "$it 秒" },
                help = "計算問題の途中で、この時間キーを押さないと再び鳴ります。画面を消したときはすぐ鳴ります。",
            ) { prefs.taskIdleSec = it }
            Stepper(
                "二度寝チェック", prefs.watchMin, 0..60, 5, format = { if (it == 0) "しない" else "$it 分間" },
                help = "緊急停止で止めたあと、この時間のあいだ二度寝していないか見張ります。家を出たと判断したら見張りは終わります。",
            ) { prefs.watchMin = it }
            Stepper(
                "置いたままで二度寝", prefs.stillSec, 60..900, 30, format = { durationText(it) },
                help = "二度寝チェック中に、画面が消えたままスマホがこの時間まったく動かなければ、二度寝したと判断して再び鳴ります。",
            ) { prefs.stillSec = it }

            Divider()
            Section("音")
            var maxVol by remember { mutableStateOf(prefs.maxVolume) }
            SwitchRow("鳴っている間はスマホを最大音量", maxVol) { maxVol = it; prefs.maxVolume = it }

            Divider()
            OutputSection(prefs)

            Divider()
            LineRow("このアプリについて", "バージョン・ライセンス・プライバシー") {
                TextButton(onClick = onAbout) { Text("開く") }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun Section(title: String, help: String? = null) {
    HelpLabel(title, help, Modifier.padding(top = 10.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OutputSection(prefs: Prefs) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf(prefs.pcAddress) }
    var token by remember { mutableStateOf(prefs.pcToken) }
    var result by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf(false) }
    val resume = LocalResumeTick.current
    var permTick by remember { mutableIntStateOf(0) }
    val reqLocal = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permTick++ }

    Section(
        "PC のスピーカー",
        help = "アラームごとに「鳴らす場所」を PC か両方にすると、家の PC のスピーカーでも鳴らします。" +
            "PC で受け口 (GpsAlarmSpeaker) を動かしておき、「PC とつなぐ」を押して PC に出る確認で「はい」を押せば使えます。" +
            "PC の電源が切れている・出力がヘッドホン・音量が小さい・ミュートのときは、その回だけスマホで鳴らします。",
    )
    key(resume, permTick) {
        val needLocal = Build.VERSION.SDK_INT >= 37 &&
            ctx.checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK") != PackageManager.PERMISSION_GRANTED
        if (needLocal) {
            Missing("同じ Wi-Fi の機器への接続が未許可", "許可する") { reqLocal.launch("android.permission.ACCESS_LOCAL_NETWORK") }
        }
    }
    LineRow(
        "PC",
        if (token.isNotBlank() && address.isNotBlank()) "つないだ PC: $address" else "未接続",
    ) {
        Button(enabled = !finding, onClick = {
            finding = true
            result = "PC の画面に出る確認で「はい」を押してください"
            scope.launch {
                val err = com.gpsalarm.app.pc.PcSpeakerClient.pair(ctx, prefs)
                finding = false
                if (err == null) {
                    address = prefs.pcAddress; token = prefs.pcToken
                    result = "PC とつなぎました"
                } else result = err
            }
        }) { Text(if (finding) "PC の確認待ち…" else if (token.isBlank()) "PC とつなぐ" else "つなぎ直す") }
    }
    Stepper(
        "PC の合成音の大きさ", prefs.pcToneVolume, 5..100, 5, format = { "$it %" },
        help = "PC で鳴らすチャイムや電子音などの大きさです。PC のスピーカーは大きく鳴るので、初期値は小さめにしています。",
    ) { prefs.pcToneVolume = it }
    Stepper(
        "PC の読み上げの大きさ", prefs.pcTtsVolume, 50..300, 10, format = { "$it %" },
        help = "PC で時刻を読み上げる声の大きさです。100% が Windows の音声そのままの大きさです。",
    ) { prefs.pcTtsVolume = it }
    var voice by remember { mutableStateOf(prefs.pcVoice) }
    HelpLabel(
        "PC の読み上げの声",
        "Ayumi は女性の高めの声、Haruka は女性の落ち着いた声、Ichiro は男性の声です。PC の Windows に入っている音声を使います。",
    )
    val voices = listOf("Ayumi" to "Ayumi", "Haruka" to "Haruka", "Ichiro" to "Ichiro")
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        voices.forEachIndexed { i, (key, name) ->
            SegmentedButton(
                selected = voice == key,
                onClick = { voice = key; prefs.pcVoice = key },
                shape = SegmentedButtonDefaults.itemShape(i, voices.size),
            ) { Text(name) }
        }
    }
    Stepper(
        "PC の最低音量", prefs.pcMinVolume, 0..50, 5, format = { "$it %" },
        help = "PC の音量がこれより小さいときは、PC では鳴らさずスマホで鳴らします。",
    ) { prefs.pcMinVolume = it }
    var pcCheck by remember { mutableStateOf(prefs.pcCheckEnabled) }
    SwitchRow(
        "PC で鳴らせるか前もって確認", pcCheck,
        help = "PC とつないだ Wi-Fi に入ったときと、毎日深夜 0 時に確かめます。" +
            "これから 24 時間以内に PC で鳴らすアラームがあって PC につながらなければ通知します (問題がなければ何も出しません)。" +
            "1 回目の鳴る前の通知のときにも確かめます。",
    ) {
        pcCheck = it; prefs.pcCheckEnabled = it
        com.gpsalarm.app.schedule.AlarmScheduler.schedulePcCheck(ctx)
    }
    key(resume, permTick) {
        val needLocal = Build.VERSION.SDK_INT >= 37 &&
            ctx.checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK") != PackageManager.PERMISSION_GRANTED
        if (needLocal) {
            Missing("同じ Wi-Fi の機器への接続が未許可", "許可する") { reqLocal.launch("android.permission.ACCESS_LOCAL_NETWORK") }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
            enabled = !checking && token.isNotBlank(),
            onClick = {
                checking = true
                scope.launch {
                    val c = com.gpsalarm.app.pc.PcSpeakerClient.check(ctx, prefs)
                    address = prefs.pcAddress
                    checking = false
                    result = if (c.ok) "鳴らせます ${c.name} 音量 ${c.volume}%" else c.reason
                }
            },
        ) { Text(if (checking) "確認中…" else "PC につながるか確かめる") }
    }
    result?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
private fun Divider() = HorizontalDivider(Modifier.padding(top = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)

private fun durationText(sec: Int): String = when {
    sec < 60 -> "$sec 秒"
    sec % 60 == 0 -> "${sec / 60} 分"
    else -> "${sec / 60}分${sec % 60}秒"
}

@Composable
private fun Stepper(
    label: String, initial: Int, range: IntRange, step: Int,
    stepOf: ((Int) -> Int)? = null,
    format: (Int) -> String,
    help: String? = null,
    onChange: (Int) -> Unit,
) {
    var v by remember { mutableIntStateOf(initial) }
    fun set(n: Int) { v = n.coerceIn(range); onChange(v) }
    val up = stepOf?.invoke(v) ?: step
    val down = stepOf?.invoke(v - 1) ?: step
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        HelpLabel(label, help, Modifier.weight(1f))
        OutlinedButton(onClick = { set(v - down) }, enabled = v > range.first, modifier = Modifier.size(48.dp),
            contentPadding = PaddingValues(0.dp)) { Text("−") }
        Text(
            format(v), Modifier.widthIn(min = 88.dp).padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodyLarge.withTabular(), textAlign = TextAlign.Center,
        )
        OutlinedButton(onClick = { set(v + up) }, enabled = v < range.last, modifier = Modifier.size(48.dp),
            contentPadding = PaddingValues(0.dp)) { Text("+") }
    }
}

@Composable
private fun LineRow(label: String, value: String?, content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label)
            if (value != null) {
                Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        content()
    }
}

@Composable
private fun PermissionSection() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val resume = LocalResumeTick.current
    val req = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }
    val location = rememberLocationRequest { tick++ }
    val reqOne = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val open: (Intent) -> Unit = { i ->
        runCatching { ctx.startActivity(i) }.onFailure { ctx.startActivity(Permissions.appSettings(ctx)) }
    }

    key(tick, resume) {
        val rows = listOf(
            Triple("通知", Permissions.notifications(ctx)) {
                if (Build.VERSION.SDK_INT >= 33) reqOne.launch(Manifest.permission.POST_NOTIFICATIONS)
                else open(Permissions.notificationSettings(ctx))
            },
            Triple("正確なアラーム", Permissions.exactAlarm(ctx)) { open(Permissions.exactAlarmSettings(ctx)) },
            Triple("ロック画面に表示", Permissions.fullScreen(ctx)) { open(Permissions.fullScreenSettings(ctx)) },
            Triple("位置情報", Permissions.location(ctx)) {
                location.askForeground()
            },
            Triple("位置情報を常に許可", Permissions.backgroundLocation(ctx)) {
                if (!Permissions.location(ctx)) {
                    location.askForeground()
                } else location.askBackground()
            },
            Triple("カメラ", Permissions.camera(ctx)) { reqOne.launch(Manifest.permission.CAMERA) },
            Triple("電池の最適化をしない", Permissions.batteryUnrestricted(ctx)) { open(Permissions.batterySettings()) },
        )
        val missing = rows.filter { !it.second }
        Section(if (missing.isEmpty()) "権限" else "権限 (${missing.size} 件未許可)")
        for ((name, ok, fix) in rows) {
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    if (ok) Icons.Default.CheckCircle else Icons.Default.Warning, contentDescription = if (ok) "許可済み" else "未許可",
                    tint = if (ok) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(20.dp),
                )
                Text(name, Modifier.weight(1f).padding(start = 12.dp))
                if (!ok) TextButton(onClick = fix) { Text("許可する") }
            }
        }
    }
}

@Composable
private fun HomeLocationRow(prefs: Prefs, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var set by remember { mutableStateOf(prefs.homeSet) }
    var busy by remember { mutableStateOf(false) }
    val location = rememberLocationRequest()

    LineRow("自宅の位置", if (set) "%.5f, %.5f".format(prefs.homeLat, prefs.homeLng) else "未登録") {
        if (set) TextButton(onClick = { prefs.clearHome(); set = false; onChanged() }) { Text("消す") }
        Button(enabled = !busy, onClick = {
            if (!LocationSource.hasForeground(ctx)) {
                location.askForeground()
            } else scope.launch {
                busy = true
                val loc = LocationSource.current(ctx, 30_000, maxAgeMs = 15_000)
                busy = false
                if (loc == null) {
                    toast(ctx, "現在地を取得できません。位置情報をオンにして窓の近くで試してください")
                } else {
                    prefs.setHome(loc.latitude, loc.longitude)
                    set = true
                    onChanged()
                }
            }
        }) { Text(if (busy) "取得中…" else "現在地にする") }
    }
}

@Composable
private fun HomeWifiRow(prefs: Prefs, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ssid by remember { mutableStateOf(prefs.homeSsid) }
    var busy by remember { mutableStateOf(false) }
    val location = rememberLocationRequest()

    LineRow("家の Wi-Fi", ssid ?: "未登録") {
        if (ssid != null) TextButton(onClick = { prefs.homeSsid = null; ssid = null; onChanged() }) { Text("消す") }
        Button(enabled = !busy, onClick = {
            if (!LocationSource.hasForeground(ctx)) {
                location.askForeground()
            } else scope.launch {
                busy = true
                val s = WifiMonitor.currentSsid(ctx)
                busy = false
                if (s == null) {
                    toast(ctx, "Wi-Fi の名前を読めません。家の Wi-Fi につないで位置情報をオンにしてください")
                } else {
                    prefs.homeSsid = s; ssid = s
                    onChanged()
                }
            }
        }) { Text(if (busy) "確認中…" else "今の Wi-Fi にする") }
    }
}

@Composable
private fun BubbleRows(prefs: Prefs, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(prefs.bubbleEnabled) }
    val resume = LocalResumeTick.current
    SwitchRow("鳴る直前にバブルで解除ボタン", on) { on = it; prefs.bubbleEnabled = it; onChanged() }
    if (on) {
        Stepper(
            "バブルを出す", prefs.bubbleLeadSec, 5..3600, 5,
            stepOf = { if (it < 60) 5 else if (it < 600) 30 else 60 },
            format = { "${durationText(it)}前" },
            help = "鳴る時刻のこの時間前に、画面の上に浮かぶバブルを出します。開くと、その回だけ解除できます。",
        ) { prefs.bubbleLeadSec = it; onChanged() }
        key(resume) {
            if (!Notifications.bubblesAllowed(ctx)) {
                Missing("このアプリのバブルがオフ", "オンにする") {
                    runCatching { ctx.startActivity(Notifications.bubbleSettings(ctx)) }
                }
            }
        }
    }
}

@Composable
private fun QrSection(prefs: Prefs) {
    val ctx = LocalContext.current
    var code by remember { mutableStateOf(prefs.qrCode) }
    var showImage by remember { mutableStateOf(false) }
    val scan = rememberLauncherForActivityResult(ScanContract()) { r ->
        val text = r.contents ?: return@rememberLauncherForActivityResult
        prefs.qrCode = text
        code = text
        showImage = false
    }

    Section("QR コード")
    LineRow("止めるための QR", if (code.isNullOrEmpty()) "未登録" else "登録済み") {
        if (!code.isNullOrEmpty()) {
            TextButton(onClick = { prefs.qrCode = null; code = null; showImage = false }) { Text("消す") }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = { scan.launch(QrCaptureActivity.options("止めるときに使う QR コードを読み取ってください")) }) {
            Text("手持ちの QR を読む")
        }
        OutlinedButton(onClick = {
            val c = "GPSALARM-" + UUID.randomUUID().toString().take(8)
            prefs.qrCode = c; code = c; showImage = true
        }) { Text("新しく作る") }
    }
    if (!code.isNullOrEmpty()) {
        TextButton(onClick = { showImage = !showImage }) { Text(if (showImage) "QR を隠す" else "QR を表示") }
    }
    if (showImage && !code.isNullOrEmpty()) {
        val bmp = remember(code) { runCatching { BarcodeEncoder().encodeBitmap(code!!, BarcodeFormat.QR_CODE, 600, 600) }.getOrNull() }
        if (bmp != null) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Image(
                    bmp.asImageBitmap(), contentDescription = "登録した QR コード",
                    modifier = Modifier.size(240.dp).background(Color.White).padding(8.dp),
                )
            }
        }
    }
    Stepper(
        "読み取りの猶予", prefs.qrTimeoutSec, 15..600, 15, format = { durationText(it) },
        help = "鳴っている間に QR の読み取り画面を開くと音が止まります。この時間内に読めなければ再び鳴ります。",
    ) { prefs.qrTimeoutSec = it }
}

private fun toast(c: Context, s: String) = Toast.makeText(c, s, Toast.LENGTH_LONG).show()

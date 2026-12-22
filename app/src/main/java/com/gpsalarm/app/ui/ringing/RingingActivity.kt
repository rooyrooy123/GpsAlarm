package com.gpsalarm.app.ui.ringing

import android.os.Bundle
import android.os.PowerManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gpsalarm.app.data.AlarmRepository
import com.gpsalarm.app.data.Prefs
import com.gpsalarm.app.ringing.AlarmService
import com.gpsalarm.app.ringing.Phase
import com.gpsalarm.app.ringing.RingingStore
import com.gpsalarm.app.ringing.RingingUiState
import com.gpsalarm.app.schedule.AlarmTime
import com.gpsalarm.app.ui.components.stopIcon
import com.gpsalarm.app.ui.theme.AppTheme
import com.gpsalarm.app.ui.theme.TimeText
import com.gpsalarm.app.ui.theme.withTabular
import com.journeyapps.barcodescanner.ScanContract
import java.time.LocalTime
import kotlinx.coroutines.delay

class RingingActivity : ComponentActivity() {
    private var scanning = false

    override fun onStop() {
        super.onStop()
        val power = getSystemService(PowerManager::class.java)
        if (!scanning && !isChangingConfigurations && power.isInteractive) {
            AlarmService.current?.onLeftScreen()
        }
    }

    private val scan = registerForActivityResult(ScanContract()) { result ->
        scanning = false
        val svc = AlarmService.current ?: return@registerForActivityResult
        val text = result.contents ?: return@registerForActivityResult
        if (!svc.onQrScanned(text)) {
            Toast.makeText(this, "登録した QR コードと違います", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            AppTheme(dark = true) {
                val s by RingingStore.state.collectAsStateWithLifecycle()
                LaunchedEffect(s.phase) { if (s.phase == Phase.IDLE) finish() }
                BackHandler(enabled = s.phase != Phase.WATCH) {  }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    RingScreen(
                        s = s,
                        onStop = { AlarmService.current?.stopByUser() },
                        onQr = {
                            AlarmService.current?.openQr()
                            scanning = true
                            scan.launch(QrCaptureActivity.options("登録した QR コードを読み取ってください"))
                        },
                        onEmergency = { AlarmService.current?.startEmergency() },
                        onClose = { finish() },
                    )
                }
            }
        }
    }
}

@Composable
private fun RingScreen(s: RingingUiState, onStop: () -> Unit, onQr: () -> Unit, onEmergency: () -> Unit, onClose: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) { now = System.currentTimeMillis(); delay(500) }
    }
    val t = LocalTime.now()

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (s.test) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("テスト", Modifier.weight(1f), color = MaterialTheme.colorScheme.tertiary)
                TextButton(onClick = { AlarmService.current?.endTest() }) { Text("テストを終了") }
            }
        } else {
            Spacer(Modifier.height(24.dp))
        }
        Text("%d:%02d".format(t.hour, t.minute), style = TimeText.huge)
        if (s.label.isNotBlank()) Text(s.label, style = MaterialTheme.typography.titleLarge)
        if (s.outputNote.isNotBlank()) {
            Text(s.outputNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (s.message.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(s.message, color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(32.dp))

        when (s.phase) {
            Phase.RINGING -> RingingButtons(s, onStop, onQr, onEmergency)
            Phase.QR_WAIT -> {
                val left = ((s.deadline - now) / 1000).coerceAtLeast(0)
                Text("あと $left 秒で再び鳴ります", style = MaterialTheme.typography.headlineSmall.withTabular())
                Spacer(Modifier.height(24.dp))
                BigButton("QR コードを読む", onQr)
                Spacer(Modifier.height(12.dp))
                OutlinedButton(onClick = onEmergency, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("緊急停止") }
            }
            Phase.TASK -> {
                TaskPanel(s, now)
                BackToRinging()
            }
            Phase.WATCH -> {
                Text("二度寝チェック中", style = MaterialTheme.typography.headlineSmall)
                Text("${AlarmTime.formatHm(s.watchUntil)} まで", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Text(
                    "画面を消してスマホを ${s.stillSec / 60} 分置くと再び鳴ります",
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium,
                )
                Spacer(Modifier.height(24.dp))
                BigButton("閉じる", onClose)
            }
            Phase.LEAVING -> {
                val left = ((s.deadline - now) / 1000).coerceAtLeast(0)
                Text("家を出るのを待っています", style = MaterialTheme.typography.titleMedium)
                Text(
                    "あと %d:%02d で再び鳴ります".format(left / 60, left % 60),
                    style = MaterialTheme.typography.headlineSmall.withTabular(),
                )
                Spacer(Modifier.height(24.dp))
                OutlinedButton(onClick = onEmergency, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text("緊急停止") }
                Spacer(Modifier.height(8.dp))
                BackToRinging()
            }
            Phase.CHECKING -> Text("家にいるか確認中…", style = MaterialTheme.typography.titleMedium)
            Phase.IDLE -> Unit
        }

        if (s.phase in DAY_OFF_PHASES) DayOffButton()

        if (s.env.isNotBlank()) {
            Spacer(Modifier.height(20.dp))
            Text(
                s.env, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun RingingButtons(s: RingingUiState, onStop: () -> Unit, onQr: () -> Unit, onEmergency: () -> Unit) {
    when {
        s.needLeave -> {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(stopIcon(com.gpsalarm.app.data.Alarm.STOP_LEAVE), contentDescription = null, Modifier.size(28.dp))
                Spacer(Modifier.width(8.dp))
                Text("家を出ると止まります", style = MaterialTheme.typography.titleLarge)
            }
            Spacer(Modifier.height(24.dp))
            BigButton("今から家を出る") { AlarmService.current?.startLeaving() }
            Spacer(Modifier.height(16.dp))
        }
        s.needQr -> {
            BigButton("QR コードを読む", onQr)
            Spacer(Modifier.height(16.dp))
            if (s.canLeave) {
                OutlinedButton(onClick = { AlarmService.current?.startLeaving() }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Text("今から家を出る")
                }
                Spacer(Modifier.height(12.dp))
            }
        }
        else -> {
            BigButton("停止", onStop)
            if (s.canLeave) {
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = { AlarmService.current?.startLeaving() }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                    Text("今から家を出る")
                }
            }
            return
        }
    }
    OutlinedButton(onClick = onEmergency, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        Text("緊急停止")
    }
}

private val DAY_OFF_PHASES = setOf(Phase.RINGING, Phase.QR_WAIT, Phase.LEAVING, Phase.WATCH)

@Composable
private fun DayOffButton() {
    val ctx = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Spacer(Modifier.height(16.dp))
    TextButton(onClick = { open = true }, modifier = Modifier.height(48.dp)) { Text("今日は休み") }
    if (!open) return

    var rest by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        rest = AlarmRepository.countRestOfToday(ctx) + AlarmRepository.countLockedToday(ctx)
    }
    val count = remember { Prefs(ctx).taskCountDayOff }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("今日は休み？") },
        text = {
            val others = if (rest > 0) "と、今日このあとの $rest 件" else ""
            Text("難しめの計算問題を $count 問解くと、このアラーム$others を止めます。")
        },
        confirmButton = {
            TextButton(onClick = { open = false; AlarmService.current?.startDayOffTask() }) { Text("問題を解く") }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text("やめる") } },
    )
}

@Composable
private fun BackToRinging() {
    TextButton(
        onClick = { AlarmService.current?.backToRinging() },
        modifier = Modifier.fillMaxWidth().height(48.dp),
    ) { Text("戻る (アラームを鳴らす)") }
}

@Composable
private fun BigButton(text: String, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.fillMaxWidth().height(72.dp)) {
        Text(text, fontSize = 22.sp)
    }
}

@Composable
private fun TaskPanel(s: RingingUiState, now: Long) {
    val p = s.problems.getOrNull(s.solved) ?: return
    var input by remember(s.solved, p) { mutableStateOf("") }
    val left = ((s.deadline - now) / 1000).coerceAtLeast(0)

    if (s.dayOffTask) Text("今日を休みにする", color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text("${s.solved + 1} / ${s.problems.size} 問", style = MaterialTheme.typography.titleMedium)
    Text("手を止めると $left 秒で鳴ります", style = MaterialTheme.typography.bodySmall.withTabular())
    Spacer(Modifier.height(12.dp))
    Text("${p.text} = ", fontSize = 40.sp, fontWeight = FontWeight.Bold)
    Text(input.ifEmpty { "?" }, fontSize = 44.sp, color = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.height(12.dp))

    fun press(k: String) {
        val svc = AlarmService.current ?: return
        svc.taskPing()
        when (k) {
            "←" -> input = input.dropLast(1)
            "OK" -> {
                val v = input.toIntOrNull() ?: return
                svc.answer(v)
                input = ""
            }
            else -> if (input.length < 5) input += k
        }
    }

    val digits = remember(s.solved, p) { (0..9).map { it.toString() }.shuffled() }
    val rows = listOf(
        digits.subList(0, 3), digits.subList(3, 6), digits.subList(6, 9),
        listOf("←", digits[9], "OK"),
    )
    for (r in rows) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (k in r) {
                FilledTonalButton(
                    onClick = { press(k) },
                    modifier = Modifier.weight(1f).height(64.dp),
                    colors = if (k == "OK") ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                ) { Text(k, fontSize = 26.sp) }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

package com.gpsalarm.app.ui.edit

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioTrack
import android.media.RingtoneManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import com.gpsalarm.app.data.Alarm
import com.gpsalarm.app.data.AlarmRepository
import com.gpsalarm.app.data.AppDatabase
import com.gpsalarm.app.data.Prefs
import com.gpsalarm.app.ringing.AlarmService
import com.gpsalarm.app.ringing.Tones
import com.gpsalarm.app.schedule.SkipLock
import com.gpsalarm.app.ui.components.DayDots
import com.gpsalarm.app.ui.components.HelpLabel
import com.gpsalarm.app.ui.components.Missing
import com.gpsalarm.app.ui.components.SwitchRow
import com.gpsalarm.app.ui.components.soundName
import com.gpsalarm.app.ui.components.stopIcon
import com.gpsalarm.app.ui.components.stopName
import java.time.DayOfWeek
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AlarmEditScreen(alarmId: Long, onDone: () -> Unit, onOpenSettings: () -> Unit) {
    val ctx = LocalContext.current
    var loaded by remember { mutableStateOf<Alarm?>(null) }
    LaunchedEffect(alarmId) {
        loaded = if (alarmId == 0L) Alarm(days = defaultDaysFor(Prefs(ctx).listFilter))
        else AppDatabase.get(ctx).alarmDao().get(alarmId) ?: Alarm()
    }
    val a = loaded ?: return
    EditForm(a, onDone, onOpenSettings)
}

private fun defaultDaysFor(filter: String): Int = when (filter) {
    "once" -> 0
    else -> DayOfWeek.entries.firstOrNull { it.name == filter }?.let { 1 shl (it.value - 1) } ?: 0b0011111
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditForm(initial: Alarm, onDone: () -> Unit, onOpenSettings: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    val prefs = remember { Prefs(ctx) }
    val time = rememberTimePickerState(initialHour = initial.hour, initialMinute = initial.minute, is24Hour = true)
    var days by remember { mutableStateOf(initial.days) }
    var label by remember { mutableStateOf(initial.label) }
    var sound by remember { mutableStateOf(initial.sound) }
    var ringtone by remember { mutableStateOf(initial.ringtoneUri) }
    var vibrate by remember { mutableStateOf(initial.vibrate) }
    var stop by remember { mutableStateOf(initial.stopMethod()) }
    var leaveOff by remember { mutableStateOf(initial.gpsAutoDismiss) }
    var output by remember { mutableStateOf(initial.output) }
    var speakTime by remember { mutableStateOf(initial.speakTime) }

    fun current(): Alarm = initial.copy(
        hour = time.hour, minute = time.minute, days = days, label = label.trim(),
        sound = sound, ringtoneUri = ringtone, vibrate = vibrate, gpsAutoDismiss = leaveOff, output = output,
        speakTime = speakTime,
        enabled = true,
        skipTimes = if (time.hour == initial.hour && time.minute == initial.minute && days == initial.days) initial.skipTimes else "",
    ).withStopMethod(stop)

    fun saveAndClose(then: (Alarm) -> Unit = {}) {
        scope.launch {
            val saved = AlarmRepository.saveByUser(ctx, current())
            if (saved == null) {
                Toast.makeText(ctx, SkipLock.message(ctx), Toast.LENGTH_LONG).show()
                return@launch
            }
            then(saved)
            onDone()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val uri = r.data?.let { IntentCompat.getParcelableExtra(it, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java) }
            ringtone = uri?.toString()
            sound = Alarm.SOUND_RINGTONE
        } else if (ringtone != null) {
            sound = Alarm.SOUND_RINGTONE
        }
    }
    fun openPicker() = picker.launch(
        Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, ringtone?.let { Uri.parse(it) })
    )

    var playing by remember { mutableStateOf<String?>(null) }
    var track by remember { mutableStateOf<AudioTrack?>(null) }
    fun stopPreview() { track?.let { runCatching { it.stop() }; it.release() }; track = null; playing = null }
    DisposableEffect(Unit) { onDispose { stopPreview() } }
    LaunchedEffect(playing) {
        if (playing != null) { delay(4000); stopPreview() }
    }

    val homeRegistered = prefs.homeSet || !prefs.homeSsid.isNullOrEmpty()

    var waitingTest by remember { mutableStateOf(false) }
    var afterTest by remember { mutableStateOf(false) }
    val ring by com.gpsalarm.app.ringing.RingingStore.state.collectAsState()
    LaunchedEffect(ring.phase) {
        if (waitingTest && ring.phase == com.gpsalarm.app.ringing.Phase.IDLE) {
            waitingTest = false
            afterTest = true
        }
    }

    var leaving by remember { mutableStateOf<List<Pair<String, String>>?>(null) }
    fun tryLeave() {
        val d = diff(ctx, initial, current())
        if (d.isEmpty()) onDone() else leaving = d
    }
    BackHandler { tryLeave() }
    leaving?.let { changes ->
        AlertDialog(
            onDismissRequest = { leaving = null },
            title = { Text("変更を保存しますか？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for ((name, change) in changes) {
                        Column {
                            Text(name, style = MaterialTheme.typography.labelLarge)
                            Text(change, style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    leaving = null
                    saveAndClose()
                }) { Text("保存する") }
            },
            dismissButton = {
                TextButton(onClick = { leaving = null; onDone() }) {
                    Text("保存しない", color = MaterialTheme.colorScheme.error)
                }
            },
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(if (initial.id == 0L) "アラームを追加" else "アラームを編集") },
                navigationIcon = {
                    IconButton(onClick = { tryLeave() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る") }
                },
                actions = {
                    TextButton(onClick = { saveAndClose() }) { Text("保存する") }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { TimePicker(state = time) }

            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                DayDots(days, dot = 40.dp, onToggle = { days = it })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                FilterChip(selected = days == 0b0011111, onClick = { days = 0b0011111 }, label = { Text("平日") })
                FilterChip(selected = days == 0b1100000, onClick = { days = 0b1100000 }, label = { Text("土日") })
                FilterChip(selected = days == 0b1111111, onClick = { days = 0b1111111 }, label = { Text("毎日") })
                FilterChip(selected = days == 0, onClick = { days = 0 }, label = { Text("1回だけ") })
            }

            OutlinedTextField(
                value = label, onValueChange = { label = it },
                label = { Text("名前") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )

            Section("音")
            Column {
                SoundRow("時刻を読み上げ", sound == Alarm.SOUND_TTS, onSelect = { sound = Alarm.SOUND_TTS })
                for (t in Tones.all) {
                    val key = Alarm.SOUND_TONE_PREFIX + t.id
                    SoundRow(
                        t.name, sound == key,
                        onSelect = { sound = key },
                        playing = playing == t.id,
                        onPlay = {
                            if (playing == t.id) stopPreview()
                            else {
                                stopPreview()
                                track = runCatching { Tones.play(t.id, AudioAttributes.USAGE_MEDIA, loop = true) }.getOrNull()
                                playing = t.id
                            }
                        },
                    )
                }
                val ringName = remember(ringtone) {
                    ringtone?.let { soundName(ctx, initial.copy(sound = Alarm.SOUND_RINGTONE, ringtoneUri = it, speakTime = false)) }
                }
                SoundRow(
                    ringName ?: "端末のアラーム音",
                    sound == Alarm.SOUND_RINGTONE,
                    onSelect = { if (ringtone != null) sound = Alarm.SOUND_RINGTONE else openPicker() },
                    trailing = if (ringtone != null) ({ TextButton(onClick = { openPicker() }) { Text("変える") } }) else null,
                )
            }
            if (sound != Alarm.SOUND_TTS) {
                SwitchRow(
                    "時刻の読み上げを挟む", speakTime,
                    help = "アラーム音を 1 回分鳴らしたら時刻を読み上げ、また音を 1 回分…と交互に繰り返します。短い音は 3 秒ほど続けて 1 回分にします。",
                ) { speakTime = it }
            }
            SwitchRow("バイブレーション", vibrate) { vibrate = it }

            HelpLabel(
                "鳴らす場所",
                "PC か両方にすると、家の PC のスピーカーでも鳴らします。" +
                    "PC が使えないとき (電源オフ・ヘッドホン・音量が小さい・ミュート) は、その回だけスマホで鳴らします。",
                style = MaterialTheme.typography.bodyLarge,
            )
            val outs = listOf(Alarm.OUT_PHONE to "スマホ", Alarm.OUT_PC to "PC", Alarm.OUT_BOTH to "両方")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                outs.forEachIndexed { i, (key, name) ->
                    SegmentedButton(
                        selected = output == key,
                        onClick = { output = key },
                        shape = SegmentedButtonDefaults.itemShape(i, outs.size),
                    ) { Text(name) }
                }
            }
            if (output != Alarm.OUT_PHONE) {
                if (!com.gpsalarm.app.pc.PcSpeakerClient.configured(prefs)) {
                    Missing("PC とつないでいません", "つなぐ", onOpenSettings)
                } else if (sound == Alarm.SOUND_RINGTONE) {
                    Missing("端末のアラーム音は PC では鳴らせません (スマホで鳴ります)", "", {})
                }
            }

            Section(
                "止め方",
                help = "停止ボタン: 押せば止まります。\n" +
                    "QR コード: 設定で登録した QR を読むまで止まりません。\n" +
                    "家を出る: 家を出たと判断されるまで止まりません。\n" +
                    "QR と家を出るでは、どうしても止めたいとき用に「緊急停止」(計算問題) が使えます。",
            )
            val methods = listOf(Alarm.STOP_BUTTON, Alarm.STOP_QR, Alarm.STOP_LEAVE)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                methods.forEachIndexed { i, m ->
                    SegmentedButton(
                        selected = stop == m,
                        onClick = { stop = m },
                        shape = SegmentedButtonDefaults.itemShape(i, methods.size),
                        icon = { Icon(stopIcon(m), contentDescription = null, Modifier.size(18.dp)) },
                    ) { Text(stopName(m)) }
                }
            }
            if (stop == Alarm.STOP_QR && prefs.qrCode.isNullOrEmpty()) {
                Missing("QR コードが未登録", "登録する", onOpenSettings)
            }
            if (stop == Alarm.STOP_LEAVE && !homeRegistered) {
                Missing("家が未登録", "登録する", onOpenSettings)
            }

            SwitchRow(
                "家を出たら止める", if (stop == Alarm.STOP_LEAVE) true else leaveOff,
                enabled = stop != Alarm.STOP_LEAVE,
                help = "鳴る時刻にもう家にいなければ鳴りません。鳴っている間や緊急停止・二度寝チェックの途中に家を出たと判断したら、その場で止めます。",
            ) { leaveOff = it }
            if (leaveOff && stop != Alarm.STOP_LEAVE && !homeRegistered) {
                Missing("家が未登録", "登録する", onOpenSettings)
            }

            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { saveAndClose() },
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text("保存する") }
            OutlinedButton(
                onClick = {
                    stopPreview()
                    waitingTest = true
                    AlarmService.startDraft(ctx, current())
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) { Text("保存前に試しに鳴らす") }
            OutlinedButton(
                onClick = {
                    stopPreview()
                    saveAndClose { saved -> AlarmService.start(ctx, saved.id, System.currentTimeMillis(), test = true) }
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) { Text("保存して今すぐ鳴らす") }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (afterTest) {
        AlertDialog(
            onDismissRequest = { afterTest = false },
            title = { Text("試しに鳴らしました") },
            confirmButton = {
                TextButton(onClick = {
                    afterTest = false
                    saveAndClose()
                }) { Text("保存する") }
            },
            dismissButton = { TextButton(onClick = { afterTest = false }) { Text("編集に戻る") } },
        )
    }
}

@Composable
private fun Section(title: String, help: String? = null) {
    HelpLabel(title, help, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
}

private fun diff(ctx: Context, a: Alarm, b: Alarm): List<Pair<String, String>> = buildList {
    fun onOff(v: Boolean) = if (v) "オン" else "オフ"
    if (a.hour != b.hour || a.minute != b.minute) add("時刻" to "${a.timeText()} から ${b.timeText()}")
    if (a.days != b.days) add("曜日" to "${a.daysText()} から ${b.daysText()}")
    if (a.label != b.label) add("名前" to "「${a.label}」から「${b.label}」")
    if (a.sound != b.sound || (b.sound == Alarm.SOUND_RINGTONE && a.ringtoneUri != b.ringtoneUri)) {
        add("音" to "${soundName(ctx, a)} から ${soundName(ctx, b)}")
    }
    if (a.combo() != b.combo()) add("時刻の読み上げを挟む" to "${onOff(a.combo())} から ${onOff(b.combo())}")
    if (a.vibrate != b.vibrate) add("バイブレーション" to "${onOff(a.vibrate)} から ${onOff(b.vibrate)}")
    if (a.stopMethod() != b.stopMethod()) add("止め方" to "${stopName(a.stopMethod())} から ${stopName(b.stopMethod())}")
    fun outName(v: String) = when (v) { Alarm.OUT_PC -> "PC"; Alarm.OUT_BOTH -> "両方"; else -> "スマホ" }
    if (a.output != b.output) add("鳴らす場所" to "${outName(a.output)} から ${outName(b.output)}")
    if (a.gpsAutoDismiss != b.gpsAutoDismiss) add("家を出たら止める" to "${onOff(a.gpsAutoDismiss)} から ${onOff(b.gpsAutoDismiss)}")
}

@Composable
private fun SoundRow(
    name: String,
    selected: Boolean,
    onSelect: () -> Unit,
    playing: Boolean = false,
    onPlay: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).selectable(selected = selected, onClick = onSelect, role = Role.RadioButton),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(name, Modifier.weight(1f).padding(start = 12.dp))
        trailing?.invoke()
        if (onPlay != null) {
            IconButton(onClick = onPlay) {
                Icon(if (playing) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = if (playing) "止める" else "$name を試し聞き")
            }
        }
    }
}

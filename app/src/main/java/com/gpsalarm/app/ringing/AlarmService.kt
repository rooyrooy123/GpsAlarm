package com.gpsalarm.app.ringing

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.media.AudioManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.gpsalarm.app.data.Alarm
import com.gpsalarm.app.data.AlarmRepository
import com.gpsalarm.app.data.AppDatabase
import com.gpsalarm.app.data.Prefs
import com.gpsalarm.app.notification.Notifications
import com.gpsalarm.app.presence.Barometer
import com.gpsalarm.app.presence.HomeJudge
import com.gpsalarm.app.presence.LocationSource
import com.gpsalarm.app.presence.Presence
import com.gpsalarm.app.presence.Verdict
import com.gpsalarm.app.presence.WifiMonitor
import com.gpsalarm.app.presence.WifiState
import com.gpsalarm.app.schedule.AlarmScheduler
import com.gpsalarm.app.schedule.AlarmTime
import com.gpsalarm.app.ui.ringing.RingingActivity
import java.time.LocalTime
import kotlin.math.abs
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class AlarmService : Service(), SensorEventListener {
    companion object {
        private const val HOLD_POLL_MS = 3_000L
        private const val HOLD_FURTHER_DROP_DB = 3
        private const val TAG = "AlarmService"
        const val ACTION_START = "com.gpsalarm.app.START"
        const val ACTION_STOP = "com.gpsalarm.app.STOP"
        private const val NOTIF_A = 1001
        private const val NOTIF_B = 1002

        @Volatile var current: AlarmService? = null
            private set

        fun start(context: Context, id: Long, at: Long, test: Boolean) {
            val i = Intent(context, AlarmService::class.java)
                .setAction(ACTION_START)
                .putExtra(AlarmScheduler.EXTRA_ID, id)
                .putExtra(AlarmScheduler.EXTRA_AT, at)
                .putExtra("test", test)
            ContextCompat.startForegroundService(context, i)
        }

        @Volatile var draft: Alarm? = null

        fun startDraft(context: Context, a: Alarm) {
            draft = a
            val i = Intent(context, AlarmService::class.java)
                .setAction(ACTION_START)
                .putExtra(AlarmScheduler.EXTRA_ID, -1L)
                .putExtra("test", true)
                .putExtra("draft", true)
            ContextCompat.startForegroundService(context, i)
        }

        private val STOPPING = setOf(Phase.QR_WAIT, Phase.TASK, Phase.LEAVING)
    }

    private var pendingId: Long? = null

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var prefs: Prefs
    private lateinit var audio: AudioManager
    private lateinit var power: PowerManager
    private val sound by lazy { AlarmSoundPlayer(this, scope, prefs, ::setOutputNote) }

    private var alarm: Alarm? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var lastInteract = 0L
    private var lastMove = 0L
    private var lastMag = 0f
    private var screenOffSince = 0L
    private var useA = true
    private var tickJob: Job? = null
    private var gpsJob: Job? = null
    private var sensorOn = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> screenOffSince = System.currentTimeMillis()
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    screenOffSince = 0
                    lastMove = System.currentTimeMillis()
                }
            }
        }
    }

    private val state get() = RingingStore.state.value
    private fun setState(s: RingingUiState) { RingingStore.state.value = s }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        current = this
        prefs = Prefs(this)
        audio = getSystemService(AudioManager::class.java)
        power = getSystemService(PowerManager::class.java)
        wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GpsAlarm:ring").apply {
            setReferenceCounted(false)
            acquire(3 * 60 * 60 * 1000L)
        }
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenReceiver, f, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val id = intent.getLongExtra(AlarmScheduler.EXTRA_ID, -1)
                val test = intent.getBooleanExtra("test", false)
                val isDraft = intent.getBooleanExtra("draft", false)
                if (state.phase in STOPPING && !test) {
                    pendingId = id
                    postForeground("止める途中", "次のアラームを待たせています", fullScreen = false)
                    return START_NOT_STICKY
                }
                if (state.phase == Phase.IDLE) setState(RingingUiState(phase = Phase.CHECKING, alarmId = id, needQr = true, test = test))
                postForeground("アラームの準備中", "家にいるか確認しています", fullScreen = false)
                scope.launch {
                    val a = if (isDraft) draft else AppDatabase.get(this@AlarmService).alarmDao().get(id)
                    if (a == null) {
                        if (alarm == null) finish(null)
                        return@launch
                    }
                    begin(a, test)
                }
            }
            ACTION_STOP -> stopByUser()
            else -> if (state.phase == Phase.IDLE) finish(null)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        sound.stop()
        sensorOff()
        stopWifiWatch()
        stopPressure()
        runCatching { unregisterReceiver(screenReceiver) }
        sound.release()
        scope.cancel()
        main.removeCallbacksAndMessages(null)
        wakeLock?.let { if (it.isHeld) it.release() }
        if (current === this) current = null
        if (state.phase != Phase.IDLE) setState(RingingUiState())
        super.onDestroy()
    }

    private fun begin(a: Alarm, test: Boolean) {
        sound.stop()
        alarm = a
        val needQr = a.qrRequired && !prefs.qrCode.isNullOrEmpty()
        val homeRegistered = prefs.homeSet || !prefs.homeSsid.isNullOrEmpty()
        val needLeave = a.untilLeave && homeRegistered
        val canLeave = homeRegistered && (a.untilLeave || a.gpsAutoDismiss)
        gpsEnv = ""; wifiEnv = ""; lastLoc = null; awaySince = 0
        setState(
            RingingUiState(
                phase = Phase.CHECKING, alarmId = a.id, label = a.label,
                needQr = needQr, needLeave = needLeave, canLeave = canLeave, test = test,
            )
        )
        tickJob?.cancel()
        gpsJob?.cancel()
        stopWifiWatch()
        val watchHome = a.gpsAutoDismiss || a.untilLeave
        val useWifi = watchHome && !prefs.homeSsid.isNullOrEmpty()
        val useGps = watchHome && prefs.homeSet
        if (useWifi) startWifiWatch()
        stopPressure()
        if (useWifi) startPressure()
        if (!(useWifi || useGps) || test) {
            startTicker()
            ring(null)
            if (useGps) startGpsWatch(0)
            return
        }
        gpsJob = scope.launch {
            if (useWifi) withTimeoutOrNull(3_000) { while (wifiState == null) delay(100) }
            val loc = if (useGps) LocationSource.current(this@AlarmService, 8_000, maxAgeMs = 60_000) else null
            lastLoc = loc
            updateGpsEnv(loc)
            if (state.phase != Phase.CHECKING) return@launch
            if (lastPressure == null) lastPressure = Barometer.read(this@AlarmService)
            var wv = wifiVerdictNow()
            val gv = Presence.gpsVerdict(prefs, loc)
            val lost = prefs.wifiLostMeansAway
            if (Presence.judge(wv, gv, baroNow(), lost) == HomeJudge.AWAY && wv == Verdict.BAD) {
                delay(4_000)
                wv = wifiVerdictNow()
            }
            if (state.phase != Phase.CHECKING) return@launch
            val bv = baroNow()
            if (Presence.judge(wv, gv, bv, lost) == HomeJudge.AWAY) {
                leftHome("鳴る前の確認: ${Presence.reason(wv, gv, bv, lost)}。鳴らさずに解除しました。")
                return@launch
            }
            if (useWifi && holdWhileWifiFades()) return@launch
            startTicker()
            ring(null)
            if (useGps) startGpsWatch(20_000)
        }
    }

    private fun homeRssi(): Int? {
        val s = wifiState ?: return null
        if (!s.connected || s.ssid == null || s.ssid != prefs.homeSsid) return null
        return WifiMonitor.rssi(this)
    }

    /**
     * If home Wi-Fi has been fading since a few minutes ago, the user may be walking out,
     * so hold off ringing. Each further drop extends the hold, up to holdMaxSec.
     * Returns true when the alarm ended during the hold.
     */
    private suspend fun holdWhileWifiFades(): Boolean {
        val maxMs = prefs.holdMaxSec * 1000L
        val baseline = prefs.recentRssi ?: return false
        var ref = homeRssi() ?: return false
        if (maxMs <= 0 || baseline - ref < prefs.holdDropDb) return false
        val stepMs = prefs.holdStepSec * 1000L
        val start = System.currentTimeMillis()
        var until = start + stepMs
        var badReads = 0
        postForeground("アラームの準備中", "家を出ている途中かもしれないので様子を見ています ($baseline → $ref dBm)", fullScreen = false)
        while (System.currentTimeMillis() < until) {
            delay(HOLD_POLL_MS)
            if (state.phase != Phase.CHECKING) return true
            val wv = wifiVerdictNow()
            val gv = Presence.gpsVerdict(prefs, lastLoc)
            val bv = baroNow()
            val lost = prefs.wifiLostMeansAway
            val away = wv == Verdict.BAD || Presence.judge(wv, gv, bv, lost) == HomeJudge.AWAY
            badReads = if (away) badReads + 1 else 0
            if (badReads >= 2) {
                leftHome("鳴る直前に家の Wi-Fi が弱まり続け、${Presence.reason(wv, gv, bv, lost)}ため、鳴らさずに解除しました。")
                return true
            }
            val r = homeRssi() ?: continue
            if (ref - r >= HOLD_FURTHER_DROP_DB) {
                ref = r
                until = minOf(System.currentTimeMillis() + stepMs, start + maxMs)
                postForeground("アラームの準備中", "Wi-Fi がさらに弱まったので様子見を延ばしました ($r dBm)", fullScreen = false)
            }
        }
        return false
    }

    private var lastLoc: Location? = null
    private var awaySince = 0L

    private fun wifiVerdictNow(): Verdict {
        val s = wifiState
        val rssi = if (s?.connected == true) WifiMonitor.rssi(this) else null
        if (!prefs.homeSsid.isNullOrEmpty()) wifiEnv = Presence.wifi(this, prefs, s, rssi)
        val v = Presence.wifiVerdict(this, prefs, s, rssi)
        if (v == Verdict.GOOD && prefs.baroEnabled) Barometer.recordHome(prefs, lastPressure)
        return v
    }

    private var lastPressure: Float? = null
    private val pressureListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) { lastPressure = e.values[0] }
        override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
    }

    private fun startPressure() {
        if (!prefs.baroEnabled) return
        val sm = getSystemService(SensorManager::class.java) ?: return
        val s = sm.getDefaultSensor(Sensor.TYPE_PRESSURE) ?: return
        sm.registerListener(pressureListener, s, SensorManager.SENSOR_DELAY_NORMAL)
    }

    private fun stopPressure() {
        getSystemService(SensorManager::class.java)?.unregisterListener(pressureListener)
        lastPressure = null
    }

    private fun baroNow(): Verdict = Presence.baroVerdict(prefs, lastPressure)

    private var gpsEnv = ""
    private var wifiEnv = ""

    private fun updateGpsEnv(loc: Location?) {
        gpsEnv = Presence.gps(prefs, loc)
        pushEnv()
    }

    private fun pushEnv() {
        val env = listOf(wifiEnv, gpsEnv).filter { it.isNotEmpty() }.joinToString("\n")
        if (state.phase != Phase.IDLE && state.env != env) setState(state.copy(env = env))
    }

    private var wifiUnwatch: (() -> Unit)? = null
    private var wifiState: WifiState? = null

    private fun startWifiWatch() {
        wifiUnwatch = WifiMonitor.watch(this) { s -> wifiState = s }
    }

    private fun stopWifiWatch() {
        wifiUnwatch?.invoke()
        wifiUnwatch = null
        wifiState = null
    }

    private fun checkAway(now: Long) {
        val a = alarm ?: return
        if (!a.gpsAutoDismiss && !a.untilLeave) return
        val wv = wifiVerdictNow()
        pushEnv()
        val gv = Presence.gpsVerdict(prefs, lastLoc)
        val immediate = state.phase == Phase.WATCH || state.phase == Phase.TASK || state.phase == Phase.LEAVING
        if (immediate && (wv == Verdict.BAD || gv == Verdict.BAD)) {
            val why = if (wv == Verdict.BAD) "家の Wi-Fi が切れた・弱くなった" else "GPS で家の外になった"
            val where = when (state.phase) {
                Phase.TASK -> "計算問題の途中"
                Phase.LEAVING -> "家を出る途中"
                else -> "二度寝チェック中"
            }
            leftHome("${where}に${why}ため、家を出たと判断して終了しました。")
            return
        }
        val bv = baroNow()
        val lost = prefs.wifiLostMeansAway
        if (Presence.judge(wv, gv, bv, lost) != HomeJudge.AWAY) { awaySince = 0; return }
        if (awaySince == 0L) awaySince = now
        val need = if (wv == Verdict.BAD) prefs.wifiSustainSec * 1000L else 0L
        if (now - awaySince >= need) leftHome("${Presence.reason(wv, gv, bv, lost)}と判断しました。")
    }

    private fun leftHome(detail: String) {
        if (state.phase == Phase.IDLE) return
        val id = alarm?.id ?: -1
        finish("家を出たと判断したので、アラームを終了しました")
        Notifications.showInfo(this, id, "アラームを自動で終了しました", detail)
    }

    private fun ring(reason: String?) {
        val waiting = pendingId
        if (waiting != null && state.phase in STOPPING) {
            pendingId = null
            sound.stop()
            scope.launch {
                val next = AppDatabase.get(this@AlarmService).alarmDao().get(waiting)
                if (next != null) begin(next, test = false) else ring(reason)
            }
            return
        }
        sensorOff()
        setState(
            state.copy(
                phase = Phase.RINGING, problems = emptyList(), solved = 0, dayOffTask = false, deadline = 0,
                message = reason ?: ""
            )
        )
        sound.start(alarm)
        val a = alarm
        val title = "${LocalTime.now().let { "%d:%02d".format(it.hour, it.minute) }} のアラーム"
        val text = when {
            reason != null -> reason
            state.needLeave -> "家を出ると止まります"
            state.needQr -> "登録した QR コードを読み取ると止まります"
            else -> a?.label?.ifBlank { null } ?: "起きる時間です"
        }
        postForeground(title, text, fullScreen = true)
        runCatching {
            startActivity(Intent(this, RingingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun finish(message: String?) {
        sound.stop()
        sensorOff()
        tickJob?.cancel()
        gpsJob?.cancel()
        stopWifiWatch()
        stopPressure()
        alarm?.let { Notifications.cancelBefore(this, it.id) }
        pendingId?.let { Notifications.cancelBefore(this, it) }
        pendingId = null
        setState(RingingUiState())
        if (message != null) Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startTicker() {
        tickJob?.cancel()
        tickJob = scope.launch {
            while (isActive) {
                delay(1000)
                tick()
            }
        }
    }

    private fun tick() {
        val now = System.currentTimeMillis()
        if (state.phase != Phase.IDLE && state.phase != Phase.CHECKING) checkAway(now)
        if (state.phase == Phase.IDLE) return
        val s = state
        when (s.phase) {
            Phase.QR_WAIT -> if (now >= s.deadline) ring("時間内に QR コードを読み取れなかったので再び鳴らします")
            Phase.LEAVING -> leavingTick(now, s)
            Phase.TASK -> {
                if (now - lastInteract > prefs.taskIdleSec * 1000L) {
                    ring("操作が止まったので再び鳴らします")
                } else if (!power.isInteractive) {
                    if (screenOffSince == 0L) screenOffSince = now
                    if (now - screenOffSince > 3000) ring("画面が消えたので再び鳴らします")
                }
            }
            Phase.WATCH -> {
                if (now >= s.watchUntil) {
                    finish("二度寝チェックを終了しました。おはようございます")
                } else if (power.isInteractive) {
                    lastMove = now
                } else if (now - lastMove > s.stillSec * 1000L) {
                    ring("二度寝したと判断しました (画面が消えて端末が動いていません)")
                }
            }
            else -> Unit
        }
    }

    private fun startGpsWatch(initialDelayMs: Long) {
        gpsJob = scope.launch {
            delay(initialDelayMs)
            while (isActive && state.phase != Phase.IDLE) {
                val loc = LocationSource.current(this@AlarmService, 15_000, maxAgeMs = 30_000)
                if (loc != null) lastLoc = loc
                updateGpsEnv(lastLoc)
                delay(if (state.phase == Phase.WATCH) 60_000 else 20_000)
            }
        }
    }

    fun stopByUser() {
        if (state.phase == Phase.IDLE) { finish(null); return }
        if ((state.needQr || state.needLeave) && state.phase != Phase.WATCH) return
        finish("停止しました")
    }

    fun onLeftScreen() {
        when (state.phase) {
            Phase.TASK, Phase.QR_WAIT -> ring("鳴動画面から離れたので再び鳴らします")
            Phase.RINGING -> runCatching {
                startActivity(Intent(this, RingingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            else -> Unit
        }
    }

    fun openQr() {
        val s = state
        if (s.phase == Phase.IDLE || s.phase == Phase.QR_WAIT) return
        sound.stop()
        sensorOff()
        setState(
            s.copy(
                phase = Phase.QR_WAIT,
                deadline = System.currentTimeMillis() + prefs.qrTimeoutSec * 1000L,
                problems = emptyList(), solved = 0, message = ""
            )
        )
        postForeground("QR コード読み取り中", "時間内に読み取らないと再び鳴ります", fullScreen = false)
    }

    fun onQrScanned(text: String?): Boolean {
        if (state.phase == Phase.IDLE) return true
        val reg = prefs.qrCode
        if (text != null && !reg.isNullOrEmpty() && text == reg) {
            finish("QR コードで停止しました")
            return true
        }
        return false
    }

    fun startEmergency() {
        val s = state
        if (s.phase == Phase.IDLE || s.phase == Phase.TASK || s.phase == Phase.WATCH) return
        startTask(RingingStore.makeProblems(if (s.needLeave) prefs.taskCountLeave else prefs.taskCount), dayOff = false)
        postForeground("緊急停止のタスク中", "手を止めると再び鳴ります", fullScreen = false)
    }

    fun startDayOffTask() {
        val s = state
        if (s.phase == Phase.IDLE || s.phase == Phase.TASK || s.phase == Phase.CHECKING) return
        startTask(RingingStore.makeProblems(prefs.taskCountDayOff, hard = true), dayOff = true)
        postForeground("今日を休みにする途中", "手を止めると再び鳴ります", fullScreen = false)
    }

    private fun startTask(problems: List<Problem>, dayOff: Boolean) {
        sound.stop()
        sensorOff()
        val now = System.currentTimeMillis()
        lastInteract = now
        screenOffSince = 0
        setState(
            state.copy(
                phase = Phase.TASK,
                problems = problems,
                solved = 0,
                dayOffTask = dayOff,
                deadline = now + prefs.taskIdleSec * 1000L,
                message = ""
            )
        )
    }

    fun taskPing() {
        if (state.phase != Phase.TASK) return
        lastInteract = System.currentTimeMillis()
        setState(state.copy(deadline = lastInteract + prefs.taskIdleSec * 1000L))
    }

    fun backToRinging() {
        if (state.phase == Phase.TASK || state.phase == Phase.LEAVING) ring(null)
    }

    fun endTest() {
        if (state.test) finish("テストを終了しました")
    }

    private var leaveStart = 0L
    private var leaveBase: Int? = null

    fun startLeaving() {
        val s = state
        if (!s.canLeave || s.phase != Phase.RINGING) return
        sound.stop()
        val now = System.currentTimeMillis()
        leaveStart = now
        leaveBase = wifiState?.takeIf { it.connected }?.let { WifiMonitor.rssi(this) }
        setState(s.copy(phase = Phase.LEAVING, deadline = now + prefs.leaveGraceSec * 1000L, message = ""))
        postForeground("家を出るのを待っています", "家を出ないと再び鳴ります", fullScreen = false)
    }

    private fun leavingTick(now: Long, s: RingingUiState) {
        if (now >= s.deadline) {
            ring("家を出ていないので再び鳴らします")
            return
        }
        val ws = wifiState ?: return
        if (!ws.connected || ws.ssid != prefs.homeSsid) return
        val r = WifiMonitor.rssi(this) ?: return
        val base = leaveBase
        if (base == null || r > base) { leaveBase = r; return }
        if (base - r >= prefs.leaveDropDb) {
            val cap = leaveStart + prefs.leaveMaxSec * 1000L
            val newDeadline = minOf(s.deadline + prefs.leaveExtendSec * 1000L, cap)
            leaveBase = r
            if (newDeadline > s.deadline) {
                setState(s.copy(deadline = newDeadline, message = "Wi-Fi が弱まったので待ち時間を延ばしました ($r dBm)"))
            }
        }
    }

    fun answer(value: Int): Boolean {
        val s = state
        if (s.phase != Phase.TASK) return false
        taskPing()
        val p = s.problems.getOrNull(s.solved) ?: return false
        if (value != p.answer) {
            val list = s.problems.toMutableList()
            list[s.solved] = RingingStore.makeProblem(hard = s.dayOffTask)
            setState(state.copy(problems = list, message = "ちがいます。別の問題に変えました"))
            return false
        }
        val solved = s.solved + 1
        if (solved >= s.problems.size) {
            if (s.dayOffTask) finishAsDayOff() else startWatch()
        } else {
            setState(state.copy(solved = solved, message = ""))
        }
        return true
    }

    private fun finishAsDayOff() {
        if (state.test) {
            finish("テストなので、今日は休みにしていません")
            return
        }
        AlarmRepository.dayOffNow(this, includeLocked = true)
        finish("今日は休みにしました")
    }

    private fun startWatch() {
        val min = prefs.watchMin
        if (prefs.dayOffToday()) {
            finish("今日は休みのため、二度寝チェックはしません")
            return
        }
        if (min <= 0) {
            finish("緊急停止しました")
            return
        }
        pendingId?.let { Notifications.cancelBefore(this, it) }
        pendingId = null
        val now = System.currentTimeMillis()
        lastMove = now
        screenOffSince = if (power.isInteractive) 0 else now
        setState(
            state.copy(
                phase = Phase.WATCH, watchUntil = now + min * 60_000L, stillSec = prefs.stillSec,
                problems = emptyList(), solved = 0, message = ""
            )
        )
        sensorOn()
        val until = AlarmTime.formatHm(now + min * 60_000L)
        postForeground(
            "二度寝チェック中 ($until まで)",
            "画面が消えたまま端末が ${prefs.stillSec / 60} 分動かないと再び鳴ります",
            fullScreen = false
        )
    }

    private fun postForeground(title: String, text: String, fullScreen: Boolean) {
        val stop = if ((!state.needQr && !state.needLeave) || state.phase == Phase.WATCH) {
            PendingIntent.getService(
                this, 2, Intent(this, AlarmService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else null
        val n = Notifications.ringing(this, title, text, fullScreen, stop)
        val old = if (useA) NOTIF_A else NOTIF_B
        if (fullScreen) useA = !useA
        val id = if (useA) NOTIF_A else NOTIF_B
        try {
            startForeground(id, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } catch (e: Exception) {
            Log.e(TAG, "startForeground 失敗", e)
        }
        if (old != id) getSystemService(NotificationManager::class.java).cancel(old)
    }

    private fun setOutputNote(note: String) {
        if (state.phase != Phase.IDLE && state.outputNote != note) setState(state.copy(outputNote = note))
    }

    private fun sensorOn() {
        if (sensorOn) return
        val sm = getSystemService(SensorManager::class.java) ?: return
        val acc = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        sensorOn = sm.registerListener(this, acc, SensorManager.SENSOR_DELAY_NORMAL)
    }

    private fun sensorOff() {
        if (!sensorOn) return
        getSystemService(SensorManager::class.java)?.unregisterListener(this)
        sensorOn = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        val (x, y, z) = Triple(event.values[0], event.values[1], event.values[2])
        val mag = sqrt(x * x + y * y + z * z)
        if (lastMag != 0f && abs(mag - lastMag) > 0.6f) lastMove = System.currentTimeMillis()
        lastMag = mag
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}

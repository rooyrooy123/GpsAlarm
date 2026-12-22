package com.gpsalarm.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.gpsalarm.app.data.AlarmRepository
import com.gpsalarm.app.data.AppDatabase
import com.gpsalarm.app.data.Prefs
import com.gpsalarm.app.data.ReservedDays
import com.gpsalarm.app.notification.Notifications
import com.gpsalarm.app.pc.PcReadiness
import com.gpsalarm.app.pc.PcSpeakerClient
import com.gpsalarm.app.presence.Barometer
import com.gpsalarm.app.presence.HomeJudge
import com.gpsalarm.app.presence.LocationSource
import com.gpsalarm.app.presence.Presence
import com.gpsalarm.app.presence.Verdict
import com.gpsalarm.app.presence.WifiMonitor
import com.gpsalarm.app.presence.WifiState
import com.gpsalarm.app.ringing.AlarmService
import com.gpsalarm.app.schedule.AlarmScheduler
import com.gpsalarm.app.schedule.AlarmTime
import com.gpsalarm.app.schedule.SkipLock

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getLongExtra(AlarmScheduler.EXTRA_ID, -1)
        val at = intent.getLongExtra(AlarmScheduler.EXTRA_AT, 0)
        val kind = intent.getStringExtra(AlarmScheduler.EXTRA_KIND) ?: return
        if (kind == AlarmScheduler.KIND_PCCHECK) {
            launchAsync {
                PcReadiness.pcCheck(context)
                AlarmScheduler.schedulePcCheck(context)
            }
            return
        }
        if (kind == AlarmScheduler.KIND_RESERVED) {
            launchAsync {
                val tomorrow = AlarmTime.today().plusDays(1)
                val run = ReservedDays.runs(ReservedDays.current).firstOrNull { tomorrow in it }
                if (run != null) {
                    val alarms = AppDatabase.get(context).alarmDao().getAll()
                    val count = generateSequence(run.start) { it.plusDays(1) }.takeWhile { it <= run.endInclusive }
                        .sumOf { ReservedDays.alarmsOn(alarms, it).size }
                    if (count > 0) Notifications.showReservedNotice(context, run, count)
                }
                AlarmScheduler.scheduleReservedNotice(context)
            }
            return
        }
        if (id < 0) return

        if (kind == AlarmScheduler.KIND_FIRE) {
            AlarmService.start(context, id, at, test = false)
            Notifications.cancelBefore(context, id)
            launchAsync { AlarmRepository.afterFired(context, id) }
            return
        }

        launchAsync {
            val alarm = AppDatabase.get(context).alarmDao().get(id) ?: return@launchAsync
            if (AlarmTime.nextTrigger(alarm) != at) return@launchAsync
            if (kind == AlarmScheduler.KIND_GPS) {
                gpsPreCheck(context, id, at)
                return@launchAsync
            }
            if (kind == AlarmScheduler.KIND_SAMPLE) {
                val prefs = Prefs(context)
                val s = WifiMonitor.currentState(context)
                recordHomeRssi(prefs, s, if (s?.connected == true) WifiMonitor.rssi(context) else null)
                return@launchAsync
            }
            if (kind == AlarmScheduler.KIND_LOCK) {
                if (Notifications.isPreShown(context, id)) {
                    Notifications.showPre(context, id, at, alarm.label, soon = false, lockAt = lockAt(context, at), silent = true)
                }
                return@launchAsync
            }
            val watchHome = alarm.gpsAutoDismiss || alarm.untilLeave
            if (watchHome && judgeNow(context, 10_000).first == HomeJudge.AWAY) return@launchAsync
            if (kind == AlarmScheduler.KIND_PRE1 && PcReadiness.usesPc(alarm)) {
                val c = PcSpeakerClient.check(context, Prefs(context))
                if (!c.ok) Notifications.showPcWarning(context, listOf(at), c.reason)
            }
            when (kind) {
                AlarmScheduler.KIND_PRE1 -> Notifications.showPre(context, id, at, alarm.label, soon = false, lockAt = lockAt(context, at))
                AlarmScheduler.KIND_PRE2 -> Notifications.showPre(context, id, at, alarm.label, soon = true, lockAt = lockAt(context, at))
                AlarmScheduler.KIND_BUBBLE -> Notifications.showBubble(context, id, at, alarm.label, SkipLock.isLocked(context, at))
            }
        }
    }

    private fun recordHomeRssi(prefs: Prefs, s: WifiState?, rssi: Int?) {
        if (rssi != null && s?.connected == true && s.ssid != null && s.ssid == prefs.homeSsid) prefs.recentRssi = rssi
    }

    private fun lockAt(context: Context, at: Long): Long = at - Prefs(context).skipLockMin * 60_000L

    private suspend fun judgeNow(context: Context, gpsTimeoutMs: Long): Pair<HomeJudge, String> {
        val prefs = Prefs(context)
        if (!prefs.homeSet && prefs.homeSsid.isNullOrEmpty()) return HomeJudge.UNKNOWN to ""
        val s = if (!prefs.homeSsid.isNullOrEmpty()) WifiMonitor.currentState(context) else null
        val rssi = if (s?.connected == true) WifiMonitor.rssi(context) else null
        recordHomeRssi(prefs, s, rssi)
        val loc = if (prefs.homeSet) LocationSource.current(context, gpsTimeoutMs, maxAgeMs = 60_000) else null
        val wv = Presence.wifiVerdict(context, prefs, s, rssi)
        val gv = Presence.gpsVerdict(prefs, loc)
        val pressure = if (prefs.baroEnabled) Barometer.read(context) else null
        if (wv == Verdict.GOOD) Barometer.recordHome(prefs, pressure)
        val bv = Presence.baroVerdict(prefs, pressure)
        val lost = prefs.wifiLostMeansAway
        return Presence.judge(wv, gv, bv, lost) to Presence.reason(wv, gv, bv, lost)
    }

    private suspend fun gpsPreCheck(context: Context, id: Long, at: Long) {
        val (j, why) = judgeNow(context, 20_000)
        if (j != HomeJudge.AWAY) return
        AlarmRepository.skipOccurrence(context, id, at)
        Notifications.showInfo(
            context, id, "${AlarmTime.formatHm(at)} のアラームを自動解除",
            "${why}ため、起きていると判断して今回の分を解除しました。"
        )
    }
}

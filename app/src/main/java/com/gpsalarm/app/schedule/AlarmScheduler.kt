package com.gpsalarm.app.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.util.Log
import com.gpsalarm.app.data.Alarm
import com.gpsalarm.app.data.AppDatabase
import com.gpsalarm.app.data.Prefs
import com.gpsalarm.app.data.ReservedDays
import com.gpsalarm.app.receiver.AlarmReceiver
import com.gpsalarm.app.receiver.NetworkChangeReceiver
import com.gpsalarm.app.ui.MainActivity
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object AlarmScheduler {
    private const val TAG = "AlarmScheduler"

    const val KIND_FIRE = "fire"
    const val KIND_PRE1 = "pre1"
    const val KIND_PRE2 = "pre2"
    const val KIND_GPS = "gps"
    const val KIND_BUBBLE = "bubble"
    const val KIND_LOCK = "lock"
    const val KIND_SAMPLE = "sample"
    private val KINDS = listOf(KIND_FIRE, KIND_PRE1, KIND_PRE2, KIND_GPS, KIND_BUBBLE, KIND_LOCK, KIND_SAMPLE)

    private const val SAMPLE_BEFORE_MS = 150_000L

    const val EXTRA_ID = "alarmId"
    const val EXTRA_AT = "triggerAt"
    const val EXTRA_KIND = "kind"

    fun canExact(context: Context): Boolean =
        context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun intent(context: Context, kind: String, id: Long): Intent =
        Intent(context, AlarmReceiver::class.java)
            .setAction("com.gpsalarm.app.$kind")
            .setData(Uri.parse("gpsalarm://$kind/$id"))

    private fun pending(context: Context, kind: String, id: Long, at: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context, 0,
            intent(context, kind, id).putExtra(EXTRA_ID, id).putExtra(EXTRA_AT, at).putExtra(EXTRA_KIND, kind),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    fun cancel(context: Context, id: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        for (k in KINDS) {
            val pi = PendingIntent.getBroadcast(
                context, 0, intent(context, k, id),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            ) ?: continue
            am.cancel(pi)
            pi.cancel()
        }
    }

    fun schedule(context: Context, alarm: Alarm) {
        cancel(context, alarm.id)
        val at = AlarmTime.nextTrigger(alarm) ?: return
        val am = context.getSystemService(AlarmManager::class.java)
        val prefs = Prefs(context)
        val now = System.currentTimeMillis()

        val show = PendingIntent.getActivity(
            context, alarm.id.toInt(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pending(context, KIND_FIRE, alarm.id, at))
        } catch (e: SecurityException) {
            Log.w(TAG, "setAlarmClock 不可: ${e.message}")
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context, KIND_FIRE, alarm.id, at))
        }

        fun exact(kind: String, whenMs: Long) {
            if (whenMs <= now) return
            val pi = pending(context, kind, alarm.id, at)
            if (canExact(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
            }
        }

        if (prefs.pre1Min > 0) exact(KIND_PRE1, at - prefs.pre1Min * 60_000L)
        if (prefs.pre2Min > 0 && prefs.pre2Min != prefs.pre1Min) exact(KIND_PRE2, at - prefs.pre2Min * 60_000L)
        if (prefs.pre1Min > prefs.skipLockMin && prefs.skipLockMin > 0) exact(KIND_LOCK, at - prefs.skipLockMin * 60_000L)
        if (prefs.bubbleEnabled && prefs.bubbleLeadSec > 0) exact(KIND_BUBBLE, at - prefs.bubbleLeadSec * 1000L)
        if ((alarm.gpsAutoDismiss || alarm.untilLeave) && (prefs.homeSet || !prefs.homeSsid.isNullOrEmpty()) && prefs.gpsBeforeMin > 0) {
            exact(KIND_GPS, at - prefs.gpsBeforeMin * 60_000L)
        }
        if ((alarm.gpsAutoDismiss || alarm.untilLeave) && !prefs.homeSsid.isNullOrEmpty() && prefs.holdMaxSec > 0) {
            exact(KIND_SAMPLE, at - SAMPLE_BEFORE_MS)
        }
    }

    private val rescheduling = Mutex()

    /** Runs to the end even if the calling screen closes, so no alarm keeps a stale schedule. */
    suspend fun rescheduleAll(context: Context) = withContext(NonCancellable) {
        rescheduling.withLock {
            val dao = AppDatabase.get(context).alarmDao()
            dao.purgeUsedOnce()
            ReservedDays.prune(context)
            for (a in dao.getAll()) {
                val pruned = AlarmTime.pruneSkips(a)
                if (pruned != a) dao.upsert(pruned)
                schedule(context, pruned)
            }
            schedulePcCheck(context)
            scheduleReservedNotice(context)
        }
    }

    const val KIND_RESERVED = "reserved"
    private const val RESERVED_NOTICE_HOUR = 20

    private fun reservedNoticeIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0,
        Intent(context, AlarmReceiver::class.java)
            .setAction("com.gpsalarm.app.$KIND_RESERVED")
            .setData(Uri.parse("gpsalarm://$KIND_RESERVED"))
            .putExtra(EXTRA_ID, 0L)
            .putExtra(EXTRA_KIND, KIND_RESERVED),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** Evening before the first day of each run of reserved days. */
    fun nextReservedNotice(nowMs: Long = System.currentTimeMillis()): Pair<Long, ClosedRange<LocalDate>>? {
        val zone = ZoneId.systemDefault()
        for (run in ReservedDays.runs(ReservedDays.current)) {
            val at = run.start.minusDays(1).atTime(RESERVED_NOTICE_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
            if (at > nowMs) return at to run
        }
        return null
    }

    fun scheduleReservedNotice(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = reservedNoticeIntent(context)
        am.cancel(pi)
        val (at, _) = nextReservedNotice() ?: return
        if (canExact(context)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    const val KIND_PCCHECK = "pccheck"

    private fun pcCheckIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0,
        Intent(context, AlarmReceiver::class.java)
            .setAction("com.gpsalarm.app.$KIND_PCCHECK")
            .setData(Uri.parse("gpsalarm://$KIND_PCCHECK"))
            .putExtra(EXTRA_ID, 0L)
            .putExtra(EXTRA_KIND, KIND_PCCHECK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun schedulePcCheck(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = pcCheckIntent(context)
        am.cancel(pi)
        val prefs = Prefs(context)
        registerPcWifiWatch(context, prefs.pcCheckEnabled)
        if (!prefs.pcCheckEnabled) return
        val zone = ZoneId.systemDefault()
        val t = LocalDate.now(zone).plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        if (canExact(context)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi)
    }

    private fun registerPcWifiWatch(context: Context, on: Boolean) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val pi = PendingIntent.getBroadcast(
            context, 1,
            Intent(context, NetworkChangeReceiver::class.java).setAction("com.gpsalarm.app.NET"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        runCatching { cm.unregisterNetworkCallback(pi) }
        if (!on) return
        val req = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        runCatching { cm.registerNetworkCallback(req, pi) }
    }
}

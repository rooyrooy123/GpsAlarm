package com.gpsalarm.app.notification

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.gpsalarm.app.R
import com.gpsalarm.app.receiver.ActionReceiver
import com.gpsalarm.app.schedule.AlarmScheduler
import com.gpsalarm.app.schedule.AlarmTime
import com.gpsalarm.app.ui.MainActivity
import com.gpsalarm.app.ui.ringing.RingingActivity

object Notifications {
    const val CH_RING = "ring"
    const val CH_PRE = "pre"
    const val CH_INFO = "info"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_RING, "鳴動中", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "アラームが鳴っているときの画面表示"
                setSound(null, null)
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setBypassDnd(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_PRE, "鳴る前のお知らせ", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "少し前と直前の通知。ここから解除できます"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_INFO, "自動解除・見張り", NotificationManager.IMPORTANCE_LOW).apply {
                description = "GPS による自動解除や二度寝チェックのお知らせ"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_BUBBLE, "鳴る直前のバブル", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "画面の上に浮かぶ解除ボタン"
                setAllowBubbles(true)
            }
        )
    }

    const val CH_BUBBLE = "bubble"
    private const val BUBBLE_SHORTCUT = "alarm_bubble"

    private fun nm(c: Context) = c.getSystemService(NotificationManager::class.java)

    fun preId(alarmId: Long) = (alarmId * 10 + 1).toInt()
    private fun infoId(alarmId: Long) = (alarmId * 10 + 2).toInt()
    fun bubbleId(alarmId: Long) = (alarmId * 10 + 3).toInt()

    fun cancelPre(context: Context, alarmId: Long) = cancelBefore(context, alarmId)

    fun cancelBefore(context: Context, alarmId: Long) {
        nm(context).cancel(preId(alarmId))
        nm(context).cancel(bubbleId(alarmId))
    }

    fun bubblesAllowed(context: Context): Boolean =
        nm(context).bubblePreference != NotificationManager.BUBBLE_PREFERENCE_NONE

    fun bubbleSettings(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)

    fun showBubble(context: Context, alarmId: Long, at: Long, label: String) {
        val person = Person.Builder()
            .setName("アラーム")
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setImportant(true)
            .build()
        val shortcut = ShortcutInfoCompat.Builder(context, BUBBLE_SHORTCUT)
            .setShortLabel("アラーム")
            .setLongLived(true)
            .setPerson(person)
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_VIEW))
            .build()
        runCatching { ShortcutManagerCompat.pushDynamicShortcut(context, shortcut) }

        val bubbleIntent = PendingIntent.getActivity(
            context, bubbleId(alarmId),
            Intent(context, com.gpsalarm.app.ui.bubble.BubbleActivity::class.java)
                .setData(Uri.parse("gpsalarm://bubble/$alarmId/$at"))
                .putExtra(AlarmScheduler.EXTRA_ID, alarmId)
                .putExtra(AlarmScheduler.EXTRA_AT, at),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        val text = "${AlarmTime.formatHm(at)} に鳴ります" + if (label.isNotBlank()) " ・ $label" else ""
        val bubble = NotificationCompat.BubbleMetadata.Builder(
            bubbleIntent,
            IconCompat.createWithResource(context, R.mipmap.ic_launcher),
        ).setDesiredHeight(260).setAutoExpandBubble(false).setSuppressNotification(true).build()

        val n = NotificationCompat.Builder(context, CH_BUBBLE)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle("まもなくアラーム")
            .setContentText(text)
            .setShortcutId(BUBBLE_SHORTCUT)
            .addPerson(person)
            .setStyle(
                NotificationCompat.MessagingStyle(person)
                    .addMessage(text, System.currentTimeMillis(), person)
            )
            .setBubbleMetadata(bubble)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .addAction(0, "解除", skipIntent(context, alarmId, at))
            .setTimeoutAfter((at - System.currentTimeMillis() + 30_000).coerceAtLeast(1_000))
            .build()
        nm(context).notify(bubbleId(alarmId), n)
    }

    private fun skipIntent(context: Context, alarmId: Long, at: Long): PendingIntent = PendingIntent.getBroadcast(
        context, 0,
        Intent(context, ActionReceiver::class.java)
            .setAction(ActionReceiver.ACTION_SKIP)
            .setData(Uri.parse("gpsalarm://skip/$alarmId/$at"))
            .putExtra(AlarmScheduler.EXTRA_ID, alarmId)
            .putExtra(AlarmScheduler.EXTRA_AT, at),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun showPre(context: Context, alarmId: Long, at: Long, label: String, soon: Boolean) {
        val title = if (soon) "まもなく ${AlarmTime.formatHm(at)} のアラーム" else "${AlarmTime.formatHm(at)} にアラーム"
        val b = Notification.Builder(context, CH_PRE)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(title)
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setTimeoutAfter((at - System.currentTimeMillis() + 30_000).coerceAtLeast(1_000))
            .addAction(Notification.Action.Builder(null, "解除", skipIntent(context, alarmId, at)).build())
        if (label.isNotBlank()) b.setContentText(label)
        val n = b.build()
        nm(context).notify(preId(alarmId), n)
    }

    fun showPcWarning(context: Context, times: List<Long>, reason: String) {
        val list = times.joinToString("、") { AlarmTime.format(it) }
        val text = "$reason。このままだとスマホだけで鳴ります。PC の電源と受け口を確かめてください。"
        val n = Notification.Builder(context, CH_PRE)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle("$list のアラームを PC で鳴らせません")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .setTimeoutAfter((times.max() - System.currentTimeMillis() + 60_000).coerceAtLeast(60_000))
            .build()
        nm(context).notify(PC_WARN_ID, n)
    }

    private const val PC_WARN_ID = 900_001

    fun showInfo(context: Context, alarmId: Long, title: String, text: String) {
        val n = Notification.Builder(context, CH_INFO)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build()
        nm(context).notify(infoId(alarmId), n)
    }

    fun ringing(context: Context, title: String, text: String, fullScreen: Boolean, stopAction: PendingIntent?): Notification {
        val open = PendingIntent.getActivity(
            context, 1,
            Intent(context, RingingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = Notification.Builder(context, if (fullScreen) CH_RING else CH_INFO)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        if (fullScreen) b.setFullScreenIntent(open, true)
        if (stopAction != null) b.addAction(Notification.Action.Builder(null, "停止", stopAction).build())
        return b.build()
    }
}

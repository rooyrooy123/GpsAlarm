package com.gpsalarm.app.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.gpsalarm.app.presence.LocationSource
import com.gpsalarm.app.schedule.AlarmScheduler

object Permissions {
    fun notifications(c: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun exactAlarm(c: Context): Boolean = AlarmScheduler.canExact(c)

    fun fullScreen(c: Context): Boolean =
        Build.VERSION.SDK_INT < 34 || c.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    fun camera(c: Context): Boolean =
        c.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    fun location(c: Context): Boolean = LocationSource.hasForeground(c)
    fun backgroundLocation(c: Context): Boolean = LocationSource.hasBackground(c)

    fun batteryUnrestricted(c: Context): Boolean =
        c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName)

    private fun pkg(c: Context) = Uri.parse("package:${c.packageName}")

    fun exactAlarmSettings(c: Context) = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkg(c))

    fun fullScreenSettings(c: Context): Intent =
        if (Build.VERSION.SDK_INT >= 34) Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg(c))
        else appSettings(c)

    fun appSettings(c: Context) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg(c))

    fun batterySettings() = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    fun notificationSettings(c: Context) =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)
}

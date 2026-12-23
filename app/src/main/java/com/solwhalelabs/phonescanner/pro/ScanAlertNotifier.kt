package com.solwhalelabs.phonescanner.pro

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.solwhalelabs.phonescanner.MainActivity
import com.solwhalelabs.phonescanner.R
import com.solwhalelabs.phonescanner.engine.ScanReport
import com.solwhalelabs.phonescanner.engine.ScannedAppResult

object ScanAlertNotifier {

    const val CHANNEL_ID = "nullspy_pro_alerts"
    private const val NOTIFICATION_ID_SCHEDULED = 1101
    private const val NOTIFICATION_ID_INSTALL_BASE = 1200

    fun createChannel(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.notification_channel_desc)
        }
        manager.createNotificationChannel(channel)
    }

    fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun shouldAlertForReport(report: ScanReport): Boolean {
        return report.knownIndicatorCount > 0 || report.highRiskComboCount > 0
    }

    fun shouldAlertForInstalledApp(result: ScannedAppResult): Boolean {
        return result.hasKnownIndicator || result.hasHighRiskCombo
    }

    fun formatScheduledAlertText(report: ScanReport): String {
        val parts = mutableListOf<String>()
        if (report.knownIndicatorCount > 0) {
            parts.add("${report.knownIndicatorCount} known indicator match(es)")
        }
        if (report.highRiskComboCount > 0) {
            parts.add("${report.highRiskComboCount} high-risk permission combo(s)")
        }
        return if (parts.isEmpty()) {
            "On-device check completed with 0 high-priority alerts."
        } else {
            "On-device scan detected " + parts.joinToString(" and ") + ". Tap to review."
        }
    }

    fun formatInstallAlertText(result: ScannedAppResult): String {
        val leadFlag = result.flags.firstOrNull()?.title ?: "High-risk permission combo"
        return "${result.app.appName} (${result.app.packageName}) flagged: $leadFlag."
    }

    @SuppressLint("MissingPermission")
    fun notifyScheduledScanAlert(context: Context, report: ScanReport) {
        if (!shouldAlertForReport(report) || !canPostNotifications(context)) return
        createChannel(context)

        val openIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID_SCHEDULED,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = formatScheduledAlertText(report)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_shield)
            .setContentTitle(context.getString(R.string.notification_scheduled_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID_SCHEDULED, notification)
    }

    @SuppressLint("MissingPermission")
    fun notifyNewInstallAlert(context: Context, result: ScannedAppResult) {
        if (!shouldAlertForInstalledApp(result) || !canPostNotifications(context)) return
        createChannel(context)

        val notificationId = NOTIFICATION_ID_INSTALL_BASE + (result.app.packageName.hashCode() and 0x3FF)
        val openIntent = PendingIntent.getActivity(
            context,
            notificationId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val body = formatInstallAlertText(result)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_shield)
            .setContentTitle(context.getString(R.string.notification_install_title))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openIntent)
            .build()

        NotificationManagerCompat.from(context).notify(notificationId, notification)
    }
}

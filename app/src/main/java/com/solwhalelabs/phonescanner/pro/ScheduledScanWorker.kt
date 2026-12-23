package com.solwhalelabs.phonescanner.pro

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.solwhalelabs.phonescanner.engine.DeviceAppCollector
import com.solwhalelabs.phonescanner.engine.ScannerEngine

class ScheduledScanWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val prefs = ProPreferences(applicationContext)
        if (!prefs.isProUnlocked || prefs.scanSchedule == ScanSchedule.OFF) {
            return Result.success()
        }

        val collector = DeviceAppCollector(applicationContext)
        val indicators = collector.loadIndicators()
        val installedApps = collector.collectInstalledApps()
        val engine = ScannerEngine(indicators, applicationContext.packageName)
        val report = engine.scan(installedApps)

        prefs.lastScheduledScanEpochMs = System.currentTimeMillis()
        prefs.lastScheduledScanSummary =
            "${report.totalAppsScanned} apps · ${report.knownIndicatorCount} indicators · ${report.highRiskComboCount} high-risk"

        if (ScanAlertNotifier.shouldAlertForReport(report)) {
            ScanAlertNotifier.notifyScheduledScanAlert(applicationContext, report)
        }

        return Result.success()
    }
}

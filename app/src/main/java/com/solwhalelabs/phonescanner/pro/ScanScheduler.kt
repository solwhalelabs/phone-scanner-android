package com.solwhalelabs.phonescanner.pro

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object ScanScheduler {

    const val UNIQUE_WORK_NAME = "nullspy_scheduled_offline_scan"

    fun applySchedule(context: Context, schedule: ScanSchedule) {
        val prefs = ProPreferences(context)
        prefs.scanSchedule = schedule

        val workManager = WorkManager.getInstance(context.applicationContext)
        if (schedule == ScanSchedule.OFF) {
            workManager.cancelUniqueWork(UNIQUE_WORK_NAME)
            return
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.NOT_REQUIRED)
            .build()

        val request = PeriodicWorkRequestBuilder<ScheduledScanWorker>(
            schedule.intervalHours,
            TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .build()

        workManager.enqueueUniquePeriodicWork(
            UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }
}

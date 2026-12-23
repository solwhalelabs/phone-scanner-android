package com.solwhalelabs.phonescanner.pro

import android.content.Context
import android.content.SharedPreferences

class ProPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var scanSchedule: ScanSchedule
        get() = ScanSchedule.fromKey(prefs.getString(KEY_SCAN_SCHEDULE, ScanSchedule.OFF.storageKey))
        set(value) {
            prefs.edit().putString(KEY_SCAN_SCHEDULE, value.storageKey).apply()
        }

    var installAlertsEnabled: Boolean
        get() = prefs.getBoolean(KEY_INSTALL_ALERTS, false)
        set(value) {
            prefs.edit().putBoolean(KEY_INSTALL_ALERTS, value).apply()
        }

    var isProUnlocked: Boolean
        get() = prefs.getBoolean(KEY_PRO_UNLOCKED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_PRO_UNLOCKED, value).apply()
        }

    var activeProductId: String?
        get() = prefs.getString(KEY_ACTIVE_PRODUCT_ID, null)
        set(value) {
            prefs.edit().putString(KEY_ACTIVE_PRODUCT_ID, value).apply()
        }

    var lastScheduledScanEpochMs: Long
        get() = prefs.getLong(KEY_LAST_SCHEDULED_SCAN_MS, 0L)
        set(value) {
            prefs.edit().putLong(KEY_LAST_SCHEDULED_SCAN_MS, value).apply()
        }

    var lastScheduledScanSummary: String
        get() = prefs.getString(KEY_LAST_SCHEDULED_SUMMARY, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_LAST_SCHEDULED_SUMMARY, value).apply()
        }

    companion object {
        private const val PREFS_NAME = "nullspy_pro_prefs"
        private const val KEY_SCAN_SCHEDULE = "scan_schedule"
        private const val KEY_INSTALL_ALERTS = "install_alerts_enabled"
        private const val KEY_PRO_UNLOCKED = "pro_unlocked"
        private const val KEY_ACTIVE_PRODUCT_ID = "active_product_id"
        private const val KEY_LAST_SCHEDULED_SCAN_MS = "last_scheduled_scan_ms"
        private const val KEY_LAST_SCHEDULED_SUMMARY = "last_scheduled_scan_summary"
    }
}

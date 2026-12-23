package com.solwhalelabs.phonescanner.pro

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.solwhalelabs.phonescanner.engine.DeviceAppCollector
import com.solwhalelabs.phonescanner.engine.ScannerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Inspects newly installed packages against the bundled stalkerware indicator list
 * and high-risk permission combos when NullSpy Pro install alerts are enabled.
 *
 * Note on Android 8+ (API 26+): implicit manifest-declared ACTION_PACKAGE_ADDED
 * broadcasts may be restricted while the app process is stopped. MainActivity also
 * registers this receiver dynamically while active, and ScheduledScanWorker covers
 * periodic background checks.
 */
class PackageInstallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_PACKAGE_ADDED) return
        if (intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)) return

        val data = intent.data ?: return
        if (data.scheme != "package") return
        val installedPackage = data.schemeSpecificPart?.takeIf { it.isNotBlank() } ?: return
        if (installedPackage == context.packageName) return

        val appContext = context.applicationContext
        val prefs = ProPreferences(appContext)
        if (!prefs.isProUnlocked || !prefs.installAlertsEnabled) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val collector = DeviceAppCollector(appContext)
                val appInfo = collector.collectSingleApp(installedPackage) ?: return@launch
                val indicators = collector.loadIndicators()
                val engine = ScannerEngine(indicators, appContext.packageName)
                val result = engine.evaluateApp(appInfo)
                if (ScanAlertNotifier.shouldAlertForInstalledApp(result)) {
                    ScanAlertNotifier.notifyNewInstallAlert(appContext, result)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

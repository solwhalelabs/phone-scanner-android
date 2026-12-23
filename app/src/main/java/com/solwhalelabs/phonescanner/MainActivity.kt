package com.solwhalelabs.phonescanner

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.solwhalelabs.phonescanner.databinding.ActivityMainBinding
import com.solwhalelabs.phonescanner.engine.DeviceAppCollector
import com.solwhalelabs.phonescanner.engine.ScanReport
import com.solwhalelabs.phonescanner.engine.ScannerEngine
import com.solwhalelabs.phonescanner.pro.PackageInstallReceiver
import com.solwhalelabs.phonescanner.pro.PdfReportExporter
import com.solwhalelabs.phonescanner.pro.ProEntitlementFactory
import com.solwhalelabs.phonescanner.pro.ProEntitlementManager
import com.solwhalelabs.phonescanner.pro.ProEntitlementState
import com.solwhalelabs.phonescanner.pro.ProPreferences
import com.solwhalelabs.phonescanner.pro.ScanAlertNotifier
import com.solwhalelabs.phonescanner.pro.ScanSchedule
import com.solwhalelabs.phonescanner.pro.ScanScheduler
import com.solwhalelabs.phonescanner.ui.FlaggedAppAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private enum class FilterMode {
        ALL,
        INDICATORS,
        HIGH_RISK,
        SIDELOADED
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var adapter: FlaggedAppAdapter
    private lateinit var proPrefs: ProPreferences
    private lateinit var proManager: ProEntitlementManager

    private var latestReport: ScanReport? = null
    private var activeFilter: FilterMode = FilterMode.ALL
    private var pendingScheduleAfterPermission: ScanSchedule? = null
    private var pendingInstallAlertAfterPermission: Boolean = false
    private var dynamicInstallReceiver: PackageInstallReceiver? = null
    private var activeProDialog: AlertDialog? = null
    private var proDialogStatusView: TextView? = null
    private var proDialogMonthlyBtn: AppCompatButton? = null
    private var proDialogLifetimeBtn: AppCompatButton? = null
    private var proDialogRestoreBtn: TextView? = null

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                Toast.makeText(this, R.string.pro_notifications_denied, Toast.LENGTH_LONG).show()
            }
            pendingScheduleAfterPermission?.let { schedule ->
                pendingScheduleAfterPermission = null
                applyScheduleNow(schedule)
            }
            if (pendingInstallAlertAfterPermission) {
                pendingInstallAlertAfterPermission = false
                applyInstallAlertsNow(true)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        proPrefs = ProPreferences(this)
        proManager = ProEntitlementFactory.create(this)
        proManager.initialize()
        ScanAlertNotifier.createChannel(this)

        adapter = FlaggedAppAdapter { packageName ->
            openAppSettings(packageName)
        }

        binding.rvFlaggedApps.layoutManager = LinearLayoutManager(this)
        binding.rvFlaggedApps.adapter = adapter

        binding.btnScan.setOnClickListener {
            runOnDeviceScan()
        }

        binding.btnProAction.setOnClickListener {
            showProUpgradeDialog()
        }

        binding.btnExportPdf.setOnClickListener {
            onExportPdfClicked()
        }

        setupFilterChips()
        setupProControls()
        observeProState()
    }

    override fun onStart() {
        super.onStart()
        syncDynamicInstallReceiver()
    }

    override fun onStop() {
        unregisterDynamicInstallReceiver()
        super.onStop()
    }

    override fun onDestroy() {
        activeProDialog?.dismiss()
        proManager.release()
        super.onDestroy()
    }

    private fun setupFilterChips() {
        binding.chipAll.setOnClickListener { applyFilter(FilterMode.ALL) }
        binding.chipIndicators.setOnClickListener { applyFilter(FilterMode.INDICATORS) }
        binding.chipHighRisk.setOnClickListener { applyFilter(FilterMode.HIGH_RISK) }
        binding.chipSideloaded.setOnClickListener { applyFilter(FilterMode.SIDELOADED) }
        updateFilterChipStyles()
    }

    private fun setupProControls() {
        binding.chipScheduleOff.setOnClickListener { onScheduleSelected(ScanSchedule.OFF) }
        binding.chipScheduleDaily.setOnClickListener { onScheduleSelected(ScanSchedule.DAILY) }
        binding.chipScheduleWeekly.setOnClickListener { onScheduleSelected(ScanSchedule.WEEKLY) }

        binding.switchInstallAlerts.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked && !isProUnlocked()) {
                binding.switchInstallAlerts.isChecked = false
                showProUpgradeDialog()
                return@setOnCheckedChangeListener
            }
            if (isChecked && needsNotificationPermission()) {
                pendingInstallAlertAfterPermission = true
                requestNotificationPermission()
            } else {
                applyInstallAlertsNow(isChecked)
            }
        }

        refreshProControlsUi()
    }

    private fun observeProState() {
        lifecycleScope.launch {
            proManager.state.collect { state ->
                renderProState(state)
            }
        }
    }

    private fun renderProState(state: ProEntitlementState) {
        binding.btnProAction.text = if (state.isProUnlocked) {
            getString(R.string.pro_manage_cta)
        } else {
            getString(R.string.pro_unlock_cta)
        }

        refreshProControlsUi(state)

        proDialogStatusView?.text = state.statusMessage
        val monthlyPlan = state.plans.firstOrNull { it.productId == ProEntitlementManager.PRODUCT_ID_MONTHLY }
        val lifetimePlan = state.plans.firstOrNull { it.productId == ProEntitlementManager.PRODUCT_ID_LIFETIME }
        if (monthlyPlan != null) {
            proDialogMonthlyBtn?.text = "Monthly — ${monthlyPlan.priceLabel}"
        }
        if (lifetimePlan != null) {
            proDialogLifetimeBtn?.text = "Lifetime — ${lifetimePlan.priceLabel}"
        }
        proDialogMonthlyBtn?.isEnabled = !state.isProUnlocked
        proDialogLifetimeBtn?.isEnabled = !state.isProUnlocked
        proDialogRestoreBtn?.visibility = if (BuildConfig.HAS_PLAY_BILLING) View.VISIBLE else View.GONE
    }

    private fun refreshProControlsUi(state: ProEntitlementState = proManager.state.value) {
        val schedule = if (state.isProUnlocked) proPrefs.scanSchedule else ScanSchedule.OFF
        styleChip(binding.chipScheduleOff, schedule == ScanSchedule.OFF)
        styleChip(binding.chipScheduleDaily, schedule == ScanSchedule.DAILY)
        styleChip(binding.chipScheduleWeekly, schedule == ScanSchedule.WEEKLY)

        val installOn = state.isProUnlocked && proPrefs.installAlertsEnabled
        if (binding.switchInstallAlerts.isChecked != installOn) {
            binding.switchInstallAlerts.isChecked = installOn
        }

        val summary = proPrefs.lastScheduledScanSummary
        binding.tvProStatusLine.text = when {
            !state.isProUnlocked -> state.statusMessage
            summary.isNotBlank() -> getString(R.string.pro_status_active) + " · Last auto-scan: $summary"
            else -> getString(R.string.pro_status_active) + " · Auto-scan: ${schedule.storageKey}"
        }
    }

    private fun onScheduleSelected(schedule: ScanSchedule) {
        if (schedule != ScanSchedule.OFF && !isProUnlocked()) {
            showProUpgradeDialog()
            return
        }
        if (schedule != ScanSchedule.OFF && needsNotificationPermission()) {
            pendingScheduleAfterPermission = schedule
            requestNotificationPermission()
            return
        }
        applyScheduleNow(schedule)
    }

    private fun applyScheduleNow(schedule: ScanSchedule) {
        ScanScheduler.applySchedule(this, schedule)
        refreshProControlsUi()
    }

    private fun applyInstallAlertsNow(enabled: Boolean) {
        proPrefs.installAlertsEnabled = enabled
        syncDynamicInstallReceiver()
        refreshProControlsUi()
    }

    private fun needsNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) != PackageManager.PERMISSION_GRANTED
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun isProUnlocked(): Boolean {
        return proManager.state.value.isProUnlocked || proPrefs.isProUnlocked
    }

    private fun syncDynamicInstallReceiver() {
        val shouldListen = isProUnlocked() && proPrefs.installAlertsEnabled
        if (shouldListen && dynamicInstallReceiver == null) {
            val receiver = PackageInstallReceiver()
            val filter = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
                addDataScheme("package")
            }
            ContextCompat.registerReceiver(
                this,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            dynamicInstallReceiver = receiver
        } else if (!shouldListen) {
            unregisterDynamicInstallReceiver()
        }
    }

    private fun unregisterDynamicInstallReceiver() {
        dynamicInstallReceiver?.let { receiver ->
            try {
                unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
                // Already unregistered.
            }
        }
        dynamicInstallReceiver = null
    }

    private fun onExportPdfClicked() {
        if (!isProUnlocked()) {
            showProUpgradeDialog()
            return
        }
        val report = latestReport
        if (report == null) {
            Toast.makeText(this, R.string.pro_export_pdf_no_report, Toast.LENGTH_SHORT).show()
            return
        }

        binding.btnExportPdf.isEnabled = false
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    PdfReportExporter.exportToCache(applicationContext, report)
                }
            }
            binding.btnExportPdf.isEnabled = true

            val pdfFile = result.getOrNull()
            if (pdfFile == null) {
                Toast.makeText(this@MainActivity, R.string.pro_export_pdf_failed, Toast.LENGTH_SHORT).show()
                return@launch
            }

            try {
                startActivity(PdfReportExporter.buildShareIntent(this@MainActivity, pdfFile))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this@MainActivity, R.string.pro_export_pdf_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showProUpgradeDialog() {
        activeProDialog?.dismiss()
        val view = LayoutInflater.from(this).inflate(R.layout.dialog_pro_upgrade, null)
        val statusView = view.findViewById<TextView>(R.id.tvProDialogStatus)
        val btnMonthly = view.findViewById<AppCompatButton>(R.id.btnProMonthly)
        val btnLifetime = view.findViewById<AppCompatButton>(R.id.btnProLifetime)
        val btnRestore = view.findViewById<TextView>(R.id.btnProRestore)
        val btnClose = view.findViewById<TextView>(R.id.btnProClose)

        proDialogStatusView = statusView
        proDialogMonthlyBtn = btnMonthly
        proDialogLifetimeBtn = btnLifetime
        proDialogRestoreBtn = btnRestore

        btnMonthly.setOnClickListener { proManager.purchaseMonthly(this) }
        btnLifetime.setOnClickListener { proManager.purchaseLifetime(this) }
        btnRestore.setOnClickListener { proManager.restorePurchases() }

        val dialog = AlertDialog.Builder(this)
            .setView(view)
            .create()

        btnClose.setOnClickListener { dialog.dismiss() }
        dialog.setOnDismissListener {
            proDialogStatusView = null
            proDialogMonthlyBtn = null
            proDialogLifetimeBtn = null
            proDialogRestoreBtn = null
            activeProDialog = null
        }

        renderProState(proManager.state.value)
        activeProDialog = dialog
        dialog.show()
    }

    private fun runOnDeviceScan() {
        binding.btnScan.isEnabled = false
        binding.btnScan.text = getString(R.string.scanning_label)

        lifecycleScope.launch {
            val report = withContext(Dispatchers.IO) {
                val collector = DeviceAppCollector(applicationContext)
                val indicators = collector.loadIndicators()
                val installedApps = collector.collectInstalledApps()
                val engine = ScannerEngine(indicators, packageName)
                engine.scan(installedApps)
            }

            latestReport = report
            renderReport(report)
            binding.btnScan.isEnabled = true
            binding.btnScan.text = getString(R.string.scan_again_label)
        }
    }

    private fun renderReport(report: ScanReport) {
        binding.summaryContainer.visibility = View.VISIBLE
        binding.resultsToolbar.visibility = View.VISIBLE

        binding.tvCountScanned.text = report.totalAppsScanned.toString()
        binding.tvCountSideloaded.text = report.sideloadedCount.toString()
        binding.tvCountHighRisk.text = report.highRiskComboCount.toString()
        binding.tvCountIndicators.text = report.knownIndicatorCount.toString()

        applyFilter(activeFilter)
    }

    private fun applyFilter(mode: FilterMode) {
        activeFilter = mode
        updateFilterChipStyles()

        val report = latestReport ?: return
        val filtered = when (mode) {
            FilterMode.ALL -> report.flaggedApps
            FilterMode.INDICATORS -> report.flaggedApps.filter { it.hasKnownIndicator }
            FilterMode.HIGH_RISK -> report.flaggedApps.filter { it.hasHighRiskCombo }
            FilterMode.SIDELOADED -> report.flaggedApps.filter { it.isSideloaded }
        }

        adapter.submitList(filtered)

        if (filtered.isEmpty()) {
            binding.rvFlaggedApps.visibility = View.GONE
            binding.tvEmptyState.visibility = View.VISIBLE
            binding.tvEmptyState.text = if (report.flaggedApps.isEmpty()) {
                getString(R.string.empty_clean_scan)
            } else {
                getString(R.string.empty_filter_match)
            }
        } else {
            binding.tvEmptyState.visibility = View.GONE
            binding.rvFlaggedApps.visibility = View.VISIBLE
        }
    }

    private fun updateFilterChipStyles() {
        styleChip(binding.chipAll, activeFilter == FilterMode.ALL)
        styleChip(binding.chipIndicators, activeFilter == FilterMode.INDICATORS)
        styleChip(binding.chipHighRisk, activeFilter == FilterMode.HIGH_RISK)
        styleChip(binding.chipSideloaded, activeFilter == FilterMode.SIDELOADED)
    }

    private fun styleChip(chip: TextView, active: Boolean) {
        chip.setBackgroundResource(
            if (active) R.drawable.bg_chip_active else R.drawable.bg_chip_inactive
        )
        chip.setTextColor(
            ContextCompat.getColor(
                this,
                if (active) R.color.bg_obsidian else R.color.text_muted
            )
        )
    }

    private fun openAppSettings(packageName: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.settings_open_failed, Toast.LENGTH_SHORT).show()
        }
    }
}

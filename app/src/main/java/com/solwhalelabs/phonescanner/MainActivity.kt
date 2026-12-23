package com.solwhalelabs.phonescanner

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.solwhalelabs.phonescanner.databinding.ActivityMainBinding
import com.solwhalelabs.phonescanner.databinding.BottomSheetAppDetailBinding
import com.solwhalelabs.phonescanner.databinding.BottomSheetPrivacyAppsBinding
import com.solwhalelabs.phonescanner.databinding.ItemDeviceCheckBinding
import com.solwhalelabs.phonescanner.databinding.ItemPrivacyCategoryBinding
import com.solwhalelabs.phonescanner.engine.CheckStatus
import com.solwhalelabs.phonescanner.engine.DeviceAppCollector
import com.solwhalelabs.phonescanner.engine.DeviceCheckItem
import com.solwhalelabs.phonescanner.engine.DeviceForensicsCollector
import com.solwhalelabs.phonescanner.engine.ForensicReportExporter
import com.solwhalelabs.phonescanner.engine.FullScanSnapshot
import com.solwhalelabs.phonescanner.engine.PrivacyCategory
import com.solwhalelabs.phonescanner.engine.ScannedAppResult
import com.solwhalelabs.phonescanner.engine.ScannerEngine
import com.solwhalelabs.phonescanner.engine.SettingsTarget
import com.solwhalelabs.phonescanner.ui.AppIconLoader
import com.solwhalelabs.phonescanner.ui.FlaggedAppAdapter
import com.solwhalelabs.phonescanner.ui.PrivacyAppsAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private enum class AppFilterMode {
        THREATS,
        REVIEW,
        SIDELOADED,
        ALL
    }

    private lateinit var binding: ActivityMainBinding
    private lateinit var appAdapter: FlaggedAppAdapter
    private var latestSnapshot: FullScanSnapshot? = null
    private var activeFilter: AppFilterMode = AppFilterMode.THREATS

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupEdgeToEdge()

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applySystemInsets()

        binding.scanRingView.setIdle()

        appAdapter = FlaggedAppAdapter(lifecycleScope) { item ->
            showAppDetailSheet(item)
        }
        binding.rvFlaggedApps.layoutManager = LinearLayoutManager(this)
        binding.rvFlaggedApps.adapter = appAdapter

        binding.btnScan.setOnClickListener { runFullScan() }
        binding.btnExportShield.setOnClickListener { exportOfflineReport() }
        binding.btnExportDevice.setOnClickListener { exportOfflineReport() }

        binding.tileApps.setOnClickListener { selectTab(R.id.tab_apps) }
        binding.tileDevice.setOnClickListener { selectTab(R.id.tab_device) }
        binding.tileNetwork.setOnClickListener { selectTab(R.id.tab_device) }
        binding.tilePrivacy.setOnClickListener { selectTab(R.id.tab_privacy) }

        binding.btnDial21.setOnClickListener { openDialerCode("*#21#") }
        binding.btnDial62.setOnClickListener { openDialerCode("*#62#") }

        setupFilterChips()
        setupBottomNavigation()

        // Run an initial offline scan on launch so all 4 tabs show live device data right away
        runFullScan()
    }

    private fun setupEdgeToEdge() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
    }

    private fun applySystemInsets() {
        val dp = resources.displayMetrics.density
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { _, insets ->
            val topInset = insets.getInsets(
                WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()
            ).top
            val bottomInset = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom

            binding.headerContainer.setPadding(
                (20 * dp).toInt(),
                topInset + (14 * dp).toInt(),
                (20 * dp).toInt(),
                (12 * dp).toInt()
            )
            binding.bottomNav.setPadding(0, 0, 0, bottomInset)
            insets
        }
    }

    private fun setupBottomNavigation() {
        binding.bottomNav.setOnItemSelectedListener { item ->
            showTabContainer(item.itemId)
            true
        }
        showTabContainer(R.id.tab_shield)
    }

    private fun selectTab(tabId: Int) {
        binding.bottomNav.selectedItemId = tabId
    }

    private fun showTabContainer(tabId: Int) {
        binding.tabShieldContainer.visibility = if (tabId == R.id.tab_shield) View.VISIBLE else View.GONE
        binding.tabAppsContainer.visibility = if (tabId == R.id.tab_apps) View.VISIBLE else View.GONE
        binding.tabDeviceContainer.visibility = if (tabId == R.id.tab_device) View.VISIBLE else View.GONE
        binding.tabPrivacyContainer.visibility = if (tabId == R.id.tab_privacy) View.VISIBLE else View.GONE
    }

    private fun setupFilterChips() {
        binding.chipThreats.setOnClickListener { applyAppFilter(AppFilterMode.THREATS) }
        binding.chipReview.setOnClickListener { applyAppFilter(AppFilterMode.REVIEW) }
        binding.chipSideloaded.setOnClickListener { applyAppFilter(AppFilterMode.SIDELOADED) }
        binding.chipAll.setOnClickListener { applyAppFilter(AppFilterMode.ALL) }
        updateFilterChipStyles()
    }

    private fun runFullScan() {
        binding.btnScan.isEnabled = false
        binding.btnScan.text = getString(R.string.scanning_label)
        binding.tvHeroHeadline.text = getString(R.string.hero_scanning_title)
        binding.tvHeroSubtitle.text = getString(R.string.hero_scanning_subtitle)
        binding.scanRingView.startScanning()

        lifecycleScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                val appCollector = DeviceAppCollector(applicationContext)
                val indicators = appCollector.loadIndicators()
                val installedApps = appCollector.collectInstalledApps()
                val engine = ScannerEngine(indicators, packageName)
                val appReport = engine.scan(installedApps)

                val forensicsCollector = DeviceForensicsCollector(applicationContext)
                val deviceReport = forensicsCollector.collectDeviceReport(installedApps)
                val privacyCategories = engine.buildPrivacyCategories(installedApps)
                val downloadsSweep = forensicsCollector.sweepDownloadsForApks()

                FullScanSnapshot(
                    timestampMs = System.currentTimeMillis(),
                    appReport = appReport,
                    deviceReport = deviceReport,
                    privacyCategories = privacyCategories,
                    downloadsSweep = downloadsSweep
                )
            }

            latestSnapshot = snapshot
            renderSnapshot(snapshot)

            binding.btnScan.isEnabled = true
            binding.btnScan.text = getString(R.string.scan_cta)
        }
    }

    private fun renderSnapshot(snapshot: FullScanSnapshot) {
        val appReport = snapshot.appReport
        val devReport = snapshot.deviceReport

        // 1. Shield Hero
        binding.scanRingView.setResult(snapshot.totalThreatCount, snapshot.totalReviewCount)
        binding.tvHeroHeadline.text = when {
            snapshot.totalThreatCount == 1 -> getString(R.string.hero_threats_one)
            snapshot.totalThreatCount > 1 -> getString(R.string.hero_threats_many, snapshot.totalThreatCount)
            snapshot.totalReviewCount == 1 -> getString(R.string.hero_review_one)
            snapshot.totalReviewCount > 1 -> getString(R.string.hero_review_many, snapshot.totalReviewCount)
            else -> getString(R.string.hero_clean_title)
        }

        val totalDeviceChecks = devReport.allDeviceChecks.size + devReport.networkChecks.size
        binding.tvHeroSubtitle.text = getString(
            R.string.hero_summary_subtitle,
            appReport.totalAppsScanned,
            totalDeviceChecks
        )

        val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(snapshot.timestampMs))
        binding.tvLastScan.text = getString(R.string.last_scan_label, timeStr)
        binding.tvLastScan.visibility = View.VISIBLE

        // 2x2 Module Summary Tiles
        setDotTint(
            binding.dotTileApps,
            when {
                appReport.threatCount > 0 -> R.color.status_threat
                appReport.reviewCount > 0 || appReport.sideloadedCount > 0 -> R.color.status_review
                else -> R.color.status_clean
            }
        )
        binding.tvTileAppsValue.text = when {
            appReport.threatCount > 0 -> "${appReport.threatCount} threat(s) · ${appReport.totalAppsScanned} apps"
            appReport.reviewCount > 0 -> "${appReport.reviewCount} review · ${appReport.totalAppsScanned} apps"
            else -> "Clean · ${appReport.totalAppsScanned} apps"
        }

        setDotTint(
            binding.dotTileDevice,
            when {
                devReport.deviceAlertCount > 0 -> R.color.status_threat
                devReport.deviceWarnCount > 0 -> R.color.status_review
                else -> R.color.status_clean
            }
        )
        binding.tvTileDeviceValue.text = when {
            devReport.deviceAlertCount > 0 -> "${devReport.deviceAlertCount} alert(s)"
            devReport.deviceWarnCount > 0 -> "${devReport.deviceWarnCount} review item(s)"
            else -> "All checks clear"
        }

        setDotTint(
            binding.dotTileNetwork,
            when {
                devReport.networkAlertCount > 0 -> R.color.status_threat
                devReport.networkWarnCount > 0 -> R.color.status_review
                else -> R.color.status_clean
            }
        )
        binding.tvTileNetworkValue.text = when {
            devReport.networkAlertCount > 0 -> "${devReport.networkAlertCount} alert(s)"
            devReport.networkWarnCount > 0 -> "${devReport.networkWarnCount} warning(s)"
            else -> "Direct · Encrypted"
        }

        val sensitiveAccessCount = snapshot.privacyCategories
            .filter { it.id in setOf("camera", "microphone", "bg_location", "sms", "call_logs") }
            .sumOf { it.apps.size }
        setDotTint(binding.dotTilePrivacy, R.color.status_neutral)
        binding.tvTilePrivacyValue.text = "${snapshot.privacyCategories.size} groups · $sensitiveAccessCount grants"

        // 2. Apps Tab — smart default filter
        binding.chipThreats.text = formatChip(getString(R.string.filter_threats), appReport.threatCount)
        binding.chipReview.text = formatChip(getString(R.string.filter_review), appReport.reviewCount)
        binding.chipSideloaded.text = formatChip(getString(R.string.filter_sideloaded), appReport.sideloadedCount)
        binding.chipAll.text = formatChip(getString(R.string.filter_all), appReport.flaggedApps.size)

        activeFilter = when {
            appReport.threatCount > 0 -> AppFilterMode.THREATS
            appReport.reviewCount > 0 -> AppFilterMode.REVIEW
            appReport.sideloadedCount > 0 -> AppFilterMode.SIDELOADED
            else -> AppFilterMode.ALL
        }
        applyAppFilter(activeFilter)

        // 3. Device Tab
        populateCheckGroup(binding.containerOsChecks, devReport.osChecks)
        populateCheckGroup(binding.containerHardeningChecks, devReport.hardeningChecks)
        populateCheckGroup(binding.containerNetworkChecks, devReport.networkChecks)
        populateCheckGroup(binding.containerHijackChecks, devReport.hijackChecks)
        populateUserCaCerts(devReport.userCaCerts)

        // 4. Privacy Tab
        populatePrivacyCategories(snapshot.privacyCategories)
        populateDownloadsSweep(snapshot.downloadsSweep)
    }

    private fun formatChip(label: String, count: Int): String {
        return if (count > 0) "$label ($count)" else label
    }

    private fun applyAppFilter(mode: AppFilterMode) {
        activeFilter = mode
        updateFilterChipStyles()

        val report = latestSnapshot?.appReport ?: return
        val filtered = when (mode) {
            AppFilterMode.THREATS -> report.flaggedApps.filter { it.hasThreat }
            AppFilterMode.REVIEW -> report.flaggedApps.filter { it.hasReview }
            AppFilterMode.SIDELOADED -> report.flaggedApps.filter { it.isSideloaded }
            AppFilterMode.ALL -> report.flaggedApps
        }

        appAdapter.submitList(filtered)
        if (filtered.isEmpty()) {
            binding.emptyAppsCard.visibility = View.VISIBLE
            binding.rvFlaggedApps.visibility = View.GONE
            if (report.flaggedApps.isEmpty()) {
                binding.tvEmptyAppsTitle.text = getString(R.string.empty_clean_apps)
                binding.tvEmptyAppsSub.visibility = View.VISIBLE
            } else {
                binding.tvEmptyAppsTitle.text = getString(R.string.empty_filter_match)
                binding.tvEmptyAppsSub.visibility = View.GONE
            }
        } else {
            binding.emptyAppsCard.visibility = View.GONE
            binding.rvFlaggedApps.visibility = View.VISIBLE
        }
    }

    private fun updateFilterChipStyles() {
        val map = listOf(
            binding.chipThreats to AppFilterMode.THREATS,
            binding.chipReview to AppFilterMode.REVIEW,
            binding.chipSideloaded to AppFilterMode.SIDELOADED,
            binding.chipAll to AppFilterMode.ALL
        )
        for ((chip, mode) in map) {
            val active = mode == activeFilter
            chip.setBackgroundResource(if (active) R.drawable.bg_chip_active else R.drawable.bg_chip_inactive)
            chip.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (active) R.color.cta_black else R.color.text_secondary
                )
            )
        }
    }

    private fun populateCheckGroup(container: LinearLayout, checks: List<DeviceCheckItem>) {
        container.removeAllViews()
        val inflater = LayoutInflater.from(this)
        for (check in checks) {
            val row = ItemDeviceCheckBinding.inflate(inflater, container, false)
            row.tvCheckTitle.text = check.title
            row.tvCheckValue.text = check.value
            row.tvCheckDetail.text = check.detail

            val dotColor = when (check.status) {
                CheckStatus.ALERT -> R.color.status_threat
                CheckStatus.WARN -> R.color.status_review
                CheckStatus.PASS -> R.color.status_clean
                CheckStatus.INFO -> R.color.status_neutral
            }
            setDotTint(row.viewCheckDot, dotColor)

            // Auto-expand ALERT items so critical issues are immediately clear
            if (check.status == CheckStatus.ALERT) {
                row.rowCheckDetail.visibility = View.VISIBLE
            }

            if (check.settingsTarget != SettingsTarget.NONE) {
                row.btnCheckSettings.visibility = View.VISIBLE
                row.btnCheckSettings.setOnClickListener {
                    openAndroidSettings(check.settingsTarget)
                }
            }

            row.root.setOnClickListener {
                row.rowCheckDetail.visibility =
                    if (row.rowCheckDetail.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
            container.addView(row.root)
        }
    }

    private fun populateUserCaCerts(certs: List<com.solwhalelabs.phonescanner.engine.UserCaCertInfo>) {
        binding.containerUserCas.removeAllViews()
        if (certs.isEmpty()) {
            binding.tvSectionUserCas.visibility = View.GONE
            binding.containerUserCas.visibility = View.GONE
            return
        }
        binding.tvSectionUserCas.visibility = View.VISIBLE
        binding.containerUserCas.visibility = View.VISIBLE
        val inflater = LayoutInflater.from(this)
        for (cert in certs) {
            val row = ItemDeviceCheckBinding.inflate(inflater, binding.containerUserCas, false)
            row.tvCheckTitle.text = cert.subjectCn
            row.tvCheckValue.text = "Exp ${cert.notAfterFormatted}"
            row.tvCheckDetail.text = "Issuer: ${cert.issuerCn}\nAlias: ${cert.alias}"
            setDotTint(row.viewCheckDot, R.color.status_threat)
            row.rowCheckDetail.visibility = View.VISIBLE
            row.btnCheckSettings.visibility = View.VISIBLE
            row.btnCheckSettings.setOnClickListener {
                openAndroidSettings(SettingsTarget.TRUSTED_CREDENTIALS)
            }
            binding.containerUserCas.addView(row.root)
        }
    }

    private fun populatePrivacyCategories(categories: List<PrivacyCategory>) {
        binding.containerPrivacyCategories.removeAllViews()
        val inflater = LayoutInflater.from(this)
        for (cat in categories) {
            val row = ItemPrivacyCategoryBinding.inflate(inflater, binding.containerPrivacyCategories, false)
            row.tvPrivacyTitle.text = cat.title
            row.tvPrivacySubtitle.text = cat.subtitle
            row.tvPrivacyCount.text = when (cat.apps.size) {
                0 -> getString(R.string.privacy_apps_count_zero)
                1 -> getString(R.string.privacy_apps_count_one)
                else -> getString(R.string.privacy_apps_count_many, cat.apps.size)
            }
            row.root.setOnClickListener {
                showPrivacyCategorySheet(cat)
            }
            binding.containerPrivacyCategories.addView(row.root)
        }
    }

    private fun populateDownloadsSweep(sweep: com.solwhalelabs.phonescanner.engine.DownloadsSweepResult) {
        binding.containerDownloadsSweep.removeAllViews()
        val noteView = TextView(this).apply {
            text = sweep.note
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
            textSize = 13f
        }
        binding.containerDownloadsSweep.addView(noteView)

        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        for (item in sweep.items) {
            val kb = (item.sizeBytes / 1024L).coerceAtLeast(1L)
            val tv = TextView(this).apply {
                text = "\n${item.fileName} (${kb} KB · ${dateFmt.format(Date(item.lastModifiedMs))})\nSHA-256: ${item.sha256.take(24)}…"
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                textSize = 12f
                typeface = android.graphics.Typeface.MONOSPACE
            }
            binding.containerDownloadsSweep.addView(tv)
        }
    }

    /** Keeps sheet content clear of the system navigation bar (3-button or gesture). */
    private fun applySheetNavInset(root: View) {
        val baseBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            v.updatePadding(bottom = baseBottom + insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom)
            insets
        }
        if (ViewCompat.isAttachedToWindow(root)) {
            ViewCompat.requestApplyInsets(root)
        } else {
            root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    v.removeOnAttachStateChangeListener(this)
                    ViewCompat.requestApplyInsets(v)
                }
                override fun onViewDetachedFromWindow(v: View) {}
            })
        }
    }

    private fun showAppDetailSheet(item: ScannedAppResult) {
        val dialog = BottomSheetDialog(this)
        val sheet = BottomSheetAppDetailBinding.inflate(layoutInflater)
        dialog.setContentView(sheet.root)
        applySheetNavInset(sheet.root)

        AppIconLoader.load(this, lifecycleScope, item.app.packageName, sheet.ivSheetIcon)
        sheet.tvSheetAppName.text = item.app.appName
        sheet.tvSheetPackage.text = item.app.packageName

        val versionDisplay = buildString {
            append("Version ")
            append(item.app.versionName.ifBlank { "unknown" })
            if (item.app.versionCode > 0) append(" (${item.app.versionCode})")
            if (item.app.targetSdk > 0) append(" · Target SDK ${item.app.targetSdk}")
        }
        val metaLines = buildList {
            add(versionDisplay)
            add("Source: ${item.installerLabel}")
            add("Exported components: ${item.app.exportedComponentCount}")
            if (item.app.usesCleartextTraffic) add("Cleartext HTTP traffic: enabled")
            if (item.app.isIgnoringBatteryOptimizations) add("Battery optimization bypass: active")
        }
        sheet.tvSheetMeta.text = metaLines.joinToString("\n")

        val cert = item.app.signingCert
        if (cert != null) {
            sheet.sheetCertContainer.visibility = View.VISIBLE
            sheet.tvSheetCertSha.text = cert.sha256
            val certNote = buildString {
                append(cert.subjectDn)
                if (cert.isDebugSigned) append(" · DEBUG SIGNED")
                if (cert.isExpired) append(" · EXPIRED")
            }
            sheet.tvSheetCertSubject.text = certNote
            sheet.btnCopySha.setOnClickListener {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("SHA-256", cert.sha256))
                Toast.makeText(this, R.string.copied_sha256, Toast.LENGTH_SHORT).show()
            }
        } else {
            sheet.sheetCertContainer.visibility = View.GONE
        }

        sheet.tvSheetReasons.text = item.flags.joinToString("\n\n") { flag ->
            "• ${flag.title}\n  ${flag.detail}"
        }

        if (item.dangerousPermissions.isNotEmpty()) {
            sheet.sheetPermsContainer.visibility = View.VISIBLE
            sheet.tvSheetPerms.text = item.dangerousPermissions.joinToString("  ·  ")
        } else {
            sheet.sheetPermsContainer.visibility = View.GONE
        }

        sheet.btnSheetAppSettings.setOnClickListener {
            dialog.dismiss()
            openAppSettings(item.app.packageName)
        }

        if (item.app.isSystemApp) {
            sheet.btnSheetUninstall.visibility = View.GONE
        } else {
            sheet.btnSheetUninstall.visibility = View.VISIBLE
            sheet.btnSheetUninstall.setOnClickListener {
                dialog.dismiss()
                uninstallApp(item.app.packageName)
            }
        }

        dialog.show()
    }

    private fun showPrivacyCategorySheet(category: PrivacyCategory) {
        val dialog = BottomSheetDialog(this)
        val sheet = BottomSheetPrivacyAppsBinding.inflate(layoutInflater)
        dialog.setContentView(sheet.root)
        applySheetNavInset(sheet.root)

        sheet.tvPrivacySheetTitle.text = category.title
        sheet.tvPrivacySheetSub.text = if (category.apps.isEmpty()) {
            "No user-installed apps request this permission."
        } else {
            "${category.apps.size} user-installed app(s). Tap any app to review or revoke in Android Settings."
        }

        sheet.rvPrivacyApps.layoutManager = LinearLayoutManager(this)
        sheet.rvPrivacyApps.adapter = PrivacyAppsAdapter(lifecycleScope, category.apps) { pkg ->
            dialog.dismiss()
            openAppSettings(pkg)
        }

        dialog.show()
    }

    private fun exportOfflineReport() {
        val snapshot = latestSnapshot
        if (snapshot == null) {
            Toast.makeText(this, R.string.export_report_error, Toast.LENGTH_SHORT).show()
            return
        }
        lifecycleScope.launch {
            try {
                val uri = withContext(Dispatchers.IO) {
                    ForensicReportExporter.exportJsonReport(applicationContext, snapshot)
                }
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/json"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(shareIntent, getString(R.string.export_report_share_title)))
            } catch (_: Exception) {
                Toast.makeText(this@MainActivity, R.string.export_report_error, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openDialerCode(code: String) {
        try {
            val uri = Uri.parse("tel:" + Uri.encode(code))
            startActivity(Intent(Intent.ACTION_DIAL, uri))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.settings_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openAppSettings(targetPackage: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", targetPackage, null)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.settings_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun uninstallApp(targetPackage: String) {
        val intent = Intent(Intent.ACTION_DELETE).apply {
            data = Uri.fromParts("package", targetPackage, null)
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            openAppSettings(targetPackage)
        }
    }

    private fun openAndroidSettings(target: SettingsTarget) {
        val action = when (target) {
            SettingsTarget.SECURITY -> Settings.ACTION_SECURITY_SETTINGS
            SettingsTarget.DEVELOPER -> Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS
            SettingsTarget.WIRELESS -> Settings.ACTION_WIRELESS_SETTINGS
            SettingsTarget.DEVICE_INFO -> Settings.ACTION_DEVICE_INFO_SETTINGS
            SettingsTarget.ACCESSIBILITY -> Settings.ACTION_ACCESSIBILITY_SETTINGS
            SettingsTarget.NOTIFICATION_LISTENER -> Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
            SettingsTarget.INPUT_METHOD -> Settings.ACTION_INPUT_METHOD_SETTINGS
            SettingsTarget.DEFAULT_APPS -> Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS
            SettingsTarget.TRUSTED_CREDENTIALS -> "com.android.settings.TRUSTED_CREDENTIALS"
            SettingsTarget.NONE -> Settings.ACTION_SETTINGS
        }
        try {
            startActivity(Intent(action))
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
            } catch (_: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_SETTINGS))
                } catch (_: Exception) {
                    Toast.makeText(this, R.string.settings_open_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun setDotTint(view: View, colorRes: Int) {
        view.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, colorRes))
    }
}

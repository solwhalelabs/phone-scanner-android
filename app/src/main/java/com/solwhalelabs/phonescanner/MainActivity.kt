package com.solwhalelabs.phonescanner

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.solwhalelabs.phonescanner.databinding.ActivityMainBinding
import com.solwhalelabs.phonescanner.engine.DeviceAppCollector
import com.solwhalelabs.phonescanner.engine.ScanReport
import com.solwhalelabs.phonescanner.engine.ScannerEngine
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
    private var latestReport: ScanReport? = null
    private var activeFilter: FilterMode = FilterMode.ALL

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        adapter = FlaggedAppAdapter { packageName ->
            openAppSettings(packageName)
        }

        binding.rvFlaggedApps.layoutManager = LinearLayoutManager(this)
        binding.rvFlaggedApps.adapter = adapter

        binding.btnScan.setOnClickListener {
            runOnDeviceScan()
        }

        setupFilterChips()
    }

    private fun setupFilterChips() {
        binding.chipAll.setOnClickListener { applyFilter(FilterMode.ALL) }
        binding.chipIndicators.setOnClickListener { applyFilter(FilterMode.INDICATORS) }
        binding.chipHighRisk.setOnClickListener { applyFilter(FilterMode.HIGH_RISK) }
        binding.chipSideloaded.setOnClickListener { applyFilter(FilterMode.SIDELOADED) }
        updateFilterChipStyles()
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
        binding.filterScroll.visibility = View.VISIBLE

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
        val chips = mapOf(
            FilterMode.ALL to binding.chipAll,
            FilterMode.INDICATORS to binding.chipIndicators,
            FilterMode.HIGH_RISK to binding.chipHighRisk,
            FilterMode.SIDELOADED to binding.chipSideloaded
        )
        chips.forEach { (mode, view) ->
            val selected = mode == activeFilter
            view.isSelected = selected
            view.setBackgroundResource(
                if (selected) R.drawable.bg_chip_active else R.drawable.bg_chip_inactive
            )
            view.setTextColor(
                getColor(if (selected) R.color.bg_obsidian else R.color.text_muted)
            )
        }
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

package com.solwhalelabs.phonescanner

import com.solwhalelabs.phonescanner.engine.AppFlag
import com.solwhalelabs.phonescanner.engine.FlagCategory
import com.solwhalelabs.phonescanner.engine.InstalledAppInfo
import com.solwhalelabs.phonescanner.engine.ScanReport
import com.solwhalelabs.phonescanner.engine.ScannedAppResult
import com.solwhalelabs.phonescanner.pro.PdfReportContentBuilder
import com.solwhalelabs.phonescanner.pro.ProEntitlementManager
import com.solwhalelabs.phonescanner.pro.ScanAlertNotifier
import com.solwhalelabs.phonescanner.pro.ScanSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NullSpyProTest {

    @Test
    fun scanScheduleRoundTripsStorageKeys() {
        assertEquals(ScanSchedule.OFF, ScanSchedule.fromKey("off"))
        assertEquals(ScanSchedule.DAILY, ScanSchedule.fromKey("daily"))
        assertEquals(ScanSchedule.WEEKLY, ScanSchedule.fromKey("weekly"))
        assertEquals(ScanSchedule.OFF, ScanSchedule.fromKey(null))
        assertEquals(ScanSchedule.OFF, ScanSchedule.fromKey("unknown"))
        assertEquals(24L, ScanSchedule.DAILY.intervalHours)
        assertEquals(168L, ScanSchedule.WEEKLY.intervalHours)
    }

    @Test
    fun alertPredicateTriggersOnlyOnIndicatorsOrHighRiskCombos() {
        val sampleApp = InstalledAppInfo(
            appName = "Sample",
            packageName = "com.example.sample",
            versionName = "1.0",
            installerPackage = null,
            isSystemApp = false,
            requestedPermissions = emptySet(),
            declaresAccessibilityService = false,
            isActiveAccessibilityService = false,
            declaresDeviceAdmin = false,
            isActiveDeviceAdmin = false
        )

        val sideloadedOnly = ScannedAppResult(
            app = sampleApp,
            isSideloaded = true,
            installerLabel = "Unknown / Sideloaded",
            flags = listOf(AppFlag(FlagCategory.SIDELOADED, "Sideloaded", "Installed outside Play"))
        )

        val cleanReport = ScanReport(
            totalAppsScanned = 25,
            sideloadedCount = 1,
            highRiskComboCount = 0,
            knownIndicatorCount = 0,
            flaggedApps = listOf(sideloadedOnly),
            allApps = listOf(sideloadedOnly)
        )
        assertFalse(ScanAlertNotifier.shouldAlertForReport(cleanReport))
        assertFalse(ScanAlertNotifier.shouldAlertForInstalledApp(sideloadedOnly))

        val highRiskResult = ScannedAppResult(
            app = sampleApp,
            isSideloaded = true,
            installerLabel = "Unknown / Sideloaded",
            flags = listOf(
                AppFlag(
                    FlagCategory.HIGH_RISK_COMBO,
                    "Accessibility + sensitive permissions",
                    "Combines Accessibility with SMS access"
                )
            )
        )
        val alertReport = ScanReport(
            totalAppsScanned = 25,
            sideloadedCount = 1,
            highRiskComboCount = 1,
            knownIndicatorCount = 0,
            flaggedApps = listOf(highRiskResult),
            allApps = listOf(highRiskResult)
        )
        assertTrue(ScanAlertNotifier.shouldAlertForReport(alertReport))
        assertTrue(ScanAlertNotifier.shouldAlertForInstalledApp(highRiskResult))
        assertTrue(ScanAlertNotifier.formatScheduledAlertText(alertReport).contains("1 high-risk"))
        assertTrue(ScanAlertNotifier.formatInstallAlertText(highRiskResult).contains("com.example.sample"))
    }

    @Test
    fun pdfContentBuilderFormatsSummaryDetailsAndNeutralFooter() {
        val sampleApp = InstalledAppInfo(
            appName = "WatchApp",
            packageName = "com.example.watchapp",
            versionName = "3.1",
            installerPackage = null,
            isSystemApp = false,
            requestedPermissions = emptySet(),
            declaresAccessibilityService = false,
            isActiveAccessibilityService = false,
            declaresDeviceAdmin = false,
            isActiveDeviceAdmin = false
        )
        val flagged = ScannedAppResult(
            app = sampleApp,
            isSideloaded = true,
            installerLabel = "Unknown / Sideloaded",
            flags = listOf(
                AppFlag(FlagCategory.KNOWN_INDICATOR, "Known indicator: ExampleSpy", "Exact package match")
            )
        )
        val report = ScanReport(
            totalAppsScanned = 42,
            sideloadedCount = 1,
            highRiskComboCount = 0,
            knownIndicatorCount = 1,
            flaggedApps = listOf(flagged),
            allApps = listOf(flagged)
        )

        val section = PdfReportContentBuilder.build(
            report = report,
            timestampUtc = "2026-12-23 19:00:00 UTC",
            deviceLabel = "Pixel 9 (Android 15)",
            appVersion = "1.1.0"
        )

        assertTrue(section.metadataLines.any { it.contains("1.1.0") })
        assertTrue(section.summaryLines.any { it.contains("Apps scanned: 42") })
        assertTrue(section.summaryLines.any { it.contains("Known indicator matches: 1") })
        assertTrue(section.detailLines.any { it.contains("WatchApp v3.1") })
        assertTrue(section.detailLines.any { it.contains("com.example.watchapp") })
        assertTrue(section.footerLine.contains("no data left this device"))
    }

    @Test
    fun pdfLineWrapperSplitsLongLinesWithinLimit() {
        val longLine = "This is a long description line that should wrap cleanly across multiple lines without exceeding the column limit."
        val wrapped = PdfReportContentBuilder.wrapLine(longLine, 40)
        assertTrue(wrapped.size >= 3)
        assertTrue(wrapped.all { it.length <= 40 })
    }

    @Test
    fun proPlanIdsAndDefaultPricingMatchSpec() {
        val plans = ProEntitlementManager.DEFAULT_PLANS
        assertEquals(2, plans.size)
        assertEquals("nullspy_pro_monthly", plans[0].productId)
        assertTrue(plans[0].priceLabel.contains("4.99"))
        assertTrue(plans[0].isSubscription)
        assertEquals("nullspy_pro_lifetime", plans[1].productId)
        assertTrue(plans[1].priceLabel.contains("19.99"))
        assertFalse(plans[1].isSubscription)
    }
}

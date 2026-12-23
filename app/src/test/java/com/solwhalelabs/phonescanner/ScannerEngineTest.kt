package com.solwhalelabs.phonescanner

import com.solwhalelabs.phonescanner.engine.FlagCategory
import com.solwhalelabs.phonescanner.engine.IndicatorLoader
import com.solwhalelabs.phonescanner.engine.IndicatorRule
import com.solwhalelabs.phonescanner.engine.InstalledAppInfo
import com.solwhalelabs.phonescanner.engine.MatchType
import com.solwhalelabs.phonescanner.engine.ScannerEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScannerEngineTest {

    private val defaultIndicators = listOf(
        IndicatorRule("com.thetruth", "TheTruthSpy", MatchType.EXACT, "com.thetruth", "AssoEchap / Coalition Against Stalkerware (stalkerware-indicators)"),
        IndicatorRule("com.ispyoo", "iSpyoo", MatchType.EXACT, "com.ispyoo", "AssoEchap / Coalition Against Stalkerware (stalkerware-indicators)"),
        IndicatorRule("com.mspy.lite", "mSpy", MatchType.EXACT, "com.mspy.lite", "AssoEchap / Coalition Against Stalkerware (stalkerware-indicators)")
    )

    private val engine = ScannerEngine(defaultIndicators)

    @Test
    fun sideloadedInstallerIsFlaggedWhilePlayStoreIsNot() {
        val sideloadedApk = InstalledAppInfo(
            appName = "Quick Notes APK",
            packageName = "com.example.quicknotes",
            versionName = "1.0",
            installerPackage = "com.google.android.packageinstaller",
            isSystemApp = false,
            requestedPermissions = emptySet()
        )

        val unknownSourceApp = InstalledAppInfo(
            appName = "Direct Tool",
            packageName = "com.example.directtool",
            versionName = "1.0",
            installerPackage = null,
            isSystemApp = false,
            requestedPermissions = emptySet()
        )

        val playStoreApp = InstalledAppInfo(
            appName = "Play Notes",
            packageName = "com.example.playnotes",
            versionName = "1.0",
            installerPackage = ScannerEngine.PLAY_STORE_INSTALLER,
            isSystemApp = false,
            requestedPermissions = emptySet()
        )

        val sideloadResult = engine.evaluateApp(sideloadedApk)
        val unknownResult = engine.evaluateApp(unknownSourceApp)
        val playResult = engine.evaluateApp(playStoreApp)

        assertTrue(sideloadResult.isSideloaded)
        assertTrue(sideloadResult.flags.any { it.category == FlagCategory.SIDELOADED })

        assertTrue(unknownResult.isSideloaded)
        assertEquals("Unknown / Direct APK", unknownResult.installerLabel)

        assertFalse(playResult.isSideloaded)
        assertTrue(playResult.flags.isEmpty())
    }

    @Test
    fun dangerousPermissionComboAccessibilityOverlaySmsIsFlagged() {
        val suspiciousApp = InstalledAppInfo(
            appName = "System Update Helper",
            packageName = "com.example.helper",
            versionName = "2.1",
            installerPackage = ScannerEngine.PLAY_STORE_INSTALLER,
            isSystemApp = false,
            requestedPermissions = setOf(
                "android.permission.BIND_ACCESSIBILITY_SERVICE",
                "android.permission.SYSTEM_ALERT_WINDOW",
                "android.permission.READ_SMS"
            ),
            declaresAccessibilityService = true,
            isActiveAccessibilityService = true
        )

        val result = engine.evaluateApp(suspiciousApp)

        assertTrue(result.hasHighRiskCombo)
        assertEquals(1, result.flags.count { it.category == FlagCategory.HIGH_RISK_COMBO })
        assertTrue(result.flags.first().detail.contains("Screen Overlay"))
        assertTrue(result.flags.first().detail.contains("SMS"))
    }

    @Test
    fun knownStalkerwarePackageIndicatorMatchesLocally() {
        val stalkerApp = InstalledAppInfo(
            appName = "Update Service",
            packageName = "com.thetruth",
            versionName = "1.4",
            installerPackage = null,
            isSystemApp = false,
            requestedPermissions = setOf(
                "android.permission.READ_SMS",
                "android.permission.READ_CALL_LOG",
                "android.permission.ACCESS_FINE_LOCATION"
            )
        )

        val result = engine.evaluateApp(stalkerApp)

        assertTrue(result.hasKnownIndicator)
        assertTrue(result.isSideloaded)
        assertTrue(result.hasHighRiskCombo)
        assertTrue(result.flags.any { it.title.contains("TheTruthSpy") })
    }

    @Test
    fun exactMatchDoesNotFlagSimilarPackageNames() {
        val lookalike = InstalledAppInfo("Truth Notes", "com.thetruth.notes", "1.0", ScannerEngine.PLAY_STORE_INSTALLER, false, emptySet())
        assertFalse(engine.evaluateApp(lookalike).hasKnownIndicator)
    }

    @Test
    fun bundledUpstreamAssetContainsRealPackageIds() {
        val f = listOf(java.io.File("src/main/assets/stalkerware-indicators.json"), java.io.File("app/src/main/assets/stalkerware-indicators.json")).first { it.exists() }
        val rules = IndicatorLoader.parseJson(f.readText())
        val ids = rules.map { it.pattern }.toSet()
        assertTrue(ids.contains("com.thetruth"))
        assertTrue(ids.contains("com.ispyoo"))
        assertEquals(org.json.JSONObject(f.readText()).getInt("count"), rules.size)
    }

    @Test
    fun cleanPlayStoreAppReturnsZeroFlags() {
        val cleanApp = InstalledAppInfo(
            appName = "Calculator",
            packageName = "com.example.calculator",
            versionName = "3.0",
            installerPackage = ScannerEngine.PLAY_STORE_INSTALLER,
            isSystemApp = false,
            requestedPermissions = setOf("android.permission.VIBRATE")
        )

        val result = engine.evaluateApp(cleanApp)

        assertFalse(result.isFlagged)
        assertEquals(0, result.flags.size)
        assertFalse(result.isSideloaded)
        assertFalse(result.hasHighRiskCombo)
        assertFalse(result.hasKnownIndicator)
    }

    @Test
    fun indicatorLoaderParsesJsonSchemaCleanly() {
        val json = """
            {
              "source": "AssoEchap / Coalition Against Stalkerware (stalkerware-indicators)",
              "count": 1,
              "indicators": [
                { "package": "com.ispyoo", "name": "iSpyoo", "type": "stalkerware" }
              ]
            }
        """.trimIndent()

        val parsed = IndicatorLoader.parseJson(json)
        assertEquals(1, parsed.size)
        assertEquals("iSpyoo", parsed.first().family)
        assertEquals(MatchType.EXACT, parsed.first().matchType)

        val customEngine = ScannerEngine(parsed)
        val report = customEngine.scan(
            listOf(
                InstalledAppInfo(
                    appName = "Sync",
                    packageName = "com.ispyoo",
                    versionName = "1.0",
                    installerPackage = null,
                    isSystemApp = false,
                    requestedPermissions = emptySet()
                )
            )
        )

        assertEquals(1, report.totalAppsScanned)
        assertEquals(1, report.knownIndicatorCount)
        assertEquals(1, report.sideloadedCount)
        assertEquals(1, report.flaggedApps.size)
    }
}

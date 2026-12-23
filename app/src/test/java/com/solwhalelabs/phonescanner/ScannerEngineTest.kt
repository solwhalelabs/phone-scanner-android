package com.solwhalelabs.phonescanner

import com.solwhalelabs.phonescanner.engine.CheckStatus
import com.solwhalelabs.phonescanner.engine.DeviceForensicsEvaluator
import com.solwhalelabs.phonescanner.engine.FlagCategory
import com.solwhalelabs.phonescanner.engine.HijackSurfaceSummary
import com.solwhalelabs.phonescanner.engine.IndicatorLoader
import com.solwhalelabs.phonescanner.engine.IndicatorRule
import com.solwhalelabs.phonescanner.engine.InstalledAppInfo
import com.solwhalelabs.phonescanner.engine.MatchType
import com.solwhalelabs.phonescanner.engine.RawDeviceTelemetry
import com.solwhalelabs.phonescanner.engine.ScannerEngine
import com.solwhalelabs.phonescanner.engine.SigningCertInfo
import com.solwhalelabs.phonescanner.engine.UserCaCertInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ScannerEngineTest {

    private val sampleIndicators = listOf(
        IndicatorRule(
            id = "spy-001",
            family = "mSpy",
            matchType = MatchType.EXACT,
            pattern = "com.mspy.client",
            source = "AssoEchap / Coalition Against Stalkerware"
        ),
        IndicatorRule(
            id = "spy-002",
            family = "iSpyoo",
            matchType = MatchType.EXACT,
            pattern = "com.ispyoo",
            source = "AssoEchap / Coalition Against Stalkerware"
        )
    )

    private val engine = ScannerEngine(sampleIndicators)

    @Test
    fun samsungGalaxyWearableFromOmcAgentIsClean() {
        val wearable = InstalledAppInfo(
            appName = "Galaxy Wearable",
            packageName = "com.samsung.android.app.watchmanager",
            versionName = "2.2.59",
            installerPackage = "com.samsung.android.app.omcagent",
            isSystemApp = false,
            requestedPermissions = setOf(
                "android.permission.SYSTEM_ALERT_WINDOW",
                "android.permission.READ_CONTACTS",
                "android.permission.ACCESS_FINE_LOCATION",
                "android.permission.RECORD_AUDIO"
            )
        )

        val result = engine.evaluateApp(wearable)
        assertFalse("Galaxy Wearable must not be flagged", result.isFlagged)
        assertFalse(result.isSideloaded)
        assertFalse(result.hasThreat)
        assertFalse(result.hasReview)
        assertEquals("Samsung official", result.installerLabel)
    }

    @Test
    fun huaweiAiLifeFromSamsungGalaxyStoreIsClean() {
        val aiLife = InstalledAppInfo(
            appName = "AI Life",
            packageName = "com.huawei.smarthome",
            versionName = "14.0.4",
            installerPackage = "com.sec.android.app.samsungapps",
            isSystemApp = false,
            requestedPermissions = setOf(
                "android.permission.SYSTEM_ALERT_WINDOW",
                "android.permission.ACCESS_FINE_LOCATION",
                "android.permission.CAMERA",
                "android.permission.RECORD_AUDIO"
            )
        )

        val result = engine.evaluateApp(aiLife)
        assertFalse("AI Life from Samsung Galaxy Store must not be flagged", result.isFlagged)
        assertFalse(result.isSideloaded)
        assertFalse(result.hasThreat)
        assertFalse(result.hasReview)
        assertEquals("Samsung Galaxy Store", result.installerLabel)
    }

    @Test
    fun systemAppWithOverlayAndContactsIsCleanUnlessKnownIndicator() {
        val sysApp = InstalledAppInfo(
            appName = "OEM Companion",
            packageName = "com.oem.companion",
            versionName = "1.0",
            installerPackage = null,
            isSystemApp = true,
            requestedPermissions = setOf(
                "android.permission.SYSTEM_ALERT_WINDOW",
                "android.permission.READ_CONTACTS",
                "android.permission.READ_SMS"
            )
        )
        val cleanResult = engine.evaluateApp(sysApp)
        assertFalse(cleanResult.isFlagged)
        assertFalse(cleanResult.isSideloaded)

        // Preinstalled known stalkerware indicator MUST still be caught as THREAT
        val poisonedSysApp = sysApp.copy(packageName = "com.mspy.client")
        val threatResult = engine.evaluateApp(poisonedSysApp)
        assertTrue(threatResult.hasThreat)
        assertTrue(threatResult.hasKnownIndicator)
        assertFalse(threatResult.isSideloaded)
    }

    @Test
    fun manualPackageInstallerNonSystemAppIsFlaggedSideloaded() {
        val manualApk = InstalledAppInfo(
            appName = "Custom Tool",
            packageName = "com.unknown.customtool",
            versionName = "1.0",
            installerPackage = "com.google.android.packageinstaller",
            isSystemApp = false,
            requestedPermissions = setOf("android.permission.VIBRATE")
        )

        val result = engine.evaluateApp(manualApk)
        assertTrue(result.isFlagged)
        assertTrue(result.isSideloaded)
        assertFalse(result.hasThreat)
        assertFalse(result.hasReview)
        assertEquals(FlagCategory.SIDELOADED, result.primaryCategory)
        assertEquals("Manual APK install", result.installerLabel)
    }

    @Test
    fun accessibilityOverlayAndReadSmsIsFlaggedThreat() {
        val spyApp = InstalledAppInfo(
            appName = "System Update Helper",
            packageName = "com.shady.helper",
            versionName = "1.0",
            installerPackage = ScannerEngine.PLAY_STORE_INSTALLER,
            isSystemApp = false,
            requestedPermissions = setOf(
                "android.permission.BIND_ACCESSIBILITY_SERVICE",
                "android.permission.SYSTEM_ALERT_WINDOW",
                "android.permission.READ_SMS"
            ),
            declaresAccessibilityService = true
        )

        val result = engine.evaluateApp(spyApp)
        assertTrue(result.hasThreat)
        assertEquals(FlagCategory.THREAT, result.primaryCategory)
    }

    @Test
    fun hiddenLauncherlessSideloadedAppWithMicIsThreat() {
        val hiddenApp = InstalledAppInfo(
            appName = "Sync Service",
            packageName = "com.stealth.sync",
            versionName = "1.0",
            installerPackage = "com.android.packageinstaller",
            isSystemApp = false,
            requestedPermissions = setOf("android.permission.RECORD_AUDIO"),
            hasLauncherIcon = false
        )

        val result = engine.evaluateApp(hiddenApp)
        assertTrue(result.hasThreat)
        assertTrue(result.isSideloaded)
    }

    @Test
    fun debugSignedUserAppIsFlaggedThreat() {
        val debugApp = InstalledAppInfo(
            appName = "Dev Build",
            packageName = "com.example.devbuild",
            versionName = "0.1",
            installerPackage = ScannerEngine.PLAY_STORE_INSTALLER,
            isSystemApp = false,
            requestedPermissions = emptySet(),
            signingCert = SigningCertInfo(
                sha256 = "AA:BB:CC",
                subjectDn = "CN=Android Debug,O=Android,C=US",
                issuerDn = "CN=Android Debug,O=Android,C=US",
                notAfterEpochMs = Long.MAX_VALUE,
                isDebugSigned = true,
                isExpired = false
            )
        )

        val result = engine.evaluateApp(debugApp)
        assertTrue(result.hasThreat)
        assertTrue(result.flags.any { it.title.contains("Debug-signed") })
    }

    @Test
    fun privacyHubGroupsNonSystemAppsAccurately() {
        val apps = listOf(
            InstalledAppInfo(
                appName = "Photo App",
                packageName = "com.example.photo",
                versionName = "1.0",
                installerPackage = ScannerEngine.PLAY_STORE_INSTALLER,
                isSystemApp = false,
                requestedPermissions = setOf(
                    "android.permission.CAMERA",
                    "android.permission.ACCESS_BACKGROUND_LOCATION"
                )
            ),
            InstalledAppInfo(
                appName = "System Camera",
                packageName = "com.android.camera",
                versionName = "1.0",
                installerPackage = null,
                isSystemApp = true,
                requestedPermissions = setOf("android.permission.CAMERA")
            )
        )

        val categories = engine.buildPrivacyCategories(apps)
        val cameraCat = categories.first { it.id == "camera" }
        val bgLocCat = categories.first { it.id == "bg_location" }
        assertEquals(1, cameraCat.apps.size)
        assertEquals("com.example.photo", cameraCat.apps.first().packageName)
        assertEquals(1, bgLocCat.apps.size)
    }

    @Test
    fun deviceForensicsEvaluatorFlagsRogueCaProxyRootAndStalePatch() {
        val raw = RawDeviceTelemetry(
            selinuxMode = "Permissive",
            bootState = "orange",
            roDebuggable = "1",
            roSecure = "0",
            buildTags = "test-keys",
            securityPatchDate = "2026-01-01",
            rootArtifacts = listOf("Magisk"),
            instrumentationArtifacts = listOf("Frida runtime"),
            isDeviceSecure = false,
            adbEnabled = true,
            devOptionsEnabled = true,
            userCaCerts = listOf(
                UserCaCertInfo("user:1234", "MITM Proxy CA", "MITM Proxy CA", "2028-01-01")
            ),
            mdmOwners = listOf("com.corp.mdm (Device Owner)"),
            httpProxyHost = "192.168.1.99",
            httpProxyPort = 8080,
            encryptedDnsMode = "off",
            encryptedDnsSpecifier = null,
            vpnActive = false,
            hijackSurfaces = HijackSurfaceSummary(
                activeAccessibility = listOf("Unknown Service"),
                activeNotificationListeners = listOf("Notif Reader"),
                activeDeviceAdmins = listOf("Admin App"),
                thirdPartyKeyboards = listOf("Custom Keyboard"),
                defaultSmsApp = "Messages",
                defaultDialerApp = "Phone",
                mockLocationApps = listOf("Fake GPS")
            )
        )

        val report = DeviceForensicsEvaluator.evaluate(raw, today = LocalDate.of(2026, 12, 23))

        assertTrue(report.deviceAlertCount >= 5)
        assertEquals(1, report.networkAlertCount)
        assertEquals(1, report.networkWarnCount)
        assertEquals(CheckStatus.ALERT, report.osChecks.first { it.id == "selinux" }.status)
        assertEquals(CheckStatus.ALERT, report.osChecks.first { it.id == "boot_integrity" }.status)
        assertEquals(CheckStatus.ALERT, report.osChecks.first { it.id == "root_tamper" }.status)
        assertEquals(CheckStatus.ALERT, report.osChecks.first { it.id == "security_patch" }.status)
        assertEquals(CheckStatus.ALERT, report.hardeningChecks.first { it.id == "user_ca_certs" }.status)
        assertEquals(CheckStatus.ALERT, report.networkChecks.first { it.id == "http_proxy" }.status)
        assertEquals(CheckStatus.WARN, report.networkChecks.first { it.id == "encrypted_dns" }.status)
    }

    @Test
    fun deviceForensicsEvaluatorPassesCleanHardenedDevice() {
        val raw = RawDeviceTelemetry(
            selinuxMode = "Enforcing",
            bootState = "green",
            roDebuggable = "0",
            roSecure = "1",
            buildTags = "release-keys",
            securityPatchDate = "2026-12-05",
            rootArtifacts = emptyList(),
            instrumentationArtifacts = emptyList(),
            isDeviceSecure = true,
            adbEnabled = false,
            devOptionsEnabled = false,
            userCaCerts = emptyList(),
            mdmOwners = emptyList(),
            httpProxyHost = null,
            httpProxyPort = -1,
            encryptedDnsMode = "opportunistic",
            encryptedDnsSpecifier = null,
            vpnActive = false,
            hijackSurfaces = HijackSurfaceSummary(
                activeAccessibility = emptyList(),
                activeNotificationListeners = emptyList(),
                activeDeviceAdmins = emptyList(),
                thirdPartyKeyboards = emptyList(),
                defaultSmsApp = "Messages",
                defaultDialerApp = "Phone",
                mockLocationApps = emptyList()
            )
        )

        val report = DeviceForensicsEvaluator.evaluate(raw, today = LocalDate.of(2026, 12, 23))

        assertEquals(0, report.deviceAlertCount)
        assertEquals(0, report.deviceWarnCount)
        assertEquals(0, report.networkAlertCount)
        assertEquals(0, report.networkWarnCount)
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
        assertEquals(1, report.threatCount)
        assertEquals(1, report.sideloadedCount)
        assertEquals(1, report.flaggedApps.size)
    }
}

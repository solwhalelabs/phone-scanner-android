package com.solwhalelabs.phonescanner.engine

enum class MatchType {
    EXACT,
    PREFIX
}

data class IndicatorRule(
    val id: String,
    val family: String,
    val matchType: MatchType,
    val pattern: String,
    val source: String
)

enum class FlagCategory(val priority: Int) {
    THREAT(0),
    REVIEW(1),
    SIDELOADED(2)
}

data class AppFlag(
    val category: FlagCategory,
    val title: String,
    val detail: String,
    val isKnownIndicator: Boolean = false
)

data class SigningCertInfo(
    val sha256: String,
    val subjectDn: String,
    val issuerDn: String,
    val notAfterEpochMs: Long,
    val isDebugSigned: Boolean,
    val isExpired: Boolean
)

data class InstalledAppInfo(
    val appName: String,
    val packageName: String,
    val versionName: String,
    val installerPackage: String?,
    val isSystemApp: Boolean,
    val requestedPermissions: Set<String>,
    val declaresAccessibilityService: Boolean = false,
    val isActiveAccessibilityService: Boolean = false,
    val declaresDeviceAdmin: Boolean = false,
    val isActiveDeviceAdmin: Boolean = false,
    val isActiveNotificationListener: Boolean = false,
    val hasLauncherIcon: Boolean = true,
    val isIgnoringBatteryOptimizations: Boolean = false,
    val usesCleartextTraffic: Boolean = false,
    val exportedComponentCount: Int = 0,
    val versionCode: Long = 0L,
    val targetSdk: Int = 0,
    val signingCert: SigningCertInfo? = null
)

data class ScannedAppResult(
    val app: InstalledAppInfo,
    val isSideloaded: Boolean,
    val installerLabel: String,
    val flags: List<AppFlag>,
    val dangerousPermissions: List<String> = emptyList()
) {
    val hasThreat: Boolean
        get() = flags.any { it.category == FlagCategory.THREAT }

    val hasReview: Boolean
        get() = flags.any { it.category == FlagCategory.REVIEW }

    val hasKnownIndicator: Boolean
        get() = flags.any { it.isKnownIndicator }

    val primaryCategory: FlagCategory?
        get() = flags.minByOrNull { it.category.priority }?.category

    val primaryReason: String
        get() = flags.minByOrNull { it.category.priority }?.title.orEmpty()

    val isFlagged: Boolean
        get() = flags.isNotEmpty()

    val highestPriority: Int
        get() = flags.minOfOrNull { it.category.priority } ?: Int.MAX_VALUE
}

data class ScanReport(
    val totalAppsScanned: Int,
    val threatCount: Int,
    val reviewCount: Int,
    val sideloadedCount: Int,
    val knownIndicatorCount: Int,
    val flaggedApps: List<ScannedAppResult>,
    val allApps: List<ScannedAppResult>
)

enum class CheckStatus(val priority: Int) {
    ALERT(0),
    WARN(1),
    INFO(2),
    PASS(3)
}

enum class SettingsTarget {
    NONE,
    SECURITY,
    DEVELOPER,
    WIRELESS,
    DEVICE_INFO,
    ACCESSIBILITY,
    NOTIFICATION_LISTENER,
    INPUT_METHOD,
    DEFAULT_APPS,
    TRUSTED_CREDENTIALS
}

data class DeviceCheckItem(
    val id: String,
    val group: String,
    val title: String,
    val value: String,
    val detail: String,
    val status: CheckStatus,
    val settingsTarget: SettingsTarget = SettingsTarget.NONE
)

data class UserCaCertInfo(
    val alias: String,
    val subjectCn: String,
    val issuerCn: String,
    val notAfterFormatted: String
)

data class HijackSurfaceSummary(
    val activeAccessibility: List<String>,
    val activeNotificationListeners: List<String>,
    val activeDeviceAdmins: List<String>,
    val thirdPartyKeyboards: List<String>,
    val defaultSmsApp: String?,
    val defaultDialerApp: String?,
    val mockLocationApps: List<String>
)

data class DeviceSecurityReport(
    val osChecks: List<DeviceCheckItem>,
    val hardeningChecks: List<DeviceCheckItem>,
    val networkChecks: List<DeviceCheckItem>,
    val hijackChecks: List<DeviceCheckItem>,
    val userCaCerts: List<UserCaCertInfo>,
    val hijackSurfaces: HijackSurfaceSummary
) {
    val allDeviceChecks: List<DeviceCheckItem>
        get() = osChecks + hardeningChecks + hijackChecks

    val deviceAlertCount: Int
        get() = allDeviceChecks.count { it.status == CheckStatus.ALERT }

    val deviceWarnCount: Int
        get() = allDeviceChecks.count { it.status == CheckStatus.WARN }

    val networkAlertCount: Int
        get() = networkChecks.count { it.status == CheckStatus.ALERT }

    val networkWarnCount: Int
        get() = networkChecks.count { it.status == CheckStatus.WARN }
}

data class PrivacyCategory(
    val id: String,
    val title: String,
    val subtitle: String,
    val apps: List<InstalledAppInfo>
)

data class DownloadedApkItem(
    val fileName: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val sha256: String
)

data class DownloadsSweepResult(
    val readable: Boolean,
    val items: List<DownloadedApkItem>,
    val note: String
)

data class FullScanSnapshot(
    val timestampMs: Long,
    val appReport: ScanReport,
    val deviceReport: DeviceSecurityReport,
    val privacyCategories: List<PrivacyCategory>,
    val downloadsSweep: DownloadsSweepResult
) {
    val totalThreatCount: Int
        get() = appReport.threatCount + deviceReport.deviceAlertCount + deviceReport.networkAlertCount

    val totalReviewCount: Int
        get() = appReport.reviewCount + deviceReport.deviceWarnCount + deviceReport.networkWarnCount
}

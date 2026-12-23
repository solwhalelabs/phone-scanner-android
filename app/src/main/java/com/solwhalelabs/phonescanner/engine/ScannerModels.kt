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
    KNOWN_INDICATOR(0),
    HIGH_RISK_COMBO(1),
    SIDELOADED(2)
}

data class AppFlag(
    val category: FlagCategory,
    val title: String,
    val detail: String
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
    val isActiveDeviceAdmin: Boolean = false
)

data class ScannedAppResult(
    val app: InstalledAppInfo,
    val isSideloaded: Boolean,
    val installerLabel: String,
    val flags: List<AppFlag>
) {
    val hasKnownIndicator: Boolean
        get() = flags.any { it.category == FlagCategory.KNOWN_INDICATOR }

    val hasHighRiskCombo: Boolean
        get() = flags.any { it.category == FlagCategory.HIGH_RISK_COMBO }

    val isFlagged: Boolean
        get() = flags.isNotEmpty()

    val highestPriority: Int
        get() = flags.minOfOrNull { it.category.priority } ?: Int.MAX_VALUE
}

data class ScanReport(
    val totalAppsScanned: Int,
    val sideloadedCount: Int,
    val highRiskComboCount: Int,
    val knownIndicatorCount: Int,
    val flaggedApps: List<ScannedAppResult>,
    val allApps: List<ScannedAppResult>
)

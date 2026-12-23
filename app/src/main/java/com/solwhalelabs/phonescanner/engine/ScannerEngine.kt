package com.solwhalelabs.phonescanner.engine

class ScannerEngine(
    private val indicators: List<IndicatorRule>,
    private val selfPackageName: String = "com.solwhalelabs.phonescanner"
) {

    companion object {
        const val PLAY_STORE_INSTALLER = "com.android.vending"

        private const val PERM_BIND_ACCESSIBILITY = "android.permission.BIND_ACCESSIBILITY_SERVICE"
        private const val PERM_BIND_DEVICE_ADMIN = "android.permission.BIND_DEVICE_ADMIN"
        private const val PERM_OVERLAY = "android.permission.SYSTEM_ALERT_WINDOW"

        private val SMS_PERMISSIONS = setOf(
            "android.permission.READ_SMS",
            "android.permission.RECEIVE_SMS",
            "android.permission.SEND_SMS"
        )

        private val CALL_LOG_PERMISSIONS = setOf(
            "android.permission.READ_CALL_LOG",
            "android.permission.PROCESS_OUTGOING_CALLS"
        )

        private val CONTACTS_PERMISSIONS = setOf(
            "android.permission.READ_CONTACTS"
        )

        private val LOCATION_PERMISSIONS = setOf(
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_BACKGROUND_LOCATION"
        )

        private val MIC_CAMERA_PERMISSIONS = setOf(
            "android.permission.RECORD_AUDIO",
            "android.permission.CAMERA"
        )
    }

    fun scan(apps: List<InstalledAppInfo>): ScanReport {
        val results = apps.map { evaluateApp(it) }
        val flagged = results
            .filter { it.isFlagged }
            .sortedWith(
                compareBy<ScannedAppResult> { it.highestPriority }
                    .thenBy { it.app.appName.lowercase() }
            )

        return ScanReport(
            totalAppsScanned = results.size,
            sideloadedCount = results.count { it.isSideloaded },
            highRiskComboCount = results.count { it.hasHighRiskCombo },
            knownIndicatorCount = results.count { it.hasKnownIndicator },
            flaggedApps = flagged,
            allApps = results
        )
    }

    fun evaluateApp(app: InstalledAppInfo): ScannedAppResult {
        val flags = mutableListOf<AppFlag>()
        val isSelf = app.packageName == selfPackageName

        // 1. Known stalkerware / commercial spyware package indicator match
        val matchedIndicator = matchIndicator(app.packageName)
        if (matchedIndicator != null) {
            flags.add(
                AppFlag(
                    category = FlagCategory.KNOWN_INDICATOR,
                    title = "Known indicator: ${matchedIndicator.family}",
                    detail = "Package matches ${matchedIndicator.pattern} (${matchedIndicator.source})."
                )
            )
        }

        // 2. Sideloaded / non-Play-Store user app check
        val isSideloaded = !app.isSystemApp && !isSelf && app.installerPackage != PLAY_STORE_INSTALLER
        val installerLabel = formatInstallerLabel(app.installerPackage, app.isSystemApp)
        if (isSideloaded) {
            flags.add(
                AppFlag(
                    category = FlagCategory.SIDELOADED,
                    title = "Sideloaded (non-Play Store)",
                    detail = "Installed via $installerLabel rather than Google Play Store."
                )
            )
        }

        // 3. High-risk spyware / stalkerware permission combos (user apps only)
        if (!app.isSystemApp && !isSelf) {
            flags.addAll(evaluatePermissionCombos(app))
        }

        return ScannedAppResult(
            app = app,
            isSideloaded = isSideloaded,
            installerLabel = installerLabel,
            flags = flags
        )
    }

    private fun matchIndicator(packageName: String): IndicatorRule? {
        val pkg = packageName.lowercase()
        return indicators.firstOrNull { rule ->
            when (rule.matchType) {
                MatchType.EXACT -> pkg == rule.pattern
                MatchType.PREFIX -> {
                    val trimmed = rule.pattern.removeSuffix(".")
                    pkg == trimmed || pkg.startsWith(rule.pattern)
                }
            }
        }
    }

    private fun evaluatePermissionCombos(app: InstalledAppInfo): List<AppFlag> {
        val perms = app.requestedPermissions
        val comboFlags = mutableListOf<AppFlag>()

        val hasAccessibility = app.isActiveAccessibilityService ||
            app.declaresAccessibilityService ||
            perms.contains(PERM_BIND_ACCESSIBILITY)

        val hasDeviceAdmin = app.isActiveDeviceAdmin ||
            app.declaresDeviceAdmin ||
            perms.contains(PERM_BIND_DEVICE_ADMIN)

        val hasOverlay = perms.contains(PERM_OVERLAY)
        val hasSms = perms.any { it in SMS_PERMISSIONS }
        val hasCallLog = perms.any { it in CALL_LOG_PERMISSIONS }
        val hasContacts = perms.any { it in CONTACTS_PERMISSIONS }
        val hasLocation = perms.any { it in LOCATION_PERMISSIONS }
        val hasMicCamera = perms.any { it in MIC_CAMERA_PERMISSIONS }

        val sensitiveLabels = mutableListOf<String>().apply {
            if (hasOverlay) add("Screen Overlay")
            if (hasSms) add("SMS")
            if (hasCallLog) add("Call Log")
            if (hasContacts) add("Contacts")
            if (hasLocation) add("Location")
            if (hasMicCamera) add("Mic/Camera")
        }

        // Combo A: Accessibility Service + Overlay or surveillance permissions
        if (hasAccessibility && (hasOverlay || hasSms || hasCallLog || hasLocation || hasMicCamera)) {
            val stateNote = if (app.isActiveAccessibilityService) "Active Accessibility Service" else "Accessibility Service"
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.HIGH_RISK_COMBO,
                    title = "$stateNote + high-risk permissions",
                    detail = "Combines Accessibility control with ${sensitiveLabels.joinToString(", ")}."
                )
            )
        }

        // Combo B: Device Admin + surveillance or overlay permissions
        if (hasDeviceAdmin && (hasSms || hasCallLog || hasLocation || hasOverlay || hasAccessibility)) {
            val stateNote = if (app.isActiveDeviceAdmin) "Active Device Admin" else "Device Admin"
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.HIGH_RISK_COMBO,
                    title = "$stateNote + sensitive access",
                    detail = "Combines Device Admin privileges with ${sensitiveLabels.joinToString(", ")}."
                )
            )
        }

        // Combo C: Screen Overlay + 2 or more sensitive data categories (if not already caught by Accessibility)
        val dataCategoriesCount = listOf(hasSms, hasCallLog, hasContacts, hasLocation, hasMicCamera).count { it }
        if (hasOverlay && dataCategoriesCount >= 2 && !hasAccessibility) {
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.HIGH_RISK_COMBO,
                    title = "Screen Overlay + sensitive data combo",
                    detail = "Can draw over other apps alongside ${sensitiveLabels.filter { it != "Screen Overlay" }.joinToString(", ")}."
                )
            )
        }

        // Combo D: SMS + Call Log + (Location or Mic/Camera) surveillance cluster
        if (hasSms && hasCallLog && (hasLocation || hasMicCamera) && comboFlags.isEmpty()) {
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.HIGH_RISK_COMBO,
                    title = "Communications + tracking permission combo",
                    detail = "Requests ${sensitiveLabels.joinToString(", ")}."
                )
            )
        }

        return comboFlags
    }

    private fun formatInstallerLabel(installerPackage: String?, isSystemApp: Boolean): String {
        if (isSystemApp && installerPackage.isNullOrBlank()) {
            return "System Preinstall"
        }
        return when (installerPackage) {
            null, "" -> "Unknown / Direct APK"
            PLAY_STORE_INSTALLER -> "Google Play Store"
            "com.google.android.packageinstaller",
            "com.android.packageinstaller" -> "Package Installer (APK)"
            "com.android.shell" -> "ADB / Shell"
            "com.sec.android.app.samsungapps" -> "Samsung Galaxy Store"
            "com.amazon.venezia" -> "Amazon Appstore"
            "org.fdroid.fdroid" -> "F-Droid"
            else -> installerPackage
        }
    }
}

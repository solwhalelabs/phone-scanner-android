package com.solwhalelabs.phonescanner.engine

class ScannerEngine(
    private val indicators: List<IndicatorRule>,
    private val selfPackageName: String = "com.solwhalelabs.phonescanner"
) {

    private val exactIndicatorMap: Map<String, IndicatorRule> =
        indicators.associateBy { it.pattern.lowercase() }

    companion object {
        const val PLAY_STORE_INSTALLER = "com.android.vending"

        val TRUSTED_INSTALLERS: Set<String> = setOf(
            // Google Play & setup
            PLAY_STORE_INSTALLER,
            "com.google.android.setupwizard",
            "com.android.managedprovisioning",
            // Samsung Galaxy Store & official Samsung preinstall/migration tools
            "com.sec.android.app.samsungapps",
            "com.samsung.android.app.omcagent",
            "com.sec.android.preloadinstaller",
            "com.samsung.android.scloud",
            "com.samsung.android.smartswitchassistant",
            "com.sec.android.app.setupwizard",
            "com.samsung.android.app.spage",
            "com.samsung.android.app.updatecenter",
            "com.ws.dm",
            "com.wssyncmldm",
            // Xiaomi
            "com.xiaomi.mipicks",
            "com.xiaomi.discover",
            // Huawei / Honor
            "com.huawei.appmarket",
            "com.hihonor.appmarket",
            // OPPO / OnePlus / Realme
            "com.heytap.market",
            "com.oppo.market",
            "com.oneplus.market",
            "com.nearme.gamecenter",
            // Vivo
            "com.vivo.appstore",
            // Amazon
            "com.amazon.venezia",
            // Motorola / carrier OTA
            "com.motorola.ccc.ota"
        )

        private val MANUAL_INSTALLERS: Set<String> = setOf(
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller"
        )

        private val TRUSTED_OEM_PACKAGE_PREFIXES: List<String> = listOf(
            "com.samsung.",
            "com.sec.",
            "com.google.android.",
            "com.oneplus.",
            "com.oppo."
        )

        private val TRUSTED_OEM_COMPANION_PACKAGES: Set<String> = setOf(
            "com.huawei.smarthome",
            "com.huawei.health",
            "com.mi.health"
        )

        const val PERM_BIND_ACCESSIBILITY = "android.permission.BIND_ACCESSIBILITY_SERVICE"
        const val PERM_BIND_DEVICE_ADMIN = "android.permission.BIND_DEVICE_ADMIN"
        const val PERM_OVERLAY = "android.permission.SYSTEM_ALERT_WINDOW"
        const val PERM_RECORD_AUDIO = "android.permission.RECORD_AUDIO"
        const val PERM_CAMERA = "android.permission.CAMERA"
        const val PERM_BOOT_COMPLETED = "android.permission.RECEIVE_BOOT_COMPLETED"
        const val PERM_INSTALL_PACKAGES = "android.permission.REQUEST_INSTALL_PACKAGES"
        const val PERM_BACKGROUND_LOCATION = "android.permission.ACCESS_BACKGROUND_LOCATION"
        const val PERM_READ_CONTACTS = "android.permission.READ_CONTACTS"

        val SMS_PERMISSIONS = setOf(
            "android.permission.READ_SMS",
            "android.permission.RECEIVE_SMS",
            "android.permission.SEND_SMS"
        )

        val CALL_LOG_PERMISSIONS = setOf(
            "android.permission.READ_CALL_LOG",
            "android.permission.PROCESS_OUTGOING_CALLS"
        )

        val LOCATION_PERMISSIONS = setOf(
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            PERM_BACKGROUND_LOCATION
        )

        private val DANGEROUS_PERMISSION_LABELS: Map<String, String> = mapOf(
            PERM_BIND_ACCESSIBILITY to "Accessibility",
            PERM_BIND_DEVICE_ADMIN to "Device Admin",
            PERM_OVERLAY to "Screen Overlay",
            "android.permission.READ_SMS" to "Read SMS",
            "android.permission.RECEIVE_SMS" to "Receive SMS",
            "android.permission.SEND_SMS" to "Send SMS",
            "android.permission.READ_CALL_LOG" to "Call Logs",
            "android.permission.PROCESS_OUTGOING_CALLS" to "Outgoing Calls",
            "android.permission.ACCESS_FINE_LOCATION" to "Precise Location",
            PERM_BACKGROUND_LOCATION to "Background Location",
            PERM_RECORD_AUDIO to "Microphone",
            PERM_CAMERA to "Camera",
            PERM_READ_CONTACTS to "Contacts",
            PERM_INSTALL_PACKAGES to "Install APKs",
            PERM_BOOT_COMPLETED to "Run at Boot"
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
            threatCount = results.count { it.hasThreat },
            reviewCount = results.count { it.hasReview },
            sideloadedCount = results.count { it.isSideloaded },
            knownIndicatorCount = results.count { it.hasKnownIndicator },
            flaggedApps = flagged,
            allApps = results
        )
    }

    fun evaluateApp(app: InstalledAppInfo): ScannedAppResult {
        val flags = mutableListOf<AppFlag>()
        val isSelf = app.packageName == selfPackageName

        // 1. Known spyware / stalkerware indicator check (applies to ALL apps, including system & OEM)
        val matchedIndicator = matchIndicator(app.packageName)
        if (matchedIndicator != null) {
            flags.add(
                AppFlag(
                    category = FlagCategory.THREAT,
                    title = "Known spyware: ${matchedIndicator.family}",
                    detail = "Exact package match in ${matchedIndicator.source}.",
                    isKnownIndicator = true
                )
            )
        }

        // 2. Strict sideloaded check (non-system user apps outside official stores & OEM channels)
        val installer = app.installerPackage?.trim().takeUnless { it.isNullOrEmpty() }
        val isSideloaded = !app.isSystemApp && !isSelf && (installer == null || installer !in TRUSTED_INSTALLERS)
        val installerLabel = formatInstallerLabel(installer, app.isSystemApp)

        // 3. Signing certificate forensics (non-system user apps)
        if (!app.isSystemApp && !isSelf) {
            val cert = app.signingCert
            if (cert != null) {
                if (cert.isDebugSigned) {
                    flags.add(
                        AppFlag(
                            category = FlagCategory.THREAT,
                            title = "Debug-signed app",
                            detail = "Signed with Android Debug certificate (${cert.subjectDn}) instead of a release key."
                        )
                    )
                } else if (cert.isExpired && !isTrustedOemPackage(app.packageName)) {
                    flags.add(
                        AppFlag(
                            category = FlagCategory.REVIEW,
                            title = "Expired signing certificate",
                            detail = "The app's APK signing certificate has expired."
                        )
                    )
                }
            }
        }

        // 4. Deep permission, stealth & persistence checks (non-system, non-OEM-trusted user apps)
        if (!app.isSystemApp && !isSelf && !isTrustedOemPackage(app.packageName)) {
            flags.addAll(evaluatePermissionAndStealth(app, isSideloaded))
        }

        if (isSideloaded) {
            flags.add(
                AppFlag(
                    category = FlagCategory.SIDELOADED,
                    title = if (installer in MANUAL_INSTALLERS) "Manual APK install" else "Installed outside official stores",
                    detail = "Installed via $installerLabel."
                )
            )
        }

        val dangerousPerms = extractDangerousPermissionLabels(app)

        return ScannedAppResult(
            app = app,
            isSideloaded = isSideloaded,
            installerLabel = installerLabel,
            flags = flags,
            dangerousPermissions = dangerousPerms
        )
    }

    fun buildPrivacyCategories(apps: List<InstalledAppInfo>): List<PrivacyCategory> {
        val userApps = apps
            .filter { !it.isSystemApp && it.packageName != selfPackageName }
            .sortedBy { it.appName.lowercase() }

        return listOf(
            PrivacyCategory(
                id = "camera",
                title = "Camera",
                subtitle = "Apps requesting camera capture",
                apps = userApps.filter { PERM_CAMERA in it.requestedPermissions }
            ),
            PrivacyCategory(
                id = "microphone",
                title = "Microphone",
                subtitle = "Apps requesting audio recording",
                apps = userApps.filter { PERM_RECORD_AUDIO in it.requestedPermissions }
            ),
            PrivacyCategory(
                id = "bg_location",
                title = "Background Location",
                subtitle = "Apps requesting always-on location",
                apps = userApps.filter { PERM_BACKGROUND_LOCATION in it.requestedPermissions }
            ),
            PrivacyCategory(
                id = "location",
                title = "Location",
                subtitle = "Apps requesting GPS or network location",
                apps = userApps.filter { app -> app.requestedPermissions.any { it in LOCATION_PERMISSIONS } }
            ),
            PrivacyCategory(
                id = "sms",
                title = "SMS Messages",
                subtitle = "Apps requesting SMS read or send access",
                apps = userApps.filter { app -> app.requestedPermissions.any { it in SMS_PERMISSIONS } }
            ),
            PrivacyCategory(
                id = "call_logs",
                title = "Call Logs",
                subtitle = "Apps requesting call history access",
                apps = userApps.filter { app -> app.requestedPermissions.any { it in CALL_LOG_PERMISSIONS } }
            ),
            PrivacyCategory(
                id = "contacts",
                title = "Contacts",
                subtitle = "Apps requesting address book access",
                apps = userApps.filter { PERM_READ_CONTACTS in it.requestedPermissions }
            ),
            PrivacyCategory(
                id = "accessibility",
                title = "Accessibility",
                subtitle = "Apps declaring or running Accessibility control",
                apps = userApps.filter {
                    it.isActiveAccessibilityService ||
                        it.declaresAccessibilityService ||
                        PERM_BIND_ACCESSIBILITY in it.requestedPermissions
                }
            ),
            PrivacyCategory(
                id = "notifications",
                title = "Notification Access",
                subtitle = "Apps actively reading incoming notifications",
                apps = userApps.filter { it.isActiveNotificationListener }
            ),
            PrivacyCategory(
                id = "install_unknown",
                title = "Install Unknown Apps",
                subtitle = "Apps able to trigger APK installs",
                apps = userApps.filter { PERM_INSTALL_PACKAGES in it.requestedPermissions }
            )
        )
    }

    private fun matchIndicator(packageName: String): IndicatorRule? {
        return exactIndicatorMap[packageName.lowercase()]
    }

    fun isTrustedOemPackage(packageName: String): Boolean {
        val lower = packageName.lowercase()
        if (lower in TRUSTED_OEM_COMPANION_PACKAGES) return true
        return TRUSTED_OEM_PACKAGE_PREFIXES.any { lower.startsWith(it) }
    }

    private fun evaluatePermissionAndStealth(app: InstalledAppInfo, isSideloaded: Boolean): List<AppFlag> {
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
        val hasLocation = perms.any { it in LOCATION_PERMISSIONS }
        val hasMic = perms.contains(PERM_RECORD_AUDIO)
        val hasCamera = perms.contains(PERM_CAMERA)
        val hasBoot = perms.contains(PERM_BOOT_COMPLETED)
        val hasInstallPkgs = perms.contains(PERM_INSTALL_PACKAGES)
        val hasSensitiveData = hasSms || hasCallLog || hasMic || hasLocation

        val sensitiveLabels = mutableListOf<String>().apply {
            if (hasSms) add("SMS")
            if (hasCallLog) add("Call Log")
            if (hasMic) add("Microphone")
            if (hasLocation) add("Location")
            if (hasCamera) add("Camera")
        }

        // THREAT A: Accessibility + Screen Overlay + Sensitive Data
        if (hasAccessibility && hasOverlay && hasSensitiveData) {
            val stateNote = if (app.isActiveAccessibilityService) "Active Accessibility" else "Accessibility"
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.THREAT,
                    title = "$stateNote + overlay + sensitive access",
                    detail = "Combines Accessibility control and screen overlay with ${sensitiveLabels.joinToString(", ")}."
                )
            )
        }

        // THREAT B: Sideloaded + (Device Admin or Hidden/Stealth) + Sensitive Data
        if (isSideloaded && (hasDeviceAdmin || !app.hasLauncherIcon) && hasSensitiveData) {
            val trigger = when {
                app.isActiveDeviceAdmin -> "Sideloaded active Device Admin"
                hasDeviceAdmin -> "Sideloaded Device Admin"
                else -> "Hidden sideloaded app"
            }
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.THREAT,
                    title = "$trigger + sensitive access",
                    detail = "Installed outside official stores with access to ${sensitiveLabels.joinToString(", ")}."
                )
            )
        }

        // THREAT C: Sideloaded Active Notification Listener + SMS/Accessibility/Hidden
        if (isSideloaded && app.isActiveNotificationListener && (hasSms || hasAccessibility || !app.hasLauncherIcon)) {
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.THREAT,
                    title = "Sideloaded notification interceptor",
                    detail = "Actively reads incoming notifications (including 2FA codes) alongside high-risk capabilities."
                )
            )
        }

        if (comboFlags.isNotEmpty()) {
            return comboFlags
        }

        // REVIEW: Hidden launcherless user app
        if (!app.hasLauncherIcon) {
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.REVIEW,
                    title = "Hidden app (no launcher icon)",
                    detail = "User-installed app has no home-screen launcher icon."
                )
            )
        }

        // REVIEW: Active Accessibility Service
        if (app.isActiveAccessibilityService) {
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.REVIEW,
                    title = "Active Accessibility Service",
                    detail = "Currently enabled in Android Accessibility Settings with screen-reading control."
                )
            )
        } else if (hasAccessibility && (hasOverlay || hasSensitiveData)) {
            val parts = buildList {
                if (hasOverlay) add("Screen Overlay")
                addAll(sensitiveLabels)
            }
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.REVIEW,
                    title = "Accessibility + sensitive permissions",
                    detail = "Requests Accessibility access alongside ${parts.joinToString(", ")}."
                )
            )
        }

        // REVIEW: Active Device Admin
        if (app.isActiveDeviceAdmin) {
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.REVIEW,
                    title = "Active Device Admin",
                    detail = "Currently holds Device Administrator privileges, which can block uninstall."
                )
            )
        } else if (hasDeviceAdmin && (hasSensitiveData || hasOverlay)) {
            val parts = buildList {
                if (hasOverlay) add("Screen Overlay")
                addAll(sensitiveLabels)
            }
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.REVIEW,
                    title = "Device Admin + sensitive permissions",
                    detail = "Requests Device Admin alongside ${parts.joinToString(", ")}."
                )
            )
        }

        // REVIEW: Active Notification Listener
        if (app.isActiveNotificationListener) {
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.REVIEW,
                    title = "Active Notification Listener",
                    detail = "Can read all incoming notifications including messages and 2FA codes."
                )
            )
        }

        // REVIEW: Screen Overlay + SMS/Call Log/Mic/Camera
        if (hasOverlay && (hasSms || hasCallLog || hasMic || hasCamera) && comboFlags.isEmpty()) {
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.REVIEW,
                    title = "Screen overlay + sensitive permissions",
                    detail = "Can draw over other apps alongside ${sensitiveLabels.joinToString(", ")}."
                )
            )
        }

        // REVIEW: SMS + Call Log + (Location or Mic/Camera)
        if (hasSms && hasCallLog && (hasLocation || hasMic || hasCamera) && comboFlags.isEmpty()) {
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.REVIEW,
                    title = "Calls, SMS & tracking permissions",
                    detail = "Requests ${sensitiveLabels.joinToString(", ")}."
                )
            )
        }

        // REVIEW: Sideloaded persistence & dropper indicators
        if (isSideloaded && hasInstallPkgs) {
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.REVIEW,
                    title = "Can install other APKs",
                    detail = "Sideloaded app requests REQUEST_INSTALL_PACKAGES (dropper capability)."
                )
            )
        }

        if (isSideloaded && hasBoot) {
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.REVIEW,
                    title = "Starts automatically on boot",
                    detail = "Sideloaded app registers RECEIVE_BOOT_COMPLETED for persistence."
                )
            )
        }

        if (isSideloaded && app.isIgnoringBatteryOptimizations) {
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.REVIEW,
                    title = "Bypasses battery optimization",
                    detail = "Sideloaded app is whitelisted to stay active in the background."
                )
            )
        }

        if (app.usesCleartextTraffic && hasSensitiveData && comboFlags.isEmpty()) {
            comboFlags.add(
                AppFlag(
                    category = FlagCategory.REVIEW,
                    title = "Allows unencrypted HTTP traffic",
                    detail = "Declares usesCleartextTraffic alongside ${sensitiveLabels.joinToString(", ")}."
                )
            )
        }

        return comboFlags
    }

    private fun extractDangerousPermissionLabels(app: InstalledAppInfo): List<String> {
        val labels = linkedSetOf<String>()
        if (app.isActiveAccessibilityService) labels.add("Active Accessibility")
        if (app.isActiveDeviceAdmin) labels.add("Active Device Admin")
        if (app.isActiveNotificationListener) labels.add("Notification Listener")
        for (perm in app.requestedPermissions) {
            DANGEROUS_PERMISSION_LABELS[perm]?.let { labels.add(it) }
        }
        return labels.toList()
    }

    private fun formatInstallerLabel(installerPackage: String?, isSystemApp: Boolean): String {
        if (isSystemApp && installerPackage.isNullOrBlank()) {
            return "System preinstall"
        }
        return when (installerPackage) {
            null, "" -> "Unknown source"
            PLAY_STORE_INSTALLER -> "Google Play"
            "com.sec.android.app.samsungapps" -> "Samsung Galaxy Store"
            "com.samsung.android.app.omcagent",
            "com.sec.android.preloadinstaller",
            "com.samsung.android.scloud",
            "com.samsung.android.smartswitchassistant",
            "com.sec.android.app.setupwizard",
            "com.samsung.android.app.spage",
            "com.samsung.android.app.updatecenter",
            "com.ws.dm",
            "com.wssyncmldm" -> "Samsung official"
            "com.xiaomi.mipicks",
            "com.xiaomi.discover" -> "Xiaomi GetApps"
            "com.huawei.appmarket" -> "Huawei AppGallery"
            "com.hihonor.appmarket" -> "Honor App Market"
            "com.heytap.market",
            "com.oppo.market",
            "com.oneplus.market",
            "com.nearme.gamecenter" -> "OPPO / OnePlus Store"
            "com.vivo.appstore" -> "Vivo App Store"
            "com.amazon.venezia" -> "Amazon Appstore"
            "com.motorola.ccc.ota",
            "com.google.android.setupwizard",
            "com.android.managedprovisioning" -> "Device setup"
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller" -> "Manual APK install"
            "com.android.shell" -> "ADB / Shell"
            "org.fdroid.fdroid" -> "F-Droid"
            else -> installerPackage
        }
    }
}

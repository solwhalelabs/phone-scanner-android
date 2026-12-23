package com.solwhalelabs.phonescanner.engine

import java.time.LocalDate
import java.time.temporal.ChronoUnit

data class RawDeviceTelemetry(
    val selinuxMode: String, // "Enforcing", "Permissive", or "Restricted"
    val bootState: String,   // "green", "yellow", "orange", "red", or ""
    val roDebuggable: String,
    val roSecure: String,
    val buildTags: String,
    val securityPatchDate: String, // YYYY-MM-DD
    val rootArtifacts: List<String>,
    val instrumentationArtifacts: List<String>,
    val isDeviceSecure: Boolean,
    val adbEnabled: Boolean,
    val devOptionsEnabled: Boolean,
    val userCaCerts: List<UserCaCertInfo>,
    val mdmOwners: List<String>,
    val httpProxyHost: String?,
    val httpProxyPort: Int,
    val encryptedDnsMode: String?, // "hostname", "opportunistic", "off", or null
    val encryptedDnsSpecifier: String?,
    val vpnActive: Boolean?,
    val hijackSurfaces: HijackSurfaceSummary
)

object DeviceForensicsEvaluator {

    fun evaluate(raw: RawDeviceTelemetry, today: LocalDate = LocalDate.now()): DeviceSecurityReport {
        val osChecks = mutableListOf<DeviceCheckItem>()
        val hardeningChecks = mutableListOf<DeviceCheckItem>()
        val networkChecks = mutableListOf<DeviceCheckItem>()
        val hijackChecks = mutableListOf<DeviceCheckItem>()

        // 1. SELinux Mode
        when (raw.selinuxMode.lowercase()) {
            "permissive", "disabled" -> osChecks.add(
                DeviceCheckItem(
                    id = "selinux",
                    group = "OS & Boot Integrity",
                    title = "SELinux Policy",
                    value = raw.selinuxMode,
                    detail = "SELinux is not enforcing mandatory access controls. This indicates tampering or root modification.",
                    status = CheckStatus.ALERT,
                    settingsTarget = SettingsTarget.DEVICE_INFO
                )
            )
            "enforcing" -> osChecks.add(
                DeviceCheckItem(
                    id = "selinux",
                    group = "OS & Boot Integrity",
                    title = "SELinux Policy",
                    value = "Enforcing",
                    detail = "Android kernel mandatory access control is active.",
                    status = CheckStatus.PASS
                )
            )
            else -> osChecks.add(
                DeviceCheckItem(
                    id = "selinux",
                    group = "OS & Boot Integrity",
                    title = "SELinux Policy",
                    value = "Protected",
                    detail = "Kernel restricts direct sysfs read, consistent with standard enforcing Android builds.",
                    status = CheckStatus.PASS
                )
            )
        }

        // 2. Boot Integrity & Debug Properties
        val bootLower = raw.bootState.lowercase()
        val debugPropFlag = raw.roDebuggable == "1" || raw.roSecure == "0"
        val testKeysFlag = raw.buildTags.contains("test-keys", ignoreCase = true)
        when {
            bootLower == "orange" || bootLower == "red" || debugPropFlag || testKeysFlag -> {
                val reasons = buildList {
                    if (bootLower == "orange") add("unlocked bootloader")
                    if (bootLower == "red") add("corrupted boot image")
                    if (raw.roDebuggable == "1") add("ro.debuggable=1")
                    if (raw.roSecure == "0") add("ro.secure=0")
                    if (testKeysFlag) add("test-keys build")
                }
                osChecks.add(
                    DeviceCheckItem(
                        id = "boot_integrity",
                        group = "OS & Boot Integrity",
                        title = "Boot & Build Integrity",
                        value = "Tampered",
                        detail = "Detected: ${reasons.joinToString(", ")}.",
                        status = CheckStatus.ALERT,
                        settingsTarget = SettingsTarget.DEVICE_INFO
                    )
                )
            }
            bootLower == "green" -> osChecks.add(
                DeviceCheckItem(
                    id = "boot_integrity",
                    group = "OS & Boot Integrity",
                    title = "Boot & Build Integrity",
                    value = "Locked bootloader",
                    detail = "Release build with locked bootloader and non-debuggable kernel properties.",
                    status = CheckStatus.PASS
                )
            )
            else -> osChecks.add(
                DeviceCheckItem(
                    id = "boot_integrity",
                    group = "OS & Boot Integrity",
                    title = "Boot & Build Integrity",
                    value = "Release build",
                    detail = "No test-keys or debuggable system properties detected.",
                    status = CheckStatus.PASS
                )
            )
        }

        // 3. Root & Instrumentation Artifacts (su, Magisk, KernelSU, Frida, Xposed, LSPosed)
        val allTamper = raw.rootArtifacts + raw.instrumentationArtifacts
        if (allTamper.isNotEmpty()) {
            osChecks.add(
                DeviceCheckItem(
                    id = "root_tamper",
                    group = "OS & Boot Integrity",
                    title = "Root & Instrumentation",
                    value = "${allTamper.size} detected",
                    detail = "Found: ${allTamper.take(4).joinToString(", ")}.",
                    status = CheckStatus.ALERT,
                    settingsTarget = SettingsTarget.DEVICE_INFO
                )
            )
        } else {
            osChecks.add(
                DeviceCheckItem(
                    id = "root_tamper",
                    group = "OS & Boot Integrity",
                    title = "Root & Instrumentation",
                    value = "None found",
                    detail = "No su binaries, Magisk, KernelSU, Frida, Xposed, or LSPosed artifacts detected.",
                    status = CheckStatus.PASS
                )
            )
        }

        // 4. Security Patch Level Age
        val patchDays = computePatchAgeDays(raw.securityPatchDate, today)
        when {
            patchDays == null -> osChecks.add(
                DeviceCheckItem(
                    id = "security_patch",
                    group = "OS & Boot Integrity",
                    title = "Security Patch Level",
                    value = raw.securityPatchDate.ifBlank { "Unknown" },
                    detail = "Check Android System Update to confirm latest OS patches are installed.",
                    status = CheckStatus.INFO,
                    settingsTarget = SettingsTarget.DEVICE_INFO
                )
            )
            patchDays > 180 -> osChecks.add(
                DeviceCheckItem(
                    id = "security_patch",
                    group = "OS & Boot Integrity",
                    title = "Security Patch Level",
                    value = "${raw.securityPatchDate} (${patchDays}d old)",
                    detail = "Android security patch is over 6 months old. Install available OS updates.",
                    status = CheckStatus.ALERT,
                    settingsTarget = SettingsTarget.DEVICE_INFO
                )
            )
            patchDays > 90 -> osChecks.add(
                DeviceCheckItem(
                    id = "security_patch",
                    group = "OS & Boot Integrity",
                    title = "Security Patch Level",
                    value = "${raw.securityPatchDate} (${patchDays}d old)",
                    detail = "Android security patch is over 90 days old. Check for OS updates.",
                    status = CheckStatus.WARN,
                    settingsTarget = SettingsTarget.DEVICE_INFO
                )
            )
            else -> osChecks.add(
                DeviceCheckItem(
                    id = "security_patch",
                    group = "OS & Boot Integrity",
                    title = "Security Patch Level",
                    value = raw.securityPatchDate,
                    detail = "OS security patch is recent (${patchDays} days old).",
                    status = CheckStatus.PASS,
                    settingsTarget = SettingsTarget.DEVICE_INFO
                )
            )
        }

        // 5. User CA Certificates (MITM interception risk)
        if (raw.userCaCerts.isNotEmpty()) {
            val names = raw.userCaCerts.take(3).joinToString(", ") { it.subjectCn }
            hardeningChecks.add(
                DeviceCheckItem(
                    id = "user_ca_certs",
                    group = "Device Hardening",
                    title = "User CA Certificates",
                    value = "${raw.userCaCerts.size} installed",
                    detail = "User-installed root CA certificates can intercept encrypted HTTPS traffic: $names.",
                    status = CheckStatus.ALERT,
                    settingsTarget = SettingsTarget.TRUSTED_CREDENTIALS
                )
            )
        } else {
            hardeningChecks.add(
                DeviceCheckItem(
                    id = "user_ca_certs",
                    group = "Device Hardening",
                    title = "User CA Certificates",
                    value = "None installed",
                    detail = "No user-installed root CA certificates found in AndroidCAStore.",
                    status = CheckStatus.PASS,
                    settingsTarget = SettingsTarget.TRUSTED_CREDENTIALS
                )
            )
        }

        // 6. Screen Lock
        if (raw.isDeviceSecure) {
            hardeningChecks.add(
                DeviceCheckItem(
                    id = "screen_lock",
                    group = "Device Hardening",
                    title = "Screen Lock",
                    value = "Enabled",
                    detail = "Device is protected with PIN, pattern, password, or biometrics.",
                    status = CheckStatus.PASS,
                    settingsTarget = SettingsTarget.SECURITY
                )
            )
        } else {
            hardeningChecks.add(
                DeviceCheckItem(
                    id = "screen_lock",
                    group = "Device Hardening",
                    title = "Screen Lock",
                    value = "Disabled",
                    detail = "No PIN or biometric lock is set. Anyone with physical access can install spyware.",
                    status = CheckStatus.ALERT,
                    settingsTarget = SettingsTarget.SECURITY
                )
            )
        }

        // 7. USB Debugging (ADB)
        if (raw.adbEnabled) {
            hardeningChecks.add(
                DeviceCheckItem(
                    id = "adb_enabled",
                    group = "Device Hardening",
                    title = "USB Debugging (ADB)",
                    value = "Enabled",
                    detail = "USB Debugging allows silent APK installs and data extraction over USB. Turn off when not developing.",
                    status = CheckStatus.WARN,
                    settingsTarget = SettingsTarget.DEVELOPER
                )
            )
        } else {
            hardeningChecks.add(
                DeviceCheckItem(
                    id = "adb_enabled",
                    group = "Device Hardening",
                    title = "USB Debugging (ADB)",
                    value = "Off",
                    detail = "ADB debugging is disabled.",
                    status = CheckStatus.PASS,
                    settingsTarget = SettingsTarget.DEVELOPER
                )
            )
        }

        // 8. Developer Options
        if (raw.devOptionsEnabled) {
            hardeningChecks.add(
                DeviceCheckItem(
                    id = "dev_options",
                    group = "Device Hardening",
                    title = "Developer Options",
                    value = "Enabled",
                    detail = "Developer Options menu is active. Turn off if you do not need it.",
                    status = CheckStatus.INFO,
                    settingsTarget = SettingsTarget.DEVELOPER
                )
            )
        } else {
            hardeningChecks.add(
                DeviceCheckItem(
                    id = "dev_options",
                    group = "Device Hardening",
                    title = "Developer Options",
                    value = "Off",
                    detail = "Developer Options are disabled.",
                    status = CheckStatus.PASS
                )
            )
        }

        // 9. MDM / Device Owner / Profile Owner
        if (raw.mdmOwners.isNotEmpty()) {
            hardeningChecks.add(
                DeviceCheckItem(
                    id = "mdm_owner",
                    group = "Device Hardening",
                    title = "MDM / Device Management",
                    value = "${raw.mdmOwners.size} active",
                    detail = "Managed by: ${raw.mdmOwners.joinToString(", ")}. Review if this is a personal phone.",
                    status = CheckStatus.WARN,
                    settingsTarget = SettingsTarget.SECURITY
                )
            )
        } else {
            hardeningChecks.add(
                DeviceCheckItem(
                    id = "mdm_owner",
                    group = "Device Hardening",
                    title = "MDM / Device Management",
                    value = "None detected",
                    detail = "No Device Owner or Profile Owner management detected.",
                    status = CheckStatus.PASS,
                    settingsTarget = SettingsTarget.SECURITY
                )
            )
        }

        // 10. Network Guard — HTTP Proxy
        if (!raw.httpProxyHost.isNullOrBlank()) {
            val portStr = if (raw.httpProxyPort > 0) ":${raw.httpProxyPort}" else ""
            networkChecks.add(
                DeviceCheckItem(
                    id = "http_proxy",
                    group = "Network Guard",
                    title = "HTTP Proxy",
                    value = "${raw.httpProxyHost}$portStr",
                    detail = "An active HTTP proxy is routing traffic. Remove it unless you configured it intentionally.",
                    status = CheckStatus.ALERT,
                    settingsTarget = SettingsTarget.WIRELESS
                )
            )
        } else {
            networkChecks.add(
                DeviceCheckItem(
                    id = "http_proxy",
                    group = "Network Guard",
                    title = "HTTP Proxy",
                    value = "Direct (none)",
                    detail = "No system HTTP proxy is configured.",
                    status = CheckStatus.PASS,
                    settingsTarget = SettingsTarget.WIRELESS
                )
            )
        }

        // 11. Network Guard — Encrypted DNS (DNS-over-TLS)
        when (raw.encryptedDnsMode?.lowercase()) {
            "hostname" -> networkChecks.add(
                DeviceCheckItem(
                    id = "encrypted_dns",
                    group = "Network Guard",
                    title = "Encrypted DNS",
                    value = raw.encryptedDnsSpecifier?.ifBlank { "Strict" } ?: "Strict",
                    detail = "DNS-over-TLS is set to a custom encrypted resolver.",
                    status = CheckStatus.PASS,
                    settingsTarget = SettingsTarget.WIRELESS
                )
            )
            "off" -> networkChecks.add(
                DeviceCheckItem(
                    id = "encrypted_dns",
                    group = "Network Guard",
                    title = "Encrypted DNS",
                    value = "Off",
                    detail = "DNS lookups are unencrypted. Enable Automatic or a trusted DNS-over-TLS host.",
                    status = CheckStatus.WARN,
                    settingsTarget = SettingsTarget.WIRELESS
                )
            )
            else -> networkChecks.add(
                DeviceCheckItem(
                    id = "encrypted_dns",
                    group = "Network Guard",
                    title = "Encrypted DNS",
                    value = "Automatic",
                    detail = "Android uses encrypted DNS when supported by the current network.",
                    status = CheckStatus.PASS,
                    settingsTarget = SettingsTarget.WIRELESS
                )
            )
        }

        // 12. Network Guard — Active VPN
        when (raw.vpnActive) {
            true -> networkChecks.add(
                DeviceCheckItem(
                    id = "vpn_status",
                    group = "Network Guard",
                    title = "VPN Tunnel",
                    value = "Active",
                    detail = "A VPN transport is currently active. Confirm it is a VPN app you recognize.",
                    status = CheckStatus.INFO,
                    settingsTarget = SettingsTarget.WIRELESS
                )
            )
            false -> networkChecks.add(
                DeviceCheckItem(
                    id = "vpn_status",
                    group = "Network Guard",
                    title = "VPN Tunnel",
                    value = "Inactive",
                    detail = "No active VPN tunnel detected.",
                    status = CheckStatus.PASS,
                    settingsTarget = SettingsTarget.WIRELESS
                )
            )
            null -> networkChecks.add(
                DeviceCheckItem(
                    id = "vpn_status",
                    group = "Network Guard",
                    title = "VPN Tunnel",
                    value = "Unavailable offline",
                    detail = "Local network state could not be read.",
                    status = CheckStatus.INFO,
                    settingsTarget = SettingsTarget.WIRELESS
                )
            )
        }

        // 13. Live Hijack Surfaces
        val hs = raw.hijackSurfaces
        hijackChecks.add(
            DeviceCheckItem(
                id = "hijack_accessibility",
                group = "Live Hijack Surfaces",
                title = "Active Accessibility Services",
                value = if (hs.activeAccessibility.isEmpty()) "None" else "${hs.activeAccessibility.size} active",
                detail = if (hs.activeAccessibility.isEmpty()) {
                    "No third-party Accessibility services are running."
                } else {
                    "Active: ${hs.activeAccessibility.joinToString(", ")}."
                },
                status = if (hs.activeAccessibility.isEmpty()) CheckStatus.PASS else CheckStatus.WARN,
                settingsTarget = SettingsTarget.ACCESSIBILITY
            )
        )

        hijackChecks.add(
            DeviceCheckItem(
                id = "hijack_notifications",
                group = "Live Hijack Surfaces",
                title = "Notification Listeners",
                value = if (hs.activeNotificationListeners.isEmpty()) "None" else "${hs.activeNotificationListeners.size} active",
                detail = if (hs.activeNotificationListeners.isEmpty()) {
                    "No non-system apps are reading incoming notifications."
                } else {
                    "Active: ${hs.activeNotificationListeners.joinToString(", ")}."
                },
                status = if (hs.activeNotificationListeners.isEmpty()) CheckStatus.PASS else CheckStatus.WARN,
                settingsTarget = SettingsTarget.NOTIFICATION_LISTENER
            )
        )

        hijackChecks.add(
            DeviceCheckItem(
                id = "hijack_admins",
                group = "Live Hijack Surfaces",
                title = "Active Device Admins",
                value = if (hs.activeDeviceAdmins.isEmpty()) "None" else "${hs.activeDeviceAdmins.size} active",
                detail = if (hs.activeDeviceAdmins.isEmpty()) {
                    "No active Device Administrator apps found."
                } else {
                    "Active: ${hs.activeDeviceAdmins.joinToString(", ")}."
                },
                status = if (hs.activeDeviceAdmins.isEmpty()) CheckStatus.PASS else CheckStatus.WARN,
                settingsTarget = SettingsTarget.SECURITY
            )
        )

        hijackChecks.add(
            DeviceCheckItem(
                id = "hijack_keyboards",
                group = "Live Hijack Surfaces",
                title = "Third-Party Keyboards",
                value = if (hs.thirdPartyKeyboards.isEmpty()) "System only" else "${hs.thirdPartyKeyboards.size} enabled",
                detail = if (hs.thirdPartyKeyboards.isEmpty()) {
                    "Only system keyboards are enabled."
                } else {
                    "Enabled non-system keyboards (review for keylogger risk): ${hs.thirdPartyKeyboards.joinToString(", ")}."
                },
                status = if (hs.thirdPartyKeyboards.isEmpty()) CheckStatus.PASS else CheckStatus.WARN,
                settingsTarget = SettingsTarget.INPUT_METHOD
            )
        )

        val defaultAppsValue = listOfNotNull(
            hs.defaultSmsApp?.let { "SMS: $it" },
            hs.defaultDialerApp?.let { "Phone: $it" }
        ).joinToString(" · ").ifBlank { "System default" }

        hijackChecks.add(
            DeviceCheckItem(
                id = "hijack_defaults",
                group = "Live Hijack Surfaces",
                title = "Default SMS & Dialer",
                value = defaultAppsValue,
                detail = "Confirm your default messaging and phone apps are the ones you expect.",
                status = CheckStatus.INFO,
                settingsTarget = SettingsTarget.DEFAULT_APPS
            )
        )

        hijackChecks.add(
            DeviceCheckItem(
                id = "hijack_mock_location",
                group = "Live Hijack Surfaces",
                title = "Mock Location Apps",
                value = if (hs.mockLocationApps.isEmpty()) "None" else "${hs.mockLocationApps.size} installed",
                detail = if (hs.mockLocationApps.isEmpty()) {
                    "No non-system apps declare mock location permissions."
                } else {
                    "Apps declaring mock location: ${hs.mockLocationApps.joinToString(", ")}."
                },
                status = if (hs.mockLocationApps.isEmpty()) CheckStatus.PASS else CheckStatus.WARN,
                settingsTarget = SettingsTarget.DEVELOPER
            )
        )

        return DeviceSecurityReport(
            osChecks = osChecks,
            hardeningChecks = hardeningChecks,
            networkChecks = networkChecks,
            hijackChecks = hijackChecks,
            userCaCerts = raw.userCaCerts,
            hijackSurfaces = raw.hijackSurfaces
        )
    }

    fun computePatchAgeDays(patchDateStr: String, today: LocalDate = LocalDate.now()): Long? {
        if (patchDateStr.isBlank()) return null
        return try {
            val patchDate = LocalDate.parse(patchDateStr.trim())
            ChronoUnit.DAYS.between(patchDate, today).coerceAtLeast(0L)
        } catch (_: Exception) {
            null
        }
    }
}

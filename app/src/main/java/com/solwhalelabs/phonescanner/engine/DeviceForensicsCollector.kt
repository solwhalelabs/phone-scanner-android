package com.solwhalelabs.phonescanner.engine

import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import android.view.inputmethod.InputMethodManager
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DeviceForensicsCollector(private val context: Context) {

    fun collectDeviceReport(installedApps: List<InstalledAppInfo>): DeviceSecurityReport {
        val appMap = installedApps.associateBy { it.packageName }

        val selinuxMode = readSeLinuxMode()
        val bootState = readSystemProperty("ro.boot.verifiedbootstate")
        val roDebuggable = readSystemProperty("ro.debuggable")
        val roSecure = readSystemProperty("ro.secure")
        val buildTags = Build.TAGS ?: ""
        val securityPatch = Build.VERSION.SECURITY_PATCH ?: ""

        val rootArtifacts = detectRootArtifacts()
        val instrumentationArtifacts = detectInstrumentationArtifacts()

        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isDeviceSecure = try {
            keyguard?.isDeviceSecure == true
        } catch (_: Exception) {
            true
        }

        val adbEnabled = try {
            Settings.Global.getInt(context.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        } catch (_: Exception) {
            false
        }

        val devOptionsEnabled = try {
            Settings.Global.getInt(
                context.contentResolver,
                Settings.Global.DEVELOPMENT_SETTINGS_ENABLED,
                0
            ) == 1
        } catch (_: Exception) {
            false
        }

        val userCaCerts = readUserCaCertificates()
        val mdmOwners = detectMdmOwners()

        val (proxyHost, proxyPort) = detectHttpProxy()
        val encryptedDnsMode = try {
            Settings.Global.getString(context.contentResolver, "private_dns_mode")
        } catch (_: Exception) {
            null
        }
        val encryptedDnsSpecifier = try {
            Settings.Global.getString(context.contentResolver, "private_dns_specifier")
        } catch (_: Exception) {
            null
        }
        val vpnActive = detectActiveVpn()

        val activeAccessibility = installedApps
            .filter { !it.isSystemApp && it.isActiveAccessibilityService }
            .map { it.appName }

        val activeNotifications = installedApps
            .filter { !it.isSystemApp && it.isActiveNotificationListener }
            .map { it.appName }

        val activeAdmins = installedApps
            .filter { !it.isSystemApp && it.isActiveDeviceAdmin }
            .map { it.appName }

        val thirdPartyKeyboards = detectThirdPartyKeyboards(appMap)
        val defaultSms = resolveAppName(
            try { Telephony.Sms.getDefaultSmsPackage(context) } catch (_: Exception) { null },
            appMap
        )
        val defaultDialer = resolveAppName(
            try {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
                tm?.defaultDialerPackage
            } catch (_: Exception) {
                null
            },
            appMap
        )

        val mockLocationApps = installedApps
            .filter {
                !it.isSystemApp &&
                    "android.permission.ACCESS_MOCK_LOCATION" in it.requestedPermissions
            }
            .map { it.appName }

        val raw = RawDeviceTelemetry(
            selinuxMode = selinuxMode,
            bootState = bootState,
            roDebuggable = roDebuggable,
            roSecure = roSecure,
            buildTags = buildTags,
            securityPatchDate = securityPatch,
            rootArtifacts = rootArtifacts,
            instrumentationArtifacts = instrumentationArtifacts,
            isDeviceSecure = isDeviceSecure,
            adbEnabled = adbEnabled,
            devOptionsEnabled = devOptionsEnabled,
            userCaCerts = userCaCerts,
            mdmOwners = mdmOwners,
            httpProxyHost = proxyHost,
            httpProxyPort = proxyPort,
            encryptedDnsMode = encryptedDnsMode,
            encryptedDnsSpecifier = encryptedDnsSpecifier,
            vpnActive = vpnActive,
            hijackSurfaces = HijackSurfaceSummary(
                activeAccessibility = activeAccessibility,
                activeNotificationListeners = activeNotifications,
                activeDeviceAdmins = activeAdmins,
                thirdPartyKeyboards = thirdPartyKeyboards,
                defaultSmsApp = defaultSms,
                defaultDialerApp = defaultDialer,
                mockLocationApps = mockLocationApps
            )
        )

        return DeviceForensicsEvaluator.evaluate(raw)
    }

    fun sweepDownloadsForApks(): DownloadsSweepResult {
        return try {
            @Suppress("DEPRECATION")
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (downloadsDir == null || !downloadsDir.exists() || !downloadsDir.canRead()) {
                return DownloadsSweepResult(
                    readable = false,
                    items = emptyList(),
                    note = "Android scoped storage restricts direct Downloads listing without extra storage permissions."
                )
            }
            val files = downloadsDir.listFiles()
                ?: return DownloadsSweepResult(
                    readable = false,
                    items = emptyList(),
                    note = "Android scoped storage restricts direct Downloads listing without extra storage permissions."
                )

            val apkItems = files
                .filter { file ->
                    file.isFile && (
                        file.name.endsWith(".apk", ignoreCase = true) ||
                            file.name.endsWith(".xapk", ignoreCase = true)
                        )
                }
                .sortedByDescending { it.lastModified() }
                .take(25)
                .map { file ->
                    DownloadedApkItem(
                        fileName = file.name,
                        sizeBytes = file.length(),
                        lastModifiedMs = file.lastModified(),
                        sha256 = computeFileSha256(file)
                    )
                }

            DownloadsSweepResult(
                readable = true,
                items = apkItems,
                note = if (apkItems.isEmpty()) {
                    "No stray .apk or .xapk installers found in Downloads."
                } else {
                    "${apkItems.size} installer package(s) found in Downloads."
                }
            )
        } catch (_: Exception) {
            DownloadsSweepResult(
                readable = false,
                items = emptyList(),
                note = "Downloads folder could not be listed under current Android storage restrictions."
            )
        }
    }

    private fun computeFileSha256(file: File): String {
        return try {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(8192)
                var read = input.read(buf)
                while (read > 0) {
                    md.update(buf, 0, read)
                    read = input.read(buf)
                }
            }
            md.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            "unavailable"
        }
    }

    private fun readSeLinuxMode(): String {
        try {
            val enforceFile = File("/sys/fs/selinux/enforce")
            if (enforceFile.canRead()) {
                val value = enforceFile.readText().trim()
                if (value == "1") return "Enforcing"
                if (value == "0") return "Permissive"
            }
        } catch (_: Exception) {
            // Fall through
        }
        return try {
            val proc = Runtime.getRuntime().exec(arrayOf("getenforce"))
            val out = proc.inputStream.bufferedReader().use { it.readText().trim() }
            if (out.equals("Enforcing", ignoreCase = true)) "Enforcing"
            else if (out.equals("Permissive", ignoreCase = true)) "Permissive"
            else "Restricted"
        } catch (_: Exception) {
            "Restricted"
        }
    }

    private fun readSystemProperty(key: String): String {
        return try {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getMethod("get", String::class.java, String::class.java)
            (method.invoke(null, key, "") as? String).orEmpty().trim()
        } catch (_: Exception) {
            ""
        }
    }

    private fun detectRootArtifacts(): List<String> {
        val candidates = listOf(
            "/system/bin/su" to "su binary",
            "/system/xbin/su" to "su binary",
            "/sbin/su" to "su binary",
            "/su/bin/su" to "su binary",
            "/data/local/su" to "su binary",
            "/data/local/bin/su" to "su binary",
            "/data/local/xbin/su" to "su binary",
            "/sbin/.magisk" to "Magisk",
            "/data/adb/magisk" to "Magisk",
            "/data/adb/ksu" to "KernelSU",
            "/data/adb/ksud" to "KernelSU"
        )
        val found = linkedSetOf<String>()
        for ((path, label) in candidates) {
            try {
                if (File(path).exists()) found.add(label)
            } catch (_: Exception) {
                // Ignore restricted paths
            }
        }
        return found.toList()
    }

    private fun detectInstrumentationArtifacts(): List<String> {
        val found = linkedSetOf<String>()
        val fileChecks = listOf(
            "/data/local/tmp/re.frida.server" to "Frida server",
            "/data/local/tmp/frida-server" to "Frida server",
            "/system/framework/XposedBridge.jar" to "Xposed",
            "/data/adb/lspd" to "LSPosed"
        )
        for ((path, label) in fileChecks) {
            try {
                if (File(path).exists()) found.add(label)
            } catch (_: Exception) {
                // Ignore
            }
        }
        try {
            val maps = File("/proc/self/maps")
            if (maps.canRead()) {
                maps.useLines { lines ->
                    for (line in lines) {
                        val lower = line.lowercase()
                        if (lower.contains("frida")) found.add("Frida runtime")
                        if (lower.contains("xposed")) found.add("Xposed runtime")
                        if (lower.contains("lsposed")) found.add("LSPosed runtime")
                    }
                }
            }
        } catch (_: Exception) {
            // Ignore
        }
        return found.toList()
    }

    private fun readUserCaCertificates(): List<UserCaCertInfo> {
        val certs = mutableListOf<UserCaCertInfo>()
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        try {
            val ks = KeyStore.getInstance("AndroidCAStore")
            ks.load(null)
            val aliases = ks.aliases()
            while (aliases.hasMoreElements()) {
                val alias = aliases.nextElement()
                if (alias.startsWith("user:")) {
                    val x509 = ks.getCertificate(alias) as? X509Certificate
                    if (x509 != null) {
                        val subjectCn = extractCn(x509.subjectX500Principal.name)
                        val issuerCn = extractCn(x509.issuerX500Principal.name)
                        val expiry = dateFmt.format(x509.notAfter ?: Date(0))
                        certs.add(
                            UserCaCertInfo(
                                alias = alias,
                                subjectCn = subjectCn,
                                issuerCn = issuerCn,
                                notAfterFormatted = expiry
                            )
                        )
                    }
                }
            }
        } catch (_: Exception) {
            // Ignore if keystore unavailable
        }
        return certs
    }

    private fun extractCn(dn: String): String {
        val match = Regex("CN=([^,]+)", RegexOption.IGNORE_CASE).find(dn)
        return match?.groupValues?.getOrNull(1)?.trim()?.ifBlank { dn } ?: dn
    }

    private fun detectMdmOwners(): List<String> {
        val owners = linkedSetOf<String>()
        try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            val admins = dpm?.activeAdmins.orEmpty()
            for (admin in admins) {
                val pkg = admin.packageName
                val isDeviceOwner = try { dpm?.isDeviceOwnerApp(pkg) == true } catch (_: Exception) { false }
                val isProfileOwner = try { dpm?.isProfileOwnerApp(pkg) == true } catch (_: Exception) { false }
                if (isDeviceOwner) owners.add("$pkg (Device Owner)")
                else if (isProfileOwner) owners.add("$pkg (Profile Owner)")
            }
        } catch (_: Exception) {
            // Ignore
        }
        return owners.toList()
    }

    private fun detectHttpProxy(): Pair<String?, Int> {
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            val proxyInfo = cm?.defaultProxy
            if (proxyInfo != null && !proxyInfo.host.isNullOrBlank()) {
                return proxyInfo.host to proxyInfo.port
            }
        } catch (_: Exception) {
            // Fall through
        }
        val sysHost = try { System.getProperty("http.proxyHost") } catch (_: Exception) { null }
        val sysPort = try { System.getProperty("http.proxyPort")?.toIntOrNull() ?: -1 } catch (_: Exception) { -1 }
        return sysHost?.takeIf { it.isNotBlank() } to sysPort
    }

    private fun detectActiveVpn(): Boolean? {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return null
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        } catch (_: Exception) {
            null
        }
    }

    private fun detectThirdPartyKeyboards(appMap: Map<String, InstalledAppInfo>): List<String> {
        val result = linkedSetOf<String>()
        try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            val pm = context.packageManager
            for (imi in imm?.enabledInputMethodList.orEmpty()) {
                val pkg = imi.packageName ?: continue
                val known = appMap[pkg]
                val isSystem = known?.isSystemApp ?: try {
                    val ai = pm.getApplicationInfo(pkg, 0)
                    ((ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0) ||
                        ((ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0)
                } catch (_: Exception) {
                    false
                }
                if (!isSystem) {
                    result.add(known?.appName ?: pkg)
                }
            }
        } catch (_: Exception) {
            // Ignore
        }
        return result.toList()
    }

    private fun resolveAppName(pkg: String?, appMap: Map<String, InstalledAppInfo>): String? {
        if (pkg.isNullOrBlank()) return null
        return appMap[pkg]?.appName ?: pkg
    }
}

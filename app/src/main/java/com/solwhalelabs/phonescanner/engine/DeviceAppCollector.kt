package com.solwhalelabs.phonescanner.engine

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

class DeviceAppCollector(private val context: Context) {

    fun loadIndicators(): List<IndicatorRule> {
        return try {
            val raw = context.assets.open("stalkerware-indicators.json")
                .bufferedReader()
                .use { it.readText() }
            IndicatorLoader.parseJson(raw)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun collectInstalledApps(): List<InstalledAppInfo> {
        val pm = context.packageManager
        val activeAccessibilityPackages = getEnabledAccessibilityPackages()
        val activeDeviceAdminPackages = getActiveDeviceAdminPackages()
        val activeNotificationListeners = getEnabledNotificationListenerPackages()
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager

        val baseFlags = PackageManager.GET_PERMISSIONS or
            PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or
            PackageManager.GET_ACTIVITIES or
            PackageManager.GET_PROVIDERS

        val signingFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

        val flags = baseFlags or signingFlag

        val packages: List<PackageInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(flags)
        }

        val nowMs = System.currentTimeMillis()

        return packages.mapNotNull { pkgInfo ->
            val appInfo = pkgInfo.applicationInfo ?: return@mapNotNull null
            val pkgName = pkgInfo.packageName ?: return@mapNotNull null
            val appLabel = try {
                pm.getApplicationLabel(appInfo).toString()
            } catch (_: Exception) {
                pkgName
            }

            val isSystem = ((appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0) ||
                ((appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0)

            val installer = resolveInstallerPackage(pm, pkgName)
            val requestedPerms = pkgInfo.requestedPermissions?.toSet().orEmpty()

            val declaresAccessibility = pkgInfo.services?.any {
                it.permission == Manifest.permission.BIND_ACCESSIBILITY_SERVICE
            } == true

            val declaresDeviceAdmin = pkgInfo.receivers?.any {
                it.permission == Manifest.permission.BIND_DEVICE_ADMIN
            } == true

            val hasLauncher = try {
                pm.getLaunchIntentForPackage(pkgName) != null
            } catch (_: Exception) {
                true
            }

            val ignoringBattery = try {
                powerManager?.isIgnoringBatteryOptimizations(pkgName) == true
            } catch (_: Exception) {
                false
            }

            val cleartext = (appInfo.flags and ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC) != 0

            val exportedCount =
                (pkgInfo.activities?.count { it.exported } ?: 0) +
                    (pkgInfo.services?.count { it.exported } ?: 0) +
                    (pkgInfo.receivers?.count { it.exported } ?: 0) +
                    (pkgInfo.providers?.count { it.exported } ?: 0)

            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }

            val signingCert = if (!isSystem) {
                extractSigningCert(pkgInfo, nowMs)
            } else {
                null
            }

            InstalledAppInfo(
                appName = appLabel,
                packageName = pkgName,
                versionName = pkgInfo.versionName ?: "",
                installerPackage = installer,
                isSystemApp = isSystem,
                requestedPermissions = requestedPerms,
                declaresAccessibilityService = declaresAccessibility,
                isActiveAccessibilityService = pkgName in activeAccessibilityPackages,
                declaresDeviceAdmin = declaresDeviceAdmin,
                isActiveDeviceAdmin = pkgName in activeDeviceAdminPackages,
                isActiveNotificationListener = pkgName in activeNotificationListeners,
                hasLauncherIcon = hasLauncher,
                isIgnoringBatteryOptimizations = ignoringBattery,
                usesCleartextTraffic = cleartext,
                exportedComponentCount = exportedCount,
                versionCode = versionCode,
                targetSdk = appInfo.targetSdkVersion,
                signingCert = signingCert
            )
        }
    }

    private fun extractSigningCert(pkgInfo: PackageInfo, nowMs: Long): SigningCertInfo? {
        return try {
            val sigBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val signingInfo = pkgInfo.signingInfo
                val signers = if (signingInfo != null) {
                    if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners
                    else signingInfo.signingCertificateHistory
                } else null
                signers?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.signatures?.firstOrNull()?.toByteArray()
            }

            if (sigBytes == null || sigBytes.isEmpty()) return null

            val digest = MessageDigest.getInstance("SHA-256").digest(sigBytes)
            val sha256 = digest.joinToString(":") { "%02X".format(it) }

            val certFactory = CertificateFactory.getInstance("X.509")
            val x509 = certFactory.generateCertificate(ByteArrayInputStream(sigBytes)) as? X509Certificate
            val subjectDn = x509?.subjectX500Principal?.name ?: "Unknown"
            val issuerDn = x509?.issuerX500Principal?.name ?: "Unknown"
            val notAfterMs = x509?.notAfter?.time ?: Long.MAX_VALUE
            val isDebug = subjectDn.contains("CN=Android Debug", ignoreCase = true) ||
                issuerDn.contains("CN=Android Debug", ignoreCase = true)
            val isExpired = notAfterMs < nowMs

            SigningCertInfo(
                sha256 = sha256,
                subjectDn = subjectDn,
                issuerDn = issuerDn,
                notAfterEpochMs = notAfterMs,
                isDebugSigned = isDebug,
                isExpired = isExpired
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun resolveInstallerPackage(pm: PackageManager, packageName: String): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val info = pm.getInstallSourceInfo(packageName)
                info.installingPackageName ?: info.initiatingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(packageName)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun getEnabledAccessibilityPackages(): Set<String> {
        return try {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return emptySet()

            enabled.split(":")
                .mapNotNull { entry ->
                    val pkg = entry.substringBefore("/").trim()
                    pkg.takeIf { it.isNotEmpty() }
                }
                .toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    fun getEnabledNotificationListenerPackages(): Set<String> {
        return try {
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return emptySet()

            enabled.split(":")
                .mapNotNull { entry ->
                    val pkg = entry.substringBefore("/").trim()
                    pkg.takeIf { it.isNotEmpty() }
                }
                .toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    fun getActiveDeviceAdminPackages(): Set<String> {
        return try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            dpm?.activeAdmins?.map { it.packageName }?.toSet().orEmpty()
        } catch (_: Exception) {
            emptySet()
        }
    }
}

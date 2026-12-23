package com.solwhalelabs.phonescanner.engine

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings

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

        val flags = PackageManager.GET_PERMISSIONS or
            PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS

        val packages: List<PackageInfo> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getInstalledPackages(flags)
        }

        return packages.mapNotNull { pkgInfo ->
            buildAppInfo(pm, pkgInfo, activeAccessibilityPackages, activeDeviceAdminPackages)
        }
    }

    fun collectSingleApp(targetPackageName: String): InstalledAppInfo? {
        if (targetPackageName.isBlank()) return null
        val pm = context.packageManager
        val flags = PackageManager.GET_PERMISSIONS or
            PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS

        val pkgInfo: PackageInfo = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(targetPackageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(targetPackageName, flags)
            }
        } catch (_: Exception) {
            return null
        }

        val activeAccessibilityPackages = getEnabledAccessibilityPackages()
        val activeDeviceAdminPackages = getActiveDeviceAdminPackages()
        return buildAppInfo(pm, pkgInfo, activeAccessibilityPackages, activeDeviceAdminPackages)
    }

    private fun buildAppInfo(
        pm: PackageManager,
        pkgInfo: PackageInfo,
        activeAccessibilityPackages: Set<String>,
        activeDeviceAdminPackages: Set<String>
    ): InstalledAppInfo? {
        val appInfo = pkgInfo.applicationInfo ?: return null
        val pkgName = pkgInfo.packageName ?: return null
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

        return InstalledAppInfo(
            appName = appLabel,
            packageName = pkgName,
            versionName = pkgInfo.versionName ?: "",
            installerPackage = installer,
            isSystemApp = isSystem,
            requestedPermissions = requestedPerms,
            declaresAccessibilityService = declaresAccessibility,
            isActiveAccessibilityService = pkgName in activeAccessibilityPackages,
            declaresDeviceAdmin = declaresDeviceAdmin,
            isActiveDeviceAdmin = pkgName in activeDeviceAdminPackages
        )
    }

    private fun resolveInstallerPackage(pm: PackageManager, packageName: String): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                pm.getInstallSourceInfo(packageName).installingPackageName
            } else {
                @Suppress("DEPRECATION")
                pm.getInstallerPackageName(packageName)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun getEnabledAccessibilityPackages(): Set<String> {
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

    private fun getActiveDeviceAdminPackages(): Set<String> {
        return try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            dpm?.activeAdmins?.map { it.packageName }?.toSet().orEmpty()
        } catch (_: Exception) {
            emptySet()
        }
    }
}

package com.solwhalelabs.phonescanner.engine

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ForensicReportExporter {

    fun exportJsonReport(context: Context, snapshot: FullScanSnapshot): Uri {
        val reportsDir = File(context.cacheDir, "reports")
        if (!reportsDir.exists()) reportsDir.mkdirs()

        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date(snapshot.timestampMs))
        val outFile = File(reportsDir, "nullspy-report-$stamp.json")
        outFile.writeText(buildJsonString(snapshot))

        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            outFile
        )
    }

    fun buildJsonString(snapshot: FullScanSnapshot): String {
        val root = JSONObject()
        root.put("generator", "NullSpy by SolWhale Labs")
        root.put("offline", true)
        root.put("timestampMs", snapshot.timestampMs)
        root.put("device", JSONObject().apply {
            put("manufacturer", Build.MANUFACTURER ?: "unknown")
            put("model", Build.MODEL ?: "unknown")
            put("androidRelease", Build.VERSION.RELEASE ?: "unknown")
            put("sdkInt", Build.VERSION.SDK_INT)
            put("securityPatch", Build.VERSION.SECURITY_PATCH ?: "unknown")
        })

        root.put("summary", JSONObject().apply {
            put("totalAppsScanned", snapshot.appReport.totalAppsScanned)
            put("totalThreats", snapshot.totalThreatCount)
            put("totalReviewItems", snapshot.totalReviewCount)
            put("sideloadedApps", snapshot.appReport.sideloadedCount)
            put("userCaCertCount", snapshot.deviceReport.userCaCerts.size)
        })

        val flaggedArr = JSONArray()
        for (item in snapshot.appReport.flaggedApps) {
            flaggedArr.put(JSONObject().apply {
                put("appName", item.app.appName)
                put("packageName", item.app.packageName)
                put("versionName", item.app.versionName)
                put("installer", item.installerLabel)
                put("isSideloaded", item.isSideloaded)
                put("targetSdk", item.app.targetSdk)
                put("exportedComponents", item.app.exportedComponentCount)
                item.app.signingCert?.let { cert ->
                    put("signingCertSha256", cert.sha256)
                    put("debugSigned", cert.isDebugSigned)
                    put("certExpired", cert.isExpired)
                }
                val flagsArr = JSONArray()
                for (f in item.flags) {
                    flagsArr.put(JSONObject().apply {
                        put("category", f.category.name)
                        put("title", f.title)
                        put("detail", f.detail)
                    })
                }
                put("flags", flagsArr)
            })
        }
        root.put("flaggedApps", flaggedArr)

        val deviceArr = JSONArray()
        for (check in snapshot.deviceReport.allDeviceChecks + snapshot.deviceReport.networkChecks) {
            deviceArr.put(JSONObject().apply {
                put("id", check.id)
                put("group", check.group)
                put("title", check.title)
                put("value", check.value)
                put("status", check.status.name)
                put("detail", check.detail)
            })
        }
        root.put("deviceChecks", deviceArr)

        val caArr = JSONArray()
        for (ca in snapshot.deviceReport.userCaCerts) {
            caArr.put(JSONObject().apply {
                put("subjectCn", ca.subjectCn)
                put("issuerCn", ca.issuerCn)
                put("expires", ca.notAfterFormatted)
            })
        }
        root.put("userCaCertificates", caArr)

        val privacyObj = JSONObject()
        for (cat in snapshot.privacyCategories) {
            privacyObj.put(cat.id, cat.apps.size)
        }
        root.put("privacyCounts", privacyObj)

        val dlArr = JSONArray()
        for (apk in snapshot.downloadsSweep.items) {
            dlArr.put(JSONObject().apply {
                put("fileName", apk.fileName)
                put("sizeBytes", apk.sizeBytes)
                put("sha256", apk.sha256)
            })
        }
        root.put("downloadsApks", dlArr)

        return root.toString(2)
    }
}

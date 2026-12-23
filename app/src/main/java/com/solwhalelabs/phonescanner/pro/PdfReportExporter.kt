package com.solwhalelabs.phonescanner.pro

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.solwhalelabs.phonescanner.BuildConfig
import com.solwhalelabs.phonescanner.engine.ScanReport
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class PdfReportSection(
    val headerTitle: String,
    val headerSubtitle: String,
    val metadataLines: List<String>,
    val summaryLines: List<String>,
    val detailLines: List<String>,
    val footerLine: String
)

object PdfReportContentBuilder {

    const val FOOTER_TEXT =
        "Local on-device check - no data left this device. No match does not prove a device is uncompromised."

    fun build(
        report: ScanReport,
        timestampUtc: String,
        deviceLabel: String,
        appVersion: String
    ): PdfReportSection {
        val metadata = listOf(
            "Timestamp (UTC): $timestampUtc",
            "Device (local only): $deviceLabel",
            "Scanner: NullSpy v$appVersion (SolWhale Labs)"
        )

        val summary = listOf(
            "Apps scanned: ${report.totalAppsScanned}",
            "Sideloaded (non-Play Store): ${report.sideloadedCount}",
            "High-risk permission combos: ${report.highRiskComboCount}",
            "Known indicator matches: ${report.knownIndicatorCount}"
        )

        val details = mutableListOf<String>()
        if (report.flaggedApps.isEmpty()) {
            details.add("No sideloaded apps, high-risk permission combos, or known indicators detected.")
        } else {
            report.flaggedApps.forEachIndexed { index, item ->
                val versionSuffix = if (item.app.versionName.isNotBlank()) " v${item.app.versionName}" else ""
                details.add("${index + 1}. ${item.app.appName}$versionSuffix")
                details.add("   Package: ${item.app.packageName}")
                details.add("   Installer: ${item.installerLabel}")
                item.flags.forEach { flag ->
                    details.add("   - ${flag.title}: ${flag.detail}")
                }
                details.add("")
            }
        }

        return PdfReportSection(
            headerTitle = "NullSpy On-Device Scan Report",
            headerSubtitle = "SolWhale Labs · 100% Offline Local Summary",
            metadataLines = metadata,
            summaryLines = summary,
            detailLines = details,
            footerLine = FOOTER_TEXT
        )
    }

    fun wrapLine(text: String, maxCharsPerLine: Int): List<String> {
        if (text.length <= maxCharsPerLine) return listOf(text)
        val result = mutableListOf<String>()
        var remaining = text
        while (remaining.length > maxCharsPerLine) {
            var breakAt = remaining.lastIndexOf(' ', maxCharsPerLine)
            if (breakAt <= 0) breakAt = maxCharsPerLine
            result.add(remaining.substring(0, breakAt).trimEnd())
            remaining = "   " + remaining.substring(breakAt).trimStart()
        }
        if (remaining.isNotBlank()) {
            result.add(remaining)
        }
        return result
    }
}

object PdfReportExporter {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 40f
    private const val FOOTER_Y = 812f
    private const val CONTENT_BOTTOM_Y = 780f
    private const val MAX_CHARS_PER_LINE = 84
    private const val MAX_CACHED_REPORTS = 8

    fun exportToCache(context: Context, report: ScanReport): File {
        val now = Date()
        val utcFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val fileFmt = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }

        val deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})".trim()
        val content = PdfReportContentBuilder.build(
            report = report,
            timestampUtc = utcFmt.format(now),
            deviceLabel = deviceLabel,
            appVersion = BuildConfig.VERSION_NAME
        )

        val reportsDir = File(context.cacheDir, "reports").apply { mkdirs() }
        pruneOldReports(reportsDir)
        val outFile = File(reportsDir, "nullspy-report-${fileFmt.format(now)}.pdf")

        val document = PdfDocument()
        try {
            val titlePaint = Paint().apply {
                color = Color.BLACK
                textSize = 18f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                isAntiAlias = true
            }
            val subPaint = Paint().apply {
                color = Color.DKGRAY
                textSize = 11f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                isAntiAlias = true
            }
            val sectionPaint = Paint().apply {
                color = Color.BLACK
                textSize = 13f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                isAntiAlias = true
            }
            val bodyPaint = Paint().apply {
                color = Color.rgb(30, 30, 30)
                textSize = 10f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                isAntiAlias = true
            }
            val footerPaint = Paint().apply {
                color = Color.GRAY
                textSize = 8.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                isAntiAlias = true
            }
            val dividerPaint = Paint().apply {
                color = Color.LTGRAY
                strokeWidth = 1f
            }

            var pageNumber = 1
            var page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
            var canvas = page.canvas
            var y = MARGIN + 16f

            fun drawFooter() {
                canvas.drawLine(MARGIN, FOOTER_Y - 14f, PAGE_WIDTH - MARGIN, FOOTER_Y - 14f, dividerPaint)
                canvas.drawText("${content.footerLine}  (Page $pageNumber)", MARGIN, FOOTER_Y, footerPaint)
            }

            fun startNextPage() {
                drawFooter()
                document.finishPage(page)
                pageNumber += 1
                page = document.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                canvas = page.canvas
                y = MARGIN + 16f
                canvas.drawText("${content.headerTitle} (continued)", MARGIN, y, sectionPaint)
                y += 22f
            }

            fun writeWrapped(line: String, paint: Paint, lineHeight: Float) {
                if (line.isEmpty()) {
                    y += lineHeight * 0.5f
                    return
                }
                for (wrapped in PdfReportContentBuilder.wrapLine(line, MAX_CHARS_PER_LINE)) {
                    if (y > CONTENT_BOTTOM_Y) {
                        startNextPage()
                    }
                    canvas.drawText(wrapped, MARGIN, y, paint)
                    y += lineHeight
                }
            }

            // Header
            canvas.drawText(content.headerTitle, MARGIN, y, titlePaint)
            y += 18f
            canvas.drawText(content.headerSubtitle, MARGIN, y, subPaint)
            y += 14f
            canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, dividerPaint)
            y += 18f

            // Metadata
            content.metadataLines.forEach { writeWrapped(it, bodyPaint, 14f) }
            y += 10f

            // Summary
            writeWrapped("Summary", sectionPaint, 18f)
            content.summaryLines.forEach { writeWrapped(it, bodyPaint, 14f) }
            y += 10f

            // Flagged apps
            writeWrapped("Flagged Apps", sectionPaint, 18f)
            content.detailLines.forEach { writeWrapped(it, bodyPaint, 13.5f) }

            drawFooter()
            document.finishPage(page)

            FileOutputStream(outFile).use { stream ->
                document.writeTo(stream)
            }
        } finally {
            document.close()
        }

        return outFile
    }

    fun buildShareIntent(context: Context, pdfFile: File): Intent {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            pdfFile
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "NullSpy On-Device Scan Report")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, "Export NullSpy PDF Report")
    }

    private fun pruneOldReports(dir: File) {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".pdf") }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        if (files.size >= MAX_CACHED_REPORTS) {
            files.drop(MAX_CACHED_REPORTS - 1).forEach { it.delete() }
        }
    }
}

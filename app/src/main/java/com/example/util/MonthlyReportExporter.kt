package com.example.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import com.example.model.BusinessProfile
import com.example.model.ExpenseCategory
import com.example.model.MonthlyReportSnapshot
import com.example.security.SecuritySanitizer
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Exports Monthly Management Reports & Profit & Loss (P&L) Statements to:
 * 1. Structured UTF-8 CSV / Excel (Share or Save to storage)
 * 2. Multi-page A4 PDF with Android PrintManager ("Print / Save as PDF") or Share PDF
 */
object MonthlyReportExporter {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 32f

    fun defaultCsvFileName(periodLabel: String): String {
        val safePeriod = periodLabel.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').take(28).ifBlank { "Report" }
        val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        return "KhataBill_Report_PnL_${safePeriod}_$stamp.csv"
    }

    fun defaultPdfFileName(periodLabel: String): String {
        val safePeriod = periodLabel.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').take(28).ifBlank { "Report" }
        val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        return "KhataBill_Report_PnL_${safePeriod}_$stamp.pdf"
    }

    fun buildReportCsv(
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
    ): String = buildString {
        appendLine(csvRow("KhataBill Monthly Report & Profit & Loss Statement"))
        appendLine(csvRow("Business", profile.effectiveFirmName().ifBlank { "My Business" }))
        appendLine(csvRow("Period", report.periodLabel))
        appendLine(csvRow("Generated On", SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date())))
        appendLine()

        appendLine(csvRow("PROFIT & LOSS (P&L) STATEMENT", "Amount (INR)"))
        appendLine(csvRow("Total Revenue (Net / Taxable Sales)", fmt(report.totalRevenue)))
        appendLine(csvRow("Gross Sales (Incl. GST)", fmt(report.grossSalesWithTax)))
        appendLine(csvRow("GST Collected", fmt(report.totalGstCollected)))
        appendLine(csvRow("Cost of Goods Sold (COGS)", fmt(report.cogs)))
        appendLine(csvRow("Gross Profit (Revenue - COGS)", fmt(report.grossProfit)))
        appendLine(csvRow("Gross Margin (%)", "${fmt(report.grossMarginPercent)}%"))
        appendLine(csvRow("Total Operating Expenses", fmt(report.totalOperatingExpenses)))
        appendLine(csvRow("Net Profit / Loss (Gross Profit - Expenses)", fmt(report.netProfit)))
        appendLine(csvRow("Net Margin (%)", "${fmt(report.netMarginPercent)}%"))
        appendLine(csvRow("Total Sale Invoices", report.saleInvoiceCount.toString()))
        appendLine(csvRow("Total Purchase Invoices", report.purchaseInvoiceCount.toString()))
        appendLine()

        appendLine(csvRow("PAYMENT MODE BREAKDOWN", "Amount (INR)"))
        appendLine(csvRow("Cash", fmt(report.paymentModeBreakdown.cashAmount)))
        appendLine(csvRow("UPI", fmt(report.paymentModeBreakdown.upiAmount)))
        appendLine(csvRow("Card", fmt(report.paymentModeBreakdown.cardAmount)))
        appendLine(csvRow("Bank / Other", fmt(report.paymentModeBreakdown.bankOtherAmount)))
        appendLine(csvRow("Credit / Pending Udhaar", fmt(report.paymentModeBreakdown.creditPendingAmount)))
        appendLine()

        appendLine(
            csvRow(
                "PRODUCT-WISE PROFIT MARGIN",
                "Unit",
                "Unit Cost (INR)",
                "Avg Selling Price (INR)",
                "Units Sold",
                "Total Revenue (INR)",
                "Total COGS (INR)",
                "Total Profit (INR)",
                "Margin (%)",
            ),
        )
        for (row in report.productProfitBreakdown) {
            appendLine(
                csvRow(
                    row.itemName,
                    row.unit,
                    fmt(row.unitCost),
                    fmt(row.avgSellingPrice),
                    IndianGstCalculator.formatQty(row.totalUnitsSold),
                    fmt(row.totalRevenue),
                    fmt(row.totalCogs),
                    fmt(row.totalProfit),
                    "${fmt(row.marginPercent)}%",
                ),
            )
        }
        appendLine()

        appendLine(csvRow("OPERATING EXPENSES", "Date", "Category", "Payment Mode", "Amount (INR)", "Notes"))
        for (exp in report.filteredExpenses) {
            appendLine(
                csvRow(
                    exp.title,
                    exp.date,
                    ExpenseCategory.fromRaw(exp.category).label,
                    exp.paymentMode,
                    fmt(exp.amount),
                    exp.notes,
                ),
            )
        }
        appendLine()

        appendLine(csvRow("LOW STOCK ALERTS", "Current Stock", "Min Alert", "Unit", "Purchase Cost (INR)"))
        for (item in report.lowStockAlerts) {
            appendLine(
                csvRow(
                    item.name,
                    IndianGstCalculator.formatQty(item.currentStock),
                    IndianGstCalculator.formatQty(item.minStockAlert),
                    item.unit,
                    fmt(item.purchaseRate),
                ),
            )
        }
    }

    fun exportAndShareCsv(
        context: Context,
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
    ): Result<File> = runCatching {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val csvFile = File(exportDir, defaultCsvFileName(report.periodLabel))
        csvFile.writeText("\uFEFF" + buildReportCsv(report, profile), Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", csvFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Monthly Report & P&L — ${report.periodLabel}")
            clipData = ClipData.newRawUri("Monthly Report CSV", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "Export Monthly Report (CSV / Excel)").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        csvFile
    }

    fun saveCsvToUri(
        context: Context,
        uri: Uri,
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
    ): Result<Unit> = runCatching {
        val csv = "\uFEFF" + buildReportCsv(report, profile)
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(csv.toByteArray(Charsets.UTF_8))
            out.flush()
        } ?: error("Unable to open destination file.")
    }

    /**
     * Generates the Monthly Report & P&L PDF and opens Android's native Print / Save-as-PDF preview.
     */
    fun printOrSaveAsPdf(
        context: Context,
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
    ): Result<File> = runCatching {
        val pdfFile = writeReportPdfFile(context, report, profile)
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        if (printManager != null) {
            val jobName = "KhataBill Report - ${report.periodLabel}"
            val adapter = object : PrintDocumentAdapter() {
                override fun onLayout(
                    oldAttributes: PrintAttributes?,
                    newAttributes: PrintAttributes,
                    cancellationSignal: CancellationSignal?,
                    callback: LayoutResultCallback,
                    extras: Bundle?,
                ) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback.onLayoutCancelled()
                        return
                    }
                    val info = PrintDocumentInfo.Builder(pdfFile.name)
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                        .build()
                    callback.onLayoutFinished(info, true)
                }

                override fun onWrite(
                    pages: Array<out PageRange>?,
                    destination: ParcelFileDescriptor,
                    cancellationSignal: CancellationSignal?,
                    callback: WriteResultCallback,
                ) {
                    try {
                        FileInputStream(pdfFile).use { input ->
                            FileOutputStream(destination.fileDescriptor).use { output ->
                                input.copyTo(output)
                            }
                        }
                        callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    } catch (e: Exception) {
                        callback.onWriteFailed(e.localizedMessage ?: "Failed to write PDF")
                    }
                }
            }
            printManager.print(jobName, adapter, PrintAttributes.Builder().build())
        } else {
            sharePdfFile(context, pdfFile, report.periodLabel)
        }
        pdfFile
    }

    fun generateAndSharePdf(
        context: Context,
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
    ): Result<File> = runCatching {
        val pdfFile = writeReportPdfFile(context, report, profile)
        sharePdfFile(context, pdfFile, report.periodLabel)
        pdfFile
    }

    private fun sharePdfFile(context: Context, pdfFile: File, periodLabel: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", pdfFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Monthly Report & P&L — $periodLabel")
            clipData = ClipData.newRawUri("Monthly Report PDF", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "Share Monthly Report PDF").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private fun writeReportPdfFile(
        context: Context,
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
    ): File {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val pdfFile = File(exportDir, defaultPdfFileName(report.periodLabel))
        val doc = PdfDocument()

        val navy = Color.parseColor("#132A4A")
        val emerald = Color.parseColor("#0F7A4D")
        val emeraldBg = Color.parseColor("#E6F6EE")
        val crimson = Color.parseColor("#B91C1C")
        val crimsonBg = Color.parseColor("#FDECEC")
        val slateBg = Color.parseColor("#F4F6FA")
        val ink = Color.parseColor("#111827")
        val muted = Color.parseColor("#5B6574")
        val lineColor = Color.parseColor("#D8DEE9")

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D6E4FF")
            textSize = 9.5f
        }
        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = navy
            textSize = 11.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textSize = 9.2f
        }
        val bodyBoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textSize = 9.4f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val rightPaint = Paint(bodyPaint).apply { textAlign = Paint.Align.RIGHT }
        val rightBoldPaint = Paint(bodyBoldPaint).apply { textAlign = Paint.Align.RIGHT }
        val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = muted
            textSize = 8.5f
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = lineColor
            strokeWidth = 0.8f
        }

        var pageNumber = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
        var canvas = page.canvas
        var y = MARGIN

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > PAGE_HEIGHT - MARGIN) {
                doc.finishPage(page)
                pageNumber++
                page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create())
                canvas = page.canvas
                y = MARGIN
            }
        }

        // Header banner
        fillPaint.color = navy
        canvas.drawRoundRect(RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 66f), 10f, 10f, fillPaint)
        canvas.drawText(
            profile.effectiveFirmName().ifBlank { "KhataBill Business" }.uppercase(Locale.US),
            MARGIN + 14f,
            y + 24f,
            titlePaint,
        )
        canvas.drawText(
            "Monthly Management Report & Profit & Loss (P&L) Statement",
            MARGIN + 14f,
            y + 40f,
            subtitlePaint,
        )
        canvas.drawText(
            "Period: ${report.periodLabel}   •   Generated: ${SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date())}",
            MARGIN + 14f,
            y + 54f,
            subtitlePaint,
        )
        y += 80f

        // Net Profit / Loss Highlight Box
        val isProfit = report.netProfit >= 0.0
        fillPaint.color = if (isProfit) emeraldBg else crimsonBg
        canvas.drawRoundRect(RectF(MARGIN, y, PAGE_WIDTH - MARGIN, y + 48f), 8f, 8f, fillPaint)
        val profitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isProfit) emerald else crimson
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.RIGHT
        }
        canvas.drawText(if (isProfit) "NET PROFIT" else "NET LOSS", MARGIN + 14f, y + 20f, sectionPaint)
        canvas.drawText(
            "Gross Margin: ${fmt(report.grossMarginPercent)}%  •  Net Margin: ${fmt(report.netMarginPercent)}%",
            MARGIN + 14f,
            y + 36f,
            mutedPaint,
        )
        canvas.drawText(
            IndianGstCalculator.formatIndianCurrency(report.netProfit),
            PAGE_WIDTH - MARGIN - 14f,
            y + 30f,
            profitPaint,
        )
        y += 62f

        // P&L Table
        canvas.drawText("1. Profit & Loss (P&L) Statement", MARGIN, y, sectionPaint)
        y += 10f
        val pnlRows = listOf(
            "Total Revenue (Net Sales / Taxable)" to IndianGstCalculator.formatIndianCurrency(report.totalRevenue),
            "Less: Cost of Goods Sold (COGS)" to "- ${IndianGstCalculator.formatIndianCurrency(report.cogs)}",
            "Gross Profit (Revenue - COGS)" to IndianGstCalculator.formatIndianCurrency(report.grossProfit),
            "Less: Total Operating Expenses (${report.filteredExpenses.size} entries)" to "- ${IndianGstCalculator.formatIndianCurrency(report.totalOperatingExpenses)}",
            "Net Profit / Loss" to IndianGstCalculator.formatIndianCurrency(report.netProfit),
        )
        pnlRows.forEachIndexed { idx, (label, value) ->
            ensureSpace(24f)
            val isSummary = idx == 2 || idx == 4
            if (isSummary) {
                fillPaint.color = if (idx == 4) (if (isProfit) emeraldBg else crimsonBg) else slateBg
                canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 22f, fillPaint)
            }
            canvas.drawLine(MARGIN, y + 22f, PAGE_WIDTH - MARGIN, y + 22f, strokePaint)
            canvas.drawText(label, MARGIN + 8f, y + 15f, if (isSummary) bodyBoldPaint else bodyPaint)
            val valPaint = if (idx == 4) {
                Paint(rightBoldPaint).apply { color = if (isProfit) emerald else crimson }
            } else if (isSummary) {
                rightBoldPaint
            } else {
                rightPaint
            }
            canvas.drawText(value, PAGE_WIDTH - MARGIN - 8f, y + 15f, valPaint)
            y += 22f
        }
        y += 18f

        // Sales & Payment Breakdown
        ensureSpace(95f)
        canvas.drawText("2. Sales KPIs & Payment Mode Breakdown", MARGIN, y, sectionPaint)
        y += 10f
        val kpiRows = listOf(
            "Total Sale Invoices / Purchase Bills" to "${report.saleInvoiceCount} Sales  •  ${report.purchaseInvoiceCount} Purchases",
            "Gross Sales (Incl. GST)" to IndianGstCalculator.formatIndianCurrency(report.grossSalesWithTax),
            "Cash Received" to IndianGstCalculator.formatIndianCurrency(report.paymentModeBreakdown.cashAmount),
            "UPI Received" to IndianGstCalculator.formatIndianCurrency(report.paymentModeBreakdown.upiAmount),
            "Card Received" to IndianGstCalculator.formatIndianCurrency(report.paymentModeBreakdown.cardAmount),
            "Bank / Other" to IndianGstCalculator.formatIndianCurrency(report.paymentModeBreakdown.bankOtherAmount),
            "Credit / Pending Dues" to IndianGstCalculator.formatIndianCurrency(report.paymentModeBreakdown.creditPendingAmount),
        )
        for ((label, value) in kpiRows) {
            ensureSpace(20f)
            canvas.drawText(label, MARGIN + 8f, y + 13f, bodyPaint)
            canvas.drawText(value, PAGE_WIDTH - MARGIN - 8f, y + 13f, rightBoldPaint)
            canvas.drawLine(MARGIN, y + 19f, PAGE_WIDTH - MARGIN, y + 19f, strokePaint)
            y += 19f
        }
        y += 18f

        // Product-Wise Profit Margin Table
        ensureSpace(46f)
        canvas.drawText("3. Product-Wise Profit Margin Breakdown", MARGIN, y, sectionPaint)
        y += 10f
        if (report.productProfitBreakdown.isEmpty()) {
            canvas.drawText("No product sales recorded in this period.", MARGIN + 8f, y + 13f, mutedPaint)
            y += 24f
        } else {
            fillPaint.color = slateBg
            canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + 20f, fillPaint)
            canvas.drawText("Product", MARGIN + 6f, y + 13f, bodyBoldPaint)
            canvas.drawText("Cost", MARGIN + 235f, y + 13f, rightBoldPaint)
            canvas.drawText("Sell", MARGIN + 305f, y + 13f, rightBoldPaint)
            canvas.drawText("Qty", MARGIN + 365f, y + 13f, rightBoldPaint)
            canvas.drawText("Profit", MARGIN + 455f, y + 13f, rightBoldPaint)
            canvas.drawText("Margin", PAGE_WIDTH - MARGIN - 6f, y + 13f, rightBoldPaint)
            y += 20f

            for (row in report.productProfitBreakdown.take(40)) {
                ensureSpace(20f)
                canvas.drawText(row.itemName.take(28), MARGIN + 6f, y + 13f, bodyPaint)
                canvas.drawText(fmt(row.unitCost), MARGIN + 235f, y + 13f, rightPaint)
                canvas.drawText(fmt(row.avgSellingPrice), MARGIN + 305f, y + 13f, rightPaint)
                canvas.drawText(IndianGstCalculator.formatQty(row.totalUnitsSold), MARGIN + 365f, y + 13f, rightPaint)
                val pPaint = Paint(rightBoldPaint).apply { color = if (row.totalProfit >= 0.0) emerald else crimson }
                canvas.drawText(IndianGstCalculator.formatIndianCurrency(row.totalProfit), MARGIN + 455f, y + 13f, pPaint)
                canvas.drawText("${fmt(row.marginPercent)}%", PAGE_WIDTH - MARGIN - 6f, y + 13f, rightPaint)
                canvas.drawLine(MARGIN, y + 19f, PAGE_WIDTH - MARGIN, y + 19f, strokePaint)
                y += 19f
            }
        }
        y += 18f

        // Operating Expenses Summary
        ensureSpace(46f)
        canvas.drawText("4. Operating Expenses (${report.filteredExpenses.size})", MARGIN, y, sectionPaint)
        y += 10f
        if (report.filteredExpenses.isEmpty()) {
            canvas.drawText("No operating expenses logged in this period.", MARGIN + 8f, y + 13f, mutedPaint)
            y += 22f
        } else {
            for (exp in report.filteredExpenses.take(30)) {
                ensureSpace(19f)
                val cat = ExpenseCategory.fromRaw(exp.category).label
                canvas.drawText("${exp.date}  •  ${exp.title.take(30)} ($cat)", MARGIN + 6f, y + 13f, bodyPaint)
                canvas.drawText(
                    "${exp.paymentMode}  |  ${IndianGstCalculator.formatIndianCurrency(exp.amount)}",
                    PAGE_WIDTH - MARGIN - 6f,
                    y + 13f,
                    rightBoldPaint,
                )
                canvas.drawLine(MARGIN, y + 18f, PAGE_WIDTH - MARGIN, y + 18f, strokePaint)
                y += 18f
            }
        }

        doc.finishPage(page)
        try {
            FileOutputStream(pdfFile).use { out -> doc.writeTo(out) }
        } finally {
            doc.close()
        }
        return pdfFile
    }

    private fun fmt(value: Double): String =
        String.format(Locale.US, "%.2f", if (value.isFinite() && !value.isNaN()) value else 0.0)

    private fun csvRow(vararg cells: String): String =
        cells.joinToString(",") { cell -> SecuritySanitizer.escapeSafeCsvField(cell) }
}

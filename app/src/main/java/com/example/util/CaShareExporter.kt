package com.example.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.model.BillType
import com.example.model.BusinessProfile
import com.example.model.ExpenseCategory
import com.example.model.ExpensePaymentMode
import com.example.model.InventoryItem
import com.example.model.MonthlyReportSnapshot
import com.example.model.PartyLedgerSummary
import com.example.security.SecuritySanitizer
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

data class CaReadinessItem(
    val title: String,
    val detail: String,
    val passed: Boolean,
)

/**
 * Instant CA (Chartered Accountant) Quick-Share & Export utility:
 * - Pre-Export Readiness Checklist (GSTIN, Cost coverage, Duplicates, B2B GSTINs, ITC refs)
 * - Formatted Monthly CA Summary (Sales, Expenses, P&L, Output GST, Purchase + Expense ITC, Net GST)
 * - Direct WhatsApp Share & Email Share (mailto:)
 * - 4-Section CA Excel/CSV Pack (GSTR-1 Sales, Purchase & ITC Expense Register, P&L & Closing Stock, Cash/UPI/Bank & Party Khata)
 * - TallyPrime / Tally ERP 9 Importable XML with deduplicated <LEDGER> Masters + <VOUCHER> entries
 */
object CaShareExporter {

    private fun safeAmount(value: Double): Double =
        if (value.isFinite() && !value.isNaN()) IndianGstCalculator.round2(value) else 0.0

    private fun fmtInr(value: Double): String =
        "₹${IndianGstCalculator.formatIndianCurrency(safeAmount(value))}"

    private fun fmtSignedInr(value: Double): String {
        val v = safeAmount(value)
        return if (v < 0.0) "-₹${IndianGstCalculator.formatIndianCurrency(abs(v))}" else fmtInr(v)
    }

    private fun csvNum(value: Double): String =
        String.format(Locale.US, "%.2f", safeAmount(value))

    private fun csvCell(raw: String): String =
        SecuritySanitizer.escapeSafeCsvField(raw)

    /**
     * Evaluates a 5-point CA Filing Readiness Checklist purely from already-loaded in-memory data.
     */
    fun evaluateReadinessChecklist(
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
        inventory: List<InventoryItem> = emptyList(),
    ): List<CaReadinessItem> {
        val firmGstin = profile.gstin.trim().uppercase(Locale.US)
        val hasValidFirmGstin = firmGstin.length == 15

        val missingCost = report.itemsMissingCostCount
        val invMissingCost = inventory.count { safeAmount(it.purchaseRate) <= 0.0 }

        // Duplicate invoice number check within the period
        val seenNumbers = mutableSetOf<String>()
        var duplicateCount = 0
        for (inv in report.periodInvoices) {
            val norm = inv.invoiceNumber.trim().uppercase(Locale.US)
            if (norm.isNotBlank() && !seenNumbers.add(norm)) {
                duplicateCount++
            }
        }

        // B2B buyer GSTIN format check
        val badBuyerGstins = report.periodInvoices.count { inv ->
            val g = inv.buyerGstin.trim()
            g.isNotBlank() && g.length != 15
        }

        // Expense ITC receipt reference check
        val expensesWithGstMissingRef = report.filteredExpenses.count { exp ->
            safeAmount(exp.gstInput) > 0.0 && exp.receiptRef.isBlank()
        }

        return listOf(
            CaReadinessItem(
                title = "Business GSTIN & Firm Profile",
                detail = if (hasValidFirmGstin) {
                    "GSTIN $firmGstin configured"
                } else {
                    "Add your 15-digit GSTIN in Settings for GSTR-1 filing"
                },
                passed = hasValidFirmGstin,
            ),
            CaReadinessItem(
                title = "Product Purchase Cost (COGS)",
                detail = if (missingCost == 0) {
                    "All sold items have purchase cost recorded"
                } else {
                    "$missingCost sold item(s) missing purchase price ($invMissingCost in stock)"
                },
                passed = missingCost == 0,
            ),
            CaReadinessItem(
                title = "Unique Invoice Numbers",
                detail = if (duplicateCount == 0) {
                    "${report.periodInvoices.size} bill(s) verified with unique numbers"
                } else {
                    "$duplicateCount duplicate invoice number(s) found in period"
                },
                passed = duplicateCount == 0,
            ),
            CaReadinessItem(
                title = "Party GSTIN Format (B2B)",
                detail = if (badBuyerGstins == 0) {
                    "All entered party GSTINs are 15-character valid"
                } else {
                    "$badBuyerGstins bill(s) have incomplete party GSTIN (<15 chars)"
                },
                passed = badBuyerGstins == 0,
            ),
            CaReadinessItem(
                title = "ITC & Expense Receipt Refs",
                detail = if (expensesWithGstMissingRef == 0) {
                    "Total ITC ${fmtInr(report.inputTaxCreditGst)} (Purchase ${fmtInr(report.purchaseInputTaxCreditGst)} + Expense ${fmtInr(report.expenseInputTaxCreditGst)})"
                } else {
                    "$expensesWithGstMissingRef GST expense(s) missing Bill/Receipt Ref"
                },
                passed = expensesWithGstMissingRef == 0,
            ),
        )
    }

    fun buildCaSummarySubject(
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
    ): String {
        val firm = profile.effectiveFirmName().ifBlank { "My Business" }
        return "CA Monthly Summary - $firm (${report.periodLabel})"
    }

    fun buildCaSummaryText(
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
    ): String {
        val firm = profile.effectiveFirmName().ifBlank { "My Business" }
        val gstin = profile.gstin.trim().ifBlank { "N/A" }
        val profitLabel = if (safeAmount(report.netProfit) >= 0.0) "Net Profit" else "Net Loss"
        val netGst = safeAmount(report.netGstPayable)
        val netGstLabel = if (netGst >= 0.0) "Net GST Payable" else "Excess ITC Credit"

        return buildString {
            appendLine("*CA Monthly Summary — ${report.periodLabel}*")
            appendLine("Business: $firm")
            if (gstin != "N/A") {
                appendLine("GSTIN: $gstin")
            }
            appendLine("--------------------------------")
            appendLine("*Sales & P&L Summary*")
            appendLine("• Total Sales (Taxable): ${fmtInr(report.totalRevenue)}")
            appendLine("• Gross Sales (Incl. GST): ${fmtInr(report.grossSalesWithTax)} (${report.saleInvoiceCount} bills)")
            appendLine("• Cost of Goods (COGS): ${fmtInr(report.cogs)}")
            appendLine("• Gross Profit: ${fmtSignedInr(report.grossProfit)}")
            appendLine("• Total Expenses: ${fmtInr(report.totalOperatingExpenses)} (${report.filteredExpenses.size} entries)")
            appendLine("• *$profitLabel: ${fmtSignedInr(report.netProfit)}*")
            appendLine("--------------------------------")
            appendLine("*GST / ITC Summary*")
            appendLine("• Output GST (Sales): ${fmtInr(report.totalGstCollected)}")
            if (report.outputCgst > 0.0 || report.outputSgst > 0.0 || report.outputIgst > 0.0) {
                appendLine(
                    "  (CGST: ${fmtInr(report.outputCgst)} | SGST: ${fmtInr(report.outputSgst)} | IGST: ${fmtInr(report.outputIgst)})",
                )
            }
            appendLine("• Purchase ITC (${report.purchaseInvoiceCount} bills): ${fmtInr(report.purchaseInputTaxCreditGst)}")
            if (safeAmount(report.expenseInputTaxCreditGst) > 0.0) {
                appendLine("• Expense GST Input (ITC): ${fmtInr(report.expenseInputTaxCreditGst)}")
            }
            appendLine("• Total Input Tax Credit (ITC): ${fmtInr(report.inputTaxCreditGst)}")
            appendLine("• *$netGstLabel: ${fmtInr(abs(netGst))}*")
            appendLine("--------------------------------")
            appendLine("*Collections Breakdown*")
            appendLine(
                "Cash: ${fmtInr(report.paymentModeBreakdown.cashAmount)} | UPI: ${fmtInr(report.paymentModeBreakdown.upiAmount)} | Card: ${fmtInr(report.paymentModeBreakdown.cardAmount)} | Pending: ${fmtInr(report.paymentModeBreakdown.creditPendingAmount)}",
            )
            append("Generated via KhataBill")
        }
    }

    fun shareViaWhatsApp(
        context: Context,
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
    ): Result<Unit> = runCatching {
        val message = buildCaSummaryText(report, profile)
        val pm = context.packageManager
        val whatsappPackages = listOf("com.whatsapp", "com.whatsapp.w4b")
        val targetPackage = whatsappPackages.firstOrNull { pkg ->
            runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
        }

        if (targetPackage != null) {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                setPackage(targetPackage)
                putExtra(Intent.EXTRA_TEXT, message)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(sendIntent)
        } else {
            val encoded = URLEncoder.encode(message, "UTF-8")
            val waIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/?text=$encoded")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(waIntent) }.onFailure {
                val fallback = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, buildCaSummarySubject(report, profile))
                    putExtra(Intent.EXTRA_TEXT, message)
                }
                val chooser = Intent.createChooser(fallback, "Share CA Summary").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(chooser)
            }
        }
    }

    fun shareViaEmail(
        context: Context,
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
    ): Result<Unit> = runCatching {
        val subject = buildCaSummarySubject(report, profile)
        val body = buildCaSummaryText(report, profile).replace("*", "")
        val mailtoUri = Uri.parse(
            "mailto:?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}",
        )
        val mailtoIntent = Intent(Intent.ACTION_SENDTO, mailtoUri).apply {
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(mailtoIntent) }.onFailure {
            val fallback = Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "message/rfc822"
                    putExtra(Intent.EXTRA_SUBJECT, subject)
                    putExtra(Intent.EXTRA_TEXT, body)
                },
                "Email CA Summary",
            ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            context.startActivity(fallback)
        }
    }

    fun defaultCaPackCsvFileName(periodLabel: String): String {
        val safePeriod = periodLabel.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').take(28).ifBlank { "Monthly" }
        val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        return "KhataBill_CA_Pack_${safePeriod}_$stamp.csv"
    }

    /**
     * Builds the complete 4-section CA Excel/CSV Pack:
     * 1. GSTR-1 Sales Register (B2B & B2C)
     * 2. Purchase & ITC Expense Register
     * 3. Profit & Loss (P&L) Statement & Closing Stock Valuation
     * 4. Cash/UPI/Bank Collections & Party Khata (Ledger) Summary
     */
    fun buildCaExcelCsvPack(
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
        inventory: List<InventoryItem> = emptyList(),
        partyLedgers: List<PartyLedgerSummary> = emptyList(),
    ): String {
        val firm = profile.effectiveFirmName().ifBlank { "My Business" }
        val sales = report.periodInvoices.filter { BillType.fromRaw(it.billType) == BillType.SALE }
        val purchases = report.periodInvoices.filter { BillType.fromRaw(it.billType) == BillType.PURCHASE }

        return buildString {
            // UTF-8 BOM for Microsoft Excel compatibility with INR symbol
            append('\uFEFF')
            appendLine("KHATABILL - COMPLETE CA ACCOUNTANT PACK (EXCEL / CSV)")
            appendLine("Business,${csvCell(firm)}")
            appendLine("GSTIN,${csvCell(profile.gstin.ifBlank { "N/A" })}")
            appendLine("Report Period,${csvCell(report.periodLabel)}")
            appendLine("Generated On,${csvCell(SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date()))}")
            appendLine()

            // SECTION 1: GSTR-1 SALES REGISTER (B2B & B2C)
            appendLine("=== 1. GSTR-1 SALES REGISTER (B2B / B2C) ===")
            appendLine("Invoice No,Date,Customer Name,Buyer GSTIN,Place of Supply,Supply Type,Taxable Value (INR),CGST (INR),SGST (INR),IGST (INR),Total Tax (INR),Invoice Total (INR),Payment Status,Payment Mode")
            if (sales.isEmpty()) {
                appendLine("No sales invoices recorded in this period")
            } else {
                for (inv in sales) {
                    val supplyType = if (inv.buyerGstin.trim().length == 15) "B2B" else "B2C"
                    appendLine(
                        listOf(
                            csvCell(inv.invoiceNumber),
                            csvCell(inv.invoiceDate),
                            csvCell(inv.buyerName),
                            csvCell(inv.buyerGstin),
                            csvCell(inv.buyerState.ifBlank { profile.state }),
                            supplyType,
                            csvNum(inv.taxableValue),
                            csvNum(inv.cgstAmount),
                            csvNum(inv.sgstAmount),
                            csvNum(inv.igstAmount),
                            csvNum(inv.totalTax),
                            csvNum(inv.grandTotal),
                            csvCell(inv.paymentStatus),
                            csvCell(inv.paymentMode),
                        ).joinToString(","),
                    )
                }
                appendLine(
                    listOf(
                        "TOTAL SALES (${sales.size} bills)", "", "", "", "", "",
                        csvNum(report.totalRevenue),
                        csvNum(report.outputCgst),
                        csvNum(report.outputSgst),
                        csvNum(report.outputIgst),
                        csvNum(report.totalGstCollected),
                        csvNum(report.grossSalesWithTax),
                        "", "",
                    ).joinToString(","),
                )
            }
            appendLine()

            // SECTION 2: PURCHASE & ITC EXPENSE REGISTER
            appendLine("=== 2. PURCHASE & ITC EXPENSE REGISTER ===")
            appendLine("--- 2A. PURCHASE BILLS (GSTR-2B / ITC) ---")
            appendLine("Bill No,Date,Supplier Name,Supplier GSTIN,Taxable Value (INR),CGST (INR),SGST (INR),IGST (INR),Input GST / ITC (INR),Bill Total (INR),Payment Status")
            if (purchases.isEmpty()) {
                appendLine("No purchase bills recorded in this period")
            } else {
                for (inv in purchases) {
                    appendLine(
                        listOf(
                            csvCell(inv.invoiceNumber),
                            csvCell(inv.invoiceDate),
                            csvCell(inv.buyerName),
                            csvCell(inv.buyerGstin),
                            csvNum(inv.taxableValue),
                            csvNum(inv.cgstAmount),
                            csvNum(inv.sgstAmount),
                            csvNum(inv.igstAmount),
                            csvNum(inv.totalTax),
                            csvNum(inv.grandTotal),
                            csvCell(inv.paymentStatus),
                        ).joinToString(","),
                    )
                }
                appendLine(
                    listOf(
                        "TOTAL PURCHASES (${purchases.size} bills)", "", "", "",
                        csvNum(report.totalPurchasesTaxable), "", "", "",
                        csvNum(report.purchaseInputTaxCreditGst),
                        csvNum(report.totalPurchasesWithTax), "",
                    ).joinToString(","),
                )
            }
            appendLine()

            appendLine("--- 2B. OPERATING EXPENSES & EXPENSE GST INPUT (ITC) ---")
            appendLine("Date,Title,Category,Payment Mode,Receipt / Bill Ref,Amount (INR),GST Input / ITC (INR),Notes")
            if (report.filteredExpenses.isEmpty()) {
                appendLine("No operating expenses logged in this period")
            } else {
                for (exp in report.filteredExpenses) {
                    appendLine(
                        listOf(
                            csvCell(exp.date),
                            csvCell(exp.title),
                            csvCell(ExpenseCategory.fromRaw(exp.category).label),
                            csvCell(ExpensePaymentMode.fromRaw(exp.paymentMode).label),
                            csvCell(exp.receiptRef),
                            csvNum(exp.amount),
                            csvNum(exp.gstInput),
                            csvCell(exp.notes),
                        ).joinToString(","),
                    )
                }
                appendLine(
                    listOf(
                        "TOTAL EXPENSES (${report.filteredExpenses.size})", "", "", "", "",
                        csvNum(report.totalOperatingExpenses),
                        csvNum(report.expenseInputTaxCreditGst), "",
                    ).joinToString(","),
                )
            }
            appendLine()

            appendLine("--- 2C. GST & ITC RECONCILIATION SUMMARY ---")
            appendLine("Particulars,Amount (INR)")
            appendLine("Output GST Collected (CGST+SGST+IGST),${csvNum(report.totalGstCollected)}")
            appendLine("Less: Purchase Bill ITC,${csvNum(report.purchaseInputTaxCreditGst)}")
            appendLine("Less: Expense GST Input (ITC),${csvNum(report.expenseInputTaxCreditGst)}")
            appendLine("Total Input Tax Credit (ITC),${csvNum(report.inputTaxCreditGst)}")
            val netGstLabel = if (safeAmount(report.netGstPayable) >= 0.0) "Net GST Payable" else "Net Excess ITC Credit"
            appendLine("$netGstLabel,${csvNum(abs(safeAmount(report.netGstPayable)))}")
            appendLine()

            // SECTION 3: P&L STATEMENT & CLOSING STOCK VALUATION
            appendLine("=== 3. PROFIT & LOSS (P&L) STATEMENT & CLOSING STOCK VALUATION ===")
            appendLine("P&L Line Item,Amount (INR),Notes")
            appendLine("Total Revenue (Net Taxable Sales),${csvNum(report.totalRevenue)},${report.saleInvoiceCount} sales invoices")
            appendLine("Less: Cost of Goods Sold (COGS),${csvNum(report.cogs)},${if (report.itemsMissingCostCount > 0) "${report.itemsMissingCostCount} item(s) missing purchase cost" else "All costs set"}")
            appendLine("Gross Profit (Revenue - COGS),${csvNum(report.grossProfit)},Gross Margin ${csvNum(report.grossMarginPercent)}%")
            appendLine("Less: Total Operating Expenses,${csvNum(report.totalOperatingExpenses)},${report.filteredExpenses.size} expense entries")
            appendLine("${if (safeAmount(report.netProfit) >= 0.0) "Net Profit" else "Net Loss"},${csvNum(report.netProfit)},Net Margin ${csvNum(report.netMarginPercent)}%")
            appendLine()

            appendLine("--- 3B. CLOSING STOCK VALUATION ---")
            appendLine("Item Name,HSN/SAC,Unit,Closing Stock Qty,Purchase Cost (INR),Selling Price (INR),Stock Value at Cost (INR),Stock Value at Sale (INR)")
            if (inventory.isEmpty()) {
                appendLine("No inventory items available")
            } else {
                var totalCostVal = 0.0
                var totalSaleVal = 0.0
                for (item in inventory.sortedBy { it.name.lowercase(Locale.US) }) {
                    val qty = safeAmount(item.currentStock).coerceAtLeast(0.0)
                    val cost = safeAmount(item.purchaseRate).coerceAtLeast(0.0)
                    val sell = safeAmount(item.saleRate).coerceAtLeast(0.0)
                    val valCost = safeAmount(qty * cost)
                    val valSale = safeAmount(qty * sell)
                    totalCostVal += valCost
                    totalSaleVal += valSale
                    appendLine(
                        listOf(
                            csvCell(item.name),
                            csvCell(item.hsnSac),
                            csvCell(item.unit),
                            IndianGstCalculator.formatQty(qty),
                            csvNum(cost),
                            csvNum(sell),
                            csvNum(valCost),
                            csvNum(valSale),
                        ).joinToString(","),
                    )
                }
                appendLine(
                    listOf(
                        "TOTAL CLOSING STOCK (${inventory.size} items)", "", "", "", "", "",
                        csvNum(totalCostVal),
                        csvNum(totalSaleVal),
                    ).joinToString(","),
                )
            }
            appendLine()

            // SECTION 4: CASH / UPI / BANK & PARTY LEDGER (KHATA) SUMMARY
            appendLine("=== 4. CASH / UPI / BANK COLLECTIONS & PARTY KHATA SUMMARY ===")
            appendLine("Payment Mode,Amount (INR)")
            appendLine("Cash,${csvNum(report.paymentModeBreakdown.cashAmount)}")
            appendLine("UPI,${csvNum(report.paymentModeBreakdown.upiAmount)}")
            appendLine("Card,${csvNum(report.paymentModeBreakdown.cardAmount)}")
            appendLine("Bank / Other,${csvNum(report.paymentModeBreakdown.bankOtherAmount)}")
            appendLine("Credit / Pending Udhaar,${csvNum(report.paymentModeBreakdown.creditPendingAmount)}")
            appendLine()

            appendLine("--- 4B. PARTY KHATA (CUSTOMER & SUPPLIER LEDGER) ---")
            appendLine("Party Name,Type,Mobile,Total Sales (INR),Total Purchases (INR),Received (INR),Paid Out (INR),Pending Receivable (INR),Pending Payable (INR),Unpaid Bills")
            if (partyLedgers.isEmpty()) {
                appendLine("No party ledger balances available")
            } else {
                var sumReceivable = 0.0
                var sumPayable = 0.0
                for (p in partyLedgers) {
                    sumReceivable += safeAmount(p.pendingReceivable)
                    sumPayable += safeAmount(p.pendingPayable)
                    appendLine(
                        listOf(
                            csvCell(p.partyName),
                            csvCell(p.partyType.name),
                            csvCell(p.mobile),
                            csvNum(p.totalSalesBilled),
                            csvNum(p.totalPurchasesBilled),
                            csvNum(p.totalReceivedFromCustomer),
                            csvNum(p.totalPaidToSupplier),
                            csvNum(p.pendingReceivable),
                            csvNum(p.pendingPayable),
                            p.unpaidBillCount.toString(),
                        ).joinToString(","),
                    )
                }
                appendLine(
                    listOf(
                        "TOTAL KHATA (${partyLedgers.size} parties)", "", "", "", "", "", "",
                        csvNum(sumReceivable),
                        csvNum(sumPayable), "",
                    ).joinToString(","),
                )
            }
        }
    }

    fun saveCaPackCsvToUri(
        context: Context,
        uri: Uri,
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
        inventory: List<InventoryItem> = emptyList(),
        partyLedgers: List<PartyLedgerSummary> = emptyList(),
    ): Result<Unit> = runCatching {
        val csv = buildCaExcelCsvPack(report, profile, inventory, partyLedgers)
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(csv.toByteArray(Charsets.UTF_8))
            out.flush()
        } ?: error("Unable to open destination file.")
    }

    fun exportAndShareCaPackCsv(
        context: Context,
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
        inventory: List<InventoryItem> = emptyList(),
        partyLedgers: List<PartyLedgerSummary> = emptyList(),
    ): Result<File> = runCatching {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val csvFile = File(exportDir, defaultCaPackCsvFileName(report.periodLabel))
        csvFile.writeText(buildCaExcelCsvPack(report, profile, inventory, partyLedgers), Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", csvFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "CA Accountant Pack — ${report.periodLabel}")
            clipData = ClipData.newRawUri("CA Accountant Pack CSV", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "Share CA Excel/CSV Pack").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        csvFile
    }

    fun defaultTallyXmlFileName(periodLabel: String): String {
        val safePeriod = periodLabel.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').take(28).ifBlank { "Monthly" }
        val stamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        return "KhataBill_Tally_${safePeriod}_$stamp.xml"
    }

    private data class TallyLedgerMaster(
        val name: String,
        val parentGroup: String,
        val partyGstin: String = "",
    )

    /**
     * Generates a TallyPrime / Tally ERP 9 importable XML file containing:
     * 1. Deduplicated <LEDGER NAME="..." ACTION="Create"> Masters (Parties, Sales, Purchase, GST Duties, Expenses, Cash/Bank)
     * 2. Properly XML-escaped <VOUCHER> entries for all Sales, Purchases, and Expenses (with GST Input split)
     */
    fun buildTallyXml(
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
    ): String {
        val companyName = xmlEscape(profile.effectiveFirmName().ifBlank { "My Business" })
        val tallyDateFmt = SimpleDateFormat("yyyyMMdd", Locale.US)

        fun toTallyDate(rawDate: String): String {
            val millis = IndianGstCalculator.parseInvoiceDateMillis(rawDate) ?: System.currentTimeMillis()
            return tallyDateFmt.format(Date(millis))
        }

        // Collect deduplicated Ledger Masters (preserving insertion order, case-insensitive deduplication)
        val ledgerMasters = LinkedHashMap<String, TallyLedgerMaster>()
        fun registerLedger(name: String, parentGroup: String, partyGstin: String = "") {
            val clean = name.trim()
            if (clean.isBlank()) return
            val key = clean.lowercase(Locale.US)
            val existing = ledgerMasters[key]
            if (existing == null) {
                ledgerMasters[key] = TallyLedgerMaster(clean, parentGroup, partyGstin.trim())
            } else if (existing.partyGstin.isBlank() && partyGstin.isNotBlank()) {
                ledgerMasters[key] = existing.copy(partyGstin = partyGstin.trim())
            }
        }

        for (inv in report.periodInvoices) {
            val isSale = BillType.fromRaw(inv.billType) == BillType.SALE
            val rawParty = inv.buyerName.trim().ifBlank { if (isSale) "Cash Sales" else "Cash Purchase" }
            registerLedger(
                name = rawParty,
                parentGroup = if (isSale) "Sundry Debtors" else "Sundry Creditors",
                partyGstin = inv.buyerGstin.trim(),
            )
            if (isSale) {
                registerLedger("Sales Account", "Sales Accounts")
                if (safeAmount(inv.cgstAmount) > 0.0) registerLedger("Output CGST", "Duties & Taxes")
                if (safeAmount(inv.sgstAmount) > 0.0) registerLedger("Output SGST", "Duties & Taxes")
                if (safeAmount(inv.igstAmount) > 0.0) registerLedger("Output IGST", "Duties & Taxes")
            } else {
                registerLedger("Purchase Account", "Purchase Accounts")
                if (safeAmount(inv.cgstAmount) > 0.0) registerLedger("Input CGST", "Duties & Taxes")
                if (safeAmount(inv.sgstAmount) > 0.0) registerLedger("Input SGST", "Duties & Taxes")
                if (safeAmount(inv.igstAmount) > 0.0) registerLedger("Input IGST", "Duties & Taxes")
            }
            if (abs(safeAmount(inv.roundOff)) >= 0.01) {
                registerLedger("Round Off", "Indirect Expenses")
            }
        }

        for (exp in report.filteredExpenses) {
            val expAmt = safeAmount(exp.amount)
            if (expAmt <= 0.0) continue
            val expLedgerName = "${ExpenseCategory.fromRaw(exp.category).label} Expenses"
            registerLedger(expLedgerName, "Indirect Expenses")
            val gstInput = safeAmount(exp.gstInput).coerceAtMost(expAmt)
            if (gstInput > 0.0) {
                registerLedger("Input GST (Expenses)", "Duties & Taxes")
            }
            when (ExpensePaymentMode.fromRaw(exp.paymentMode)) {
                ExpensePaymentMode.CASH -> registerLedger("Cash", "Cash-in-Hand")
                ExpensePaymentMode.UPI -> registerLedger("Bank / UPI Account", "Bank Accounts")
                ExpensePaymentMode.BANK -> registerLedger("Bank Account", "Bank Accounts")
            }
        }

        return buildString {
            appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
            appendLine("<ENVELOPE>")
            appendLine("  <HEADER>")
            appendLine("    <TALLYREQUEST>Import Data</TALLYREQUEST>")
            appendLine("  </HEADER>")
            appendLine("  <BODY>")
            appendLine("    <IMPORTDATA>")
            appendLine("      <REQUESTDESC>")
            appendLine("        <REPORTNAME>All Masters</REPORTNAME>")
            appendLine("        <STATICVARIABLES>")
            appendLine("          <SVCURRENTCOMPANY>$companyName</SVCURRENTCOMPANY>")
            appendLine("        </STATICVARIABLES>")
            appendLine("      </REQUESTDESC>")
            appendLine("      <REQUESTDATA>")

            // 1. Deduplicated Ledger Masters
            for (master in ledgerMasters.values) {
                val escapedName = xmlEscape(master.name)
                val escapedParent = xmlEscape(master.parentGroup)
                appendLine("""        <TALLYMESSAGE xmlns:UDF="TallyUDF">""")
                appendLine("""          <LEDGER NAME="$escapedName" ACTION="Create">""")
                appendLine("            <NAME>$escapedName</NAME>")
                appendLine("            <PARENT>$escapedParent</PARENT>")
                if (master.partyGstin.isNotBlank()) {
                    appendLine("            <PARTYGSTIN>${xmlEscape(master.partyGstin)}</PARTYGSTIN>")
                }
                appendLine("          </LEDGER>")
                appendLine("        </TALLYMESSAGE>")
            }

            // 2. Sales & Purchase Vouchers
            for (inv in report.periodInvoices) {
                val isSale = BillType.fromRaw(inv.billType) == BillType.SALE
                val vchType = if (isSale) "Sales" else "Purchase"
                val partyLedger = xmlEscape(inv.buyerName.trim().ifBlank { if (isSale) "Cash Sales" else "Cash Purchase" })
                val vchNo = xmlEscape(inv.invoiceNumber.trim().ifBlank { inv.id })
                val vchDate = toTallyDate(inv.invoiceDate)
                val grand = safeAmount(inv.grandTotal)
                val taxable = safeAmount(inv.taxableValue).let { if (it > 0.0) it else grand }
                val cgst = safeAmount(inv.cgstAmount)
                val sgst = safeAmount(inv.sgstAmount)
                val igst = safeAmount(inv.igstAmount)
                val roundOff = safeAmount(inv.roundOff)
                val narration = xmlEscape(
                    buildString {
                        append("KhataBill $vchType #${inv.invoiceNumber.trim().ifBlank { inv.id }}")
                        if (inv.buyerGstin.isNotBlank()) append(" | GSTIN: ${inv.buyerGstin.trim()}")
                        if (inv.paymentMode.isNotBlank()) append(" | Mode: ${inv.paymentMode.trim()}")
                    },
                )

                appendLine("""        <TALLYMESSAGE xmlns:UDF="TallyUDF">""")
                appendLine("""          <VOUCHER VCHTYPE="$vchType" ACTION="Create">""")
                appendLine("            <DATE>$vchDate</DATE>")
                appendLine("            <VOUCHERTYPENAME>$vchType</VOUCHERTYPENAME>")
                appendLine("            <VOUCHERNUMBER>$vchNo</VOUCHERNUMBER>")
                appendLine("            <PARTYLEDGERNAME>$partyLedger</PARTYLEDGERNAME>")
                appendLine("            <NARRATION>$narration</NARRATION>")

                if (isSale) {
                    appendLedgerEntry(this, partyLedger, isDeemedPositive = true, amount = -grand)
                    appendLedgerEntry(this, "Sales Account", isDeemedPositive = false, amount = taxable)
                    if (cgst > 0.0) appendLedgerEntry(this, "Output CGST", isDeemedPositive = false, amount = cgst)
                    if (sgst > 0.0) appendLedgerEntry(this, "Output SGST", isDeemedPositive = false, amount = sgst)
                    if (igst > 0.0) appendLedgerEntry(this, "Output IGST", isDeemedPositive = false, amount = igst)
                    if (abs(roundOff) >= 0.01) {
                        appendLedgerEntry(this, "Round Off", isDeemedPositive = roundOff < 0.0, amount = roundOff)
                    }
                } else {
                    appendLedgerEntry(this, partyLedger, isDeemedPositive = false, amount = grand)
                    appendLedgerEntry(this, "Purchase Account", isDeemedPositive = true, amount = -taxable)
                    if (cgst > 0.0) appendLedgerEntry(this, "Input CGST", isDeemedPositive = true, amount = -cgst)
                    if (sgst > 0.0) appendLedgerEntry(this, "Input SGST", isDeemedPositive = true, amount = -sgst)
                    if (igst > 0.0) appendLedgerEntry(this, "Input IGST", isDeemedPositive = true, amount = -igst)
                    if (abs(roundOff) >= 0.01) {
                        appendLedgerEntry(this, "Round Off", isDeemedPositive = roundOff > 0.0, amount = -roundOff)
                    }
                }

                appendLine("          </VOUCHER>")
                appendLine("        </TALLYMESSAGE>")
            }

            // 3. Operating Expense Payment Vouchers (with GST Input split when gstInput > 0)
            for (exp in report.filteredExpenses) {
                val expAmt = safeAmount(exp.amount)
                if (expAmt <= 0.0) continue
                val gstInput = safeAmount(exp.gstInput).coerceAtMost(expAmt)
                val netExp = safeAmount(expAmt - gstInput)
                val vchDate = toTallyDate(exp.date)
                val expLedger = xmlEscape("${ExpenseCategory.fromRaw(exp.category).label} Expenses")
                val payLedger = when (ExpensePaymentMode.fromRaw(exp.paymentMode)) {
                    ExpensePaymentMode.CASH -> "Cash"
                    ExpensePaymentMode.UPI -> "Bank / UPI Account"
                    ExpensePaymentMode.BANK -> "Bank Account"
                }
                val narration = xmlEscape(
                    listOf(
                        exp.title,
                        exp.receiptRef.takeIf { it.isNotBlank() }?.let { "Ref: $it" }.orEmpty(),
                        exp.notes,
                    ).filter { it.isNotBlank() }.joinToString(" | "),
                )
                appendLine("""        <TALLYMESSAGE xmlns:UDF="TallyUDF">""")
                appendLine("""          <VOUCHER VCHTYPE="Payment" ACTION="Create">""")
                appendLine("            <DATE>$vchDate</DATE>")
                appendLine("            <VOUCHERTYPENAME>Payment</VOUCHERTYPENAME>")
                appendLine("            <PARTYLEDGERNAME>$payLedger</PARTYLEDGERNAME>")
                appendLine("            <NARRATION>$narration</NARRATION>")
                if (gstInput > 0.0 && netExp > 0.0) {
                    appendLedgerEntry(this, expLedger, isDeemedPositive = true, amount = -netExp)
                    appendLedgerEntry(this, "Input GST (Expenses)", isDeemedPositive = true, amount = -gstInput)
                } else {
                    appendLedgerEntry(this, expLedger, isDeemedPositive = true, amount = -expAmt)
                }
                appendLedgerEntry(this, payLedger, isDeemedPositive = false, amount = expAmt)
                appendLine("          </VOUCHER>")
                appendLine("        </TALLYMESSAGE>")
            }

            appendLine("      </REQUESTDATA>")
            appendLine("    </IMPORTDATA>")
            appendLine("  </BODY>")
            appendLine("</ENVELOPE>")
        }
    }

    private fun appendLedgerEntry(
        sb: StringBuilder,
        ledgerName: String,
        isDeemedPositive: Boolean,
        amount: Double,
    ) {
        sb.appendLine("            <ALLLEDGERENTRIES.LIST>")
        sb.appendLine("              <LEDGERNAME>$ledgerName</LEDGERNAME>")
        sb.appendLine("              <ISDEEMEDPOSITIVE>${if (isDeemedPositive) "Yes" else "No"}</ISDEEMEDPOSITIVE>")
        sb.appendLine("              <AMOUNT>${String.format(Locale.US, "%.2f", amount)}</AMOUNT>")
        sb.appendLine("            </ALLLEDGERENTRIES.LIST>")
    }

    fun saveTallyXmlToUri(
        context: Context,
        uri: Uri,
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
    ): Result<Unit> = runCatching {
        val xml = buildTallyXml(report, profile)
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(xml.toByteArray(Charsets.UTF_8))
            out.flush()
        } ?: error("Unable to open destination file.")
    }

    fun exportAndShareTallyXml(
        context: Context,
        report: MonthlyReportSnapshot,
        profile: BusinessProfile,
    ): Result<File> = runCatching {
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val xmlFile = File(exportDir, defaultTallyXmlFileName(report.periodLabel))
        xmlFile.writeText(buildTallyXml(report, profile), Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", xmlFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/xml"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Tally XML Export — ${report.periodLabel}")
            clipData = ClipData.newRawUri("Tally XML Export", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, "Share Tally XML to CA").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        xmlFile
    }

    private fun xmlEscape(raw: String): String =
        raw.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")
}

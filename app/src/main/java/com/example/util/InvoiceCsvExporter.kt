package com.example.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.model.BillType
import com.example.model.BusinessProfile
import com.example.model.Invoice
import com.example.model.TaxType
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Exports selected invoices to the exact 23-column Indian GST CSV / Excel schema:
 * Invoice No,Date,Type,Party Name,GSTIN,Mobile,Billing Address,Shipping Address,Place of Supply,
 * Vehicle Number,Item Description,HSN,Qty,Unit,Rate,Taxable Amount,GST %,CGST,SGST,IGST,TCS,Round Off,Total Amount
 */
object InvoiceCsvExporter {

    const val CSV_HEADER =
        "Invoice No,Date,Type,Party Name,GSTIN,Mobile,Billing Address,Shipping Address," +
            "Place of Supply,Vehicle Number,Item Description,HSN,Qty,Unit,Rate," +
            "Taxable Amount,GST %,CGST,SGST,IGST,TCS,Round Off,Total Amount"

    fun defaultBulkCsvFileName(partyLabel: String, billCount: Int): String {
        val safeParty = partyLabel
            .replace(Regex("[^A-Za-z0-9]+"), "_")
            .trim('_')
            .take(28)
            .ifBlank { "All_Parties" }
        val dateStamp = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        return "KhataBill_${safeParty}_${billCount}Bills_$dateStamp.csv"
    }

    fun buildBillsCsv(
        invoices: List<Invoice>,
        profile: BusinessProfile,
    ): String = buildString {
        appendLine(CSV_HEADER)
        for (raw in invoices) {
            val inv = IndianGstCalculator.normalizeInvoice(
                invoice = raw,
                sellerState = profile.state,
                sellerGstin = profile.gstin,
            )
            val isoDate = IndianGstCalculator.formatIsoDate(inv.invoiceDate)
            val typeLabel = if (BillType.fromRaw(inv.billType) == BillType.PURCHASE) "Purchase" else "Sale"
            val billingAddress = IndianGstCalculator.resolveFullBillingAddress(inv)
            val (shipName, shipAddr, shipState) = IndianGstCalculator.resolveConsigneeDisplay(inv)
            val shippingAddress = listOf(shipName, shipAddr, shipState)
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(", ")
            val placeOfSupply = IndianGstCalculator.resolvePlaceOfSupply(inv, profile.state)
            val taxType = TaxType.fromRaw(inv.taxType)

            if (inv.items.isEmpty()) {
                val qty = inv.totalQty
                val taxable = IndianGstCalculator.round2(inv.taxableValue)
                val cgst = IndianGstCalculator.round2(inv.cgstAmount)
                val sgst = IndianGstCalculator.round2(inv.sgstAmount)
                val igst = IndianGstCalculator.round2(inv.igstAmount)
                val roundOff = IndianGstCalculator.round2(inv.roundOff)
                val grandTotal = IndianGstCalculator.round2(inv.grandTotal)
                appendLine(
                    csvRow(
                        inv.invoiceNumber,
                        isoDate,
                        typeLabel,
                        inv.buyerName,
                        inv.buyerGstin,
                        inv.buyerMobile,
                        billingAddress,
                        shippingAddress,
                        placeOfSupply,
                        inv.vehicleNumber,
                        "",
                        "",
                        IndianGstCalculator.formatQty(qty),
                        "TON",
                        "0.0",
                        formatDecimal(taxable),
                        "0.0",
                        formatDecimal(cgst),
                        formatDecimal(sgst),
                        formatDecimal(igst),
                        "0.0",
                        formatDecimal(roundOff),
                        formatDecimal(grandTotal),
                    ),
                )
            } else {
                inv.items.forEachIndexed { idx, item ->
                    val taxable = if (item.taxableAmount > 0.0) {
                        IndianGstCalculator.round2(item.taxableAmount)
                    } else {
                        IndianGstCalculator.round2(item.quantity * item.rate)
                    }
                    val effectiveGst = if (taxType == TaxType.EXEMPT) 0.0 else item.gstRate
                    val lineTax = if (item.taxAmount > 0.0 || effectiveGst == 0.0) {
                        IndianGstCalculator.round2(item.taxAmount)
                    } else {
                        IndianGstCalculator.round2(taxable * effectiveGst / 100.0)
                    }
                    val cgst: Double
                    val sgst: Double
                    val igst: Double
                    when (taxType) {
                        TaxType.IGST -> {
                            cgst = 0.0
                            sgst = 0.0
                            igst = lineTax
                        }
                        TaxType.CGST_SGST -> {
                            cgst = IndianGstCalculator.round2(lineTax / 2.0)
                            sgst = IndianGstCalculator.round2(lineTax - cgst)
                            igst = 0.0
                        }
                        TaxType.EXEMPT -> {
                            cgst = 0.0
                            sgst = 0.0
                            igst = 0.0
                        }
                    }
                    val isLastLine = idx == inv.items.lastIndex
                    val lineRoundOff = if (isLastLine) IndianGstCalculator.round2(inv.roundOff) else 0.0
                    val lineTotal = if (inv.items.size == 1) {
                        IndianGstCalculator.round2(inv.grandTotal)
                    } else {
                        IndianGstCalculator.round2(taxable + cgst + sgst + igst + lineRoundOff)
                    }
                    appendLine(
                        csvRow(
                            inv.invoiceNumber,
                            isoDate,
                            typeLabel,
                            inv.buyerName,
                            inv.buyerGstin,
                            inv.buyerMobile,
                            billingAddress,
                            shippingAddress,
                            placeOfSupply,
                            inv.vehicleNumber,
                            item.description.trim(),
                            item.hsnSac.trim(),
                            IndianGstCalculator.formatQty(item.quantity),
                            item.unit.trim().uppercase(Locale.US).ifBlank { "TON" },
                            formatDecimal(item.rate),
                            formatDecimal(taxable),
                            formatDecimal(effectiveGst),
                            formatDecimal(cgst),
                            formatDecimal(sgst),
                            formatDecimal(igst),
                            "0.0",
                            formatDecimal(lineRoundOff),
                            formatDecimal(lineTotal),
                        ),
                    )
                }
            }
        }
    }

    fun exportAndShareBulkCsv(
        context: Context,
        invoices: List<Invoice>,
        profile: BusinessProfile,
        partyLabel: String,
    ): Result<File> = runCatching {
        require(invoices.isNotEmpty()) { "Select at least one bill to export." }
        val csvContent = buildBillsCsv(invoices, profile)
        val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val fileName = defaultBulkCsvFileName(partyLabel, invoices.size)
        val csvFile = File(exportDir, fileName)
        csvFile.writeText(csvContent, Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            csvFile,
        )
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "KhataBill Excel/CSV ($fileName)")
            putExtra(Intent.EXTRA_TEXT, "KhataBill GST Bills Statement (${invoices.size} bills) — $fileName")
            clipData = ClipData.newRawUri(fileName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, "Share Bills CSV / Excel").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        csvFile
    }

    fun saveBulkCsvToUri(
        context: Context,
        uri: Uri,
        invoices: List<Invoice>,
        profile: BusinessProfile,
    ): Result<Int> = runCatching {
        require(invoices.isNotEmpty()) { "Select at least one bill to export." }
        val csvContent = buildBillsCsv(invoices, profile)
        val out = runCatching { context.contentResolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: context.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("Could not open selected location for writing CSV.")
        out.use { stream ->
            stream.write(csvContent.toByteArray(Charsets.UTF_8))
            stream.flush()
        }
        invoices.size
    }

    private fun csvRow(vararg fields: String): String =
        fields.joinToString(",") { escapeCsvField(it) }

    private fun escapeCsvField(raw: String): String {
        val clean = raw.replace("\r\n", " ").replace("\n", " ").replace("\r", " ")
        return if (clean.contains(',') || clean.contains('"') || clean.startsWith(' ') || clean.endsWith(' ')) {
            "\"${clean.replace("\"", "\"\"")}\""
        } else {
            clean
        }
    }

    private fun formatDecimal(value: Double): String {
        val rounded = IndianGstCalculator.round2(value)
        return if (rounded == 0.0) {
            "0.0"
        } else if (rounded % 1.0 == 0.0) {
            String.format(Locale.US, "%.1f", rounded)
        } else {
            String.format(Locale.US, "%.2f", rounded).trimEnd('0').let { s ->
                if (s.endsWith(".")) "${s}0" else s
            }
        }
    }
}

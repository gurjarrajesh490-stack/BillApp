package com.example.util

import com.example.model.BillType
import com.example.model.BulkBillDraft
import com.example.model.BusinessProfile
import com.example.model.Invoice
import com.example.model.InvoiceLineItem
import com.example.model.InvoiceSource
import com.example.model.PaymentStatus
import com.example.model.TaxType
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

/**
 * 100% on-device offline parser for Indian GST bills:
 * - Tally Prime / ERP9 / RedBill XML backups (even when saved with .txt extension like tallybackup.txt)
 * - OCR text extracted from bill photos and multi-page PDFs (e.g. RedBill / Vyapar / Tally PDFs)
 * - Multi-bill plain text / WhatsApp / key-value billing exports
 */
object OfflineInvoiceTextParser {

    private val GSTIN_REGEX = Regex("""\b(\d{2}[A-Z]{5}\d{4}[A-Z][1-9A-Z]Z[0-9A-Z])\b""")
    private val VEHICLE_REGEX = Regex("""\b([A-Z]{2}[\s-]?\d{1,2}[\s-]?[A-Z]{1,3}[\s-]?\d{4})\b""")
    private val MOBILE_REGEX = Regex("""(?<!\d)([6-9]\d{9})(?!\d)""")
    private val DATE_DMY_REGEX = Regex("""\b(\d{1,2})[/.\-](\d{1,2})[/.\-](\d{2,4})\b""")
    private val DATE_TEXT_REGEX = Regex(
        """\b(\d{1,2})[\s\-/](Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Sept|Oct|Nov|Dec)[a-z]*[\s\-/,]+(\d{2,4})\b""",
        RegexOption.IGNORE_CASE,
    )
    private val DATE_YMD_REGEX = Regex("""\b(20\d{2})[/.\-](\d{1,2})[/.\-](\d{1,2})\b""")
    private val UNIT_PATTERN =
        """TONS?|TONNES?|MT|MTS|KG|KGS|QTL|QUINTAL|BAG|BAGS|PCS|PIECES|NOS|NO|BOX|BOXES|MTR|MTRS|LTR|LTRS|CFT|CUM|SET|UNIT|UNITS|PKT|PACK|DRUM|TIN|ROLL|SQFT|SQM"""
    private val QTY_UNIT_REGEX = Regex(
        """(\d+(?:,\d{3})*(?:\.\d+)?)\s*($UNIT_PATTERN)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val NUMBER_TOKEN_REGEX = Regex("""(?:₹|Rs\.?|INR)?\s*(\d{1,3}(?:,\d{2,3})*(?:\.\d{1,3})?|\d+(?:\.\d{1,3})?)""")

    private val GST_STATE_CODE_MAP = mapOf(
        "01" to "Jammu & Kashmir",
        "02" to "Himachal Pradesh",
        "03" to "Punjab",
        "04" to "Chandigarh",
        "05" to "Uttarakhand",
        "06" to "Haryana",
        "07" to "Delhi",
        "08" to "Rajasthan",
        "09" to "Uttar Pradesh",
        "10" to "Bihar",
        "11" to "Sikkim",
        "12" to "Arunachal Pradesh",
        "13" to "Nagaland",
        "14" to "Manipur",
        "15" to "Mizoram",
        "16" to "Tripura",
        "17" to "Meghalaya",
        "18" to "Assam",
        "19" to "West Bengal",
        "20" to "Jharkhand",
        "21" to "Odisha",
        "22" to "Chhattisgarh",
        "23" to "Madhya Pradesh",
        "24" to "Gujarat",
        "27" to "Maharashtra",
        "29" to "Karnataka",
        "30" to "Goa",
        "32" to "Kerala",
        "33" to "Tamil Nadu",
        "34" to "Puducherry",
        "36" to "Telangana",
        "37" to "Andhra Pradesh",
        "38" to "Ladakh",
    )

    private val MONTH_MAP = mapOf(
        "jan" to "01", "feb" to "02", "mar" to "03", "apr" to "04",
        "may" to "05", "jun" to "06", "jul" to "07", "aug" to "08",
        "sep" to "09", "sept" to "09", "oct" to "10", "nov" to "11", "dec" to "12",
    )

    fun looksLikeTallyXml(rawText: String): Boolean {
        val sample = rawText.take(4000).uppercase(Locale.US)
        return sample.contains("<VOUCHER") ||
            sample.contains("<TALLYMESSAGE") ||
            (sample.contains("<ENVELOPE") && sample.contains("VOUCHER"))
    }

    /**
     * Parses Tally XML backups (Tally Prime / ERP9 / RedBill Export-to-Tally),
     * including files named tallybackup.txt.
     */
    fun parseTallyXml(
        rawText: String,
        fileName: String,
        sellerState: String,
        defaultBillType: BillType,
    ): List<BulkBillDraft> {
        val voucherRegex = Regex("""<VOUCHER\b[^>]*>.*?</VOUCHER>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val matches = voucherRegex.findAll(rawText).toList()
        if (matches.isEmpty()) return emptyList()

        val drafts = mutableListOf<BulkBillDraft>()
        matches.forEachIndexed { idx, match ->
            val block = match.value
            val vchType = extractXmlTag(block, "VOUCHERTYPENAME")
                .ifBlank { extractXmlAttr(block, "VCHTYPE") }

            // Skip purely accounting vouchers (Receipt/Payment/Contra) unless they contain inventory lines
            val hasInventory = block.contains("INVENTORYENTRIES.LIST", ignoreCase = true)
            val isSale = vchType.contains("sale", ignoreCase = true) || vchType.contains("tax invoice", ignoreCase = true)
            val isPurchase = vchType.contains("purch", ignoreCase = true) || vchType.contains("buy", ignoreCase = true)
            if (!hasInventory && !isSale && !isPurchase) {
                val lowerType = vchType.lowercase(Locale.US)
                if (lowerType.contains("receipt") || lowerType.contains("payment") || lowerType.contains("contra") || lowerType.contains("journal")) {
                    return@forEachIndexed
                }
            }

            val billType = when {
                isPurchase -> BillType.PURCHASE
                isSale -> BillType.SALE
                else -> defaultBillType
            }

            val invoiceNo = extractXmlTag(block, "VOUCHERNUMBER")
                .ifBlank { extractXmlTag(block, "REFERENCE") }
                .ifBlank { "TALLY-${idx + 1}" }

            val rawDate = extractXmlTag(block, "DATE")
            val formattedDate = formatTallyDate(rawDate).ifBlank { IndianGstCalculator.todayFormatted() }

            val buyerName = extractXmlTag(block, "PARTYLEDGERNAME")
                .ifBlank { extractXmlTag(block, "PARTYNAME") }
                .ifBlank { extractXmlTag(block, "BASICBUYERNAME") }
                .ifBlank { "Tally Party ${idx + 1}" }

            val buyerGstin = extractXmlTag(block, "PARTYGSTIN")
                .ifBlank { extractXmlTag(block, "CONSIGNEEGSTIN") }
                .uppercase(Locale.US)

            val buyerState = extractXmlTag(block, "PLACEOFSUPPLY")
                .ifBlank { extractXmlTag(block, "STATENAME") }
                .ifBlank { extractXmlTag(block, "CONSIGNEESTATENAME") }
                .ifBlank { stateFromGstin(buyerGstin) }
                .ifBlank { sellerState }

            val addressLines = extractAllXmlTags(block, "ADDRESS").filter { it.isNotBlank() }
            val buyerAddress = addressLines.joinToString(", ")

            val vehicleNo = extractXmlTag(block, "BASICSHIPVESSELNO")
                .ifBlank { extractXmlTag(block, "VEHICLENO") }
                .uppercase(Locale.US)
            val ewayBill = extractXmlTag(block, "EWAYBILLNO")
                .ifBlank { extractXmlTag(block, "BILLNO") }
            val deliveryNote = extractXmlTag(block, "BASICSHIPDOCUMENTNO")
            val paymentMode = extractXmlTag(block, "BASICDUEDATEOFPYMT")
            val consigneeName = extractXmlTag(block, "CONSIGNEEMAILINGNAME")
                .ifBlank { extractXmlTag(block, "BASICBUYERNAME") }
                .takeIf { !it.equals(buyerName, ignoreCase = true) }
                .orEmpty()
            val destination = extractXmlTag(block, "BASICFINALDESTINATION")
            val dispatchedThrough = extractXmlTag(block, "BASICSHIPPEDBY")

            // Detect tax amounts & type from ledger entries
            var igstLedgerAmt = 0.0
            var cgstLedgerAmt = 0.0
            var sgstLedgerAmt = 0.0
            var detectedLedgerGstRate = 0.0
            var partyLedgerTotal = 0.0

            val ledgerRegex = Regex(
                """<(?:ALL)?LEDGERENTRIES\.LIST\b[^>]*>.*?</(?:ALL)?LEDGERENTRIES\.LIST>""",
                setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
            )
            ledgerRegex.findAll(block).forEach { ledgerMatch ->
                val lBlock = ledgerMatch.value
                val ledgerName = extractXmlTag(lBlock, "LEDGERNAME")
                val amount = abs(parseNum(extractXmlTag(lBlock, "AMOUNT")))
                val upper = ledgerName.uppercase(Locale.US)
                when {
                    upper.contains("IGST") -> {
                        igstLedgerAmt += amount
                        extractGstPercentFromText(ledgerName)?.let { detectedLedgerGstRate = it }
                    }
                    upper.contains("CGST") -> {
                        cgstLedgerAmt += amount
                        extractGstPercentFromText(ledgerName)?.let {
                            detectedLedgerGstRate = if (it <= 14.0) it * 2.0 else it
                        }
                    }
                    upper.contains("SGST") || upper.contains("UTGST") -> {
                        sgstLedgerAmt += amount
                    }
                    ledgerName.equals(buyerName, ignoreCase = true) -> {
                        if (amount > partyLedgerTotal) partyLedgerTotal = amount
                    }
                }
            }

            // Parse inventory line items
            val items = mutableListOf<InvoiceLineItem>()
            val invRegex = Regex(
                """<(?:ALL)?INVENTORYENTRIES\.LIST\b[^>]*>.*?</(?:ALL)?INVENTORYENTRIES\.LIST>""",
                setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
            )
            invRegex.findAll(block).forEach { invMatch ->
                val iBlock = invMatch.value
                val stockName = extractXmlTag(iBlock, "STOCKITEMNAME")
                    .ifBlank { extractXmlTag(iBlock, "BASICUSERDESCRIPTION") }
                    .ifBlank { "Goods / Material" }
                val rawQty = extractXmlTag(iBlock, "BILLEDQTY").ifBlank { extractXmlTag(iBlock, "ACTUALQTY") }
                val (qty, unitFromQty) = parseQtyAndUnit(rawQty)
                val rawRate = extractXmlTag(iBlock, "RATE")
                val rateParsed = parseRateFromTally(rawRate)
                val amount = abs(parseNum(extractXmlTag(iBlock, "AMOUNT")))
                val unitFromRate = rawRate.substringAfter("/", "").trim().uppercase(Locale.US)
                val unit = unitFromQty.ifBlank { unitFromRate }.ifBlank { "TON" }.take(20)
                val finalQty = if (qty > 0.0) qty else 1.0
                val finalRate = if (rateParsed > 0.0) rateParsed else if (amount > 0.0) amount / finalQty else 0.0
                val hsn = extractXmlTag(iBlock, "GSTHSNCODE")
                    .ifBlank { extractXmlTag(iBlock, "HSNCODE") }
                    .ifBlank { extractXmlTag(iBlock, "GSTHSNNAME") }
                val itemGst = parseNum(extractXmlTag(iBlock, "GSTRATE"))
                    .let { if (it > 0.0) it else detectedLedgerGstRate }

                items.add(
                    InvoiceLineItem(
                        description = stockName.take(150),
                        hsnSac = hsn.take(20),
                        quantity = finalQty,
                        rate = finalRate,
                        unit = unit,
                        gstRate = itemGst.coerceIn(0.0, 100.0),
                    ),
                )
            }

            val totalTaxAmt = igstLedgerAmt + cgstLedgerAmt + sgstLedgerAmt
            if (items.isEmpty()) {
                val taxableFallback = (partyLedgerTotal - totalTaxAmt).coerceAtLeast(0.0)
                val inferredRate = if (taxableFallback > 0.0 && totalTaxAmt > 0.0) {
                    snapCommonGstRate((totalTaxAmt / taxableFallback) * 100.0)
                } else {
                    detectedLedgerGstRate
                }
                val narrationHint = extractXmlTag(block, "BASICUSERDESCRIPTION")
                    .ifBlank { extractXmlTag(block, "NARRATION") }
                    .take(80)
                if (taxableFallback > 0.0 || partyLedgerTotal > 0.0) {
                    items.add(
                        InvoiceLineItem(
                            description = narrationHint.ifBlank { vchType }.ifBlank { "Goods / Material" },
                            quantity = 1.0,
                            rate = if (taxableFallback > 0.0) taxableFallback else partyLedgerTotal,
                            unit = "TON",
                            gstRate = inferredRate,
                        ),
                    )
                } else {
                    return@forEachIndexed
                }
            } else if (totalTaxAmt > 0.0 && items.all { it.gstRate == 0.0 }) {
                val taxableSum = items.sumOf { it.quantity * it.rate }
                if (taxableSum > 0.0) {
                    val inferred = snapCommonGstRate((totalTaxAmt / taxableSum) * 100.0)
                    for (k in items.indices) {
                        items[k] = items[k].copy(gstRate = inferred)
                    }
                }
            }

            val taxType = when {
                igstLedgerAmt > 0.0 -> TaxType.IGST
                cgstLedgerAmt > 0.0 || sgstLedgerAmt > 0.0 -> TaxType.CGST_SGST
                items.all { it.gstRate == 0.0 } -> TaxType.EXEMPT
                else -> IndianGstCalculator.detectTaxType(sellerState, buyerState)
            }

            val invoice = IndianGstCalculator.recalculateInvoice(
                Invoice(
                    invoiceNumber = invoiceNo.take(50),
                    invoiceDate = formattedDate.take(30),
                    billType = billType.name,
                    paymentStatus = PaymentStatus.UNPAID.name,
                    paymentMode = paymentMode.take(80),
                    source = InvoiceSource.BULK_CSV.name,
                    ewayBillNumber = ewayBill.take(50),
                    deliveryNote = deliveryNote.take(100),
                    vehicleNumber = vehicleNo.take(40),
                    buyerName = buyerName.take(150),
                    buyerAddress = buyerAddress.take(400),
                    buyerGstin = buyerGstin.take(25),
                    buyerState = buyerState.take(100),
                    consigneeName = consigneeName.take(150),
                    dispatchedThrough = dispatchedThrough.take(100),
                    destination = destination.take(150),
                    taxType = taxType.name,
                    items = items.take(50),
                ),
            )
            drafts.add(
                BulkBillDraft(
                    localId = UUID.randomUUID().toString(),
                    fileName = fileName,
                    sourceFormat = "TALLY_XML",
                    invoice = invoice,
                ),
            )
        }
        return drafts
    }

    /**
     * Parses unstructured bill text (OCR output from a PDF page or photo, RedBill/Tally text dump,
     * or WhatsApp pasted bills). Automatically splits multi-bill text into separate invoices.
     */
    fun parseUnstructuredText(
        rawText: String,
        fileName: String,
        sourceFormat: String,
        sellerState: String,
        defaultBillType: BillType,
        pageIndex: Int? = null,
        sellerGstin: String = "",
    ): List<BulkBillDraft> {
        val cleaned = rawText.replace("\r\n", "\n").replace("\r", "\n").trim()
        if (cleaned.length < 15) return emptyList()

        val sections = splitMultiBillSections(cleaned)

        val drafts = mutableListOf<BulkBillDraft>()
        sections.forEachIndexed { idx, section ->
            val seqNumber = pageIndex ?: (idx + 1)
            val parsed = parseSingleBillSection(
                text = section,
                fileName = fileName,
                sourceFormat = sourceFormat,
                sellerState = sellerState,
                defaultBillType = defaultBillType,
                fallbackIndex = seqNumber,
                pageIndex = pageIndex,
                sellerGstin = sellerGstin,
            )
            if (parsed != null) drafts.add(parsed)
        }
        return drafts
    }

    private fun splitMultiBillSections(text: String): List<String> {
        val lines = text.lines()
        val splitIndices = mutableListOf<Int>()

        lines.forEachIndexed { index, rawLine ->
            val trimmed = rawLine.trim()
            val upper = trimmed.uppercase(Locale.US)
            val isHardBoundary =
                upper == "TAX INVOICE" ||
                    upper == "RETAIL INVOICE" ||
                    upper == "BILL OF SUPPLY" ||
                    upper == "PURCHASE INVOICE" ||
                    upper == "CREDIT NOTE" ||
                    upper.startsWith("TAX INVOICE ") ||
                    Regex("""^[-=_*]{8,}$""").matches(trimmed) ||
                    (index > 0 && Regex("""^(?:INVOICE|BILL|VOUCHER)\s*(?:NO\.?|NUMBER|#)\s*[:\-]""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed))

            if (isHardBoundary) {
                val last = splitIndices.lastOrNull()
                // Require at least 4 lines between invoice starts so repeated labels inside one invoice don't over-split
                if (last == null || index - last >= 5) {
                    splitIndices.add(index)
                }
            }
        }

        if (splitIndices.size <= 1) return listOf(text)

        val sections = mutableListOf<String>()
        for (i in splitIndices.indices) {
            val start = splitIndices[i]
            val end = if (i + 1 < splitIndices.size) splitIndices[i + 1] else lines.size
            val chunk = lines.subList(start, end).joinToString("\n").trim()
            if (chunk.length >= 25) sections.add(chunk)
        }
        return if (sections.isEmpty()) listOf(text) else sections
    }

    private fun parseSingleBillSection(
        text: String,
        fileName: String,
        sourceFormat: String,
        sellerState: String,
        defaultBillType: BillType,
        fallbackIndex: Int,
        pageIndex: Int? = null,
        sellerGstin: String = "",
    ): BulkBillDraft? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null

        val upperAll = text.uppercase(Locale.US)
        val cleanSellerGstin = sellerGstin.trim().uppercase(Locale.US)

        // Detect top-header Seller GSTIN (anything appearing BEFORE "Buyer (Bill To)") so we never assign it to Buyer
        val topHeaderSellerGstin = extractTopSellerGstin(lines)
        val excludedSellerGstins = setOf(cleanSellerGstin, topHeaderSellerGstin).filter { it.isNotBlank() }.toSet()

        // 1. Invoice / Bill Number
        val invoiceNo = extractInvoiceNumber(lines)
            ?: "BILL-$fallbackIndex"

        // 2. Date
        val invoiceDate = extractDate(lines) ?: IndianGstCalculator.todayFormatted()

        // 3. Bill Type
        val billType = when {
            upperAll.contains("PURCHASE INVOICE") || upperAll.contains("PURCHASE BILL") || upperAll.contains("PURCHASE VOUCHER") -> BillType.PURCHASE
            upperAll.contains("TAX INVOICE") || upperAll.contains("SALE INVOICE") || upperAll.contains("SALES INVOICE") -> BillType.SALE
            else -> defaultBillType
        }

        // 4. Buyer GSTIN strictly from Buyer (Bill To) block, NEVER Seller's GSTIN
        val allGstins = GSTIN_REGEX.findAll(upperAll).map { it.groupValues[1] }.distinct().toList()
        val buyerGstin = extractLabeledBuyerGstin(lines, excludedSellerGstins)
            ?: allGstins.firstOrNull { it !in excludedSellerGstins }.orEmpty()

        // 5. Buyer Name & Address (left column only, right-side labels stripped)
        val (buyerName, buyerAddress) = extractBuyerNameAndAddress(lines, fallbackIndex)

        // 5b. Distinct Consignee (Ship To) block if present on the bill
        val (consigneeName, consigneeAddress, consigneeState) = extractConsigneeDetails(lines)

        // 6. Buyer State — ALWAYS prioritize Buyer GSTIN first 2 digits (e.g. 09 -> Uttar Pradesh)
        val buyerState = stateFromGstin(buyerGstin).takeIf { it.isNotBlank() }
            ?: extractBuyerBlockState(lines)
            ?: extractLabeledState(lines)
            ?: sellerState

        // 7. Vehicle No, E-Way Bill, Mobile, Payment Mode
        val vehicleNo = extractVehicleNumber(lines, upperAll)
        val ewayBill = extractEwayBill(lines)
        val buyerMobile = extractBuyerMobile(lines)
        val paymentMode = extractLabeledValue(
            lines,
            listOf("mode/terms of payment", "payment mode", "mode of payment", "terms of payment", "payment terms"),
        )

        // 8. Tax type & GST %
        val hasIgst = upperAll.contains("IGST")
        val hasCgstSgst = upperAll.contains("CGST") || upperAll.contains("SGST") || upperAll.contains("UTGST")
        val detectedGstRate = detectOverallGstRate(lines)

        // 9. Detect summary totals first so line item math validation can cross-verify Qty * Rate == Taxable Value
        val summaryGrandTotal = extractSummaryAmount(
            lines,
            listOf("grand total", "invoice total", "net payable", "net amount", "bill amount", "total amount", "payable amount", "total"),
        )
        val summaryTaxable = extractSummaryAmount(
            lines,
            listOf("taxable value", "taxable amount", "sub total", "subtotal", "assessable value"),
        )
        val summaryTax = extractSummaryAmount(
            lines,
            listOf("total tax", "igst", "gst amount", "tax amount"),
        )

        // 10. Extract line items with strict Tally/Busy table column separation & math validation
        val extractedItems = extractLineItems(lines, detectedGstRate, summaryTaxable)

        val finalItems = mutableListOf<InvoiceLineItem>()
        if (extractedItems.isNotEmpty()) {
            finalItems.addAll(extractedItems)
        } else {
            val inferredGst = when {
                detectedGstRate > 0.0 -> detectedGstRate
                summaryTaxable > 0.0 && summaryTax > 0.0 -> snapCommonGstRate((summaryTax / summaryTaxable) * 100.0)
                summaryTaxable > 0.0 && summaryGrandTotal > summaryTaxable ->
                    snapCommonGstRate(((summaryGrandTotal - summaryTaxable) / summaryTaxable) * 100.0)
                else -> 0.0
            }
            val baseAmount = when {
                summaryTaxable > 0.0 -> summaryTaxable
                summaryGrandTotal > 0.0 && inferredGst > 0.0 ->
                    IndianGstCalculator.round2(summaryGrandTotal / (1.0 + inferredGst / 100.0))
                summaryGrandTotal > 0.0 -> summaryGrandTotal
                else -> 0.0
            }

            // Skip completely empty non-invoice cover/summary pages
            if (baseAmount <= 0.0 && buyerGstin.isBlank() && invoiceNo == "BILL-$fallbackIndex") {
                return null
            }

            val fallbackDesc = extractFirstGoodsHint(lines) ?: "Goods / Material"
            val fallbackHsn = extractFirstHsn(lines)
            val fallbackQtyUnit = extractFirstQtyUnit(lines)
            val qty = fallbackQtyUnit?.first?.takeIf { it > 0.0 } ?: 1.0
            val unit = fallbackQtyUnit?.second ?: "TON"
            val rate = if (baseAmount > 0.0 && qty > 0.0) IndianGstCalculator.round2(baseAmount / qty) else 0.0

            finalItems.add(
                IndianGstCalculator.validateAndFixLineItemMath(
                    item = InvoiceLineItem(
                        description = fallbackDesc.take(150),
                        hsnSac = fallbackHsn.take(20),
                        quantity = qty,
                        rate = rate,
                        unit = unit.take(20),
                        gstRate = inferredGst,
                    ),
                    extractedTaxableAmount = baseAmount,
                    summaryTaxable = summaryTaxable,
                    singleItemInvoice = true,
                ),
            )
        }

        val sellerCode = IndianGstCalculator.stateCodeFor(sellerState, cleanSellerGstin.ifBlank { topHeaderSellerGstin })
        val buyerCode = IndianGstCalculator.stateCodeFor(buyerState, buyerGstin)
        val effectiveTaxType = when {
            finalItems.all { it.gstRate == 0.0 } && !hasIgst && !hasCgstSgst -> TaxType.EXEMPT
            sellerCode.isNotBlank() && buyerCode.isNotBlank() ->
                if (sellerCode == buyerCode) TaxType.CGST_SGST else TaxType.IGST
            hasIgst && !hasCgstSgst -> TaxType.IGST
            hasCgstSgst && !hasIgst -> TaxType.CGST_SGST
            else -> IndianGstCalculator.detectTaxType(sellerState, buyerState)
        }

        val invoice = IndianGstCalculator.recalculateInvoice(
            Invoice(
                invoiceNumber = invoiceNo.take(50),
                invoiceDate = invoiceDate.take(30),
                billType = billType.name,
                paymentStatus = if (upperAll.contains("PAID") && !upperAll.contains("UNPAID")) {
                    PaymentStatus.PAID.name
                } else {
                    PaymentStatus.UNPAID.name
                },
                paymentMode = paymentMode.take(80),
                source = InvoiceSource.BULK_AI.name,
                ewayBillNumber = ewayBill.take(50),
                vehicleNumber = vehicleNo.take(40),
                buyerName = buyerName.take(150),
                buyerAddress = buyerAddress.take(400),
                buyerGstin = buyerGstin.take(25),
                buyerState = buyerState.take(100),
                buyerMobile = buyerMobile.take(30),
                consigneeName = consigneeName.take(150),
                consigneeAddress = consigneeAddress.take(400),
                consigneeState = consigneeState.take(100),
                taxType = effectiveTaxType.name,
                items = finalItems.take(50),
            ),
        )

        return BulkBillDraft(
            localId = UUID.randomUUID().toString(),
            fileName = if (pageIndex != null) "$fileName (Pg $pageIndex)" else fileName,
            sourceFormat = sourceFormat,
            invoice = invoice,
        )
    }

    private fun extractInvoiceNumber(lines: List<String>): String? {
        val labelRegex = Regex(
            """(?:invoice\s*no\.?|inv\.?\s*no\.?|bill\s*no\.?|voucher\s*no\.?|invoice\s*number|bill\s*number|receipt\s*no\.?)\s*[:#\-]?\s*([A-Za-z0-9][A-Za-z0-9/\-_]{0,30})""",
            RegexOption.IGNORE_CASE,
        )
        for (i in lines.indices) {
            val line = lines[i]
            val match = labelRegex.find(line)
            if (match != null) {
                val candidate = match.groupValues[1].trim()
                if (candidate.isNotBlank() && !candidate.equals("dated", ignoreCase = true) && !candidate.equals("date", ignoreCase = true)) {
                    return candidate
                }
            }
            // Sometimes OCR puts "Invoice No." on one line and the number on the very next line
            if (Regex("""^(?:invoice|inv\.?|bill|voucher)\s*(?:no\.?|number)\s*[:#\-]?$""", RegexOption.IGNORE_CASE).matches(line) &&
                i + 1 < lines.size
            ) {
                val next = lines[i + 1].trim().split(Regex("""\s+""")).firstOrNull().orEmpty()
                if (Regex("""^[A-Za-z0-9][A-Za-z0-9/\-_]{0,25}$""").matches(next) &&
                    !next.equals("dated", ignoreCase = true)
                ) {
                    return next
                }
            }
        }
        return null
    }

    private fun extractDate(lines: List<String>): String? {
        // Prioritize lines that contain "Date" / "Dated"
        val prioritized = lines.filter { it.contains("date", ignoreCase = true) } + lines
        for (line in prioritized) {
            DATE_DMY_REGEX.find(line)?.let { m ->
                val d = m.groupValues[1].toIntOrNull() ?: return@let
                val mo = m.groupValues[2].toIntOrNull() ?: return@let
                val yRaw = m.groupValues[3]
                val y = if (yRaw.length == 2) "20$yRaw" else yRaw
                if (d in 1..31 && mo in 1..12) {
                    return String.format(Locale.US, "%02d/%02d/%s", d, mo, y)
                }
            }
            DATE_TEXT_REGEX.find(line)?.let { m ->
                val d = m.groupValues[1].toIntOrNull() ?: return@let
                val monKey = m.groupValues[2].lowercase(Locale.US).take(3)
                val mo = MONTH_MAP[monKey] ?: return@let
                val yRaw = m.groupValues[3]
                val y = if (yRaw.length == 2) "20$yRaw" else yRaw
                if (d in 1..31) {
                    return String.format(Locale.US, "%02d/%s/%s", d, mo, y)
                }
            }
            DATE_YMD_REGEX.find(line)?.let { m ->
                val y = m.groupValues[1]
                val mo = m.groupValues[2].toIntOrNull() ?: return@let
                val d = m.groupValues[3].toIntOrNull() ?: return@let
                if (d in 1..31 && mo in 1..12) {
                    return String.format(Locale.US, "%02d/%02d/%s", d, mo, y)
                }
            }
        }
        return null
    }

    private fun extractTopSellerGstin(lines: List<String>): String {
        for (line in lines) {
            val lower = line.lowercase(Locale.US)
            if (lower.contains("buyer (bill to)") || lower.contains("buyer(bill to)") || lower.startsWith("buyer") || lower.startsWith("bill to")) {
                break
            }
            val found = GSTIN_REGEX.find(line.uppercase(Locale.US))?.groupValues?.get(1)
            if (found != null) return found
        }
        return ""
    }

    private fun extractLabeledBuyerGstin(lines: List<String>, excludedSellerGstins: Set<String>): String? {
        var inBuyerBlock = false
        for (line in lines) {
            val leftCol = extractLeftColumn(line)
            val lower = leftCol.lowercase(Locale.US)
            if (lower.contains("buyer (bill to)") || lower.contains("buyer(bill to)") || lower.contains("bill to") || lower.contains("billed to") || lower.contains("party name") || lower.contains("customer")) {
                inBuyerBlock = true
            }
            if (inBuyerBlock) {
                val found = GSTIN_REGEX.find(leftCol.uppercase(Locale.US))?.groupValues?.get(1)
                    ?: GSTIN_REGEX.find(line.uppercase(Locale.US))?.groupValues?.get(1)
                if (found != null && found !in excludedSellerGstins) return found
            }
            if (lower.contains("consignee") || lower.contains("ship to") || lower.contains("description of goods") || lower.contains("particulars") || lower.contains("hsn/sac")) {
                if (inBuyerBlock) break
            }
        }
        return null
    }

    private fun extractBuyerBlockState(lines: List<String>): String? {
        var inBuyerBlock = false
        for (line in lines) {
            val leftCol = extractLeftColumn(line)
            val lower = leftCol.lowercase(Locale.US)
            if (lower.contains("buyer (bill to)") || lower.contains("buyer(bill to)") || lower.contains("bill to") || lower.contains("billed to")) {
                inBuyerBlock = true
                continue
            }
            if (inBuyerBlock) {
                if (lower.contains("consignee") || lower.contains("ship to") || lower.contains("description of goods") || lower.contains("hsn/sac")) {
                    break
                }
                for (state in IndianGstCalculator.INDIAN_STATES) {
                    if (leftCol.contains(state, ignoreCase = true)) return state
                }
            }
        }
        return null
    }

    private fun extractConsigneeDetails(lines: List<String>): Triple<String, String, String> {
        val consigneeTriggers = listOf(
            "consignee (ship to)",
            "consignee(ship to)",
            "shipped to / consignee",
            "shipped to",
            "consignee",
            "ship to",
        )
        for (i in lines.indices) {
            val leftCol = extractLeftColumn(lines[i])
            val lower = leftCol.lowercase(Locale.US)
            val trigger = consigneeTriggers.firstOrNull { t ->
                lower.startsWith(t) || lower.contains("$t:")
            } ?: continue

            val afterColon = leftCol.substringAfter(":", "").trim()
            val afterTrigger = if (afterColon.isNotBlank()) {
                afterColon
            } else {
                val idx = lower.indexOf(trigger)
                leftCol.substring(idx + trigger.length).trimStart(':', '-', ' ', '.', ')').trim()
            }
            var name = stripRightSideInvoiceLabels(afterTrigger)
            val addrParts = mutableListOf<String>()
            var state = ""

            var cursor = i + 1
            while (cursor < lines.size && cursor <= i + 4) {
                val nextLeft = stripRightSideInvoiceLabels(extractLeftColumn(lines[cursor]))
                val nextLower = nextLeft.lowercase(Locale.US)
                if (nextLeft.isBlank() ||
                    nextLower.startsWith("sr") ||
                    nextLower.startsWith("sl") ||
                    nextLower.startsWith("description") ||
                    nextLower.startsWith("particulars") ||
                    nextLower.startsWith("hsn") ||
                    nextLower.startsWith("place of supply")
                ) {
                    break
                }
                if (GSTIN_REGEX.containsMatchIn(nextLeft.uppercase(Locale.US))) {
                    cursor++
                    continue
                }
                IndianGstCalculator.INDIAN_STATES.firstOrNull { st ->
                    nextLeft.contains(st, ignoreCase = true)
                }?.let { matchedState ->
                    if (state.isBlank()) state = matchedState
                }
                if (name.isBlank()) {
                    name = nextLeft
                } else {
                    addrParts.add(nextLeft)
                }
                cursor++
            }
            if (name.isNotBlank()) {
                return Triple(name, addrParts.joinToString(", "), state)
            }
        }
        return Triple("", "", "")
    }

    private fun extractLeftColumn(line: String): String {
        val pipeSplit = line.substringBefore("||").trim()
        return stripRightSideInvoiceLabels(pipeSplit)
    }

    private fun extractBuyerNameAndAddress(lines: List<String>, fallbackIndex: Int): Pair<String, String> {
        val buyerTriggers = listOf(
            "buyer (bill to)",
            "buyer(bill to)",
            "bill to",
            "billed to",
            "buyer name",
            "party name",
            "customer name",
            "customer",
            "buyer",
            "party",
            "m/s",
        )
        for (i in lines.indices) {
            val leftLine = extractLeftColumn(lines[i])
            val lower = leftLine.lowercase(Locale.US)
            // Skip right-column "Buyer's Order No."
            if (lower.startsWith("buyer's order") || lower.startsWith("buyers order")) continue

            val trigger = buyerTriggers.firstOrNull { t ->
                lower.startsWith(t) || lower.contains("$t:") || lower.contains("$t ")
            } ?: continue

            val afterColon = leftLine.substringAfter(":", "").trim()
            val afterTrigger = if (afterColon.isNotBlank()) {
                afterColon
            } else {
                val idx = lower.indexOf(trigger)
                leftLine.substring(idx + trigger.length).trimStart(':', '-', ' ', '.', ')').trim()
            }

            val cleanedInline = stripRightSideInvoiceLabels(afterTrigger)
            var name = cleanedInline
            val addrParts = mutableListOf<String>()

            var cursor = i + 1
            while (cursor < lines.size && cursor <= i + 5) {
                val nextLine = extractLeftColumn(lines[cursor])
                val nextLower = nextLine.lowercase(Locale.US)
                if (nextLine.isBlank() ||
                    nextLower.startsWith("gstin") ||
                    nextLower.startsWith("state") ||
                    nextLower.startsWith("sr") ||
                    nextLower.startsWith("sl") ||
                    nextLower.startsWith("description") ||
                    nextLower.startsWith("consignee") ||
                    nextLower.startsWith("ship to") ||
                    nextLower.startsWith("shipped to") ||
                    nextLower.startsWith("item")
                ) {
                    break
                }
                if (GSTIN_REGEX.containsMatchIn(nextLine.uppercase(Locale.US))) {
                    break
                }
                if (MOBILE_REGEX.matches(nextLine.replace(Regex("""[^\d]"""), ""))) {
                    cursor++
                    continue
                }
                if (name.isBlank()) {
                    name = nextLine
                } else {
                    addrParts.add(nextLine)
                }
                cursor++
            }
            if (name.isNotBlank() && name.length >= 2) {
                return name to addrParts.joinToString(", ")
            }
        }
        return "Imported Party $fallbackIndex" to ""
    }

    private fun stripRightSideInvoiceLabels(text: String): String {
        val beforeSep = text.substringBefore("||")
        val cutMarkers = listOf(
            "invoice no", "dated", "delivery note date", "delivery note", "mode/terms",
            "buyer's order", "buyers order", "order no", "dispatched document", "dispatch doc",
            "dispatched through", "terms of delivery", "destination", "eway bill", "e-way",
            "vehicle number", "vehicle no", "motor vehicle", "place of supply", " date",
        )
        val lower = beforeSep.lowercase(Locale.US)
        var end = beforeSep.length
        for (marker in cutMarkers) {
            val pos = lower.indexOf(marker)
            if (pos in 0 until end) {
                // If the entire string starts with a right-side label, return empty!
                if (pos == 0) return ""
                end = pos
            }
        }
        return beforeSep.substring(0, end).trim(' ', '|', '-', ':', ',')
    }

    private fun extractLabeledState(lines: List<String>): String? {
        val stateLines = lines.filter {
            it.contains("state", ignoreCase = true) || it.contains("place of supply", ignoreCase = true)
        }
        for (line in stateLines.reversed()) {
            for (state in IndianGstCalculator.INDIAN_STATES) {
                if (line.contains(state, ignoreCase = true)) return state
            }
        }
        return null
    }

    private fun extractVehicleNumber(lines: List<String>, upperAll: String): String {
        val vehicleLines = lines.filter {
            it.contains("vehicle", ignoreCase = true) ||
                it.contains("truck", ignoreCase = true) ||
                it.contains("lorry", ignoreCase = true) ||
                it.contains("motor", ignoreCase = true)
        }
        for (l in vehicleLines) {
            VEHICLE_REGEX.find(l.uppercase(Locale.US))?.let {
                return it.groupValues[1].replace(" ", "").replace("-", "")
            }
        }
        return VEHICLE_REGEX.find(upperAll)?.groupValues?.get(1)?.replace(" ", "")?.replace("-", "").orEmpty()
    }

    private fun extractEwayBill(lines: List<String>): String {
        for (l in lines) {
            if (l.contains("e-way", ignoreCase = true) || l.contains("eway", ignoreCase = true)) {
                Regex("""\b(\d{12})\b""").find(l)?.let { return it.groupValues[1] }
            }
        }
        return ""
    }

    private fun extractBuyerMobile(lines: List<String>): String {
        val phoneLines = lines.filter {
            it.contains("mob", ignoreCase = true) || it.contains("phone", ignoreCase = true) || it.contains("contact", ignoreCase = true)
        }
        for (l in phoneLines.reversed()) {
            MOBILE_REGEX.find(l)?.let { return it.groupValues[1] }
        }
        return ""
    }

    private fun extractLabeledValue(lines: List<String>, labels: List<String>): String {
        for (line in lines) {
            val lower = line.lowercase(Locale.US)
            for (label in labels) {
                val idx = lower.indexOf(label)
                if (idx >= 0) {
                    val tail = line.substring(idx + label.length).trimStart(':', '-', ' ')
                    if (tail.isNotBlank()) return tail.take(80)
                }
            }
        }
        return ""
    }

    private fun detectOverallGstRate(lines: List<String>): Double {
        var igstRate = 0.0
        var cgstRate = 0.0
        var sgstRate = 0.0
        var genericGstRate = 0.0

        for (line in lines) {
            val upper = line.uppercase(Locale.US)
            val pct = extractGstPercentFromText(line) ?: continue
            when {
                upper.contains("IGST") -> igstRate = maxOf(igstRate, pct)
                upper.contains("CGST") -> cgstRate = maxOf(cgstRate, pct)
                upper.contains("SGST") || upper.contains("UTGST") -> sgstRate = maxOf(sgstRate, pct)
                upper.contains("GST") || upper.contains("TAX") -> genericGstRate = maxOf(genericGstRate, pct)
            }
        }
        return when {
            igstRate > 0.0 -> igstRate
            cgstRate > 0.0 && sgstRate > 0.0 -> cgstRate + sgstRate
            cgstRate > 0.0 -> cgstRate * 2.0
            sgstRate > 0.0 -> sgstRate * 2.0
            genericGstRate > 0.0 -> genericGstRate
            else -> 0.0
        }
    }

    private fun extractGstPercentFromText(text: String): Double? {
        val match = Regex("""(\d{1,2}(?:\.\d{1,2})?)\s*%""").find(text) ?: return null
        val v = match.groupValues[1].toDoubleOrNull() ?: return null
        return if (v in 0.0..40.0) v else null
    }

    private fun normalizeOcrItemLine(rawLine: String): String {
        var s = rawLine
            .replace("||", " ")
            .replace("|", " ")
            .replace(Regex("""\bT0N\b""", RegexOption.IGNORE_CASE), "TON")
            .replace(Regex("""\bT0NS\b""", RegexOption.IGNORE_CASE), "TONS")
            .replace(Regex("""\b1ON\b""", RegexOption.IGNORE_CASE), "TON")
        // Separate OCR-merged unit + amount tokens like "TON32,116.35" or "MT43.995"
        s = s.replace(Regex("""\b($UNIT_PATTERN)(\d)""", RegexOption.IGNORE_CASE), "$1 $2")
        // Separate OCR-merged number + unit tokens like "43.995TON"
        s = s.replace(Regex("""(\d)($UNIT_PATTERN)\b""", RegexOption.IGNORE_CASE), "$1 $2")
        return s.replace(Regex("""\s{2,}"""), " ").trim()
    }

    private fun findGoodsTableBounds(lines: List<String>): Pair<Int, Int> {
        val startIdx = lines.indexOfFirst { raw ->
            val low = raw.lowercase(Locale.US)
            low.contains("description of goods") ||
                low.contains("goods description") ||
                low.contains("particulars") ||
                low.contains("item name") ||
                (low.contains("hsn") && (low.contains("qty") || low.contains("rate") || low.contains("amount")))
        }
        if (startIdx < 0) return -1 to -1

        var endIdx = lines.size
        for (i in (startIdx + 1) until lines.size) {
            val low = lines[i].lowercase(Locale.US)
            val isTableFooter = low.contains("amount chargeable") ||
                low.contains("our bank") ||
                low.contains("bank details") ||
                low.contains("declaration") ||
                low.contains("grand total") ||
                low.contains("invoice total") ||
                low.contains("hsn/sac") && low.contains("taxable value") ||
                Regex("""^total\b""").containsMatchIn(low.replace("||", " ").trim())
            if (isTableFooter) {
                endIdx = i
                break
            }
        }
        return startIdx to endIdx
    }

    private fun isTableNoiseLine(lower: String): Boolean {
        val noise = listOf(
            "subtotal", "sub total", "grand total", "total amount", "round off", "rounding",
            "igst", "cgst", "sgst", "utgst", "taxable value", "amount chargeable", "declaration",
            "bank details", "a/c no", "ifsc", "authorised signatory", "receiver", "description of goods",
            "hsn/sac", "sl no", "sr no", "s.no", "our bank", "account no", "pan card", "rate per amount",
            "qty rate", "sr.", "sr ", "per amount", "tax rate", "tax amount", "total tax",
        )
        val trimmed = lower.trim()
        if (trimmed.isEmpty()) return true
        if (trimmed == "total" || trimmed.startsWith("total ")) return true
        if (Regex("""^\d{1,2}\.?$""").matches(trimmed)) return true
        if (Regex("""^(?:sr\.?|sl\.?|s\.no\.?|hsn/?sac|qty|quantity|rate|per|unit|amount|goods|description)+$""", RegexOption.IGNORE_CASE)
                .matches(trimmed.replace(Regex("""\s+"""), " "))
        ) {
            return true
        }
        return noise.any { trimmed.contains(it) }
    }

    private fun extractStandaloneDescriptionFromLine(rawLine: String): String {
        val norm = normalizeOcrItemLine(rawLine)
        val lower = norm.lowercase(Locale.US)
        if (isTableNoiseLine(lower)) return ""

        // Strip leading serials ("1.", "1)", "1. 1 ")
        var text = norm
            .replace(Regex("""^\d{1,2}\s*[.)\-:]\s*(?:\d{1,2}\s+)?"""), "")
            .replace(Regex("""^[1-9]\s+(?!(?:mm|cm|m|ft|in|inch|ton|mt|kg|bag|cft|cum)\b)""", RegexOption.IGNORE_CASE), "")
            .trim()

        // Strip trailing 4-8 digit HSN and everything after it
        text = text.replace(Regex("""\s+\b\d{4,8}\b.*$"""), "").trim()
        // Strip trailing decimal numbers / currency / units
        text = text.replace(Regex("""\s+(?:₹|Rs\.?)?\s*\d{1,3}(?:,\d{2,3})*(?:\.\d+)?(?:\s+(?:$UNIT_PATTERN|\d+(?:[.,]\d+)*))*$""", RegexOption.IGNORE_CASE), "").trim()
        text = text.replace(Regex("""\b(?:$UNIT_PATTERN)\b$""", RegexOption.IGNORE_CASE), "").trim()
        text = IndianGstCalculator.cleanItemDescription(text)

        // Must contain at least 2 letters (so "20MM", "MSAND", "DUST", "10mm Grit", "GSB", "RODI" all pass, while pure numbers fail)
        val letterCount = text.count { it.isLetter() }
        if (letterCount < 2 || text.length !in 2..80) return ""
        // Reject buyer/header leakage
        val lowResult = text.lowercase(Locale.US)
        if (lowResult.contains("invoice") || lowResult.contains("gstin") || lowResult.contains("rupees") ||
            lowResult.contains("authorised") || lowResult.contains("buyer") || lowResult.contains("consignee")
        ) {
            return ""
        }
        return text
    }

    private fun extractLineItems(
        lines: List<String>,
        defaultGstRate: Double,
        summaryTaxable: Double = 0.0,
    ): List<InvoiceLineItem> {
        val items = mutableListOf<InvoiceLineItem>()
        val (tableStart, tableEnd) = findGoodsTableBounds(lines)

        // Pattern A: Tally/Busy GST Tax Invoice row where Qty, Rate, Unit(per), Amount are separate columns:
        // e.g. "1. 1 20mm Grit 251710 43.995 730.00 TON 32,116.35" or "1. MSAND 251710 40.500 650.00 TON 26,325.00"
        val tallyRowRegex = Regex(
            """^(?:\d{1,2}\s*[.)\-:]?\s+)?(?:[1-9]\s+(?!(?:mm|cm|m|ft|in|inch)\b))?(.+?)\s+(\d{4,8})\s+(\d+(?:,\d{2,3})*(?:\.\d+)?)\s+(\d+(?:,\d{2,3})*(?:\.\d+)?)\s+($UNIT_PATTERN)\s+(?:₹|Rs\.?)?\s*(\d+(?:,\d{2,3})*(?:\.\d+)?)$""",
            RegexOption.IGNORE_CASE,
        )

        // Helper to parse a single normalized candidate line, with optional fallback description from adjacent table row
        fun tryParseLine(line: String, fallbackDesc: String = "", insideTable: Boolean = false): InvoiceLineItem? {
            val lower = line.lowercase(Locale.US)
            if (isTableNoiseLine(lower)) return null

            // Tier 1: Strict Tally/Busy column pattern: Desc | HSN | Qty | Rate | Unit | Amount
            val tallyMatch = tallyRowRegex.matchEntire(line)
            if (tallyMatch != null) {
                val rawDesc = IndianGstCalculator.cleanItemDescription(tallyMatch.groupValues[1].trim())
                val hsn = tallyMatch.groupValues[2].trim()
                val qty = parseNum(tallyMatch.groupValues[3])
                val rate = parseNum(tallyMatch.groupValues[4])
                val unit = normalizeUnit(tallyMatch.groupValues[5])
                val amount = parseNum(tallyMatch.groupValues[6])
                val gstInLine = extractGstPercentFromText(line) ?: defaultGstRate
                val finalDesc = rawDesc.ifBlank { fallbackDesc }
                if (finalDesc.length >= 2 && qty > 0.0) {
                    return IndianGstCalculator.validateAndFixLineItemMath(
                        item = InvoiceLineItem(
                            description = finalDesc,
                            hsnSac = hsn,
                            quantity = qty,
                            rate = rate,
                            unit = unit,
                            gstRate = gstInLine.coerceIn(0.0, 100.0),
                        ),
                        extractedTaxableAmount = amount,
                        summaryTaxable = summaryTaxable,
                        singleItemInvoice = false,
                    )
                }
            }

            // Tier 2: Unit-anchored row ("Qty Rate UNIT Amount", "Qty UNIT Rate Amount", or "Qty UNIT Rate")
            val unitMatch = Regex("""\b($UNIT_PATTERN)\b""", RegexOption.IGNORE_CASE).find(line)
            if (unitMatch != null) {
                val unit = normalizeUnit(unitMatch.groupValues[1])
                val beforeUnit = line.substring(0, unitMatch.range.first).trim()
                val afterUnit = line.substring(unitMatch.range.last + 1).trim()

                val hsnMatch = Regex("""\b(\d{4,8})\b""").findAll(beforeUnit).firstOrNull { m ->
                    val start = m.range.first
                    val end = m.range.last + 1
                    val prevIsDot = start > 0 && beforeUnit[start - 1] == '.'
                    val nextIsDot = end < beforeUnit.length && beforeUnit[end] == '.'
                    !prevIsDot && !nextIsDot
                }
                val hsn = hsnMatch?.groupValues?.get(1).orEmpty()
                val afterHsnBeforeUnit = if (hsnMatch != null) beforeUnit.substring(hsnMatch.range.last + 1).trim() else beforeUnit
                val numsBeforeUnit = NUMBER_TOKEN_REGEX.findAll(afterHsnBeforeUnit)
                    .map { parseNum(it.groupValues[1]) }
                    .filter { it > 0.0 }
                    .toList()
                val numsAfterUnit = NUMBER_TOKEN_REGEX.findAll(afterUnit)
                    .map { parseNum(it.groupValues[1]) }
                    .filter { it > 0.0 }
                    .toList()

                val qty: Double
                val rate: Double
                val extractedAmount: Double
                when {
                    numsBeforeUnit.size >= 2 && numsAfterUnit.isNotEmpty() -> {
                        qty = numsBeforeUnit[numsBeforeUnit.size - 2]
                        rate = numsBeforeUnit.last()
                        extractedAmount = numsAfterUnit.last()
                    }
                    numsBeforeUnit.size == 1 && numsAfterUnit.size >= 2 -> {
                        qty = numsBeforeUnit.first()
                        rate = numsAfterUnit.first()
                        extractedAmount = numsAfterUnit.last()
                    }
                    numsBeforeUnit.isNotEmpty() && numsAfterUnit.size == 1 -> {
                        qty = numsBeforeUnit.last()
                        rate = numsAfterUnit.first()
                        extractedAmount = 0.0
                    }
                    else -> {
                        qty = 0.0
                        rate = 0.0
                        extractedAmount = 0.0
                    }
                }

                if (qty > 0.0 && rate > 0.0) {
                    val rawDesc = if (hsnMatch != null) {
                        beforeUnit.substring(0, hsnMatch.range.first).trim()
                    } else {
                        beforeUnit.replace(Regex("""(?:\d+(?:,\d{2,3})*(?:\.\d+)?\s*)+$"""), "").trim()
                    }
                    val cleanedDesc = IndianGstCalculator.cleanItemDescription(rawDesc, hsn, qty)
                        .takeIf { it.count { c -> c.isLetter() } >= 2 }
                        ?: fallbackDesc
                    if (cleanedDesc.length >= 2) {
                        val gstInLine = extractGstPercentFromText(line) ?: defaultGstRate
                        return IndianGstCalculator.validateAndFixLineItemMath(
                            item = InvoiceLineItem(
                                description = cleanedDesc,
                                hsnSac = hsn.take(20),
                                quantity = qty,
                                rate = rate,
                                unit = unit,
                                gstRate = gstInLine.coerceIn(0.0, 100.0),
                            ),
                            extractedTaxableAmount = extractedAmount,
                            summaryTaxable = summaryTaxable,
                            singleItemInvoice = false,
                        )
                    }
                }
            }

            // Tier 3 (No-Unit fallback inside Goods Table): e.g. OCR missed "TON" -> "MSAND 251710 43.995 730.00 32,116.35"
            if (insideTable) {
                val hsnMatch = Regex("""\b(\d{4,8})\b""").findAll(line).firstOrNull { m ->
                    val start = m.range.first
                    val end = m.range.last + 1
                    val prevIsDot = start > 0 && line[start - 1] == '.'
                    val nextIsDot = end < line.length && line[end] == '.'
                    !prevIsDot && !nextIsDot
                }
                val tailAfterHsn = if (hsnMatch != null) line.substring(hsnMatch.range.last + 1).trim() else line
                val nums = NUMBER_TOKEN_REGEX.findAll(tailAfterHsn)
                    .map { parseNum(it.groupValues[1]) }
                    .filter { it > 0.0 }
                    .toList()
                if (nums.size >= 3) {
                    val amount = nums.last()
                    val rate = nums[nums.size - 2]
                    val qty = nums[nums.size - 3]
                    if (qty > 0.0 && rate > 0.0 && abs((qty * rate) - amount) <= maxOf(10.0, amount * 0.02)) {
                        val rawDesc = if (hsnMatch != null) {
                            line.substring(0, hsnMatch.range.first).trim()
                        } else {
                            line.replace(Regex("""(?:\d+(?:,\d{2,3})*(?:\.\d+)?\s*)+$"""), "").trim()
                        }
                        val cleanedDesc = IndianGstCalculator.cleanItemDescription(rawDesc, hsnMatch?.groupValues?.get(1).orEmpty(), qty)
                            .takeIf { it.count { c -> c.isLetter() } >= 2 }
                            ?: fallbackDesc
                        if (cleanedDesc.length >= 2) {
                            val gstInLine = extractGstPercentFromText(line) ?: defaultGstRate
                            return IndianGstCalculator.validateAndFixLineItemMath(
                                item = InvoiceLineItem(
                                    description = cleanedDesc,
                                    hsnSac = hsnMatch?.groupValues?.get(1).orEmpty().take(20),
                                    quantity = qty,
                                    rate = rate,
                                    unit = "TON",
                                    gstRate = gstInLine.coerceIn(0.0, 100.0),
                                ),
                                extractedTaxableAmount = amount,
                                summaryTaxable = summaryTaxable,
                                singleItemInvoice = false,
                            )
                        }
                    }
                }
            }

            return null
        }

        val normalizedLines = lines.map { normalizeOcrItemLine(it) }
        var pendingTableDesc = ""
        val consumedIndices = mutableSetOf<Int>()

        for (i in normalizedLines.indices) {
            if (i in consumedIndices) continue
            val insideTable = tableStart >= 0 && i in (tableStart + 1) until tableEnd
            val line = normalizedLines[i]

            // First try parsing this line standalone (using pendingTableDesc if OCR split description onto previous line)
            val direct = tryParseLine(line, fallbackDesc = if (insideTable) pendingTableDesc else "", insideTable = insideTable)
            if (direct != null) {
                items.add(direct)
                pendingTableDesc = ""
                continue
            }

            // Inside Goods Table: if this line + next line combine into a full row (vertical OCR shift!), combine & parse!
            if (insideTable && i + 1 < tableEnd) {
                val combined = "$line ${normalizedLines[i + 1]}".replace(Regex("""\s{2,}"""), " ").trim()
                val mergedItem = tryParseLine(combined, fallbackDesc = pendingTableDesc, insideTable = true)
                if (mergedItem != null) {
                    items.add(mergedItem)
                    consumedIndices.add(i + 1)
                    pendingTableDesc = ""
                    continue
                }
            }

            // Inside Goods Table: remember a pure description line (e.g. "1. MSAND" or "20mm Grit") for the next numeric row
            if (insideTable) {
                val standaloneDesc = extractStandaloneDescriptionFromLine(line)
                if (standaloneDesc.isNotBlank()) {
                    pendingTableDesc = standaloneDesc
                }
            }
        }

        // If exactly 1 item was extracted and summaryTaxable is available, run one final validation pass
        if (items.size == 1 && summaryTaxable > 0.0) {
            items[0] = IndianGstCalculator.validateAndFixLineItemMath(
                item = items[0],
                extractedTaxableAmount = summaryTaxable,
                summaryTaxable = summaryTaxable,
                singleItemInvoice = true,
            )
        }
        return items
    }

    /**
     * Extracts the Seller's BusinessProfile details (Company Name, Address, City, State, GSTIN,
     * Mobile, Email, Bank Name, Account No, IFSC, PAN) from OCR text of a sample bill.
     */
    fun extractSellerProfile(rawText: String): BusinessProfile {
        val lines = rawText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val topHeaderLines = mutableListOf<String>()
        for (line in lines) {
            val left = extractLeftColumn(line)
            val lower = left.lowercase(Locale.US)
            if (lower.contains("buyer (bill to)") || lower.contains("buyer(bill to)") || lower.startsWith("bill to") || lower.contains("description of goods")) {
                break
            }
            if (left.isNotBlank() && !lower.equals("tax invoice") && !lower.equals("purchase bill")) {
                topHeaderLines.add(left)
            }
        }

        val sellerGstin = extractTopSellerGstin(lines)
        val companyName = topHeaderLines.firstOrNull { l ->
            val low = l.lowercase(Locale.US)
            !low.startsWith("gstin") && !low.startsWith("mobile") && !low.startsWith("email") && !low.startsWith("state") && !low.startsWith("city") && l.length >= 3
        }.orEmpty()

        val addressLines = topHeaderLines.dropWhile { it == companyName }.filter { l ->
            val low = l.lowercase(Locale.US)
            !low.startsWith("gstin") && !low.startsWith("mobile") && !low.startsWith("phone") &&
                !low.startsWith("email") && !low.startsWith("state") && !low.startsWith("city") &&
                !GSTIN_REGEX.containsMatchIn(l.uppercase(Locale.US))
        }
        val city = topHeaderLines.firstOrNull { it.contains("city", ignoreCase = true) }
            ?.substringAfter(":", "")?.trim().orEmpty()
        val state = stateFromGstin(sellerGstin).ifBlank {
            topHeaderLines.firstOrNull { it.contains("state", ignoreCase = true) }
                ?.let { l -> IndianGstCalculator.INDIAN_STATES.firstOrNull { l.contains(it, ignoreCase = true) } }
                .orEmpty()
        }
        val email = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}""")
            .find(topHeaderLines.joinToString(" "))?.value.orEmpty()
        val mobile = topHeaderLines.firstNotNullOfOrNull { MOBILE_REGEX.find(it)?.groupValues?.get(1) }.orEmpty()

        // Bank & PAN from footer
        val bankName = extractLabeledValue(lines, listOf("our bank", "bank name", "bank"))
            .substringBefore("||").trim()
        val accountNo = extractLabeledValue(lines, listOf("account no.", "account no", "a/c no.", "a/c no", "a/c"))
            .replace(Regex("""[^0-9A-Za-z]"""), "").take(25)
        val ifscCode = Regex("""\b([A-Z]{4}0[A-Z0-9]{6})\b""")
            .find(rawText.uppercase(Locale.US))?.groupValues?.get(1).orEmpty()
        val panNo = Regex("""\b([A-Z]{5}\d{4}[A-Z])\b""")
            .find(
                lines.filter { it.contains("pan", ignoreCase = true) }.joinToString(" ").uppercase(Locale.US),
            )?.groupValues?.get(1)
            ?: sellerGstin.takeIf { it.length >= 12 }?.substring(2, 12).orEmpty()

        return BusinessProfile(
            companyName = companyName.take(120),
            address = addressLines.take(3).joinToString(", ").take(300),
            city = city.take(80),
            state = state.ifBlank { "Rajasthan" },
            email = email.take(100),
            gstin = sellerGstin,
            mobile = mobile,
            bankName = bankName.take(120),
            accountNo = accountNo,
            ifscCode = ifscCode,
            panNo = panNo,
        )
    }

    private fun extractSummaryAmount(lines: List<String>, labels: List<String>): Double {
        for (label in labels) {
            for (line in lines.reversed()) {
                val lower = line.lowercase(Locale.US)
                if (!lower.contains(label)) continue
                // Avoid matching "Total Qty" or "Total Items"
                if (label == "total" && (lower.contains("qty") || lower.contains("weight") || lower.contains("quantity"))) {
                    continue
                }
                val nums = NUMBER_TOKEN_REGEX.findAll(line)
                    .map { parseNum(it.groupValues[1]) }
                    .filter { it >= 1.0 }
                    .toList()
                val candidate = nums.lastOrNull()
                if (candidate != null && candidate > 0.0) return candidate
            }
        }
        return 0.0
    }

    private fun extractFirstGoodsHint(lines: List<String>): String? {
        val (tableStart, tableEnd) = findGoodsTableBounds(lines)
        if (tableStart >= 0) {
            for (i in (tableStart + 1) until tableEnd) {
                val candidate = extractStandaloneDescriptionFromLine(lines[i])
                if (candidate.isNotBlank()) return candidate
            }
        }
        // Fallback scan for common Indian construction / transport / aggregate goods names
        val knownMaterialRegex = Regex(
            """\b((?:\d{1,2}\s*mm\s*(?:grit|rodi|stone|aggregate|metal|gitti)?)|m[\s\-]?sand|msand|p[\s\-]?sand|dust|stone\s*dust|crusher\s*dust|grit|rodi|gitti|gsb|wmm|bajri|river\s*sand|sand|boulder|ballast|cement|bricks?|aggregate)\b""",
            RegexOption.IGNORE_CASE,
        )
        for (line in lines) {
            val low = line.lowercase(Locale.US)
            if (low.contains("transport") || low.contains("company") || low.contains("buyer") || low.contains("consignee")) continue
            val m = knownMaterialRegex.find(line)
            if (m != null) {
                return m.groupValues[1].replace(Regex("""\s{2,}"""), " ").trim()
            }
        }
        return null
    }

    private fun extractFirstHsn(lines: List<String>): String {
        val (tableStart, tableEnd) = findGoodsTableBounds(lines)
        if (tableStart >= 0) {
            for (i in (tableStart + 1) until tableEnd) {
                val line = normalizeOcrItemLine(lines[i])
                Regex("""\b(\d{4,8})\b""").findAll(line).firstOrNull { m ->
                    val s = m.range.first
                    val e = m.range.last + 1
                    (s == 0 || line[s - 1] != '.') && (e == line.length || line[e] != '.')
                }?.let { return it.groupValues[1] }
            }
        }
        for (line in lines) {
            if (line.contains("hsn", ignoreCase = true) || line.contains("sac", ignoreCase = true)) {
                Regex("""\b(\d{4,8})\b""").find(line)?.let { return it.groupValues[1] }
            }
        }
        return ""
    }

    private fun extractFirstQtyUnit(lines: List<String>): Pair<Double, String>? {
        val (tableStart, tableEnd) = findGoodsTableBounds(lines)
        val searchSlice = if (tableStart >= 0 && tableEnd > tableStart) {
            lines.subList(tableStart + 1, tableEnd) + lines
        } else {
            lines
        }
        for (rawLine in searchSlice) {
            val line = normalizeOcrItemLine(rawLine)
            val m = QTY_UNIT_REGEX.find(line)
            if (m != null) {
                val q = parseNum(m.groupValues[1])
                if (q > 0.0) return q to normalizeUnit(m.groupValues[2])
            }
        }
        // Also check the classic Tally "Total  43.995  33,722.00" row if Qty was separated from TON
        for (rawLine in lines.reversed()) {
            val norm = normalizeOcrItemLine(rawLine)
            val low = norm.lowercase(Locale.US)
            if (low.startsWith("total ") || low.contains(" total ")) {
                val nums = NUMBER_TOKEN_REGEX.findAll(norm)
                    .map { parseNum(it.groupValues[1]) }
                    .filter { it > 0.0 }
                    .toList()
                if (nums.size >= 2 && nums.first() < nums.last()) {
                    return nums.first() to "TON"
                }
            }
        }
        return null
    }

    private fun stateFromGstin(gstin: String): String {
        if (gstin.length < 2) return ""
        return GST_STATE_CODE_MAP[gstin.take(2)].orEmpty()
    }

    private fun normalizeUnit(raw: String): String {
        return when (raw.trim().uppercase(Locale.US)) {
            "TONS", "TONNE", "TONNES", "MT", "MTS" -> "TON"
            "KGS" -> "KG"
            "PIECES" -> "PCS"
            "NO" -> "NOS"
            "BAGS" -> "BAG"
            "BOXES" -> "BOX"
            "MTRS" -> "MTR"
            "LTRS" -> "LTR"
            "QUINTAL" -> "QTL"
            "UNITS" -> "PCS"
            else -> raw.trim().uppercase(Locale.US)
        }
    }

    private fun parseQtyAndUnit(raw: String): Pair<Double, String> {
        val m = QTY_UNIT_REGEX.find(raw)
        if (m != null) {
            return parseNum(m.groupValues[1]) to normalizeUnit(m.groupValues[2])
        }
        val num = NUMBER_TOKEN_REGEX.find(raw)?.groupValues?.get(1)?.let { parseNum(it) } ?: 0.0
        val unitToken = raw.replace(Regex("""[\d.,\-+/]"""), " ").trim().split(Regex("""\s+""")).firstOrNull().orEmpty()
        return num to (if (unitToken.length in 1..10) normalizeUnit(unitToken) else "")
    }

    private fun parseRateFromTally(raw: String): Double {
        val beforeSlash = raw.substringBefore("/").trim()
        return abs(parseNum(beforeSlash))
    }

    private fun formatTallyDate(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        if (digits.length == 8) {
            val y = digits.substring(0, 4)
            val m = digits.substring(4, 6)
            val d = digits.substring(6, 8)
            return "$d/$m/$y"
        }
        return raw.trim()
    }

    private fun snapCommonGstRate(raw: Double): Double {
        val slabs = listOf(0.0, 3.0, 5.0, 12.0, 18.0, 28.0)
        val nearest = slabs.minByOrNull { abs(it - raw) } ?: raw
        return if (abs(nearest - raw) <= 1.2) nearest else IndianGstCalculator.round2(raw.coerceIn(0.0, 100.0))
    }

    private fun extractXmlTag(xml: String, tag: String): String {
        val regex = Regex("""<$tag\b[^>]*>(.*?)</$tag>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        val raw = regex.find(xml)?.groupValues?.get(1) ?: return ""
        return decodeXmlEntities(raw).trim()
    }

    private fun extractAllXmlTags(xml: String, tag: String): List<String> {
        val regex = Regex("""<$tag\b[^>]*>(.*?)</$tag>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
        return regex.findAll(xml).map { decodeXmlEntities(it.groupValues[1]).trim() }.toList()
    }

    private fun extractXmlAttr(xml: String, attr: String): String {
        val regex = Regex("""$attr\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE)
        return decodeXmlEntities(regex.find(xml)?.groupValues?.get(1).orEmpty()).trim()
    }

    private fun decodeXmlEntities(text: String): String =
        text.replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace(Regex("""&#\d+;"""), "")

    private fun parseNum(raw: String): Double {
        val cleaned = raw.replace("₹", "").replace(",", "").replace(" ", "").trim()
        return cleaned.toDoubleOrNull() ?: 0.0
    }
}

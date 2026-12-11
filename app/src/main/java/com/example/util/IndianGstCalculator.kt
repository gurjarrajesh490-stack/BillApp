package com.example.util

import com.example.model.BillType
import com.example.model.BusinessProfile
import com.example.model.HsnTaxSummary
import com.example.model.Invoice
import com.example.model.InvoiceLineItem
import com.example.model.Party
import com.example.model.TaxType
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToLong

object IndianGstCalculator {

    val INDIAN_STATES = listOf(
        "Andhra Pradesh",
        "Arunachal Pradesh",
        "Assam",
        "Bihar",
        "Chhattisgarh",
        "Delhi",
        "Goa",
        "Gujarat",
        "Haryana",
        "Himachal Pradesh",
        "Jammu & Kashmir",
        "Jharkhand",
        "Karnataka",
        "Kerala",
        "Ladakh",
        "Madhya Pradesh",
        "Maharashtra",
        "Manipur",
        "Meghalaya",
        "Mizoram",
        "Nagaland",
        "Odisha",
        "Puducherry",
        "Punjab",
        "Rajasthan",
        "Sikkim",
        "Tamil Nadu",
        "Telangana",
        "Tripura",
        "Uttar Pradesh",
        "Uttarakhand",
        "West Bengal",
    )

    val GST_CODE_TO_STATE: Map<String, String> = mapOf(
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
        "26" to "Dadra & Nagar Haveli and Daman & Diu",
        "27" to "Maharashtra",
        "29" to "Karnataka",
        "30" to "Goa",
        "31" to "Lakshadweep",
        "32" to "Kerala",
        "33" to "Tamil Nadu",
        "34" to "Puducherry",
        "35" to "Andaman & Nicobar Islands",
        "36" to "Telangana",
        "37" to "Andhra Pradesh",
        "38" to "Ladakh",
    )

    private val STATE_NAME_TO_CODE: Map<String, String> = GST_CODE_TO_STATE.entries
        .associate { (code, name) -> name.lowercase(Locale.US) to code } + mapOf(
        "up" to "09",
        "u.p." to "09",
        "rj" to "08",
        "raj" to "08",
        "mp" to "23",
        "m.p." to "23",
        "hr" to "06",
        "dl" to "07",
        "new delhi" to "07",
        "mh" to "27",
        "gj" to "24",
        "pb" to "03",
        "uk" to "05",
        "wb" to "19",
        "ap" to "37",
        "tn" to "33",
        "ka" to "29",
        "kl" to "32",
        "br" to "10",
        "jh" to "20",
        "cg" to "22",
        "orissa" to "21",
        "jammu and kashmir" to "01",
    )

    val COMMON_UNITS = listOf("TON", "KG", "QTL", "BAG", "PCS", "CFT", "CUM", "LTR", "MTR", "BOX", "NOS")
    val COMMON_GST_RATES = listOf(0.0, 5.0, 12.0, 18.0, 28.0)

    fun todayFormatted(): String =
        SimpleDateFormat("dd/MM/yyyy", Locale.US).format(Date())

    /**
     * Normalizes ISO dates like "2026-09-18" into Indian invoice format "18/09/2026"
     * so dates match classic Indian GST bills and never wrap onto two lines.
     */
    fun formatDisplayDate(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val iso = Regex("""^(\d{4})[-/.](\d{1,2})[-/.](\d{1,2})$""").matchEntire(trimmed)
        if (iso != null) {
            val y = iso.groupValues[1]
            val m = iso.groupValues[2].padStart(2, '0')
            val d = iso.groupValues[3].padStart(2, '0')
            return "$d/$m/$y"
        }
        val dmy = Regex("""^(\d{1,2})[-.](\d{1,2})[-.](\d{4})$""").matchEntire(trimmed)
        if (dmy != null) {
            val d = dmy.groupValues[1].padStart(2, '0')
            val m = dmy.groupValues[2].padStart(2, '0')
            val y = dmy.groupValues[3]
            return "$d/$m/$y"
        }
        return trimmed
    }

    /**
     * Formats an invoice date string into ISO format "yyyy-MM-dd" (e.g. "01/09/2026" -> "2026-09-01")
     * for Excel/CSV exports.
     */
    fun formatIsoDate(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val millis = parseInvoiceDateMillis(trimmed) ?: return trimmed
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date(millis))
    }

    /**
     * Formats the invoice footer jurisdiction line dynamically from the user's BusinessProfile.
     * Priority: explicit `jurisdiction` -> cleaned `city` -> `state` -> "Local".
     */
    fun formatJurisdictionFooter(profile: BusinessProfile): String {
        val custom = profile.jurisdiction.trim()
        if (custom.isNotEmpty()) {
            return if (
                custom.contains("jurisdiction", ignoreCase = true) ||
                custom.startsWith("all subject to", ignoreCase = true) ||
                custom.startsWith("subject to", ignoreCase = true)
            ) {
                custom
            } else {
                "All Subject to $custom Jurisdiction, E & O. E."
            }
        }
        val cleanCity = extractCityNameForJurisdiction(profile.city)
        if (cleanCity.isNotEmpty()) {
            return "All Subject to $cleanCity Jurisdiction, E & O. E."
        }
        val cleanState = cleanStateName(profile.state, profile.gstin)
        if (cleanState.isNotEmpty()) {
            return "All Subject to $cleanState Jurisdiction, E & O. E."
        }
        return "All Subject to Local Jurisdiction, E & O. E."
    }

    private fun extractCityNameForJurisdiction(rawCity: String): String {
        val trimmed = rawCity.trim()
        if (trimmed.isEmpty()) return ""
        val beforeComma = trimmed.substringBefore(",").trim()
        val withoutPin = beforeComma
            .replace(Regex("""\s*[-–]\s*\d{4,6}\s*$"""), "")
            .replace(Regex("""\s+\d{6}\s*$"""), "")
            .trim()
        return withoutPin.ifBlank { beforeComma }
    }

    fun round2(value: Double): Double =
        (value * 100.0).roundToLong() / 100.0

    fun round3(value: Double): Double =
        (value * 1000.0).roundToLong() / 1000.0

    /**
     * Parses a decimal number strictly (like JS parseFloat), preserving exact decimal weights
     * such as "3.10" or "43.995" without ever multiplying by 100.
     */
    fun parseDecimalNumber(raw: String): Double {
        val cleaned = raw.trim()
            .replace("₹", "")
            .replace(",", "")
            .replace(" ", "")
        if (cleaned.isEmpty()) return 0.0
        return cleaned.toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
    }

    fun stateNameFromGstin(gstin: String): String {
        val clean = gstin.trim().uppercase(Locale.US)
        if (clean.length < 2) return ""
        return GST_CODE_TO_STATE[clean.substring(0, 2)].orEmpty()
    }

    fun stateCodeFor(stateName: String, gstin: String = ""): String {
        val cleanGstin = gstin.trim().uppercase(Locale.US)
        if (cleanGstin.length >= 2) {
            val prefix = cleanGstin.substring(0, 2)
            if (prefix in GST_CODE_TO_STATE) return prefix
        }
        val cleanState = stateName.trim()
        if (cleanState.isEmpty()) return ""
        // Handle already-formatted strings like "Rajasthan (08)" or "08-Rajasthan"
        val embeddedCode = Regex("""\b(\d{2})\b""").find(cleanState)?.groupValues?.get(1)
        if (embeddedCode != null && embeddedCode in GST_CODE_TO_STATE) return embeddedCode

        val normalized = cleanState
            .replace(Regex("""\s*\(\d{2}\)\s*"""), "")
            .trim()
            .lowercase(Locale.US)
        return STATE_NAME_TO_CODE[normalized]
            ?: STATE_NAME_TO_CODE.entries.firstOrNull { (k, _) ->
                normalized.contains(k) || k.contains(normalized)
            }?.value.orEmpty()
    }

    fun cleanStateName(stateName: String, gstin: String = ""): String {
        val stripped = stateName
            .replace(Regex("""\s*\(\d{2}\)\s*"""), "")
            .replace(Regex("""^\d{2}\s*[-–:]\s*"""), "")
            .trim()
        if (stripped.isNotBlank()) {
            val code = stateCodeFor(stripped, gstin)
            return GST_CODE_TO_STATE[code] ?: stripped
        }
        return stateNameFromGstin(gstin)
    }

    fun formatStateWithCode(stateName: String, gstin: String = ""): String {
        val cleanName = cleanStateName(stateName, gstin)
        val code = stateCodeFor(cleanName, gstin)
        return when {
            cleanName.isNotBlank() && code.isNotBlank() -> "$cleanName ($code)"
            cleanName.isNotBlank() -> cleanName
            code.isNotBlank() -> GST_CODE_TO_STATE[code]?.let { "$it ($code)" } ?: "Code $code"
            else -> ""
        }
    }

    fun resolveFullBillingAddress(invoice: Invoice): String =
        listOf(invoice.buyerAddress.trim(), invoice.buyerCityPin.trim())
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(", ")

    fun resolveShippingName(invoice: Invoice): String =
        resolveConsigneeDisplay(invoice).first

    fun resolveShippingAddress(invoice: Invoice): String =
        resolveConsigneeDisplay(invoice).second

    /**
     * Resolves clean (titleName, addressLine, stateLine) for the "Consignee (Ship To)" block:
     * - If a distinct Consignee name or address exists (e.g. "Technocraft Ventures Limited, Kotputli, Rajasthan"),
     *   NEVER stamp the Buyer's Name above it.
     * - If Consignee is blank / identical to Buyer, fall back cleanly to Buyer Name + Billing Address + Buyer State.
     */
    fun resolveConsigneeDisplay(invoice: Invoice): Triple<String, String, String> {
        val buyerName = invoice.buyerName.trim()
        val billingAddr = resolveFullBillingAddress(invoice)
        val rawName = invoice.consigneeName.trim()
        val rawAddr = invoice.consigneeAddress.trim()
        val rawState = cleanStateName(invoice.consigneeState)

        val isAddrDistinctFromBilling = rawAddr.isNotBlank() &&
            !rawAddr.equals(billingAddr, ignoreCase = true) &&
            !rawAddr.equals(invoice.buyerAddress.trim(), ignoreCase = true)

        // Case 1: Consignee address holds a distinct party/site string while consigneeName was blank or defaulted to buyerName
        if (isAddrDistinctFromBilling && (rawName.isBlank() || rawName.equals(buyerName, ignoreCase = true))) {
            val (parsedTitle, parsedState) = splitTrailingIndianState(rawAddr)
            val finalState = rawState.ifBlank { parsedState }
            return Triple(parsedTitle.ifBlank { rawAddr }, "", finalState)
        }

        // Case 2: Distinct Consignee Name is explicitly set
        if (rawName.isNotBlank() && !rawName.equals(buyerName, ignoreCase = true)) {
            val cleanedAddr = if (rawAddr.equals(rawName, ignoreCase = true)) "" else rawAddr
            val (addrWithoutState, trailingState) = if (cleanedAddr.isNotBlank()) {
                splitTrailingIndianState(cleanedAddr)
            } else {
                "" to ""
            }
            val finalState = rawState.ifBlank { trailingState }
            val finalAddr = if (finalState.isNotBlank() && addrWithoutState.equals(rawName, ignoreCase = true)) {
                ""
            } else if (finalState.isNotBlank() && trailingState.isNotBlank()) {
                addrWithoutState
            } else {
                cleanedAddr
            }
            return Triple(rawName, finalAddr, finalState)
        }

        // Case 3: Same as Billing Address fallback
        val fallbackState = rawState
            .ifBlank { cleanStateName(invoice.buyerState, invoice.buyerGstin) }
            .ifBlank { stateNameFromGstin(invoice.buyerGstin) }
        return Triple(
            buyerName,
            rawAddr.ifBlank { billingAddr },
            fallbackState,
        )
    }

    private fun splitTrailingIndianState(text: String): Pair<String, String> {
        val parts = text.split(",").map { it.trim() }.filter { it.isNotBlank() }
        if (parts.size >= 2) {
            val last = parts.last()
            val code = stateCodeFor(last)
            if (code.isNotBlank()) {
                val stateName = GST_CODE_TO_STATE[code] ?: last
                return parts.dropLast(1).joinToString(", ") to stateName
            }
        }
        return text to ""
    }

    fun resolveShippingState(invoice: Invoice, fallbackState: String = ""): String {
        val raw = resolveConsigneeDisplay(invoice).third
            .ifBlank { invoice.buyerState.trim() }
            .ifBlank { stateNameFromGstin(invoice.buyerGstin) }
            .ifBlank { fallbackState.trim() }
        return cleanStateName(raw, invoice.buyerGstin)
    }

    /**
     * Place of Supply under Indian GST (Bill-To / Ship-To rules):
     * Always derived from Buyer's GSTIN (first 2 digits) or Buyer's State — NOT overridden by Seller's state.
     */
    fun resolvePlaceOfSupply(invoice: Invoice, sellerState: String = ""): String {
        val buyerStateFromGstin = stateNameFromGstin(invoice.buyerGstin)
        val effectiveState = buyerStateFromGstin
            .ifBlank { cleanStateName(invoice.buyerState, invoice.buyerGstin) }
            .ifBlank { cleanStateName(invoice.consigneeState) }
            .ifBlank { cleanStateName(sellerState) }
        val gstinForCode = if (buyerStateFromGstin.isNotBlank() || invoice.buyerGstin.isNotBlank()) {
            invoice.buyerGstin
        } else {
            ""
        }
        return formatStateWithCode(effectiveState, gstinForCode)
    }

    fun detectTaxType(sellerState: String, buyerState: String): TaxType {
        val sCode = stateCodeFor(sellerState)
        val bCode = stateCodeFor(buyerState)
        if (sCode.isNotBlank() && bCode.isNotBlank()) {
            return if (sCode == bCode) TaxType.CGST_SGST else TaxType.IGST
        }
        val s = cleanStateName(sellerState).lowercase(Locale.US)
        val b = cleanStateName(buyerState).lowercase(Locale.US)
        if (s.isBlank() || b.isBlank()) return TaxType.IGST
        return if (s == b) TaxType.CGST_SGST else TaxType.IGST
    }

    /**
     * Strips stray serial numbers / merged numeric columns from item descriptions and enforces
     * math consistency: |qty * rate - extractedTaxableAmount| < 5.0.
     * Auto-corrects Qty / Rate / Amount column shifts common in Tally/Busy invoice OCR & AI scans.
     */
    fun validateAndFixLineItemMath(
        item: InvoiceLineItem,
        extractedTaxableAmount: Double = 0.0,
        summaryTaxable: Double = 0.0,
        singleItemInvoice: Boolean = false,
    ): InvoiceLineItem {
        val cleanedDesc = cleanItemDescription(item.description, item.hsnSac, item.quantity)
        var qty = item.quantity.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        var rate = item.rate.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        val targetTaxable = when {
            extractedTaxableAmount.isFinite() && extractedTaxableAmount > 0.0 -> extractedTaxableAmount
            singleItemInvoice && summaryTaxable.isFinite() && summaryTaxable > 0.0 -> summaryTaxable
            else -> 0.0
        }

        if (targetTaxable > 0.0 && qty > 0.0) {
            val productDiff = abs((qty * rate) - targetTaxable)
            if (productDiff >= 5.0) {
                when {
                    // Case 1: Rate and Taxable Amount columns were swapped (rate holds total, targetTaxable holds unit rate)
                    rate > targetTaxable && abs((qty * targetTaxable) - rate) < 5.0 -> {
                        rate = round2(targetTaxable)
                    }
                    // Case 2: Amount column was mistakenly copied into Rate column
                    abs(rate - targetTaxable) < 5.0 && abs(qty - 1.0) > 0.01 -> {
                        rate = round2(targetTaxable / qty)
                    }
                    // Case 3: Qty and Rate were swapped while targetTaxable matches — keep as-is only if product matches (already checked),
                    // otherwise recompute per-unit rate from extractedTaxableAmount / qty so qty * rate == taxableAmount
                    else -> {
                        val derivedRate = round2(targetTaxable / qty)
                        if (derivedRate > 0.0 && abs((qty * derivedRate) - targetTaxable) < 5.0) {
                            rate = derivedRate
                        }
                    }
                }
            }
        } else if (targetTaxable > 0.0 && qty <= 0.0 && rate > 0.0) {
            qty = round3(targetTaxable / rate)
        }

        return item.copy(
            description = cleanedDesc.ifBlank { item.description.trim() }.take(150),
            quantity = round3(qty.coerceAtLeast(0.0)),
            rate = round2(rate.coerceAtLeast(0.0)),
        )
    }

    fun cleanItemDescription(rawDesc: String, hsnSac: String = "", qty: Double = 0.0): String {
        var desc = rawDesc.trim()
        // Strip leading serial number like "1.", "1)", "01." or a single-digit serial like "1 20mm Grit",
        // while NEVER stripping material size specs like "20 MM", "10 MM", "40 MM", "12 MM"
        desc = desc.replace(Regex("""^\d{1,2}\s*[.)\-:]\s*"""), "")
        desc = desc.replace(
            Regex("""^[1-9]\s+(?!(?:mm|cm|m|ft|in|inch|ton|mt|kg|bag|cft|cum)\b)(?=[A-Za-z0-9]{2,})""", RegexOption.IGNORE_CASE),
            "",
        )
        // Strip accidentally merged trailing HSN code or decimal quantity
        if (hsnSac.length in 4..8) {
            desc = desc.replace(Regex("""\s+\b${Regex.escape(hsnSac)}\b.*$"""), "")
        }
        if (qty > 0.0) {
            val qtyStr3 = formatQtyFixed3(qty)
            val qtyStr = formatQty(qty)
            desc = desc.replace(Regex("""\s+(?:${Regex.escape(qtyStr3)}|${Regex.escape(qtyStr)})(?:\s+[A-Za-z]{1,6})?\s*$"""), "")
        }
        return desc.replace(Regex("""\s{2,}"""), " ").trim(' ', '-', '|', ':')
    }

    /**
     * Automatically normalizes any new, saved, or restored invoice so that:
     * 1. Buyer GSTIN / Address / State are filled cleanly, deriving State directly from Buyer GSTIN first 2 digits.
     * 2. Place of Supply uses Buyer State; GST type is automatically IGST if Seller State Code != Buyer State Code, else CGST+SGST.
     * 3. Distinct Consignee (Ship To) details are preserved untouched; fallback to Billing Address triggers ONLY when blank.
     * 4. Exact decimal weights (e.g. 3.10 Ton, 43.995 Ton) are preserved without scaling.
     */
    fun normalizeInvoice(
        invoice: Invoice,
        sellerState: String = "",
        parties: List<Party> = emptyList(),
        sellerGstin: String = "",
    ): Invoice {
        val matchedParty = parties.firstOrNull { party ->
            (invoice.buyerGstin.isNotBlank() && party.gstin.equals(invoice.buyerGstin, ignoreCase = true)) ||
                (invoice.buyerName.isNotBlank() && party.name.trim().equals(invoice.buyerName.trim(), ignoreCase = true))
        }

        val cleanSellerGstin = sellerGstin.trim().uppercase(Locale.US)
        val rawBuyerGstin = invoice.buyerGstin.trim().uppercase(Locale.US)
        val safeBuyerGstin = if (cleanSellerGstin.isNotBlank() && rawBuyerGstin == cleanSellerGstin) {
            ""
        } else {
            rawBuyerGstin
        }
        val resolvedBuyerGstin = safeBuyerGstin
            .ifBlank {
                matchedParty?.gstin?.trim()?.uppercase(Locale.US)
                    ?.takeIf { cleanSellerGstin.isBlank() || it != cleanSellerGstin }
                    .orEmpty()
            }

        val resolvedBuyerAddress = invoice.buyerAddress.trim()
            .ifBlank { matchedParty?.address?.trim().orEmpty() }
        val resolvedBuyerCityPin = invoice.buyerCityPin.trim()
            .ifBlank { matchedParty?.cityPin?.trim().orEmpty() }
        val resolvedBuyerMobile = invoice.buyerMobile.trim()
            .ifBlank { matchedParty?.mobile?.trim().orEmpty() }

        // Always prioritize Buyer GSTIN 2-digit prefix for Buyer State (e.g. "09" -> "Uttar Pradesh")
        val stateFromBuyerGstin = stateNameFromGstin(resolvedBuyerGstin)
        val resolvedBuyerState = stateFromBuyerGstin.ifBlank {
            cleanStateName(
                stateName = invoice.buyerState.trim()
                    .ifBlank { matchedParty?.state?.trim().orEmpty() }
                    .ifBlank { sellerState.trim() },
                gstin = resolvedBuyerGstin,
            )
        }

        val billingFullAddr = listOf(resolvedBuyerAddress, resolvedBuyerCityPin)
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(", ")

        // Only fall back to Billing Address when Consignee fields are genuinely blank;
        // NEVER overwrite a distinct Consignee (Ship To) with Buyer/Supplier billing address!
        val explicitConsigneeName = invoice.consigneeName.trim()
        val explicitConsigneeAddr = invoice.consigneeAddress.trim()
        val explicitConsigneeState = invoice.consigneeState.trim()
        val hasAnyExplicitConsignee = explicitConsigneeName.isNotBlank() || explicitConsigneeAddr.isNotBlank()

        val rawConsigneeName = if (hasAnyExplicitConsignee) {
            explicitConsigneeName
        } else {
            matchedParty?.consigneeName?.trim().orEmpty()
        }
        val rawConsigneeAddr = if (hasAnyExplicitConsignee) {
            explicitConsigneeAddr
        } else {
            matchedParty?.consigneeAddress?.trim().orEmpty()
        }
        val rawConsigneeState = if (hasAnyExplicitConsignee || explicitConsigneeState.isNotBlank()) {
            explicitConsigneeState
        } else {
            matchedParty?.consigneeState?.trim().orEmpty()
        }

        val isDistinctConsigneeName = rawConsigneeName.isNotBlank() &&
            !rawConsigneeName.equals(invoice.buyerName.trim(), ignoreCase = true)
        val isDistinctConsigneeAddr = rawConsigneeAddr.isNotBlank() &&
            !rawConsigneeAddr.equals(billingFullAddr, ignoreCase = true) &&
            !rawConsigneeAddr.equals(resolvedBuyerAddress, ignoreCase = true)

        val resolvedConsigneeName: String
        val resolvedConsigneeAddress: String
        val resolvedConsigneeState: String
        if (isDistinctConsigneeAddr && !isDistinctConsigneeName) {
            val (parsedTitle, parsedState) = splitTrailingIndianState(rawConsigneeAddr)
            resolvedConsigneeName = parsedTitle.ifBlank { rawConsigneeAddr }
            resolvedConsigneeAddress = ""
            resolvedConsigneeState = cleanStateName(rawConsigneeState.ifBlank { parsedState })
        } else if (isDistinctConsigneeName) {
            // Preserve distinct Consignee untouched — NEVER inject Buyer's billing address if consigneeAddress is blank!
            resolvedConsigneeName = rawConsigneeName
            resolvedConsigneeAddress = rawConsigneeAddr
            resolvedConsigneeState = cleanStateName(rawConsigneeState)
        } else {
            resolvedConsigneeName = rawConsigneeName.ifBlank { invoice.buyerName.trim() }
            resolvedConsigneeAddress = rawConsigneeAddr.ifBlank { billingFullAddr }
            resolvedConsigneeState = cleanStateName(
                stateName = rawConsigneeState.ifBlank { resolvedBuyerState },
                gstin = if (rawConsigneeState.isBlank() && resolvedConsigneeName.equals(invoice.buyerName.trim(), ignoreCase = true)) {
                    resolvedBuyerGstin
                } else {
                    ""
                },
            )
        }

        val cleanedItems = invoice.items.map { item ->
            val cleanedDesc = cleanItemDescription(item.description, item.hsnSac, item.quantity)
            if (cleanedDesc.isNotBlank() && cleanedDesc != item.description) {
                item.copy(description = cleanedDesc)
            } else {
                item
            }
        }

        val rawTaxType = TaxType.fromRaw(invoice.taxType)
        val hasAnyPositiveGstRate = cleanedItems.any { it.gstRate > 0.0 }
        val sellerStateCode = stateCodeFor(sellerState, cleanSellerGstin)
        val buyerStateCode = stateCodeFor(resolvedBuyerState, resolvedBuyerGstin)
        val resolvedTaxType = when {
            rawTaxType == TaxType.EXEMPT && !hasAnyPositiveGstRate -> TaxType.EXEMPT
            sellerStateCode.isNotBlank() && buyerStateCode.isNotBlank() && hasAnyPositiveGstRate ->
                if (sellerStateCode == buyerStateCode) TaxType.CGST_SGST else TaxType.IGST
            invoice.taxType.isBlank() || (hasAnyPositiveGstRate && invoice.totalTax <= 0.0) ->
                detectTaxType(sellerState, resolvedBuyerState)
            else -> rawTaxType
        }

        val normalizedBase = invoice.copy(
            invoiceDate = formatDisplayDate(invoice.invoiceDate),
            buyerAddress = resolvedBuyerAddress,
            buyerCityPin = resolvedBuyerCityPin,
            buyerGstin = resolvedBuyerGstin,
            buyerState = resolvedBuyerState,
            buyerMobile = resolvedBuyerMobile,
            consigneeName = resolvedConsigneeName,
            consigneeAddress = resolvedConsigneeAddress,
            consigneeState = resolvedConsigneeState,
            taxType = resolvedTaxType.name,
            items = cleanedItems,
        )

        val taxTypeChanged = !invoice.taxType.equals(resolvedTaxType.name, ignoreCase = true)
        val missingTaxBreakup = normalizedBase.items.isNotEmpty() && (
            taxTypeChanged ||
                normalizedBase.grandTotal <= 0.0 ||
                normalizedBase.taxableValue <= 0.0 ||
                normalizedBase.amountInWords.isBlank() ||
                (hasAnyPositiveGstRate && resolvedTaxType != TaxType.EXEMPT && normalizedBase.totalTax <= 0.0) ||
                (resolvedTaxType == TaxType.CGST_SGST && normalizedBase.totalTax > 0.0 && normalizedBase.cgstAmount <= 0.0 && normalizedBase.sgstAmount <= 0.0) ||
                (resolvedTaxType == TaxType.IGST && normalizedBase.totalTax > 0.0 && normalizedBase.igstAmount <= 0.0)
            )

        return if (missingTaxBreakup) {
            recalculateInvoice(normalizedBase, enableRoundOff = true)
        } else {
            normalizedBase
        }
    }

    fun computeLineItem(item: InvoiceLineItem, taxType: TaxType): InvoiceLineItem {
        val qty = item.quantity.coerceAtLeast(0.0)
        val rate = item.rate.coerceAtLeast(0.0)
        val gst = if (taxType == TaxType.EXEMPT) 0.0 else item.gstRate.coerceIn(0.0, 100.0)
        val taxable = round2(qty * rate)
        val tax = round2(taxable * gst / 100.0)
        val total = round2(taxable + tax)
        return item.copy(
            quantity = round3(qty),
            rate = round2(rate),
            gstRate = gst,
            taxableAmount = taxable,
            taxAmount = tax,
            lineTotal = total,
        )
    }

    fun recalculateInvoice(
        invoice: Invoice,
        enableRoundOff: Boolean = true,
    ): Invoice {
        val taxType = TaxType.fromRaw(invoice.taxType)
        val computedItems = invoice.items.map { computeLineItem(it, taxType) }
        val totalQty = round3(computedItems.sumOf { it.quantity })
        val taxableValue = round2(computedItems.sumOf { it.taxableAmount })
        val totalTax = round2(computedItems.sumOf { it.taxAmount })

        val igst: Double
        val cgst: Double
        val sgst: Double
        when (taxType) {
            TaxType.IGST -> {
                igst = totalTax
                cgst = 0.0
                sgst = 0.0
            }
            TaxType.CGST_SGST -> {
                igst = 0.0
                cgst = round2(totalTax / 2.0)
                sgst = round2(totalTax - cgst)
            }
            TaxType.EXEMPT -> {
                igst = 0.0
                cgst = 0.0
                sgst = 0.0
            }
        }

        val rawGrand = round2(taxableValue + igst + cgst + sgst)
        val roundedGrand = if (enableRoundOff) rawGrand.roundToLong().toDouble() else rawGrand
        val roundOff = round2(roundedGrand - rawGrand)
        val words = amountToIndianRupeesWords(roundedGrand)

        return invoice.copy(
            items = computedItems,
            totalQty = totalQty,
            taxableValue = taxableValue,
            igstAmount = igst,
            cgstAmount = cgst,
            sgstAmount = sgst,
            totalTax = round2(igst + cgst + sgst),
            roundOff = roundOff,
            grandTotal = roundedGrand,
            amountInWords = words,
        )
    }

    fun buildHsnSummaries(invoice: Invoice): List<HsnTaxSummary> {
        val taxType = TaxType.fromRaw(invoice.taxType)
        return invoice.items
            .groupBy { Pair(it.hsnSac.ifBlank { "-" }, it.gstRate) }
            .map { (key, list) ->
                val taxable = round2(list.sumOf { it.taxableAmount })
                val tax = round2(list.sumOf { it.taxAmount })
                val igst = if (taxType == TaxType.IGST) tax else 0.0
                val cgst = if (taxType == TaxType.CGST_SGST) round2(tax / 2.0) else 0.0
                val sgst = if (taxType == TaxType.CGST_SGST) round2(tax - cgst) else 0.0
                HsnTaxSummary(
                    hsnSac = key.first,
                    taxableValue = taxable,
                    gstRate = if (taxType == TaxType.EXEMPT) 0.0 else key.second,
                    taxType = taxType,
                    igstAmount = igst,
                    cgstAmount = cgst,
                    sgstAmount = sgst,
                    totalTax = round2(igst + cgst + sgst),
                )
            }
    }

    fun formatIndianCurrency(amount: Double, includeSymbol: Boolean = true): String {
        val negative = amount < 0
        val absVal = abs(round2(amount))
        val paiseTotal = (absVal * 100.0).roundToLong()
        val rupees = paiseTotal / 100
        val paise = paiseTotal % 100
        val rupeeStr = formatIndianInteger(rupees)
        val prefix = buildString {
            if (negative) append("-")
            if (includeSymbol) append("₹")
        }
        return "$prefix$rupeeStr.${paise.toString().padStart(2, '0')}"
    }

    fun formatIndianInteger(number: Long): String {
        val str = number.toString()
        if (str.length <= 3) return str
        val lastThree = str.takeLast(3)
        val remaining = str.dropLast(3)
        val grouped = remaining.reversed().chunked(2).joinToString(",").reversed()
        return "$grouped,$lastThree"
    }

    fun formatQty(qty: Double): String {
        val rounded = round3(qty)
        val asLong = rounded.toLong()
        return if (abs(rounded - asLong) < 0.0001) {
            asLong.toString()
        } else {
            String.format(Locale.US, "%.3f", rounded).trimEnd('0').trimEnd('.')
        }
    }

    fun formatQtyFixed3(qty: Double): String =
        String.format(Locale.US, "%.3f", round3(qty))

    fun amountToIndianRupeesWords(amount: Double): String {
        val absVal = abs(round2(amount))
        val paiseTotal = (absVal * 100.0).roundToLong()
        val rupees = paiseTotal / 100
        val paise = (paiseTotal % 100).toInt()

        val rupeeWords = if (rupees == 0L) "Zero" else numberToIndianWords(rupees)
        return if (paise > 0) {
            "Indian Rupees $rupeeWords and ${numberToIndianWords(paise.toLong())} Paise Only"
        } else {
            "Indian Rupees $rupeeWords Only"
        }
    }

    private val ONES = arrayOf(
        "", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
        "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen",
        "Seventeen", "Eighteen", "Nineteen",
    )
    private val TENS = arrayOf(
        "", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety",
    )

    private fun twoDigits(n: Int): String = when {
        n == 0 -> ""
        n < 20 -> ONES[n]
        else -> {
            val t = TENS[n / 10]
            val o = ONES[n % 10]
            if (o.isEmpty()) t else "$t $o"
        }
    }

    private fun threeDigits(n: Int): String {
        val h = n / 100
        val rem = n % 100
        return buildString {
            if (h > 0) {
                append(ONES[h])
                append(" Hundred")
                if (rem > 0) append(" ")
            }
            if (rem > 0) append(twoDigits(rem))
        }
    }

    private fun numberToIndianWords(num: Long): String {
        if (num == 0L) return "Zero"
        var n = num
        val parts = mutableListOf<String>()

        val crore = (n / 10_000_000L).toInt()
        n %= 10_000_000L
        if (crore > 0) parts.add("${numberToIndianWords(crore.toLong())} Crore")

        val lakh = (n / 100_000L).toInt()
        n %= 100_000L
        if (lakh > 0) parts.add("${twoDigits(lakh)} Lakh")

        val thousand = (n / 1_000L).toInt()
        n %= 1_000L
        if (thousand > 0) parts.add("${twoDigits(thousand)} Thousand")

        val rest = n.toInt()
        if (rest > 0) parts.add(threeDigits(rest))

        return parts.joinToString(" ").trim()
    }

    // --- SMART AUTO-INCREMENTING INVOICE NUMBER & DUPLICATE CHECK ---

    data class ParsedInvoiceNumber(
        val prefix: String,
        val number: Long,
        val digitWidth: Int,
    )

    private val TRAILING_DIGITS_REGEX = Regex("""^(.*?)(\d+)$""")

    fun parseInvoiceNumberParts(raw: String): ParsedInvoiceNumber? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val match = TRAILING_DIGITS_REGEX.matchEntire(trimmed) ?: return null
        val prefix = match.groupValues[1]
        val digits = match.groupValues[2]
        val numeric = digits.toLongOrNull() ?: return null
        return ParsedInvoiceNumber(
            prefix = prefix,
            number = numeric,
            digitWidth = digits.length,
        )
    }

    fun formatIncrementedInvoiceNumber(prefix: String, nextNumber: Long, digitWidth: Int): String {
        val formattedDigits = if (digitWidth > 1) {
            nextNumber.toString().padStart(digitWidth, '0')
        } else {
            nextNumber.toString()
        }
        return "$prefix$formattedDigits"
    }

    data class InvoiceNumberValidation(
        val isValid: Boolean,
        val isDuplicate: Boolean = false,
        val isSkippedAhead: Boolean = false,
        val errorMessage: String? = null,
        val highestExistingFormatted: String? = null,
        val expectedNextFormatted: String? = null,
        val missingGapNumbers: List<String> = emptyList(),
    )

    private const val MAX_GAP_SCAN_WINDOW = 500L
    private const val AUTO_FILL_GAP_WINDOW = 100L

    /**
     * Finds missing sequential invoice numbers (e.g., if 1001, 1002, 1004 exist -> returns ["1003"])
     * within the active sequence up to the highest existing invoice of the same bill type.
     */
    fun findMissingInvoiceNumbers(
        existingInvoices: List<Invoice>,
        billType: BillType,
        excludeInvoiceId: String = "",
        maxResults: Int = 12,
    ): List<String> {
        val sameType = existingInvoices.filter {
            it.id != excludeInvoiceId && it.billType == billType.name
        }
        if (sameType.size < 2) return emptyList()

        val parsedEntries = sameType.mapNotNull { parseInvoiceNumberParts(it.invoiceNumber) }
        if (parsedEntries.size < 2) return emptyList()

        val bestParsed = parsedEntries.maxByOrNull { it.number } ?: return emptyList()
        val maxNum = bestParsed.number
        val minNum = parsedEntries.minOf { it.number }
        if (maxNum <= minNum + 1L) return emptyList()

        val existingNums = parsedEntries.map { it.number }.toSet()
        val scanStart = maxOf(minNum, maxNum - MAX_GAP_SCAN_WINDOW)
        val missing = mutableListOf<String>()
        var n = scanStart
        while (n < maxNum && missing.size < maxResults) {
            if (n !in existingNums) {
                missing.add(formatIncrementedInvoiceNumber(bestParsed.prefix, n, bestParsed.digitWidth))
            }
            n++
        }
        return missing
    }

    /**
     * Strictly validates an invoice number:
     * 1. Rejects blank or duplicate numbers (for all bill types).
     * 2. For SALE invoices when previous Sale bills exist:
     *    - Blocks skipping ahead beyond (highestExistingSaleNumber + 1), preventing accidental gaps.
     *    - Allows filling any missing gap number in between (e.g., #1003 when #1001, #1002, #1004 exist)
     *      or using the exact next sequential number (highest + 1).
     * 3. For PURCHASE bills: allows external supplier invoice numbers while still blocking duplicates.
     */
    fun validateInvoiceNumberSequence(
        candidate: String,
        billType: BillType,
        existingInvoices: List<Invoice>,
        profile: BusinessProfile,
        excludeInvoiceId: String = "",
    ): InvoiceNumberValidation {
        val trimmed = candidate.trim()
        val missingGaps = if (billType == BillType.SALE) {
            findMissingInvoiceNumbers(existingInvoices, billType, excludeInvoiceId)
        } else {
            emptyList()
        }

        val sameTypeInvoices = existingInvoices.filter {
            it.id != excludeInvoiceId && it.billType == billType.name
        }
        val highestParsed = sameTypeInvoices
            .mapNotNull { parseInvoiceNumberParts(it.invoiceNumber) }
            .maxByOrNull { it.number }
        val highestFormatted = highestParsed?.let {
            formatIncrementedInvoiceNumber(it.prefix, it.number, it.digitWidth)
        }
        val nextSequentialFormatted = if (highestParsed != null) {
            formatIncrementedInvoiceNumber(highestParsed.prefix, highestParsed.number + 1L, highestParsed.digitWidth)
        } else {
            suggestNextInvoiceNumber(
                existingInvoices = existingInvoices.filter { it.id != excludeInvoiceId },
                billType = billType,
                profile = profile,
            )
        }

        if (trimmed.isEmpty()) {
            return InvoiceNumberValidation(
                isValid = false,
                errorMessage = "Enter an Invoice Number.",
                highestExistingFormatted = highestFormatted,
                expectedNextFormatted = nextSequentialFormatted,
                missingGapNumbers = missingGaps,
            )
        }

        if (isDuplicateInvoiceNumber(trimmed, existingInvoices, excludeInvoiceId)) {
            return InvoiceNumberValidation(
                isValid = false,
                isDuplicate = true,
                errorMessage = "Invoice #$trimmed already exists. Enter a unique invoice number.",
                highestExistingFormatted = highestFormatted,
                expectedNextFormatted = nextSequentialFormatted,
                missingGapNumbers = missingGaps,
            )
        }

        // Strict sequential no-skip enforcement for SALE invoices
        val originalBeingEdited = if (excludeInvoiceId.isNotBlank()) {
            existingInvoices.firstOrNull { it.id == excludeInvoiceId }
        } else {
            null
        }
        val keepingOwnOriginalNumber = originalBeingEdited != null &&
            originalBeingEdited.invoiceNumber.trim().equals(trimmed, ignoreCase = true)

        if (billType == BillType.SALE && highestParsed != null && !keepingOwnOriginalNumber) {
            val candidateParsed = parseInvoiceNumberParts(trimmed)
            if (candidateParsed == null || candidateParsed.number <= 0L) {
                return InvoiceNumberValidation(
                    isValid = false,
                    isSkippedAhead = true,
                    errorMessage = "Valid numeric invoice number dalein (e.g. #$nextSequentialFormatted).",
                    highestExistingFormatted = highestFormatted,
                    expectedNextFormatted = nextSequentialFormatted,
                    missingGapNumbers = missingGaps,
                )
            }
            val maxAllowed = highestParsed.number + 1L
            if (candidateParsed.number > maxAllowed) {
                val gapHint = if (missingGaps.isNotEmpty()) {
                    " ya chhoota hua #${missingGaps.first()}"
                } else {
                    ""
                }
                return InvoiceNumberValidation(
                    isValid = false,
                    isSkippedAhead = true,
                    errorMessage = "Invoice number skip nahi kar sakte! Sabse bada bill #$highestFormatted hai — agla valid number #$nextSequentialFormatted$gapHint hi dal sakte hain.",
                    highestExistingFormatted = highestFormatted,
                    expectedNextFormatted = nextSequentialFormatted,
                    missingGapNumbers = missingGaps,
                )
            }
        }

        return InvoiceNumberValidation(
            isValid = true,
            highestExistingFormatted = highestFormatted,
            expectedNextFormatted = nextSequentialFormatted,
            missingGapNumbers = missingGaps,
        )
    }

    /**
     * Scans saved invoices of the same type to determine the next sequential invoice number
     * (preserving prefix & zero-padding, e.g., INV-045 -> INV-046, 45 -> 46).
     * - Never jumps ahead due to a stale `profile.nextInvoiceNumber` when bills already exist.
     * - For Sale invoices, if a recent gap exists (e.g., 1003 missing between 1001..1005),
     *   auto-suggests that missing number first so no invoice number stays skipped.
     */
    fun suggestNextInvoiceNumber(
        existingInvoices: List<Invoice>,
        billType: BillType,
        profile: BusinessProfile,
    ): String {
        val sameTypeInvoices = existingInvoices.filter { it.billType == billType.name }
        val pool = if (sameTypeInvoices.isNotEmpty()) {
            sameTypeInvoices
        } else if (billType == BillType.SALE) {
            existingInvoices
        } else {
            emptyList()
        }

        val parsedEntries = pool.mapNotNull { parseInvoiceNumberParts(it.invoiceNumber) }
        val bestParsed = parsedEntries.maxByOrNull { it.number }

        val usedKeys = existingInvoices
            .map { it.invoiceNumber.trim().lowercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .toSet()

        // If Sale invoices already exist and there is a recent missing gap, suggest filling the earliest gap first
        if (billType == BillType.SALE && bestParsed != null && parsedEntries.size >= 2) {
            val minNum = parsedEntries.minOf { it.number }
            val maxNum = bestParsed.number
            val existingNums = parsedEntries.map { it.number }.toSet()
            val gapWindowStart = maxOf(minNum, maxNum - AUTO_FILL_GAP_WINDOW)
            var gapCandidate = gapWindowStart
            while (gapCandidate < maxNum) {
                if (gapCandidate !in existingNums) {
                    val formattedGap = formatIncrementedInvoiceNumber(bestParsed.prefix, gapCandidate, bestParsed.digitWidth)
                    if (formattedGap.trim().lowercase(Locale.US) !in usedKeys) {
                        return formattedGap
                    }
                }
                gapCandidate++
            }
        }

        val basePrefix: String
        var candidateNum: Long
        val digitWidth: Int

        if (bestParsed != null) {
            basePrefix = bestParsed.prefix
            digitWidth = bestParsed.digitWidth
            // Strictly maxExisting + 1 so numbers are never skipped by a drifted profile counter
            candidateNum = bestParsed.number + 1L
        } else {
            basePrefix = if (billType == BillType.PURCHASE && profile.invoicePrefix.isBlank()) {
                "PUR-"
            } else {
                profile.invoicePrefix
            }
            digitWidth = 0
            candidateNum = if (billType == BillType.SALE) {
                profile.nextInvoiceNumber.coerceAtLeast(1L)
            } else {
                1L
            }
        }

        var suggestion = formatIncrementedInvoiceNumber(basePrefix, candidateNum, digitWidth)
        var guard = 0
        while (suggestion.trim().lowercase(Locale.US) in usedKeys && guard < 10_000) {
            candidateNum++
            suggestion = formatIncrementedInvoiceNumber(basePrefix, candidateNum, digitWidth)
            guard++
        }
        return suggestion
    }

    /**
     * Sorts invoices in strict descending order by numeric invoice number (largest on top -> smallest at bottom,
     * e.g., 1010, 1009, 1008, ..., 1001), with date and creation timestamp as deterministic tie-breakers.
     */
    fun sortInvoicesDescendingByNumber(invoices: List<Invoice>): List<Invoice> {
        if (invoices.size <= 1) return invoices
        return invoices.sortedWith(
            compareByDescending<Invoice> { inv ->
                parseInvoiceNumberParts(inv.invoiceNumber)?.number ?: Long.MIN_VALUE
            }.thenByDescending { inv ->
                parseInvoiceDateMillis(inv.invoiceDate) ?: inv.createdAt?.toDate()?.time ?: 0L
            }.thenByDescending { inv ->
                inv.invoiceNumber.trim().lowercase(Locale.US)
            }.thenByDescending { inv ->
                inv.id
            },
        )
    }

    fun isDuplicateInvoiceNumber(
        candidate: String,
        existingInvoices: List<Invoice>,
        excludeInvoiceId: String = "",
    ): Boolean {
        val normalized = candidate.trim()
        if (normalized.isEmpty()) return false
        return existingInvoices.any { inv ->
            inv.id != excludeInvoiceId &&
                inv.invoiceNumber.trim().equals(normalized, ignoreCase = true)
        }
    }

    // --- DATE RANGE PARSING FOR BILL HISTORY FILTERING ---

    fun parseInvoiceDateMillis(rawDate: String): Long? {
        val trimmed = rawDate.trim()
        if (trimmed.isEmpty()) return null
        val patterns = listOf("dd/MM/yyyy", "dd-MM-yyyy", "yyyy-MM-dd", "dd-MMM-yyyy", "dd MMM yyyy", "d/M/yyyy", "d-M-yyyy")
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                    isLenient = false
                    timeZone = TimeZone.getTimeZone("UTC")
                }
                val parsed = sdf.parse(trimmed) ?: continue
                return normalizeToUtcDayStart(parsed.time)
            } catch (_: Exception) {
                // Try next pattern
            }
        }
        return null
    }

    fun normalizeToUtcDayStart(epochMillis: Long): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = epochMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun formatDateMillis(epochMillis: Long): String {
        val sdf = SimpleDateFormat("dd/MM/yyyy", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(Date(epochMillis))
    }

    private val MONTH_FULL_NAMES = arrayOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )

    private val MONTH_SHORT_NAMES = arrayOf(
        "Jan", "Feb", "Mar", "Apr", "May", "Jun",
        "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
    )

    /**
     * Extracts (year, month1Based) from an invoice date string, e.g. "01/10/2026" -> (2026, 10).
     */
    fun extractInvoiceYearMonth(rawDate: String): Pair<Int, Int>? {
        val millis = parseInvoiceDateMillis(rawDate) ?: return null
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = millis
        }
        return cal.get(Calendar.YEAR) to (cal.get(Calendar.MONTH) + 1)
    }

    fun formatYearMonthKey(year: Int, month1Based: Int): String =
        String.format(Locale.US, "%04d-%02d", year, month1Based)

    fun formatYearMonthLabel(year: Int, month1Based: Int): String {
        val idx = (month1Based - 1).coerceIn(0, 11)
        return "${MONTH_FULL_NAMES[idx]} $year"
    }

    fun formatYearMonthShortLabel(year: Int, month1Based: Int): String {
        val idx = (month1Based - 1).coerceIn(0, 11)
        return "${MONTH_SHORT_NAMES[idx]} $year"
    }

    /**
     * Builds searchable month/year tokens for an invoice date so users can search
     * "October", "Oct", "Oct 2026", "10/2026", "2026-10", etc. in the Bills search box.
     */
    fun buildDateSearchTokens(rawDate: String): String {
        val ym = extractInvoiceYearMonth(rawDate) ?: return rawDate
        val (year, month) = ym
        val mm = month.toString().padStart(2, '0')
        val idx = (month - 1).coerceIn(0, 11)
        return "${rawDate.trim()} ${MONTH_FULL_NAMES[idx]} ${MONTH_SHORT_NAMES[idx]} ${MONTH_FULL_NAMES[idx]} $year ${MONTH_SHORT_NAMES[idx]} $year $mm/$year $mm-$year $year-$mm"
    }
}

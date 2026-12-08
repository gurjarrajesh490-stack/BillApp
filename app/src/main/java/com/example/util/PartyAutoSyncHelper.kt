package com.example.util

import com.example.model.BillType
import com.example.model.Invoice
import com.example.model.Party
import com.example.model.PartyType
import java.util.Locale

/**
 * Pure, testable helper that derives and merges Customer / Party records from existing or newly
 * saved GST bills so every billed party automatically appears in Customers, Parties Directory,
 * and the New Invoice "Select Customer" picker without duplicates.
 */
object PartyAutoSyncHelper {

    fun normalizeName(name: String): String =
        name.trim()
            .replace(Regex("\\s+"), " ")
            .lowercase(Locale.US)

    fun normalizeGstin(gstin: String): String =
        gstin.trim()
            .replace(Regex("\\s+"), "")
            .uppercase(Locale.US)
            .take(20)

    /**
     * Canonical keys identifying a party for deduplication & explicit-deletion tracking.
     * Always includes the normalized name key (if non-blank) and optionally `gstin:<GSTIN>`.
     */
    fun keysForParty(name: String, gstin: String = ""): Set<String> {
        val keys = LinkedHashSet<String>(2)
        val normName = normalizeName(name)
        if (normName.isNotEmpty()) {
            keys.add("name:$normName")
        }
        val normGstin = normalizeGstin(gstin)
        if (normGstin.length >= 10) {
            keys.add("gstin:$normGstin")
        }
        return keys
    }

    /**
     * Computes new [Party] records to create for all parties appearing in [invoices] that do not
     * already exist in [existingParties] and are not in [excludedKeys] (e.g. explicitly deleted
     * by the user or already queued in the current session).
     *
     * Multiple invoices for the same party are merged into one deduplicated [Party] using the
     * richest available GSTIN, address, city/PIN, state, mobile, and distinct consignee details.
     */
    fun computeMissingParties(
        invoices: List<Invoice>,
        existingParties: List<Party>,
        excludedKeys: Set<String> = emptySet(),
    ): List<Party> {
        if (invoices.isEmpty()) return emptyList()

        val existingKeys = HashSet<String>(existingParties.size * 2)
        for (party in existingParties) {
            existingKeys.addAll(keysForParty(party.name, party.gstin))
        }

        val grouped = LinkedHashMap<String, MutableList<Invoice>>()
        val gstinToGroupKey = HashMap<String, String>()

        for (inv in invoices) {
            val cleanName = inv.buyerName.trim().replace(Regex("\\s+"), " ").take(150)
            if (cleanName.isBlank()) continue

            val normName = normalizeName(cleanName)
            val normGstin = normalizeGstin(inv.buyerGstin)
            val candidateKeys = keysForParty(cleanName, normGstin)

            // Skip if already present in saved parties or explicitly excluded/dismissed
            if (candidateKeys.any { it in existingKeys || it in excludedKeys }) continue

            val groupKey = when {
                normGstin.length >= 10 && gstinToGroupKey.containsKey(normGstin) ->
                    gstinToGroupKey.getValue(normGstin)
                grouped.containsKey(normName) -> normName
                else -> normName
            }

            grouped.getOrPut(groupKey) { mutableListOf() }.add(inv)
            if (normGstin.length >= 10 && !gstinToGroupKey.containsKey(normGstin)) {
                gstinToGroupKey[normGstin] = groupKey
            }
        }

        return grouped.values.mapNotNull { partyInvoices ->
            buildPartyFromInvoiceGroup(partyInvoices)
        }.sortedBy { it.name.lowercase(Locale.US) }
    }

    /**
     * Computes a create-or-enrich [Party] upsert for a single saved/edited [invoice]:
     * - If no matching party exists in [existingParties], returns a new [Party] (`id = ""`).
     * - If a matching party exists and [invoice] supplies previously missing details (GSTIN,
     *   address, city/PIN, state, mobile, distinct consignee, or upgrades `BUYER`/`SUPPLIER`
     *   to `BOTH`), returns the updated [Party] preserving its `id` and existing fields.
     * - Otherwise returns `null` (no write needed).
     */
    fun buildPartyUpsertForInvoice(
        invoice: Invoice,
        existingParties: List<Party>,
    ): Party? {
        val cleanName = invoice.buyerName.trim().replace(Regex("\\s+"), " ").take(150)
        if (cleanName.isBlank()) return null

        val normName = normalizeName(cleanName)
        val normGstin = normalizeGstin(invoice.buyerGstin)

        val matched = existingParties.firstOrNull { party ->
            (normGstin.length >= 10 && normalizeGstin(party.gstin) == normGstin) ||
                normalizeName(party.name) == normName
        }

        val invoicePartyType = if (BillType.fromRaw(invoice.billType) == BillType.PURCHASE) {
            PartyType.SUPPLIER
        } else {
            PartyType.BUYER
        }

        val cleanAddress = invoice.buyerAddress.trim().take(400)
        val cleanCityPin = invoice.buyerCityPin.trim().take(150)
        val cleanState = resolveState(invoice.buyerState, normGstin)
        val cleanMobile = invoice.buyerMobile.trim().take(30)
        val (distinctConsigneeName, distinctConsigneeAddress, distinctConsigneeState) =
            extractDistinctConsignee(invoice)

        if (matched == null) {
            return Party(
                id = "",
                name = cleanName,
                partyType = invoicePartyType.name,
                address = cleanAddress,
                cityPin = cleanCityPin,
                state = cleanState,
                gstin = normGstin,
                mobile = cleanMobile,
                email = "",
                consigneeName = distinctConsigneeName,
                consigneeAddress = distinctConsigneeAddress,
                consigneeState = distinctConsigneeState,
            )
        }

        val existingType = PartyType.fromRaw(matched.partyType)
        val mergedType = when {
            existingType == PartyType.BOTH -> PartyType.BOTH
            existingType != invoicePartyType -> PartyType.BOTH
            else -> existingType
        }

        val mergedGstin = matched.gstin.trim().take(20).ifBlank { normGstin }
        val mergedAddress = matched.address.trim().take(400).ifBlank { cleanAddress }
        val mergedCityPin = matched.cityPin.trim().take(150).ifBlank { cleanCityPin }
        val mergedState = matched.state.trim().take(100).ifBlank { cleanState }
        val mergedMobile = matched.mobile.trim().take(30).ifBlank { cleanMobile }
        val mergedConsigneeName = matched.consigneeName.trim().take(150).ifBlank { distinctConsigneeName }
        val mergedConsigneeAddress = matched.consigneeAddress.trim().take(300).ifBlank { distinctConsigneeAddress }
        val mergedConsigneeState = matched.consigneeState.trim().take(100).ifBlank { distinctConsigneeState }

        val changed =
            mergedType.name != PartyType.fromRaw(matched.partyType).name ||
                mergedGstin != matched.gstin.trim().take(20) ||
                mergedAddress != matched.address.trim().take(400) ||
                mergedCityPin != matched.cityPin.trim().take(150) ||
                mergedState != matched.state.trim().take(100) ||
                mergedMobile != matched.mobile.trim().take(30) ||
                mergedConsigneeName != matched.consigneeName.trim().take(150) ||
                mergedConsigneeAddress != matched.consigneeAddress.trim().take(300) ||
                mergedConsigneeState != matched.consigneeState.trim().take(100)

        if (!changed) return null

        return matched.copy(
            partyType = mergedType.name,
            gstin = mergedGstin,
            address = mergedAddress,
            cityPin = mergedCityPin,
            state = mergedState,
            mobile = mergedMobile,
            consigneeName = mergedConsigneeName,
            consigneeAddress = mergedConsigneeAddress,
            consigneeState = mergedConsigneeState,
        )
    }

    /**
     * Computes all new + enriched parties from a batch of newly imported [invoices].
     */
    fun computePartiesToUpsertForBatch(
        invoices: List<Invoice>,
        existingParties: List<Party>,
    ): List<Party> {
        if (invoices.isEmpty()) return emptyList()

        val workingParties = existingParties.toMutableList()
        val resultByKey = LinkedHashMap<String, Party>()

        for (inv in invoices) {
            val upsert = buildPartyUpsertForInvoice(inv, workingParties) ?: continue
            val key = if (upsert.id.isNotBlank()) "id:${upsert.id}" else "name:${normalizeName(upsert.name)}"
            resultByKey[key] = upsert

            val existingIdx = if (upsert.id.isNotBlank()) {
                workingParties.indexOfFirst { it.id == upsert.id }
            } else {
                workingParties.indexOfFirst { normalizeName(it.name) == normalizeName(upsert.name) }
            }
            if (existingIdx >= 0) {
                workingParties[existingIdx] = upsert
            } else {
                workingParties.add(upsert)
            }
        }
        return resultByKey.values.toList()
    }

    private fun buildPartyFromInvoiceGroup(invoices: List<Invoice>): Party? {
        val displayName = invoices
            .map { it.buyerName.trim().replace(Regex("\\s+"), " ").take(150) }
            .firstOrNull { it.isNotBlank() }
            ?: return null

        val hasSale = invoices.any { BillType.fromRaw(it.billType) == BillType.SALE }
        val hasPurchase = invoices.any { BillType.fromRaw(it.billType) == BillType.PURCHASE }
        val partyType = when {
            hasSale && hasPurchase -> PartyType.BOTH
            hasPurchase -> PartyType.SUPPLIER
            else -> PartyType.BUYER
        }

        val gstin = invoices.map { normalizeGstin(it.buyerGstin) }.firstOrNull { it.isNotBlank() }.orEmpty()
        val address = invoices.map { it.buyerAddress.trim().take(400) }.firstOrNull { it.isNotBlank() }.orEmpty()
        val cityPin = invoices.map { it.buyerCityPin.trim().take(150) }.firstOrNull { it.isNotBlank() }.orEmpty()
        val rawState = invoices.map { it.buyerState.trim().take(100) }.firstOrNull { it.isNotBlank() }.orEmpty()
        val state = resolveState(rawState, gstin)
        val mobile = invoices.map { it.buyerMobile.trim().take(30) }.firstOrNull { it.isNotBlank() }.orEmpty()

        val distinctConsignee = invoices
            .map { extractDistinctConsignee(it) }
            .firstOrNull { it.first.isNotBlank() || it.second.isNotBlank() }
            ?: Triple("", "", "")

        return Party(
            id = "",
            name = displayName,
            partyType = partyType.name,
            address = address,
            cityPin = cityPin,
            state = state,
            gstin = gstin,
            mobile = mobile,
            email = "",
            consigneeName = distinctConsignee.first,
            consigneeAddress = distinctConsignee.second,
            consigneeState = distinctConsignee.third,
        )
    }

    private fun resolveState(rawState: String, gstin: String): String {
        val trimmed = rawState.trim().take(100)
        if (trimmed.isNotBlank()) return trimmed
        if (gstin.length >= 2) {
            return IndianGstCalculator.stateNameFromGstin(gstin).take(100)
        }
        return ""
    }

    /**
     * Returns consignee fields only when the invoice's Ship-To differs from Bill-To.
     * Avoids falsely unchecking "Same as Billing Address" when selecting the customer later.
     */
    private fun extractDistinctConsignee(invoice: Invoice): Triple<String, String, String> {
        val cName = invoice.consigneeName.trim().take(150)
        val cAddr = invoice.consigneeAddress.trim().take(300)
        val cState = invoice.consigneeState.trim().take(100)
        if (cName.isBlank() && cAddr.isBlank()) return Triple("", "", "")

        val sameName = cName.isBlank() || normalizeName(cName) == normalizeName(invoice.buyerName)
        val sameAddr = cAddr.isBlank() || normalizeName(cAddr) == normalizeName(invoice.buyerAddress)
        return if (sameName && sameAddr) {
            Triple("", "", "")
        } else {
            Triple(cName, cAddr, cState)
        }
    }
}

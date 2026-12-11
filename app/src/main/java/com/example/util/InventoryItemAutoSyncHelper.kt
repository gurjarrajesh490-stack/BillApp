package com.example.util

import com.example.model.BillType
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.InvoiceLineItem
import java.util.Locale

/**
 * Pure, testable helper that derives and merges [InventoryItem] catalog entries from existing
 * or newly saved GST bills so every billed item automatically appears in Stock/Inventory and
 * the New Invoice item picker without duplicates or bogus stock counts.
 */
object InventoryItemAutoSyncHelper {

    fun normalizeName(name: String): String =
        name.trim()
            .replace(Regex("\\s+"), " ")
            .lowercase(Locale.US)

    fun keyForItem(name: String): String? {
        val norm = normalizeName(name)
        return if (norm.isNotEmpty()) "item:$norm" else null
    }

    fun keysForInvoiceItems(invoices: List<Invoice>): Set<String> {
        val keys = LinkedHashSet<String>()
        for (inv in invoices) {
            for (line in inv.items) {
                keyForItem(line.description)?.let { keys.add(it) }
            }
        }
        return keys
    }

    /**
     * Computes new [InventoryItem] records to create for every item appearing in [invoices] that
     * does not already exist in [existingItems] and is not in [excludedKeys] (e.g. explicitly
     * deleted by the user or already synced in the current session).
     *
     * Multiple line occurrences across bills are merged into one deduplicated catalog item using
     * the richest available HSN/SAC, unit, GST rate, sale rate, and purchase rate, with safe
     * `currentStock = 0.0` so historical bills never fabricate negative stock balances.
     */
    fun computeMissingItems(
        invoices: List<Invoice>,
        existingItems: List<InventoryItem>,
        excludedKeys: Set<String> = emptySet(),
    ): List<InventoryItem> {
        if (invoices.isEmpty()) return emptyList()

        val existingNames = HashSet<String>(existingItems.size)
        val existingIds = HashSet<String>(existingItems.size)
        for (item in existingItems) {
            val norm = normalizeName(item.name)
            if (norm.isNotEmpty()) existingNames.add(norm)
            if (item.id.isNotBlank()) existingIds.add(item.id)
        }

        val grouped = LinkedHashMap<String, MutableList<Pair<BillType, InvoiceLineItem>>>()

        for (inv in invoices) {
            val billType = BillType.fromRaw(inv.billType)
            for (line in inv.items) {
                val cleanName = line.description.trim().replace(Regex("\\s+"), " ").take(150)
                if (cleanName.isBlank()) continue

                val normName = normalizeName(cleanName)
                val key = "item:$normName"

                if (normName in existingNames || key in excludedKeys) continue
                if (line.inventoryItemId.isNotBlank() && line.inventoryItemId in existingIds) continue

                grouped.getOrPut(normName) { mutableListOf() }.add(billType to line)
            }
        }

        return grouped.values.mapNotNull { occurrences ->
            buildItemFromOccurrences(occurrences)
        }.sortedBy { it.name.lowercase(Locale.US) }
    }

    /**
     * Computes create-or-enrich [InventoryItem] upserts for a batch of newly saved/imported
     * [invoices].
     * - Missing items are returned with `id = ""` and `currentStock = 0.0`.
     * - Existing items are only returned if [invoices] fills blank `hsnSac` or zero
     *   `saleRate`/`purchaseRate`/`gstRate` (preserving `currentStock` and other fields).
     */
    fun computeItemUpsertsForBatch(
        invoices: List<Invoice>,
        existingItems: List<InventoryItem>,
        allowCreateNew: Boolean = true,
    ): List<InventoryItem> {
        if (invoices.isEmpty()) return emptyList()

        val working = existingItems.toMutableList()
        val resultByKey = LinkedHashMap<String, InventoryItem>()

        for (inv in invoices) {
            val billType = BillType.fromRaw(inv.billType)
            for (line in inv.items) {
                val cleanName = line.description.trim().replace(Regex("\\s+"), " ").take(150)
                if (cleanName.isBlank()) continue

                val normName = normalizeName(cleanName)
                val matchedIdx = working.indexOfFirst { item ->
                    (line.inventoryItemId.isNotBlank() && item.id == line.inventoryItemId) ||
                        normalizeName(item.name) == normName
                }

                val cleanHsn = line.hsnSac.trim().take(20)
                val cleanUnit = line.unit.trim().uppercase(Locale.US).ifBlank { "PCS" }.take(20)
                val cleanRate = IndianGstCalculator.round2(line.rate.coerceIn(0.0, 999999999.0))
                val cleanGst = IndianGstCalculator.round2(line.gstRate.coerceIn(0.0, 100.0))

                if (matchedIdx < 0) {
                    if (!allowCreateNew) continue
                    val created = InventoryItem(
                        id = "",
                        name = cleanName,
                        hsnSac = cleanHsn,
                        unit = cleanUnit,
                        currentStock = 0.0,
                        minStockAlert = 10.0,
                        saleRate = if (billType == BillType.SALE) cleanRate else 0.0,
                        purchaseRate = if (billType == BillType.PURCHASE) cleanRate else 0.0,
                        gstRate = cleanGst,
                    )
                    working.add(created)
                    resultByKey["new:$normName"] = created
                } else {
                    val matched = working[matchedIdx]
                    val mergedHsn = matched.hsnSac.trim().take(20).ifBlank { cleanHsn }
                    val mergedSaleRate = if (matched.saleRate > 0.0) {
                        matched.saleRate
                    } else if (billType == BillType.SALE && cleanRate > 0.0) {
                        cleanRate
                    } else {
                        matched.saleRate
                    }
                    val mergedPurchaseRate = if (matched.purchaseRate > 0.0) {
                        matched.purchaseRate
                    } else if (billType == BillType.PURCHASE && cleanRate > 0.0) {
                        cleanRate
                    } else {
                        matched.purchaseRate
                    }
                    val mergedGst = if (matched.gstRate > 0.0) {
                        matched.gstRate
                    } else if (cleanGst > 0.0) {
                        cleanGst
                    } else {
                        matched.gstRate
                    }

                    val changed =
                        mergedHsn != matched.hsnSac.trim().take(20) ||
                            mergedSaleRate != matched.saleRate ||
                            mergedPurchaseRate != matched.purchaseRate ||
                            mergedGst != matched.gstRate

                    if (changed) {
                        val updated = matched.copy(
                            hsnSac = mergedHsn,
                            saleRate = mergedSaleRate,
                            purchaseRate = mergedPurchaseRate,
                            gstRate = mergedGst,
                        )
                        working[matchedIdx] = updated
                        val key = if (updated.id.isNotBlank()) "id:${updated.id}" else "new:$normName"
                        resultByKey[key] = updated
                    }
                }
            }
        }
        return resultByKey.values.toList()
    }

    private fun buildItemFromOccurrences(
        occurrences: List<Pair<BillType, InvoiceLineItem>>,
    ): InventoryItem? {
        val displayName = occurrences
            .map { it.second.description.trim().replace(Regex("\\s+"), " ").take(150) }
            .firstOrNull { it.isNotBlank() }
            ?: return null

        val hsnSac = occurrences
            .map { it.second.hsnSac.trim().take(20) }
            .firstOrNull { it.isNotBlank() }
            .orEmpty()

        val unit = occurrences
            .map { it.second.unit.trim().uppercase(Locale.US).take(20) }
            .firstOrNull { it.isNotBlank() }
            ?: "PCS"

        val saleRate = occurrences
            .filter { it.first == BillType.SALE }
            .map { IndianGstCalculator.round2(it.second.rate.coerceIn(0.0, 999999999.0)) }
            .firstOrNull { it > 0.0 }
            ?: 0.0

        val purchaseRate = occurrences
            .filter { it.first == BillType.PURCHASE }
            .map { IndianGstCalculator.round2(it.second.rate.coerceIn(0.0, 999999999.0)) }
            .firstOrNull { it > 0.0 }
            ?: 0.0

        val gstRate = occurrences
            .map { IndianGstCalculator.round2(it.second.gstRate.coerceIn(0.0, 100.0)) }
            .firstOrNull { it > 0.0 }
            ?: 0.0

        return InventoryItem(
            id = "",
            name = displayName,
            hsnSac = hsnSac,
            unit = unit,
            currentStock = 0.0,
            minStockAlert = 10.0,
            saleRate = saleRate,
            purchaseRate = purchaseRate,
            gstRate = gstRate,
            category = "",
            description = "",
        )
    }
}

package com.example

import com.example.model.BillType
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.InvoiceLineItem
import com.example.util.InventoryItemAutoSyncHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InventoryItemAutoSyncHelperTest {

    @Test
    fun computeMissingItems_deduplicatesAndMergesSalePurchaseRatesHsnAndUnit() {
        val invoices = listOf(
            Invoice(
                invoiceNumber = "105",
                billType = BillType.SALE.name,
                items = listOf(
                    InvoiceLineItem(
                        description = "  Bajri   River Sand ",
                        hsnSac = "",
                        quantity = 20.0,
                        rate = 950.0,
                        unit = "TON",
                        gstRate = 5.0,
                    ),
                ),
            ),
            Invoice(
                invoiceNumber = "102",
                billType = BillType.PURCHASE.name,
                items = listOf(
                    InvoiceLineItem(
                        description = "BAJRI RIVER SAND",
                        hsnSac = "250510",
                        quantity = 30.0,
                        rate = 780.0,
                        unit = "ton",
                        gstRate = 5.0,
                    ),
                    InvoiceLineItem(
                        description = "10mm Grit",
                        hsnSac = "251710",
                        quantity = 15.0,
                        rate = 620.0,
                        unit = "",
                        gstRate = 5.0,
                    ),
                ),
            ),
        )

        val missing = InventoryItemAutoSyncHelper.computeMissingItems(
            invoices = invoices,
            existingItems = emptyList(),
        )

        assertEquals(2, missing.size)

        val grit = missing.first { it.name == "10mm Grit" }
        assertEquals("251710", grit.hsnSac)
        assertEquals("PCS", grit.unit) // fallback when blank
        assertEquals(0.0, grit.currentStock, 0.001)
        assertEquals(0.0, grit.saleRate, 0.001)
        assertEquals(620.0, grit.purchaseRate, 0.001)
        assertEquals(5.0, grit.gstRate, 0.001)

        val bajri = missing.first { it.name.equals("Bajri River Sand", ignoreCase = true) }
        assertEquals("250510", bajri.hsnSac)
        assertEquals("TON", bajri.unit)
        assertEquals(0.0, bajri.currentStock, 0.001)
        assertEquals(950.0, bajri.saleRate, 0.001)
        assertEquals(780.0, bajri.purchaseRate, 0.001)
        assertEquals(5.0, bajri.gstRate, 0.001)
    }

    @Test
    fun computeMissingItems_skipsExistingAndDismissedItems() {
        val existing = listOf(
            InventoryItem(id = "i1", name = "20mm Grit", unit = "TON"),
        )
        val dismissed = setOfNotNull(InventoryItemAutoSyncHelper.keyForItem("Dust"))
        val invoices = listOf(
            Invoice(
                invoiceNumber = "1",
                items = listOf(
                    InvoiceLineItem(description = "20MM GRIT", unit = "TON"),
                    InvoiceLineItem(description = "  dust  ", unit = "TON"),
                    InvoiceLineItem(description = "Portland Cement", hsnSac = "2523", unit = "BAG", rate = 380.0, gstRate = 28.0),
                ),
            ),
        )

        val missing = InventoryItemAutoSyncHelper.computeMissingItems(
            invoices = invoices,
            existingItems = existing,
            excludedKeys = dismissed,
        )

        assertEquals(1, missing.size)
        assertEquals("Portland Cement", missing.first().name)
        assertEquals("BAG", missing.first().unit)
    }

    @Test
    fun computeItemUpsertsForBatch_enrichesBlankFieldsWithoutClobberingStockOrNonBlankRates() {
        val existing = listOf(
            InventoryItem(
                id = "i1",
                name = "Bajri",
                hsnSac = "",
                unit = "TON",
                currentStock = 42.5,
                saleRate = 1000.0,
                purchaseRate = 0.0,
                gstRate = 0.0,
            ),
        )
        val invoice = Invoice(
            invoiceNumber = "200",
            billType = BillType.PURCHASE.name,
            items = listOf(
                InvoiceLineItem(
                    description = "BAJRI",
                    hsnSac = "250510999999999999999999",
                    rate = 820.0,
                    unit = "TON",
                    gstRate = 5.0,
                ),
            ),
        )

        val upserts = InventoryItemAutoSyncHelper.computeItemUpsertsForBatch(
            invoices = listOf(invoice),
            existingItems = existing,
            allowCreateNew = false,
        )

        assertEquals(1, upserts.size)
        val updated = upserts.first()
        assertEquals("i1", updated.id)
        assertEquals(42.5, updated.currentStock, 0.001)
        assertEquals(1000.0, updated.saleRate, 0.001)
        assertEquals(820.0, updated.purchaseRate, 0.001)
        assertEquals(5.0, updated.gstRate, 0.001)
        assertTrue(updated.hsnSac.length <= 20)
    }
}

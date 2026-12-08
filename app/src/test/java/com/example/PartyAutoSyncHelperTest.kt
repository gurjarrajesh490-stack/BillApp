package com.example

import com.example.model.BillType
import com.example.model.Invoice
import com.example.model.Party
import com.example.model.PartyType
import com.example.util.PartyAutoSyncHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PartyAutoSyncHelperTest {

    @Test
    fun computeMissingParties_deduplicatesCaseInsensitivelyAndMergesRichestDetails() {
        val invoices = listOf(
            Invoice(
                invoiceNumber = "105",
                billType = BillType.SALE.name,
                buyerName = "  Yash   Builders ",
                buyerAddress = "",
                buyerGstin = "",
                buyerState = "",
                buyerMobile = "9876543210",
            ),
            Invoice(
                invoiceNumber = "102",
                billType = BillType.SALE.name,
                buyerName = "YASH BUILDERS",
                buyerAddress = "Plot 12, Industrial Area",
                buyerCityPin = "Jaipur 302013",
                buyerGstin = "08abcde1234f1z5",
                buyerState = "Rajasthan",
                buyerMobile = "",
            ),
            Invoice(
                invoiceNumber = "101",
                billType = BillType.PURCHASE.name,
                buyerName = "SHREE SHYAM TRADING",
                buyerAddress = "Main Market",
                buyerGstin = "08ZZZZZ1111Z1Z9",
            ),
        )

        val missing = PartyAutoSyncHelper.computeMissingParties(
            invoices = invoices,
            existingParties = emptyList(),
        )

        assertEquals(2, missing.size)

        val shree = missing.first { it.name == "SHREE SHYAM TRADING" }
        assertEquals(PartyType.SUPPLIER.name, shree.partyType)
        assertEquals("08ZZZZZ1111Z1Z9", shree.gstin)
        assertEquals("Rajasthan", shree.state)

        val yash = missing.first { it.name.equals("Yash Builders", ignoreCase = true) }
        assertEquals(PartyType.BUYER.name, yash.partyType)
        assertEquals("08ABCDE1234F1Z5", yash.gstin)
        assertEquals("Plot 12, Industrial Area", yash.address)
        assertEquals("Jaipur 302013", yash.cityPin)
        assertEquals("Rajasthan", yash.state)
        assertEquals("9876543210", yash.mobile)
    }

    @Test
    fun computeMissingParties_marksPartyAsBothWhenInSaleAndPurchase() {
        val invoices = listOf(
            Invoice(invoiceNumber = "1", billType = BillType.SALE.name, buyerName = "H&H Solutions"),
            Invoice(invoiceNumber = "2", billType = BillType.PURCHASE.name, buyerName = "h&h solutions"),
        )

        val missing = PartyAutoSyncHelper.computeMissingParties(invoices, emptyList())
        assertEquals(1, missing.size)
        assertEquals(PartyType.BOTH.name, missing.first().partyType)
    }

    @Test
    fun computeMissingParties_skipsExistingAndDismissedParties() {
        val existing = listOf(
            Party(id = "p1", name = "A.J. CONSTRUCTION COMPANY", gstin = "08AAAAA0000A1Z5"),
        )
        val dismissed = PartyAutoSyncHelper.keysForParty("RAJEEV PRAKASH SINGH")
        val invoices = listOf(
            Invoice(invoiceNumber = "1", buyerName = "a.j. construction company"),
            Invoice(invoiceNumber = "2", buyerName = "Rajeev Prakash Singh"),
            Invoice(invoiceNumber = "3", buyerName = "LNA INFRAPROJECTS PVT. LTD"),
        )

        val missing = PartyAutoSyncHelper.computeMissingParties(
            invoices = invoices,
            existingParties = existing,
            excludedKeys = dismissed,
        )
        assertEquals(1, missing.size)
        assertEquals("LNA INFRAPROJECTS PVT. LTD", missing.first().name)
    }

    @Test
    fun buildPartyUpsertForInvoice_enrichesBlankFieldsAndUpgradesTypeWithoutOverwriting() {
        val existing = listOf(
            Party(
                id = "p1",
                name = "Yash Builders",
                partyType = PartyType.BUYER.name,
                address = "Old Saved Address",
                gstin = "",
                mobile = "",
            ),
        )
        val invoice = Invoice(
            invoiceNumber = "200",
            billType = BillType.PURCHASE.name,
            buyerName = "YASH BUILDERS",
            buyerAddress = "New Invoice Address",
            buyerGstin = "08ABCDE1234F1Z5EXTRA123456",
            buyerMobile = "9999988888",
            consigneeName = "Site Office",
            consigneeAddress = "B".repeat(350),
            consigneeState = "Rajasthan",
        )

        val upsert = PartyAutoSyncHelper.buildPartyUpsertForInvoice(invoice, existing)
        assertNotNull(upsert)
        upsert!!
        assertEquals("p1", upsert.id)
        assertEquals(PartyType.BOTH.name, upsert.partyType)
        // Preserves existing non-blank address
        assertEquals("Old Saved Address", upsert.address)
        // Enforces Firestore max length limits (gstin <= 20, consigneeAddress <= 300)
        assertTrue(upsert.gstin.length <= 20)
        assertTrue(upsert.consigneeAddress.length <= 300)
        assertEquals("9999988888", upsert.mobile)
        assertEquals("Site Office", upsert.consigneeName)
    }

    @Test
    fun buildPartyUpsertForInvoice_ignoresIdenticalConsigneeAndReturnsNullWhenUnchanged() {
        val existing = listOf(
            Party(
                id = "p2",
                name = "H&H Solutions",
                partyType = PartyType.BUYER.name,
                address = "Sector 5",
                state = "Rajasthan",
            ),
        )
        val invoice = Invoice(
            invoiceNumber = "201",
            billType = BillType.SALE.name,
            buyerName = "H&H Solutions",
            buyerAddress = "Sector 5",
            buyerState = "Rajasthan",
            consigneeName = "H&H Solutions",
            consigneeAddress = "Sector 5",
        )

        val upsert = PartyAutoSyncHelper.buildPartyUpsertForInvoice(invoice, existing)
        assertNull(upsert)
    }
}

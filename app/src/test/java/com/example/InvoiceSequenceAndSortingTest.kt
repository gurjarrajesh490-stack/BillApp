package com.example

import com.example.model.BillType
import com.example.model.BusinessProfile
import com.example.model.Invoice
import com.example.util.IndianGstCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InvoiceSequenceAndSortingTest {

    private fun sale(id: String, no: String, date: String = "10/12/2026"): Invoice =
        Invoice(
            id = id,
            invoiceNumber = no,
            invoiceDate = date,
            billType = BillType.SALE.name,
            buyerName = "Test Party",
        )

    private fun purchase(id: String, no: String, date: String = "10/12/2026"): Invoice =
        Invoice(
            id = id,
            invoiceNumber = no,
            invoiceDate = date,
            billType = BillType.PURCHASE.name,
            buyerName = "Test Supplier",
        )

    @Test
    fun suggestNextInvoiceNumber_neverSkipsDueToStaleProfileCounter() {
        val existing = listOf(sale("1", "1001"), sale("2", "1002"), sale("3", "1003"))
        val profile = BusinessProfile(nextInvoiceNumber = 1025L) // Stale higher counter
        val suggested = IndianGstCalculator.suggestNextInvoiceNumber(existing, BillType.SALE, profile)
        assertEquals("1004", suggested)
    }

    @Test
    fun missingGapDetection_andAutoFillSuggestion_worksWithPlainAndPrefixedNumbers() {
        val plainExisting = listOf(sale("1", "1001"), sale("2", "1002"), sale("4", "1004"), sale("5", "1005"))
        val missingPlain = IndianGstCalculator.findMissingInvoiceNumbers(plainExisting, BillType.SALE)
        assertEquals(listOf("1003"), missingPlain)
        assertEquals("1003", IndianGstCalculator.suggestNextInvoiceNumber(plainExisting, BillType.SALE, BusinessProfile()))

        val prefixedExisting = listOf(sale("1", "INV-001"), sale("2", "INV-002"), sale("4", "INV-004"))
        val missingPrefixed = IndianGstCalculator.findMissingInvoiceNumbers(prefixedExisting, BillType.SALE)
        assertEquals(listOf("INV-003"), missingPrefixed)
        assertEquals("INV-003", IndianGstCalculator.suggestNextInvoiceNumber(prefixedExisting, BillType.SALE, BusinessProfile()))
    }

    @Test
    fun validateInvoiceNumberSequence_blocksSkippedHigherNumbers_allowsGapAndNext() {
        val existing = listOf(sale("1", "1001"), sale("2", "1002"), sale("4", "1004"))
        val profile = BusinessProfile()

        // Filling missing gap 1003 -> ALLOWED
        val fillGap = IndianGstCalculator.validateInvoiceNumberSequence("1003", BillType.SALE, existing, profile)
        assertTrue(fillGap.isValid)

        // Exact next sequential 1005 -> ALLOWED
        val nextSeq = IndianGstCalculator.validateInvoiceNumberSequence("1005", BillType.SALE, existing, profile)
        assertTrue(nextSeq.isValid)

        // Skipping ahead to 1006 or 1050 -> BLOCKED
        val skippedOne = IndianGstCalculator.validateInvoiceNumberSequence("1006", BillType.SALE, existing, profile)
        assertFalse(skippedOne.isValid)
        assertTrue(skippedOne.isSkippedAhead)

        val skippedMany = IndianGstCalculator.validateInvoiceNumberSequence("1050", BillType.SALE, existing, profile)
        assertFalse(skippedMany.isValid)
        assertTrue(skippedMany.isSkippedAhead)

        // Duplicate 1002 -> BLOCKED
        val dup = IndianGstCalculator.validateInvoiceNumberSequence("1002", BillType.SALE, existing, profile)
        assertFalse(dup.isValid)
        assertTrue(dup.isDuplicate)

        // Editing existing highest bill #1004 keeping #1004 -> ALLOWED; bumping it to #1005 would skip #1004 -> BLOCKED
        val editKeep = IndianGstCalculator.validateInvoiceNumberSequence("1004", BillType.SALE, existing, profile, excludeInvoiceId = "4")
        assertTrue(editKeep.isValid)
        val editSkip = IndianGstCalculator.validateInvoiceNumberSequence("1005", BillType.SALE, existing, profile, excludeInvoiceId = "4")
        assertFalse(editSkip.isValid)
    }

    @Test
    fun validateInvoiceNumberSequence_allowsExternalSupplierNumbersForPurchase() {
        val existing = listOf(purchase("p1", "PUR-1"))
        val externalSupplierBill = IndianGstCalculator.validateInvoiceNumberSequence(
            candidate = "SUP/99881",
            billType = BillType.PURCHASE,
            existingInvoices = existing,
            profile = BusinessProfile(),
        )
        assertTrue(externalSupplierBill.isValid)

        val dupPurchase = IndianGstCalculator.validateInvoiceNumberSequence(
            candidate = "PUR-1",
            billType = BillType.PURCHASE,
            existingInvoices = existing,
            profile = BusinessProfile(),
        )
        assertFalse(dupPurchase.isValid)
        assertTrue(dupPurchase.isDuplicate)
    }

    @Test
    fun sortInvoicesDescendingByNumber_ordersLargestOnTopToSmallestAtBottom() {
        val unsorted = listOf(
            sale("a", "1001", "01/12/2026"),
            sale("b", "1005", "05/12/2026"),
            sale("c", "1003", "10/12/2026"), // Created later to fill gap, must still sit below 1005 and 1004!
            sale("d", "1010", "08/12/2026"),
            sale("e", "1002", "02/12/2026"),
            sale("f", "1004", "04/12/2026"),
        )
        val sorted = IndianGstCalculator.sortInvoicesDescendingByNumber(unsorted)
        assertEquals(
            listOf("1010", "1005", "1004", "1003", "1002", "1001"),
            sorted.map { it.invoiceNumber },
        )
    }

    @Test
    fun unlimitedBills_over250_allPreservedSortedAndDuplicateDetected() {
        val manyBills = (1..320).map { idx ->
            sale("id_$idx", (1000 + idx).toString())
        }.shuffled()
        val sorted = IndianGstCalculator.sortInvoicesDescendingByNumber(manyBills)
        assertEquals(320, sorted.size)
        assertEquals("1320", sorted.first().invoiceNumber)
        assertEquals("1001", sorted.last().invoiceNumber)
        // Oldest bill #1001 (beyond 250) must still be caught as duplicate!
        assertTrue(IndianGstCalculator.isDuplicateInvoiceNumber("1001", sorted))
        // Next sequential is 1321; skipping to 1322 is blocked
        assertEquals("1321", IndianGstCalculator.suggestNextInvoiceNumber(sorted, BillType.SALE, BusinessProfile()))
        assertFalse(IndianGstCalculator.validateInvoiceNumberSequence("1322", BillType.SALE, sorted, BusinessProfile()).isValid)
    }
}

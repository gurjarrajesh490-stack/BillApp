package com.example

import com.example.model.BusinessProfile
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.InvoiceLineItem
import com.example.util.VisitingCardData
import com.example.util.VisitingCardDesign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisitingCardModelsTest {

    @Test
    fun visitingCardHasSixUniqueStudioDesignsOnly() {
        assertEquals(6, VisitingCardDesign.entries.size)
        assertEquals(VisitingCardDesign.LUXURY_GOLD_CHARCOAL, VisitingCardDesign.entries[0])
        assertEquals(VisitingCardDesign.HEXA_ORANGE_BLACK, VisitingCardDesign.entries[1])
        assertEquals(VisitingCardDesign.GEOMETRIC_CYAN_PEAK, VisitingCardDesign.entries[2])
    }

    @Test
    fun visitingCardInfersRealItemsSoldWithoutGstText() {
        val profile = BusinessProfile(
            companyName = "SHREE BALAJI TRANSPORT COMPANY",
            address = "Near The Raghuvanshi School, Amai Road",
            city = "Kotputli",
            state = "Rajasthan",
            mobile = "9772123800",
            email = "surendragurjar40@gmail.com",
            gstin = "08CEIPG4831F1ZM",
        )
        val invoices = listOf(
            Invoice(
                items = listOf(
                    InvoiceLineItem(description = "20mm Grit"),
                    InvoiceLineItem(description = "M-Sand / Dust"),
                ),
            ),
            Invoice(
                items = listOf(
                    InvoiceLineItem(description = "20mm Grit"),
                ),
            ),
        )
        val stock = listOf(
            InventoryItem(name = "10mm Grit"),
        )

        val data = VisitingCardData.fromBusinessContext(
            profile = profile,
            inventoryItems = stock,
            invoices = invoices,
            fallbackName = "Rajesh Kumar Gurjar",
            fallbackEmail = "surendragurjar40@gmail.com",
        )

        assertEquals("20mm Grit", data.featuredItems[0])
        assertTrue(data.featuredItems.contains("M-Sand / Dust"))
        assertTrue(data.featuredItems.contains("10mm Grit"))
        assertTrue(data.tagline.contains("20mm Grit"))
        assertFalse("Tagline must not contain GST text", data.tagline.contains("GST", ignoreCase = true))
        assertTrue(data.fullAddress.contains("Kotputli"))
    }
}

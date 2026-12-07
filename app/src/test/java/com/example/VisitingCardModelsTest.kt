package com.example

import com.example.model.BusinessProfile
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.InvoiceLineItem
import com.example.util.SimpleQrGenerator
import com.example.util.VisitingCardData
import com.example.util.VisitingCardDesign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisitingCardModelsTest {

    @Test
    fun visitingCardHasTenDesignsAndVerticalMobileIsPortrait() {
        assertEquals(10, VisitingCardDesign.entries.size)
        assertTrue(VisitingCardDesign.VERTICAL_MOBILE.isPortrait)
        assertFalse(VisitingCardDesign.CLEAN_WHITE_BLUE.isPortrait)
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
        assertEquals("tel:+919772123800", data.qrTargetUri)
        assertTrue(data.fullAddress.contains("Kotputli"))
    }

    @Test
    fun qrGeneratorProducesValid25x25MatrixWithFinderPatterns() {
        val matrix = SimpleQrGenerator.encode("tel:+919772123800")
        assertEquals(25, matrix.size)
        assertEquals(25, matrix[0].size)
        // Top-left 7x7 finder corners and center dot
        assertTrue(matrix[0][0])
        assertTrue(matrix[0][6])
        assertTrue(matrix[6][0])
        assertTrue(matrix[3][3])
        // Top-right finder center
        assertTrue(matrix[3][21])
        // Bottom-left finder center
        assertTrue(matrix[21][3])
    }
}

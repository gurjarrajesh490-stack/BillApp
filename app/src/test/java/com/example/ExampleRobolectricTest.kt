package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.model.BillType
import com.example.model.BusinessProfile
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.InvoiceLineItem
import com.example.model.PaymentStatus
import com.example.model.SavedShippingAddress
import com.example.model.SavedVehicle
import com.example.model.TaxType
import com.example.model.UiState
import com.example.ui.screens.DashboardScreen
import com.example.ui.theme.KhataBillTheme
import com.example.util.BackupRestoreManager
import com.example.util.IndianGstCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `read string from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("KhataBill", appName)
    }

    @Test
    fun `dashboard renders summary cards and add invoice fab`() {
        val sampleProfile = BusinessProfile(
            companyName = "SHREE BALAJI TRANSPORT COMPANY",
            gstin = "08CEIPG4831F1ZM",
            state = "Rajasthan",
        )
        val sampleInvoices = listOf(
            Invoice(
                id = "inv1",
                invoiceNumber = "1534",
                invoiceDate = "01/10/2026",
                billType = BillType.SALE.name,
                paymentStatus = PaymentStatus.UNPAID.name,
                buyerName = "Rajeev Prakash Singh",
                grandTotal = 33722.0,
                totalTax = 1605.82,
            ),
        )
        val sampleInventory = listOf(
            InventoryItem(
                id = "item1",
                name = "20mm Grit",
                unit = "TON",
                currentStock = 5.0,
                minStockAlert = 10.0,
                saleRate = 730.0,
            ),
            InventoryItem(
                id = "item2",
                name = "10mm Grit",
                unit = "TON",
                currentStock = 40.0,
                minStockAlert = 10.0,
                saleRate = 680.0,
            ),
        )

        composeTestRule.setContent {
            KhataBillTheme {
                DashboardScreen(
                    profileState = UiState.Success(sampleProfile),
                    invoicesState = UiState.Success(sampleInvoices),
                    inventoryState = UiState.Success(sampleInventory),
                    onNewSaleBill = {},
                    onNewPurchaseBill = {},
                    onOpenBulkUpload = {},
                    onOpenInventory = {},
                    onOpenProfile = {},
                    onOpenInvoice = {},
                    onOpenAllBills = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("dashboard_scaffold").assertIsDisplayed()
        composeTestRule.onNodeWithTag("card_total_sales").assertIsDisplayed()
        composeTestRule.onNodeWithTag("card_inventory_count").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dashboard_screen")
            .performScrollToNode(hasTestTag("card_low_stock_alerts"))
        composeTestRule.onNodeWithTag("card_low_stock_alerts").assertIsDisplayed()
        composeTestRule.onNodeWithTag("fab_new_invoice").assertIsDisplayed()
        composeTestRule.onNodeWithText("Total Sales").assertIsDisplayed()
        composeTestRule.onNodeWithText("Inventory Count").assertIsDisplayed()
        composeTestRule.onNodeWithText("Low Stock Alerts").assertIsDisplayed()
    }

    @Test
    fun `exact decimal tonnage and GST tax split calculate accurately`() {
        val qty = IndianGstCalculator.parseDecimalNumber("43.995")
        assertEquals(43.995, qty, 0.0001)

        val item = InvoiceLineItem(
            description = "20MM Grit",
            hsnSac = "251710",
            quantity = qty,
            rate = 730.0,
            unit = "TON",
            gstRate = 5.0,
        )

        // Inter-state (Rajasthan -> Uttar Pradesh): IGST 5%
        val igstInvoice = IndianGstCalculator.normalizeInvoice(
            invoice = Invoice(
                invoiceNumber = "1534",
                buyerName = "Rajeev Prakash Singh",
                buyerState = "Uttar Pradesh",
                items = listOf(item),
            ),
            sellerState = "Rajasthan",
        )
        assertEquals(TaxType.IGST.name, igstInvoice.taxType)
        assertEquals(32116.35, igstInvoice.taxableValue, 0.01)
        assertEquals(1605.82, igstInvoice.igstAmount, 0.01)
        assertEquals(0.0, igstInvoice.cgstAmount, 0.01)
        assertEquals(0.0, igstInvoice.sgstAmount, 0.01)
        assertEquals(33722.0, igstInvoice.grandTotal, 0.01)

        // Intra-state (Rajasthan -> Rajasthan): CGST 2.5% + SGST 2.5%
        val cgstSgstInvoice = IndianGstCalculator.normalizeInvoice(
            invoice = Invoice(
                invoiceNumber = "1535",
                buyerName = "Kotputli Builders",
                buyerState = "Rajasthan",
                items = listOf(item),
            ),
            sellerState = "Rajasthan",
        )
        assertEquals(TaxType.CGST_SGST.name, cgstSgstInvoice.taxType)
        assertEquals(0.0, cgstSgstInvoice.igstAmount, 0.01)
        assertEquals(802.91, cgstSgstInvoice.cgstAmount, 0.01)
        assertEquals(802.91, cgstSgstInvoice.sgstAmount, 0.01)
    }

    @Test
    fun `duplicate invoice number detection and backup restore roundtrip work cleanly`() {
        val existing = listOf(
            Invoice(id = "inv1", invoiceNumber = "1534", buyerName = "Party A"),
        )
        assertTrue(IndianGstCalculator.isDuplicateInvoiceNumber("1534", existing))
        assertFalse(IndianGstCalculator.isDuplicateInvoiceNumber("1534", existing, excludeInvoiceId = "inv1"))
        assertFalse(IndianGstCalculator.isDuplicateInvoiceNumber("1535", existing))

        val profile = BusinessProfile(
            companyName = "SHREE BALAJI TRANSPORT COMPANY",
            state = "Rajasthan",
            nextInvoiceNumber = 1535L,
        )
        val invoice = IndianGstCalculator.normalizeInvoice(
            invoice = Invoice(
                invoiceNumber = "1534",
                buyerName = "Party A",
                buyerState = "Rajasthan",
                vehicleNumber = "RJ32GD0192",
                items = listOf(
                    InvoiceLineItem(
                        description = "MSAND",
                        hsnSac = "251710",
                        quantity = 18.45,
                        rate = 620.0,
                        unit = "TON",
                        gstRate = 5.0,
                    ),
                ),
            ),
            sellerState = "Rajasthan",
        )
        val json = BackupRestoreManager.buildBackupJson(
            profile = profile,
            parties = emptyList(),
            inventory = emptyList(),
            invoices = listOf(invoice),
            savedShippingAddresses = listOf(
                SavedShippingAddress(id = "s1", name = "Site A", address = "Kotputli", state = "Rajasthan"),
            ),
            savedVehicles = listOf(
                SavedVehicle(id = "v1", vehicleNumber = "RJ32GD0192", driverOrNote = "Dumper"),
            ),
        )
        val restored = BackupRestoreManager.parseBackupJson(json)
        assertEquals(1, restored.invoices.size)
        assertEquals(18.45, restored.invoices.first().items.first().quantity, 0.0001)
        assertEquals(1, restored.savedShippingAddresses.size)
        assertEquals(1, restored.savedVehicles.size)
        assertEquals(1535L, restored.latestInvoiceCounter)

        val referCode = com.example.util.AppReferHelper.buildReferralCode(
            companyName = "SHREE BALAJI TRANSPORT COMPANY",
            userId = "uid1234",
        )
        assertTrue(referCode.startsWith("KHATA-"))
        val inviteMsg = com.example.util.AppReferHelper.buildInviteMessage(
            companyName = "SHREE BALAJI TRANSPORT COMPANY",
            referralCode = referCode,
        )
        assertTrue(inviteMsg.contains(referCode))
        assertTrue(inviteMsg.contains("KhataBill"))
    }
}

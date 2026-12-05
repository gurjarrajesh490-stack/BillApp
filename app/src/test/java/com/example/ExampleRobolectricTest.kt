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

    @Test
    fun `permanent batch delete reverses stock and purges linked stock movements`() = kotlinx.coroutines.test.runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = com.example.data.LocalBillingStore(context)
        val uid = com.example.data.LocalBillingStore.OFFLINE_USER_ID

        val itemId = store.saveInventoryItem(
            uid,
            InventoryItem(name = "20MM Grit", hsnSac = "251710", unit = "TON", currentStock = 100.0, saleRate = 730.0, gstRate = 5.0),
        ).getOrThrow()

        val savedInv = store.saveInvoiceWithAutoStock(
            userId = uid,
            rawInvoice = Invoice(
                invoiceNumber = "2001",
                buyerName = "Test Party",
                buyerState = "Rajasthan",
                billType = BillType.SALE.name,
                items = listOf(
                    InvoiceLineItem(
                        inventoryItemId = itemId,
                        description = "20MM Grit",
                        hsnSac = "251710",
                        quantity = 12.5,
                        rate = 730.0,
                        unit = "TON",
                        gstRate = 5.0,
                    ),
                ),
            ),
            existingInventory = emptyList(),
            updateStock = true,
        ).getOrThrow()

        // After sale of 12.5 TON, stock should be 87.5 TON and movement should exist
        assertEquals(87.5, store.observeInventory(uid).let {
            (it as kotlinx.coroutines.flow.StateFlow<List<InventoryItem>>).value.first { inv -> inv.id == itemId }.currentStock
        }, 0.001)

        // Permanently delete in batch
        val deletedCount = store.deleteInvoicesWithStockReversal(
            userId = uid,
            invoices = listOf(savedInv),
            existingInventory = emptyList(),
        ).getOrThrow()
        assertEquals(1, deletedCount)

        val remainingInvoices = (store.observeInvoices(uid) as kotlinx.coroutines.flow.StateFlow<List<Invoice>>).value
        val remainingMovements = (store.observeStockMovements(uid) as kotlinx.coroutines.flow.StateFlow<List<com.example.model.StockMovement>>).value
        val restoredStock = (store.observeInventory(uid) as kotlinx.coroutines.flow.StateFlow<List<InventoryItem>>).value
            .first { it.id == itemId }.currentStock

        assertTrue(remainingInvoices.none { it.id == savedInv.id })
        assertTrue(remainingMovements.none { it.referenceInvoiceId == savedInv.id })
        assertEquals(100.0, restoredStock, 0.001)
    }

    @Test
    fun `signed in dashboard shows gmail profile avatar`() {
        composeTestRule.setContent {
            KhataBillTheme {
                DashboardScreen(
                    profileState = UiState.Success(BusinessProfile(companyName = "KhataBill Firm", state = "Rajasthan")),
                    invoicesState = UiState.Success(emptyList()),
                    inventoryState = UiState.Success(emptyList()),
                    onNewSaleBill = {},
                    onNewPurchaseBill = {},
                    onOpenBulkUpload = {},
                    onOpenInventory = {},
                    onOpenProfile = {},
                    onOpenInvoice = {},
                    onOpenAllBills = {},
                    isCloudSignedIn = true,
                    userEmail = "user@gmail.com",
                    userDisplayName = "Rajesh",
                    userPhotoUrl = "https://lh3.googleusercontent.com/example-photo",
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dashboard_google_avatar", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `23-column CSV export and restore roundtrip matches user spreadsheet schema`() {
        val sampleCsv = """
            ${'\uFEFF'}Invoice No,Date,Type,Party Name,GSTIN,Mobile,Billing Address,Shipping Address,Place of Supply,Vehicle Number,Item Description,HSN,Qty,Unit,Rate,Taxable Amount,GST %,CGST,SGST,IGST,TCS,Round Off,Total Amount
            1451,2026-09-01,Sale,YASH BUILDERS,09APUPT4690N1ZK,9958820196,"A-PAL VIHAR, LONI, GHAZIABAD, UTTAR PRADESH - 201102","Technocraft Ventures Limited, Kotputli, Rajasthan",Uttar Pradesh (09),RJ32GD0192,20mm,251710.0,44.64,TON,680.0,30355.2,5.0,0.0,0.0,1517.76,0.0,0.04,31873.0
        """.trimIndent()

        // Restore directly from CSV via BackupRestoreManager (must NOT reject with "expected a JSON object")
        val bundle = BackupRestoreManager.parseBackupJson(sampleCsv, defaultSellerState = "Rajasthan")
        assertEquals(1, bundle.invoices.size)
        val inv = bundle.invoices.first()
        assertEquals("1451", inv.invoiceNumber)
        assertEquals("01/09/2026", inv.invoiceDate)
        assertEquals("YASH BUILDERS", inv.buyerName)
        assertEquals("09APUPT4690N1ZK", inv.buyerGstin)
        assertEquals("RJ32GD0192", inv.vehicleNumber)
        assertEquals("251710", inv.items.first().hsnSac)
        assertEquals(44.64, inv.items.first().quantity, 0.0001)
        assertEquals(5.0, inv.items.first().gstRate, 0.001)
        assertEquals(30355.2, inv.taxableValue, 0.01)
        assertEquals(1517.76, inv.igstAmount, 0.01)
        assertEquals(31873.0, inv.grandTotal, 0.01)
        assertEquals(1, bundle.parties.size)
        assertEquals(1, bundle.savedVehicles.size)

        // Export back to exact 23-column CSV
        val profile = BusinessProfile(companyName = "SHREE BALAJI TRANSPORT", state = "Rajasthan", gstin = "08CEIPG4831F1ZM")
        val exportedCsv = com.example.util.InvoiceCsvExporter.buildBillsCsv(listOf(inv), profile)
        val lines = exportedCsv.trim().lines()
        assertEquals(2, lines.size)
        assertEquals(com.example.util.InvoiceCsvExporter.CSV_HEADER, lines[0])
        assertTrue(lines[1].startsWith("1451,2026-09-01,Sale,YASH BUILDERS,09APUPT4690N1ZK,9958820196,"))
        assertTrue(lines[1].contains("Uttar Pradesh (09)"))
        assertTrue(lines[1].contains("RJ32GD0192"))
        assertTrue(lines[1].contains(",20mm,251710,44.64,TON,680.0,30355.2,5.0,0.0,0.0,1517.76,0.0,0.04,31873.0"))

        // Also test BOM-prefixed KhataBill JSON backup parses cleanly
        val json = "\uFEFF" + BackupRestoreManager.buildBackupJson(
            profile = profile,
            parties = bundle.parties,
            inventory = emptyList(),
            invoices = listOf(inv),
        )
        val jsonRestored = BackupRestoreManager.parseBackupJson(json)
        assertEquals(1, jsonRestored.invoices.size)
        assertEquals("1451", jsonRestored.invoices.first().invoiceNumber)
    }

    @Test
    fun `editing invoice does not create REVERSAL stock movements and deleteStockMovements works`() = kotlinx.coroutines.test.runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = com.example.data.LocalBillingStore(context)
        val uid = com.example.data.LocalBillingStore.OFFLINE_USER_ID

        val itemId = store.saveInventoryItem(
            uid,
            InventoryItem(name = "10MM Grit", hsnSac = "251710", unit = "TON", currentStock = 200.0, saleRate = 700.0, gstRate = 5.0),
        ).getOrThrow()

        val created = store.saveInvoiceWithAutoStock(
            userId = uid,
            rawInvoice = Invoice(
                invoiceNumber = "2050",
                buyerName = "Edit Test Party",
                buyerState = "Rajasthan",
                billType = BillType.SALE.name,
                items = listOf(
                    InvoiceLineItem(inventoryItemId = itemId, description = "10MM Grit", quantity = 20.0, rate = 700.0, unit = "TON", gstRate = 5.0),
                ),
            ),
            existingInventory = emptyList(),
            updateStock = true,
        ).getOrThrow()

        // Edit the same invoice to change qty from 20 to 30
        store.saveInvoiceWithAutoStock(
            userId = uid,
            rawInvoice = created.copy(
                items = listOf(
                    InvoiceLineItem(inventoryItemId = itemId, description = "10MM Grit", quantity = 30.0, rate = 700.0, unit = "TON", gstRate = 5.0),
                ),
            ),
            existingInventory = emptyList(),
            updateStock = true,
        ).getOrThrow()

        val movements = (store.observeStockMovements(uid) as kotlinx.coroutines.flow.StateFlow<List<com.example.model.StockMovement>>).value
        assertTrue(movements.none { it.movementType.equals("REVERSAL", ignoreCase = true) })
        val stockAfterEdit = (store.observeInventory(uid) as kotlinx.coroutines.flow.StateFlow<List<InventoryItem>>).value
            .first { it.id == itemId }.currentStock
        assertEquals(170.0, stockAfterEdit, 0.001)

        // Delete remaining movements via deleteStockMovements
        val deletedMovs = store.deleteStockMovements(uid, movements.map { it.id }).getOrThrow()
        assertEquals(movements.size, deletedMovs)
        val afterClear = (store.observeStockMovements(uid) as kotlinx.coroutines.flow.StateFlow<List<com.example.model.StockMovement>>).value
        assertTrue(afterClear.isEmpty())
    }

    @Test
    fun `dynamic jurisdiction footer adapts to profile jurisdiction, city, state and survives backup`() {
        assertEquals(
            "All Subject to Kotputli Jurisdiction, E & O. E.",
            IndianGstCalculator.formatJurisdictionFooter(
                BusinessProfile(city = "Jaipur", state = "Rajasthan", jurisdiction = "Kotputli"),
            ),
        )
        assertEquals(
            "Subject to Mumbai Courts Only",
            IndianGstCalculator.formatJurisdictionFooter(
                BusinessProfile(jurisdiction = "Subject to Mumbai Courts Only"),
            ),
        )
        assertEquals(
            "All Subject to Jaipur Jurisdiction, E & O. E.",
            IndianGstCalculator.formatJurisdictionFooter(
                BusinessProfile(city = "Jaipur, Rajasthan - 302001", state = "Rajasthan"),
            ),
        )
        assertEquals(
            "All Subject to Delhi Jurisdiction, E & O. E.",
            IndianGstCalculator.formatJurisdictionFooter(
                BusinessProfile(city = "", state = "Delhi"),
            ),
        )
        assertEquals(
            "All Subject to Local Jurisdiction, E & O. E.",
            IndianGstCalculator.formatJurisdictionFooter(
                BusinessProfile(city = "", state = ""),
            ),
        )

        val savedProfile = BusinessProfile(
            companyName = "Jaipur Stone Co",
            city = "Jaipur",
            state = "Rajasthan",
            jurisdiction = "Jaipur",
        )
        val json = BackupRestoreManager.buildBackupJson(
            profile = savedProfile,
            parties = emptyList(),
            inventory = emptyList(),
            invoices = emptyList(),
        )
        val restored = BackupRestoreManager.parseBackupJson(json)
        assertEquals("Jaipur", restored.businessProfile?.jurisdiction)
    }
}

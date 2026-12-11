package com.example

import com.example.model.BillType
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.ExpensePaymentMode
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.InvoiceLineItem
import com.example.model.LedgerDirection
import com.example.model.Party
import com.example.model.PartyLedgerPayment
import com.example.model.PartyType
import com.example.model.PaymentStatus
import com.example.model.ReportDateFilter
import com.example.util.MonthlyReportCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class MonthlyReportCalculatorTest {

    @Test
    fun calculatesExactProfitAndLossStatementForSelectedMonth() {
        val inventory = listOf(
            InventoryItem(
                id = "inv1",
                name = "20mm Grit",
                unit = "TON",
                currentStock = 5.0,
                minStockAlert = 10.0,
                saleRate = 700.0,
                purchaseRate = 500.0,
            ),
            InventoryItem(
                id = "inv2",
                name = "Crusher Dust",
                unit = "TON",
                currentStock = 40.0,
                minStockAlert = 10.0,
                saleRate = 400.0,
                purchaseRate = 250.0,
            ),
        )

        val saleInvoice1 = Invoice(
            id = "bill1",
            invoiceNumber = "INV-101",
            invoiceDate = "10-Nov-2026",
            billType = BillType.SALE.name,
            buyerName = "Shree Ram Traders",
            paymentStatus = PaymentStatus.PAID.name,
            paymentMode = "UPI",
            taxableValue = 7000.0,
            totalTax = 350.0,
            grandTotal = 7350.0,
            items = listOf(
                InvoiceLineItem(
                    inventoryItemId = "inv1",
                    description = "20mm Grit",
                    unit = "TON",
                    quantity = 10.0,
                    rate = 700.0,
                    taxableAmount = 7000.0,
                ),
            ),
        )

        val saleInvoice2 = Invoice(
            id = "bill2",
            invoiceNumber = "INV-102",
            invoiceDate = "18-Nov-2026",
            billType = BillType.SALE.name,
            buyerName = "Balaji Builders",
            paymentStatus = PaymentStatus.PAID.name,
            paymentMode = "Cash",
            taxableValue = 4000.0,
            totalTax = 200.0,
            grandTotal = 4200.0,
            items = listOf(
                InvoiceLineItem(
                    inventoryItemId = "inv2",
                    description = "Crusher Dust",
                    unit = "TON",
                    quantity = 10.0,
                    rate = 400.0,
                    taxableAmount = 4000.0,
                ),
            ),
        )

        // Invoice in another month should be excluded
        val otherMonthInvoice = saleInvoice1.copy(
            id = "bill3",
            invoiceNumber = "INV-099",
            invoiceDate = "12-Oct-2026",
        )

        val expenses = listOf(
            Expense(
                id = "exp1",
                title = "Yard Rent",
                category = ExpenseCategory.RENT.name,
                amount = 1500.0,
                paymentMode = ExpensePaymentMode.BANK.name,
                date = "05-Nov-2026",
            ),
            Expense(
                id = "exp2",
                title = "Electricity Bill",
                category = ExpenseCategory.ELECTRICITY.name,
                amount = 500.0,
                paymentMode = ExpensePaymentMode.UPI.name,
                date = "20-Nov-2026",
            ),
            Expense(
                id = "exp_oct",
                title = "Old Oct Rent",
                category = ExpenseCategory.RENT.name,
                amount = 1500.0,
                paymentMode = ExpensePaymentMode.CASH.name,
                date = "05-Oct-2026",
            ),
        )

        val report = MonthlyReportCalculator.calculateMonthlyReport(
            invoices = listOf(saleInvoice1, saleInvoice2, otherMonthInvoice),
            inventory = inventory,
            expenses = expenses,
            filter = ReportDateFilter.CUSTOM_MONTH,
            customYear = 2026,
            customMonth1Based = 11,
        )

        // Revenue = 7000 + 4000 = 11000
        assertEquals(11000.0, report.totalRevenue, 0.01)
        // COGS = (10 * 500) + (10 * 250) = 7500
        assertEquals(7500.0, report.cogs, 0.01)
        // Gross Profit = 11000 - 7500 = 3500
        assertEquals(3500.0, report.grossProfit, 0.01)
        // Operating Expenses = 1500 + 500 = 2000
        assertEquals(2000.0, report.totalOperatingExpenses, 0.01)
        // Net Profit = 3500 - 2000 = 1500
        assertEquals(1500.0, report.netProfit, 0.01)
        assertEquals(2, report.saleInvoiceCount)
        assertEquals(7350.0, report.paymentModeBreakdown.upiAmount, 0.01)
        assertEquals(4200.0, report.paymentModeBreakdown.cashAmount, 0.01)
        assertEquals(1, report.lowStockAlerts.size)
        assertEquals("20mm Grit", report.lowStockAlerts.first().name)
        assertFalse(report.grossMarginPercent.isNaN())
        assertFalse(report.netMarginPercent.isNaN())
    }

    @Test
    fun handlesMissingPurchaseCostWithoutNaNAndCalculatesNetLoss() {
        val inventoryWithoutCost = listOf(
            InventoryItem(
                id = "inv_zero",
                name = "Loose Sand",
                unit = "TON",
                currentStock = 25.0,
                minStockAlert = 5.0,
                saleRate = 300.0,
                purchaseRate = 0.0,
            ),
        )
        val sale = Invoice(
            id = "s1",
            invoiceNumber = "INV-201",
            invoiceDate = "10-Dec-2026",
            billType = BillType.SALE.name,
            buyerName = "Walk-in",
            paymentStatus = PaymentStatus.UNPAID.name,
            paymentMode = "Credit",
            taxableValue = 600.0,
            totalTax = 30.0,
            grandTotal = 630.0,
            items = listOf(
                InvoiceLineItem(
                    inventoryItemId = "inv_zero",
                    description = "Loose Sand",
                    unit = "TON",
                    quantity = 2.0,
                    rate = 300.0,
                    taxableAmount = 600.0,
                ),
            ),
        )
        val heavyExpense = Expense(
            id = "e1",
            title = "Truck Maintenance",
            category = ExpenseCategory.MAINTENANCE.name,
            amount = 2000.0,
            paymentMode = ExpensePaymentMode.CASH.name,
            date = "10-Dec-2026",
        )

        val report = MonthlyReportCalculator.calculateMonthlyReport(
            invoices = listOf(sale),
            inventory = inventoryWithoutCost,
            expenses = listOf(heavyExpense),
            filter = ReportDateFilter.CUSTOM_MONTH,
            customYear = 2026,
            customMonth1Based = 12,
        )

        assertEquals(600.0, report.totalRevenue, 0.01)
        assertEquals(0.0, report.cogs, 0.01)
        assertEquals(600.0, report.grossProfit, 0.01)
        assertEquals(2000.0, report.totalOperatingExpenses, 0.01)
        assertEquals(-1400.0, report.netProfit, 0.01)
        assertEquals(1, report.itemsMissingCostCount)
        assertTrue(report.productProfitBreakdown.first().missingPurchaseCost)
        assertEquals(630.0, report.paymentModeBreakdown.creditPendingAmount, 0.01)
        assertFalse(report.netMarginPercent.isNaN())
    }

    @Test
    fun computesCustomerAndSupplierKhataUdhaarWithPartialPayments() {
        val parties = listOf(
            Party(id = "p1", name = "Sharma Construction", partyType = PartyType.BUYER.name, mobile = "9876543210"),
            Party(id = "p2", name = "Kothari Quarry", partyType = PartyType.SUPPLIER.name, mobile = "9988776655"),
        )
        val invoices = listOf(
            Invoice(
                id = "b1",
                invoiceNumber = "INV-1",
                invoiceDate = "01-Dec-2026",
                billType = BillType.SALE.name,
                buyerName = "Sharma Construction",
                paymentStatus = PaymentStatus.UNPAID.name,
                grandTotal = 10000.0,
            ),
            Invoice(
                id = "b2",
                invoiceNumber = "PUR-1",
                invoiceDate = "02-Dec-2026",
                billType = BillType.PURCHASE.name,
                buyerName = "Kothari Quarry",
                paymentStatus = PaymentStatus.UNPAID.name,
                grandTotal = 6000.0,
            ),
        )
        val payments = listOf(
            PartyLedgerPayment(
                id = "pay1",
                partyId = "p1",
                partyName = "Sharma Construction",
                direction = LedgerDirection.RECEIVED.name,
                amount = 4000.0,
                paymentMode = "UPI",
                date = "05-Dec-2026",
                referenceInvoiceId = "b1",
                referenceInvoiceNo = "INV-1",
            ),
            PartyLedgerPayment(
                id = "pay2",
                partyId = "p2",
                partyName = "Kothari Quarry",
                direction = LedgerDirection.PAID_OUT.name,
                amount = 2500.0,
                paymentMode = "BANK",
                date = "06-Dec-2026",
                referenceInvoiceId = "b2",
                referenceInvoiceNo = "PUR-1",
            ),
        )

        val ledgers = MonthlyReportCalculator.computePartyLedgers(parties, invoices, payments)
        val buyerLedger = ledgers.first { it.partyName == "Sharma Construction" }
        val supplierLedger = ledgers.first { it.partyName == "Kothari Quarry" }

        assertEquals(6000.0, buyerLedger.pendingReceivable, 0.01)
        assertEquals(0.0, buyerLedger.pendingPayable, 0.01)
        assertEquals(4000.0, buyerLedger.totalReceivedFromCustomer, 0.01)

        assertEquals(3500.0, supplierLedger.pendingPayable, 0.01)
        assertEquals(0.0, supplierLedger.pendingReceivable, 0.01)
        assertEquals(2500.0, supplierLedger.totalPaidToSupplier, 0.01)
    }

    @Test
    fun zeroInvoicesProducesSafeZeroMetricsWithNoNaN() {
        val cal = Calendar.getInstance()
        val report = MonthlyReportCalculator.calculateMonthlyReport(
            invoices = emptyList(),
            inventory = emptyList(),
            expenses = emptyList(),
            filter = ReportDateFilter.TODAY,
            nowMillis = cal.timeInMillis,
        )
        assertEquals(0.0, report.totalRevenue, 0.01)
        assertEquals(0.0, report.cogs, 0.01)
        assertEquals(0.0, report.grossProfit, 0.01)
        assertEquals(0.0, report.netProfit, 0.01)
        assertEquals(0.0, report.grossMarginPercent, 0.01)
        assertEquals(0.0, report.netMarginPercent, 0.01)
        assertFalse(report.grossMarginPercent.isNaN())
        assertFalse(report.netMarginPercent.isNaN())
    }

    @Test
    fun calculatesGstOutputItcAndGeneratesValidCaSummaryAndTallyXml() {
        val profile = com.example.model.BusinessProfile(
            companyName = "Shree Balaji & Sons",
            gstin = "08CEIPG4831F1ZM",
            mobile = "9772123800",
        )
        val saleInvoice = Invoice(
            id = "s_gst",
            invoiceNumber = "INV-301",
            invoiceDate = "14-Nov-2026",
            billType = BillType.SALE.name,
            buyerName = "A & B Infrastructure",
            paymentStatus = PaymentStatus.PAID.name,
            paymentMode = "UPI",
            taxableValue = 10000.0,
            cgstAmount = 900.0,
            sgstAmount = 900.0,
            igstAmount = 0.0,
            totalTax = 1800.0,
            grandTotal = 11800.0,
            items = listOf(
                InvoiceLineItem(
                    inventoryItemId = "inv1",
                    description = "20mm Grit",
                    unit = "TON",
                    quantity = 10.0,
                    rate = 1000.0,
                    taxableAmount = 10000.0,
                ),
            ),
        )
        val purchaseInvoice = Invoice(
            id = "p_gst",
            invoiceNumber = "PUR-88",
            invoiceDate = "15-Nov-2026",
            billType = BillType.PURCHASE.name,
            buyerName = "Quarry Stone Corp",
            paymentStatus = PaymentStatus.PAID.name,
            paymentMode = "Bank",
            taxableValue = 4000.0,
            cgstAmount = 0.0,
            sgstAmount = 0.0,
            igstAmount = 720.0,
            totalTax = 720.0,
            grandTotal = 4720.0,
        )
        val expense = Expense(
            id = "exp_ca",
            title = "Diesel & Toll",
            category = ExpenseCategory.TRANSPORT.name,
            amount = 1180.0,
            gstInput = 180.0,
            receiptRef = "FUEL-991",
            paymentMode = ExpensePaymentMode.CASH.name,
            date = "16-Nov-2026",
        )

        val inventory = listOf(
            InventoryItem(
                id = "inv1",
                name = "20mm Grit",
                unit = "TON",
                currentStock = 25.0,
                saleRate = 1000.0,
                purchaseRate = 600.0,
            ),
        )
        val report = MonthlyReportCalculator.calculateMonthlyReport(
            invoices = listOf(saleInvoice, purchaseInvoice),
            inventory = inventory,
            expenses = listOf(expense),
            filter = ReportDateFilter.CUSTOM_MONTH,
            customYear = 2026,
            customMonth1Based = 11,
        )

        assertEquals(900.0, report.outputCgst, 0.01)
        assertEquals(900.0, report.outputSgst, 0.01)
        assertEquals(0.0, report.outputIgst, 0.01)
        assertEquals(1800.0, report.totalGstCollected, 0.01)
        assertEquals(720.0, report.purchaseInputTaxCreditGst, 0.01)
        assertEquals(180.0, report.expenseInputTaxCreditGst, 0.01)
        assertEquals(900.0, report.inputTaxCreditGst, 0.01)
        assertEquals(900.0, report.netGstPayable, 0.01)
        assertEquals(2, report.periodInvoices.size)

        val summaryText = com.example.util.CaShareExporter.buildCaSummaryText(report, profile)
        assertTrue(summaryText.contains("Shree Balaji & Sons"))
        assertTrue(summaryText.contains("08CEIPG4831F1ZM"))
        assertTrue(summaryText.contains("Output GST"))
        assertTrue(summaryText.contains("Purchase ITC"))
        assertTrue(summaryText.contains("Expense GST Input"))
        assertTrue(summaryText.contains("Net GST Payable"))
        assertFalse(summaryText.contains("NaN"))

        // 4-Section CA Excel/CSV Pack
        val ledgers = MonthlyReportCalculator.computePartyLedgers(
            parties = listOf(Party(id = "p1", name = "A & B Infrastructure")),
            invoices = listOf(saleInvoice, purchaseInvoice),
            partyPayments = emptyList(),
        )
        val caPackCsv = com.example.util.CaShareExporter.buildCaExcelCsvPack(
            report = report,
            profile = profile,
            inventory = inventory,
            partyLedgers = ledgers,
        )
        assertTrue(caPackCsv.contains("1. GSTR-1 SALES REGISTER"))
        assertTrue(caPackCsv.contains("2. PURCHASE & ITC EXPENSE REGISTER"))
        assertTrue(caPackCsv.contains("FUEL-991"))
        assertTrue(caPackCsv.contains("3. PROFIT & LOSS (P&L) STATEMENT & CLOSING STOCK VALUATION"))
        assertTrue(caPackCsv.contains("TOTAL CLOSING STOCK"))
        assertTrue(caPackCsv.contains("4. CASH / UPI / BANK COLLECTIONS & PARTY KHATA SUMMARY"))
        assertFalse(caPackCsv.contains("NaN"))

        // Pre-Export Readiness Checklist
        val checklist = com.example.util.CaShareExporter.evaluateReadinessChecklist(report, profile, inventory)
        assertEquals(5, checklist.size)
        assertTrue(checklist.all { it.passed })

        // Deduplicated Tally XML Masters + Vouchers + Expense GST Input split
        val tallyXml = com.example.util.CaShareExporter.buildTallyXml(report, profile)
        assertTrue(tallyXml.contains("<TALLYREQUEST>Import Data</TALLYREQUEST>"))
        assertTrue(tallyXml.contains("Shree Balaji &amp; Sons"))
        assertTrue(tallyXml.contains("""<LEDGER NAME="A &amp; B Infrastructure" ACTION="Create">"""))
        assertTrue(tallyXml.contains("<PARENT>Sundry Debtors</PARENT>"))
        assertTrue(tallyXml.contains("""<LEDGER NAME="Quarry Stone Corp" ACTION="Create">"""))
        assertTrue(tallyXml.contains("<PARENT>Sundry Creditors</PARENT>"))
        assertTrue(tallyXml.contains("""<LEDGER NAME="Input GST (Expenses)" ACTION="Create">"""))
        assertTrue(tallyXml.contains("VCHTYPE=\"Sales\""))
        assertTrue(tallyXml.contains("VCHTYPE=\"Purchase\""))
        assertTrue(tallyXml.contains("VCHTYPE=\"Payment\""))
        assertTrue(tallyXml.contains("Output CGST"))
        assertTrue(tallyXml.contains("Output SGST"))
        assertTrue(tallyXml.contains("Input IGST"))
        assertTrue(tallyXml.contains("Ref: FUEL-991"))
    }

    @Test
    fun membershipAccessGateBlocksExpiredAccountsWithoutAlteringPlans() {
        val now = 1_800_000_000_000L
        val config = com.example.model.SubscriptionPlanConfig(freeTrialDays = 3)
        val freeEntitlement = com.example.billing.SubscriptionEntitlement()
        val paidEntitlement = com.example.billing.SubscriptionEntitlement(
            tier = com.example.billing.UserTier.USERS_2,
            isActive = true,
            productId = "user_2_monthly",
            source = com.example.billing.EntitlementSource.GOOGLE_PLAY,
        )

        // Before profile loads -> Checking (blocks historical reads)
        val checking = com.example.util.MembershipAccessGate.evaluate(
            profileLoaded = false,
            profile = null,
            entitlement = freeEntitlement,
            config = config,
            teamMemberCount = 0,
            isAppAdmin = false,
            nowMillis = now,
        )
        assertTrue(checking is com.example.util.MembershipAccessState.Checking)

        // Expired trial with no active paid plan -> Expired
        val expiredProfile = com.example.model.BusinessProfile(
            companyName = "Old Firm",
            subscriptionStatus = com.example.model.SubscriptionStatus.EXPIRED.name,
            trialStartMillis = now - (10L * 86_400_000L),
            trialEndMillis = now - (7L * 86_400_000L),
            subscriptionExpiresMillis = 0L,
        )
        val expired = com.example.util.MembershipAccessGate.evaluate(
            profileLoaded = true,
            profile = expiredProfile,
            entitlement = freeEntitlement,
            config = config,
            teamMemberCount = 0,
            isAppAdmin = false,
            nowMillis = now,
        )
        assertTrue(expired is com.example.util.MembershipAccessState.Expired)

        // Same expired profile once user renews via existing Play Billing -> Active
        val renewed = com.example.util.MembershipAccessGate.evaluate(
            profileLoaded = true,
            profile = expiredProfile,
            entitlement = paidEntitlement,
            config = config,
            teamMemberCount = 0,
            isAppAdmin = false,
            nowMillis = now,
        )
        assertTrue(renewed is com.example.util.MembershipAccessState.Active)

        // Active trial -> Active
        val trialProfile = com.example.model.BusinessProfile(
            companyName = "New Firm",
            subscriptionStatus = com.example.model.SubscriptionStatus.TRIAL.name,
            trialStartMillis = now - 86_400_000L,
            trialEndMillis = now + (2L * 86_400_000L),
        )
        val trialActive = com.example.util.MembershipAccessGate.evaluate(
            profileLoaded = true,
            profile = trialProfile,
            entitlement = freeEntitlement,
            config = config,
            teamMemberCount = 0,
            isAppAdmin = false,
            nowMillis = now,
        )
        assertTrue(trialActive is com.example.util.MembershipAccessState.Active)
        assertTrue((trialActive as com.example.util.MembershipAccessState.Active).isTrial)
    }
}

package com.example.util

import com.example.model.BillType
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.LedgerDirection
import com.example.model.MonthlyReportSnapshot
import com.example.model.Party
import com.example.model.PartyLedgerPayment
import com.example.model.PartyLedgerSummary
import com.example.model.PartyLedgerTransaction
import com.example.model.PartyType
import com.example.model.PaymentModeBreakdown
import com.example.model.PaymentStatus
import com.example.model.ProductProfitRow
import com.example.model.ReportDateFilter
import java.util.Calendar
import java.util.Locale

/**
 * Pure, deterministic, NaN-safe analytics engine for:
 * - Monthly Sales & Management Reports (Today, This Week, This Month, Custom Month/Year)
 * - Automated Profit & Loss (P&L) Statement:
 *     Total Revenue (Net Sales) = sum of taxable/net sales in period
 *     COGS = sum of (quantity sold * purchasePrice) (defaults to 0 when purchasePrice missing)
 *     Gross Profit = Total Revenue - COGS
 *     Total Operating Expenses = sum of logged expenses in period
 *     Net Profit / Loss = Gross Profit - Total Operating Expenses
 * - Product-Wise Profit Margin breakdown & Top-Selling Products
 * - Customer/Supplier Khata (Udhaar & Partial/Full Payment Ledger)
 */
object MonthlyReportCalculator {

    private fun safeNumber(value: Double): Double =
        if (value.isFinite() && !value.isNaN()) value else 0.0

    private fun safeNonNegative(value: Double): Double =
        safeNumber(value).coerceAtLeast(0.0)

    private fun normalizeName(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ").lowercase(Locale.US)

    /**
     * Resolves inclusive [startMillis, endMillis] range and human-readable label for a report filter.
     */
    fun resolveDateRange(
        filter: ReportDateFilter,
        customYear: Int,
        customMonth1Based: Int,
        nowMillis: Long = System.currentTimeMillis(),
    ): Triple<Long, Long, String> {
        val start = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val end = Calendar.getInstance().apply { timeInMillis = nowMillis }

        fun Calendar.setStartOfDay() {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }

        fun Calendar.setEndOfDay() {
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }

        return when (filter) {
            ReportDateFilter.TODAY -> {
                start.setStartOfDay()
                end.setEndOfDay()
                Triple(start.timeInMillis, end.timeInMillis, "Today (${IndianGstCalculator.formatDateMillis(nowMillis)})")
            }

            ReportDateFilter.THIS_WEEK -> {
                start.firstDayOfWeek = Calendar.MONDAY
                start.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY)
                if (start.timeInMillis > nowMillis) {
                    start.add(Calendar.DAY_OF_YEAR, -7)
                }
                start.setStartOfDay()
                end.setEndOfDay()
                val label = "This Week (${IndianGstCalculator.formatDateMillis(start.timeInMillis)} – ${IndianGstCalculator.formatDateMillis(end.timeInMillis)})"
                Triple(start.timeInMillis, end.timeInMillis, label)
            }

            ReportDateFilter.THIS_MONTH -> {
                val y = start.get(Calendar.YEAR)
                val m = start.get(Calendar.MONTH) + 1
                start.set(Calendar.DAY_OF_MONTH, 1)
                start.setStartOfDay()
                end.set(Calendar.DAY_OF_MONTH, end.getActualMaximum(Calendar.DAY_OF_MONTH))
                end.setEndOfDay()
                Triple(start.timeInMillis, end.timeInMillis, IndianGstCalculator.formatYearMonthLabel(y, m))
            }

            ReportDateFilter.CUSTOM_MONTH -> {
                val safeMonth = customMonth1Based.coerceIn(1, 12)
                val safeYear = customYear.coerceIn(2000, 2100)
                start.set(safeYear, safeMonth - 1, 1)
                start.setStartOfDay()
                end.set(safeYear, safeMonth - 1, 1)
                end.set(Calendar.DAY_OF_MONTH, end.getActualMaximum(Calendar.DAY_OF_MONTH))
                end.setEndOfDay()
                Triple(start.timeInMillis, end.timeInMillis, IndianGstCalculator.formatYearMonthLabel(safeYear, safeMonth))
            }
        }
    }

    fun calculateMonthlyReport(
        invoices: List<Invoice>,
        inventory: List<InventoryItem>,
        expenses: List<Expense>,
        partyPayments: List<PartyLedgerPayment> = emptyList(),
        filter: ReportDateFilter = ReportDateFilter.THIS_MONTH,
        customYear: Int = Calendar.getInstance().get(Calendar.YEAR),
        customMonth1Based: Int = Calendar.getInstance().get(Calendar.MONTH) + 1,
        nowMillis: Long = System.currentTimeMillis(),
    ): MonthlyReportSnapshot {
        val (startMillis, endMillis, periodLabel) = resolveDateRange(
            filter = filter,
            customYear = customYear,
            customMonth1Based = customMonth1Based,
            nowMillis = nowMillis,
        )

        val periodInvoices = invoices.filter { inv ->
            val millis = IndianGstCalculator.parseInvoiceDateMillis(inv.invoiceDate)
                ?: inv.createdAt?.toDate()?.time
                ?: return@filter false
            millis in startMillis..endMillis
        }

        val saleInvoices = periodInvoices.filter { BillType.fromRaw(it.billType) == BillType.SALE }
        val purchaseInvoices = periodInvoices.filter { BillType.fromRaw(it.billType) == BillType.PURCHASE }

        val periodExpenses = expenses.filter { exp ->
            val millis = IndianGstCalculator.parseInvoiceDateMillis(exp.date)
                ?: exp.createdAt?.toDate()?.time
                ?: return@filter false
            millis in startMillis..endMillis
        }

        val periodReceivedPayments = partyPayments.filter { pay ->
            LedgerDirection.fromRaw(pay.direction) == LedgerDirection.RECEIVED && run {
                val millis = IndianGstCalculator.parseInvoiceDateMillis(pay.date)
                    ?: pay.createdAt?.toDate()?.time
                    ?: return@run false
                millis in startMillis..endMillis
            }
        }

        // Index inventory items by ID and normalized name for fast cost lookup
        val inventoryById = inventory.filter { it.id.isNotBlank() }.associateBy { it.id }
        val inventoryByName = inventory.associateBy { normalizeName(it.name) }

        // Fallback cost lookup from historical purchase bills if item purchaseRate is still 0
        val purchaseRateFromBills = mutableMapOf<String, Double>()
        for (pInv in invoices.filter { BillType.fromRaw(it.billType) == BillType.PURCHASE }) {
            for (line in pInv.items) {
                val key = normalizeName(line.description)
                val r = safeNonNegative(line.rate)
                if (key.isNotEmpty() && r > 0.0 && !purchaseRateFromBills.containsKey(key)) {
                    purchaseRateFromBills[key] = r
                }
            }
        }

        var grossSalesWithTax = 0.0
        var totalRevenue = 0.0
        var totalGstCollected = 0.0
        var totalCogs = 0.0

        var cashAmount = 0.0
        var upiAmount = 0.0
        var cardAmount = 0.0
        var bankOtherAmount = 0.0
        var creditPendingAmount = 0.0

        class ProductAccumulator(
            var displayName: String,
            var unit: String,
            var unitCost: Double,
            var missingCost: Boolean,
            var unitsSold: Double = 0.0,
            var revenue: Double = 0.0,
            var cogs: Double = 0.0,
        )

        val productMap = LinkedHashMap<String, ProductAccumulator>()

        for (inv in saleInvoices) {
            val invGrand = safeNonNegative(inv.grandTotal)
            val invTax = safeNonNegative(inv.totalTax)
            val invTaxable = safeNonNegative(inv.taxableValue).let { raw ->
                if (raw > 0.0) raw else (invGrand - invTax).coerceAtLeast(0.0)
            }

            grossSalesWithTax += invGrand
            totalRevenue += invTaxable
            totalGstCollected += invTax

            // Payment mode classification for Sales
            val status = PaymentStatus.fromRaw(inv.paymentStatus)
            val modeUpper = inv.paymentMode.trim().uppercase(Locale.US)
            if (status == PaymentStatus.UNPAID || (status != PaymentStatus.PAID && modeUpper.contains("CREDIT"))) {
                creditPendingAmount += invGrand
            } else if (status == PaymentStatus.PAID) {
                when {
                    modeUpper.contains("UPI") || modeUpper.contains("GPAY") || modeUpper.contains("PHONEPE") || modeUpper.contains("PAYTM") ->
                        upiAmount += invGrand
                    modeUpper.contains("CARD") || modeUpper.contains("POS") || modeUpper.contains("DEBIT") ->
                        cardAmount += invGrand
                    modeUpper.contains("CASH") ->
                        cashAmount += invGrand
                    else ->
                        bankOtherAmount += invGrand
                }
            } else {
                // PARTIAL invoice: treat invoice face value as pending unless settled by ledger payment below
                creditPendingAmount += invGrand
            }

            // Line-level COGS & Product-Wise Profit Margin
            for (line in inv.items) {
                val qty = safeNonNegative(line.quantity)
                if (qty <= 0.0 && safeNonNegative(line.taxableAmount) <= 0.0) continue

                val cleanName = line.description.trim().replace(Regex("\\s+"), " ").ifBlank { "Unnamed Item" }
                val key = normalizeName(cleanName)
                val invItem = line.inventoryItemId.takeIf { it.isNotBlank() }?.let { inventoryById[it] }
                    ?: inventoryByName[key]

                // Default purchasePrice to 0.0 if missing so calculations NEVER return NaN
                val resolvedUnitCost = safeNonNegative(invItem?.purchaseRate ?: 0.0).let { fromInv ->
                    if (fromInv > 0.0) fromInv else safeNonNegative(purchaseRateFromBills[key] ?: 0.0)
                }
                val isMissingCost = resolvedUnitCost <= 0.0

                val lineRevenue = safeNonNegative(line.taxableAmount).let { t ->
                    if (t > 0.0) t else safeNonNegative(qty * safeNonNegative(line.rate))
                }
                val lineCogs = safeNonNegative(qty * resolvedUnitCost)
                totalCogs += lineCogs

                val acc = productMap.getOrPut(key) {
                    ProductAccumulator(
                        displayName = cleanName,
                        unit = line.unit.trim().uppercase(Locale.US).ifBlank { invItem?.unit ?: "PCS" },
                        unitCost = resolvedUnitCost,
                        missingCost = isMissingCost,
                    )
                }
                acc.unitsSold += qty
                acc.revenue += lineRevenue
                acc.cogs += lineCogs
                if (acc.unitCost <= 0.0 && resolvedUnitCost > 0.0) {
                    acc.unitCost = resolvedUnitCost
                    acc.missingCost = false
                }
            }
        }

        // Include Khata ledger payments received during this period into Payment Mode Breakdown
        for (pay in periodReceivedPayments) {
            val amt = safeNonNegative(pay.amount)
            val modeUpper = pay.paymentMode.trim().uppercase(Locale.US)
            when {
                modeUpper.contains("UPI") -> upiAmount += amt
                modeUpper.contains("CARD") -> cardAmount += amt
                modeUpper.contains("CASH") -> cashAmount += amt
                else -> bankOtherAmount += amt
            }
            creditPendingAmount = (creditPendingAmount - amt).coerceAtLeast(0.0)
        }

        val totalOperatingExpenses = periodExpenses.sumOf { safeNonNegative(it.amount) }
        val grossProfit = IndianGstCalculator.round2(totalRevenue - totalCogs)
        val netProfit = IndianGstCalculator.round2(grossProfit - totalOperatingExpenses)

        val grossMarginPct = if (totalRevenue > 0.0) {
            IndianGstCalculator.round2((grossProfit / totalRevenue) * 100.0)
        } else {
            0.0
        }
        val netMarginPct = if (totalRevenue > 0.0) {
            IndianGstCalculator.round2((netProfit / totalRevenue) * 100.0)
        } else {
            0.0
        }

        val productRows = productMap.values.map { acc ->
            val avgSell = if (acc.unitsSold > 0.0) {
                IndianGstCalculator.round2(acc.revenue / acc.unitsSold)
            } else {
                0.0
            }
            val profit = IndianGstCalculator.round2(acc.revenue - acc.cogs)
            val margin = if (acc.revenue > 0.0) {
                IndianGstCalculator.round2((profit / acc.revenue) * 100.0)
            } else {
                0.0
            }
            ProductProfitRow(
                itemName = acc.displayName,
                unit = acc.unit,
                unitCost = IndianGstCalculator.round2(acc.unitCost),
                avgSellingPrice = avgSell,
                totalUnitsSold = IndianGstCalculator.round3(acc.unitsSold),
                totalRevenue = IndianGstCalculator.round2(acc.revenue),
                totalCogs = IndianGstCalculator.round2(acc.cogs),
                totalProfit = profit,
                marginPercent = margin,
                missingPurchaseCost = acc.missingCost,
            )
        }

        val expenseByCategory = ExpenseCategory.entries.associateWith { cat ->
            IndianGstCalculator.round2(
                periodExpenses
                    .filter { ExpenseCategory.fromRaw(it.category) == cat }
                    .sumOf { safeNonNegative(it.amount) },
            )
        }.filterValues { it > 0.0 }

        val lowStockAlerts = inventory
            .filter { safeNumber(it.currentStock) <= safeNonNegative(it.minStockAlert) }
            .sortedBy { it.currentStock }

        val outputCgst = IndianGstCalculator.round2(saleInvoices.sumOf { safeNonNegative(it.cgstAmount) })
        val outputSgst = IndianGstCalculator.round2(saleInvoices.sumOf { safeNonNegative(it.sgstAmount) })
        val outputIgst = IndianGstCalculator.round2(saleInvoices.sumOf { safeNonNegative(it.igstAmount) })
        val totalPurchasesTaxable = IndianGstCalculator.round2(purchaseInvoices.sumOf { safeNonNegative(it.taxableValue) })
        val totalPurchasesWithTax = IndianGstCalculator.round2(purchaseInvoices.sumOf { safeNonNegative(it.grandTotal) })
        val purchaseInputTaxCreditGst = IndianGstCalculator.round2(purchaseInvoices.sumOf { safeNonNegative(it.totalTax) })
        val expenseInputTaxCreditGst = IndianGstCalculator.round2(periodExpenses.sumOf { safeNonNegative(it.gstInput) })
        val inputTaxCreditGst = IndianGstCalculator.round2(purchaseInputTaxCreditGst + expenseInputTaxCreditGst)
        val netGstPayable = IndianGstCalculator.round2(totalGstCollected - inputTaxCreditGst)

        return MonthlyReportSnapshot(
            periodLabel = periodLabel,
            saleInvoiceCount = saleInvoices.size,
            purchaseInvoiceCount = purchaseInvoices.size,
            grossSalesWithTax = IndianGstCalculator.round2(grossSalesWithTax),
            totalRevenue = IndianGstCalculator.round2(totalRevenue),
            totalGstCollected = IndianGstCalculator.round2(totalGstCollected),
            cogs = IndianGstCalculator.round2(totalCogs),
            grossProfit = grossProfit,
            totalOperatingExpenses = IndianGstCalculator.round2(totalOperatingExpenses),
            netProfit = netProfit,
            grossMarginPercent = grossMarginPct,
            netMarginPercent = netMarginPct,
            paymentModeBreakdown = PaymentModeBreakdown(
                cashAmount = IndianGstCalculator.round2(cashAmount),
                upiAmount = IndianGstCalculator.round2(upiAmount),
                cardAmount = IndianGstCalculator.round2(cardAmount),
                bankOtherAmount = IndianGstCalculator.round2(bankOtherAmount),
                creditPendingAmount = IndianGstCalculator.round2(creditPendingAmount),
            ),
            topSellingProducts = productRows.sortedByDescending { it.totalRevenue },
            productProfitBreakdown = productRows.sortedByDescending { it.totalProfit },
            lowStockAlerts = lowStockAlerts,
            filteredExpenses = periodExpenses.sortedByDescending {
                IndianGstCalculator.parseInvoiceDateMillis(it.date) ?: it.createdAt?.toDate()?.time ?: 0L
            },
            expenseByCategory = expenseByCategory,
            itemsMissingCostCount = productRows.count { it.missingPurchaseCost },
            outputCgst = outputCgst,
            outputSgst = outputSgst,
            outputIgst = outputIgst,
            totalPurchasesTaxable = totalPurchasesTaxable,
            totalPurchasesWithTax = totalPurchasesWithTax,
            purchaseInputTaxCreditGst = purchaseInputTaxCreditGst,
            expenseInputTaxCreditGst = expenseInputTaxCreditGst,
            inputTaxCreditGst = inputTaxCreditGst,
            netGstPayable = netGstPayable,
            periodInvoices = periodInvoices,
        )
    }

    /**
     * Computes Customer & Supplier Khata (Ledger) balances across all invoices and recorded
     * partial/full ledger payments so pending udhaar is always accurate.
     */
    fun computePartyLedgers(
        parties: List<Party>,
        invoices: List<Invoice>,
        partyPayments: List<PartyLedgerPayment>,
    ): List<PartyLedgerSummary> {
        class Acc(
            val key: String,
            var partyId: String = "",
            var partyName: String = "",
            var partyType: PartyType = PartyType.BUYER,
            var mobile: String = "",
            var totalSales: Double = 0.0,
            var totalPurchases: Double = 0.0,
            var salesPaidOnInvoice: Double = 0.0,
            var purchasesPaidOnInvoice: Double = 0.0,
            var recordedReceived: Double = 0.0,
            var recordedPaidOut: Double = 0.0,
            val unpaidInvoices: MutableList<Invoice> = mutableListOf(),
            val transactions: MutableList<PartyLedgerTransaction> = mutableListOf(),
        )

        val map = LinkedHashMap<String, Acc>()

        for (party in parties) {
            val key = normalizeName(party.name)
            if (key.isEmpty()) continue
            map[key] = Acc(
                key = key,
                partyId = party.id,
                partyName = party.name.trim(),
                partyType = PartyType.fromRaw(party.partyType),
                mobile = party.mobile.trim(),
            )
        }

        // Track linked payments per invoice so we know if an invoice is partially or fully settled
        val linkedPaidByInvoiceId = mutableMapOf<String, Double>()
        for (pay in partyPayments) {
            if (pay.referenceInvoiceId.isNotBlank()) {
                linkedPaidByInvoiceId[pay.referenceInvoiceId] =
                    (linkedPaidByInvoiceId[pay.referenceInvoiceId] ?: 0.0) + safeNonNegative(pay.amount)
            }
        }

        for (inv in invoices) {
            val cleanName = inv.buyerName.trim()
            val key = normalizeName(cleanName)
            if (key.isEmpty()) continue
            val isSale = BillType.fromRaw(inv.billType) == BillType.SALE
            val status = PaymentStatus.fromRaw(inv.paymentStatus)
            val amt = safeNonNegative(inv.grandTotal)

            val acc = map.getOrPut(key) {
                Acc(
                    key = key,
                    partyName = cleanName,
                    partyType = if (isSale) PartyType.BUYER else PartyType.SUPPLIER,
                    mobile = inv.buyerMobile.trim(),
                )
            }
            if (acc.mobile.isBlank() && inv.buyerMobile.isNotBlank()) {
                acc.mobile = inv.buyerMobile.trim()
            }
            if (isSale) {
                acc.totalSales += amt
                if (status == PaymentStatus.PAID) {
                    // Only count direct paid invoice amount that wasn't already logged via PartyLedgerPayment
                    val alreadyLogged = linkedPaidByInvoiceId[inv.id] ?: 0.0
                    acc.salesPaidOnInvoice += (amt - alreadyLogged).coerceAtLeast(0.0)
                } else {
                    acc.unpaidInvoices.add(inv)
                }
            } else {
                acc.totalPurchases += amt
                if (status == PaymentStatus.PAID) {
                    val alreadyLogged = linkedPaidByInvoiceId[inv.id] ?: 0.0
                    acc.purchasesPaidOnInvoice += (amt - alreadyLogged).coerceAtLeast(0.0)
                } else {
                    acc.unpaidInvoices.add(inv)
                }
            }

            val dateMillis = IndianGstCalculator.parseInvoiceDateMillis(inv.invoiceDate)
                ?: inv.createdAt?.toDate()?.time
                ?: 0L
            acc.transactions.add(
                PartyLedgerTransaction(
                    id = "inv_${inv.id}",
                    date = inv.invoiceDate.ifBlank { IndianGstCalculator.formatDateMillis(dateMillis) },
                    dateMillis = dateMillis,
                    title = if (isSale) "Sale Bill #${inv.invoiceNumber}" else "Purchase Bill #${inv.invoiceNumber}",
                    subtitle = "${status.name}${if (inv.paymentMode.isNotBlank()) " • ${inv.paymentMode}" else ""}",
                    amount = amt,
                    isPayment = false,
                    direction = inv.billType,
                    paymentStatus = status.name,
                    paymentMode = inv.paymentMode,
                ),
            )
        }

        for (pay in partyPayments) {
            val cleanName = pay.partyName.trim()
            val key = normalizeName(cleanName)
            if (key.isEmpty()) continue
            val dir = LedgerDirection.fromRaw(pay.direction)
            val amt = safeNonNegative(pay.amount)
            val acc = map.getOrPut(key) {
                Acc(
                    key = key,
                    partyId = pay.partyId,
                    partyName = cleanName,
                    partyType = if (dir == LedgerDirection.RECEIVED) PartyType.BUYER else PartyType.SUPPLIER,
                )
            }
            if (dir == LedgerDirection.RECEIVED) {
                acc.recordedReceived += amt
            } else {
                acc.recordedPaidOut += amt
            }
            val dateMillis = IndianGstCalculator.parseInvoiceDateMillis(pay.date)
                ?: pay.createdAt?.toDate()?.time
                ?: 0L
            acc.transactions.add(
                PartyLedgerTransaction(
                    id = "pay_${pay.id}",
                    date = pay.date.ifBlank { IndianGstCalculator.formatDateMillis(dateMillis) },
                    dateMillis = dateMillis,
                    title = if (dir == LedgerDirection.RECEIVED) "Payment Received (${pay.paymentMode})" else "Payment Made (${pay.paymentMode})",
                    subtitle = listOfNotNull(
                        pay.referenceInvoiceNo.takeIf { it.isNotBlank() }?.let { "Bill #$it" },
                        pay.notes.takeIf { it.isNotBlank() },
                    ).joinToString(" • ").ifBlank { "Khata Entry" },
                    amount = amt,
                    isPayment = true,
                    direction = dir.name,
                    paymentMode = pay.paymentMode,
                    rawPaymentId = pay.id,
                ),
            )
        }

        return map.values.map { acc ->
            val totalReceived = IndianGstCalculator.round2(acc.salesPaidOnInvoice + acc.recordedReceived)
            val totalPaidOut = IndianGstCalculator.round2(acc.purchasesPaidOnInvoice + acc.recordedPaidOut)
            val pendingReceivable = IndianGstCalculator.round2((acc.totalSales - totalReceived).coerceAtLeast(0.0))
            val pendingPayable = IndianGstCalculator.round2((acc.totalPurchases - totalPaidOut).coerceAtLeast(0.0))

            PartyLedgerSummary(
                partyKey = acc.key,
                partyId = acc.partyId,
                partyName = acc.partyName,
                partyType = acc.partyType,
                mobile = acc.mobile,
                totalSalesBilled = IndianGstCalculator.round2(acc.totalSales),
                totalPurchasesBilled = IndianGstCalculator.round2(acc.totalPurchases),
                totalReceivedFromCustomer = totalReceived,
                totalPaidToSupplier = totalPaidOut,
                pendingReceivable = pendingReceivable,
                pendingPayable = pendingPayable,
                unpaidBillCount = acc.unpaidInvoices.size,
                unpaidInvoices = acc.unpaidInvoices.sortedByDescending {
                    IndianGstCalculator.parseInvoiceDateMillis(it.invoiceDate) ?: 0L
                },
                transactions = acc.transactions.sortedByDescending { it.dateMillis },
            )
        }.sortedWith(
            compareByDescending<PartyLedgerSummary> { it.pendingReceivable + it.pendingPayable }
                .thenBy { it.partyName.lowercase(Locale.US) },
        )
    }
}

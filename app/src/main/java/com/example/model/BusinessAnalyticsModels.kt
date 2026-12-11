package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class ExpenseCategory(val label: String) {
    RENT("Rent"),
    ELECTRICITY("Electricity"),
    SALARY("Salary"),
    TRANSPORT("Transport"),
    PACKAGING("Packaging"),
    MAINTENANCE("Maintenance"),
    OTHER("Other");

    companion object {
        fun fromRaw(raw: String?): ExpenseCategory =
            entries.firstOrNull {
                it.name.equals(raw?.trim(), ignoreCase = true) ||
                    it.label.equals(raw?.trim(), ignoreCase = true)
            } ?: OTHER
    }
}

enum class ExpensePaymentMode(val label: String) {
    CASH("Cash"),
    UPI("UPI"),
    BANK("Bank");

    companion object {
        fun fromRaw(raw: String?): ExpensePaymentMode =
            entries.firstOrNull {
                it.name.equals(raw?.trim(), ignoreCase = true) ||
                    it.label.equals(raw?.trim(), ignoreCase = true)
            } ?: CASH
    }
}

@Keep
@IgnoreExtraProperties
data class Expense(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val category: String = ExpenseCategory.OTHER.name,
    val amount: Double = 0.0,
    val paymentMode: String = ExpensePaymentMode.CASH.name,
    val date: String = "",
    val gstInput: Double = 0.0,
    val receiptRef: String = "",
    val notes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

enum class LedgerDirection(val label: String) {
    RECEIVED("Payment Received"),
    PAID_OUT("Payment Made");

    companion object {
        fun fromRaw(raw: String?): LedgerDirection =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: RECEIVED
    }
}

@Keep
@IgnoreExtraProperties
data class PartyLedgerPayment(
    @DocumentId val id: String = "",
    val userId: String = "",
    val partyName: String = "",
    val partyId: String = "",
    val direction: String = LedgerDirection.RECEIVED.name,
    val amount: Double = 0.0,
    val paymentMode: String = "CASH",
    val date: String = "",
    val referenceInvoiceId: String = "",
    val referenceInvoiceNo: String = "",
    val notes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

enum class ReportDateFilter(val label: String) {
    TODAY("Today"),
    THIS_WEEK("This Week"),
    THIS_MONTH("This Month"),
    CUSTOM_MONTH("Custom Month"),
}

data class PaymentModeBreakdown(
    val cashAmount: Double = 0.0,
    val upiAmount: Double = 0.0,
    val cardAmount: Double = 0.0,
    val bankOtherAmount: Double = 0.0,
    val creditPendingAmount: Double = 0.0,
) {
    val totalCollected: Double
        get() = cashAmount + upiAmount + cardAmount + bankOtherAmount
}

data class ProductProfitRow(
    val itemName: String,
    val unit: String,
    val unitCost: Double,
    val avgSellingPrice: Double,
    val totalUnitsSold: Double,
    val totalRevenue: Double,
    val totalCogs: Double,
    val totalProfit: Double,
    val marginPercent: Double,
    val missingPurchaseCost: Boolean = false,
)

data class MonthlyReportSnapshot(
    val periodLabel: String,
    val saleInvoiceCount: Int,
    val purchaseInvoiceCount: Int,
    val grossSalesWithTax: Double,
    val totalRevenue: Double, // Net / Taxable Sales
    val totalGstCollected: Double,
    val cogs: Double,
    val grossProfit: Double,
    val totalOperatingExpenses: Double,
    val netProfit: Double,
    val grossMarginPercent: Double,
    val netMarginPercent: Double,
    val paymentModeBreakdown: PaymentModeBreakdown,
    val topSellingProducts: List<ProductProfitRow>,
    val productProfitBreakdown: List<ProductProfitRow>,
    val lowStockAlerts: List<InventoryItem>,
    val filteredExpenses: List<Expense>,
    val expenseByCategory: Map<ExpenseCategory, Double>,
    val itemsMissingCostCount: Int,
    val outputCgst: Double = 0.0,
    val outputSgst: Double = 0.0,
    val outputIgst: Double = 0.0,
    val totalPurchasesTaxable: Double = 0.0,
    val totalPurchasesWithTax: Double = 0.0,
    val purchaseInputTaxCreditGst: Double = 0.0,
    val expenseInputTaxCreditGst: Double = 0.0,
    val inputTaxCreditGst: Double = 0.0,
    val netGstPayable: Double = 0.0,
    val periodInvoices: List<Invoice> = emptyList(),
)

data class PartyLedgerTransaction(
    val id: String,
    val date: String,
    val dateMillis: Long,
    val title: String,
    val subtitle: String,
    val amount: Double,
    val isPayment: Boolean,
    val direction: String, // SALE, PURCHASE, RECEIVED, PAID_OUT
    val paymentStatus: String = "",
    val paymentMode: String = "",
    val rawPaymentId: String? = null,
)

data class PartyLedgerSummary(
    val partyKey: String,
    val partyId: String,
    val partyName: String,
    val partyType: PartyType,
    val mobile: String,
    val totalSalesBilled: Double,
    val totalPurchasesBilled: Double,
    val totalReceivedFromCustomer: Double,
    val totalPaidToSupplier: Double,
    val pendingReceivable: Double, // Udhaar to collect
    val pendingPayable: Double, // Due to pay supplier
    val unpaidBillCount: Int,
    val unpaidInvoices: List<Invoice>,
    val transactions: List<PartyLedgerTransaction>,
)

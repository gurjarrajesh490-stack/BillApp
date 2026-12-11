package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BusinessProfile
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.MonthlyReportSnapshot
import com.example.model.PartyLedgerPayment
import com.example.model.PartyLedgerSummary
import com.example.model.ProductProfitRow
import com.example.model.ReportDateFilter
import com.example.model.UiState
import com.example.ui.components.CaHeaderButton
import com.example.ui.components.CaQuickShareBottomSheet
import com.example.ui.theme.MonoAmountStyle
import com.example.ui.theme.MonoCodeStyle
import com.example.util.IndianGstCalculator
import com.example.util.MonthlyReportCalculator
import com.example.util.MonthlyReportExporter
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReportsAnalyticsScreen(
    profile: BusinessProfile,
    invoices: List<Invoice>,
    inventory: List<InventoryItem>,
    expensesState: UiState<List<Expense>>,
    partyPayments: List<PartyLedgerPayment>,
    busy: Boolean,
    initialTab: Int = 0, // 0 = Sales & KPIs, 1 = P&L Statement, 2 = Expenses
    partyLedgers: List<PartyLedgerSummary> = emptyList(),
    periodReportsCache: Map<String, MonthlyReportSnapshot> = emptyMap(),
    reportLoading: Boolean = false,
    onLoadPeriodReport: (ReportDateFilter, Int, Int) -> Unit = { _, _, _ -> },
    onSaveExpense: (Expense, () -> Unit) -> Unit,
    onDeleteExpense: (String) -> Unit,
    onRequestSaveCsv: (MonthlyReportSnapshot) -> Unit,
    onRequestSaveCaPackCsv: (MonthlyReportSnapshot) -> Unit = onRequestSaveCsv,
    onRequestSaveTallyXml: (MonthlyReportSnapshot) -> Unit = {},
    onOpenInventory: () -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val nowCal = remember { Calendar.getInstance() }
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var dateFilter by remember { mutableStateOf(ReportDateFilter.THIS_MONTH) }
    var customYear by remember { mutableIntStateOf(nowCal.get(Calendar.YEAR)) }
    var customMonth by remember { mutableIntStateOf(nowCal.get(Calendar.MONTH) + 1) }

    var showExpenseDialog by remember { mutableStateOf(false) }
    var editingExpense by remember { mutableStateOf<Expense?>(null) }
    var showCaShareSheet by remember { mutableStateOf(false) }

    val expenses = (expensesState as? UiState.Success)?.data ?: emptyList()

    LaunchedEffect(dateFilter, customYear, customMonth) {
        onLoadPeriodReport(dateFilter, customYear, customMonth)
    }

    val cacheKey = "${dateFilter.name}_${customYear}_${customMonth}"
    val report = periodReportsCache[cacheKey] ?: remember(
        invoices,
        inventory,
        expenses,
        partyPayments,
        dateFilter,
        customYear,
        customMonth,
    ) {
        MonthlyReportCalculator.calculateMonthlyReport(
            invoices = invoices,
            inventory = inventory,
            expenses = expenses,
            partyPayments = partyPayments,
            filter = dateFilter,
            customYear = customYear,
            customMonth1Based = customMonth,
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().testTag("reports_analytics_screen"),
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("reports_back_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.reports_screen_title),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text(
                            text = report.periodLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    CaHeaderButton(
                        onClick = { showCaShareSheet = true },
                        modifier = Modifier.padding(end = 2.dp),
                    )
                    IconButton(
                        onClick = {
                            MonthlyReportExporter.printOrSaveAsPdf(context, report, profile)
                                .onFailure { err ->
                                    onShowMessage(err.localizedMessage ?: "Failed to generate PDF report")
                                }
                        },
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("reports_top_print_pdf"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Print,
                            contentDescription = stringResource(R.string.reports_print_pdf),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(
                        onClick = { onRequestSaveCsv(report) },
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("reports_top_export_csv"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = stringResource(R.string.reports_export_csv),
                            tint = MaterialTheme.colorScheme.secondary,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 880.dp),
            ) {
                if (reportLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                // Date Range Filter Chips + Custom Month Picker
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ReportDateFilter.entries.forEach { f ->
                            FilterChip(
                                selected = dateFilter == f,
                                onClick = { dateFilter = f },
                                label = { Text(f.label) },
                                modifier = Modifier.testTag("report_filter_${f.name.lowercase()}"),
                            )
                        }
                    }

                    if (dateFilter == ReportDateFilter.CUSTOM_MONTH) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                IconButton(
                                    onClick = {
                                        if (customMonth == 1) {
                                            customMonth = 12
                                            customYear -= 1
                                        } else {
                                            customMonth -= 1
                                        }
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize().testTag("custom_month_prev"),
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                                }
                                Text(
                                    text = IndianGstCalculator.formatYearMonthLabel(customYear, customMonth),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                IconButton(
                                    onClick = {
                                        if (customMonth == 12) {
                                            customMonth = 1
                                            customYear += 1
                                        } else {
                                            customMonth += 1
                                        }
                                    },
                                    modifier = Modifier.minimumInteractiveComponentSize().testTag("custom_month_next"),
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                                }
                            }
                        }
                    }

                    // Segmented Tabs: Sales & KPIs | P&L Statement | Expenses
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        SegmentedButton(
                            selected = selectedTab == 0,
                            onClick = { selectedTab = 0 },
                            shape = SegmentedButtonDefaults.itemShape(0, 3),
                            modifier = Modifier.testTag("reports_tab_sales"),
                        ) {
                            Text("Sales", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        SegmentedButton(
                            selected = selectedTab == 1,
                            onClick = { selectedTab = 1 },
                            shape = SegmentedButtonDefaults.itemShape(1, 3),
                            modifier = Modifier.testTag("reports_tab_pnl"),
                        ) {
                            Text("P&L", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        SegmentedButton(
                            selected = selectedTab == 2,
                            onClick = { selectedTab = 2 },
                            shape = SegmentedButtonDefaults.itemShape(2, 3),
                            modifier = Modifier.testTag("reports_tab_expenses"),
                        ) {
                            Text("Expenses (${report.filteredExpenses.size})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }

                when (selectedTab) {
                    0 -> SalesOverviewTabContent(
                        report = report,
                        onExportCsvSave = { onRequestSaveCsv(report) },
                        onShareCsv = {
                            MonthlyReportExporter.exportAndShareCsv(context, report, profile)
                                .onFailure { err ->
                                    onShowMessage(err.localizedMessage ?: "Failed to share CSV")
                                }
                        },
                        onPrintPdf = {
                            MonthlyReportExporter.printOrSaveAsPdf(context, report, profile)
                                .onFailure { err ->
                                    onShowMessage(err.localizedMessage ?: "Failed to print PDF")
                                }
                        },
                        onOpenInventory = onOpenInventory,
                    )

                    1 -> ProfitAndLossTabContent(
                        report = report,
                        onPrintPdf = {
                            MonthlyReportExporter.printOrSaveAsPdf(context, report, profile)
                                .onFailure { err ->
                                    onShowMessage(err.localizedMessage ?: "Failed to print PDF")
                                }
                        },
                        onExportCsvSave = { onRequestSaveCsv(report) },
                        onOpenInventory = onOpenInventory,
                    )

                    2 -> ExpensesManagerContent(
                        expensesState = expensesState,
                        busy = busy,
                        periodLabel = report.periodLabel,
                        overrideExpenses = report.filteredExpenses,
                        onAddExpenseClick = {
                            editingExpense = null
                            showExpenseDialog = true
                        },
                        onEditExpenseClick = { exp ->
                            editingExpense = exp
                            showExpenseDialog = true
                        },
                        onDeleteExpense = onDeleteExpense,
                        showInlineAddButton = true,
                    )
                }
            }
        }
    }

    if (showExpenseDialog) {
        ExpenseEditorDialog(
            initialExpense = editingExpense,
            busy = busy,
            onDismiss = { showExpenseDialog = false },
            onSave = { expense ->
                onSaveExpense(expense) {
                    showExpenseDialog = false
                }
            },
        )
    }

    if (showCaShareSheet) {
        CaQuickShareBottomSheet(
            profile = profile,
            fixedReport = report,
            inventory = inventory,
            partyLedgers = partyLedgers,
            onDownloadCsv = onRequestSaveCaPackCsv,
            onDownloadTallyXml = onRequestSaveTallyXml,
            onShowMessage = onShowMessage,
            onDismiss = { showCaShareSheet = false },
        )
    }
}

@Composable
private fun SalesOverviewTabContent(
    report: MonthlyReportSnapshot,
    onExportCsvSave: () -> Unit,
    onShareCsv: () -> Unit,
    onPrintPdf: () -> Unit,
    onOpenInventory: () -> Unit,
) {
    val isProfit = report.netProfit >= 0.0
    val profitColor = if (isProfit) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
    val profitContainer = if (isProfit) {
        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Export Action Buttons
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onPrintPdf,
                    modifier = Modifier.weight(1f).testTag("reports_btn_print_pdf"),
                ) {
                    Icon(Icons.Filled.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Print / PDF", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onExportCsvSave,
                    modifier = Modifier.weight(1f).testTag("reports_btn_export_csv"),
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export CSV", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // KPI Summary Grid (2x2)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ReportKpiCard(
                        title = "Total Sales (Revenue)",
                        value = "₹${IndianGstCalculator.formatIndianCurrency(report.totalRevenue)}",
                        subtitle = "Incl. GST ₹${IndianGstCalculator.formatIndianCurrency(report.grossSalesWithTax)}",
                        accentColor = MaterialTheme.colorScheme.primary,
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.weight(1f),
                    )
                    ReportKpiCard(
                        title = "Total Invoices",
                        value = report.saleInvoiceCount.toString(),
                        subtitle = "Purchase bills: ${report.purchaseInvoiceCount}",
                        accentColor = MaterialTheme.colorScheme.secondary,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ReportKpiCard(
                        title = "Total Expenses",
                        value = "₹${IndianGstCalculator.formatIndianCurrency(report.totalOperatingExpenses)}",
                        subtitle = "${report.filteredExpenses.size} logged entries",
                        accentColor = MaterialTheme.colorScheme.error,
                        containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.42f),
                        modifier = Modifier.weight(1f),
                    )
                    ReportKpiCard(
                        title = if (isProfit) "Net Profit" else "Net Loss",
                        value = "${if (report.netProfit < 0) "-" else ""}₹${IndianGstCalculator.formatIndianCurrency(kotlin.math.abs(report.netProfit))}",
                        subtitle = "Margin ${String.format(Locale.US, "%.1f", report.netMarginPercent)}%",
                        accentColor = profitColor,
                        containerColor = profitContainer,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Payment Mode Breakdown Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth().testTag("payment_mode_breakdown_card"),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AccountBalanceWallet,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Payment Mode Breakdown",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    val pm = report.paymentModeBreakdown
                    val totalTracked = (pm.cashAmount + pm.upiAmount + pm.cardAmount + pm.bankOtherAmount + pm.creditPendingAmount)
                        .coerceAtLeast(1.0)
                    PaymentModeBarRow("Cash", pm.cashAmount, totalTracked, MaterialTheme.colorScheme.tertiary)
                    PaymentModeBarRow("UPI", pm.upiAmount, totalTracked, MaterialTheme.colorScheme.primary)
                    PaymentModeBarRow("Card", pm.cardAmount, totalTracked, MaterialTheme.colorScheme.secondary)
                    if (pm.bankOtherAmount > 0.0) {
                        PaymentModeBarRow("Bank / Other", pm.bankOtherAmount, totalTracked, MaterialTheme.colorScheme.outline)
                    }
                    PaymentModeBarRow("Credit / Pending Udhaar", pm.creditPendingAmount, totalTracked, MaterialTheme.colorScheme.error)
                }
            }
        }

        // Top-Selling Products
        item {
            Card(
                modifier = Modifier.fillMaxWidth().testTag("top_selling_products_card"),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.TrendingUp,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "Top-Selling Products",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        TextButton(onClick = onShareCsv) {
                            Text("Share CSV")
                        }
                    }

                    if (report.topSellingProducts.isEmpty()) {
                        Text(
                            text = "No sales recorded in ${report.periodLabel}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        report.topSellingProducts.take(10).forEachIndexed { idx, row ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${idx + 1}. ${row.itemName}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${IndianGstCalculator.formatQty(row.totalUnitsSold)} ${row.unit} sold • Avg ₹${IndianGstCalculator.formatIndianCurrency(row.avgSellingPrice)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "₹${IndianGstCalculator.formatIndianCurrency(row.totalRevenue)}",
                                        style = MonoAmountStyle.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = "Profit ₹${IndianGstCalculator.formatIndianCurrency(row.totalProfit)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (row.totalProfit >= 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Low-Stock Alerts
        item {
            Card(
                modifier = Modifier.fillMaxWidth().testTag("low_stock_alerts_card"),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "Low-Stock Alerts (${report.lowStockAlerts.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        TextButton(onClick = onOpenInventory) {
                            Text("Manage Stock")
                        }
                    }

                    if (report.lowStockAlerts.isEmpty()) {
                        Text(
                            text = "All inventory items are above their minimum stock threshold.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    } else {
                        report.lowStockAlerts.take(12).forEachIndexed { idx, item ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "Min Alert: ${IndianGstCalculator.formatQty(item.minStockAlert)} ${item.unit} • Cost ₹${IndianGstCalculator.formatIndianCurrency(item.purchaseRate)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.errorContainer,
                                ) {
                                    Text(
                                        text = "${IndianGstCalculator.formatQty(item.currentStock)} ${item.unit}",
                                        style = MonoCodeStyle.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfitAndLossTabContent(
    report: MonthlyReportSnapshot,
    onPrintPdf: () -> Unit,
    onExportCsvSave: () -> Unit,
    onOpenInventory: () -> Unit,
) {
    val isProfit = report.netProfit >= 0.0
    val netHighlightColor = if (isProfit) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
    val netHighlightBg = if (isProfit) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        MaterialTheme.colorScheme.errorContainer
    }
    val netOnHighlight = if (isProfit) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onErrorContainer
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Automated P&L Statement Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth().testTag("pnl_statement_card"),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Analytics,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Profit & Loss Statement",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = report.periodLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }

                    HorizontalDivider()

                    PnlLineRow(
                        label = "Total Revenue (Net / Taxable Sales)",
                        amount = report.totalRevenue,
                        highlightColor = MaterialTheme.colorScheme.primary,
                        bold = true,
                    )
                    PnlLineRow(
                        label = "(-) Cost of Goods Sold (COGS)",
                        amount = report.cogs,
                        prefix = "- ",
                        highlightColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    PnlLineRow(
                        label = "Gross Profit (Revenue − COGS)",
                        subtitle = "Gross Margin: ${String.format(Locale.US, "%.1f", report.grossMarginPercent)}%",
                        amount = report.grossProfit,
                        highlightColor = if (report.grossProfit >= 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                        bold = true,
                    )
                    PnlLineRow(
                        label = "(-) Total Operating Expenses",
                        subtitle = "${report.filteredExpenses.size} logged operating expense(s)",
                        amount = report.totalOperatingExpenses,
                        prefix = "- ",
                        highlightColor = MaterialTheme.colorScheme.error,
                    )

                    if (report.expenseByCategory.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                report.expenseByCategory.entries
                                    .sortedByDescending { it.value }
                                    .forEach { (cat, amt) ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = "• ${cat.label}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            Text(
                                                text = "₹${IndianGstCalculator.formatIndianCurrency(amt)}",
                                                style = MonoCodeStyle,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                            }
                        }
                    }

                    // Net Profit / Loss Final Banner
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = netHighlightBg,
                        border = BorderStroke(1.dp, netHighlightColor.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth().testTag("pnl_net_result_banner"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = if (isProfit) Icons.Filled.TrendingUp else Icons.Filled.TrendingDown,
                                    contentDescription = null,
                                    tint = netHighlightColor,
                                )
                                Column {
                                    Text(
                                        text = if (isProfit) "Net Profit" else "Net Loss",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = netOnHighlight,
                                    )
                                    Text(
                                        text = "Net Margin ${String.format(Locale.US, "%.1f", report.netMarginPercent)}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = netOnHighlight.copy(alpha = 0.85f),
                                    )
                                }
                            }
                            Text(
                                text = "${if (report.netProfit < 0) "-" else ""}₹${IndianGstCalculator.formatIndianCurrency(kotlin.math.abs(report.netProfit))}",
                                style = MonoAmountStyle.copy(
                                    fontSize = MaterialTheme.typography.headlineSmall.fontSize,
                                    fontWeight = FontWeight.Bold,
                                ),
                                color = netHighlightColor,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = onPrintPdf,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Print / Save PDF")
                        }
                        OutlinedButton(
                            onClick = onExportCsvSave,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Export CSV")
                        }
                    }
                }
            }
        }

        // Info note if some sold items have ₹0 purchase cost
        if (report.itemsMissingCostCount > 0) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Text(
                            text = "${report.itemsMissingCostCount} sold product(s) have ₹0 purchase cost (counted as ₹0 COGS). Set Purchase Cost in Stock tab for exact profit.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onOpenInventory) {
                            Text("Edit Stock")
                        }
                    }
                }
            }
        }

        // Product-Wise Profit Margin Breakdown Table
        item {
            Card(
                modifier = Modifier.fillMaxWidth().testTag("product_profit_margin_table"),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ReceiptLong,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Product-Wise Profit Margin",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    if (report.productProfitBreakdown.isEmpty()) {
                        Text(
                            text = "No sold products in ${report.periodLabel} to compute profit margins.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        // Table Header
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Product",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1.4f),
                                )
                                Text(
                                    text = "Cost / Sell",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1.1f),
                                )
                                Text(
                                    text = "Qty",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(0.6f),
                                )
                                Text(
                                    text = "Profit",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.weight(1.1f),
                                )
                            }
                        }

                        report.productProfitBreakdown.forEachIndexed { idx, row ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            ProductProfitTableRow(row = row)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProductProfitTableRow(row: ProductProfitRow) {
    val profitColor = if (row.totalProfit >= 0.0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1.4f)) {
            Text(
                text = row.itemName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.missingPurchaseCost) {
                Text(
                    text = "Cost not set",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        }
        Column(
            modifier = Modifier.weight(1.1f),
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                text = "₹${IndianGstCalculator.formatIndianCurrency(row.unitCost)}",
                style = MonoCodeStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "₹${IndianGstCalculator.formatIndianCurrency(row.avgSellingPrice)}",
                style = MonoCodeStyle.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(
            text = IndianGstCalculator.formatQty(row.totalUnitsSold),
            style = MonoCodeStyle,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.6f),
        )
        Column(
            modifier = Modifier.weight(1.1f),
            horizontalAlignment = Alignment.End,
        ) {
            Text(
                text = "${if (row.totalProfit < 0) "-" else ""}₹${IndianGstCalculator.formatIndianCurrency(kotlin.math.abs(row.totalProfit))}",
                style = MonoCodeStyle.copy(fontWeight = FontWeight.Bold),
                color = profitColor,
            )
            Text(
                text = "${String.format(Locale.US, "%.1f", row.marginPercent)}%",
                style = MaterialTheme.typography.labelSmall,
                color = profitColor,
            )
        }
    }
}

@Composable
private fun ReportKpiCard(
    title: String,
    value: String,
    subtitle: String,
    accentColor: Color,
    containerColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.22f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MonoAmountStyle.copy(
                    fontSize = MaterialTheme.typography.titleLarge.fontSize,
                    fontWeight = FontWeight.Bold,
                ),
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PaymentModeBarRow(
    label: String,
    amount: Double,
    total: Double,
    barColor: Color,
) {
    val fraction = ((amount / total).toFloat()).coerceIn(0f, 1f)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = "₹${IndianGstCalculator.formatIndianCurrency(amount)}",
                style = MonoCodeStyle.copy(fontWeight = FontWeight.SemiBold),
                color = barColor,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction.coerceAtLeast(0.03f))
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(barColor),
                )
            }
        }
    }
}

@Composable
private fun PnlLineRow(
    label: String,
    amount: Double,
    highlightColor: Color,
    subtitle: String? = null,
    prefix: String = "",
    bold: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = if (bold) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            text = "$prefix${if (amount < 0 && prefix.isEmpty()) "-" else ""}₹${IndianGstCalculator.formatIndianCurrency(kotlin.math.abs(amount))}",
            style = MonoAmountStyle.copy(fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold),
            color = highlightColor,
        )
    }
}

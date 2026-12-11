package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BillType
import com.example.model.BusinessProfile
import com.example.model.Invoice
import com.example.model.InvoiceSource
import com.example.model.InvoiceTemplate
import com.example.model.PaymentStatus
import com.example.model.UiState
import com.example.ui.theme.MonoAmountStyle
import com.example.util.IndianGstCalculator
import com.example.util.InvoiceCsvExporter
import com.example.util.TaxInvoicePdfGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class BillFilter(val label: String) {
    ALL("All"),
    SALES("Sales"),
    PURCHASES("Purchases"),
    UNPAID("Unpaid"),
    IMPORTED("Bulk Imported"),
}

private enum class ActiveDatePicker {
    NONE,
    FROM,
    TO,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillsScreen(
    invoicesState: UiState<List<Invoice>>,
    profile: BusinessProfile,
    onOpenInvoice: (Invoice) -> Unit,
    onCreateSale: () -> Unit,
    onCreatePurchase: () -> Unit,
    onOpenBulkUpload: () -> Unit,
    onShowMessage: (String) -> Unit,
    onSelectionCountChanged: (Int) -> Unit = {},
    onDeleteInvoices: (List<Invoice>) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(BillFilter.ALL) }
    var selectedParty by remember { mutableStateOf<String?>(null) } // null = All Parties
    var partyMenuExpanded by remember { mutableStateOf(false) }
    var selectedMonthKey by remember { mutableStateOf<String?>(null) } // null = All Months (e.g. "2026-10")
    var monthMenuExpanded by remember { mutableStateOf(false) }

    var fromDateMillis by remember { mutableStateOf<Long?>(null) }
    var toDateMillis by remember { mutableStateOf<Long?>(null) }
    var activeDatePicker by remember { mutableStateOf(ActiveDatePicker.NONE) }

    var selectedInvoiceIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var exportingPdf by remember { mutableStateOf(false) }
    var showBulkDeleteConfirm by remember { mutableStateOf(false) }

    val allInvoices = (invoicesState as? UiState.Success)?.data ?: emptyList()

    // Unique Buyer + Consignee names with matching bill count for the Party dropdown
    val partyOptions = remember(allInvoices) {
        val counts = linkedMapOf<String, Int>()
        val displayNames = linkedMapOf<String, String>()
        allInvoices.forEach { inv ->
            val namesInBill = listOf(inv.buyerName.trim(), inv.consigneeName.trim())
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase() }
            namesInBill.forEach { name ->
                val key = name.lowercase()
                if (key !in displayNames) displayNames[key] = name
                counts[key] = (counts[key] ?: 0) + 1
            }
        }
        displayNames.entries
            .map { (key, display) -> display to (counts[key] ?: 0) }
            .sortedBy { it.first.lowercase() }
    }

    // Unique Month options (newest-first) with matching bill count for Month-wise dropdown
    val monthOptions = remember(allInvoices) {
        val counts = linkedMapOf<String, Int>()
        val labels = linkedMapOf<String, String>()
        allInvoices.forEach { inv ->
            val ym = IndianGstCalculator.extractInvoiceYearMonth(inv.invoiceDate)
            if (ym != null) {
                val (year, month) = ym
                val key = IndianGstCalculator.formatYearMonthKey(year, month)
                if (key !in labels) {
                    labels[key] = IndianGstCalculator.formatYearMonthLabel(year, month)
                }
                counts[key] = (counts[key] ?: 0) + 1
            }
        }
        labels.entries
            .map { (key, label) -> Triple(key, label, counts[key] ?: 0) }
            .sortedByDescending { it.first }
    }

    val filtered = remember(allInvoices, searchQuery, selectedFilter, selectedParty, selectedMonthKey, fromDateMillis, toDateMillis) {
        allInvoices.filter { inv ->
            val matchesFilter = when (selectedFilter) {
                BillFilter.ALL -> true
                BillFilter.SALES -> inv.billType == BillType.SALE.name
                BillFilter.PURCHASES -> inv.billType == BillType.PURCHASE.name
                BillFilter.UNPAID -> inv.paymentStatus != PaymentStatus.PAID.name
                BillFilter.IMPORTED -> inv.source != InvoiceSource.MANUAL.name
            }

            val matchesParty = selectedParty == null ||
                inv.buyerName.trim().equals(selectedParty, ignoreCase = true) ||
                inv.consigneeName.trim().equals(selectedParty, ignoreCase = true)

            val matchesMonth = if (selectedMonthKey == null) {
                true
            } else {
                val ym = IndianGstCalculator.extractInvoiceYearMonth(inv.invoiceDate)
                ym != null && IndianGstCalculator.formatYearMonthKey(ym.first, ym.second) == selectedMonthKey
            }

            val matchesDateRange = if (fromDateMillis == null && toDateMillis == null) {
                true
            } else {
                val invMillis = IndianGstCalculator.parseInvoiceDateMillis(inv.invoiceDate)
                if (invMillis == null) {
                    false
                } else {
                    val afterFrom = fromDateMillis == null || invMillis >= fromDateMillis!!
                    val beforeTo = toDateMillis == null || invMillis <= toDateMillis!!
                    afterFrom && beforeTo
                }
            }

            val q = searchQuery.trim()
            val matchesSearch = q.isEmpty() ||
                inv.invoiceNumber.contains(q, ignoreCase = true) ||
                inv.buyerName.contains(q, ignoreCase = true) ||
                inv.consigneeName.contains(q, ignoreCase = true) ||
                inv.vehicleNumber.contains(q, ignoreCase = true) ||
                inv.invoiceDate.contains(q, ignoreCase = true) ||
                IndianGstCalculator.buildDateSearchTokens(inv.invoiceDate).contains(q, ignoreCase = true) ||
                inv.items.any { it.description.contains(q, ignoreCase = true) }

            matchesFilter && matchesParty && matchesMonth && matchesDateRange && matchesSearch
        }.let { IndianGstCalculator.sortInvoicesDescendingByNumber(it) }
    }

    // Keep selection scoped cleanly to currently filtered bills
    val filteredIds = remember(filtered) { filtered.map { it.id }.toSet() }
    LaunchedEffect(filteredIds) {
        val pruned = selectedInvoiceIds.intersect(filteredIds)
        if (pruned.size != selectedInvoiceIds.size) {
            selectedInvoiceIds = pruned
        }
    }

    val selectedInvoices = remember(filtered, selectedInvoiceIds) {
        filtered.filter { it.id in selectedInvoiceIds }
    }
    LaunchedEffect(selectedInvoices.size) {
        onSelectionCountChanged(selectedInvoices.size)
    }

    val allFilteredSelected = filtered.isNotEmpty() && selectedInvoices.size == filtered.size
    val filteredTotal = remember(filtered) { filtered.sumOf { it.grandTotal } }
    val selectedTotal = remember(selectedInvoices) { selectedInvoices.sumOf { it.grandTotal } }

    val allPartiesLabel = stringResource(R.string.bills_party_filter_all)
    val allMonthsLabel = stringResource(R.string.bills_month_filter_all)
    val activePartyLabel = selectedParty ?: allPartiesLabel
    val activeMonthLabel = remember(selectedMonthKey, monthOptions, allMonthsLabel) {
        monthOptions.firstOrNull { it.first == selectedMonthKey }?.second ?: allMonthsLabel
    }
    val dateRangeLabel = remember(selectedMonthKey, activeMonthLabel, fromDateMillis, toDateMillis) {
        val range = when {
            fromDateMillis != null && toDateMillis != null ->
                "${IndianGstCalculator.formatDateMillis(fromDateMillis!!)} to ${IndianGstCalculator.formatDateMillis(toDateMillis!!)}"
            fromDateMillis != null -> "From ${IndianGstCalculator.formatDateMillis(fromDateMillis!!)}"
            toDateMillis != null -> "Up to ${IndianGstCalculator.formatDateMillis(toDateMillis!!)}"
            else -> ""
        }
        listOfNotNull(
            selectedMonthKey?.let { activeMonthLabel },
            range.takeIf { it.isNotBlank() },
        ).joinToString(" • ")
    }

    val saveBulkPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf"),
        onResult = { uri ->
            if (uri != null && selectedInvoices.isNotEmpty()) {
                scope.launch {
                    exportingPdf = true
                    val result = withContext(Dispatchers.IO) {
                        TaxInvoicePdfGenerator.saveBulkPdfToUri(
                            context = context,
                            uri = uri,
                            invoices = selectedInvoices,
                            profile = profile,
                            partyLabel = activePartyLabel,
                            dateRangeLabel = dateRangeLabel,
                            template = InvoiceTemplate.fromRaw(profile.invoiceTemplate),
                        )
                    }
                    exportingPdf = false
                    result.onSuccess { count ->
                        onShowMessage("Saved PDF with $count bill(s) to phone storage")
                    }.onFailure { err ->
                        onShowMessage(err.localizedMessage ?: "Failed to save bulk PDF")
                    }
                }
            }
        },
    )

    val saveBulkCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
        onResult = { uri ->
            if (uri != null && selectedInvoices.isNotEmpty()) {
                scope.launch {
                    exportingPdf = true
                    val result = withContext(Dispatchers.IO) {
                        InvoiceCsvExporter.saveBulkCsvToUri(
                            context = context,
                            uri = uri,
                            invoices = selectedInvoices,
                            profile = profile,
                        )
                    }
                    exportingPdf = false
                    result.onSuccess { count ->
                        onShowMessage("Saved Excel/CSV with $count bill(s) to phone storage")
                    }.onFailure { err ->
                        onShowMessage(err.localizedMessage ?: "Failed to save CSV file")
                    }
                }
            }
        },
    )

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tax Invoices & Bills",
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        text = "${filtered.size} bills • ${IndianGstCalculator.formatIndianCurrency(filteredTotal)}",
                        style = MonoAmountStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                OutlinedButton(
                    onClick = onOpenBulkUpload,
                    modifier = Modifier.testTag("bills_bulk_upload_button"),
                ) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = "Bulk upload", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(6.dp))
                    Text("Bulk")
                }
            }

            // Search bar (supports Bill #, Party, Month name e.g. Oct / October, Vehicle, Item)
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search bill #, party, month (Oct), gadi, item...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search bills") },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("bills_search_input"),
            )

            // Party / Buyer & Month-Wise Dropdown Filters (Side-by-side)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.weight(1.12f)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selectedParty != null) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            1.dp,
                            if (selectedParty != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { partyMenuExpanded = true }
                            .testTag("bills_party_filter_dropdown"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.People,
                                contentDescription = stringResource(R.string.bills_party_filter_label),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.bills_party_filter_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                                Text(
                                    text = activePartyLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (selectedParty != null) {
                                IconButton(
                                    onClick = { selectedParty = null },
                                    modifier = Modifier.size(28.dp).testTag("bills_party_filter_clear"),
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "Clear party filter", modifier = Modifier.size(16.dp))
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.ArrowDropDown,
                                    contentDescription = "Choose party",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    DropdownMenu(
                        expanded = partyMenuExpanded,
                        onDismissRequest = { partyMenuExpanded = false },
                        modifier = Modifier.fillMaxWidth(0.85f).heightIn(max = 320.dp),
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "$allPartiesLabel (${allInvoices.size})",
                                    fontWeight = if (selectedParty == null) FontWeight.Bold else FontWeight.Normal,
                                )
                            },
                            onClick = {
                                selectedParty = null
                                partyMenuExpanded = false
                            },
                            modifier = Modifier.testTag("bills_party_option_all"),
                        )
                        if (partyOptions.isNotEmpty()) {
                            HorizontalDivider()
                        }
                        partyOptions.forEach { (partyName, count) ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "$partyName ($count)",
                                        fontWeight = if (selectedParty.equals(partyName, ignoreCase = true)) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                onClick = {
                                    selectedParty = partyName
                                    partyMenuExpanded = false
                                },
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(0.88f)) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selectedMonthKey != null) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            1.dp,
                            if (selectedMonthKey != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { monthMenuExpanded = true }
                            .testTag("bills_month_filter_dropdown"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CalendarMonth,
                                contentDescription = stringResource(R.string.bills_month_filter_label),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.bills_month_filter_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                                Text(
                                    text = activeMonthLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (selectedMonthKey != null) {
                                IconButton(
                                    onClick = { selectedMonthKey = null },
                                    modifier = Modifier.size(28.dp).testTag("bills_month_filter_clear"),
                                ) {
                                    Icon(Icons.Filled.Close, contentDescription = "Clear month filter", modifier = Modifier.size(16.dp))
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.ArrowDropDown,
                                    contentDescription = "Choose month",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    DropdownMenu(
                        expanded = monthMenuExpanded,
                        onDismissRequest = { monthMenuExpanded = false },
                        modifier = Modifier.fillMaxWidth(0.75f).heightIn(max = 320.dp),
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "$allMonthsLabel (${allInvoices.size})",
                                    fontWeight = if (selectedMonthKey == null) FontWeight.Bold else FontWeight.Normal,
                                )
                            },
                            onClick = {
                                selectedMonthKey = null
                                monthMenuExpanded = false
                            },
                            modifier = Modifier.testTag("bills_month_option_all"),
                        )
                        if (monthOptions.isNotEmpty()) {
                            HorizontalDivider()
                        }
                        monthOptions.forEach { (monthKey, monthLabel, count) ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "$monthLabel ($count)",
                                        fontWeight = if (selectedMonthKey == monthKey) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                onClick = {
                                    selectedMonthKey = monthKey
                                    monthMenuExpanded = false
                                },
                            )
                        }
                    }
                }
            }

            // Date Range Filter Row (From Date / To Date)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DateFilterPill(
                    label = fromDateMillis?.let { "From: ${IndianGstCalculator.formatDateMillis(it)}" }
                        ?: stringResource(R.string.bills_date_from),
                    active = fromDateMillis != null,
                    onClick = { activeDatePicker = ActiveDatePicker.FROM },
                    modifier = Modifier.weight(1f).testTag("bills_date_from_button"),
                )
                DateFilterPill(
                    label = toDateMillis?.let { "To: ${IndianGstCalculator.formatDateMillis(it)}" }
                        ?: stringResource(R.string.bills_date_to),
                    active = toDateMillis != null,
                    onClick = { activeDatePicker = ActiveDatePicker.TO },
                    modifier = Modifier.weight(1f).testTag("bills_date_to_button"),
                )
                if (fromDateMillis != null || toDateMillis != null) {
                    IconButton(
                        onClick = {
                            fromDateMillis = null
                            toDateMillis = null
                        },
                        modifier = Modifier.testTag("bills_date_clear_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Clear date range",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Status / Type Filter Chips
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BillFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { selectedFilter = filter },
                        label = { Text(filter.label) },
                        modifier = Modifier.testTag("bill_filter_${filter.name.lowercase()}"),
                    )
                }
            }

            // Select All Bar (for Party-Wise Bulk PDF Export/Share)
            if (filtered.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (selectedInvoices.isNotEmpty()) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clickable {
                                    selectedInvoiceIds = if (allFilteredSelected) {
                                        emptySet()
                                    } else {
                                        filtered.map { it.id }.toSet()
                                    }
                                }
                                .padding(end = 8.dp),
                        ) {
                            Checkbox(
                                checked = allFilteredSelected,
                                onCheckedChange = { checked ->
                                    selectedInvoiceIds = if (checked) {
                                        filtered.map { it.id }.toSet()
                                    } else {
                                        emptySet()
                                    }
                                },
                                modifier = Modifier.testTag("bills_select_all_checkbox"),
                            )
                            Text(
                                text = if (selectedInvoices.isNotEmpty()) {
                                    "${selectedInvoices.size} of ${filtered.size} selected"
                                } else {
                                    "${stringResource(R.string.bills_select_all)} (${filtered.size})"
                                },
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (selectedInvoices.isNotEmpty()) {
                            TextButton(
                                onClick = { selectedInvoiceIds = emptySet() },
                                modifier = Modifier.testTag("bills_clear_selection_button"),
                            ) {
                                Text("Clear")
                            }
                        }
                    }
                }
            }
        }

        // Invoice List
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (invoicesState) {
                is UiState.Loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                is UiState.Error -> {
                    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(
                            text = invoicesState.message,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                is UiState.Success -> {
                    if (filtered.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                shape = RoundedCornerShape(18.dp),
                            ) {
                                Column(
                                    modifier = Modifier.padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.ReceiptLong,
                                        contentDescription = "Empty bills",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(40.dp),
                                    )
                                    Text(
                                        text = if (allInvoices.isEmpty()) "No Bills Recorded Yet" else "No Matching Bills",
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                    if (selectedParty != null || selectedMonthKey != null || fromDateMillis != null || toDateMillis != null || searchQuery.isNotBlank()) {
                                        TextButton(
                                            onClick = {
                                                selectedParty = null
                                                selectedMonthKey = null
                                                fromDateMillis = null
                                                toDateMillis = null
                                                searchQuery = ""
                                                selectedFilter = BillFilter.ALL
                                            },
                                        ) {
                                            Text("Reset All Filters")
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(onClick = onCreateSale) {
                                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.size(4.dp))
                                            Text("Sale Bill")
                                        }
                                        OutlinedButton(onClick = onCreatePurchase) {
                                            Text("Purchase Bill")
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                start = 12.dp,
                                end = 16.dp,
                                top = 2.dp,
                                bottom = if (selectedInvoices.isNotEmpty()) 16.dp else 96.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(filtered, key = { it.id }) { invoice ->
                                val isChecked = invoice.id in selectedInvoiceIds
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            selectedInvoiceIds = if (checked) {
                                                selectedInvoiceIds + invoice.id
                                            } else {
                                                selectedInvoiceIds - invoice.id
                                            }
                                        },
                                        modifier = Modifier.testTag("bill_checkbox_${invoice.invoiceNumber}"),
                                    )
                                    InvoiceSummaryCard(
                                        invoice = invoice,
                                        onClick = { onOpenInvoice(invoice) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Sticky Party-Wise Bulk PDF Export / Share Action Bar
        AnimatedVisibility(
            visible = selectedInvoices.isNotEmpty(),
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            Surface(
                tonalElevation = 8.dp,
                shadowElevation = 10.dp,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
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
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PictureAsPdf,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Column {
                                Text(
                                    text = "${selectedInvoices.size} bill(s) • $activePartyLabel",
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "Total: ${IndianGstCalculator.formatIndianCurrency(selectedTotal)}",
                                    style = MonoAmountStyle.copy(fontSize = MaterialTheme.typography.bodySmall.fontSize),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        if (exportingPdf) {
                            CircularProgressIndicator(
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = {
                                scope.launch {
                                    exportingPdf = true
                                    val result = withContext(Dispatchers.IO) {
                                        TaxInvoicePdfGenerator.generateAndShareBulkPdf(
                                            context = context,
                                            invoices = selectedInvoices,
                                            profile = profile,
                                            partyLabel = activePartyLabel,
                                            dateRangeLabel = dateRangeLabel,
                                            template = InvoiceTemplate.fromRaw(profile.invoiceTemplate),
                                        )
                                    }
                                    exportingPdf = false
                                    result.onFailure { err ->
                                        onShowMessage(err.localizedMessage ?: "Failed to generate bulk PDF")
                                    }
                                }
                            },
                            enabled = !exportingPdf,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1.05f).height(48.dp).testTag("bills_share_bulk_pdf_button"),
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Share PDF",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                val suggestedName = TaxInvoicePdfGenerator.defaultBulkPdfFileName(
                                    partyLabel = activePartyLabel,
                                    billCount = selectedInvoices.size,
                                )
                                saveBulkPdfLauncher.launch(suggestedName)
                            },
                            enabled = !exportingPdf,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1.05f).height(48.dp).testTag("bills_save_bulk_pdf_button"),
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Download",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        OutlinedButton(
                            onClick = { showBulkDeleteConfirm = true },
                            enabled = !exportingPdf,
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error,
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(0.9f).height(48.dp).testTag("bills_delete_selected_button"),
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.bills_delete_selected), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.bills_delete_selected),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    exportingPdf = true
                                    val result = withContext(Dispatchers.IO) {
                                        InvoiceCsvExporter.exportAndShareBulkCsv(
                                            context = context,
                                            invoices = selectedInvoices,
                                            profile = profile,
                                            partyLabel = activePartyLabel,
                                        )
                                    }
                                    exportingPdf = false
                                    result.onFailure { err ->
                                        onShowMessage(err.localizedMessage ?: "Failed to share CSV file")
                                    }
                                }
                            },
                            enabled = !exportingPdf,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("bills_share_bulk_csv_button"),
                        ) {
                            Icon(Icons.Filled.TableChart, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.bills_share_selected_csv),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                val suggestedCsv = InvoiceCsvExporter.defaultBulkCsvFileName(
                                    partyLabel = activePartyLabel,
                                    billCount = selectedInvoices.size,
                                )
                                saveBulkCsvLauncher.launch(suggestedCsv)
                            },
                            enabled = !exportingPdf,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f).height(48.dp).testTag("bills_save_bulk_csv_button"),
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.bills_save_selected_csv),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showBulkDeleteConfirm && selectedInvoices.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showBulkDeleteConfirm = false },
            title = { Text(stringResource(R.string.bills_delete_dialog_title)) },
            text = {
                Text(
                    text = "Delete ${selectedInvoices.size} selected bill(s) totaling ${IndianGstCalculator.formatIndianCurrency(selectedTotal)}? Inventory stock linked to these bills will also be reversed.",
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val toDelete = selectedInvoices.toList()
                        showBulkDeleteConfirm = false
                        selectedInvoiceIds = emptySet()
                        onDeleteInvoices(toDelete)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.testTag("bills_confirm_bulk_delete_button"),
                ) {
                    Text(stringResource(R.string.bills_delete_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    // Material 3 Date Picker Dialog for From / To Date Range Filter
    if (activeDatePicker != ActiveDatePicker.NONE) {
        val initialMillis = when (activeDatePicker) {
            ActiveDatePicker.FROM -> fromDateMillis
            ActiveDatePicker.TO -> toDateMillis
            ActiveDatePicker.NONE -> null
        }
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
        DatePickerDialog(
            onDismissRequest = { activeDatePicker = ActiveDatePicker.NONE },
            confirmButton = {
                TextButton(
                    onClick = {
                        val picked = datePickerState.selectedDateMillis?.let {
                            IndianGstCalculator.normalizeToUtcDayStart(it)
                        }
                        when (activeDatePicker) {
                            ActiveDatePicker.FROM -> {
                                fromDateMillis = picked
                                if (picked != null && toDateMillis != null && picked > toDateMillis!!) {
                                    toDateMillis = picked
                                }
                            }
                            ActiveDatePicker.TO -> {
                                toDateMillis = picked
                                if (picked != null && fromDateMillis != null && picked < fromDateMillis!!) {
                                    fromDateMillis = picked
                                }
                            }
                            ActiveDatePicker.NONE -> Unit
                        }
                        activeDatePicker = ActiveDatePicker.NONE
                    },
                ) {
                    Text("Apply")
                }
            },
            dismissButton = {
                TextButton(onClick = { activeDatePicker = ActiveDatePicker.NONE }) {
                    Text("Cancel")
                }
            },
        ) {
            DatePicker(state = datePickerState)
        }
    }
}

@Composable
private fun DateFilterPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (active) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            1.dp,
            if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.CalendarMonth,
                contentDescription = null,
                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

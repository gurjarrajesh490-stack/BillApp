package com.example.ui.components

import android.app.DatePickerDialog
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.ExpensePaymentMode
import com.example.model.Invoice
import com.example.model.LedgerDirection
import com.example.model.Party
import com.example.model.PartyLedgerPayment
import com.example.model.PartyLedgerSummary
import com.example.model.PartyType
import com.example.ui.theme.MonoAmountStyle
import com.example.ui.theme.MonoCodeStyle
import com.example.util.IndianGstCalculator
import com.example.util.MonthlyReportCalculator
import java.util.Calendar
import java.util.Locale

private enum class KhataFilter(val label: String) {
    ALL("All Parties"),
    DUE_ONLY("Pending Udhaar"),
    TO_PAY("To Pay Suppliers"),
}

@Composable
fun PartyKhataLedgerContent(
    parties: List<Party>,
    invoices: List<Invoice>,
    partyPayments: List<PartyLedgerPayment>,
    searchQuery: String,
    busy: Boolean,
    onRecordPayment: (PartyLedgerPayment, Invoice?, () -> Unit) -> Unit,
    onDeletePayment: (String) -> Unit,
) {
    var khataFilter by remember { mutableStateOf(KhataFilter.ALL) }
    var paymentTarget by remember { mutableStateOf<PartyLedgerSummary?>(null) }
    var historyTarget by remember { mutableStateOf<PartyLedgerSummary?>(null) }

    val allLedgers = remember(parties, invoices, partyPayments) {
        MonthlyReportCalculator.computePartyLedgers(
            parties = parties,
            invoices = invoices,
            partyPayments = partyPayments,
        )
    }

    val totalReceivable = remember(allLedgers) {
        IndianGstCalculator.round2(allLedgers.sumOf { it.pendingReceivable })
    }
    val totalPayable = remember(allLedgers) {
        IndianGstCalculator.round2(allLedgers.sumOf { it.pendingPayable })
    }

    val filteredLedgers = remember(allLedgers, searchQuery, khataFilter) {
        val q = searchQuery.trim().lowercase(Locale.US)
        allLedgers.filter { summary ->
            val matchesFilter = when (khataFilter) {
                KhataFilter.ALL -> true
                KhataFilter.DUE_ONLY -> summary.pendingReceivable > 0.01
                KhataFilter.TO_PAY -> summary.pendingPayable > 0.01
            }
            val matchesQuery = q.isEmpty() ||
                summary.partyName.lowercase(Locale.US).contains(q) ||
                summary.mobile.lowercase(Locale.US).contains(q)
            matchesFilter && matchesQuery
        }
    }

    Column(modifier = Modifier.fillMaxSize().testTag("party_khata_ledger_view")) {
        // Udhaar Summary KPI Banner
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.25f)),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "To Receive (Udhaar)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    Text(
                        text = "₹${IndianGstCalculator.formatIndianCurrency(totalReceivable)}",
                        style = MonoAmountStyle.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f)),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = "To Pay (Suppliers)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(
                        text = "₹${IndianGstCalculator.formatIndianCurrency(totalPayable)}",
                        style = MonoAmountStyle.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KhataFilter.entries.forEach { f ->
                FilterChip(
                    selected = khataFilter == f,
                    onClick = { khataFilter = f },
                    label = { Text(f.label) },
                    modifier = Modifier.testTag("khata_filter_${f.name.lowercase()}"),
                )
            }
        }

        if (filteredLedgers.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.AccountBalanceWallet,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp),
                    )
                    Text(
                        text = "No Khata Entries Found",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Create Sale or Purchase invoices to automatically track customer/supplier udhaar and record partial or full payments here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(filteredLedgers, key = { it.partyKey }) { summary ->
                    PartyKhataCard(
                        summary = summary,
                        onRecordPayment = { paymentTarget = summary },
                        onViewHistory = { historyTarget = summary },
                    )
                }
            }
        }
    }

    paymentTarget?.let { target ->
        RecordPartyPaymentDialog(
            summary = target,
            busy = busy,
            onDismiss = { paymentTarget = null },
            onSave = { payment, linkedInvoice ->
                onRecordPayment(payment, linkedInvoice) {
                    paymentTarget = null
                }
            },
        )
    }

    historyTarget?.let { target ->
        val freshSummary = allLedgers.firstOrNull { it.partyKey == target.partyKey } ?: target
        PartyLedgerHistoryDialog(
            summary = freshSummary,
            onDismiss = { historyTarget = null },
            onRecordPayment = {
                historyTarget = null
                paymentTarget = freshSummary
            },
            onDeletePayment = onDeletePayment,
        )
    }
}

@Composable
private fun PartyKhataCard(
    summary: PartyLedgerSummary,
    onRecordPayment: () -> Unit,
    onViewHistory: () -> Unit,
) {
    val hasReceivable = summary.pendingReceivable > 0.01
    val hasPayable = summary.pendingPayable > 0.01

    Card(
        modifier = Modifier.fillMaxWidth().testTag("khata_card_${summary.partyKey}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = summary.partyName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val typeLabel = when (summary.partyType) {
                        PartyType.BUYER -> "Customer"
                        PartyType.SUPPLIER -> "Supplier"
                        PartyType.BOTH -> "Customer & Supplier"
                    }
                    Text(
                        text = buildString {
                            append(typeLabel)
                            if (summary.mobile.isNotBlank()) append(" • ${summary.mobile}")
                            if (summary.unpaidBillCount > 0) append(" • ${summary.unpaidBillCount} unpaid")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    when {
                        hasReceivable -> {
                            Text(
                                text = "₹${IndianGstCalculator.formatIndianCurrency(summary.pendingReceivable)}",
                                style = MonoAmountStyle.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                            Text(
                                text = "Due to Receive",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                        hasPayable -> {
                            Text(
                                text = "₹${IndianGstCalculator.formatIndianCurrency(summary.pendingPayable)}",
                                style = MonoAmountStyle.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = "Due to Pay",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        else -> {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                            ) {
                                Text(
                                    text = "Settled",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (summary.totalSalesBilled > 0.0) {
                    Text(
                        text = "Billed: ₹${IndianGstCalculator.formatIndianCurrency(summary.totalSalesBilled)}  |  Recd: ₹${IndianGstCalculator.formatIndianCurrency(summary.totalReceivedFromCustomer)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (summary.totalPurchasesBilled > 0.0) {
                    Text(
                        text = "Purchased: ₹${IndianGstCalculator.formatIndianCurrency(summary.totalPurchasesBilled)}  |  Paid: ₹${IndianGstCalculator.formatIndianCurrency(summary.totalPaidToSupplier)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onRecordPayment,
                    modifier = Modifier.weight(1f).testTag("khata_record_payment_${summary.partyKey}"),
                ) {
                    Icon(Icons.Filled.Payments, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Record Payment", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onViewHistory,
                    modifier = Modifier.weight(1f).testTag("khata_history_${summary.partyKey}"),
                ) {
                    Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Ledger (${summary.transactions.size})", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun RecordPartyPaymentDialog(
    summary: PartyLedgerSummary,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (PartyLedgerPayment, Invoice?) -> Unit,
) {
    val context = LocalContext.current
    val defaultDirection = remember(summary) {
        if (summary.pendingPayable > summary.pendingReceivable && summary.partyType == PartyType.SUPPLIER) {
            LedgerDirection.PAID_OUT
        } else {
            LedgerDirection.RECEIVED
        }
    }
    var direction by remember(summary) { mutableStateOf(defaultDirection) }
    val suggestedAmount = remember(summary, direction) {
        if (direction == LedgerDirection.RECEIVED) summary.pendingReceivable else summary.pendingPayable
    }
    var amountText by remember(summary) {
        mutableStateOf(
            if (suggestedAmount > 0.0) {
                if (suggestedAmount % 1.0 == 0.0) suggestedAmount.toLong().toString()
                else String.format(Locale.US, "%.2f", suggestedAmount)
            } else {
                ""
            },
        )
    }
    var paymentMode by remember { mutableStateOf(ExpensePaymentMode.CASH) }
    var dateText by remember { mutableStateOf(IndianGstCalculator.todayFormatted()) }
    var selectedInvoice by remember(summary) { mutableStateOf(summary.unpaidInvoices.firstOrNull()) }
    var notes by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }

    val openDatePicker = {
        val cal = Calendar.getInstance()
        IndianGstCalculator.parseInvoiceDateMillis(dateText)?.let { cal.timeInMillis = it }
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                val picked = Calendar.getInstance().apply { set(year, month, dayOfMonth, 0, 0, 0) }
                dateText = IndianGstCalculator.formatDateMillis(picked.timeInMillis)
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH),
        ).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record Payment • ${summary.partyName}") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = direction == LedgerDirection.RECEIVED,
                        onClick = { direction = LedgerDirection.RECEIVED },
                        label = { Text("Received (In)") },
                        modifier = Modifier.testTag("khata_dir_received"),
                    )
                    FilterChip(
                        selected = direction == LedgerDirection.PAID_OUT,
                        onClick = { direction = LedgerDirection.PAID_OUT },
                        label = { Text("Paid Out") },
                        modifier = Modifier.testTag("khata_dir_paid_out"),
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = {
                            amountText = it
                            validationError = null
                        },
                        label = { Text("Amount (₹) *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("khata_payment_amount_input"),
                    )
                    OutlinedTextField(
                        value = dateText,
                        onValueChange = { dateText = it },
                        label = { Text("Date") },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(
                                onClick = openDatePicker,
                                modifier = Modifier.minimumInteractiveComponentSize(),
                            ) {
                                Icon(Icons.Filled.CalendarToday, contentDescription = "Pick date")
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }

                Text(
                    text = "Payment Mode",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExpensePaymentMode.entries.forEach { mode ->
                        FilterChip(
                            selected = paymentMode == mode,
                            onClick = { paymentMode = mode },
                            label = { Text(mode.label) },
                        )
                    }
                }

                if (summary.unpaidInvoices.isNotEmpty()) {
                    Text(
                        text = "Link to Unpaid Bill (Optional)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilterChip(
                            selected = selectedInvoice == null,
                            onClick = { selectedInvoice = null },
                            label = { Text("General Khata") },
                        )
                        summary.unpaidInvoices.forEach { inv ->
                            FilterChip(
                                selected = selectedInvoice?.id == inv.id,
                                onClick = {
                                    selectedInvoice = inv
                                    if (amountText.isBlank()) {
                                        amountText = IndianGstCalculator.round2(inv.grandTotal).toString()
                                    }
                                },
                                label = {
                                    Text("#${inv.invoiceNumber} (₹${IndianGstCalculator.formatIndianCurrency(inv.grandTotal, false)})")
                                },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes / Reference") },
                    placeholder = { Text("UPI Ref, cash receipt, partial settlement...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (validationError != null) {
                    Text(
                        text = validationError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !busy,
                onClick = {
                    val amt = amountText.trim().toDoubleOrNull() ?: 0.0
                    if (amt <= 0.0) {
                        validationError = "Please enter an amount greater than ₹0."
                    } else {
                        val payment = PartyLedgerPayment(
                            partyId = summary.partyId,
                            partyName = summary.partyName,
                            direction = direction.name,
                            amount = IndianGstCalculator.round2(amt),
                            paymentMode = paymentMode.name,
                            date = dateText.trim().ifBlank { IndianGstCalculator.todayFormatted() },
                            referenceInvoiceId = selectedInvoice?.id.orEmpty(),
                            referenceInvoiceNo = selectedInvoice?.invoiceNumber.orEmpty(),
                            notes = notes.trim(),
                        )
                        onSave(payment, selectedInvoice)
                    }
                },
                modifier = Modifier.testTag("save_khata_payment_button"),
            ) {
                Text("Save Payment")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun PartyLedgerHistoryDialog(
    summary: PartyLedgerSummary,
    onDismiss: () -> Unit,
    onRecordPayment: () -> Unit,
    onDeletePayment: (String) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(summary.partyName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = when {
                        summary.pendingReceivable > 0.01 ->
                            "Pending Udhaar: ₹${IndianGstCalculator.formatIndianCurrency(summary.pendingReceivable)}"
                        summary.pendingPayable > 0.01 ->
                            "Pending Payable: ₹${IndianGstCalculator.formatIndianCurrency(summary.pendingPayable)}"
                        else -> "Account Settled"
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (summary.pendingPayable > 0.01) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                )
            }
        },
        text = {
            if (summary.transactions.isEmpty()) {
                Text(
                    text = "No invoices or payments recorded for this party yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    summary.transactions.forEachIndexed { idx, tx ->
                        if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = tx.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = listOf(tx.date, tx.subtitle).filter { it.isNotBlank() }.joinToString(" • "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "₹${IndianGstCalculator.formatIndianCurrency(tx.amount)}",
                                    style = MonoCodeStyle.copy(fontWeight = FontWeight.Bold),
                                    color = if (tx.isPayment) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                                )
                                if (tx.isPayment && !tx.rawPaymentId.isNullOrBlank()) {
                                    IconButton(
                                        onClick = { onDeletePayment(tx.rawPaymentId) },
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = "Delete payment entry",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onRecordPayment) {
                Text("Record Payment")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

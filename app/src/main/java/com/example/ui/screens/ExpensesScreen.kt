package com.example.ui.screens

import android.app.DatePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HomeWork
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.ExpensePaymentMode
import com.example.model.UiState
import com.example.ui.theme.MonoAmountStyle
import com.example.ui.theme.MonoCodeStyle
import com.example.util.IndianGstCalculator
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpensesScreen(
    expensesState: UiState<List<Expense>>,
    busy: Boolean,
    onSaveExpense: (Expense, () -> Unit) -> Unit,
    onDeleteExpense: (String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    var showEditorDialog by remember { mutableStateOf(false) }
    var editingExpense by remember { mutableStateOf<Expense?>(null) }

    Scaffold(
        modifier = Modifier.fillMaxSize().testTag("expenses_screen"),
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
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("expenses_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.expenses_screen_title),
                        style = MaterialTheme.typography.titleLarge,
                    )
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    editingExpense = null
                    showEditorDialog = true
                },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text(stringResource(R.string.expenses_add_button)) },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.testTag("fab_add_expense"),
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            ExpensesManagerContent(
                expensesState = expensesState,
                busy = busy,
                periodLabel = null,
                onAddExpenseClick = {
                    editingExpense = null
                    showEditorDialog = true
                },
                onEditExpenseClick = { exp ->
                    editingExpense = exp
                    showEditorDialog = true
                },
                onDeleteExpense = onDeleteExpense,
                showInlineAddButton = false,
                modifier = Modifier.widthIn(max = 840.dp),
            )
        }
    }

    if (showEditorDialog) {
        ExpenseEditorDialog(
            initialExpense = editingExpense,
            busy = busy,
            onDismiss = { showEditorDialog = false },
            onSave = { expense ->
                onSaveExpense(expense) {
                    showEditorDialog = false
                }
            },
        )
    }
}

@Composable
fun ExpensesManagerContent(
    expensesState: UiState<List<Expense>>,
    busy: Boolean,
    periodLabel: String? = null,
    overrideExpenses: List<Expense>? = null,
    onAddExpenseClick: () -> Unit,
    onEditExpenseClick: (Expense) -> Unit,
    onDeleteExpense: (String) -> Unit,
    showInlineAddButton: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<ExpenseCategory?>(null) }
    var pendingDeleteExpense by remember { mutableStateOf<Expense?>(null) }

    val baseExpenses = overrideExpenses ?: (expensesState as? UiState.Success)?.data ?: emptyList()

    val filteredExpenses = remember(baseExpenses, searchQuery, selectedCategory) {
        val q = searchQuery.trim().lowercase(Locale.US)
        baseExpenses.filter { exp ->
            val catMatch = selectedCategory == null || ExpenseCategory.fromRaw(exp.category) == selectedCategory
            val queryMatch = q.isEmpty() ||
                exp.title.lowercase(Locale.US).contains(q) ||
                exp.notes.lowercase(Locale.US).contains(q) ||
                exp.paymentMode.lowercase(Locale.US).contains(q) ||
                ExpenseCategory.fromRaw(exp.category).label.lowercase(Locale.US).contains(q)
            catMatch && queryMatch
        }
    }

    val totalAmount = remember(filteredExpenses) {
        IndianGstCalculator.round2(filteredExpenses.sumOf { it.amount })
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Summary Header Card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.48f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (periodLabel != null) {
                                "Operating Expenses • $periodLabel"
                            } else {
                                "Total Operating Expenses"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "₹${IndianGstCalculator.formatIndianCurrency(totalAmount)}",
                            style = MonoAmountStyle.copy(
                                fontSize = MaterialTheme.typography.headlineSmall.fontSize,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.error,
                        )
                        Text(
                            text = "${filteredExpenses.size} entr${if (filteredExpenses.size == 1) "y" else "ies"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (showInlineAddButton) {
                        Button(
                            onClick = onAddExpenseClick,
                            enabled = !busy,
                            modifier = Modifier.testTag("inline_add_expense_button"),
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Expense")
                        }
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search expenses by title, category, notes...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "Search expenses") },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.minimumInteractiveComponentSize(),
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("expenses_search_input"),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectedCategory == null,
                    onClick = { selectedCategory = null },
                    label = { Text("All (${baseExpenses.size})") },
                    modifier = Modifier.testTag("expense_filter_all"),
                )
                ExpenseCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = if (selectedCategory == cat) null else cat },
                        leadingIcon = {
                            Icon(
                                imageVector = expenseCategoryIcon(cat),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text(cat.label) },
                        modifier = Modifier.testTag("expense_filter_${cat.name.lowercase()}"),
                    )
                }
            }
        }

        when {
            overrideExpenses == null && expensesState is UiState.Loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            overrideExpenses == null && expensesState is UiState.Error -> {
                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(expensesState.message, color = MaterialTheme.colorScheme.error)
                }
            }

            filteredExpenses.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Receipt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp),
                        )
                        Text(
                            text = "No Expenses Logged",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Log Rent, Electricity, Salary, Transport, Packaging, or Maintenance to track accurate Net Profit & Loss.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(
                            onClick = onAddExpenseClick,
                            modifier = Modifier.testTag("empty_add_expense_button"),
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add First Expense")
                        }
                    }
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(filteredExpenses, key = { it.id.ifBlank { "${it.title}_${it.date}_${it.amount}" } }) { exp ->
                        ExpenseItemCard(
                            expense = exp,
                            onEdit = { onEditExpenseClick(exp) },
                            onDelete = { pendingDeleteExpense = exp },
                        )
                    }
                }
            }
        }
    }

    pendingDeleteExpense?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteExpense = null },
            title = { Text("Delete Expense?") },
            text = {
                Text("Remove \"${target.title}\" (₹${IndianGstCalculator.formatIndianCurrency(target.amount)}) from your expense records?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteExpense(target.id)
                        pendingDeleteExpense = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.testTag("confirm_delete_expense_button"),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteExpense = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun ExpenseItemCard(
    expense: Expense,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val category = ExpenseCategory.fromRaw(expense.category)
    val mode = ExpensePaymentMode.fromRaw(expense.paymentMode)

    Card(
        modifier = Modifier.fillMaxWidth().testTag("expense_card_${expense.id}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = expenseCategoryIcon(category),
                                contentDescription = category.label,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = expense.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = category.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text("•", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = expense.date.ifBlank { IndianGstCalculator.todayFormatted() },
                                style = MonoCodeStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "₹${IndianGstCalculator.formatIndianCurrency(expense.amount)}",
                        style = MonoAmountStyle.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.error,
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            if (expense.gstInput > 0.0 || expense.receiptRef.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (expense.gstInput > 0.0) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.7f),
                        ) {
                            Text(
                                text = "GST ITC: ₹${IndianGstCalculator.formatIndianCurrency(expense.gstInput)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                    if (expense.receiptRef.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Text(
                                text = "Ref: ${expense.receiptRef}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }
            }

            if (expense.notes.isNotBlank()) {
                Text(
                    text = expense.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onEdit,
                    modifier = Modifier.testTag("edit_expense_${expense.id}"),
                ) {
                    Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Edit")
                }
                TextButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("delete_expense_${expense.id}"),
                ) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Delete")
                }
            }
        }
    }
}

@Composable
fun ExpenseEditorDialog(
    initialExpense: Expense?,
    busy: Boolean,
    onDismiss: () -> Unit,
    onSave: (Expense) -> Unit,
) {
    val context = LocalContext.current
    var title by remember(initialExpense) { mutableStateOf(initialExpense?.title.orEmpty()) }
    var category by remember(initialExpense) {
        mutableStateOf(ExpenseCategory.fromRaw(initialExpense?.category))
    }
    var amountText by remember(initialExpense) {
        mutableStateOf(
            if (initialExpense != null && initialExpense.amount > 0.0) {
                if (initialExpense.amount % 1.0 == 0.0) initialExpense.amount.toLong().toString()
                else String.format(Locale.US, "%.2f", initialExpense.amount)
            } else {
                ""
            },
        )
    }
    var paymentMode by remember(initialExpense) {
        mutableStateOf(ExpensePaymentMode.fromRaw(initialExpense?.paymentMode))
    }
    var dateText by remember(initialExpense) {
        mutableStateOf(initialExpense?.date?.ifBlank { IndianGstCalculator.todayFormatted() } ?: IndianGstCalculator.todayFormatted())
    }
    var gstInputText by remember(initialExpense) {
        mutableStateOf(
            if (initialExpense != null && initialExpense.gstInput > 0.0) {
                if (initialExpense.gstInput % 1.0 == 0.0) initialExpense.gstInput.toLong().toString()
                else String.format(Locale.US, "%.2f", initialExpense.gstInput)
            } else {
                ""
            },
        )
    }
    var receiptRef by remember(initialExpense) { mutableStateOf(initialExpense?.receiptRef.orEmpty()) }
    var notes by remember(initialExpense) { mutableStateOf(initialExpense?.notes.orEmpty()) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val openDatePicker = {
        val cal = Calendar.getInstance()
        IndianGstCalculator.parseInvoiceDateMillis(dateText)?.let { cal.timeInMillis = it }
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                val picked = Calendar.getInstance().apply {
                    set(year, month, dayOfMonth, 0, 0, 0)
                }
                dateText = IndianGstCalculator.formatDateMillis(picked.timeInMillis)
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH),
        ).show()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initialExpense == null) "Add Operating Expense" else "Edit Operating Expense",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        validationError = null
                    },
                    label = { Text("Expense Title *") },
                    placeholder = { Text("e.g., Shop Rent, Electricity Bill, Staff Salary") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("expense_title_input"),
                )

                Text(
                    text = "Category",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ExpenseCategory.entries.forEach { cat ->
                        FilterChip(
                            selected = category == cat,
                            onClick = { category = cat },
                            label = { Text(cat.label) },
                            modifier = Modifier.testTag("expense_cat_${cat.name.lowercase()}"),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = amountText,
                        onValueChange = {
                            amountText = it
                            validationError = null
                        },
                        label = { Text("Amount (₹) *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("expense_amount_input"),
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
                        modifier = Modifier.weight(1f).testTag("expense_date_input"),
                    )
                }

                Text(
                    text = "Payment Mode",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ExpensePaymentMode.entries.forEach { mode ->
                        FilterChip(
                            selected = paymentMode == mode,
                            onClick = { paymentMode = mode },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("expense_mode_${mode.name.lowercase()}"),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = gstInputText,
                        onValueChange = { gstInputText = it },
                        label = { Text("GST Input (₹)") },
                        placeholder = { Text("0") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("expense_gst_input"),
                    )
                    OutlinedTextField(
                        value = receiptRef,
                        onValueChange = { receiptRef = it },
                        label = { Text("Receipt / Bill Ref") },
                        placeholder = { Text("Bill # or URL") },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f).testTag("expense_receipt_ref_input"),
                    )
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Notes (Optional)") },
                    placeholder = { Text("Payee name, remarks...") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth().testTag("expense_notes_input"),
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
                    val parsedAmt = amountText.trim().toDoubleOrNull() ?: 0.0
                    val parsedGstInput = (gstInputText.trim().toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0)
                    when {
                        title.trim().isBlank() -> validationError = "Please enter an expense title."
                        parsedAmt <= 0.0 -> validationError = "Please enter a valid amount greater than ₹0."
                        else -> {
                            onSave(
                                (initialExpense ?: Expense()).copy(
                                    title = title.trim(),
                                    category = category.name,
                                    amount = IndianGstCalculator.round2(parsedAmt),
                                    paymentMode = paymentMode.name,
                                    date = dateText.trim().ifBlank { IndianGstCalculator.todayFormatted() },
                                    gstInput = IndianGstCalculator.round2(parsedGstInput),
                                    receiptRef = receiptRef.trim().take(200),
                                    notes = notes.trim(),
                                ),
                            )
                        }
                    }
                },
                modifier = Modifier.testTag("save_expense_button"),
            ) {
                Text(if (initialExpense == null) "Save Expense" else "Update Expense")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

fun expenseCategoryIcon(category: ExpenseCategory): ImageVector = when (category) {
    ExpenseCategory.RENT -> Icons.Filled.HomeWork
    ExpenseCategory.ELECTRICITY -> Icons.Filled.Bolt
    ExpenseCategory.SALARY -> Icons.Filled.Groups
    ExpenseCategory.TRANSPORT -> Icons.Filled.LocalShipping
    ExpenseCategory.PACKAGING -> Icons.Filled.Inventory2
    ExpenseCategory.MAINTENANCE -> Icons.Filled.Build
    ExpenseCategory.OTHER -> Icons.Filled.Payments
}

package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BillType
import com.example.model.BusinessProfile
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.InvoiceLineItem
import com.example.model.PaymentStatus
import com.example.model.Party
import com.example.model.SavedShippingAddress
import com.example.model.SavedVehicle
import com.example.model.TaxType
import com.example.ui.components.AiSmartScanDialog
import com.example.ui.theme.MonoAmountStyle
import com.example.util.IndianGstCalculator
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvoiceEditorScreen(
    initialInvoice: Invoice?,
    defaultBillType: BillType,
    profile: BusinessProfile,
    inventory: List<InventoryItem>,
    parties: List<Party>,
    busy: Boolean,
    onBack: () -> Unit,
    onSave: (Invoice, Boolean) -> Unit,
    initialCustomer: Party? = null,
    onQuickAddCustomer: (Party) -> Unit = {},
    existingInvoices: List<Invoice> = emptyList(),
    aiSmartScanEnabled: Boolean = true,
    openAiScanOnStart: Boolean = false,
    onScanOrderImage: suspend (Uri, BillType) -> Result<Invoice> = { _, _ -> Result.failure(UnsupportedOperationException()) },
    onScanOrderText: suspend (String, BillType) -> Result<Invoice> = { _, _ -> Result.failure(UnsupportedOperationException()) },
    savedShippingAddresses: List<SavedShippingAddress> = emptyList(),
    savedVehicles: List<SavedVehicle> = emptyList(),
    onSaveShippingAddress: (SavedShippingAddress) -> Unit = {},
    onDeleteShippingAddress: (String) -> Unit = {},
    onSaveVehicle: (SavedVehicle) -> Unit = {},
    onDeleteVehicle: (String) -> Unit = {},
) {
    BackHandler(onBack = onBack)

    val isEdit = initialInvoice != null && initialInvoice.id.isNotBlank()
    var billType by remember {
        mutableStateOf(
            if (initialInvoice != null) BillType.fromRaw(initialInvoice.billType) else defaultBillType,
        )
    }
    val initialSuggestedInvNo = remember(initialInvoice, existingInvoices, profile, defaultBillType) {
        initialInvoice?.invoiceNumber?.takeIf { it.isNotBlank() }
            ?: IndianGstCalculator.suggestNextInvoiceNumber(
                existingInvoices = existingInvoices,
                billType = defaultBillType,
                profile = profile,
            )
    }

    var invoiceNumber by remember { mutableStateOf(initialSuggestedInvNo) }
    var hasManuallyEditedInvoiceNo by remember { mutableStateOf(isEdit) }
    var invoiceDate by remember { mutableStateOf(initialInvoice?.invoiceDate?.ifBlank { IndianGstCalculator.todayFormatted() } ?: IndianGstCalculator.todayFormatted()) }
    var paymentStatus by remember { mutableStateOf(PaymentStatus.fromRaw(initialInvoice?.paymentStatus)) }
    var paymentMode by remember { mutableStateOf(initialInvoice?.paymentMode ?: "Credit") }
    var ewayBillNumber by remember { mutableStateOf(initialInvoice?.ewayBillNumber ?: "") }
    var deliveryNote by remember { mutableStateOf(initialInvoice?.deliveryNote ?: "") }
    var vehicleNumber by remember { mutableStateOf(initialInvoice?.vehicleNumber ?: "") }

    // Buyer (Bill To) — prefilled from initialInvoice or selected initialCustomer
    var buyerName by remember { mutableStateOf(initialInvoice?.buyerName ?: initialCustomer?.name ?: "") }
    var buyerAddress by remember { mutableStateOf(initialInvoice?.buyerAddress ?: initialCustomer?.address ?: "") }
    var buyerCityPin by remember { mutableStateOf(initialInvoice?.buyerCityPin ?: initialCustomer?.cityPin ?: "") }
    var buyerGstin by remember { mutableStateOf(initialInvoice?.buyerGstin ?: initialCustomer?.gstin ?: "") }
    var buyerState by remember { mutableStateOf(initialInvoice?.buyerState ?: initialCustomer?.state ?: "") }
    var buyerMobile by remember { mutableStateOf(initialInvoice?.buyerMobile ?: initialCustomer?.mobile ?: "") }

    // Consignee (Ship To) — "Same as Billing Address" checked by default unless separate shipping address/name/state exists
    val initBillingCombined = listOf(buyerAddress, buyerCityPin).filter { it.isNotBlank() }.joinToString(", ")
    val initShipAddrRaw = initialInvoice?.consigneeAddress ?: initialCustomer?.consigneeAddress ?: ""
    val initShipNameRaw = initialInvoice?.consigneeName ?: initialCustomer?.consigneeName ?: ""
    val initShipStateRaw = initialInvoice?.consigneeState ?: initialCustomer?.consigneeState ?: ""
    val hasDistinctInitialShipping =
        (initShipNameRaw.isNotBlank() && !initShipNameRaw.trim().equals(buyerName.trim(), ignoreCase = true)) ||
            (initShipAddrRaw.isNotBlank() &&
                !initShipAddrRaw.trim().equals(initBillingCombined.trim(), ignoreCase = true) &&
                !initShipAddrRaw.trim().equals(buyerAddress.trim(), ignoreCase = true)) ||
            (initShipStateRaw.isNotBlank() && buyerState.isNotBlank() &&
                !IndianGstCalculator.cleanStateName(initShipStateRaw).equals(IndianGstCalculator.cleanStateName(buyerState, buyerGstin), ignoreCase = true))

    var sameAsBillingAddress by remember { mutableStateOf(!hasDistinctInitialShipping) }
    var consigneeName by remember { mutableStateOf(initShipNameRaw) }
    var consigneeAddress by remember { mutableStateOf(initShipAddrRaw) }
    var consigneeState by remember { mutableStateOf(initShipStateRaw) }
    var hasEditedBuyer by remember { mutableStateOf(false) }
    var hasEditedShipping by remember { mutableStateOf(false) }

    // Dispatch Details
    var showDispatchFields by remember { mutableStateOf(false) }
    var buyerOrderNo by remember { mutableStateOf(initialInvoice?.buyerOrderNo ?: "") }
    var buyerOrderDate by remember { mutableStateOf(initialInvoice?.buyerOrderDate ?: "") }
    var dispatchDocNo by remember { mutableStateOf(initialInvoice?.dispatchDocNo ?: "") }
    var deliveryNoteDate by remember { mutableStateOf(initialInvoice?.deliveryNoteDate ?: "") }
    var dispatchedThrough by remember { mutableStateOf(initialInvoice?.dispatchedThrough ?: "") }
    var destination by remember { mutableStateOf(initialInvoice?.destination ?: "") }
    var termsOfDelivery by remember { mutableStateOf(initialInvoice?.termsOfDelivery ?: "") }
    var notes by remember { mutableStateOf(initialInvoice?.notes ?: "") }

    var taxType by remember {
        mutableStateOf(
            if (initialInvoice != null) TaxType.fromRaw(initialInvoice.taxType)
            else IndianGstCalculator.detectTaxType(profile.state, buyerState),
        )
    }
    var autoUpdateStock by remember { mutableStateOf(initialInvoice?.stockUpdated ?: true) }
    var items by remember { mutableStateOf(initialInvoice?.items ?: emptyList()) }

    var showPartyPicker by remember { mutableStateOf(false) }
    var showQuickAddCustomerDialog by remember { mutableStateOf(false) }
    var showShippingPicker by remember { mutableStateOf(false) }
    var showAddShippingDialog by remember { mutableStateOf(false) }
    var showVehiclePicker by remember { mutableStateOf(false) }
    var showAddVehicleDialog by remember { mutableStateOf(false) }
    var showAddItemDialog by remember { mutableStateOf(false) }
    var showAiSmartScanDialog by remember { mutableStateOf(openAiScanOnStart) }
    var aiScanBannerMessage by remember { mutableStateOf<String?>(null) }
    var editingItemIndex by remember { mutableStateOf<Int?>(null) }
    var validationError by remember { mutableStateOf<String?>(null) }

    val invoiceNumberValidation = remember(invoiceNumber, billType, existingInvoices, profile, initialInvoice?.id) {
        IndianGstCalculator.validateInvoiceNumberSequence(
            candidate = invoiceNumber,
            billType = billType,
            existingInvoices = existingInvoices,
            profile = profile,
            excludeInvoiceId = initialInvoice?.id.orEmpty(),
        )
    }
    val hasInvoiceNumberError = invoiceNumber.isNotBlank() && !invoiceNumberValidation.isValid

    val effectiveBillingAddress = remember(buyerAddress, buyerCityPin) {
        listOf(buyerAddress.trim(), buyerCityPin.trim()).filter { it.isNotBlank() }.distinct().joinToString(", ")
    }
    val hasExplicitConsigneeInput = consigneeName.isNotBlank() || consigneeAddress.isNotBlank() || consigneeState.isNotBlank()
    val preserveOriginalShippingOnEdit = isEdit && !hasEditedShipping && !hasEditedBuyer && initialInvoice != null

    val effectiveConsigneeName = when {
        preserveOriginalShippingOnEdit -> initialInvoice!!.consigneeName
        sameAsBillingAddress -> buyerName.trim()
        hasExplicitConsigneeInput -> consigneeName.trim()
        else -> buyerName.trim()
    }
    val effectiveConsigneeAddress = when {
        preserveOriginalShippingOnEdit -> initialInvoice!!.consigneeAddress
        sameAsBillingAddress -> effectiveBillingAddress
        hasExplicitConsigneeInput -> consigneeAddress.trim()
        else -> effectiveBillingAddress
    }
    val effectiveConsigneeState = when {
        preserveOriginalShippingOnEdit -> initialInvoice!!.consigneeState
        sameAsBillingAddress -> buyerState.trim().ifBlank { IndianGstCalculator.stateNameFromGstin(buyerGstin) }
        hasExplicitConsigneeInput -> consigneeState.trim()
        else -> buyerState.trim()
    }

    val liveCalculated = remember(
        invoiceNumber, invoiceDate, billType, paymentStatus, paymentMode, ewayBillNumber,
        deliveryNote, vehicleNumber, buyerName, buyerAddress, buyerCityPin, buyerGstin,
        buyerState, buyerMobile, effectiveConsigneeName, effectiveConsigneeAddress, effectiveConsigneeState,
        buyerOrderNo, buyerOrderDate, dispatchDocNo, deliveryNoteDate, dispatchedThrough,
        destination, termsOfDelivery, taxType, items, notes,
    ) {
        IndianGstCalculator.recalculateInvoice(
            Invoice(
                id = initialInvoice?.id ?: "",
                userId = initialInvoice?.userId ?: "",
                invoiceNumber = invoiceNumber.trim(),
                invoiceDate = invoiceDate.trim().ifBlank { IndianGstCalculator.todayFormatted() },
                billType = billType.name,
                paymentStatus = paymentStatus.name,
                paymentMode = paymentMode.trim(),
                source = initialInvoice?.source ?: "MANUAL",
                ewayBillNumber = ewayBillNumber.trim(),
                deliveryNote = deliveryNote.trim(),
                vehicleNumber = vehicleNumber.trim().uppercase(),
                buyerName = buyerName.trim(),
                buyerAddress = buyerAddress.trim(),
                buyerCityPin = buyerCityPin.trim(),
                buyerGstin = buyerGstin.trim().uppercase(),
                buyerState = buyerState.trim().ifBlank { IndianGstCalculator.stateNameFromGstin(buyerGstin) },
                buyerMobile = buyerMobile.trim(),
                consigneeName = effectiveConsigneeName,
                consigneeAddress = effectiveConsigneeAddress,
                consigneeState = effectiveConsigneeState,
                buyerOrderNo = buyerOrderNo.trim(),
                buyerOrderDate = buyerOrderDate.trim(),
                dispatchDocNo = dispatchDocNo.trim(),
                deliveryNoteDate = deliveryNoteDate.trim(),
                dispatchedThrough = dispatchedThrough.trim(),
                destination = destination.trim(),
                termsOfDelivery = termsOfDelivery.trim(),
                taxType = taxType.name,
                items = items,
                notes = notes.trim(),
            ),
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = if (isEdit) "Edit Bill #${initialInvoice?.invoiceNumber}"
                        else if (billType == BillType.SALE) "New GST Tax Invoice" else "New Purchase Bill",
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("editor_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 4.dp, shadowElevation = 6.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = "Grand Total",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = IndianGstCalculator.formatIndianCurrency(liveCalculated.grandTotal),
                            style = MonoAmountStyle,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Button(
                        onClick = {
                            when {
                                invoiceNumber.isBlank() -> validationError = "Enter an Invoice Number."
                                !invoiceNumberValidation.isValid -> {
                                    validationError = invoiceNumberValidation.errorMessage
                                        ?: "Invalid Invoice Number."
                                }
                                buyerName.isBlank() -> validationError = "Enter Buyer / Party Name."
                                items.isEmpty() -> validationError = "Add at least one goods line item."
                                else -> {
                                    validationError = null
                                    onSave(liveCalculated, autoUpdateStock)
                                }
                            }
                        },
                        enabled = !busy && invoiceNumberValidation.isValid,
                        modifier = Modifier.height(48.dp).testTag("save_invoice_button"),
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (busy) "Saving..." else "Save & Update Stock")
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (validationError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = validationError!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            if (aiSmartScanEnabled) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                    ),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = { showAiSmartScanDialog = true },
                            enabled = !busy,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("editor_ai_autofill_button"),
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.ai_scan_button_label))
                        }
                        Text(
                            text = aiScanBannerMessage
                                ?: "Scan a weighbridge/dharamkanta slip, old bill photo, or paste WhatsApp order text (English/Hindi/Hinglish).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Bill Type & Invoice Meta Card
            EditorSectionCard(
                title = "Invoice & Transport Details",
                trailingAction = {
                    TextButton(
                        onClick = { showVehiclePicker = true },
                        modifier = Modifier.testTag("select_vehicle_button"),
                    ) {
                        Icon(Icons.Filled.LocalShipping, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.vehicle_select_button))
                    }
                },
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BillType.entries.forEach { type ->
                        FilterChip(
                            selected = billType == type,
                            onClick = {
                                billType = type
                                if (!isEdit && !hasManuallyEditedInvoiceNo) {
                                    invoiceNumber = IndianGstCalculator.suggestNextInvoiceNumber(
                                        existingInvoices = existingInvoices,
                                        billType = type,
                                        profile = profile,
                                    )
                                }
                            },
                            label = { Text(if (type == BillType.SALE) "Sale Invoice (Stock Out)" else "Purchase Bill (Stock In)") },
                            modifier = Modifier.testTag("editor_type_${type.name.lowercase()}"),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = invoiceNumber,
                        onValueChange = {
                            invoiceNumber = it
                            hasManuallyEditedInvoiceNo = true
                            if (validationError?.contains("Invoice", ignoreCase = true) == true) {
                                validationError = null
                            }
                        },
                        label = { Text("Invoice No *") },
                        isError = hasInvoiceNumberError,
                        supportingText = {
                            when {
                                hasInvoiceNumberError -> {
                                    Text(
                                        text = invoiceNumberValidation.errorMessage
                                            ?: "Invalid invoice number",
                                    )
                                }
                                !isEdit && billType == BillType.SALE -> {
                                    val nextLabel = invoiceNumberValidation.expectedNextFormatted
                                    Text(
                                        if (invoiceNumberValidation.missingGapNumbers.isNotEmpty() &&
                                            invoiceNumber.trim() in invoiceNumberValidation.missingGapNumbers
                                        ) {
                                            "Filling missing bill # • Sequential"
                                        } else if (nextLabel != null) {
                                            "Sequential • Next #$nextLabel"
                                        } else {
                                            "Auto-next • Editable"
                                        },
                                    )
                                }
                                !isEdit -> {
                                    Text("Auto-next • Editable")
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("editor_invoice_no"),
                    )
                    OutlinedTextField(
                        value = invoiceDate,
                        onValueChange = { invoiceDate = it },
                        label = { Text("Dated (dd/MM/yyyy)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (billType == BillType.SALE &&
                    (invoiceNumberValidation.missingGapNumbers.isNotEmpty() || invoiceNumberValidation.isSkippedAhead)
                ) {
                    Surface(
                        color = if (invoiceNumberValidation.isSkippedAhead) {
                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("invoice_sequence_helper_banner"),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = if (invoiceNumberValidation.isSkippedAhead) {
                                    "Number skip blocked — valid bill # chunein:"
                                } else {
                                    "Beech ke chhoote hue bill # (1-tap mein bharein):"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (invoiceNumberValidation.isSkippedAhead) {
                                    MaterialTheme.colorScheme.onErrorContainer
                                } else {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                },
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                invoiceNumberValidation.missingGapNumbers.take(6).forEach { missingNo ->
                                    FilterChip(
                                        selected = invoiceNumber.trim().equals(missingNo, ignoreCase = true),
                                        onClick = {
                                            invoiceNumber = missingNo
                                            hasManuallyEditedInvoiceNo = true
                                            validationError = null
                                        },
                                        label = { Text("#$missingNo (Missing)") },
                                        modifier = Modifier.testTag("fill_missing_invoice_$missingNo"),
                                    )
                                }
                                invoiceNumberValidation.expectedNextFormatted?.let { nextSeq ->
                                    FilterChip(
                                        selected = invoiceNumber.trim().equals(nextSeq, ignoreCase = true),
                                        onClick = {
                                            invoiceNumber = nextSeq
                                            hasManuallyEditedInvoiceNo = true
                                            validationError = null
                                        },
                                        label = { Text("Next #$nextSeq") },
                                        modifier = Modifier.testTag("use_next_sequential_invoice"),
                                    )
                                }
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = vehicleNumber,
                        onValueChange = { vehicleNumber = it.uppercase() },
                        label = { Text("Vehicle Number") },
                        placeholder = { Text("RJ32GD0192") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("editor_vehicle_no"),
                    )
                    OutlinedTextField(
                        value = ewayBillNumber,
                        onValueChange = { ewayBillNumber = it },
                        label = { Text("E-Way Bill No.") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = paymentMode,
                        onValueChange = { paymentMode = it },
                        label = { Text("Mode/Terms of Payment") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = deliveryNote,
                        onValueChange = { deliveryNote = it },
                        label = { Text("Delivery Note") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Payment:", style = MaterialTheme.typography.labelMedium)
                    PaymentStatus.entries.forEach { st ->
                        FilterChip(
                            selected = paymentStatus == st,
                            onClick = { paymentStatus = st },
                            label = { Text(st.name) },
                        )
                    }
                }
            }

            // Buyer (Bill To) Card
            EditorSectionCard(
                title = if (billType == BillType.SALE) "Buyer / Customer (Bill To)" else "Supplier (Bill From)",
                trailingAction = {
                    TextButton(
                        onClick = { showPartyPicker = true },
                        modifier = Modifier.testTag("select_customer_button"),
                    ) {
                        Icon(Icons.Filled.People, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Select Customer")
                    }
                },
            ) {
                OutlinedTextField(
                    value = buyerName,
                    onValueChange = {
                        buyerName = it
                        hasEditedBuyer = true
                    },
                    label = { Text("Party / Buyer Name *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("editor_buyer_name"),
                )
                OutlinedTextField(
                    value = buyerAddress,
                    onValueChange = {
                        buyerAddress = it
                        hasEditedBuyer = true
                    },
                    label = { Text("Street Address") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = buyerCityPin,
                    onValueChange = {
                        buyerCityPin = it
                        hasEditedBuyer = true
                    },
                    label = { Text("City, State & PIN") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = buyerGstin,
                        onValueChange = { raw ->
                            val upper = raw.uppercase()
                            buyerGstin = upper
                            hasEditedBuyer = true
                            val derived = IndianGstCalculator.stateNameFromGstin(upper)
                            if (derived.isNotBlank()) {
                                buyerState = derived
                                taxType = IndianGstCalculator.detectTaxType(profile.state, derived)
                            }
                        },
                        label = { Text("Buyer GSTIN") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = buyerMobile,
                        onValueChange = {
                            buyerMobile = it
                            hasEditedBuyer = true
                        },
                        label = { Text("Mobile") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = buyerState,
                    onValueChange = {
                        buyerState = it
                        hasEditedBuyer = true
                        taxType = IndianGstCalculator.detectTaxType(profile.state, it)
                    },
                    label = { Text("Buyer State (auto-selects IGST / CGST+SGST)") },
                    placeholder = { Text("e.g., Uttar Pradesh or Rajasthan") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("editor_buyer_state"),
                )
            }

            // Consignee (Ship To) Card with "Same as Billing Address" Toggle & Saved Shipping Picker
            EditorSectionCard(
                title = "Shipped To / Consignee Address",
                trailingAction = {
                    TextButton(
                        onClick = { showShippingPicker = true },
                        modifier = Modifier.testTag("select_shipping_button"),
                    ) {
                        Icon(Icons.Filled.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.shipping_select_button))
                    }
                },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            sameAsBillingAddress = !sameAsBillingAddress
                            hasEditedShipping = true
                            if (!sameAsBillingAddress && consigneeName.isBlank() && consigneeAddress.isBlank()) {
                                consigneeName = buyerName
                                consigneeAddress = effectiveBillingAddress
                                consigneeState = buyerState
                            }
                        }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        Checkbox(
                            checked = sameAsBillingAddress,
                            onCheckedChange = { checked ->
                                sameAsBillingAddress = checked
                                hasEditedShipping = true
                                if (!checked && consigneeName.isBlank() && consigneeAddress.isBlank()) {
                                    consigneeName = buyerName
                                    consigneeAddress = effectiveBillingAddress
                                    consigneeState = buyerState
                                }
                            },
                            modifier = Modifier.testTag("editor_same_as_billing_checkbox"),
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.shipping_same_as_billing),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (sameAsBillingAddress) {
                                    "Auto-filled from Billing Address"
                                } else {
                                    "Separate Consignee / Ship To Address"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = !sameAsBillingAddress) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = consigneeName,
                            onValueChange = {
                                consigneeName = it
                                hasEditedShipping = true
                            },
                            label = { Text("Consignee / Site Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("editor_consignee_name"),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(
                                value = consigneeAddress,
                                onValueChange = {
                                    consigneeAddress = it
                                    hasEditedShipping = true
                                },
                                label = { Text("Ship To Address / City") },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("editor_consignee_address"),
                            )
                            OutlinedTextField(
                                value = consigneeState,
                                onValueChange = {
                                    consigneeState = it
                                    hasEditedShipping = true
                                },
                                label = { Text("Ship State") },
                                singleLine = true,
                                modifier = Modifier.weight(1f).testTag("editor_consignee_state"),
                            )
                        }
                    }
                }
            }

            // Optional Dispatch Details Accordion
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDispatchFields = !showDispatchFields },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Dispatch & Order Details (Optional)", style = MaterialTheme.typography.titleSmall)
                        Icon(
                            imageVector = if (showDispatchFields) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = "Toggle dispatch fields",
                        )
                    }
                    AnimatedVisibility(visible = showDispatchFields) {
                        Column(
                            modifier = Modifier.padding(top = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(buyerOrderNo, { buyerOrderNo = it }, label = { Text("Buyer's Order No.") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(buyerOrderDate, { buyerOrderDate = it }, label = { Text("Order Date") }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(dispatchDocNo, { dispatchDocNo = it }, label = { Text("Dispatched Doc No.") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(deliveryNoteDate, { deliveryNoteDate = it }, label = { Text("Delivery Note Date") }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(dispatchedThrough, { dispatchedThrough = it }, label = { Text("Dispatched Through") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(destination, { destination = it }, label = { Text("Destination") }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            OutlinedTextField(termsOfDelivery, { termsOfDelivery = it }, label = { Text("Terms of Delivery") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(notes, { notes = it }, label = { Text("Internal Notes") }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            // Goods Line Items Card
            EditorSectionCard(
                title = "Description of Goods (${items.size})",
                trailingAction = {
                    Button(
                        onClick = {
                            editingItemIndex = null
                            showAddItemDialog = true
                        },
                        modifier = Modifier.testTag("add_line_item_button"),
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add Item")
                    }
                },
            ) {
                if (items.isEmpty()) {
                    Text(
                        text = "Tap 'Add Item' to pick from Inventory (with live stock) or enter goods manually.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    items.forEachIndexed { idx, line ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    editingItemIndex = idx
                                    showAddItemDialog = true
                                },
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${idx + 1}. ${line.description}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "HSN: ${line.hsnSac.ifBlank { "-" }} • ${IndianGstCalculator.formatQty(line.quantity)} ${line.unit} × ₹${IndianGstCalculator.formatIndianCurrency(line.rate, false)} • GST ${line.gstRate.toInt()}%",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = IndianGstCalculator.formatIndianCurrency(line.taxableAmount),
                                        style = MonoAmountStyle.copy(fontSize = MaterialTheme.typography.titleSmall.fontSize),
                                    )
                                    IconButton(
                                        onClick = { items = items.filterIndexed { i, _ -> i != idx } },
                                        modifier = Modifier.size(32.dp),
                                    ) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = "Remove item",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // GST Mode, Live Totals & Automatic Stock Sync Card
            EditorSectionCard(title = "GST Summary & Automatic Stock Update") {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TaxType.entries.forEach { t ->
                        FilterChip(
                            selected = taxType == t,
                            onClick = { taxType = t },
                            label = {
                                Text(
                                    when (t) {
                                        TaxType.IGST -> "IGST (Inter-State)"
                                        TaxType.CGST_SGST -> "CGST + SGST"
                                        TaxType.EXEMPT -> "Exempt (0%)"
                                    },
                                )
                            },
                        )
                    }
                }

                SummaryRow("Total Qty", IndianGstCalculator.formatQtyFixed3(liveCalculated.totalQty))
                SummaryRow("Taxable Value", IndianGstCalculator.formatIndianCurrency(liveCalculated.taxableValue))
                when (taxType) {
                    TaxType.IGST -> SummaryRow("IGST", IndianGstCalculator.formatIndianCurrency(liveCalculated.igstAmount))
                    TaxType.CGST_SGST -> {
                        SummaryRow("CGST", IndianGstCalculator.formatIndianCurrency(liveCalculated.cgstAmount))
                        SummaryRow("SGST", IndianGstCalculator.formatIndianCurrency(liveCalculated.sgstAmount))
                    }
                    TaxType.EXEMPT -> SummaryRow("GST", "₹0.00")
                }
                SummaryRow("Round Off", IndianGstCalculator.formatIndianCurrency(liveCalculated.roundOff))
                HorizontalDivider()
                SummaryRow(
                    label = "Grand Total",
                    value = IndianGstCalculator.formatIndianCurrency(liveCalculated.grandTotal),
                    bold = true,
                )
                Text(
                    text = liveCalculated.amountInWords,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-Update Inventory Stock", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = if (billType == BillType.SALE) {
                                "Automatically deducts billed quantities from Inventory & records Stock Ledger."
                            } else {
                                "Automatically adds purchased quantities into Inventory & records Stock Ledger."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = autoUpdateStock,
                        onCheckedChange = { autoUpdateStock = it },
                        modifier = Modifier.testTag("editor_auto_stock_switch"),
                    )
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (showPartyPicker) {
        var pickerQuery by remember { mutableStateOf("") }
        val filteredParties = remember(parties, pickerQuery) {
            val q = pickerQuery.trim().lowercase()
            if (q.isEmpty()) parties
            else parties.filter { p ->
                p.name.lowercase().contains(q) ||
                    p.gstin.lowercase().contains(q) ||
                    p.mobile.lowercase().contains(q) ||
                    p.address.lowercase().contains(q)
            }
        }
        AlertDialog(
            onDismissRequest = { showPartyPicker = false },
            title = { Text("Select Customer") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = pickerQuery,
                        onValueChange = { pickerQuery = it },
                        placeholder = { Text("Search name, GSTIN, or phone...") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("customer_picker_search"),
                    )

                    if (filteredParties.isEmpty()) {
                        Text(
                            text = if (parties.isEmpty()) {
                                "No saved customers yet. Tap \"Add Customer\" below to create and select one."
                            } else {
                                "No matching customers found."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    } else {
                        filteredParties.forEach { party ->
                            val addrSummary = listOf(party.address, party.cityPin, party.state)
                                .filter { it.isNotBlank() }
                                .joinToString(", ")
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        buyerName = party.name
                                        buyerAddress = party.address
                                        buyerCityPin = party.cityPin
                                        buyerGstin = party.gstin
                                        buyerState = party.state
                                        buyerMobile = party.mobile
                                        hasEditedBuyer = true
                                        if (party.consigneeName.isNotBlank() || party.consigneeAddress.isNotBlank()) {
                                            sameAsBillingAddress = false
                                            hasEditedShipping = true
                                            consigneeName = party.consigneeName
                                            consigneeAddress = party.consigneeAddress
                                            consigneeState = party.consigneeState
                                        }
                                        taxType = IndianGstCalculator.detectTaxType(profile.state, party.state)
                                        showPartyPicker = false
                                    }
                                    .testTag("pick_customer_item_${party.id}"),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = party.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    val meta = listOf(
                                        party.gstin.takeIf { it.isNotBlank() }?.let { "GSTIN: $it" },
                                        party.mobile.takeIf { it.isNotBlank() },
                                    ).filterNotNull().joinToString(" • ")
                                    if (meta.isNotBlank()) {
                                        Text(
                                            text = meta,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    if (addrSummary.isNotBlank()) {
                                        Text(
                                            text = addrSummary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPartyPicker = false
                        showQuickAddCustomerDialog = true
                    },
                    modifier = Modifier.testTag("picker_add_new_customer_button"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Customer")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPartyPicker = false }) { Text("Close") }
            },
        )
    }

    if (showQuickAddCustomerDialog) {
        CustomerEditorDialog(
            initial = null,
            onDismiss = { showQuickAddCustomerDialog = false },
            onSave = { newCustomer ->
                showQuickAddCustomerDialog = false
                onQuickAddCustomer(newCustomer)
                buyerName = newCustomer.name
                buyerAddress = newCustomer.address
                buyerCityPin = newCustomer.cityPin
                buyerGstin = newCustomer.gstin
                buyerState = newCustomer.state
                buyerMobile = newCustomer.mobile
                hasEditedBuyer = true
                if (newCustomer.consigneeName.isNotBlank() || newCustomer.consigneeAddress.isNotBlank()) {
                    sameAsBillingAddress = false
                    hasEditedShipping = true
                    consigneeName = newCustomer.consigneeName
                    consigneeAddress = newCustomer.consigneeAddress
                    consigneeState = newCustomer.consigneeState
                }
                taxType = IndianGstCalculator.detectTaxType(profile.state, newCustomer.state)
            },
        )
    }

    if (showShippingPicker) {
        var shipQuery by remember { mutableStateOf("") }
        val combinedShipping = remember(savedShippingAddresses, existingInvoices, parties) {
            val map = linkedMapOf<String, Pair<SavedShippingAddress, Boolean>>()
            savedShippingAddresses.forEach { saved ->
                val key = "${saved.name.trim().lowercase(Locale.US)}|${saved.address.trim().lowercase(Locale.US)}"
                if (key != "|") map[key] = saved to true
            }
            parties.forEach { party ->
                if (party.consigneeName.isNotBlank() || party.consigneeAddress.isNotBlank()) {
                    val key = "${party.consigneeName.trim().lowercase(Locale.US)}|${party.consigneeAddress.trim().lowercase(Locale.US)}"
                    if (key !in map && key != "|") {
                        map[key] = SavedShippingAddress(
                            name = party.consigneeName.trim(),
                            address = party.consigneeAddress.trim(),
                            state = party.consigneeState.trim(),
                        ) to false
                    }
                }
            }
            existingInvoices.forEach { inv ->
                val cName = inv.consigneeName.trim()
                val cAddr = inv.consigneeAddress.trim()
                val bCombined = listOf(inv.buyerAddress.trim(), inv.buyerCityPin.trim()).filter { it.isNotBlank() }.joinToString(", ")
                val isDistinct = (cName.isNotBlank() && !cName.equals(inv.buyerName.trim(), ignoreCase = true)) ||
                    (cAddr.isNotBlank() && !cAddr.equals(bCombined, ignoreCase = true) && !cAddr.equals(inv.buyerAddress.trim(), ignoreCase = true))
                if (isDistinct) {
                    val key = "${cName.lowercase(Locale.US)}|${cAddr.lowercase(Locale.US)}"
                    if (key !in map && key != "|") {
                        map[key] = SavedShippingAddress(
                            name = cName,
                            address = cAddr,
                            state = inv.consigneeState.trim(),
                        ) to false
                    }
                }
            }
            map.values.toList()
        }
        val filteredShipping = remember(combinedShipping, shipQuery) {
            val q = shipQuery.trim().lowercase(Locale.US)
            if (q.isEmpty()) combinedShipping
            else combinedShipping.filter { (addr, _) ->
                addr.name.lowercase(Locale.US).contains(q) ||
                    addr.address.lowercase(Locale.US).contains(q) ||
                    addr.state.lowercase(Locale.US).contains(q)
            }
        }
        AlertDialog(
            onDismissRequest = { showShippingPicker = false },
            title = { Text("Select Shipping Address") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = shipQuery,
                        onValueChange = { shipQuery = it },
                        placeholder = { Text("Search consignee, site, city...") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("shipping_picker_search"),
                    )
                    if (filteredShipping.isEmpty()) {
                        Text(
                            text = "No saved shipping addresses yet. Tap \"Add Shipping\" below to save & select one.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    } else {
                        filteredShipping.forEach { (item, isSavedExplicitly) ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        sameAsBillingAddress = false
                                        hasEditedShipping = true
                                        consigneeName = item.name
                                        consigneeAddress = item.address
                                        consigneeState = item.state
                                        showShippingPicker = false
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = item.name.ifBlank { item.address },
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        val sub = listOf(item.address.takeIf { item.name.isNotBlank() }, item.state)
                                            .filterNotNull()
                                            .filter { it.isNotBlank() }
                                            .joinToString(" • ")
                                        if (sub.isNotBlank()) {
                                            Text(
                                                text = sub,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    if (isSavedExplicitly && item.id.isNotBlank()) {
                                        IconButton(
                                            onClick = { onDeleteShippingAddress(item.id) },
                                            modifier = Modifier.size(32.dp),
                                        ) {
                                            Icon(
                                                Icons.Filled.Delete,
                                                contentDescription = "Remove saved shipping address",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp),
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
                Button(
                    onClick = {
                        showShippingPicker = false
                        showAddShippingDialog = true
                    },
                    modifier = Modifier.testTag("picker_add_new_shipping_button"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.shipping_add_button))
                }
            },
            dismissButton = {
                TextButton(onClick = { showShippingPicker = false }) { Text("Close") }
            },
        )
    }

    if (showAddShippingDialog) {
        var newShipName by remember { mutableStateOf("") }
        var newShipAddr by remember { mutableStateOf("") }
        var newShipState by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddShippingDialog = false },
            title = { Text("Add Shipping Address") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newShipName,
                        onValueChange = { newShipName = it },
                        label = { Text("Consignee / Site Name *") },
                        placeholder = { Text("e.g., Technocraft Ventures Limited, Kotputli") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("new_shipping_name_input"),
                    )
                    OutlinedTextField(
                        value = newShipAddr,
                        onValueChange = { newShipAddr = it },
                        label = { Text("Address / City") },
                        placeholder = { Text("Optional site address or city") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("new_shipping_addr_input"),
                    )
                    OutlinedTextField(
                        value = newShipState,
                        onValueChange = { newShipState = it },
                        label = { Text("State") },
                        placeholder = { Text("e.g., Rajasthan") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("new_shipping_state_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newShipName.isNotBlank() || newShipAddr.isNotBlank()) {
                            val entry = SavedShippingAddress(
                                name = newShipName.trim(),
                                address = newShipAddr.trim(),
                                state = newShipState.trim(),
                            )
                            onSaveShippingAddress(entry)
                            sameAsBillingAddress = false
                            hasEditedShipping = true
                            consigneeName = entry.name
                            consigneeAddress = entry.address
                            consigneeState = entry.state
                            showAddShippingDialog = false
                        }
                    },
                    modifier = Modifier.testTag("confirm_add_shipping_button"),
                ) {
                    Text("Save & Use")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddShippingDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showVehiclePicker) {
        var vehicleQuery by remember { mutableStateOf("") }
        val combinedVehicles = remember(savedVehicles, existingInvoices) {
            val map = linkedMapOf<String, Pair<SavedVehicle, Boolean>>()
            savedVehicles.forEach { v ->
                val key = v.vehicleNumber.trim().uppercase(Locale.US)
                if (key.isNotBlank()) map[key] = v to true
            }
            existingInvoices.forEach { inv ->
                val vNo = inv.vehicleNumber.trim().uppercase(Locale.US)
                if (vNo.isNotBlank() && vNo !in map) {
                    map[vNo] = SavedVehicle(vehicleNumber = vNo, driverOrNote = "Used in Bill #${inv.invoiceNumber}") to false
                }
            }
            map.values.toList()
        }
        val filteredVehicles = remember(combinedVehicles, vehicleQuery) {
            val q = vehicleQuery.trim().lowercase(Locale.US)
            if (q.isEmpty()) combinedVehicles
            else combinedVehicles.filter { (v, _) ->
                v.vehicleNumber.lowercase(Locale.US).contains(q) ||
                    v.driverOrNote.lowercase(Locale.US).contains(q)
            }
        }
        AlertDialog(
            onDismissRequest = { showVehiclePicker = false },
            title = { Text("Select Vehicle / Gadi") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = vehicleQuery,
                        onValueChange = { vehicleQuery = it },
                        placeholder = { Text("Search gadi number or driver...") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("vehicle_picker_search"),
                    )
                    if (filteredVehicles.isEmpty()) {
                        Text(
                            text = "No saved gadi numbers yet. Tap \"Add Gadi\" below to save & select one.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    } else {
                        filteredVehicles.forEach { (v, isSavedExplicitly) ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        vehicleNumber = v.vehicleNumber
                                        showVehiclePicker = false
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = v.vehicleNumber,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        if (v.driverOrNote.isNotBlank()) {
                                            Text(
                                                text = v.driverOrNote,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    if (isSavedExplicitly && v.id.isNotBlank()) {
                                        IconButton(
                                            onClick = { onDeleteVehicle(v.id) },
                                            modifier = Modifier.size(32.dp),
                                        ) {
                                            Icon(
                                                Icons.Filled.Delete,
                                                contentDescription = "Remove saved vehicle",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp),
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
                Button(
                    onClick = {
                        showVehiclePicker = false
                        showAddVehicleDialog = true
                    },
                    modifier = Modifier.testTag("picker_add_new_vehicle_button"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.vehicle_add_button))
                }
            },
            dismissButton = {
                TextButton(onClick = { showVehiclePicker = false }) { Text("Close") }
            },
        )
    }

    if (showAddVehicleDialog) {
        var newVehicleNo by remember { mutableStateOf("") }
        var newDriverNote by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddVehicleDialog = false },
            title = { Text("Add Vehicle / Gadi") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newVehicleNo,
                        onValueChange = { newVehicleNo = it.uppercase(Locale.US) },
                        label = { Text("Vehicle / Gadi Number *") },
                        placeholder = { Text("e.g., RJ32GD0192") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("new_vehicle_no_input"),
                    )
                    OutlinedTextField(
                        value = newDriverNote,
                        onValueChange = { newDriverNote = it },
                        label = { Text("Driver Name / Transport Note (Optional)") },
                        placeholder = { Text("e.g., Dumper / Ramesh Driver") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("new_vehicle_note_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clean = newVehicleNo.trim().uppercase(Locale.US).replace(" ", "")
                        if (clean.isNotBlank()) {
                            onSaveVehicle(SavedVehicle(vehicleNumber = clean, driverOrNote = newDriverNote.trim()))
                            vehicleNumber = clean
                            showAddVehicleDialog = false
                        }
                    },
                    modifier = Modifier.testTag("confirm_add_vehicle_button"),
                ) {
                    Text("Save & Use")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddVehicleDialog = false }) { Text("Cancel") }
            },
        )
    }

    if (showAddItemDialog) {
        LineItemDialog(
            initial = editingItemIndex?.let { items.getOrNull(it) },
            inventory = inventory,
            billType = billType,
            taxType = taxType,
            onDismiss = { showAddItemDialog = false },
            onSave = { line ->
                val computed = IndianGstCalculator.computeLineItem(line, taxType)
                items = if (editingItemIndex != null) {
                    items.mapIndexed { idx, old -> if (idx == editingItemIndex) computed else old }
                } else {
                    items + computed
                }
                showAddItemDialog = false
            },
        )
    }

    if (showAiSmartScanDialog) {
        AiSmartScanDialog(
            onDismiss = { showAiSmartScanDialog = false },
            onScanImage = { uri -> onScanOrderImage(uri, billType) },
            onScanText = { text -> onScanOrderText(text, billType) },
            onExtracted = { scanned ->
                if (scanned.invoiceDate.isNotBlank()) invoiceDate = scanned.invoiceDate
                if (scanned.vehicleNumber.isNotBlank()) vehicleNumber = scanned.vehicleNumber
                if (scanned.ewayBillNumber.isNotBlank()) ewayBillNumber = scanned.ewayBillNumber
                if (scanned.deliveryNote.isNotBlank()) deliveryNote = scanned.deliveryNote
                if (scanned.paymentMode.isNotBlank()) paymentMode = scanned.paymentMode
                if (scanned.buyerOrderNo.isNotBlank()) buyerOrderNo = scanned.buyerOrderNo
                if (scanned.buyerOrderDate.isNotBlank()) buyerOrderDate = scanned.buyerOrderDate
                if (scanned.dispatchDocNo.isNotBlank()) dispatchDocNo = scanned.dispatchDocNo
                if (scanned.deliveryNoteDate.isNotBlank()) deliveryNoteDate = scanned.deliveryNoteDate
                if (scanned.dispatchedThrough.isNotBlank()) dispatchedThrough = scanned.dispatchedThrough
                if (scanned.destination.isNotBlank()) destination = scanned.destination
                if (scanned.termsOfDelivery.isNotBlank()) termsOfDelivery = scanned.termsOfDelivery

                if (scanned.buyerName.isNotBlank() && !scanned.buyerName.equals("Scanned Party", ignoreCase = true)) {
                    buyerName = scanned.buyerName
                }
                if (scanned.buyerAddress.isNotBlank()) buyerAddress = scanned.buyerAddress
                if (scanned.buyerCityPin.isNotBlank()) buyerCityPin = scanned.buyerCityPin

                // Strictly reject Seller's own GSTIN if ever returned for Buyer
                val sellerGstinClean = profile.gstin.trim().uppercase()
                val scannedBuyerGstin = scanned.buyerGstin.trim().uppercase()
                val safeBuyerGstin = if (sellerGstinClean.isNotBlank() && scannedBuyerGstin == sellerGstinClean) {
                    ""
                } else {
                    scannedBuyerGstin
                }
                if (safeBuyerGstin.isNotBlank()) buyerGstin = safeBuyerGstin
                if (scanned.buyerMobile.isNotBlank()) buyerMobile = scanned.buyerMobile

                // Derive Buyer State directly from first 2 digits of Buyer GSTIN first, then fallback to scanned state
                val resolvedState = IndianGstCalculator.stateNameFromGstin(safeBuyerGstin)
                    .ifBlank { IndianGstCalculator.cleanStateName(scanned.buyerState, safeBuyerGstin) }
                if (resolvedState.isNotBlank()) {
                    buyerState = resolvedState
                    taxType = IndianGstCalculator.detectTaxType(profile.state, resolvedState)
                } else if (scanned.taxType.isNotBlank()) {
                    taxType = TaxType.fromRaw(scanned.taxType)
                }

                // Uncheck "Same as Billing Address" whenever a distinct Consignee (Ship To) exists;
                // only fall back to Billing Address when Consignee is genuinely blank.
                val scannedBilling = listOf(scanned.buyerAddress, scanned.buyerCityPin)
                    .filter { it.isNotBlank() }
                    .joinToString(", ")
                val hasDistinctShip =
                    (scanned.consigneeName.isNotBlank() &&
                        !scanned.consigneeName.trim().equals(scanned.buyerName.trim(), ignoreCase = true)) ||
                        (scanned.consigneeAddress.isNotBlank() &&
                            !scanned.consigneeAddress.trim().equals(scannedBilling.trim(), ignoreCase = true) &&
                            !scanned.consigneeAddress.trim().equals(scanned.buyerAddress.trim(), ignoreCase = true)) ||
                        (scanned.consigneeState.isNotBlank() && resolvedState.isNotBlank() &&
                            !IndianGstCalculator.cleanStateName(scanned.consigneeState)
                                .equals(IndianGstCalculator.cleanStateName(resolvedState, safeBuyerGstin), ignoreCase = true))

                if (hasDistinctShip) {
                    sameAsBillingAddress = false
                    hasEditedShipping = true
                    consigneeName = scanned.consigneeName.ifBlank { scanned.buyerName }
                    consigneeAddress = scanned.consigneeAddress
                    consigneeState = IndianGstCalculator.cleanStateName(scanned.consigneeState)
                        .ifBlank { resolvedState }
                } else {
                    sameAsBillingAddress = true
                    hasEditedShipping = true
                }
                hasEditedBuyer = true

                if (scanned.items.isNotEmpty()) {
                    val recomputed = scanned.items.map { IndianGstCalculator.computeLineItem(it, taxType) }
                    items = recomputed
                }
                aiScanBannerMessage = "✨ Auto-filled from AI scan! Review Party, Consignee, Weight (Ton), Rate & GST before saving."
                validationError = null
                showAiSmartScanDialog = false
            },
        )
    }
}

@Composable
private fun LineItemDialog(
    initial: InvoiceLineItem?,
    inventory: List<InventoryItem>,
    billType: BillType,
    taxType: TaxType,
    onDismiss: () -> Unit,
    onSave: (InvoiceLineItem) -> Unit,
) {
    var selectedInvId by remember { mutableStateOf(initial?.inventoryItemId ?: "") }
    var description by remember { mutableStateOf(initial?.description ?: "") }
    var hsnSac by remember { mutableStateOf(initial?.hsnSac ?: "") }
    var qtyText by remember { mutableStateOf(initial?.quantity?.takeIf { it > 0 }?.let { IndianGstCalculator.formatQty(it) } ?: "") }
    var unit by remember { mutableStateOf(initial?.unit?.ifBlank { "TON" } ?: "TON") }
    var rateText by remember { mutableStateOf(initial?.rate?.takeIf { it > 0 }?.toString() ?: "") }
    var gstText by remember { mutableStateOf((initial?.gstRate ?: 5.0).toInt().toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Goods / Item" else "Edit Line Item") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (inventory.isNotEmpty()) {
                    Text(
                        text = "Quick pick from Inventory:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        inventory.forEach { inv ->
                            FilterChip(
                                selected = selectedInvId == inv.id,
                                onClick = {
                                    selectedInvId = inv.id
                                    description = inv.name
                                    hsnSac = inv.hsnSac
                                    unit = inv.unit
                                    val defaultRate = if (billType == BillType.PURCHASE && inv.purchaseRate > 0) inv.purchaseRate else inv.saleRate
                                    rateText = if (defaultRate > 0) defaultRate.toString() else ""
                                    gstText = inv.gstRate.toInt().toString()
                                },
                                leadingIcon = { Icon(Icons.Filled.Inventory2, contentDescription = null, modifier = Modifier.size(14.dp)) },
                                label = { Text("${inv.name} (${IndianGstCalculator.formatQty(inv.currentStock)} ${inv.unit})") },
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description of Goods *") },
                    placeholder = { Text("e.g., 20mm Grit") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("line_item_desc"),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = hsnSac,
                        onValueChange = { hsnSac = it },
                        label = { Text("HSN/SAC") },
                        placeholder = { Text("251710") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it.uppercase() },
                        label = { Text("Unit (per)") },
                        placeholder = { Text("TON") },
                        singleLine = true,
                        modifier = Modifier.weight(0.8f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it },
                        label = { Text("Qty *") },
                        placeholder = { Text("43.995") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("line_item_qty"),
                    )
                    OutlinedTextField(
                        value = rateText,
                        onValueChange = { rateText = it },
                        label = { Text("Rate *") },
                        placeholder = { Text("730.00") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("line_item_rate"),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("GST %:", style = MaterialTheme.typography.labelMedium)
                    IndianGstCalculator.COMMON_GST_RATES.forEach { r ->
                        FilterChip(
                            selected = (gstText.toDoubleOrNull() ?: 0.0) == r,
                            onClick = { gstText = r.toInt().toString() },
                            label = { Text("${r.toInt()}%") },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val qty = IndianGstCalculator.parseDecimalNumber(qtyText)
                    val rate = IndianGstCalculator.parseDecimalNumber(rateText)
                    val gst = if (taxType == TaxType.EXEMPT) 0.0 else IndianGstCalculator.parseDecimalNumber(gstText)
                    if (description.isNotBlank() && qty > 0.0) {
                        onSave(
                            InvoiceLineItem(
                                inventoryItemId = selectedInvId,
                                description = description.trim(),
                                hsnSac = hsnSac.trim(),
                                quantity = qty,
                                rate = rate,
                                unit = unit.trim().uppercase().ifBlank { "TON" },
                                gstRate = gst,
                            ),
                        )
                    }
                },
                modifier = Modifier.testTag("confirm_line_item_button"),
            ) {
                Text("Add")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun EditorSectionCard(
    title: String,
    trailingAction: @Composable (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                trailingAction?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun SummaryRow(label: String, value: String, bold: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        )
        Text(
            text = value,
            style = if (bold) MonoAmountStyle else MaterialTheme.typography.bodyMedium,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

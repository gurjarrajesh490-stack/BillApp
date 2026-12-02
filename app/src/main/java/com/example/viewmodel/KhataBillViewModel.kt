package com.example.viewmodel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AiBillExtractor
import com.example.data.BillingDataStore
import com.example.model.BillType
import com.example.model.BulkBillDraft
import com.example.model.BusinessProfile
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.InvoiceTemplate
import com.example.model.Party
import com.example.model.PaymentStatus
import com.example.model.SavedShippingAddress
import com.example.model.SavedVehicle
import com.example.model.StockMovement
import com.example.model.UiState
import com.example.util.BackupRestoreManager
import com.example.util.BulkBillParser
import com.example.util.IndianGstCalculator
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.UUID
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class BulkUploadUiState(
    val queue: List<BulkBillDraft> = emptyList(),
    val processing: Boolean = false,
    val progressMessage: String = "",
    val errorMessage: String? = null,
    val defaultBillType: BillType = BillType.SALE,
    val autoUpdateStock: Boolean = true,
    val autoCreateMissingItems: Boolean = true,
)

class KhataBillViewModel(
    private val repository: BillingDataStore,
    private val aiBillExtractor: AiBillExtractor,
    private val currentUserId: String,
    appContext: Context? = null,
) : ViewModel() {

    private val prefs = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val profileState: StateFlow<UiState<BusinessProfile?>> =
        repository.observeProfile(currentUserId).toUiState("Failed to load business profile")

    val invoicesState: StateFlow<UiState<List<Invoice>>> =
        repository.observeInvoices(currentUserId).toUiState("Failed to load invoices")

    val inventoryState: StateFlow<UiState<List<InventoryItem>>> =
        repository.observeInventory(currentUserId).toUiState("Failed to load inventory")

    val partiesState: StateFlow<UiState<List<Party>>> =
        repository.observeParties(currentUserId).toUiState("Failed to load parties")

    val stockMovementsState: StateFlow<UiState<List<StockMovement>>> =
        repository.observeStockMovements(currentUserId).toUiState("Failed to load stock ledger")

    private val _aiSmartScanEnabled = MutableStateFlow(
        prefs?.getBoolean(KEY_AI_SMART_SCAN_ENABLED, true) ?: true,
    )
    val aiSmartScanEnabled: StateFlow<Boolean> = _aiSmartScanEnabled.asStateFlow()

    private val _savedShippingAddresses = MutableStateFlow<List<SavedShippingAddress>>(loadSavedShippingAddresses())
    val savedShippingAddresses: StateFlow<List<SavedShippingAddress>> = _savedShippingAddresses.asStateFlow()

    private val _savedVehicles = MutableStateFlow<List<SavedVehicle>>(loadSavedVehicles())
    val savedVehicles: StateFlow<List<SavedVehicle>> = _savedVehicles.asStateFlow()

    private val _bulkState = MutableStateFlow(BulkUploadUiState())
    val bulkState: StateFlow<BulkUploadUiState> = _bulkState.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    fun setAiSmartScanEnabled(enabled: Boolean) {
        _aiSmartScanEnabled.value = enabled
        prefs?.edit()?.putBoolean(KEY_AI_SMART_SCAN_ENABLED, enabled)?.apply()
        _snackbarMessage.value = if (enabled) {
            "AI Smart Scan enabled on New Invoice form"
        } else {
            "AI Smart Scan hidden on New Invoice form"
        }
    }

    suspend fun scanOrderForAutoFill(
        context: Context,
        imageUri: Uri? = null,
        pastedText: String = "",
        billType: BillType = BillType.SALE,
    ): Result<Invoice> {
        val sellerState = currentSellerState()
        val sellerGstin = currentSellerGstin()
        val result = aiBillExtractor.extractSingleOrderForAutoFill(
            context = context,
            imageUri = imageUri,
            pastedText = pastedText,
            sellerState = sellerState,
            defaultBillType = billType,
            sellerGstin = sellerGstin,
        )
        return result.map { extracted ->
            // Keep Consignee (Ship To) untouched if blank so the Editor knows whether the scanned
            // bill had a distinct Consignee vs should check "Same as Billing Address".
            val currentParties = (partiesState.value as? UiState.Success)?.data ?: emptyList()
            val cleanSellerGstin = sellerGstin.trim().uppercase()
            val rawBuyerGstin = extracted.buyerGstin.trim().uppercase()
            val safeBuyerGstin = if (cleanSellerGstin.isNotBlank() && rawBuyerGstin == cleanSellerGstin) {
                ""
            } else {
                rawBuyerGstin
            }
            val matchedParty = currentParties.firstOrNull { party ->
                (safeBuyerGstin.isNotBlank() && party.gstin.equals(safeBuyerGstin, ignoreCase = true)) ||
                    (extracted.buyerName.isNotBlank() && party.name.trim().equals(extracted.buyerName.trim(), ignoreCase = true))
            }
            val finalBuyerGstin = safeBuyerGstin.ifBlank {
                matchedParty?.gstin?.trim()?.uppercase()
                    ?.takeIf { cleanSellerGstin.isBlank() || it != cleanSellerGstin }
                    .orEmpty()
            }
            val finalBuyerState = IndianGstCalculator.stateNameFromGstin(finalBuyerGstin).ifBlank {
                IndianGstCalculator.cleanStateName(
                    extracted.buyerState.ifBlank { matchedParty?.state.orEmpty() },
                    finalBuyerGstin,
                )
            }
            val sellerStateCode = IndianGstCalculator.stateCodeFor(sellerState, cleanSellerGstin)
            val buyerStateCode = IndianGstCalculator.stateCodeFor(finalBuyerState, finalBuyerGstin)
            val hasPositiveGst = extracted.items.any { it.gstRate > 0.0 }
            val resolvedTaxType = when {
                sellerStateCode.isNotBlank() && buyerStateCode.isNotBlank() && hasPositiveGst ->
                    if (sellerStateCode == buyerStateCode) com.example.model.TaxType.CGST_SGST else com.example.model.TaxType.IGST
                finalBuyerState.isNotBlank() && hasPositiveGst ->
                    IndianGstCalculator.detectTaxType(sellerState, finalBuyerState)
                else -> com.example.model.TaxType.fromRaw(extracted.taxType)
            }
            IndianGstCalculator.recalculateInvoice(
                extracted.copy(
                    buyerGstin = finalBuyerGstin,
                    buyerAddress = extracted.buyerAddress.ifBlank { matchedParty?.address.orEmpty() },
                    buyerCityPin = extracted.buyerCityPin.ifBlank { matchedParty?.cityPin.orEmpty() },
                    buyerMobile = extracted.buyerMobile.ifBlank { matchedParty?.mobile.orEmpty() },
                    buyerState = finalBuyerState,
                    taxType = resolvedTaxType.name,
                ),
            )
        }
    }

    suspend fun extractBusinessProfileFromSampleBill(
        context: Context,
        uri: Uri,
    ): Result<BusinessProfile> = aiBillExtractor.extractSellerProfileFromImageUri(context, uri)

    fun consumeSnackbar() {
        _snackbarMessage.value = null
    }

    fun showMessage(message: String) {
        _snackbarMessage.value = message
    }

    private fun currentInventoryList(): List<InventoryItem> =
        (inventoryState.value as? UiState.Success)?.data ?: emptyList()

    private fun currentSellerState(): String =
        (profileState.value as? UiState.Success)?.data?.state?.takeIf { it.isNotBlank() } ?: "Rajasthan"

    private fun currentSellerGstin(): String =
        (profileState.value as? UiState.Success)?.data?.gstin?.trim().orEmpty()

    // --- PROFILE ACTIONS ---

    fun saveProfile(profile: BusinessProfile, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _busy.value = true
            val existing = (profileState.value as? UiState.Success)?.data
            val existingName = existing?.companyName?.trim().orEmpty()
            val incomingName = profile.companyName.trim()
            val safeCompanyName = if (
                (incomingName.isBlank() || incomingName.equals("My Business", ignoreCase = true)) &&
                existingName.isNotBlank() &&
                !existingName.equals("My Business", ignoreCase = true)
            ) {
                existingName
            } else {
                incomingName.ifBlank { existingName.ifBlank { "My Business" } }
            }
            val result = repository.saveProfile(currentUserId, profile.copy(companyName = safeCompanyName))
            _busy.value = false
            result.onSuccess {
                _snackbarMessage.value = "Business profile saved"
                onDone()
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to save profile"
            }
        }
    }

    fun updateInvoiceTemplate(template: InvoiceTemplate, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _busy.value = true
            val base = (profileState.value as? UiState.Success)?.data
                ?: BusinessProfile(companyName = "My Business", state = "Rajasthan")
            val updated = base.copy(
                companyName = base.companyName.ifBlank { "My Business" },
                state = base.state.ifBlank { "Rajasthan" },
                invoiceTemplate = template.name,
            )
            val result = repository.saveProfile(currentUserId, updated)
            _busy.value = false
            result.onSuccess {
                _snackbarMessage.value = "${template.displayName} invoice template applied!"
                onDone()
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to apply invoice template"
            }
        }
    }

    // --- PARTY ACTIONS ---

    fun saveParty(party: Party, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _busy.value = true
            val result = repository.saveParty(currentUserId, party)
            _busy.value = false
            result.onSuccess {
                _snackbarMessage.value = "Party saved"
                onDone()
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to save party"
            }
        }
    }

    fun deleteParty(partyId: String) {
        viewModelScope.launch {
            val result = repository.deleteParty(currentUserId, partyId)
            result.onSuccess {
                _snackbarMessage.value = "Party deleted"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to delete party"
            }
        }
    }

    // --- SAVED SHIPPING ADDRESSES & VEHICLES (GADI) ---

    fun saveShippingAddress(shipping: SavedShippingAddress, showToast: Boolean = true) {
        val cleanName = shipping.name.trim().take(150)
        val cleanAddress = shipping.address.trim().take(300)
        val cleanState = shipping.state.trim().take(100)
        if (cleanName.isBlank() && cleanAddress.isBlank()) return

        val list = _savedShippingAddresses.value.toMutableList()
        val key = "${cleanName.lowercase(Locale.US)}|${cleanAddress.lowercase(Locale.US)}"
        val existingIdx = list.indexOfFirst {
            (shipping.id.isNotBlank() && it.id == shipping.id) ||
                "${it.name.trim().lowercase(Locale.US)}|${it.address.trim().lowercase(Locale.US)}" == key
        }
        val entry = SavedShippingAddress(
            id = if (existingIdx >= 0) list[existingIdx].id else shipping.id.ifBlank { UUID.randomUUID().toString().replace("-", "").take(16) },
            name = cleanName,
            address = cleanAddress,
            state = cleanState,
        )
        if (existingIdx >= 0) list[existingIdx] = entry else list.add(0, entry)
        val sorted = list.sortedBy { it.name.ifBlank { it.address }.lowercase(Locale.US) }
        _savedShippingAddresses.value = sorted
        persistSavedShippingAddresses(sorted)
        if (showToast) {
            _snackbarMessage.value = "Shipping address saved"
        }
    }

    fun deleteShippingAddress(id: String) {
        val updated = _savedShippingAddresses.value.filterNot { it.id == id }
        _savedShippingAddresses.value = updated
        persistSavedShippingAddresses(updated)
        _snackbarMessage.value = "Shipping address removed"
    }

    fun saveVehicle(vehicle: SavedVehicle, showToast: Boolean = true) {
        val cleanNo = vehicle.vehicleNumber.trim().uppercase(Locale.US).replace(" ", "").take(30)
        val cleanNote = vehicle.driverOrNote.trim().take(100)
        if (cleanNo.isBlank()) return

        val list = _savedVehicles.value.toMutableList()
        val existingIdx = list.indexOfFirst {
            (vehicle.id.isNotBlank() && it.id == vehicle.id) ||
                it.vehicleNumber.trim().equals(cleanNo, ignoreCase = true)
        }
        val entry = SavedVehicle(
            id = if (existingIdx >= 0) list[existingIdx].id else vehicle.id.ifBlank { UUID.randomUUID().toString().replace("-", "").take(16) },
            vehicleNumber = cleanNo,
            driverOrNote = cleanNote.ifBlank { if (existingIdx >= 0) list[existingIdx].driverOrNote else "" },
        )
        if (existingIdx >= 0) list[existingIdx] = entry else list.add(0, entry)
        val sorted = list.sortedBy { it.vehicleNumber }
        _savedVehicles.value = sorted
        persistSavedVehicles(sorted)
        if (showToast) {
            _snackbarMessage.value = "Gadi $cleanNo saved"
        }
    }

    fun deleteVehicle(id: String) {
        val updated = _savedVehicles.value.filterNot { it.id == id }
        _savedVehicles.value = updated
        persistSavedVehicles(updated)
        _snackbarMessage.value = "Gadi removed"
    }

    private fun loadSavedShippingAddresses(): List<SavedShippingAddress> {
        val raw = prefs?.getString(KEY_SAVED_SHIPPING_ADDRESSES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { obj ->
                        val name = obj.optString("name", "").trim()
                        val address = obj.optString("address", "").trim()
                        if (name.isNotBlank() || address.isNotBlank()) {
                            add(
                                SavedShippingAddress(
                                    id = obj.optString("id", "").ifBlank { UUID.randomUUID().toString().take(16) },
                                    name = name,
                                    address = address,
                                    state = obj.optString("state", "").trim(),
                                ),
                            )
                        }
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistSavedShippingAddresses(list: List<SavedShippingAddress>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("address", item.address)
                    put("state", item.state)
                },
            )
        }
        prefs?.edit()?.putString(KEY_SAVED_SHIPPING_ADDRESSES, arr.toString())?.apply()
    }

    private fun loadSavedVehicles(): List<SavedVehicle> {
        val raw = prefs?.getString(KEY_SAVED_VEHICLES, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { obj ->
                        val vNo = obj.optString("vehicleNumber", "").trim().uppercase(Locale.US)
                        if (vNo.isNotBlank()) {
                            add(
                                SavedVehicle(
                                    id = obj.optString("id", "").ifBlank { UUID.randomUUID().toString().take(16) },
                                    vehicleNumber = vNo,
                                    driverOrNote = obj.optString("driverOrNote", "").trim(),
                                ),
                            )
                        }
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistSavedVehicles(list: List<SavedVehicle>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("vehicleNumber", item.vehicleNumber)
                    put("driverOrNote", item.driverOrNote)
                },
            )
        }
        prefs?.edit()?.putString(KEY_SAVED_VEHICLES, arr.toString())?.apply()
    }

    // --- INVENTORY ACTIONS ---

    fun saveInventoryItem(item: InventoryItem, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _busy.value = true
            val result = repository.saveInventoryItem(currentUserId, item)
            _busy.value = false
            result.onSuccess {
                _snackbarMessage.value = if (item.id.isBlank()) "Item added to inventory" else "Inventory item updated"
                onDone()
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to save item"
            }
        }
    }

    fun adjustStock(item: InventoryItem, deltaQty: Double, note: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            _busy.value = true
            val result = repository.adjustStockManually(currentUserId, item, deltaQty, note)
            _busy.value = false
            result.onSuccess {
                _snackbarMessage.value = "Stock updated for ${item.name}"
                onDone()
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to adjust stock"
            }
        }
    }

    fun deleteInventoryItem(itemId: String) {
        viewModelScope.launch {
            val result = repository.deleteInventoryItem(currentUserId, itemId)
            result.onSuccess {
                _snackbarMessage.value = "Inventory item deleted"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to delete item"
            }
        }
    }

    // --- INVOICE ACTIONS ---

    fun saveInvoice(
        invoice: Invoice,
        autoUpdateStock: Boolean = true,
        onSaved: (Invoice) -> Unit = {},
    ) {
        val currentInvoices = (invoicesState.value as? UiState.Success)?.data ?: emptyList()
        if (IndianGstCalculator.isDuplicateInvoiceNumber(
                candidate = invoice.invoiceNumber,
                existingInvoices = currentInvoices,
                excludeInvoiceId = invoice.id,
            )
        ) {
            _snackbarMessage.value = "Invoice #${invoice.invoiceNumber.trim()} already exists. Use a unique invoice number."
            return
        }

        viewModelScope.launch {
            _busy.value = true
            val result = repository.saveInvoiceWithAutoStock(
                userId = currentUserId,
                rawInvoice = invoice,
                existingInventory = currentInventoryList(),
                updateStock = autoUpdateStock,
                autoCreateMissingItems = true,
                incrementProfileCounter = invoice.id.isBlank(),
            )
            _busy.value = false
            result.onSuccess { saved ->
                if (saved.vehicleNumber.isNotBlank()) {
                    saveVehicle(SavedVehicle(vehicleNumber = saved.vehicleNumber), showToast = false)
                }
                _snackbarMessage.value = if (autoUpdateStock) {
                    "Bill #${saved.invoiceNumber} saved & stock updated"
                } else {
                    "Bill #${saved.invoiceNumber} saved"
                }
                onSaved(saved)
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to save invoice"
            }
        }
    }

    fun updatePaymentStatus(invoiceId: String, status: PaymentStatus, paymentMode: String) {
        viewModelScope.launch {
            val result = repository.updateInvoicePaymentStatus(currentUserId, invoiceId, status, paymentMode)
            result.onSuccess {
                _snackbarMessage.value = "Marked as ${status.name}"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to update payment status"
            }
        }
    }

    fun deleteInvoice(invoice: Invoice, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            _busy.value = true
            val result = repository.deleteInvoiceWithStockReversal(
                userId = currentUserId,
                invoice = invoice,
                existingInventory = currentInventoryList(),
            )
            _busy.value = false
            result.onSuccess {
                _snackbarMessage.value = if (invoice.stockUpdated) {
                    "Bill #${invoice.invoiceNumber} deleted & stock reversed"
                } else {
                    "Bill #${invoice.invoiceNumber} deleted"
                }
                onDeleted()
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to delete invoice"
            }
        }
    }

    fun deleteInvoices(invoices: List<Invoice>, onDeleted: () -> Unit = {}) {
        if (invoices.isEmpty()) return
        viewModelScope.launch {
            _busy.value = true
            var deletedCount = 0
            var failedCount = 0
            for (inv in invoices) {
                val res = repository.deleteInvoiceWithStockReversal(
                    userId = currentUserId,
                    invoice = inv,
                    existingInventory = currentInventoryList(),
                )
                if (res.isSuccess) deletedCount++ else failedCount++
            }
            _busy.value = false
            _snackbarMessage.value = when {
                failedCount == 0 -> "Deleted $deletedCount selected bill(s)"
                deletedCount > 0 -> "Deleted $deletedCount bill(s), $failedCount failed"
                else -> "Failed to delete selected bills"
            }
            if (deletedCount > 0) {
                onDeleted()
            }
        }
    }

    // --- OFFLINE JSON BACKUP & RESTORE ---

    fun buildBackupJson(): String {
        val profile = (profileState.value as? UiState.Success)?.data
        val parties = (partiesState.value as? UiState.Success)?.data ?: emptyList()
        val inventory = (inventoryState.value as? UiState.Success)?.data ?: emptyList()
        val invoices = (invoicesState.value as? UiState.Success)?.data ?: emptyList()
        return BackupRestoreManager.buildBackupJson(
            profile = profile,
            parties = parties,
            inventory = inventory,
            invoices = invoices,
        )
    }

    fun shareBackup(context: Context) {
        viewModelScope.launch {
            _busy.value = true
            val json = withContext(Dispatchers.Default) { buildBackupJson() }
            val result = withContext(Dispatchers.IO) {
                BackupRestoreManager.shareBackupViaChooser(context, json)
            }
            _busy.value = false
            result.onSuccess { fileName ->
                _snackbarMessage.value = "Backup ready: $fileName"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to share backup file"
            }
        }
    }

    fun saveBackupToUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            _busy.value = true
            val json = withContext(Dispatchers.Default) { buildBackupJson() }
            val result = withContext(Dispatchers.IO) {
                BackupRestoreManager.writeBackupToUri(context, uri, json)
            }
            _busy.value = false
            result.onSuccess {
                _snackbarMessage.value = "Backup saved: ${BackupRestoreManager.defaultBackupFileName()}"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to save backup file"
            }
        }
    }

    fun restoreBackupFromUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            _busy.value = true
            val parsedResult = withContext(Dispatchers.IO) {
                BackupRestoreManager.readBackupFromUri(context, uri)
            }
            val bundle = parsedResult.getOrElse { err ->
                _busy.value = false
                _snackbarMessage.value = err.localizedMessage ?: "Invalid backup JSON file"
                return@launch
            }
            val existingProfile = (profileState.value as? UiState.Success)?.data
            val existingParties = (partiesState.value as? UiState.Success)?.data ?: emptyList()
            val existingInventory = (inventoryState.value as? UiState.Success)?.data ?: emptyList()
            val existingInvoices = (invoicesState.value as? UiState.Success)?.data ?: emptyList()

            val restoreResult = repository.restoreFromBackup(
                userId = currentUserId,
                bundle = bundle,
                existingProfile = existingProfile,
                existingParties = existingParties,
                existingInventory = existingInventory,
                existingInvoices = existingInvoices,
            )
            _busy.value = false
            restoreResult.onSuccess { summary ->
                _snackbarMessage.value =
                    "Backup Restored Successfully! ${summary.restoredInvoices} bills, ${summary.restoredParties} parties, ${summary.restoredInventory} items (Next #${summary.nextInvoiceNumber})"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to restore backup"
            }
        }
    }

    // --- BULK MULTI-FORMAT OLD BILL UPLOAD ---

    fun setBulkDefaultBillType(type: BillType) {
        _bulkState.update { it.copy(defaultBillType = type) }
    }

    fun setBulkAutoUpdateStock(enabled: Boolean) {
        _bulkState.update { it.copy(autoUpdateStock = enabled) }
    }

    fun setBulkAutoCreateMissing(enabled: Boolean) {
        _bulkState.update { it.copy(autoCreateMissingItems = enabled) }
    }

    fun toggleDraftSelected(localId: String) {
        _bulkState.update { state ->
            state.copy(
                queue = state.queue.map {
                    if (it.localId == localId) it.copy(selected = !it.selected) else it
                },
            )
        }
    }

    fun toggleDraftBillType(localId: String) {
        _bulkState.update { state ->
            state.copy(
                queue = state.queue.map { draft ->
                    if (draft.localId == localId) {
                        val next = if (draft.invoice.billType == BillType.SALE.name) BillType.PURCHASE else BillType.SALE
                        draft.copy(invoice = draft.invoice.copy(billType = next.name))
                    } else {
                        draft
                    }
                },
            )
        }
    }

    fun removeDraft(localId: String) {
        _bulkState.update { state ->
            state.copy(queue = state.queue.filterNot { it.localId == localId })
        }
    }

    fun clearBulkQueue() {
        _bulkState.update { it.copy(queue = emptyList(), errorMessage = null) }
    }

    fun scanBulkImages(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val sellerState = currentSellerState()
            val sellerGstin = currentSellerGstin()
            val defaultType = _bulkState.value.defaultBillType
            val errors = mutableListOf<String>()
            val added = mutableListOf<BulkBillDraft>()

            _bulkState.update {
                it.copy(
                    processing = true,
                    errorMessage = null,
                    progressMessage = "Scanning 0/${uris.size} bill images with AI...",
                )
            }

            uris.forEachIndexed { idx, uri ->
                val fileName = resolveFileName(context, uri, "bill_photo_${idx + 1}.jpg")
                _bulkState.update {
                    it.copy(progressMessage = "Scanning ${idx + 1}/${uris.size}: $fileName")
                }
                val result = aiBillExtractor.extractFromImageUri(
                    context = context,
                    uri = uri,
                    fileName = fileName,
                    sellerState = sellerState,
                    defaultBillType = defaultType,
                    sellerGstin = sellerGstin,
                )
                result.onSuccess { drafts -> added.addAll(drafts) }
                    .onFailure { err -> errors.add("$fileName: ${err.localizedMessage ?: "Failed"}") }
            }

            _bulkState.update { state ->
                state.copy(
                    processing = false,
                    progressMessage = "",
                    queue = state.queue + added,
                    errorMessage = errors.takeIf { it.isNotEmpty() }?.joinToString("\n"),
                )
            }
            if (added.isNotEmpty()) {
                _snackbarMessage.value = "Extracted ${added.size} bill(s) ready for review"
            }
        }
    }

    fun importBulkFiles(context: Context, uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val sellerState = currentSellerState()
            val sellerGstin = currentSellerGstin()
            val defaultType = _bulkState.value.defaultBillType
            val errors = mutableListOf<String>()
            val added = mutableListOf<BulkBillDraft>()

            _bulkState.update {
                it.copy(
                    processing = true,
                    errorMessage = null,
                    progressMessage = "Reading 0/${uris.size} files...",
                )
            }

            uris.forEachIndexed { idx, uri ->
                val fileName = resolveFileName(context, uri, "file_${idx + 1}")
                val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
                val lowerName = fileName.lowercase()
                _bulkState.update {
                    it.copy(progressMessage = "Processing ${idx + 1}/${uris.size}: $fileName")
                }

                when {
                    mime.startsWith("image/") || lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") || lowerName.endsWith(".png") || lowerName.endsWith(".webp") -> {
                        aiBillExtractor.extractFromImageUri(context, uri, fileName, sellerState, defaultType, sellerGstin)
                            .onSuccess { added.addAll(it) }
                            .onFailure { errors.add("$fileName: ${it.localizedMessage ?: "Image parse failed"}") }
                    }
                    mime == "application/pdf" || lowerName.endsWith(".pdf") -> {
                        aiBillExtractor.extractFromPdfUri(
                            context = context,
                            uri = uri,
                            fileName = fileName,
                            sellerState = sellerState,
                            defaultBillType = defaultType,
                            sellerGstin = sellerGstin,
                            onProgress = { msg ->
                                _bulkState.update { it.copy(progressMessage = msg) }
                            },
                        )
                            .onSuccess { added.addAll(it) }
                            .onFailure { errors.add("$fileName: ${it.localizedMessage ?: "PDF scan failed"}") }
                    }
                    else -> {
                        val text = withContext(Dispatchers.IO) {
                            runCatching {
                                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                            }.getOrNull()
                        }
                        if (text.isNullOrBlank()) {
                            errors.add("$fileName: File is empty or unreadable (try CSV, JSON, PDF, or photo)")
                        } else {
                            // Try instant deterministic CSV/TSV/JSON parser first; fall back to Gemini AI for any custom format!
                            val deterministic = BulkBillParser.parseTextContent(text, fileName, sellerState, defaultType)
                            if (deterministic.isNotEmpty()) {
                                added.addAll(deterministic)
                            } else {
                                aiBillExtractor.extractFromArbitraryText(text, fileName, sellerState, defaultType, sellerGstin)
                                    .onSuccess { added.addAll(it) }
                                    .onFailure { errors.add("$fileName: ${it.localizedMessage ?: "Could not parse format"}") }
                            }
                        }
                    }
                }
            }

            _bulkState.update { state ->
                state.copy(
                    processing = false,
                    progressMessage = "",
                    queue = state.queue + added,
                    errorMessage = errors.takeIf { it.isNotEmpty() }?.joinToString("\n"),
                )
            }
            if (added.isNotEmpty()) {
                _snackbarMessage.value = "Loaded ${added.size} bill(s) into review queue"
            }
        }
    }

    fun parsePastedText(rawText: String, forceAi: Boolean = false) {
        if (rawText.isBlank()) {
            _snackbarMessage.value = "Paste CSV, Excel, JSON, or raw bill text first"
            return
        }
        viewModelScope.launch {
            val sellerState = currentSellerState()
            val sellerGstin = currentSellerGstin()
            val defaultType = _bulkState.value.defaultBillType

            if (!forceAi) {
                val deterministic = BulkBillParser.parseTextContent(rawText, "Pasted Data", sellerState, defaultType)
                if (deterministic.isNotEmpty()) {
                    _bulkState.update { state ->
                        state.copy(queue = state.queue + deterministic, errorMessage = null)
                    }
                    _snackbarMessage.value = "Parsed ${deterministic.size} bill(s) instantly"
                    return@launch
                }
            }

            _bulkState.update {
                it.copy(
                    processing = true,
                    errorMessage = null,
                    progressMessage = "AI is reading your custom bill format...",
                )
            }
            val result = aiBillExtractor.extractFromArbitraryText(rawText, "Pasted Text", sellerState, defaultType, sellerGstin)
            result.onSuccess { drafts ->
                _bulkState.update { state ->
                    state.copy(processing = false, progressMessage = "", queue = state.queue + drafts)
                }
                _snackbarMessage.value = "AI extracted ${drafts.size} bill(s)!"
            }.onFailure { err ->
                _bulkState.update {
                    it.copy(
                        processing = false,
                        progressMessage = "",
                        errorMessage = err.localizedMessage ?: "Failed to parse pasted bill text",
                    )
                }
            }
        }
    }

    fun commitBulkImport(onComplete: () -> Unit = {}) {
        val state = _bulkState.value
        val selectedInvoices = state.queue.filter { it.selected }.map { it.invoice }
        if (selectedInvoices.isEmpty()) {
            _snackbarMessage.value = "Select at least one bill to import"
            return
        }
        viewModelScope.launch {
            _bulkState.update {
                it.copy(
                    processing = true,
                    progressMessage = "Importing ${selectedInvoices.size} bills & updating stock...",
                    errorMessage = null,
                )
            }
            val result = repository.bulkImportInvoices(
                userId = currentUserId,
                invoices = selectedInvoices,
                existingInventory = currentInventoryList(),
                updateStock = state.autoUpdateStock,
                autoCreateMissingItems = state.autoCreateMissingItems,
            )
            result.onSuccess { count ->
                _bulkState.update {
                    it.copy(
                        processing = false,
                        progressMessage = "",
                        queue = it.queue.filterNot { d -> d.selected },
                    )
                }
                _snackbarMessage.value = if (state.autoUpdateStock) {
                    "Imported $count bill(s) & automatically updated inventory stock!"
                } else {
                    "Imported $count bill(s) successfully!"
                }
                onComplete()
            }.onFailure { err ->
                _bulkState.update {
                    it.copy(
                        processing = false,
                        progressMessage = "",
                        errorMessage = err.localizedMessage ?: "Bulk import failed",
                    )
                }
            }
        }
    }

    private fun resolveFileName(context: Context, uri: Uri, fallback: String): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        cursor.getString(0)?.takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                }
        }.getOrNull() ?: fallback
    }

    private fun <T> Flow<T>.toUiState(defaultError: String): StateFlow<UiState<T>> =
        this.map<T, UiState<T>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, defaultError, rootError)
                emit(UiState.Error(rootError.message ?: defaultError))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading,
            )

    private companion object {
        const val TAG = "KhataBillVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
        const val PREFS_NAME = "khatabill_settings_prefs"
        const val KEY_AI_SMART_SCAN_ENABLED = "ai_smart_scan_enabled"
        const val KEY_SAVED_SHIPPING_ADDRESSES = "saved_shipping_addresses_json"
        const val KEY_SAVED_VEHICLES = "saved_vehicles_json"
    }
}

package com.example.viewmodel

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.billing.BillingConnectionStatus
import com.example.billing.BillingCycle
import com.example.billing.PlayBillingService
import com.example.billing.PurchaseLaunchResult
import com.example.billing.RestorePurchasesResult
import com.example.billing.SubscriptionCatalog
import com.example.billing.SubscriptionEntitlement
import com.example.billing.SubscriptionPlanOption
import com.example.billing.UserTier
import com.example.data.AiBillExtractor
import com.example.data.BillingDataStore
import com.example.data.SyncedBillingDataStore
import com.example.model.AccountMode
import com.example.model.AppSubscriptionSettings
import com.example.model.BillType
import com.example.model.BulkBillDraft
import com.example.model.BusinessProfile
import com.example.model.IndianMobileHelper
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.InvoiceTemplate
import com.example.model.Party
import com.example.model.PaymentStatus
import com.example.model.RegisteredUserEntry
import com.example.model.SavedShippingAddress
import com.example.model.SavedVehicle
import com.example.model.StockMovement
import com.example.model.SubscriptionMandateRequest
import com.example.model.SubscriptionPaymentMode
import com.example.model.SubscriptionPlanConfig
import com.example.model.TeamMember
import com.example.model.TeamRole
import com.example.model.UiState
import com.example.model.WorkspaceLink
import com.example.util.BackupRestoreManager
import com.example.util.BulkBillParser
import com.example.util.IndianGstCalculator
import com.example.util.PartyAutoSyncHelper
import com.example.util.SubscriptionCalculator
import org.json.JSONArray
import java.util.Locale
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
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
    private val signedInUserId: String = currentUserId,
    private val userEmail: String = "",
    private val userDisplayName: String = "",
) : ViewModel() {

    private val prefs = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val playBillingService = PlayBillingService(appContext)

    val isWorkspaceOwner: Boolean = currentUserId == signedInUserId
    val isAppAdmin: Boolean = SubscriptionCalculator.isAppAdminEmail(userEmail)

    val billingEntitlement: StateFlow<SubscriptionEntitlement> = playBillingService.entitlementFlow
    val billingConnectionStatus: StateFlow<BillingConnectionStatus> = playBillingService.connectionStatusFlow
    val playBillingStatusMessage: StateFlow<String> = playBillingService.playStatusMessageFlow

    val appSubscriptionSettings: StateFlow<AppSubscriptionSettings> =
        repository.observeAppSubscriptionSettings()
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Failed to load app_config/subscription_settings", error)
                emit(AppSubscriptionSettings())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = AppSubscriptionSettings(),
            )

    val registeredUsersDirectory: StateFlow<List<RegisteredUserEntry>> =
        (if (isAppAdmin) repository.observeAllRegisteredUsers() else flowOf(emptyList()))
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Failed to load registered users directory", error)
                emit(emptyList())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = emptyList(),
            )

    val monthlySubscriptionPlans: StateFlow<List<SubscriptionPlanOption>> =
        combine(playBillingService.connectionStatusFlow, appSubscriptionSettings) { _, settings ->
            playBillingService.getSubscriptionPlans(
                cycle = BillingCycle.MONTHLY,
                offerModeProvider = { productId -> settings.offerModeForProduct(productId) },
                activeOfferId = settings.activeOfferId,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = SubscriptionCatalog.buildPlansForCycle(BillingCycle.MONTHLY),
        )

    val yearlySubscriptionPlans: StateFlow<List<SubscriptionPlanOption>> =
        combine(playBillingService.connectionStatusFlow, appSubscriptionSettings) { _, settings ->
            playBillingService.getSubscriptionPlans(
                cycle = BillingCycle.YEARLY,
                offerModeProvider = { productId -> settings.offerModeForProduct(productId) },
                activeOfferId = settings.activeOfferId,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = SubscriptionCatalog.buildPlansForCycle(BillingCycle.YEARLY),
        )

    private val _openTestModeSignal = MutableStateFlow(0)
    val openTestModeSignal: StateFlow<Int> = _openTestModeSignal.asStateFlow()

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

    val subscriptionConfig: StateFlow<SubscriptionPlanConfig> =
        repository.observeSubscriptionConfig()
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Failed to load subscription config", error)
                emit(SubscriptionPlanConfig())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = SubscriptionPlanConfig(),
            )

    val teamMembers: StateFlow<List<TeamMember>> =
        repository.observeTeamMembers(currentUserId)
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Failed to load team members", error)
                emit(emptyList())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = emptyList(),
            )

    val sharedWorkspaces: StateFlow<List<WorkspaceLink>> =
        repository.observeSharedWorkspaces(userEmail)
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Failed to load shared workspaces", error)
                emit(emptyList())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = emptyList(),
            )

    val subscriptionRequests: StateFlow<List<SubscriptionMandateRequest>> =
        repository.observeSubscriptionRequests(signedInUserId, isAppAdmin)
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Failed to load subscription requests", error)
                emit(emptyList())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = emptyList(),
            )

    private val _aiSmartScanEnabled = MutableStateFlow(
        prefs?.getBoolean(KEY_AI_SMART_SCAN_ENABLED, true) ?: true,
    )
    val aiSmartScanEnabled: StateFlow<Boolean> = _aiSmartScanEnabled.asStateFlow()

    val savedShippingAddresses: StateFlow<List<SavedShippingAddress>> =
        repository.observeShippingAddresses(currentUserId)
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Failed to load saved shipping addresses", error)
                emit(emptyList())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = emptyList(),
            )

    val savedVehicles: StateFlow<List<SavedVehicle>> =
        repository.observeVehicles(currentUserId)
            .catch { error ->
                if (error is CancellationException) throw error
                Log.w(TAG, "Failed to load saved vehicles", error)
                emit(emptyList())
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = emptyList(),
            )

    private val _bulkState = MutableStateFlow(BulkUploadUiState())
    val bulkState: StateFlow<BulkUploadUiState> = _bulkState.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private val autoPurgedMovementIds = mutableSetOf<String>()
    private val autoSyncedPartyKeys = mutableSetOf<String>()
    private val dismissedAutoPartyKeys: MutableSet<String> = readDismissedAutoPartyKeys()

    init {
        migrateLegacyPrefsQuickLists()
        if (isWorkspaceOwner && repository is SyncedBillingDataStore && repository.hasPendingOfflineWrites()) {
            viewModelScope.launch {
                autoSyncPendingOfflineData(repository)
            }
        }
        if (isWorkspaceOwner) {
            viewModelScope.launch {
                val cfg = subscriptionConfig.value
                repository.ensureTrialInitialized(currentUserId, cfg.freeTrialDays)
            }
            viewModelScope.launch {
                billingEntitlement.collect { entitlement ->
                    val currentPlanId = if (entitlement.isActive && entitlement.productId.isNotBlank()) {
                        entitlement.productId
                    } else {
                        "free"
                    }
                    val status = if (entitlement.isActive && currentPlanId != "free") "active" else "free"
                    repository.syncUserSessionProfile(
                        userId = signedInUserId,
                        email = userEmail,
                        displayName = userDisplayName,
                        currentPlan = currentPlanId,
                        planStatus = status,
                    )
                }
            }
        }
        playBillingService.initializeBilling()
        startAutoPurgeReversalMovements()
        startAutoSyncPartiesFromInvoices()
    }

    override fun onCleared() {
        super.onCleared()
        playBillingService.endConnection()
    }

    private fun startAutoPurgeReversalMovements() {
        viewModelScope.launch {
            combine(stockMovementsState, invoicesState) { movState, invState ->
                if (movState is UiState.Success && invState is UiState.Success) {
                    val activeInvoiceIds = invState.data.map { it.id }.toSet()
                    movState.data.filter { mov ->
                        mov.id.isNotBlank() &&
                            mov.id !in autoPurgedMovementIds &&
                            (
                                mov.movementType.equals("REVERSAL", ignoreCase = true) ||
                                    mov.note.contains("Reversed stock", ignoreCase = true) ||
                                    (mov.referenceInvoiceId.isNotBlank() && mov.referenceInvoiceId !in activeInvoiceIds)
                                )
                    }.map { it.id }
                } else {
                    emptyList()
                }
            }.collect { staleIds ->
                if (staleIds.isNotEmpty()) {
                    autoPurgedMovementIds.addAll(staleIds)
                    repository.deleteStockMovements(currentUserId, staleIds)
                        .onFailure { err ->
                            Log.w(TAG, "Auto-purge of REVERSAL/orphan stock movements failed", err)
                        }
                }
            }
        }
    }

    private fun startAutoSyncPartiesFromInvoices() {
        viewModelScope.launch {
            combine(invoicesState, partiesState) { invState, partyState ->
                if (invState is UiState.Success && partyState is UiState.Success) {
                    val excluded = HashSet<String>(dismissedAutoPartyKeys.size + autoSyncedPartyKeys.size).apply {
                        addAll(dismissedAutoPartyKeys)
                        addAll(autoSyncedPartyKeys)
                    }
                    PartyAutoSyncHelper.computeMissingParties(
                        invoices = invState.data,
                        existingParties = partyState.data,
                        excludedKeys = excluded,
                    )
                } else {
                    emptyList()
                }
            }.collect { missingParties ->
                if (missingParties.isNotEmpty()) {
                    missingParties.forEach { p ->
                        autoSyncedPartyKeys.addAll(PartyAutoSyncHelper.keysForParty(p.name, p.gstin))
                    }
                    repository.savePartiesBatch(currentUserId, missingParties)
                        .onFailure { err ->
                            Log.w(TAG, "Auto-sync of billed parties to Customers/Parties failed", err)
                        }
                }
            }
        }
    }

    private fun readDismissedAutoPartyKeys(): MutableSet<String> {
        val stored = prefs?.getStringSet("${KEY_DISMISSED_AUTO_PARTIES_PREFIX}$currentUserId", null)
        return stored?.toMutableSet() ?: mutableSetOf()
    }

    private fun persistDismissedAutoPartyKeys() {
        prefs?.edit()
            ?.putStringSet(
                "${KEY_DISMISSED_AUTO_PARTIES_PREFIX}$currentUserId",
                HashSet(dismissedAutoPartyKeys),
            )
            ?.apply()
    }

    private fun dismissAutoPartyKeys(keys: Set<String>) {
        if (keys.isEmpty()) return
        if (dismissedAutoPartyKeys.addAll(keys)) {
            persistDismissedAutoPartyKeys()
        }
    }

    private fun unDismissAutoPartyKeys(keys: Set<String>) {
        if (keys.isEmpty()) return
        if (dismissedAutoPartyKeys.removeAll(keys)) {
            persistDismissedAutoPartyKeys()
        }
    }

    private fun migrateLegacyPrefsQuickLists() {
        val legacyShipping = readLegacyShippingAddressesFromPrefs()
        val legacyVehicles = readLegacyVehiclesFromPrefs()
        if (legacyShipping.isEmpty() && legacyVehicles.isEmpty()) return
        viewModelScope.launch {
            var allOk = true
            for (ship in legacyShipping) {
                if (repository.saveShippingAddress(currentUserId, ship.copy(id = "")).isFailure) {
                    allOk = false
                }
            }
            for (veh in legacyVehicles) {
                if (repository.saveVehicle(currentUserId, veh.copy(id = "")).isFailure) {
                    allOk = false
                }
            }
            if (allOk) {
                prefs?.edit()
                    ?.remove(KEY_SAVED_SHIPPING_ADDRESSES)
                    ?.remove(KEY_SAVED_VEHICLES)
                    ?.apply()
            }
        }
    }

    private suspend fun autoSyncPendingOfflineData(syncedStore: SyncedBillingDataStore) {
        val loadedProfile = (profileState.first { it !is UiState.Loading } as? UiState.Success)?.data
        val loadedInvoices = (invoicesState.first { it !is UiState.Loading } as? UiState.Success)?.data ?: emptyList()
        val loadedParties = (partiesState.first { it !is UiState.Loading } as? UiState.Success)?.data ?: emptyList()
        val loadedInventory = (inventoryState.first { it !is UiState.Loading } as? UiState.Success)?.data ?: emptyList()
        syncedStore.syncLocalOfflineDataToCloud(
            userId = currentUserId,
            existingProfile = loadedProfile,
            existingParties = loadedParties,
            existingInventory = loadedInventory,
            existingInvoices = loadedInvoices,
            onlyIfPending = true,
        ).onSuccess { summary ->
            if (summary != null && (summary.restoredInvoices > 0 || summary.restoredParties > 0 || summary.restoredInventory > 0)) {
                _snackbarMessage.value =
                    "Cloud Sync complete: ${summary.restoredInvoices} bills, ${summary.restoredParties} parties synced"
            }
        }.onFailure { err ->
            Log.w(TAG, "Auto offline-to-cloud sync skipped/failed", err)
        }
    }

    fun syncLocalDataToCloud() {
        val syncedStore = repository as? SyncedBillingDataStore ?: run {
            _snackbarMessage.value = "Sign in with Google to sync local data to cloud."
            return
        }
        viewModelScope.launch {
            _busy.value = true
            val existingProfile = (profileState.value as? UiState.Success)?.data
            val existingParties = (partiesState.value as? UiState.Success)?.data ?: emptyList()
            val existingInventory = (inventoryState.value as? UiState.Success)?.data ?: emptyList()
            val existingInvoices = (invoicesState.value as? UiState.Success)?.data ?: emptyList()
            val result = syncedStore.syncLocalOfflineDataToCloud(
                userId = currentUserId,
                existingProfile = existingProfile,
                existingParties = existingParties,
                existingInventory = existingInventory,
                existingInvoices = existingInvoices,
                onlyIfPending = false,
            )
            _busy.value = false
            result.onSuccess { summary ->
                _snackbarMessage.value = if (summary != null) {
                    "Synced to Cloud! ${summary.restoredInvoices} bills, ${summary.restoredParties} parties, ${summary.restoredInventory} stock items"
                } else {
                    "Cloud & local data are already up to date."
                }
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to sync local data to cloud"
            }
        }
    }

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
            unDismissAutoPartyKeys(PartyAutoSyncHelper.keysForParty(party.name, party.gstin))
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
            val targetParty = (partiesState.value as? UiState.Success)?.data
                ?.firstOrNull { it.id == partyId }
            val targetKeys = targetParty?.let {
                PartyAutoSyncHelper.keysForParty(it.name, it.gstin)
            }.orEmpty()
            // Dismiss before deleting so Firestore's optimistic snapshot never re-adds from old bills
            dismissAutoPartyKeys(targetKeys)
            val result = repository.deleteParty(currentUserId, partyId)
            result.onSuccess {
                _snackbarMessage.value = "Party deleted"
            }.onFailure { err ->
                unDismissAutoPartyKeys(targetKeys)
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

        viewModelScope.launch {
            val result = repository.saveShippingAddress(
                currentUserId,
                shipping.copy(name = cleanName, address = cleanAddress, state = cleanState),
            )
            result.onSuccess {
                if (showToast) {
                    _snackbarMessage.value = "Shipping address saved"
                }
            }.onFailure { err ->
                if (showToast) {
                    _snackbarMessage.value = err.localizedMessage ?: "Failed to save shipping address"
                }
            }
        }
    }

    fun deleteShippingAddress(id: String) {
        viewModelScope.launch {
            val result = repository.deleteShippingAddress(currentUserId, id)
            result.onSuccess {
                _snackbarMessage.value = "Shipping address removed"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to delete shipping address"
            }
        }
    }

    fun saveVehicle(vehicle: SavedVehicle, showToast: Boolean = true) {
        val cleanNo = vehicle.vehicleNumber.trim().uppercase(Locale.US).replace(" ", "").take(40)
        val cleanNote = vehicle.driverOrNote.trim().take(100)
        if (cleanNo.isBlank()) return

        viewModelScope.launch {
            val result = repository.saveVehicle(
                currentUserId,
                vehicle.copy(vehicleNumber = cleanNo, driverOrNote = cleanNote),
            )
            result.onSuccess {
                if (showToast) {
                    _snackbarMessage.value = "Gadi $cleanNo saved"
                }
            }.onFailure { err ->
                if (showToast) {
                    _snackbarMessage.value = err.localizedMessage ?: "Failed to save Gadi"
                }
            }
        }
    }

    fun deleteVehicle(id: String) {
        viewModelScope.launch {
            val result = repository.deleteVehicle(currentUserId, id)
            result.onSuccess {
                _snackbarMessage.value = "Gadi removed"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to remove Gadi"
            }
        }
    }

    private fun readLegacyShippingAddressesFromPrefs(): List<SavedShippingAddress> {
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

    private fun readLegacyVehiclesFromPrefs(): List<SavedVehicle> {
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

    fun deleteStockMovement(movementId: String) {
        if (movementId.isBlank()) return
        viewModelScope.launch {
            val result = repository.deleteStockMovements(currentUserId, listOf(movementId))
            result.onSuccess {
                _snackbarMessage.value = "Ledger entry permanently deleted"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to delete ledger entry"
            }
        }
    }

    fun clearAllStockMovements() {
        val loaded = (stockMovementsState.value as? UiState.Success)?.data ?: return
        val ids = loaded.map { it.id }.filter { it.isNotBlank() }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            _busy.value = true
            val result = repository.deleteStockMovements(currentUserId, ids)
            _busy.value = false
            result.onSuccess { count ->
                _snackbarMessage.value = "Cleared $count stock ledger entr${if (count == 1) "y" else "ies"} permanently"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to clear stock ledger"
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
                val buyerKeys = PartyAutoSyncHelper.keysForParty(saved.buyerName, saved.buyerGstin)
                unDismissAutoPartyKeys(buyerKeys)
                val existingParties = (partiesState.value as? UiState.Success)?.data ?: emptyList()
                val partyUpsert = PartyAutoSyncHelper.buildPartyUpsertForInvoice(saved, existingParties)
                if (partyUpsert != null) {
                    autoSyncedPartyKeys.addAll(buyerKeys)
                    repository.saveParty(currentUserId, partyUpsert)
                        .onFailure { err ->
                            Log.w(TAG, "Auto-save party from invoice failed", err)
                        }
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

    private fun movementIdsForInvoices(invoiceIds: Set<String>): List<String> {
        val loadedMovements = (stockMovementsState.value as? UiState.Success)?.data ?: return emptyList()
        return loadedMovements
            .filter { it.referenceInvoiceId in invoiceIds }
            .map { it.id }
    }

    fun deleteInvoice(invoice: Invoice, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            _busy.value = true
            val result = repository.deleteInvoicesWithStockReversal(
                userId = currentUserId,
                invoices = listOf(invoice),
                existingInventory = currentInventoryList(),
                relatedMovementIds = movementIdsForInvoices(setOf(invoice.id)),
            )
            _busy.value = false
            result.onSuccess {
                _snackbarMessage.value = if (invoice.stockUpdated) {
                    "Bill #${invoice.invoiceNumber} permanently deleted & stock reversed"
                } else {
                    "Bill #${invoice.invoiceNumber} permanently deleted"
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
            val targetIds = invoices.map { it.id }.toSet()
            val result = repository.deleteInvoicesWithStockReversal(
                userId = currentUserId,
                invoices = invoices,
                existingInventory = currentInventoryList(),
                relatedMovementIds = movementIdsForInvoices(targetIds),
            )
            _busy.value = false
            result.onSuccess { deletedCount ->
                _snackbarMessage.value = "Permanently deleted $deletedCount selected bill(s)"
                if (deletedCount > 0) {
                    onDeleted()
                }
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to delete selected bills"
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
            savedShippingAddresses = savedShippingAddresses.value,
            savedVehicles = savedVehicles.value,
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
            val sellerState = currentSellerState()
            val parsedResult = withContext(Dispatchers.IO) {
                BackupRestoreManager.readBackupFromUri(context, uri, sellerState)
            }
            val bundle = parsedResult.getOrElse { err ->
                _busy.value = false
                _snackbarMessage.value = err.localizedMessage ?: "Invalid backup file"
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
                val restoredKeys = bundle.invoices.flatMap { inv ->
                    PartyAutoSyncHelper.keysForParty(inv.buyerName, inv.buyerGstin)
                }.toSet()
                unDismissAutoPartyKeys(restoredKeys)
                autoSyncedPartyKeys.removeAll(restoredKeys)
                val knownParties = existingParties + bundle.parties
                val missingFromBackupBills = PartyAutoSyncHelper.computeMissingParties(
                    invoices = bundle.invoices,
                    existingParties = knownParties,
                )
                if (missingFromBackupBills.isNotEmpty()) {
                    missingFromBackupBills.forEach { p ->
                        autoSyncedPartyKeys.addAll(PartyAutoSyncHelper.keysForParty(p.name, p.gstin))
                    }
                    repository.savePartiesBatch(currentUserId, missingFromBackupBills)
                        .onFailure { err ->
                            Log.w(TAG, "Auto-save parties from backup invoices failed", err)
                        }
                }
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
                val importedKeys = selectedInvoices.flatMap { inv ->
                    PartyAutoSyncHelper.keysForParty(inv.buyerName, inv.buyerGstin)
                }.toSet()
                unDismissAutoPartyKeys(importedKeys)
                val existingParties = (partiesState.value as? UiState.Success)?.data ?: emptyList()
                val partiesToUpsert = PartyAutoSyncHelper.computePartiesToUpsertForBatch(
                    invoices = selectedInvoices,
                    existingParties = existingParties,
                )
                if (partiesToUpsert.isNotEmpty()) {
                    partiesToUpsert.forEach { p ->
                        autoSyncedPartyKeys.addAll(PartyAutoSyncHelper.keysForParty(p.name, p.gstin))
                    }
                    repository.savePartiesBatch(currentUserId, partiesToUpsert)
                        .onFailure { err ->
                            Log.w(TAG, "Auto-save parties from bulk import failed", err)
                        }
                }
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

    // --- MULTI-USER, FEE SETUP & PHONEPE MONTHLY AUTOPAY ---

    fun updateAccountMode(mode: AccountMode) {
        if (!isWorkspaceOwner) {
            _snackbarMessage.value = "Only the workspace owner can change plan mode."
            return
        }
        viewModelScope.launch {
            _busy.value = true
            val res = repository.updateAccountMode(currentUserId, mode)
            _busy.value = false
            res.onSuccess {
                _snackbarMessage.value = "Switched plan mode to ${mode.displayName}"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to update account mode"
            }
        }
    }

    fun saveSubscriptionConfig(config: SubscriptionPlanConfig) {
        viewModelScope.launch {
            _busy.value = true
            val res = repository.saveSubscriptionConfig(config)
            _busy.value = false
            res.onSuccess {
                _snackbarMessage.value = "Plan fees, ${config.freeTrialDays}-day trial & PhonePe AutoPay setup saved!"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to save fee & PhonePe setup"
            }
        }
    }

    fun saveTeamMember(
        name: String,
        email: String,
        mobile: String,
        role: TeamRole,
        existingId: String = "",
    ) {
        if (!isWorkspaceOwner) {
            _snackbarMessage.value = "Only the workspace owner can manage team members."
            return
        }
        val activeMembers = teamMembers.value.count { it.active }
        val userLimit = billingEntitlement.value.userLimit.coerceAtLeast(1)
        if (existingId.isBlank() && (1 + activeMembers) >= userLimit) {
            _snackbarMessage.value =
                "User limit reached ($userLimit ${if (userLimit == 1) "User" else "Users"}). Upgrade your Google Play plan to add more staff."
            return
        }
        viewModelScope.launch {
            _busy.value = true
            val company = (profileState.value as? UiState.Success)?.data?.companyName.orEmpty().ifBlank { "My Business" }
            val res = repository.saveTeamMember(
                ownerUid = currentUserId,
                ownerCompanyName = company,
                ownerEmail = userEmail,
                member = TeamMember(
                    id = existingId,
                    userId = currentUserId,
                    name = name,
                    email = email,
                    mobile = mobile,
                    role = role.name,
                    active = true,
                ),
            )
            _busy.value = false
            res.onSuccess {
                _snackbarMessage.value = "Team member \"$name\" added! They can now sign in with Google & switch to your firm."
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to add team member"
            }
        }
    }

    fun purchasePlaySubscription(activity: Activity?, plan: SubscriptionPlanOption) {
        val settings = appSubscriptionSettings.value
        val offerMode = settings.offerModeForProduct(plan.productId)
        val result = playBillingService.purchaseSubscription(
            activity = activity,
            productId = plan.productId,
            accountId = signedInUserId,
            offerMode = offerMode,
            activeOfferId = settings.activeOfferId,
        )
        when (result) {
            PurchaseLaunchResult.LaunchedPlaySheet -> {
                _snackbarMessage.value = "Opening Google Play Billing for ${plan.tier.titleEn}..."
            }
            is PurchaseLaunchResult.PlayUnavailableUseTestMode -> {
                if (BuildConfig.DEBUG) {
                    _snackbarMessage.value = "${result.reason} Opening Test Mode drawer..."
                    _openTestModeSignal.update { it + 1 }
                } else {
                    _snackbarMessage.value = "Google Play Billing is connecting or plan is being activated on Play Console. Please try again shortly."
                }
            }
            is PurchaseLaunchResult.Error -> {
                _snackbarMessage.value = result.message
            }
        }
    }

    fun completeQuickBusinessProfile(firmName: String, mobileNumber: String) {
        if (!isWorkspaceOwner) {
            _snackbarMessage.value = "Only the account owner can update business profile."
            return
        }
        val trimmedFirm = firmName.trim()
        val formattedMobile = IndianMobileHelper.formatPlus91(mobileNumber)
        if (trimmedFirm.length < 2) {
            _snackbarMessage.value = "Please enter your Firm / Company Name"
            return
        }
        if (!IndianMobileHelper.isValidTenDigitIndianMobile(mobileNumber)) {
            _snackbarMessage.value = "Please enter a valid 10-digit Indian mobile number"
            return
        }
        viewModelScope.launch {
            _busy.value = true
            val res = repository.completeQuickBusinessProfile(
                userId = signedInUserId,
                firmName = trimmedFirm,
                mobileNumber = formattedMobile,
                email = userEmail,
                displayName = userDisplayName,
            )
            _busy.value = false
            res.onSuccess {
                _snackbarMessage.value = "Business profile saved! ($trimmedFirm • $formattedMobile)"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to save business profile"
            }
        }
    }

    fun saveAppSubscriptionSettings(settings: AppSubscriptionSettings) {
        if (!isAppAdmin) {
            _snackbarMessage.value = "Access denied: Admin only."
            return
        }
        viewModelScope.launch {
            _busy.value = true
            val res = repository.saveAppSubscriptionSettings(settings)
            _busy.value = false
            res.onSuccess {
                _snackbarMessage.value = "Live Offer & Plan settings updated for all users!"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to update live settings"
            }
        }
    }

    fun restorePlayPurchases() {
        viewModelScope.launch {
            _busy.value = true
            val result = playBillingService.restorePurchases()
            _busy.value = false
            when (result) {
                is RestorePurchasesResult.Restored -> {
                    _snackbarMessage.value = "Restored active plan: ${result.entitlement.statusTitle}"
                }
                is RestorePurchasesResult.NoActivePurchases -> {
                    _snackbarMessage.value = result.message
                }
                is RestorePurchasesResult.Unavailable -> {
                    _snackbarMessage.value = result.reason
                }
            }
        }
    }

    fun simulateTestSubscription(tier: UserTier, cycle: BillingCycle) {
        if (!BuildConfig.DEBUG) return
        val simulated = playBillingService.simulateTestSubscription(tier, cycle)
        val targetMode = if (tier.userLimit > 1) AccountMode.MULTI_USER else AccountMode.SINGLE_USER
        if (isWorkspaceOwner) {
            viewModelScope.launch {
                repository.updateAccountMode(currentUserId, targetMode)
            }
        }
        _snackbarMessage.value =
            "Test Mode Active: ${tier.titleEn} (${cycle.labelEn} • ${simulated.productId}) — no real charge."
    }

    fun resetSubscriptionToFree() {
        if (!BuildConfig.DEBUG) return
        playBillingService.resetToFreePlan()
        if (isWorkspaceOwner) {
            viewModelScope.launch {
                repository.updateAccountMode(currentUserId, AccountMode.SINGLE_USER)
            }
        }
        _snackbarMessage.value = "Reset to Free Plan (1 User limit)."
    }

    fun deleteAccountAndData(onDeleted: () -> Unit) {
        viewModelScope.launch {
            _busy.value = true
            val dataResult = repository.deleteAccountData(signedInUserId)
            if (dataResult.isFailure) {
                _busy.value = false
                _snackbarMessage.value = dataResult.exceptionOrNull()?.localizedMessage
                    ?: "Could not delete cloud account data. Please check your connection and try again."
                return@launch
            }
            // Also delete the Firebase Auth account if recent login permits; otherwise sign out cleanly
            runCatching {
                Firebase.auth.currentUser?.delete()?.await()
            }
            _busy.value = false
            onDeleted()
        }
    }

    fun deleteTeamMember(member: TeamMember) {
        if (!isWorkspaceOwner) {
            _snackbarMessage.value = "Only the workspace owner can remove team members."
            return
        }
        viewModelScope.launch {
            _busy.value = true
            val res = repository.deleteTeamMember(currentUserId, member)
            _busy.value = false
            res.onSuccess {
                _snackbarMessage.value = "Removed ${member.name} from team workspace"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to remove team member"
            }
        }
    }

    fun launchPhonePeAutoPay(context: Context, selectedMode: AccountMode) {
        val cfg = subscriptionConfig.value
        val activeMembers = teamMembers.value.count { it.active }
        val amount = SubscriptionCalculator.calculateMonthlyFee(selectedMode, activeMembers, cfg)
        val res = SubscriptionCalculator.launchPhonePeSubscriptionPayment(
            context = context,
            config = cfg,
            amount = amount,
            mode = selectedMode,
        )
        res.onSuccess { msg ->
            _snackbarMessage.value = msg
        }.onFailure { err ->
            _snackbarMessage.value = err.localizedMessage ?: "Could not open PhonePe"
        }
    }

    fun submitPhonePeMandateRequest(
        selectedMode: AccountMode,
        phonePeUpiId: String,
        mandateReferenceId: String,
    ) {
        if (!isWorkspaceOwner) {
            _snackbarMessage.value = "Only the workspace owner can submit subscription mandate."
            return
        }
        viewModelScope.launch {
            _busy.value = true
            val cfg = subscriptionConfig.value
            val activeMembers = teamMembers.value.count { it.active }
            val seats = if (selectedMode == AccountMode.MULTI_USER) 1 + activeMembers else 1
            val amount = SubscriptionCalculator.calculateMonthlyFee(selectedMode, activeMembers, cfg)
            val company = (profileState.value as? UiState.Success)?.data?.companyName.orEmpty().ifBlank { "My Business" }
            val res = repository.submitSubscriptionMandateRequest(
                SubscriptionMandateRequest(
                    userId = signedInUserId,
                    userEmail = userEmail,
                    companyName = company,
                    accountMode = selectedMode.name,
                    teamUserCount = seats,
                    monthlyAmount = amount,
                    paymentMode = SubscriptionPaymentMode.PHONEPE_AUTOPAY.name,
                    phonePeUpiId = phonePeUpiId.trim(),
                    mandateReferenceId = mandateReferenceId.trim(),
                    status = "PENDING",
                    billingCycleDays = cfg.billingCycleDays,
                ),
            )
            _busy.value = false
            res.onSuccess {
                _snackbarMessage.value = "PhonePe Monthly AutoPay mandate submitted! Status: Pending verification."
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to submit PhonePe mandate"
            }
        }
    }

    fun reviewSubscriptionMandateRequest(request: SubscriptionMandateRequest, approve: Boolean) {
        viewModelScope.launch {
            _busy.value = true
            val res = repository.reviewSubscriptionMandateRequest(request, approve)
            _busy.value = false
            res.onSuccess {
                _snackbarMessage.value = if (approve) {
                    "Approved! ${request.companyName.ifBlank { request.userEmail }} activated for ${request.billingCycleDays} days."
                } else {
                    "Mandate request rejected."
                }
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to review mandate request"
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
        const val KEY_DISMISSED_AUTO_PARTIES_PREFIX = "dismissed_auto_parties_"
    }
}

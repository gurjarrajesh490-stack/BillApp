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
import com.example.model.Expense
import com.example.model.IndianMobileHelper
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.InvoiceTemplate
import com.example.model.LedgerDirection
import com.example.model.MonthlyReportSnapshot
import com.example.model.Party
import com.example.model.PartyLedgerPayment
import com.example.model.PaymentStatus
import com.example.model.RegisteredUserEntry
import com.example.model.ReportDateFilter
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
import com.example.util.InventoryItemAutoSyncHelper
import com.example.util.MembershipAccessGate
import com.example.util.MembershipAccessState
import com.example.util.MonthlyReportCalculator
import com.example.util.PartyAutoSyncHelper
import com.example.util.SubscriptionCalculator
import org.json.JSONArray
import java.util.Locale
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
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

    private val _appSubscriptionSettings = MutableStateFlow(AppSubscriptionSettings())
    val appSubscriptionSettings: StateFlow<AppSubscriptionSettings> = _appSubscriptionSettings.asStateFlow()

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

    // Cost-optimized session-cached StateFlows (populated via one-time get() instead of permanent onSnapshot listeners)
    private val _profileLoaded = MutableStateFlow(false)

    private val _profileState = MutableStateFlow<UiState<BusinessProfile?>>(UiState.Loading)
    val profileState: StateFlow<UiState<BusinessProfile?>> = _profileState.asStateFlow()

    private val _invoicesState = MutableStateFlow<UiState<List<Invoice>>>(UiState.Success(emptyList()))
    val invoicesState: StateFlow<UiState<List<Invoice>>> = _invoicesState.asStateFlow()

    private val _inventoryState = MutableStateFlow<UiState<List<InventoryItem>>>(UiState.Success(emptyList()))
    val inventoryState: StateFlow<UiState<List<InventoryItem>>> = _inventoryState.asStateFlow()

    private val _partiesState = MutableStateFlow<UiState<List<Party>>>(UiState.Success(emptyList()))
    val partiesState: StateFlow<UiState<List<Party>>> = _partiesState.asStateFlow()

    private val _stockMovementsState = MutableStateFlow<UiState<List<StockMovement>>>(UiState.Success(emptyList()))
    val stockMovementsState: StateFlow<UiState<List<StockMovement>>> = _stockMovementsState.asStateFlow()

    private val _expensesState = MutableStateFlow<UiState<List<Expense>>>(UiState.Success(emptyList()))
    val expensesState: StateFlow<UiState<List<Expense>>> = _expensesState.asStateFlow()

    private val _partyPaymentsState = MutableStateFlow<UiState<List<PartyLedgerPayment>>>(UiState.Success(emptyList()))
    val partyPaymentsState: StateFlow<UiState<List<PartyLedgerPayment>>> = _partyPaymentsState.asStateFlow()

    private val _subscriptionConfig = MutableStateFlow(SubscriptionPlanConfig())
    val subscriptionConfig: StateFlow<SubscriptionPlanConfig> = _subscriptionConfig.asStateFlow()

    private val _teamMembers = MutableStateFlow<List<TeamMember>>(emptyList())
    val teamMembers: StateFlow<List<TeamMember>> = _teamMembers.asStateFlow()

    private val _sharedWorkspaces = MutableStateFlow<List<WorkspaceLink>>(emptyList())
    val sharedWorkspaces: StateFlow<List<WorkspaceLink>> = _sharedWorkspaces.asStateFlow()

    private val _sharedWorkspacesLoaded = MutableStateFlow(false)
    val sharedWorkspacesLoaded: StateFlow<Boolean> = _sharedWorkspacesLoaded.asStateFlow()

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

    private val _savedShippingAddresses = MutableStateFlow<List<SavedShippingAddress>>(emptyList())
    val savedShippingAddresses: StateFlow<List<SavedShippingAddress>> = _savedShippingAddresses.asStateFlow()

    private val _savedVehicles = MutableStateFlow<List<SavedVehicle>>(emptyList())
    val savedVehicles: StateFlow<List<SavedVehicle>> = _savedVehicles.asStateFlow()

    /**
     * Read-only membership access gate derived strictly from existing profile/trial/Play Billing status.
     * While Checking or Expired, NO historical business Firestore queries are executed.
     */
    val membershipAccessState: StateFlow<MembershipAccessState> =
        combine(
            _profileLoaded,
            _profileState,
            billingEntitlement,
            _subscriptionConfig,
            _teamMembers,
        ) { loaded, profState, entitlement, cfg, members ->
            val profile = (profState as? UiState.Success)?.data
            MembershipAccessGate.evaluate(
                profileLoaded = loaded,
                profile = profile,
                entitlement = entitlement,
                config = cfg,
                teamMemberCount = members.count { it.active },
                isAppAdmin = isAppAdmin,
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = if (isAppAdmin) {
                MembershipAccessState.Active(badgeLabel = "Admin Active")
            } else {
                MembershipAccessState.Checking
            },
        )

    // Date-bounded Monthly Report session cache (prevents duplicate Firestore reads on tab/CA clicks)
    private val _periodReportsCache = MutableStateFlow<Map<String, MonthlyReportSnapshot>>(emptyMap())
    val periodReportsCache: StateFlow<Map<String, MonthlyReportSnapshot>> = _periodReportsCache.asStateFlow()

    private val _reportLoading = MutableStateFlow(false)
    val reportLoading: StateFlow<Boolean> = _reportLoading.asStateFlow()

    private val _bulkState = MutableStateFlow(BulkUploadUiState())
    val bulkState: StateFlow<BulkUploadUiState> = _bulkState.asStateFlow()

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    private var workspaceSessionLoaded = false
    private var workspaceSessionLoading = false
    private var lastWorkspaceLoadMillis = 0L
    private var lastSyncedPlanKey: String? = null
    private var teamLinksAutoSyncedThisSession = false

    private val autoPurgedMovementIds = mutableSetOf<String>()
    private val autoSyncedPartyKeys = mutableSetOf<String>()
    private val dismissedAutoPartyKeys: MutableSet<String> = readDismissedAutoPartyKeys()
    private val autoSyncedItemKeys = mutableSetOf<String>()
    private val dismissedAutoItemKeys: MutableSet<String> = readDismissedAutoItemKeys()

    init {
        playBillingService.initializeBilling()
        bootstrapLightweightMembershipMetadata()
        observeSharedWorkspacesRealtime()
        observeMembershipGateForSessionLoading()
        if (isWorkspaceOwner) {
            viewModelScope.launch {
                combine(billingEntitlement, billingConnectionStatus) { entitlement, status ->
                    entitlement to status
                }.collect { (entitlement, status) ->
                    // Do not overwrite an owner's active cloud plan with "free" while Play Billing is still connecting
                    val playReady = status == BillingConnectionStatus.CONNECTED_LIVE ||
                        status == BillingConnectionStatus.UNAVAILABLE_TEST_ONLY
                    if (!entitlement.isActive && !playReady) return@collect

                    val currentPlanId = if (entitlement.isActive && entitlement.productId.isNotBlank()) {
                        entitlement.productId
                    } else {
                        "free"
                    }
                    val planState = if (entitlement.isActive && currentPlanId != "free") "active" else "free"
                    val key = "$currentPlanId|$planState"
                    if (key != lastSyncedPlanKey) {
                        lastSyncedPlanKey = key
                        repository.syncUserSessionProfile(
                            userId = signedInUserId,
                            email = userEmail,
                            displayName = userDisplayName,
                            currentPlan = currentPlanId,
                            planStatus = planState,
                        )
                    }
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        playBillingService.endConnection()
    }

    /**
     * Step 1 on startup: ONLY fetch lightweight membership/config docs (zero business collection reads).
     * Historical business data stays completely untouched until [membershipAccessState] is Active.
     */
    private fun bootstrapLightweightMembershipMetadata() {
        viewModelScope.launch {
            _profileState.value = UiState.Loading
            val (settingsRes, configRes, workspacesRes) = coroutineScope {
                val s = async { repository.fetchAppSubscriptionSettingsOnce() }
                val c = async { repository.fetchSubscriptionConfigOnce() }
                val w = async {
                    if (userEmail.isNotBlank()) {
                        repository.fetchSharedWorkspacesOnce(userEmail)
                    } else {
                        Result.success(emptyList())
                    }
                }
                Triple(s.await(), c.await(), w.await())
            }
            settingsRes.onSuccess { _appSubscriptionSettings.value = it }
            configRes.onSuccess { _subscriptionConfig.value = it }
            workspacesRes.onSuccess {
                _sharedWorkspaces.value = it
                _sharedWorkspacesLoaded.value = true
            }.onFailure {
                _sharedWorkspacesLoaded.value = true
            }

            var profileRes = repository.fetchProfileOnce(currentUserId)
            val existingProfile = profileRes.getOrNull()
            if (isWorkspaceOwner && (existingProfile == null || existingProfile.trialStartMillis <= 0L)) {
                repository.ensureTrialInitialized(currentUserId, _subscriptionConfig.value.freeTrialDays)
                profileRes = repository.fetchProfileOnce(currentUserId)
            }
            profileRes.onSuccess { prof ->
                _profileState.value = UiState.Success(prof)
            }.onFailure { err ->
                Log.w(TAG, "Failed to load business profile", err)
                _profileState.value = UiState.Error(err.localizedMessage ?: "Failed to load business profile")
            }
            _profileLoaded.value = true
        }
    }

    /**
     * Lightweight listener on `workspace_links` scoped to the signed-in user's Gmail so newly
     * invited staff immediately detect their employer's firm without restarting the app.
     */
    private fun observeSharedWorkspacesRealtime() {
        val lookupEmail = userEmail.ifBlank { Firebase.auth.currentUser?.email.orEmpty() }.trim()
        if (lookupEmail.isBlank()) {
            _sharedWorkspacesLoaded.value = true
            return
        }
        viewModelScope.launch {
            repository.observeSharedWorkspaces(lookupEmail)
                .catch { error ->
                    if (error is CancellationException) throw error
                    Log.w(TAG, "Shared workspaces observer failed", error)
                }
                .collect { links ->
                    _sharedWorkspaces.value = links
                    _sharedWorkspacesLoaded.value = true
                }
        }
    }

    fun refreshWorkspaceNow(showFeedback: Boolean = true) {
        if (membershipAccessState.value !is MembershipAccessState.Active) return
        viewModelScope.launch {
            refreshProfileOnce()
            loadActiveWorkspaceSession(force = true)
            if (showFeedback) {
                _snackbarMessage.value = "Workspace data synced!"
            }
        }
    }

    fun refreshWorkspaceOnResume() {
        if (membershipAccessState.value !is MembershipAccessState.Active) return
        val shouldAutoRefresh = !isWorkspaceOwner || _teamMembers.value.any { it.active }
        if (!shouldAutoRefresh) return
        val now = System.currentTimeMillis()
        if (now - lastWorkspaceLoadMillis < RESUME_REFRESH_COOLDOWN_MS) return
        refreshWorkspaceNow(showFeedback = false)
    }

    private fun observeMembershipGateForSessionLoading() {
        viewModelScope.launch {
            membershipAccessState.collect { access ->
                    when (access) {
                        is MembershipAccessState.Active -> {
                            loadActiveWorkspaceSession(force = false)
                        }
                        is MembershipAccessState.Expired -> {
                            // Strictly stop serving historical records and clear in-memory caches (never delete cloud data!)
                            workspaceSessionLoaded = false
                            workspaceSessionLoading = false
                            _periodReportsCache.value = emptyMap()
                            _invoicesState.value = UiState.Success(emptyList())
                            _inventoryState.value = UiState.Success(emptyList())
                            _partiesState.value = UiState.Success(emptyList())
                            _stockMovementsState.value = UiState.Success(emptyList())
                            _expensesState.value = UiState.Success(emptyList())
                            _partyPaymentsState.value = UiState.Success(emptyList())
                            _savedShippingAddresses.value = emptyList()
                            _savedVehicles.value = emptyList()
                        }
                        MembershipAccessState.Checking -> Unit
                    }
                }
        }
    }

    /**
     * Loads the active workspace via bounded one-time get() queries ONCE per session and caches in memory.
     * Guaranteed NEVER to execute when membership is Expired or Checking.
     */
    fun loadActiveWorkspaceSession(force: Boolean = false) {
        if (membershipAccessState.value !is MembershipAccessState.Active) return
        if (!force && (workspaceSessionLoaded || workspaceSessionLoading)) return

        workspaceSessionLoading = true
        viewModelScope.launch {
            if (!workspaceSessionLoaded) {
                _invoicesState.value = UiState.Loading
                _inventoryState.value = UiState.Loading
                _partiesState.value = UiState.Loading
                _stockMovementsState.value = UiState.Loading
                _expensesState.value = UiState.Loading
                _partyPaymentsState.value = UiState.Loading
            }
            try {
                coroutineScope {
                    val invJob = async { repository.fetchInvoicesOnce(currentUserId) }
                    val itemJob = async { repository.fetchInventoryOnce(currentUserId) }
                    val partyJob = async { repository.fetchPartiesOnce(currentUserId) }
                    val movJob = async { repository.fetchStockMovementsOnce(currentUserId) }
                    val expJob = async { repository.fetchExpensesOnce(currentUserId) }
                    val payJob = async { repository.fetchPartyPaymentsOnce(currentUserId) }
                    val shipJob = async { repository.fetchShippingAddressesOnce(currentUserId) }
                    val vehJob = async { repository.fetchVehiclesOnce(currentUserId) }
                    val teamJob = async { repository.fetchTeamMembersOnce(currentUserId) }

                    invJob.await()
                        .onSuccess {
                            _invoicesState.value = UiState.Success(
                                IndianGstCalculator.sortInvoicesDescendingByNumber(it),
                            )
                        }
                        .onFailure { _invoicesState.value = UiState.Error(it.localizedMessage ?: "Failed to load invoices") }
                    itemJob.await()
                        .onSuccess { _inventoryState.value = UiState.Success(it) }
                        .onFailure { _inventoryState.value = UiState.Error(it.localizedMessage ?: "Failed to load inventory") }
                    partyJob.await()
                        .onSuccess { _partiesState.value = UiState.Success(it) }
                        .onFailure { _partiesState.value = UiState.Error(it.localizedMessage ?: "Failed to load parties") }
                    movJob.await()
                        .onSuccess { _stockMovementsState.value = UiState.Success(it) }
                        .onFailure { _stockMovementsState.value = UiState.Error(it.localizedMessage ?: "Failed to load stock ledger") }
                    expJob.await()
                        .onSuccess { _expensesState.value = UiState.Success(it) }
                        .onFailure { _expensesState.value = UiState.Error(it.localizedMessage ?: "Failed to load expenses") }
                    payJob.await()
                        .onSuccess { _partyPaymentsState.value = UiState.Success(it) }
                        .onFailure { _partyPaymentsState.value = UiState.Error(it.localizedMessage ?: "Failed to load khata payments") }
                    shipJob.await().onSuccess { _savedShippingAddresses.value = it }
                    vehJob.await().onSuccess { _savedVehicles.value = it }
                    teamJob.await().onSuccess { _teamMembers.value = it }
                }

                workspaceSessionLoaded = true
                lastWorkspaceLoadMillis = System.currentTimeMillis()
                invalidateReportCache()
                migrateLegacyPrefsQuickLists()
                if (isWorkspaceOwner && !teamLinksAutoSyncedThisSession) {
                    val activeMembers = _teamMembers.value.filter { it.active && it.email.isNotBlank() }
                    if (activeMembers.isNotEmpty()) {
                        teamLinksAutoSyncedThisSession = true
                        val prof = (_profileState.value as? UiState.Success)?.data
                        val firmName = prof?.effectiveFirmName()?.takeIf { it.isNotBlank() }
                            ?: prof?.companyName?.takeIf { it.isNotBlank() }
                            ?: "Shared Business"
                        repository.ensureTeamWorkspaceLinksSynced(
                            ownerUid = currentUserId,
                            ownerCompanyName = firmName,
                            ownerEmail = userEmail,
                            members = activeMembers,
                            existingMemberEmails = prof?.memberEmails.orEmpty(),
                        )
                    }
                }
                if (isWorkspaceOwner && repository is SyncedBillingDataStore && repository.hasPendingOfflineWrites()) {
                    autoSyncPendingOfflineData(repository)
                }
                runPostLoadAutoSyncOnce()
            } finally {
                workspaceSessionLoading = false
            }
        }
    }

    private fun invalidateReportCache() {
        _periodReportsCache.value = emptyMap()
    }

    fun periodCacheKey(filter: ReportDateFilter, customYear: Int, customMonth1Based: Int): String =
        "${filter.name}_${customYear}_${customMonth1Based}"

    /**
     * On-demand date-bounded report fetch with session caching.
     * - Blocked with ZERO Firestore reads when membership is Expired or Checking.
     * - Returns immediately with ZERO Firestore reads if the period is already cached in memory.
     * - Fetches only the date-bounded slice (`startMillis..endMillis`) on cache miss.
     */
    fun loadPeriodReport(
        filter: ReportDateFilter,
        customYear: Int,
        customMonth1Based: Int,
        forceRefresh: Boolean = false,
    ) {
        if (membershipAccessState.value !is MembershipAccessState.Active) return
        val key = periodCacheKey(filter, customYear, customMonth1Based)
        if (!forceRefresh && _periodReportsCache.value.containsKey(key)) return

        viewModelScope.launch {
            _reportLoading.value = true
            try {
                val (startMillis, endMillis, _) = MonthlyReportCalculator.resolveDateRange(
                    filter = filter,
                    customYear = customYear,
                    customMonth1Based = customMonth1Based,
                )
                val (boundedInv, boundedExp, boundedPay) = coroutineScope {
                    val invDef = async { repository.fetchInvoicesInDateRange(currentUserId, startMillis, endMillis) }
                    val expDef = async { repository.fetchExpensesInDateRange(currentUserId, startMillis, endMillis) }
                    val payDef = async { repository.fetchPartyPaymentsInDateRange(currentUserId, startMillis, endMillis) }
                    Triple(
                        invDef.await().getOrDefault(emptyList()),
                        expDef.await().getOrDefault(emptyList()),
                        payDef.await().getOrDefault(emptyList()),
                    )
                }
                val sessionInvoices = (_invoicesState.value as? UiState.Success)?.data.orEmpty()
                val sessionExpenses = (_expensesState.value as? UiState.Success)?.data.orEmpty()
                val sessionPayments = (_partyPaymentsState.value as? UiState.Success)?.data.orEmpty()
                val sessionInventory = currentInventoryList()

                val mergedInvoices = LinkedHashMap<String, Invoice>().apply {
                    sessionInvoices.forEach { put(it.id.ifBlank { "${it.invoiceNumber}_${it.invoiceDate}" }, it) }
                    boundedInv.forEach { put(it.id.ifBlank { "${it.invoiceNumber}_${it.invoiceDate}" }, it) }
                }.values.toList()

                val mergedExpenses = LinkedHashMap<String, Expense>().apply {
                    sessionExpenses.forEach { put(it.id.ifBlank { "${it.title}_${it.date}_${it.amount}" }, it) }
                    boundedExp.forEach { put(it.id.ifBlank { "${it.title}_${it.date}_${it.amount}" }, it) }
                }.values.toList()

                val mergedPayments = LinkedHashMap<String, PartyLedgerPayment>().apply {
                    sessionPayments.forEach { put(it.id.ifBlank { "${it.partyName}_${it.date}_${it.amount}" }, it) }
                    boundedPay.forEach { put(it.id.ifBlank { "${it.partyName}_${it.date}_${it.amount}" }, it) }
                }.values.toList()

                val snapshot = MonthlyReportCalculator.calculateMonthlyReport(
                    invoices = mergedInvoices,
                    inventory = sessionInventory,
                    expenses = mergedExpenses,
                    partyPayments = mergedPayments,
                    filter = filter,
                    customYear = customYear,
                    customMonth1Based = customMonth1Based,
                )
                _periodReportsCache.update { it + (key to snapshot) }
            } finally {
                _reportLoading.value = false
            }
        }
    }

    private fun ensureActiveMembershipForAction(actionLabel: String = "this action"): Boolean {
        val state = membershipAccessState.value
        if (state is MembershipAccessState.Active) return true
        _snackbarMessage.value = if (state is MembershipAccessState.Expired) {
            "Membership expired. Renew your plan to $actionLabel."
        } else {
            "Checking membership status… please wait."
        }
        return false
    }

    private suspend fun refreshProfileOnce() {
        repository.fetchProfileOnce(currentUserId).onSuccess {
            _profileState.value = UiState.Success(it)
            _profileLoaded.value = true
        }
    }

    private suspend fun refreshInvoicesOnce() {
        repository.fetchInvoicesOnce(currentUserId).onSuccess {
            _invoicesState.value = UiState.Success(
                IndianGstCalculator.sortInvoicesDescendingByNumber(it),
            )
        }
        invalidateReportCache()
    }

    private suspend fun refreshInventoryOnce() {
        repository.fetchInventoryOnce(currentUserId).onSuccess {
            _inventoryState.value = UiState.Success(it)
        }
        invalidateReportCache()
    }

    private suspend fun refreshStockMovementsOnce() {
        repository.fetchStockMovementsOnce(currentUserId).onSuccess {
            _stockMovementsState.value = UiState.Success(it)
        }
    }

    private suspend fun refreshPartiesOnce() {
        repository.fetchPartiesOnce(currentUserId).onSuccess {
            _partiesState.value = UiState.Success(it)
        }
    }

    private suspend fun refreshExpensesOnce() {
        repository.fetchExpensesOnce(currentUserId).onSuccess {
            _expensesState.value = UiState.Success(it)
        }
        invalidateReportCache()
    }

    private suspend fun refreshPartyPaymentsOnce() {
        repository.fetchPartyPaymentsOnce(currentUserId).onSuccess {
            _partyPaymentsState.value = UiState.Success(it)
        }
        invalidateReportCache()
    }

    private suspend fun refreshShippingAddressesOnce() {
        repository.fetchShippingAddressesOnce(currentUserId).onSuccess {
            _savedShippingAddresses.value = it
        }
    }

    private suspend fun refreshVehiclesOnce() {
        repository.fetchVehiclesOnce(currentUserId).onSuccess {
            _savedVehicles.value = it
        }
    }

    private suspend fun refreshTeamMembersOnce() {
        repository.fetchTeamMembersOnce(currentUserId).onSuccess {
            _teamMembers.value = it
        }
    }

    private suspend fun runPostLoadAutoSyncOnce() {
        if (membershipAccessState.value !is MembershipAccessState.Active) return
        val invoices = (_invoicesState.value as? UiState.Success)?.data ?: return
        val movements = (_stockMovementsState.value as? UiState.Success)?.data.orEmpty()
        val parties = (_partiesState.value as? UiState.Success)?.data.orEmpty()
        val inventory = (_inventoryState.value as? UiState.Success)?.data.orEmpty()

        // 1. Purge stale REVERSAL/orphan stock movements once
        val activeInvoiceIds = invoices.map { it.id }.toSet()
        val staleIds = movements.filter { mov ->
            mov.id.isNotBlank() &&
                mov.id !in autoPurgedMovementIds &&
                (
                    mov.movementType.equals("REVERSAL", ignoreCase = true) ||
                        mov.note.contains("Reversed stock", ignoreCase = true) ||
                        (mov.referenceInvoiceId.isNotBlank() && mov.referenceInvoiceId !in activeInvoiceIds)
                    )
        }.map { it.id }
        if (staleIds.isNotEmpty()) {
            autoPurgedMovementIds.addAll(staleIds)
            repository.deleteStockMovements(currentUserId, staleIds)
                .onSuccess { refreshStockMovementsOnce() }
                .onFailure { err -> Log.w(TAG, "Auto-purge of REVERSAL/orphan stock movements failed", err) }
        }

        // 2. Auto-sync missing parties from existing invoices once
        val excludedParties = HashSet<String>(dismissedAutoPartyKeys.size + autoSyncedPartyKeys.size).apply {
            addAll(dismissedAutoPartyKeys)
            addAll(autoSyncedPartyKeys)
        }
        val missingParties = PartyAutoSyncHelper.computeMissingParties(
            invoices = invoices,
            existingParties = parties,
            excludedKeys = excludedParties,
        )
        if (missingParties.isNotEmpty()) {
            missingParties.forEach { p ->
                autoSyncedPartyKeys.addAll(PartyAutoSyncHelper.keysForParty(p.name, p.gstin))
            }
            repository.savePartiesBatch(currentUserId, missingParties)
                .onSuccess { refreshPartiesOnce() }
                .onFailure { err -> Log.w(TAG, "Auto-sync of billed parties to Customers/Parties failed", err) }
        }

        // 3. Auto-sync missing items from existing invoices once
        val excludedItems = HashSet<String>(dismissedAutoItemKeys.size + autoSyncedItemKeys.size).apply {
            addAll(dismissedAutoItemKeys)
            addAll(autoSyncedItemKeys)
        }
        val missingItems = InventoryItemAutoSyncHelper.computeMissingItems(
            invoices = invoices,
            existingItems = inventory,
            excludedKeys = excludedItems,
        )
        if (missingItems.isNotEmpty()) {
            missingItems.forEach { item ->
                InventoryItemAutoSyncHelper.keyForItem(item.name)?.let { autoSyncedItemKeys.add(it) }
            }
            repository.saveInventoryItemsBatch(currentUserId, missingItems)
                .onSuccess { refreshInventoryOnce() }
                .onFailure { err -> Log.w(TAG, "Auto-sync of billed items to Inventory failed", err) }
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

    private fun readDismissedAutoItemKeys(): MutableSet<String> {
        val stored = prefs?.getStringSet("${KEY_DISMISSED_AUTO_ITEMS_PREFIX}$currentUserId", null)
        return stored?.toMutableSet() ?: mutableSetOf()
    }

    private fun persistDismissedAutoItemKeys() {
        prefs?.edit()
            ?.putStringSet(
                "${KEY_DISMISSED_AUTO_ITEMS_PREFIX}$currentUserId",
                HashSet(dismissedAutoItemKeys),
            )
            ?.apply()
    }

    private fun dismissAutoItemKeys(keys: Set<String>) {
        if (keys.isEmpty()) return
        if (dismissedAutoItemKeys.addAll(keys)) {
            persistDismissedAutoItemKeys()
        }
    }

    private fun unDismissAutoItemKeys(keys: Set<String>) {
        if (keys.isEmpty()) return
        if (dismissedAutoItemKeys.removeAll(keys)) {
            persistDismissedAutoItemKeys()
        }
    }

    private fun migrateLegacyPrefsQuickLists() {
        if (membershipAccessState.value !is MembershipAccessState.Active) return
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
                refreshShippingAddressesOnce()
                refreshVehiclesOnce()
            }
        }
    }

    private suspend fun autoSyncPendingOfflineData(syncedStore: SyncedBillingDataStore) {
        if (membershipAccessState.value !is MembershipAccessState.Active) return
        val loadedProfile = (profileState.value as? UiState.Success)?.data
        val loadedInvoices = (invoicesState.value as? UiState.Success)?.data ?: emptyList()
        val loadedParties = (partiesState.value as? UiState.Success)?.data ?: emptyList()
        val loadedInventory = (inventoryState.value as? UiState.Success)?.data ?: emptyList()
        syncedStore.syncLocalOfflineDataToCloud(
            userId = currentUserId,
            existingProfile = loadedProfile,
            existingParties = loadedParties,
            existingInventory = loadedInventory,
            existingInvoices = loadedInvoices,
            onlyIfPending = true,
        ).onSuccess { summary ->
            if (summary != null && (summary.restoredInvoices > 0 || summary.restoredParties > 0 || summary.restoredInventory > 0)) {
                loadActiveWorkspaceSession(force = true)
                _snackbarMessage.value =
                    "Cloud Sync complete: ${summary.restoredInvoices} bills, ${summary.restoredParties} parties synced"
            }
        }.onFailure { err ->
            Log.w(TAG, "Auto offline-to-cloud sync skipped/failed", err)
        }
    }

    fun syncLocalDataToCloud() {
        if (!ensureActiveMembershipForAction("sync data to cloud")) return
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
                if (summary != null) {
                    loadActiveWorkspaceSession(force = true)
                }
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
                refreshProfileOnce()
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
                refreshProfileOnce()
                _snackbarMessage.value = "${template.displayName} invoice template applied!"
                onDone()
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to apply invoice template"
            }
        }
    }

    // --- PARTY ACTIONS ---

    fun saveParty(party: Party, onDone: () -> Unit = {}) {
        if (!ensureActiveMembershipForAction("save customers or parties")) return
        viewModelScope.launch {
            _busy.value = true
            unDismissAutoPartyKeys(PartyAutoSyncHelper.keysForParty(party.name, party.gstin))
            val result = repository.saveParty(currentUserId, party)
            _busy.value = false
            result.onSuccess {
                refreshPartiesOnce()
                _snackbarMessage.value = "Party saved"
                onDone()
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to save party"
            }
        }
    }

    fun deleteParty(partyId: String) {
        if (!ensureActiveMembershipForAction("delete parties")) return
        viewModelScope.launch {
            val targetParty = (partiesState.value as? UiState.Success)?.data
                ?.firstOrNull { it.id == partyId }
            val targetKeys = targetParty?.let {
                PartyAutoSyncHelper.keysForParty(it.name, it.gstin)
            }.orEmpty()
            dismissAutoPartyKeys(targetKeys)
            val result = repository.deleteParty(currentUserId, partyId)
            result.onSuccess {
                refreshPartiesOnce()
                _snackbarMessage.value = "Party deleted"
            }.onFailure { err ->
                unDismissAutoPartyKeys(targetKeys)
                _snackbarMessage.value = err.localizedMessage ?: "Failed to delete party"
            }
        }
    }

    // --- SAVED SHIPPING ADDRESSES & VEHICLES (GADI) ---

    fun saveShippingAddress(shipping: SavedShippingAddress, showToast: Boolean = true) {
        if (!ensureActiveMembershipForAction("save shipping addresses")) return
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
                refreshShippingAddressesOnce()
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
        if (!ensureActiveMembershipForAction("delete shipping addresses")) return
        viewModelScope.launch {
            val result = repository.deleteShippingAddress(currentUserId, id)
            result.onSuccess {
                refreshShippingAddressesOnce()
                _snackbarMessage.value = "Shipping address removed"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to delete shipping address"
            }
        }
    }

    fun saveVehicle(vehicle: SavedVehicle, showToast: Boolean = true) {
        if (!ensureActiveMembershipForAction("save vehicle records")) return
        val cleanNo = vehicle.vehicleNumber.trim().uppercase(Locale.US).replace(" ", "").take(40)
        val cleanNote = vehicle.driverOrNote.trim().take(100)
        if (cleanNo.isBlank()) return

        viewModelScope.launch {
            val result = repository.saveVehicle(
                currentUserId,
                vehicle.copy(vehicleNumber = cleanNo, driverOrNote = cleanNote),
            )
            result.onSuccess {
                refreshVehiclesOnce()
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
        if (!ensureActiveMembershipForAction("delete vehicle records")) return
        viewModelScope.launch {
            val result = repository.deleteVehicle(currentUserId, id)
            result.onSuccess {
                refreshVehiclesOnce()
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
        if (!ensureActiveMembershipForAction("edit inventory")) return
        viewModelScope.launch {
            _busy.value = true
            InventoryItemAutoSyncHelper.keyForItem(item.name)?.let { unDismissAutoItemKeys(setOf(it)) }
            val result = repository.saveInventoryItem(currentUserId, item)
            _busy.value = false
            result.onSuccess {
                refreshInventoryOnce()
                _snackbarMessage.value = if (item.id.isBlank()) "Item added to inventory" else "Inventory item updated"
                onDone()
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to save item"
            }
        }
    }

    fun adjustStock(item: InventoryItem, deltaQty: Double, note: String, onDone: () -> Unit = {}) {
        if (!ensureActiveMembershipForAction("adjust stock")) return
        viewModelScope.launch {
            _busy.value = true
            val result = repository.adjustStockManually(currentUserId, item, deltaQty, note)
            _busy.value = false
            result.onSuccess {
                refreshInventoryOnce()
                refreshStockMovementsOnce()
                _snackbarMessage.value = "Stock updated for ${item.name}"
                onDone()
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to adjust stock"
            }
        }
    }

    fun quickStockIn(
        item: InventoryItem,
        addQty: Double,
        purchaseCost: Double?,
        supplierOrNote: String,
        onDone: () -> Unit = {},
    ) {
        if (!ensureActiveMembershipForAction("record stock-in")) return
        viewModelScope.launch {
            _busy.value = true
            val result = repository.quickStockIn(
                userId = currentUserId,
                item = item,
                addQty = addQty,
                purchaseCost = purchaseCost,
                supplierOrNote = supplierOrNote,
            )
            _busy.value = false
            result.onSuccess {
                refreshInventoryOnce()
                refreshStockMovementsOnce()
                val qtyStr = IndianGstCalculator.formatQty(addQty)
                _snackbarMessage.value = "Added +$qtyStr ${item.unit} to ${item.name}"
                onDone()
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to record stock-in"
            }
        }
    }

    // --- OPERATING EXPENSES ACTIONS ---

    fun saveExpense(expense: Expense, onDone: () -> Unit = {}) {
        if (!ensureActiveMembershipForAction("save expenses")) return
        viewModelScope.launch {
            _busy.value = true
            val result = repository.saveExpense(currentUserId, expense)
            _busy.value = false
            result.onSuccess {
                refreshExpensesOnce()
                _snackbarMessage.value = if (expense.id.isBlank()) "Expense added" else "Expense updated"
                onDone()
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to save expense"
            }
        }
    }

    fun deleteExpense(expenseId: String) {
        if (!ensureActiveMembershipForAction("delete expenses")) return
        viewModelScope.launch {
            val result = repository.deleteExpense(currentUserId, expenseId)
            result.onSuccess {
                refreshExpensesOnce()
                _snackbarMessage.value = "Expense deleted"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to delete expense"
            }
        }
    }

    // --- CUSTOMER / SUPPLIER KHATA (LEDGER PAYMENT) ACTIONS ---

    fun savePartyPayment(
        payment: PartyLedgerPayment,
        linkedInvoice: Invoice? = null,
        onDone: () -> Unit = {},
    ) {
        if (!ensureActiveMembershipForAction("record khata payments")) return
        viewModelScope.launch {
            _busy.value = true
            val resolvedPayment = if (linkedInvoice != null && payment.referenceInvoiceId.isBlank()) {
                payment.copy(
                    referenceInvoiceId = linkedInvoice.id,
                    referenceInvoiceNo = linkedInvoice.invoiceNumber,
                )
            } else {
                payment
            }
            val result = repository.savePartyPayment(currentUserId, resolvedPayment)
            var updatedInvoice = false
            if (result.isSuccess && linkedInvoice != null && linkedInvoice.id.isNotBlank()) {
                val existingPaymentsForInvoice = (partyPaymentsState.value as? UiState.Success)?.data
                    .orEmpty()
                    .filter { it.referenceInvoiceId == linkedInvoice.id && it.id != resolvedPayment.id }
                    .sumOf { it.amount }
                val totalPaidAfter = IndianGstCalculator.round2(existingPaymentsForInvoice + resolvedPayment.amount)
                val targetStatus = if (totalPaidAfter + 0.01 >= linkedInvoice.grandTotal) {
                    PaymentStatus.PAID
                } else {
                    PaymentStatus.PARTIAL
                }
                repository.updateInvoicePaymentStatus(
                    userId = currentUserId,
                    invoiceId = linkedInvoice.id,
                    status = targetStatus,
                    paymentMode = resolvedPayment.paymentMode,
                )
                updatedInvoice = true
            }
            _busy.value = false
            result.onSuccess {
                refreshPartyPaymentsOnce()
                if (updatedInvoice) refreshInvoicesOnce()
                val label = if (LedgerDirection.fromRaw(resolvedPayment.direction) == LedgerDirection.RECEIVED) {
                    "Payment received"
                } else {
                    "Payment recorded"
                }
                _snackbarMessage.value = "$label (₹${IndianGstCalculator.formatIndianCurrency(resolvedPayment.amount)})"
                onDone()
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to record khata payment"
            }
        }
    }

    fun deletePartyPayment(paymentId: String) {
        if (!ensureActiveMembershipForAction("delete ledger payments")) return
        viewModelScope.launch {
            val result = repository.deletePartyPayment(currentUserId, paymentId)
            result.onSuccess {
                refreshPartyPaymentsOnce()
                _snackbarMessage.value = "Ledger payment deleted"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to delete payment"
            }
        }
    }

    fun deleteInventoryItem(itemId: String) {
        if (!ensureActiveMembershipForAction("delete inventory items")) return
        viewModelScope.launch {
            val targetItem = (inventoryState.value as? UiState.Success)?.data
                ?.firstOrNull { it.id == itemId }
            val targetKeys = targetItem?.let {
                InventoryItemAutoSyncHelper.keyForItem(it.name)?.let { k -> setOf(k) }
            }.orEmpty()
            dismissAutoItemKeys(targetKeys)
            val result = repository.deleteInventoryItem(currentUserId, itemId)
            result.onSuccess {
                refreshInventoryOnce()
                _snackbarMessage.value = "Inventory item deleted"
            }.onFailure { err ->
                unDismissAutoItemKeys(targetKeys)
                _snackbarMessage.value = err.localizedMessage ?: "Failed to delete item"
            }
        }
    }

    fun deleteStockMovement(movementId: String) {
        if (!ensureActiveMembershipForAction("delete stock ledger entries")) return
        if (movementId.isBlank()) return
        viewModelScope.launch {
            val result = repository.deleteStockMovements(currentUserId, listOf(movementId))
            result.onSuccess {
                refreshStockMovementsOnce()
                _snackbarMessage.value = "Ledger entry permanently deleted"
            }.onFailure { err ->
                _snackbarMessage.value = err.localizedMessage ?: "Failed to delete ledger entry"
            }
        }
    }

    fun clearAllStockMovements() {
        if (!ensureActiveMembershipForAction("clear stock ledger")) return
        val loaded = (stockMovementsState.value as? UiState.Success)?.data ?: return
        val ids = loaded.map { it.id }.filter { it.isNotBlank() }
        if (ids.isEmpty()) return
        viewModelScope.launch {
            _busy.value = true
            val result = repository.deleteStockMovements(currentUserId, ids)
            _busy.value = false
            result.onSuccess { count ->
                refreshStockMovementsOnce()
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
        if (!ensureActiveMembershipForAction("create or edit bills")) return
        val currentInvoices = (invoicesState.value as? UiState.Success)?.data ?: emptyList()
        val currentProfile = (profileState.value as? UiState.Success)?.data ?: BusinessProfile()
        val seqCheck = IndianGstCalculator.validateInvoiceNumberSequence(
            candidate = invoice.invoiceNumber,
            billType = BillType.fromRaw(invoice.billType),
            existingInvoices = currentInvoices,
            profile = currentProfile,
            excludeInvoiceId = invoice.id,
        )
        if (!seqCheck.isValid) {
            _snackbarMessage.value = seqCheck.errorMessage
                ?: "Invoice #${invoice.invoiceNumber.trim()} is invalid. Use a sequential invoice number."
            return
        }

        viewModelScope.launch {
            _busy.value = true
            val invoiceItemKeys = InventoryItemAutoSyncHelper.keysForInvoiceItems(listOf(invoice))
            if (autoUpdateStock) {
                autoSyncedItemKeys.addAll(invoiceItemKeys)
            }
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
                val savedItemKeys = InventoryItemAutoSyncHelper.keysForInvoiceItems(listOf(saved))
                unDismissAutoItemKeys(savedItemKeys)
                val itemUpserts = InventoryItemAutoSyncHelper.computeItemUpsertsForBatch(
                    invoices = listOf(saved),
                    existingItems = currentInventoryList(),
                    allowCreateNew = !saved.stockUpdated,
                )
                if (itemUpserts.isNotEmpty()) {
                    autoSyncedItemKeys.addAll(savedItemKeys)
                    repository.saveInventoryItemsBatch(currentUserId, itemUpserts)
                        .onFailure { err ->
                            Log.w(TAG, "Auto-save items from invoice failed", err)
                        }
                }
                refreshInvoicesOnce()
                if (invoice.id.isBlank()) refreshProfileOnce()
                if (autoUpdateStock || itemUpserts.isNotEmpty()) {
                    refreshInventoryOnce()
                    refreshStockMovementsOnce()
                }
                if (partyUpsert != null) refreshPartiesOnce()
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
        if (!ensureActiveMembershipForAction("update payment status")) return
        viewModelScope.launch {
            val result = repository.updateInvoicePaymentStatus(currentUserId, invoiceId, status, paymentMode)
            result.onSuccess {
                refreshInvoicesOnce()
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
        if (!ensureActiveMembershipForAction("delete bills")) return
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
                refreshInvoicesOnce()
                if (invoice.stockUpdated) {
                    refreshInventoryOnce()
                    refreshStockMovementsOnce()
                }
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
        if (!ensureActiveMembershipForAction("delete bills")) return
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
                refreshInvoicesOnce()
                refreshInventoryOnce()
                refreshStockMovementsOnce()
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
        if (!ensureActiveMembershipForAction("restore backups")) return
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
                val restoredItemKeys = InventoryItemAutoSyncHelper.keysForInvoiceItems(bundle.invoices)
                unDismissAutoItemKeys(restoredItemKeys)
                autoSyncedItemKeys.removeAll(restoredItemKeys)
                val knownItems = existingInventory + bundle.inventory
                val missingItemsFromBackupBills = InventoryItemAutoSyncHelper.computeMissingItems(
                    invoices = bundle.invoices,
                    existingItems = knownItems,
                )
                if (missingItemsFromBackupBills.isNotEmpty()) {
                    missingItemsFromBackupBills.forEach { item ->
                        InventoryItemAutoSyncHelper.keyForItem(item.name)?.let { autoSyncedItemKeys.add(it) }
                    }
                    repository.saveInventoryItemsBatch(currentUserId, missingItemsFromBackupBills)
                        .onFailure { err ->
                            Log.w(TAG, "Auto-save items from backup invoices failed", err)
                        }
                }
                refreshProfileOnce()
                loadActiveWorkspaceSession(force = true)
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
        if (!ensureActiveMembershipForAction("import bills")) return
        val state = _bulkState.value
        val selectedInvoices = state.queue.filter { it.selected }.map { it.invoice }
        if (selectedInvoices.isEmpty()) {
            _snackbarMessage.value = "Select at least one bill to import"
            return
        }

        // Strict duplicate invoice number guard (blocks duplicates against saved bills AND inside the batch)
        val existingInvoices = (invoicesState.value as? UiState.Success)?.data ?: emptyList()
        val seenKeys = existingInvoices
            .map { it.invoiceNumber.trim().lowercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .toMutableSet()
        val uniqueToImport = mutableListOf<Invoice>()
        val skippedDuplicates = mutableListOf<String>()
        for (inv in selectedInvoices) {
            val invNo = inv.invoiceNumber.trim()
            val key = invNo.lowercase(Locale.US)
            if (key.isNotEmpty() && key in seenKeys) {
                skippedDuplicates.add(invNo)
            } else {
                if (key.isNotEmpty()) seenKeys.add(key)
                uniqueToImport.add(inv.copy(invoiceNumber = invNo))
            }
        }
        if (uniqueToImport.isEmpty()) {
            _snackbarMessage.value = "Duplicate invoice number not allowed! All ${skippedDuplicates.size} selected bill(s) already exist."
            return
        }

        viewModelScope.launch {
            _bulkState.update {
                it.copy(
                    processing = true,
                    progressMessage = "Importing ${uniqueToImport.size} bill(s) & updating stock...",
                    errorMessage = null,
                )
            }
            val bulkItemKeys = InventoryItemAutoSyncHelper.keysForInvoiceItems(uniqueToImport)
            val bulkAutoCreatesItems = state.autoUpdateStock && state.autoCreateMissingItems
            if (bulkAutoCreatesItems) {
                autoSyncedItemKeys.addAll(bulkItemKeys)
            }
            val result = repository.bulkImportInvoices(
                userId = currentUserId,
                invoices = uniqueToImport,
                existingInventory = currentInventoryList(),
                updateStock = state.autoUpdateStock,
                autoCreateMissingItems = state.autoCreateMissingItems,
            )
            result.onSuccess { count ->
                val importedKeys = uniqueToImport.flatMap { inv ->
                    PartyAutoSyncHelper.keysForParty(inv.buyerName, inv.buyerGstin)
                }.toSet()
                unDismissAutoPartyKeys(importedKeys)
                val existingParties = (partiesState.value as? UiState.Success)?.data ?: emptyList()
                val partiesToUpsert = PartyAutoSyncHelper.computePartiesToUpsertForBatch(
                    invoices = uniqueToImport,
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
                unDismissAutoItemKeys(bulkItemKeys)
                val itemsToUpsert = InventoryItemAutoSyncHelper.computeItemUpsertsForBatch(
                    invoices = uniqueToImport,
                    existingItems = currentInventoryList(),
                    allowCreateNew = !bulkAutoCreatesItems,
                )
                if (itemsToUpsert.isNotEmpty()) {
                    autoSyncedItemKeys.addAll(bulkItemKeys)
                    repository.saveInventoryItemsBatch(currentUserId, itemsToUpsert)
                        .onFailure { err ->
                            Log.w(TAG, "Auto-save items from bulk import failed", err)
                        }
                }
                refreshInvoicesOnce()
                refreshInventoryOnce()
                refreshStockMovementsOnce()
                refreshPartiesOnce()
                _bulkState.update {
                    it.copy(
                        processing = false,
                        progressMessage = "",
                        queue = it.queue.filterNot { d -> d.selected },
                    )
                }
                val skippedCount = skippedDuplicates.size + (uniqueToImport.size - count).coerceAtLeast(0)
                val dupNote = if (skippedCount > 0) {
                    " ($skippedCount duplicate invoice# skipped — duplicates not allowed)"
                } else {
                    ""
                }
                _snackbarMessage.value = if (state.autoUpdateStock) {
                    "Imported $count bill(s) & updated stock!$dupNote"
                } else {
                    "Imported $count bill(s) successfully!$dupNote"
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
                refreshProfileOnce()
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
                repository.fetchSubscriptionConfigOnce().onSuccess { _subscriptionConfig.value = it }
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
                refreshTeamMembersOnce()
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
                refreshProfileOnce()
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
                repository.fetchAppSubscriptionSettingsOnce().onSuccess { _appSubscriptionSettings.value = it }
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
                refreshProfileOnce()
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
                refreshProfileOnce()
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
                refreshTeamMembersOnce()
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
                refreshProfileOnce()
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

    private companion object {
        const val TAG = "KhataBillVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
        const val RESUME_REFRESH_COOLDOWN_MS = 20_000L
        const val PREFS_NAME = "khatabill_settings_prefs"
        const val KEY_AI_SMART_SCAN_ENABLED = "ai_smart_scan_enabled"
        const val KEY_SAVED_SHIPPING_ADDRESSES = "saved_shipping_addresses_json"
        const val KEY_SAVED_VEHICLES = "saved_vehicles_json"
        const val KEY_DISMISSED_AUTO_PARTIES_PREFIX = "dismissed_auto_parties_"
        const val KEY_DISMISSED_AUTO_ITEMS_PREFIX = "dismissed_auto_items_"
    }
}

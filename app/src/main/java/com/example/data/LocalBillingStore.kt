package com.example.data

import android.content.Context
import com.example.model.AccountMode
import com.example.model.AppSubscriptionSettings
import com.example.model.BillType
import com.example.model.BusinessProfile
import com.example.model.Expense
import com.example.model.ExpenseCategory
import com.example.model.ExpensePaymentMode
import com.example.model.IndianMobileHelper
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.InvoiceLineItem
import com.example.model.InvoiceSource
import com.example.model.InvoiceTemplate
import com.example.model.LedgerDirection
import com.example.model.Party
import com.example.model.PartyLedgerPayment
import com.example.model.PartyType
import com.example.model.PaymentStatus
import com.example.model.RegisteredUserEntry
import com.example.model.SavedShippingAddress
import com.example.model.SavedVehicle
import com.example.model.StockMovement
import com.example.model.StockMovementType
import com.example.model.SubscriptionMandateRequest
import com.example.model.SubscriptionPaymentMode
import com.example.model.SubscriptionPlanConfig
import com.example.model.SubscriptionStatus
import com.example.model.TeamMember
import com.example.model.TeamRole
import com.example.model.WorkspaceLink
import com.example.security.AppCryptoVault
import com.example.util.BackupRestoreManager
import com.example.util.BillingBackupBundle
import com.example.util.IndianGstCalculator
import com.example.util.RestoreSummary
import com.example.util.SubscriptionCalculator
import com.google.firebase.Timestamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * 100% offline-friendly local persistent store saved in app-private storage (zero permissions).
 * Used whenever the user operates in Offline Mode without Google Sign-In.
 */
class LocalBillingStore(context: Context) : BillingDataStore {

    private val appContext = context.applicationContext
    private val storeFile = File(appContext.filesDir, STORE_FILE_NAME)
    private val mutex = Mutex()

    private val _profile = MutableStateFlow<BusinessProfile?>(null)
    private val _parties = MutableStateFlow<List<Party>>(emptyList())
    private val _inventory = MutableStateFlow<List<InventoryItem>>(emptyList())
    private val _invoices = MutableStateFlow<List<Invoice>>(emptyList())
    private val _movements = MutableStateFlow<List<StockMovement>>(emptyList())
    private val _shippingAddresses = MutableStateFlow<List<SavedShippingAddress>>(emptyList())
    private val _vehicles = MutableStateFlow<List<SavedVehicle>>(emptyList())
    private val _expenses = MutableStateFlow<List<Expense>>(emptyList())
    private val _partyPayments = MutableStateFlow<List<PartyLedgerPayment>>(emptyList())
    private val _subscriptionConfig = MutableStateFlow(SubscriptionPlanConfig())
    private val _appSubscriptionSettings = MutableStateFlow(AppSubscriptionSettings())
    private val _teamMembers = MutableStateFlow<List<TeamMember>>(emptyList())
    private val _subscriptionRequests = MutableStateFlow<List<SubscriptionMandateRequest>>(emptyList())

    @Volatile
    private var pendingOfflineWrites: Boolean = false

    @Volatile
    private var lastSyncedUid: String = ""

    init {
        loadFromDiskSync()
    }

    override fun observeProfile(userId: String): Flow<BusinessProfile?> = _profile.asStateFlow()
    override fun observeInvoices(userId: String): Flow<List<Invoice>> = _invoices.asStateFlow()
    override fun observeInventory(userId: String): Flow<List<InventoryItem>> = _inventory.asStateFlow()
    override fun observeParties(userId: String): Flow<List<Party>> = _parties.asStateFlow()
    override fun observeStockMovements(userId: String): Flow<List<StockMovement>> = _movements.asStateFlow()
    override fun observeShippingAddresses(userId: String): Flow<List<SavedShippingAddress>> = _shippingAddresses.asStateFlow()
    override fun observeVehicles(userId: String): Flow<List<SavedVehicle>> = _vehicles.asStateFlow()
    override fun observeExpenses(userId: String): Flow<List<Expense>> = _expenses.asStateFlow()
    override fun observePartyPayments(userId: String): Flow<List<PartyLedgerPayment>> = _partyPayments.asStateFlow()
    override fun observeSubscriptionConfig(): Flow<SubscriptionPlanConfig> = _subscriptionConfig.asStateFlow()
    override fun observeAppSubscriptionSettings(): Flow<AppSubscriptionSettings> = _appSubscriptionSettings.asStateFlow()
    override fun observeAllRegisteredUsers(): Flow<List<RegisteredUserEntry>> = flowOf(emptyList())
    override fun observeTeamMembers(userId: String): Flow<List<TeamMember>> = _teamMembers.asStateFlow()
    override fun observeSharedWorkspaces(memberEmail: String): Flow<List<WorkspaceLink>> = flowOf(emptyList())
    override fun observeSubscriptionRequests(userId: String, isAdmin: Boolean): Flow<List<SubscriptionMandateRequest>> =
        _subscriptionRequests.asStateFlow()

    override suspend fun fetchProfileOnce(userId: String): Result<BusinessProfile?> = Result.success(_profile.value)

    override suspend fun fetchInvoicesOnce(userId: String, limit: Long): Result<List<Invoice>> =
        Result.success(
            if (limit > 0L) _invoices.value.take(limit.toInt()) else _invoices.value,
        )

    override suspend fun fetchInvoicesInDateRange(
        userId: String,
        startMillis: Long,
        endMillis: Long,
    ): Result<List<Invoice>> = Result.success(
        _invoices.value.filter { inv ->
            val ms = IndianGstCalculator.parseInvoiceDateMillis(inv.invoiceDate)
                ?: inv.createdAt?.toDate()?.time
                ?: return@filter false
            ms in startMillis..endMillis
        },
    )

    override suspend fun fetchInventoryOnce(userId: String): Result<List<InventoryItem>> =
        Result.success(_inventory.value)

    override suspend fun fetchPartiesOnce(userId: String): Result<List<Party>> =
        Result.success(_parties.value)

    override suspend fun fetchStockMovementsOnce(userId: String, limit: Long): Result<List<StockMovement>> =
        Result.success(_movements.value.take(limit.toInt().coerceAtLeast(1)))

    override suspend fun fetchShippingAddressesOnce(userId: String): Result<List<SavedShippingAddress>> =
        Result.success(_shippingAddresses.value)

    override suspend fun fetchVehiclesOnce(userId: String): Result<List<SavedVehicle>> =
        Result.success(_vehicles.value)

    override suspend fun fetchExpensesOnce(userId: String, limit: Long): Result<List<Expense>> =
        Result.success(
            if (limit > 0L) _expenses.value.take(limit.toInt()) else _expenses.value,
        )

    override suspend fun fetchExpensesInDateRange(
        userId: String,
        startMillis: Long,
        endMillis: Long,
    ): Result<List<Expense>> = Result.success(
        _expenses.value.filter { exp ->
            val ms = IndianGstCalculator.parseInvoiceDateMillis(exp.date)
                ?: exp.createdAt?.toDate()?.time
                ?: return@filter false
            ms in startMillis..endMillis
        },
    )

    override suspend fun fetchPartyPaymentsOnce(userId: String, limit: Long): Result<List<PartyLedgerPayment>> =
        Result.success(
            if (limit > 0L) _partyPayments.value.take(limit.toInt()) else _partyPayments.value,
        )

    override suspend fun fetchPartyPaymentsInDateRange(
        userId: String,
        startMillis: Long,
        endMillis: Long,
    ): Result<List<PartyLedgerPayment>> = Result.success(
        _partyPayments.value.filter { pay ->
            val ms = IndianGstCalculator.parseInvoiceDateMillis(pay.date)
                ?: pay.createdAt?.toDate()?.time
                ?: return@filter false
            ms in startMillis..endMillis
        },
    )

    override suspend fun fetchSubscriptionConfigOnce(): Result<SubscriptionPlanConfig> =
        Result.success(_subscriptionConfig.value)

    override suspend fun fetchAppSubscriptionSettingsOnce(): Result<AppSubscriptionSettings> =
        Result.success(_appSubscriptionSettings.value)

    override suspend fun fetchTeamMembersOnce(userId: String): Result<List<TeamMember>> =
        Result.success(_teamMembers.value)

    override suspend fun fetchSharedWorkspacesOnce(memberEmail: String): Result<List<WorkspaceLink>> =
        Result.success(emptyList())

    fun localBrandingMedia(): Pair<String, String> =
        (_profile.value?.logoBase64.orEmpty()) to (_profile.value?.signatureBase64.orEmpty())

    suspend fun saveLocalBrandingMedia(userId: String, logoBase64: String, signatureBase64: String) =
        mutex.withLock {
            val base = _profile.value ?: BusinessProfile(userId = userId)
            _profile.value = base.copy(
                logoBase64 = logoBase64.take(150000),
                signatureBase64 = signatureBase64.take(150000),
            )
            persistToDisk()
        }

    fun hasPendingOfflineWrites(): Boolean = pendingOfflineWrites && hasAnyLocalData()

    fun hasAnyLocalData(): Boolean =
        _profile.value != null ||
            _parties.value.isNotEmpty() ||
            _inventory.value.isNotEmpty() ||
            _invoices.value.isNotEmpty() ||
            _shippingAddresses.value.isNotEmpty() ||
            _vehicles.value.isNotEmpty()

    suspend fun snapshotAsBackupBundle(): BillingBackupBundle = mutex.withLock {
        val nextCounter = BackupRestoreManager.computeNextInvoiceCounter(
            profileNextCounter = _profile.value?.nextInvoiceNumber,
            invoices = _invoices.value,
        )
        BillingBackupBundle(
            latestInvoiceCounter = nextCounter,
            businessProfile = _profile.value?.copy(nextInvoiceNumber = nextCounter),
            parties = _parties.value,
            inventory = _inventory.value,
            invoices = _invoices.value,
            savedShippingAddresses = _shippingAddresses.value,
            savedVehicles = _vehicles.value,
        )
    }

    suspend fun markOfflineWritesSynced(uid: String) = mutex.withLock {
        pendingOfflineWrites = false
        lastSyncedUid = uid
        persistToDisk()
    }

    suspend fun mirrorProfileFromCloud(uid: String, profile: BusinessProfile?) = mutex.withLock {
        if (profile != null) {
            _profile.value = profile
            lastSyncedUid = uid
            persistToDisk()
        }
    }

    suspend fun mirrorPartiesFromCloud(uid: String, parties: List<Party>) = mutex.withLock {
        _parties.value = parties
        lastSyncedUid = uid
        persistToDisk()
    }

    suspend fun mirrorInventoryFromCloud(uid: String, inventory: List<InventoryItem>) = mutex.withLock {
        _inventory.value = inventory
        lastSyncedUid = uid
        persistToDisk()
    }

    suspend fun mirrorInvoicesFromCloud(uid: String, invoices: List<Invoice>) = mutex.withLock {
        _invoices.value = IndianGstCalculator.sortInvoicesDescendingByNumber(invoices)
        lastSyncedUid = uid
        persistToDisk()
    }

    suspend fun mirrorMovementsFromCloud(uid: String, movements: List<StockMovement>) = mutex.withLock {
        _movements.value = movements.take(300)
        lastSyncedUid = uid
        persistToDisk()
    }

    suspend fun mirrorShippingAddressesFromCloud(uid: String, list: List<SavedShippingAddress>) = mutex.withLock {
        _shippingAddresses.value = list
        lastSyncedUid = uid
        persistToDisk()
    }

    suspend fun mirrorVehiclesFromCloud(uid: String, list: List<SavedVehicle>) = mutex.withLock {
        _vehicles.value = list
        lastSyncedUid = uid
        persistToDisk()
    }

    suspend fun mirrorExpensesFromCloud(uid: String, list: List<Expense>) = mutex.withLock {
        _expenses.value = list
        lastSyncedUid = uid
        persistToDisk()
    }

    suspend fun mirrorPartyPaymentsFromCloud(uid: String, list: List<PartyLedgerPayment>) = mutex.withLock {
        _partyPayments.value = list
        lastSyncedUid = uid
        persistToDisk()
    }

    override suspend fun saveProfile(userId: String, profile: BusinessProfile): Result<Unit> =
        mutex.withLock {
            runCatching {
                val now = Timestamp.now()
                val existing = _profile.value
                val saved = profile.copy(
                    id = userId,
                    userId = userId,
                    companyName = profile.companyName.trim().ifBlank { "My Business" }.take(150),
                    address = profile.address.trim().take(400),
                    city = profile.city.trim().take(100),
                    state = profile.state.trim().ifBlank { "Rajasthan" }.take(100),
                    email = profile.email.trim().take(150),
                    gstin = profile.gstin.trim().uppercase(Locale.US).take(20),
                    mobile = profile.mobile.trim().take(30),
                    bankName = profile.bankName.trim().take(150),
                    accountNo = profile.accountNo.trim().take(50),
                    ifscCode = profile.ifscCode.trim().uppercase(Locale.US).take(20),
                    panNo = profile.panNo.trim().uppercase(Locale.US).take(20),
                    declaration = profile.declaration.trim().ifBlank { BusinessProfile.DEFAULT_DECLARATION }.take(500),
                    jurisdiction = profile.jurisdiction.trim().take(120),
                    signatoryName = profile.signatoryName.trim().ifBlank { "Authorised Signatory" }.take(100),
                    invoicePrefix = profile.invoicePrefix.trim().take(20),
                    nextInvoiceNumber = profile.nextInvoiceNumber.coerceIn(1L, 99999999L),
                    logoBase64 = profile.logoBase64.take(150000),
                    signatureBase64 = profile.signatureBase64.take(150000),
                    invoiceTemplate = InvoiceTemplate.fromRaw(profile.invoiceTemplate).name,
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now,
                )
                _profile.value = saved
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
            }
        }

    override suspend fun syncUserSessionProfile(
        userId: String,
        email: String,
        displayName: String,
        currentPlan: String,
        planStatus: String,
    ): Result<Unit> = mutex.withLock {
        runCatching {
            val now = Timestamp.now()
            val cur = _profile.value ?: BusinessProfile(id = userId, userId = userId, companyName = "My Business")
            _profile.value = cur.copy(
                uid = userId,
                email = cur.email.ifBlank { email.trim() },
                displayName = displayName.trim().ifBlank { cur.displayName },
                currentPlan = currentPlan,
                planStatus = planStatus,
                lastActive = now,
                updatedAt = now,
            )
            persistToDisk()
        }
    }

    override suspend fun completeQuickBusinessProfile(
        userId: String,
        firmName: String,
        mobileNumber: String,
        email: String,
        displayName: String,
    ): Result<Unit> = mutex.withLock {
        runCatching {
            val cleanFirm = firmName.trim().take(150)
            require(cleanFirm.isNotBlank()) { "Please enter your Firm / Company Name." }
            val ten = IndianMobileHelper.extractTenDigits(mobileNumber)
            require(ten.length == 10) { "Please enter a valid 10-digit Indian mobile number." }
            val now = Timestamp.now()
            val cur = _profile.value ?: BusinessProfile(id = userId, userId = userId, createdAt = now)
            _profile.value = cur.copy(
                uid = userId,
                companyName = cleanFirm,
                firmName = cleanFirm,
                mobile = ten,
                mobileNumber = "+91 $ten",
                email = cur.email.ifBlank { email.trim() },
                displayName = displayName.trim().ifBlank { cur.displayName },
                lastActive = now,
                updatedAt = now,
            )
            markOfflineDirtyIfNeeded(userId)
            persistToDisk()
        }
    }

    override suspend fun saveAppSubscriptionSettings(settings: AppSubscriptionSettings): Result<Unit> =
        mutex.withLock {
            runCatching {
                _appSubscriptionSettings.value = settings.copy(updatedAt = Timestamp.now())
            }
        }

    override suspend fun ensureTrialInitialized(userId: String, freeTrialDays: Int): Result<Unit> =
        mutex.withLock {
            runCatching {
                val now = Timestamp.now()
                val nowMs = System.currentTimeMillis()
                val days = freeTrialDays.coerceIn(1, 30)
                val cur = _profile.value
                if (cur == null) {
                    _profile.value = BusinessProfile(
                        id = userId,
                        userId = userId,
                        companyName = "My Business",
                        accountMode = AccountMode.SINGLE_USER.name,
                        subscriptionStatus = SubscriptionStatus.TRIAL.name,
                        trialStartMillis = nowMs,
                        trialEndMillis = nowMs + days * SubscriptionCalculator.MILLIS_PER_DAY,
                        paymentMode = SubscriptionPaymentMode.PHONEPE_AUTOPAY.name,
                        createdAt = now,
                        updatedAt = now,
                    )
                    persistToDisk()
                } else if (cur.trialStartMillis == 0L || cur.trialEndMillis == 0L) {
                    _profile.value = cur.copy(
                        trialStartMillis = cur.trialStartMillis.takeIf { it > 0L } ?: nowMs,
                        trialEndMillis = cur.trialEndMillis.takeIf { it > 0L }
                            ?: (nowMs + days * SubscriptionCalculator.MILLIS_PER_DAY),
                        paymentMode = SubscriptionPaymentMode.PHONEPE_AUTOPAY.name,
                        updatedAt = now,
                    )
                    persistToDisk()
                }
            }
        }

    override suspend fun updateAccountMode(userId: String, accountMode: AccountMode): Result<Unit> =
        mutex.withLock {
            runCatching {
                val now = Timestamp.now()
                val cur = _profile.value ?: BusinessProfile(id = userId, userId = userId, companyName = "My Business")
                _profile.value = cur.copy(accountMode = accountMode.name, updatedAt = now)
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
            }
        }

    override suspend fun saveSubscriptionConfig(config: SubscriptionPlanConfig): Result<Unit> =
        mutex.withLock {
            runCatching {
                require(SubscriptionCalculator.isValidHttpsUrl(config.phonePeMandateUrl)) {
                    "PhonePe AutoPay Mandate URL must start with https://"
                }
                _subscriptionConfig.value = config.copy(updatedAt = Timestamp.now())
            }
        }

    override suspend fun saveTeamMember(
        ownerUid: String,
        ownerCompanyName: String,
        ownerEmail: String,
        member: TeamMember,
    ): Result<Unit> = mutex.withLock {
        runCatching {
            val cleanName = member.name.trim().take(120)
            val cleanEmail = member.email.trim().lowercase(Locale.US).take(150)
            require(cleanName.isNotEmpty()) { "Team member name is required." }
            require(SubscriptionCalculator.isValidEmail(cleanEmail)) { "Enter a valid Google email address." }
            val now = Timestamp.now()
            val list = _teamMembers.value.toMutableList()
            val id = member.id.ifBlank { newId() }
            val idx = list.indexOfFirst { it.id == id }
            val saved = member.copy(
                id = id,
                userId = ownerUid,
                name = cleanName,
                email = cleanEmail,
                mobile = member.mobile.trim().take(30),
                role = TeamRole.fromRaw(member.role).name,
                createdAt = if (idx >= 0) list[idx].createdAt ?: now else now,
                updatedAt = now,
            )
            if (idx >= 0) list[idx] = saved else list.add(0, saved)
            _teamMembers.value = list
            val activeEmails = list.filter { it.active }.map { it.email }.distinct().take(20)
            val cur = _profile.value ?: BusinessProfile(id = ownerUid, userId = ownerUid, companyName = "My Business")
            _profile.value = cur.copy(
                accountMode = AccountMode.MULTI_USER.name,
                memberEmails = activeEmails,
                updatedAt = now,
            )
            persistToDisk()
        }
    }

    override suspend fun deleteTeamMember(ownerUid: String, member: TeamMember): Result<Unit> =
        mutex.withLock {
            runCatching {
                val updated = _teamMembers.value.filterNot { it.id == member.id }
                _teamMembers.value = updated
                val activeEmails = updated.filter { it.active }.map { it.email }.distinct().take(20)
                _profile.value = _profile.value?.copy(
                    memberEmails = activeEmails,
                    accountMode = if (activeEmails.isEmpty()) AccountMode.SINGLE_USER.name else AccountMode.MULTI_USER.name,
                    updatedAt = Timestamp.now(),
                )
                persistToDisk()
            }
        }

    override suspend fun submitSubscriptionMandateRequest(request: SubscriptionMandateRequest): Result<Unit> =
        mutex.withLock {
            runCatching {
                val mandateRef = request.mandateReferenceId.trim().take(100)
                require(mandateRef.length >= 4) { "Please enter your PhonePe Transaction / Mandate Reference ID." }
                val now = Timestamp.now()
                val saved = request.copy(
                    id = request.id.ifBlank { newId() },
                    mandateReferenceId = mandateRef,
                    status = "PENDING",
                    createdAt = now,
                    updatedAt = now,
                )
                _subscriptionRequests.value = listOf(saved) + _subscriptionRequests.value
                val cur = _profile.value ?: BusinessProfile(id = request.userId, userId = request.userId, companyName = "My Business")
                _profile.value = cur.copy(
                    accountMode = AccountMode.fromRaw(request.accountMode).name,
                    subscriptionStatus = SubscriptionStatus.PENDING_MANDATE.name,
                    phonePeUpiId = request.phonePeUpiId.trim().take(100),
                    mandateReferenceId = mandateRef,
                    updatedAt = now,
                )
                persistToDisk()
            }
        }

    override suspend fun reviewSubscriptionMandateRequest(
        request: SubscriptionMandateRequest,
        approve: Boolean,
    ): Result<Unit> = mutex.withLock {
        runCatching {
            val now = Timestamp.now()
            val newStatus = if (approve) "APPROVED" else "REJECTED"
            _subscriptionRequests.value = _subscriptionRequests.value.map {
                if (it.id == request.id) it.copy(status = newStatus, updatedAt = now) else it
            }
            if (approve) {
                val cycleDays = request.billingCycleDays.coerceIn(7, 365)
                val expiresMs = System.currentTimeMillis() + cycleDays * SubscriptionCalculator.MILLIS_PER_DAY
                _profile.value = (_profile.value ?: BusinessProfile()).copy(
                    subscriptionStatus = SubscriptionStatus.ACTIVE.name,
                    subscriptionExpiresMillis = expiresMs,
                    autoPayEnabled = true,
                    mandateReferenceId = request.mandateReferenceId,
                    accountMode = AccountMode.fromRaw(request.accountMode).name,
                    updatedAt = now,
                )
                persistToDisk()
            }
        }
    }

    override suspend fun saveParty(userId: String, party: Party): Result<Unit> =
        mutex.withLock {
            runCatching {
                val name = party.name.trim().take(150)
                require(name.isNotEmpty()) { "Party name is required." }
                val now = Timestamp.now()
                val list = _parties.value.toMutableList()
                val id = party.id.ifBlank { newId() }
                val existingIdx = list.indexOfFirst { it.id == id }
                val saved = party.copy(
                    id = id,
                    userId = userId,
                    name = name,
                    partyType = PartyType.fromRaw(party.partyType).name,
                    address = party.address.trim().take(400),
                    cityPin = party.cityPin.trim().take(150),
                    state = party.state.trim().take(100),
                    gstin = party.gstin.trim().uppercase(Locale.US).take(20),
                    mobile = party.mobile.trim().take(30),
                    email = party.email.trim().take(150),
                    consigneeName = party.consigneeName.trim().take(150),
                    consigneeAddress = party.consigneeAddress.trim().take(300),
                    consigneeState = party.consigneeState.trim().take(100),
                    createdAt = if (existingIdx >= 0) list[existingIdx].createdAt ?: now else now,
                    updatedAt = now,
                )
                if (existingIdx >= 0) list[existingIdx] = saved else list.add(saved)
                _parties.value = list.sortedBy { it.name.lowercase(Locale.US) }
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
            }
        }

    override suspend fun savePartiesBatch(userId: String, parties: List<Party>): Result<Int> =
        mutex.withLock {
            runCatching {
                val valid = parties.filter { it.name.trim().isNotEmpty() }
                if (valid.isEmpty()) return@runCatching 0
                val now = Timestamp.now()
                val list = _parties.value.toMutableList()
                var count = 0
                for (party in valid) {
                    val name = party.name.trim().take(150)
                    val id = party.id.ifBlank { newId() }
                    val existingIdx = list.indexOfFirst { it.id == id }
                    val saved = party.copy(
                        id = id,
                        userId = userId,
                        name = name,
                        partyType = PartyType.fromRaw(party.partyType).name,
                        address = party.address.trim().take(400),
                        cityPin = party.cityPin.trim().take(150),
                        state = party.state.trim().take(100),
                        gstin = party.gstin.trim().uppercase(Locale.US).take(20),
                        mobile = party.mobile.trim().take(30),
                        email = party.email.trim().take(150),
                        consigneeName = party.consigneeName.trim().take(150),
                        consigneeAddress = party.consigneeAddress.trim().take(300),
                        consigneeState = party.consigneeState.trim().take(100),
                        createdAt = if (existingIdx >= 0) list[existingIdx].createdAt ?: now else now,
                        updatedAt = now,
                    )
                    if (existingIdx >= 0) list[existingIdx] = saved else list.add(saved)
                    count++
                }
                _parties.value = list.sortedBy { it.name.lowercase(Locale.US) }
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
                count
            }
        }

    override suspend fun deleteParty(userId: String, partyId: String): Result<Unit> =
        mutex.withLock {
            runCatching {
                _parties.value = _parties.value.filterNot { it.id == partyId }
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
            }
        }

    override suspend fun saveShippingAddress(userId: String, shipping: SavedShippingAddress): Result<Unit> =
        mutex.withLock {
            runCatching {
                val cleanName = shipping.name.trim().take(150)
                val cleanAddress = shipping.address.trim().take(300)
                val cleanState = shipping.state.trim().take(100)
                require(cleanName.isNotEmpty() || cleanAddress.isNotEmpty()) {
                    "Shipping name or address is required."
                }
                val now = Timestamp.now()
                val list = _shippingAddresses.value.toMutableList()
                val key = "${cleanName.lowercase(Locale.US)}|${cleanAddress.lowercase(Locale.US)}"
                val existingIdx = list.indexOfFirst {
                    (shipping.id.isNotBlank() && it.id == shipping.id) ||
                        "${it.name.trim().lowercase(Locale.US)}|${it.address.trim().lowercase(Locale.US)}" == key
                }
                val id = if (existingIdx >= 0) list[existingIdx].id else shipping.id.ifBlank { newId() }
                val saved = SavedShippingAddress(
                    id = id,
                    userId = userId,
                    name = cleanName,
                    address = cleanAddress,
                    state = cleanState,
                    createdAt = if (existingIdx >= 0) list[existingIdx].createdAt ?: now else now,
                    updatedAt = now,
                )
                if (existingIdx >= 0) list[existingIdx] = saved else list.add(0, saved)
                _shippingAddresses.value = list.sortedBy { it.name.ifBlank { it.address }.lowercase(Locale.US) }
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
            }
        }

    override suspend fun deleteShippingAddress(userId: String, addressId: String): Result<Unit> =
        mutex.withLock {
            runCatching {
                _shippingAddresses.value = _shippingAddresses.value.filterNot { it.id == addressId }
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
            }
        }

    override suspend fun saveVehicle(userId: String, vehicle: SavedVehicle): Result<Unit> =
        mutex.withLock {
            runCatching {
                val cleanNo = vehicle.vehicleNumber.trim().uppercase(Locale.US).replace(" ", "").take(40)
                val cleanNote = vehicle.driverOrNote.trim().take(100)
                require(cleanNo.isNotEmpty()) { "Vehicle number is required." }
                val now = Timestamp.now()
                val list = _vehicles.value.toMutableList()
                val existingIdx = list.indexOfFirst {
                    (vehicle.id.isNotBlank() && it.id == vehicle.id) ||
                        it.vehicleNumber.trim().equals(cleanNo, ignoreCase = true)
                }
                val id = if (existingIdx >= 0) list[existingIdx].id else vehicle.id.ifBlank { newId() }
                val saved = SavedVehicle(
                    id = id,
                    userId = userId,
                    vehicleNumber = cleanNo,
                    driverOrNote = cleanNote.ifBlank { if (existingIdx >= 0) list[existingIdx].driverOrNote else "" },
                    createdAt = if (existingIdx >= 0) list[existingIdx].createdAt ?: now else now,
                    updatedAt = now,
                )
                if (existingIdx >= 0) list[existingIdx] = saved else list.add(0, saved)
                _vehicles.value = list.sortedBy { it.vehicleNumber }
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
            }
        }

    override suspend fun deleteVehicle(userId: String, vehicleId: String): Result<Unit> =
        mutex.withLock {
            runCatching {
                _vehicles.value = _vehicles.value.filterNot { it.id == vehicleId }
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
            }
        }

    override suspend fun saveInventoryItem(userId: String, item: InventoryItem): Result<String> =
        mutex.withLock {
            runCatching {
                val id = upsertInventoryInternal(userId, item, recordOpeningMovement = item.id.isBlank())
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
                id
            }
        }

    override suspend fun saveInventoryItemsBatch(
        userId: String,
        items: List<InventoryItem>,
    ): Result<Int> =
        mutex.withLock {
            runCatching {
                val valid = items.filter { it.name.trim().isNotEmpty() }
                if (valid.isEmpty()) return@runCatching 0
                val now = Timestamp.now()
                val list = _inventory.value.toMutableList()
                var count = 0
                for (item in valid) {
                    val name = item.name.trim().take(150)
                    val unit = item.unit.trim().uppercase(Locale.US).ifBlank { "PCS" }.take(20)
                    val saleRate = IndianGstCalculator.round2(item.saleRate.coerceIn(0.0, 999999999.0))
                    val purchaseRate = IndianGstCalculator.round2(item.purchaseRate.coerceIn(0.0, 999999999.0))
                    val gstRate = IndianGstCalculator.round2(item.gstRate.coerceIn(0.0, 100.0))
                    val id = item.id.ifBlank { newId() }
                    val existingIdx = list.indexOfFirst { it.id == id }
                    if (existingIdx >= 0) {
                        val existing = list[existingIdx]
                        list[existingIdx] = existing.copy(
                            name = name,
                            hsnSac = item.hsnSac.trim().take(20),
                            unit = unit,
                            saleRate = saleRate,
                            purchaseRate = purchaseRate,
                            gstRate = gstRate,
                            updatedAt = now,
                        )
                    } else {
                        list.add(
                            item.copy(
                                id = id,
                                userId = userId,
                                name = name,
                                hsnSac = item.hsnSac.trim().take(20),
                                unit = unit,
                                currentStock = IndianGstCalculator.round3(item.currentStock.coerceIn(-999999999.0, 999999999.0)),
                                minStockAlert = IndianGstCalculator.round3(item.minStockAlert.coerceIn(0.0, 999999999.0)),
                                saleRate = saleRate,
                                purchaseRate = purchaseRate,
                                gstRate = gstRate,
                                category = item.category.trim().take(80),
                                description = item.description.trim().take(300),
                                createdAt = now,
                                updatedAt = now,
                            ),
                        )
                    }
                    count++
                }
                _inventory.value = list.sortedBy { it.name.lowercase(Locale.US) }
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
                count
            }
        }

    override suspend fun adjustStockManually(
        userId: String,
        item: InventoryItem,
        deltaQty: Double,
        note: String,
    ): Result<Unit> =
        mutex.withLock {
            runCatching {
                val list = _inventory.value.toMutableList()
                val idx = list.indexOfFirst { it.id == item.id }
                require(idx >= 0) { "Inventory item not found." }
                val now = Timestamp.now()
                val current = list[idx]
                val newBalance = IndianGstCalculator.round3(current.currentStock + deltaQty)
                list[idx] = current.copy(currentStock = newBalance, updatedAt = now)
                _inventory.value = list.sortedBy { it.name.lowercase(Locale.US) }

                val moveType = if (deltaQty >= 0) StockMovementType.ADJUST_IN else StockMovementType.ADJUST_OUT
                appendMovementInternal(
                    userId = userId,
                    itemId = current.id,
                    itemName = current.name,
                    hsnSac = current.hsnSac,
                    unit = current.unit,
                    movementType = moveType,
                    quantityDelta = IndianGstCalculator.round3(deltaQty),
                    balanceAfter = newBalance,
                    note = note.trim().ifBlank { if (deltaQty >= 0) "Manual stock added" else "Manual stock reduced" },
                )
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
            }
        }

    override suspend fun deleteInventoryItem(userId: String, itemId: String): Result<Unit> =
        mutex.withLock {
            runCatching {
                _inventory.value = _inventory.value.filterNot { it.id == itemId }
                _movements.value = _movements.value.filterNot { it.itemId == itemId }
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
            }
        }

    override suspend fun quickStockIn(
        userId: String,
        item: InventoryItem,
        addQty: Double,
        purchaseCost: Double?,
        supplierOrNote: String,
    ): Result<Unit> =
        mutex.withLock {
            runCatching {
                val list = _inventory.value.toMutableList()
                val idx = list.indexOfFirst { it.id == item.id }
                require(idx >= 0) { "Inventory item not found." }
                require(addQty > 0.0) { "Purchase quantity must be greater than zero." }
                val now = Timestamp.now()
                val current = list[idx]
                val newBalance = IndianGstCalculator.round3(current.currentStock + addQty)
                val updatedCost = if (purchaseCost != null && purchaseCost > 0.0) {
                    IndianGstCalculator.round2(purchaseCost)
                } else {
                    current.purchaseRate
                }
                list[idx] = current.copy(
                    currentStock = newBalance,
                    purchaseRate = updatedCost,
                    updatedAt = now,
                )
                _inventory.value = list.sortedBy { it.name.lowercase(Locale.US) }
                appendMovementInternal(
                    userId = userId,
                    itemId = current.id,
                    itemName = current.name,
                    hsnSac = current.hsnSac,
                    unit = current.unit,
                    movementType = StockMovementType.PURCHASE_IN,
                    quantityDelta = IndianGstCalculator.round3(addQty),
                    balanceAfter = newBalance,
                    partyName = supplierOrNote.trim().take(150),
                    note = supplierOrNote.trim().ifBlank { "Quick Stock In / Purchase Entry" }.take(300),
                )
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
            }
        }

    override suspend fun saveExpense(userId: String, expense: Expense): Result<Unit> =
        mutex.withLock {
            runCatching {
                val title = expense.title.trim().take(150)
                require(title.isNotEmpty()) { "Expense title is required." }
                val amount = IndianGstCalculator.round2(expense.amount.coerceIn(0.0, 999999999.0))
                require(amount >= 0.01) { "Expense amount must be greater than ₹0." }
                val now = Timestamp.now()
                val list = _expenses.value.toMutableList()
                val id = expense.id.ifBlank { newId() }
                val idx = list.indexOfFirst { it.id == id }
                val saved = expense.copy(
                    id = id,
                    userId = userId,
                    title = title,
                    category = ExpenseCategory.fromRaw(expense.category).name,
                    amount = amount,
                    paymentMode = ExpensePaymentMode.fromRaw(expense.paymentMode).name,
                    date = IndianGstCalculator.formatDisplayDate(expense.date).ifBlank { IndianGstCalculator.todayFormatted() }.take(30),
                    gstInput = IndianGstCalculator.round2(expense.gstInput.coerceIn(0.0, 999999999.0)),
                    receiptRef = expense.receiptRef.trim().take(200),
                    notes = expense.notes.trim().take(300),
                    createdAt = if (idx >= 0) list[idx].createdAt ?: now else now,
                    updatedAt = now,
                )
                if (idx >= 0) list[idx] = saved else list.add(0, saved)
                _expenses.value = list
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
            }
        }

    override suspend fun deleteExpense(userId: String, expenseId: String): Result<Unit> =
        mutex.withLock {
            runCatching {
                _expenses.value = _expenses.value.filterNot { it.id == expenseId }
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
            }
        }

    override suspend fun savePartyPayment(userId: String, payment: PartyLedgerPayment): Result<Unit> =
        mutex.withLock {
            runCatching {
                val partyName = payment.partyName.trim().take(150)
                require(partyName.isNotEmpty()) { "Party name is required." }
                val amount = IndianGstCalculator.round2(payment.amount.coerceIn(0.0, 999999999.0))
                require(amount >= 0.01) { "Payment amount must be greater than ₹0." }
                val now = Timestamp.now()
                val list = _partyPayments.value.toMutableList()
                val id = payment.id.ifBlank { newId() }
                val idx = list.indexOfFirst { it.id == id }
                val saved = payment.copy(
                    id = id,
                    userId = userId,
                    partyName = partyName,
                    partyId = payment.partyId.trim().take(128),
                    direction = LedgerDirection.fromRaw(payment.direction).name,
                    amount = amount,
                    paymentMode = payment.paymentMode.trim().uppercase(Locale.US).ifBlank { "CASH" }.take(40),
                    date = IndianGstCalculator.formatDisplayDate(payment.date).ifBlank { IndianGstCalculator.todayFormatted() }.take(30),
                    referenceInvoiceId = payment.referenceInvoiceId.trim().take(128),
                    referenceInvoiceNo = payment.referenceInvoiceNo.trim().take(50),
                    notes = payment.notes.trim().take(300),
                    createdAt = if (idx >= 0) list[idx].createdAt ?: now else now,
                    updatedAt = now,
                )
                if (idx >= 0) list[idx] = saved else list.add(0, saved)
                _partyPayments.value = list
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
            }
        }

    override suspend fun deletePartyPayment(userId: String, paymentId: String): Result<Unit> =
        mutex.withLock {
            runCatching {
                _partyPayments.value = _partyPayments.value.filterNot { it.id == paymentId }
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
            }
        }

    override suspend fun saveInvoiceWithAutoStock(
        userId: String,
        rawInvoice: Invoice,
        existingInventory: List<InventoryItem>,
        updateStock: Boolean,
        autoCreateMissingItems: Boolean,
        incrementProfileCounter: Boolean,
    ): Result<Invoice> =
        mutex.withLock {
            runCatching {
                val isEdit = rawInvoice.id.isNotBlank()
                val preparedInput = if (isEdit) {
                    rawInvoice.copy(
                        invoiceDate = IndianGstCalculator.formatDisplayDate(rawInvoice.invoiceDate),
                    )
                } else {
                    IndianGstCalculator.normalizeInvoice(
                        invoice = rawInvoice,
                        sellerState = _profile.value?.state.orEmpty(),
                        parties = _parties.value,
                        sellerGstin = _profile.value?.gstin.orEmpty(),
                    )
                }
                val calculated = IndianGstCalculator.recalculateInvoice(preparedInput, enableRoundOff = true)
                val normalizedInvNo = calculated.invoiceNumber.trim()
                require(normalizedInvNo.isNotBlank()) { "Invoice number is required." }
                require(calculated.buyerName.isNotBlank()) { "Buyer / Party name is required." }

                val invoiceList = _invoices.value.toMutableList()
                val hasDuplicate = invoiceList.any { existing ->
                    existing.id != calculated.id &&
                        existing.invoiceNumber.trim().equals(normalizedInvNo, ignoreCase = true)
                }
                if (hasDuplicate) {
                    throw IllegalStateException("Duplicate invoice #$normalizedInvNo is not allowed. Use a unique invoice number.")
                }
                val existingInvoice = if (isEdit) invoiceList.firstOrNull { it.id == calculated.id } else null

                if (existingInvoice != null) {
                    if (existingInvoice.stockUpdated) {
                        applyInvoiceStockDeltaInternal(
                            userId = userId,
                            invoiceId = existingInvoice.id,
                            invoiceNo = existingInvoice.invoiceNumber,
                            partyName = existingInvoice.buyerName,
                            items = existingInvoice.items,
                            billType = BillType.fromRaw(existingInvoice.billType),
                            reverse = true,
                            autoCreateMissing = false,
                            source = InvoiceSource.fromRaw(existingInvoice.source),
                        )
                    }
                    _movements.value = _movements.value.filterNot { it.referenceInvoiceId == existingInvoice.id }
                }

                val docId = if (isEdit) calculated.id else newId()
                val resolvedItems = if (updateStock) {
                    applyInvoiceStockDeltaInternal(
                        userId = userId,
                        invoiceId = docId,
                        invoiceNo = calculated.invoiceNumber,
                        partyName = calculated.buyerName,
                        items = calculated.items,
                        billType = BillType.fromRaw(calculated.billType),
                        reverse = false,
                        autoCreateMissing = autoCreateMissingItems,
                        source = InvoiceSource.fromRaw(calculated.source),
                    )
                } else {
                    calculated.items
                }

                val now = Timestamp.now()
                val finalInvoice = calculated.copy(
                    id = docId,
                    userId = userId,
                    items = resolvedItems,
                    stockUpdated = updateStock,
                    createdAt = existingInvoice?.createdAt ?: now,
                    updatedAt = now,
                )

                val existingIdx = invoiceList.indexOfFirst { it.id == docId }
                if (existingIdx >= 0) {
                    invoiceList[existingIdx] = finalInvoice
                } else {
                    invoiceList.add(0, finalInvoice)
                }
                _invoices.value = IndianGstCalculator.sortInvoicesDescendingByNumber(invoiceList)

                if (!isEdit && incrementProfileCounter) {
                    bumpInvoiceCounterInternal(userId, finalInvoice.invoiceNumber)
                }
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
                finalInvoice
            }
        }

    override suspend fun bulkImportInvoices(
        userId: String,
        invoices: List<Invoice>,
        existingInventory: List<InventoryItem>,
        updateStock: Boolean,
        autoCreateMissingItems: Boolean,
    ): Result<Int> =
        mutex.withLock {
            runCatching {
                val invoiceList = _invoices.value.toMutableList()
                val usedInvoiceKeys = invoiceList
                    .map { it.invoiceNumber.trim().lowercase(Locale.US) }
                    .filter { it.isNotEmpty() }
                    .toMutableSet()
                var count = 0
                for (raw in invoices) {
                    val calculated = IndianGstCalculator.recalculateInvoice(raw, enableRoundOff = true)
                    val invNoTrimmed = calculated.invoiceNumber.trim()
                    if (calculated.buyerName.isBlank() || invNoTrimmed.isBlank()) continue
                    val invKey = invNoTrimmed.lowercase(Locale.US)
                    if (invKey in usedInvoiceKeys) continue
                    usedInvoiceKeys.add(invKey)
                    val docId = newId()
                    val resolvedItems = if (updateStock) {
                        applyInvoiceStockDeltaInternal(
                            userId = userId,
                            invoiceId = docId,
                            invoiceNo = invNoTrimmed,
                            partyName = calculated.buyerName,
                            items = calculated.items,
                            billType = BillType.fromRaw(calculated.billType),
                            reverse = false,
                            autoCreateMissing = autoCreateMissingItems,
                            source = InvoiceSource.fromRaw(calculated.source),
                        )
                    } else {
                        calculated.items
                    }
                    val now = Timestamp.now()
                    invoiceList.add(
                        0,
                        calculated.copy(
                            id = docId,
                            userId = userId,
                            invoiceNumber = invNoTrimmed,
                            items = resolvedItems,
                            stockUpdated = updateStock,
                            createdAt = now,
                            updatedAt = now,
                        ),
                    )
                    count++
                }
                _invoices.value = IndianGstCalculator.sortInvoicesDescendingByNumber(invoiceList)
                if (count > 0) {
                    val nextCounter = BackupRestoreManager.computeNextInvoiceCounter(
                        profileNextCounter = _profile.value?.nextInvoiceNumber,
                        invoices = invoiceList,
                    )
                    updateProfileCounterInternal(userId, nextCounter)
                }
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
                count
            }
        }

    override suspend fun restoreFromBackup(
        userId: String,
        bundle: BillingBackupBundle,
        existingProfile: BusinessProfile?,
        existingParties: List<Party>,
        existingInventory: List<InventoryItem>,
        existingInvoices: List<Invoice>,
    ): Result<RestoreSummary> =
        mutex.withLock {
            runCatching {
                val now = Timestamp.now()

                // 1. Merge Parties
                val partyList = _parties.value.toMutableList()
                var restoredPartiesCount = 0
                for (party in bundle.parties) {
                    val key = "${party.name.trim().lowercase(Locale.US)}|${party.gstin.trim().uppercase(Locale.US)}"
                    val idx = partyList.indexOfFirst {
                        "${it.name.trim().lowercase(Locale.US)}|${it.gstin.trim().uppercase(Locale.US)}" == key
                    }
                    val id = if (idx >= 0) partyList[idx].id else newId()
                    val merged = party.copy(
                        id = id,
                        userId = userId,
                        createdAt = if (idx >= 0) partyList[idx].createdAt ?: now else now,
                        updatedAt = now,
                    )
                    if (idx >= 0) partyList[idx] = merged else partyList.add(merged)
                    restoredPartiesCount++
                }
                _parties.value = partyList.sortedBy { it.name.lowercase(Locale.US) }

                // 2. Merge Inventory
                var restoredInventoryCount = 0
                for (item in bundle.inventory) {
                    val existingMatch = _inventory.value.firstOrNull {
                        it.name.trim().equals(item.name.trim(), ignoreCase = true)
                    }
                    val toSave = if (existingMatch != null) item.copy(id = existingMatch.id) else item.copy(id = "")
                    upsertInventoryInternal(userId, toSave, recordOpeningMovement = false)
                    restoredInventoryCount++
                }

                // 3. Merge Invoices (with automatic shipping address fallback & complete GST normalization)
                val sellerStateForRestore = bundle.businessProfile?.state?.takeIf { it.isNotBlank() }
                    ?: _profile.value?.state
                    ?: "Rajasthan"
                val invoiceList = _invoices.value.map { existingInv ->
                    IndianGstCalculator.normalizeInvoice(
                        invoice = existingInv,
                        sellerState = sellerStateForRestore,
                        parties = _parties.value,
                    )
                }.toMutableList()
                var restoredInvoicesCount = 0
                for (rawInv in bundle.invoices) {
                    val inv = IndianGstCalculator.normalizeInvoice(
                        invoice = rawInv,
                        sellerState = sellerStateForRestore,
                        parties = _parties.value,
                    )
                    val key = inv.invoiceNumber.trim().lowercase(Locale.US)
                    if (key.isEmpty()) continue
                    val idx = invoiceList.indexOfFirst {
                        it.invoiceNumber.trim().lowercase(Locale.US) == key
                    }
                    val id = if (idx >= 0) invoiceList[idx].id else newId()
                    val merged = inv.copy(
                        id = id,
                        userId = userId,
                        createdAt = if (idx >= 0) invoiceList[idx].createdAt ?: now else now,
                        updatedAt = now,
                    )
                    if (idx >= 0) invoiceList[idx] = merged else invoiceList.add(0, merged)
                    restoredInvoicesCount++
                }
                _invoices.value = IndianGstCalculator.sortInvoicesDescendingByNumber(invoiceList)

                // 4. Advance auto-increment invoice counter to highest restored/existing invoice number + 1
                val curProfile = _profile.value
                val nextCounter = BackupRestoreManager.computeNextInvoiceCounter(
                    profileNextCounter = maxOf(
                        curProfile?.nextInvoiceNumber ?: 1001L,
                        bundle.businessProfile?.nextInvoiceNumber ?: 1001L,
                    ),
                    invoices = invoiceList,
                    explicitCounter = bundle.latestInvoiceCounter,
                )

                // 5. Merge Business Profile (NEVER overwrite existing saved firm/bank/logo details with default placeholders)
                val incoming = bundle.businessProfile
                val existing = curProfile
                val mergedCompanyName = listOf(
                    incoming?.companyName?.takeIf { it.isNotBlank() && !it.equals("My Business", ignoreCase = true) },
                    existing?.companyName?.takeIf { it.isNotBlank() && !it.equals("My Business", ignoreCase = true) },
                    incoming?.companyName?.takeIf { it.isNotBlank() },
                    existing?.companyName?.takeIf { it.isNotBlank() },
                ).firstOrNull().orEmpty().ifBlank { "My Business" }

                _profile.value = (existing ?: incoming ?: BusinessProfile()).copy(
                    id = userId,
                    userId = userId,
                    companyName = mergedCompanyName,
                    address = incoming?.address?.ifBlank { existing?.address.orEmpty() } ?: existing?.address.orEmpty(),
                    city = incoming?.city?.ifBlank { existing?.city.orEmpty() } ?: existing?.city.orEmpty(),
                    state = incoming?.state?.ifBlank { existing?.state.orEmpty() }?.ifBlank { "Rajasthan" }
                        ?: existing?.state?.ifBlank { "Rajasthan" } ?: "Rajasthan",
                    email = incoming?.email?.ifBlank { existing?.email.orEmpty() } ?: existing?.email.orEmpty(),
                    gstin = incoming?.gstin?.ifBlank { existing?.gstin.orEmpty() } ?: existing?.gstin.orEmpty(),
                    mobile = incoming?.mobile?.ifBlank { existing?.mobile.orEmpty() } ?: existing?.mobile.orEmpty(),
                    bankName = incoming?.bankName?.ifBlank { existing?.bankName.orEmpty() } ?: existing?.bankName.orEmpty(),
                    accountNo = incoming?.accountNo?.ifBlank { existing?.accountNo.orEmpty() } ?: existing?.accountNo.orEmpty(),
                    ifscCode = incoming?.ifscCode?.ifBlank { existing?.ifscCode.orEmpty() } ?: existing?.ifscCode.orEmpty(),
                    panNo = incoming?.panNo?.ifBlank { existing?.panNo.orEmpty() } ?: existing?.panNo.orEmpty(),
                    declaration = incoming?.declaration?.ifBlank { existing?.declaration.orEmpty() }?.ifBlank { BusinessProfile.DEFAULT_DECLARATION }
                        ?: existing?.declaration?.ifBlank { BusinessProfile.DEFAULT_DECLARATION } ?: BusinessProfile.DEFAULT_DECLARATION,
                    jurisdiction = incoming?.jurisdiction?.ifBlank { existing?.jurisdiction.orEmpty() } ?: existing?.jurisdiction.orEmpty(),
                    signatoryName = incoming?.signatoryName?.ifBlank { existing?.signatoryName.orEmpty() }?.ifBlank { "Authorised Signatory" }
                        ?: existing?.signatoryName?.ifBlank { "Authorised Signatory" } ?: "Authorised Signatory",
                    invoicePrefix = incoming?.invoicePrefix?.ifBlank { existing?.invoicePrefix.orEmpty() } ?: existing?.invoicePrefix.orEmpty(),
                    logoBase64 = incoming?.logoBase64?.ifBlank { existing?.logoBase64.orEmpty() } ?: existing?.logoBase64.orEmpty(),
                    signatureBase64 = incoming?.signatureBase64?.ifBlank { existing?.signatureBase64.orEmpty() } ?: existing?.signatureBase64.orEmpty(),
                    invoiceTemplate = incoming?.invoiceTemplate?.ifBlank { existing?.invoiceTemplate.orEmpty() }
                        ?: existing?.invoiceTemplate.orEmpty(),
                    nextInvoiceNumber = nextCounter,
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now,
                )

                // 6. Merge Saved Shipping Addresses & Vehicles
                if (bundle.savedShippingAddresses.isNotEmpty()) {
                    val shipList = _shippingAddresses.value.toMutableList()
                    for (ship in bundle.savedShippingAddresses) {
                        val key = "${ship.name.trim().lowercase(Locale.US)}|${ship.address.trim().lowercase(Locale.US)}"
                        val idx = shipList.indexOfFirst {
                            "${it.name.trim().lowercase(Locale.US)}|${it.address.trim().lowercase(Locale.US)}" == key
                        }
                        val id = if (idx >= 0) shipList[idx].id else ship.id.ifBlank { newId() }
                        val merged = ship.copy(id = id, userId = userId, createdAt = now, updatedAt = now)
                        if (idx >= 0) shipList[idx] = merged else shipList.add(merged)
                    }
                    _shippingAddresses.value = shipList.sortedBy { it.name.ifBlank { it.address }.lowercase(Locale.US) }
                }
                if (bundle.savedVehicles.isNotEmpty()) {
                    val vehList = _vehicles.value.toMutableList()
                    for (veh in bundle.savedVehicles) {
                        val cleanNo = veh.vehicleNumber.trim().uppercase(Locale.US).replace(" ", "")
                        if (cleanNo.isBlank()) continue
                        val idx = vehList.indexOfFirst { it.vehicleNumber.equals(cleanNo, ignoreCase = true) }
                        val id = if (idx >= 0) vehList[idx].id else veh.id.ifBlank { newId() }
                        val merged = veh.copy(id = id, userId = userId, vehicleNumber = cleanNo, createdAt = now, updatedAt = now)
                        if (idx >= 0) vehList[idx] = merged else vehList.add(merged)
                    }
                    _vehicles.value = vehList.sortedBy { it.vehicleNumber }
                }

                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
                RestoreSummary(
                    restoredInvoices = restoredInvoicesCount,
                    restoredParties = restoredPartiesCount,
                    restoredInventory = restoredInventoryCount,
                    nextInvoiceNumber = nextCounter,
                )
            }
        }

    override suspend fun updateInvoicePaymentStatus(
        userId: String,
        invoiceId: String,
        status: PaymentStatus,
        paymentMode: String,
    ): Result<Unit> =
        mutex.withLock {
            runCatching {
                val now = Timestamp.now()
                _invoices.value = _invoices.value.map { inv ->
                    if (inv.id == invoiceId) {
                        inv.copy(
                            paymentStatus = status.name,
                            paymentMode = paymentMode.trim().take(80),
                            updatedAt = now,
                        )
                    } else {
                        inv
                    }
                }
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
            }
        }

    override suspend fun deleteInvoiceWithStockReversal(
        userId: String,
        invoice: Invoice,
        existingInventory: List<InventoryItem>,
    ): Result<Unit> =
        deleteInvoicesWithStockReversal(userId, listOf(invoice), existingInventory).map { Unit }

    override suspend fun deleteInvoicesWithStockReversal(
        userId: String,
        invoices: List<Invoice>,
        existingInventory: List<InventoryItem>,
        relatedMovementIds: List<String>,
    ): Result<Int> =
        mutex.withLock {
            runCatching {
                val validInvoices = invoices.filter { it.id.isNotBlank() }
                if (validInvoices.isEmpty()) return@runCatching 0

                val now = Timestamp.now()
                val invList = _inventory.value.toMutableList()
                var stockChanged = false
                for (invoice in validInvoices) {
                    if (!invoice.stockUpdated) continue
                    val billType = BillType.fromRaw(invoice.billType)
                    val baseSign = if (billType == BillType.SALE) -1.0 else 1.0
                    for (line in invoice.items) {
                        if (line.quantity <= 0.0 || line.description.isBlank()) continue
                        val matchIdx = line.inventoryItemId.takeIf { it.isNotBlank() }
                            ?.let { targetId -> invList.indexOfFirst { it.id == targetId } }
                            ?.takeIf { it >= 0 }
                            ?: invList.indexOfFirst {
                                it.name.trim().equals(line.description.trim(), ignoreCase = true)
                            }
                        if (matchIdx >= 0) {
                            val matched = invList[matchIdx]
                            val reverseDelta = IndianGstCalculator.round3(line.quantity * baseSign * -1.0)
                            val newBalance = IndianGstCalculator.round3(matched.currentStock + reverseDelta)
                            invList[matchIdx] = matched.copy(currentStock = newBalance, updatedAt = now)
                            stockChanged = true
                        }
                    }
                }
                if (stockChanged) {
                    _inventory.value = invList.sortedBy { it.name.lowercase(Locale.US) }
                }

                val deletedIds = validInvoices.map { it.id }.toSet()
                val relatedMovIds = relatedMovementIds.filter { it.isNotBlank() }.toSet()
                _invoices.value = _invoices.value.filterNot { it.id in deletedIds }
                _movements.value = _movements.value.filterNot {
                    it.referenceInvoiceId in deletedIds || it.id in relatedMovIds
                }
                markOfflineDirtyIfNeeded(userId)
                persistToDisk()
                validInvoices.size
            }
        }

    override suspend fun deleteStockMovements(
        userId: String,
        movementIds: List<String>,
    ): Result<Int> =
        mutex.withLock {
            runCatching {
                val targetIds = movementIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                if (targetIds.isEmpty()) return@runCatching 0
                val before = _movements.value.size
                _movements.value = _movements.value.filterNot { it.id in targetIds }
                val removed = before - _movements.value.size
                if (removed > 0) {
                    markOfflineDirtyIfNeeded(userId)
                    persistToDisk()
                }
                removed
            }
        }

    private fun markOfflineDirtyIfNeeded(userId: String) {
        if (userId == OFFLINE_USER_ID) {
            pendingOfflineWrites = true
        }
    }

    // --- INTERNAL HELPERS ---

    private fun upsertInventoryInternal(
        userId: String,
        item: InventoryItem,
        recordOpeningMovement: Boolean,
    ): String {
        val name = item.name.trim().take(150)
        require(name.isNotEmpty()) { "Item name is required." }
        val unit = item.unit.trim().uppercase(Locale.US).ifBlank { "PCS" }.take(20)
        val stock = IndianGstCalculator.round3(item.currentStock.coerceIn(-999999999.0, 999999999.0))
        val minAlert = IndianGstCalculator.round3(item.minStockAlert.coerceIn(0.0, 999999999.0))
        val saleRate = IndianGstCalculator.round2(item.saleRate.coerceIn(0.0, 999999999.0))
        val purchaseRate = IndianGstCalculator.round2(item.purchaseRate.coerceIn(0.0, 999999999.0))
        val gstRate = IndianGstCalculator.round2(item.gstRate.coerceIn(0.0, 100.0))

        val now = Timestamp.now()
        val list = _inventory.value.toMutableList()
        val id = item.id.ifBlank { newId() }
        val existingIdx = list.indexOfFirst { it.id == id }
        val saved = item.copy(
            id = id,
            userId = userId,
            name = name,
            hsnSac = item.hsnSac.trim().take(20),
            unit = unit,
            currentStock = stock,
            minStockAlert = minAlert,
            saleRate = saleRate,
            purchaseRate = purchaseRate,
            gstRate = gstRate,
            category = item.category.trim().take(80),
            description = item.description.trim().take(300),
            createdAt = if (existingIdx >= 0) list[existingIdx].createdAt ?: now else now,
            updatedAt = now,
        )
        if (existingIdx >= 0) list[existingIdx] = saved else list.add(saved)
        _inventory.value = list.sortedBy { it.name.lowercase(Locale.US) }

        if (recordOpeningMovement && stock != 0.0) {
            appendMovementInternal(
                userId = userId,
                itemId = id,
                itemName = name,
                hsnSac = saved.hsnSac,
                unit = unit,
                movementType = StockMovementType.ADJUST_IN,
                quantityDelta = stock,
                balanceAfter = stock,
                note = "Opening stock balance",
            )
        }
        return id
    }

    private fun applyInvoiceStockDeltaInternal(
        userId: String,
        invoiceId: String,
        invoiceNo: String,
        partyName: String,
        items: List<InvoiceLineItem>,
        billType: BillType,
        reverse: Boolean,
        autoCreateMissing: Boolean,
        source: InvoiceSource,
    ): List<InvoiceLineItem> {
        val invList = _inventory.value.toMutableList()
        val resolved = mutableListOf<InvoiceLineItem>()
        val now = Timestamp.now()

        for (line in items) {
            if (line.quantity <= 0.0 || line.description.isBlank()) {
                resolved.add(line)
                continue
            }

            val baseSign = if (billType == BillType.SALE) -1.0 else 1.0
            val delta = IndianGstCalculator.round3(line.quantity * baseSign * if (reverse) -1.0 else 1.0)

            val matchIdx = line.inventoryItemId.takeIf { it.isNotBlank() }
                ?.let { targetId -> invList.indexOfFirst { it.id == targetId } }
                ?.takeIf { it >= 0 }
                ?: invList.indexOfFirst {
                    it.name.trim().equals(line.description.trim(), ignoreCase = true)
                }

            if (matchIdx < 0 && autoCreateMissing && !reverse) {
                val newItemId = newId()
                val newItem = InventoryItem(
                    id = newItemId,
                    userId = userId,
                    name = line.description.trim().take(150),
                    hsnSac = line.hsnSac.trim().take(20),
                    unit = line.unit.trim().uppercase(Locale.US).ifBlank { "PCS" }.take(20),
                    currentStock = delta,
                    minStockAlert = 10.0,
                    saleRate = if (billType == BillType.SALE) line.rate else 0.0,
                    purchaseRate = if (billType == BillType.PURCHASE) line.rate else 0.0,
                    gstRate = line.gstRate.coerceIn(0.0, 100.0),
                    category = "Auto-Added",
                    description = "Auto-created from Invoice #$invoiceNo",
                    createdAt = now,
                    updatedAt = now,
                )
                invList.add(newItem)
                val moveType = when {
                    source != InvoiceSource.MANUAL -> StockMovementType.BULK_IMPORT
                    billType == BillType.SALE -> StockMovementType.SALE_OUT
                    else -> StockMovementType.PURCHASE_IN
                }
                appendMovementInternal(
                    userId = userId,
                    itemId = newItemId,
                    itemName = newItem.name,
                    hsnSac = newItem.hsnSac,
                    unit = newItem.unit,
                    movementType = moveType,
                    quantityDelta = delta,
                    balanceAfter = newItem.currentStock,
                    referenceInvoiceId = invoiceId,
                    referenceInvoiceNo = invoiceNo,
                    partyName = partyName,
                    note = "Auto-created & updated via ${billType.name} #$invoiceNo",
                )
                resolved.add(line.copy(inventoryItemId = newItemId))
            } else if (matchIdx >= 0) {
                val matched = invList[matchIdx]
                val newBalance = IndianGstCalculator.round3(matched.currentStock + delta)
                invList[matchIdx] = matched.copy(currentStock = newBalance, updatedAt = now)
                if (!reverse) {
                    val moveType = when {
                        source != InvoiceSource.MANUAL -> StockMovementType.BULK_IMPORT
                        billType == BillType.SALE -> StockMovementType.SALE_OUT
                        else -> StockMovementType.PURCHASE_IN
                    }
                    appendMovementInternal(
                        userId = userId,
                        itemId = matched.id,
                        itemName = matched.name,
                        hsnSac = matched.hsnSac,
                        unit = matched.unit,
                        movementType = moveType,
                        quantityDelta = delta,
                        balanceAfter = newBalance,
                        referenceInvoiceId = invoiceId,
                        referenceInvoiceNo = invoiceNo,
                        partyName = partyName,
                        note = "Auto stock update for ${billType.name} #$invoiceNo",
                    )
                }
                resolved.add(line.copy(inventoryItemId = matched.id))
            } else {
                resolved.add(line)
            }
        }
        _inventory.value = invList.sortedBy { it.name.lowercase(Locale.US) }
        return resolved
    }

    private fun appendMovementInternal(
        userId: String,
        itemId: String,
        itemName: String,
        hsnSac: String,
        unit: String,
        movementType: StockMovementType,
        quantityDelta: Double,
        balanceAfter: Double,
        referenceInvoiceId: String = "",
        referenceInvoiceNo: String = "",
        partyName: String = "",
        note: String = "",
    ) {
        val entry = StockMovement(
            id = newId(),
            userId = userId,
            itemId = itemId,
            itemName = itemName,
            hsnSac = hsnSac,
            unit = unit,
            movementType = movementType.name,
            quantityDelta = quantityDelta,
            balanceAfter = balanceAfter,
            referenceInvoiceId = referenceInvoiceId,
            referenceInvoiceNo = referenceInvoiceNo,
            partyName = partyName,
            note = note,
            createdAt = Timestamp.now(),
        )
        _movements.value = (listOf(entry) + _movements.value).take(200)
    }

    private fun bumpInvoiceCounterInternal(userId: String, usedInvoiceNo: String) {
        val numericTail = BackupRestoreManager.extractNumericInvoiceNumber(usedInvoiceNo) ?: return
        val currentNext = _profile.value?.nextInvoiceNumber ?: 1001L
        if (numericTail >= currentNext) {
            updateProfileCounterInternal(userId, (numericTail + 1L).coerceAtMost(99999999L))
        }
    }

    private fun updateProfileCounterInternal(userId: String, nextNumber: Long) {
        val now = Timestamp.now()
        val cur = _profile.value ?: BusinessProfile(id = userId, userId = userId, companyName = "My Business")
        _profile.value = cur.copy(
            id = userId,
            userId = userId,
            nextInvoiceNumber = nextNumber.coerceIn(1L, 99999999L),
            createdAt = cur.createdAt ?: now,
            updatedAt = now,
        )
    }

    private fun loadFromDiskSync() {
        if (!storeFile.exists()) return
        runCatching {
            val storedText = storeFile.readText(Charsets.UTF_8)
            if (storedText.isBlank()) return
            val decrypted = AppCryptoVault.decryptLocalPayload(storedText)
            if (decrypted.decryptionFailed || decrypted.plaintext.isBlank()) return
            val raw = decrypted.plaintext
            // Transparently upgrade any legacy plaintext store to AES-256-GCM encrypted vault
            if (!decrypted.wasEncrypted && AppCryptoVault.isKeystoreEncryptionAvailable()) {
                runCatching {
                    val encrypted = AppCryptoVault.encryptLocalPayload(raw)
                    if (encrypted.startsWith(AppCryptoVault.ENVELOPE_PREFIX)) {
                        val tmp = File(appContext.filesDir, "$STORE_FILE_NAME.mig.tmp")
                        tmp.writeText(encrypted, Charsets.UTF_8)
                        tmp.renameTo(storeFile)
                    }
                }
            }
            val bundle = BackupRestoreManager.parseBackupJson(raw)
            val now = Timestamp.now()
            val loadedProfile = bundle.businessProfile?.copy(id = OFFLINE_USER_ID, userId = OFFLINE_USER_ID)
            val loadedParties = bundle.parties.map {
                it.copy(id = it.id.ifBlank { newId() }, userId = OFFLINE_USER_ID, createdAt = now, updatedAt = now)
            }.sortedBy { it.name.lowercase(Locale.US) }
            val sellerState = loadedProfile?.state.orEmpty()
            val sellerGstin = loadedProfile?.gstin.orEmpty()
            val normalizedInvoices = bundle.invoices.map { rawInv ->
                IndianGstCalculator.normalizeInvoice(
                    invoice = rawInv,
                    sellerState = sellerState,
                    parties = loadedParties,
                    sellerGstin = sellerGstin,
                ).copy(id = rawInv.id.ifBlank { newId() }, userId = OFFLINE_USER_ID, createdAt = now, updatedAt = now)
            }
            _profile.value = loadedProfile
            _parties.value = loadedParties
            _inventory.value = bundle.inventory.map {
                it.copy(id = it.id.ifBlank { newId() }, userId = OFFLINE_USER_ID, createdAt = now, updatedAt = now)
            }.sortedBy { it.name.lowercase(Locale.US) }
            _invoices.value = IndianGstCalculator.sortInvoicesDescendingByNumber(normalizedInvoices)
            _shippingAddresses.value = bundle.savedShippingAddresses.map {
                it.copy(id = it.id.ifBlank { newId() }, userId = OFFLINE_USER_ID, createdAt = now, updatedAt = now)
            }.sortedBy { it.name.ifBlank { it.address }.lowercase(Locale.US) }
            _vehicles.value = bundle.savedVehicles.map {
                it.copy(id = it.id.ifBlank { newId() }, userId = OFFLINE_USER_ID, createdAt = now, updatedAt = now)
            }.sortedBy { it.vehicleNumber }

            // Load stock movements & sync state metadata if present
            val root = JSONObject(raw)
            lastSyncedUid = root.optString("lastSyncedUid", "")
            pendingOfflineWrites = if (root.has("pendingOfflineWrites")) {
                root.optBoolean("pendingOfflineWrites", false)
            } else {
                // Legacy offline store created before cloud mirroring existed: mark eligible for 1-time cloud merge
                lastSyncedUid.isBlank() && hasAnyLocalData()
            }
            val movesArr = root.optJSONArray("stockMovements") ?: JSONArray()
            _movements.value = buildList {
                for (i in 0 until movesArr.length()) {
                    movesArr.optJSONObject(i)?.let { obj ->
                        add(
                            StockMovement(
                                id = obj.optString("id", "").ifBlank { newId() },
                                userId = OFFLINE_USER_ID,
                                itemId = obj.optString("itemId", ""),
                                itemName = obj.optString("itemName", ""),
                                hsnSac = obj.optString("hsnSac", ""),
                                unit = obj.optString("unit", "PCS"),
                                movementType = StockMovementType.fromRaw(obj.optString("movementType", "")).name,
                                quantityDelta = obj.optDouble("quantityDelta", 0.0),
                                balanceAfter = obj.optDouble("balanceAfter", 0.0),
                                referenceInvoiceId = obj.optString("referenceInvoiceId", ""),
                                referenceInvoiceNo = obj.optString("referenceInvoiceNo", ""),
                                partyName = obj.optString("partyName", ""),
                                note = obj.optString("note", ""),
                                createdAt = Timestamp(obj.optLong("createdAtSec", now.seconds), 0),
                            ),
                        )
                    }
                }
            }
            val expArr = root.optJSONArray("expenses") ?: JSONArray()
            _expenses.value = buildList {
                for (i in 0 until expArr.length()) {
                    expArr.optJSONObject(i)?.let { obj ->
                        add(
                            Expense(
                                id = obj.optString("id", "").ifBlank { newId() },
                                userId = OFFLINE_USER_ID,
                                title = obj.optString("title", ""),
                                category = ExpenseCategory.fromRaw(obj.optString("category", "")).name,
                                amount = obj.optDouble("amount", 0.0),
                                paymentMode = ExpensePaymentMode.fromRaw(obj.optString("paymentMode", "")).name,
                                date = obj.optString("date", ""),
                                gstInput = obj.optDouble("gstInput", 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
                                receiptRef = obj.optString("receiptRef", ""),
                                notes = obj.optString("notes", ""),
                                createdAt = Timestamp(obj.optLong("createdAtSec", now.seconds), 0),
                                updatedAt = now,
                            ),
                        )
                    }
                }
            }
            val payArr = root.optJSONArray("partyPayments") ?: JSONArray()
            _partyPayments.value = buildList {
                for (i in 0 until payArr.length()) {
                    payArr.optJSONObject(i)?.let { obj ->
                        add(
                            PartyLedgerPayment(
                                id = obj.optString("id", "").ifBlank { newId() },
                                userId = OFFLINE_USER_ID,
                                partyName = obj.optString("partyName", ""),
                                partyId = obj.optString("partyId", ""),
                                direction = LedgerDirection.fromRaw(obj.optString("direction", "")).name,
                                amount = obj.optDouble("amount", 0.0),
                                paymentMode = obj.optString("paymentMode", "CASH"),
                                date = obj.optString("date", ""),
                                referenceInvoiceId = obj.optString("referenceInvoiceId", ""),
                                referenceInvoiceNo = obj.optString("referenceInvoiceNo", ""),
                                notes = obj.optString("notes", ""),
                                createdAt = Timestamp(obj.optLong("createdAtSec", now.seconds), 0),
                                updatedAt = now,
                            ),
                        )
                    }
                }
            }
        }
    }

    private suspend fun persistToDisk() {
        val baseJson = BackupRestoreManager.buildBackupJson(
            profile = _profile.value,
            parties = _parties.value,
            inventory = _inventory.value,
            invoices = _invoices.value,
            savedShippingAddresses = _shippingAddresses.value,
            savedVehicles = _vehicles.value,
        )
        val movementsSnapshot = _movements.value
        val expensesSnapshot = _expenses.value
        val paymentsSnapshot = _partyPayments.value
        val pendingFlag = pendingOfflineWrites
        val syncedUidSnapshot = lastSyncedUid
        withContext(Dispatchers.IO) {
            runCatching {
                val root = JSONObject(baseJson)
                root.put("pendingOfflineWrites", pendingFlag)
                root.put("lastSyncedUid", syncedUidSnapshot)
                root.put(
                    "stockMovements",
                    JSONArray().apply {
                        movementsSnapshot.take(300).forEach { m ->
                            put(
                                JSONObject().apply {
                                    put("id", m.id)
                                    put("itemId", m.itemId)
                                    put("itemName", m.itemName)
                                    put("hsnSac", m.hsnSac)
                                    put("unit", m.unit)
                                    put("movementType", m.movementType)
                                    put("quantityDelta", m.quantityDelta)
                                    put("balanceAfter", m.balanceAfter)
                                    put("referenceInvoiceId", m.referenceInvoiceId)
                                    put("referenceInvoiceNo", m.referenceInvoiceNo)
                                    put("partyName", m.partyName)
                                    put("note", m.note)
                                    put("createdAtSec", m.createdAt?.seconds ?: Timestamp.now().seconds)
                                },
                            )
                        }
                    },
                )
                root.put(
                    "expenses",
                    JSONArray().apply {
                        expensesSnapshot.forEach { e ->
                            put(
                                JSONObject().apply {
                                    put("id", e.id)
                                    put("title", e.title)
                                    put("category", e.category)
                                    put("amount", e.amount)
                                    put("paymentMode", e.paymentMode)
                                    put("date", e.date)
                                    put("gstInput", e.gstInput)
                                    put("receiptRef", e.receiptRef)
                                    put("notes", e.notes)
                                    put("createdAtSec", e.createdAt?.seconds ?: Timestamp.now().seconds)
                                },
                            )
                        }
                    },
                )
                root.put(
                    "partyPayments",
                    JSONArray().apply {
                        paymentsSnapshot.forEach { p ->
                            put(
                                JSONObject().apply {
                                    put("id", p.id)
                                    put("partyName", p.partyName)
                                    put("partyId", p.partyId)
                                    put("direction", p.direction)
                                    put("amount", p.amount)
                                    put("paymentMode", p.paymentMode)
                                    put("date", p.date)
                                    put("referenceInvoiceId", p.referenceInvoiceId)
                                    put("referenceInvoiceNo", p.referenceInvoiceNo)
                                    put("notes", p.notes)
                                    put("createdAtSec", p.createdAt?.seconds ?: Timestamp.now().seconds)
                                },
                            )
                        }
                    },
                )
                val payload = AppCryptoVault.encryptLocalPayload(root.toString())
                val tmp = File(appContext.filesDir, "$STORE_FILE_NAME.tmp")
                tmp.writeText(payload, Charsets.UTF_8)
                tmp.renameTo(storeFile)
            }
        }
    }

    override suspend fun deleteAccountData(userId: String): Result<Unit> = runCatching {
        _profile.value = null
        _parties.value = emptyList()
        _inventory.value = emptyList()
        _invoices.value = emptyList()
        _movements.value = emptyList()
        _shippingAddresses.value = emptyList()
        _vehicles.value = emptyList()
        _expenses.value = emptyList()
        _partyPayments.value = emptyList()
        pendingOfflineWrites = false
        lastSyncedUid = ""
        withContext(Dispatchers.IO) {
            runCatching { storeFile.delete() }
        }
        Unit
    }

    private fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(20)

    companion object {
        const val OFFLINE_USER_ID = "offline_local"
        private const val STORE_FILE_NAME = "khatabill_offline_store.json"
    }
}

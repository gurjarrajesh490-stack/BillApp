package com.example.data

import com.example.model.AccountMode
import com.example.model.AppSubscriptionSettings
import com.example.model.BusinessProfile
import com.example.model.Expense
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.Party
import com.example.model.PartyLedgerPayment
import com.example.model.PaymentStatus
import com.example.model.RegisteredUserEntry
import com.example.model.SavedShippingAddress
import com.example.model.SavedVehicle
import com.example.model.StockMovement
import com.example.model.SubscriptionMandateRequest
import com.example.model.SubscriptionPlanConfig
import com.example.model.TeamMember
import com.example.model.WorkspaceLink
import com.example.util.BillingBackupBundle
import com.example.util.RestoreSummary
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onEach

/**
 * Dual-layer data store active whenever the user is signed in with Google:
 * - Reads & writes directly to Firestore under `users/{userId}/...` (full multi-device sync).
 * - Automatically mirrors every Firestore snapshot into [LocalBillingStore] so local offline
 *   storage always stays in sync with the cloud (including after edits or JSON restores).
 * - Safely merges pending offline bills/parties/stock/settings into Firestore on sign-in or
 *   when the user triggers a manual sync.
 */
class SyncedBillingDataStore(
    private val cloud: KhataBillRepository,
    private val local: LocalBillingStore,
) : BillingDataStore {

    fun hasPendingOfflineWrites(): Boolean = local.hasPendingOfflineWrites()

    fun hasLocalDataToSync(): Boolean = local.hasAnyLocalData()

    private fun mergeLocalBranding(profile: BusinessProfile?): BusinessProfile? {
        if (profile == null) return null
        val (localLogo, localSig) = local.localBrandingMedia()
        return profile.copy(
            logoBase64 = profile.logoBase64.ifBlank { localLogo },
            signatureBase64 = profile.signatureBase64.ifBlank { localSig },
        )
    }

    override fun observeProfile(userId: String): Flow<BusinessProfile?> =
        cloud.observeProfile(userId).onEach { profile ->
            val merged = mergeLocalBranding(profile)
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorProfileFromCloud(userId, merged)
            }
        }

    override fun observeInvoices(userId: String): Flow<List<Invoice>> =
        cloud.observeInvoices(userId).onEach { invoices ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorInvoicesFromCloud(userId, invoices)
            }
        }

    override fun observeInventory(userId: String): Flow<List<InventoryItem>> =
        cloud.observeInventory(userId).onEach { items ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorInventoryFromCloud(userId, items)
            }
        }

    override fun observeParties(userId: String): Flow<List<Party>> =
        cloud.observeParties(userId).onEach { parties ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorPartiesFromCloud(userId, parties)
            }
        }

    override fun observeStockMovements(userId: String): Flow<List<StockMovement>> =
        cloud.observeStockMovements(userId).onEach { movements ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorMovementsFromCloud(userId, movements)
            }
        }

    override fun observeShippingAddresses(userId: String): Flow<List<SavedShippingAddress>> =
        cloud.observeShippingAddresses(userId).onEach { addresses ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorShippingAddressesFromCloud(userId, addresses)
            }
        }

    override fun observeVehicles(userId: String): Flow<List<SavedVehicle>> =
        cloud.observeVehicles(userId).onEach { vehicles ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorVehiclesFromCloud(userId, vehicles)
            }
        }

    override fun observeExpenses(userId: String): Flow<List<Expense>> =
        cloud.observeExpenses(userId).onEach { expenses ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorExpensesFromCloud(userId, expenses)
            }
        }

    override fun observePartyPayments(userId: String): Flow<List<PartyLedgerPayment>> =
        cloud.observePartyPayments(userId).onEach { payments ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorPartyPaymentsFromCloud(userId, payments)
            }
        }

    override fun observeSubscriptionConfig(): Flow<SubscriptionPlanConfig> =
        cloud.observeSubscriptionConfig()

    override fun observeAppSubscriptionSettings(): Flow<AppSubscriptionSettings> =
        cloud.observeAppSubscriptionSettings()

    override fun observeAllRegisteredUsers(): Flow<List<RegisteredUserEntry>> =
        cloud.observeAllRegisteredUsers()

    override fun observeTeamMembers(userId: String): Flow<List<TeamMember>> =
        cloud.observeTeamMembers(userId)

    override fun observeSharedWorkspaces(memberEmail: String): Flow<List<WorkspaceLink>> =
        cloud.observeSharedWorkspaces(memberEmail)

    override fun observeSubscriptionRequests(userId: String, isAdmin: Boolean): Flow<List<SubscriptionMandateRequest>> =
        cloud.observeSubscriptionRequests(userId, isAdmin)

    override suspend fun fetchProfileOnce(userId: String): Result<BusinessProfile?> =
        cloud.fetchProfileOnce(userId).map { profile ->
            val merged = mergeLocalBranding(profile)
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorProfileFromCloud(userId, merged)
            }
            merged
        }

    override suspend fun fetchInvoicesOnce(userId: String, limit: Long): Result<List<Invoice>> =
        cloud.fetchInvoicesOnce(userId, limit).onSuccess { list ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorInvoicesFromCloud(userId, list)
            }
        }

    override suspend fun fetchInvoicesInDateRange(
        userId: String,
        startMillis: Long,
        endMillis: Long,
    ): Result<List<Invoice>> = cloud.fetchInvoicesInDateRange(userId, startMillis, endMillis)

    override suspend fun fetchInventoryOnce(userId: String): Result<List<InventoryItem>> =
        cloud.fetchInventoryOnce(userId).onSuccess { list ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorInventoryFromCloud(userId, list)
            }
        }

    override suspend fun fetchPartiesOnce(userId: String): Result<List<Party>> =
        cloud.fetchPartiesOnce(userId).onSuccess { list ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorPartiesFromCloud(userId, list)
            }
        }

    override suspend fun fetchStockMovementsOnce(userId: String, limit: Long): Result<List<StockMovement>> =
        cloud.fetchStockMovementsOnce(userId, limit).onSuccess { list ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorMovementsFromCloud(userId, list)
            }
        }

    override suspend fun fetchShippingAddressesOnce(userId: String): Result<List<SavedShippingAddress>> =
        cloud.fetchShippingAddressesOnce(userId).onSuccess { list ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorShippingAddressesFromCloud(userId, list)
            }
        }

    override suspend fun fetchVehiclesOnce(userId: String): Result<List<SavedVehicle>> =
        cloud.fetchVehiclesOnce(userId).onSuccess { list ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorVehiclesFromCloud(userId, list)
            }
        }

    override suspend fun fetchExpensesOnce(userId: String, limit: Long): Result<List<Expense>> =
        cloud.fetchExpensesOnce(userId, limit).onSuccess { list ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorExpensesFromCloud(userId, list)
            }
        }

    override suspend fun fetchExpensesInDateRange(
        userId: String,
        startMillis: Long,
        endMillis: Long,
    ): Result<List<Expense>> = cloud.fetchExpensesInDateRange(userId, startMillis, endMillis)

    override suspend fun fetchPartyPaymentsOnce(userId: String, limit: Long): Result<List<PartyLedgerPayment>> =
        cloud.fetchPartyPaymentsOnce(userId, limit).onSuccess { list ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorPartyPaymentsFromCloud(userId, list)
            }
        }

    override suspend fun fetchPartyPaymentsInDateRange(
        userId: String,
        startMillis: Long,
        endMillis: Long,
    ): Result<List<PartyLedgerPayment>> = cloud.fetchPartyPaymentsInDateRange(userId, startMillis, endMillis)

    override suspend fun fetchSubscriptionConfigOnce(): Result<SubscriptionPlanConfig> =
        cloud.fetchSubscriptionConfigOnce()

    override suspend fun fetchAppSubscriptionSettingsOnce(): Result<AppSubscriptionSettings> =
        cloud.fetchAppSubscriptionSettingsOnce()

    override suspend fun fetchTeamMembersOnce(userId: String): Result<List<TeamMember>> =
        cloud.fetchTeamMembersOnce(userId)

    override suspend fun fetchSharedWorkspacesOnce(memberEmail: String): Result<List<WorkspaceLink>> =
        cloud.fetchSharedWorkspacesOnce(memberEmail)

    override suspend fun saveProfile(userId: String, profile: BusinessProfile): Result<Unit> {
        // Persist base64 logo/signature strictly on-device (never upload base64 blobs to Firestore)
        local.saveLocalBrandingMedia(userId, profile.logoBase64, profile.signatureBase64)
        return cloud.saveProfile(userId, profile.copy(logoBase64 = "", signatureBase64 = ""))
    }

    override suspend fun syncUserSessionProfile(
        userId: String,
        email: String,
        displayName: String,
        currentPlan: String,
        planStatus: String,
    ): Result<Unit> = cloud.syncUserSessionProfile(userId, email, displayName, currentPlan, planStatus)

    override suspend fun completeQuickBusinessProfile(
        userId: String,
        firmName: String,
        mobileNumber: String,
        email: String,
        displayName: String,
    ): Result<Unit> = cloud.completeQuickBusinessProfile(userId, firmName, mobileNumber, email, displayName)

    override suspend fun saveAppSubscriptionSettings(settings: AppSubscriptionSettings): Result<Unit> =
        cloud.saveAppSubscriptionSettings(settings)

    override suspend fun ensureTrialInitialized(userId: String, freeTrialDays: Int): Result<Unit> =
        cloud.ensureTrialInitialized(userId, freeTrialDays)

    override suspend fun updateAccountMode(userId: String, accountMode: AccountMode): Result<Unit> =
        cloud.updateAccountMode(userId, accountMode)

    override suspend fun saveSubscriptionConfig(config: SubscriptionPlanConfig): Result<Unit> =
        cloud.saveSubscriptionConfig(config)

    override suspend fun saveTeamMember(
        ownerUid: String,
        ownerCompanyName: String,
        ownerEmail: String,
        member: TeamMember,
    ): Result<Unit> = cloud.saveTeamMember(ownerUid, ownerCompanyName, ownerEmail, member)

    override suspend fun ensureTeamWorkspaceLinksSynced(
        ownerUid: String,
        ownerCompanyName: String,
        ownerEmail: String,
        members: List<TeamMember>,
        existingMemberEmails: List<String>,
    ): Result<Unit> = cloud.ensureTeamWorkspaceLinksSynced(
        ownerUid = ownerUid,
        ownerCompanyName = ownerCompanyName,
        ownerEmail = ownerEmail,
        members = members,
        existingMemberEmails = existingMemberEmails,
    )

    override suspend fun deleteTeamMember(ownerUid: String, member: TeamMember): Result<Unit> =
        cloud.deleteTeamMember(ownerUid, member)

    override suspend fun submitSubscriptionMandateRequest(request: SubscriptionMandateRequest): Result<Unit> =
        cloud.submitSubscriptionMandateRequest(request)

    override suspend fun reviewSubscriptionMandateRequest(
        request: SubscriptionMandateRequest,
        approve: Boolean,
    ): Result<Unit> = cloud.reviewSubscriptionMandateRequest(request, approve)

    override suspend fun saveParty(userId: String, party: Party): Result<Unit> =
        cloud.saveParty(userId, party)

    override suspend fun savePartiesBatch(userId: String, parties: List<Party>): Result<Int> =
        cloud.savePartiesBatch(userId, parties)

    override suspend fun deleteParty(userId: String, partyId: String): Result<Unit> {
        val result = cloud.deleteParty(userId, partyId)
        if (result.isSuccess) {
            local.deleteParty(userId, partyId)
            local.markOfflineWritesSynced(userId)
        }
        return result
    }

    override suspend fun saveShippingAddress(userId: String, shipping: SavedShippingAddress): Result<Unit> =
        cloud.saveShippingAddress(userId, shipping)

    override suspend fun deleteShippingAddress(userId: String, addressId: String): Result<Unit> {
        val result = cloud.deleteShippingAddress(userId, addressId)
        if (result.isSuccess) {
            local.deleteShippingAddress(userId, addressId)
            local.markOfflineWritesSynced(userId)
        }
        return result
    }

    override suspend fun saveVehicle(userId: String, vehicle: SavedVehicle): Result<Unit> =
        cloud.saveVehicle(userId, vehicle)

    override suspend fun deleteVehicle(userId: String, vehicleId: String): Result<Unit> {
        val result = cloud.deleteVehicle(userId, vehicleId)
        if (result.isSuccess) {
            local.deleteVehicle(userId, vehicleId)
            local.markOfflineWritesSynced(userId)
        }
        return result
    }

    override suspend fun saveInventoryItem(userId: String, item: InventoryItem): Result<String> =
        cloud.saveInventoryItem(userId, item)

    override suspend fun saveInventoryItemsBatch(
        userId: String,
        items: List<InventoryItem>,
    ): Result<Int> = cloud.saveInventoryItemsBatch(userId, items)

    override suspend fun adjustStockManually(
        userId: String,
        item: InventoryItem,
        deltaQty: Double,
        note: String,
    ): Result<Unit> = cloud.adjustStockManually(userId, item, deltaQty, note)

    override suspend fun quickStockIn(
        userId: String,
        item: InventoryItem,
        addQty: Double,
        purchaseCost: Double?,
        supplierOrNote: String,
    ): Result<Unit> = cloud.quickStockIn(userId, item, addQty, purchaseCost, supplierOrNote)

    override suspend fun deleteInventoryItem(userId: String, itemId: String): Result<Unit> {
        val result = cloud.deleteInventoryItem(userId, itemId)
        if (result.isSuccess) {
            local.deleteInventoryItem(userId, itemId)
            local.markOfflineWritesSynced(userId)
        }
        return result
    }

    override suspend fun saveExpense(userId: String, expense: Expense): Result<Unit> =
        cloud.saveExpense(userId, expense)

    override suspend fun deleteExpense(userId: String, expenseId: String): Result<Unit> {
        val result = cloud.deleteExpense(userId, expenseId)
        if (result.isSuccess) {
            local.deleteExpense(userId, expenseId)
            local.markOfflineWritesSynced(userId)
        }
        return result
    }

    override suspend fun savePartyPayment(userId: String, payment: PartyLedgerPayment): Result<Unit> =
        cloud.savePartyPayment(userId, payment)

    override suspend fun deletePartyPayment(userId: String, paymentId: String): Result<Unit> {
        val result = cloud.deletePartyPayment(userId, paymentId)
        if (result.isSuccess) {
            local.deletePartyPayment(userId, paymentId)
            local.markOfflineWritesSynced(userId)
        }
        return result
    }

    override suspend fun saveInvoiceWithAutoStock(
        userId: String,
        rawInvoice: Invoice,
        existingInventory: List<InventoryItem>,
        updateStock: Boolean,
        autoCreateMissingItems: Boolean,
        incrementProfileCounter: Boolean,
    ): Result<Invoice> = cloud.saveInvoiceWithAutoStock(
        userId = userId,
        rawInvoice = rawInvoice,
        existingInventory = existingInventory,
        updateStock = updateStock,
        autoCreateMissingItems = autoCreateMissingItems,
        incrementProfileCounter = incrementProfileCounter,
    )

    override suspend fun bulkImportInvoices(
        userId: String,
        invoices: List<Invoice>,
        existingInventory: List<InventoryItem>,
        updateStock: Boolean,
        autoCreateMissingItems: Boolean,
    ): Result<Int> = cloud.bulkImportInvoices(
        userId = userId,
        invoices = invoices,
        existingInventory = existingInventory,
        updateStock = updateStock,
        autoCreateMissingItems = autoCreateMissingItems,
    )

    override suspend fun restoreFromBackup(
        userId: String,
        bundle: BillingBackupBundle,
        existingProfile: BusinessProfile?,
        existingParties: List<Party>,
        existingInventory: List<InventoryItem>,
        existingInvoices: List<Invoice>,
    ): Result<RestoreSummary> {
        val cloudResult = cloud.restoreFromBackup(
            userId = userId,
            bundle = bundle,
            existingProfile = existingProfile,
            existingParties = existingParties,
            existingInventory = existingInventory,
            existingInvoices = existingInvoices,
        )
        if (cloudResult.isSuccess) {
            // Also keep local offline store immediately updated with restored data
            local.restoreFromBackup(
                userId = userId,
                bundle = bundle,
                existingProfile = existingProfile,
                existingParties = existingParties,
                existingInventory = existingInventory,
                existingInvoices = existingInvoices,
            )
            local.markOfflineWritesSynced(userId)
        }
        return cloudResult
    }

    override suspend fun updateInvoicePaymentStatus(
        userId: String,
        invoiceId: String,
        status: PaymentStatus,
        paymentMode: String,
    ): Result<Unit> = cloud.updateInvoicePaymentStatus(userId, invoiceId, status, paymentMode)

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
    ): Result<Int> {
        val cloudResult = cloud.deleteInvoicesWithStockReversal(
            userId = userId,
            invoices = invoices,
            existingInventory = existingInventory,
            relatedMovementIds = relatedMovementIds,
        )
        if (cloudResult.isSuccess) {
            local.deleteInvoicesWithStockReversal(
                userId = userId,
                invoices = invoices,
                existingInventory = existingInventory,
                relatedMovementIds = relatedMovementIds,
            )
            local.markOfflineWritesSynced(userId)
        }
        return cloudResult
    }

    override suspend fun deleteStockMovements(
        userId: String,
        movementIds: List<String>,
    ): Result<Int> {
        val cloudResult = cloud.deleteStockMovements(userId, movementIds)
        if (cloudResult.isSuccess) {
            local.deleteStockMovements(userId, movementIds)
            local.markOfflineWritesSynced(userId)
        }
        return cloudResult
    }

    override suspend fun deleteAccountData(userId: String): Result<Unit> {
        val cloudResult = cloud.deleteAccountData(userId)
        local.deleteAccountData(userId)
        return cloudResult
    }

    /**
     * Merges offline-created/restored data from [LocalBillingStore] into Firestore `users/{userId}/...`
     * with full deduplication so no bills, parties, stock items, or settings are lost or duplicated.
     */
    suspend fun syncLocalOfflineDataToCloud(
        userId: String,
        existingProfile: BusinessProfile?,
        existingParties: List<Party>,
        existingInventory: List<InventoryItem>,
        existingInvoices: List<Invoice>,
        onlyIfPending: Boolean = true,
    ): Result<RestoreSummary?> {
        if (onlyIfPending && !local.hasPendingOfflineWrites()) {
            return Result.success(null)
        }
        if (!local.hasAnyLocalData()) {
            local.markOfflineWritesSynced(userId)
            return Result.success(null)
        }
        val localBundle = local.snapshotAsBackupBundle()
        val result = cloud.restoreFromBackup(
            userId = userId,
            bundle = localBundle,
            existingProfile = existingProfile,
            existingParties = existingParties,
            existingInventory = existingInventory,
            existingInvoices = existingInvoices,
        )
        if (result.isSuccess) {
            local.markOfflineWritesSynced(userId)
        }
        return result.map { it }
    }
}

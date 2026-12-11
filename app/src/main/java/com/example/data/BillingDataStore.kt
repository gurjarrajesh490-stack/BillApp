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

interface BillingDataStore {
    fun observeProfile(userId: String): Flow<BusinessProfile?>
    fun observeInvoices(userId: String): Flow<List<Invoice>>
    fun observeInventory(userId: String): Flow<List<InventoryItem>>
    fun observeParties(userId: String): Flow<List<Party>>
    fun observeStockMovements(userId: String): Flow<List<StockMovement>>
    fun observeShippingAddresses(userId: String): Flow<List<SavedShippingAddress>>
    fun observeVehicles(userId: String): Flow<List<SavedVehicle>>
    fun observeExpenses(userId: String): Flow<List<Expense>>
    fun observePartyPayments(userId: String): Flow<List<PartyLedgerPayment>>

    // On-demand one-time getDocs & date-bounded queries (cost-optimized: no continuous listeners)
    suspend fun fetchProfileOnce(userId: String): Result<BusinessProfile?>
    suspend fun fetchInvoicesOnce(userId: String, limit: Long = 0L): Result<List<Invoice>>
    suspend fun fetchInvoicesInDateRange(userId: String, startMillis: Long, endMillis: Long): Result<List<Invoice>>
    suspend fun fetchInventoryOnce(userId: String): Result<List<InventoryItem>>
    suspend fun fetchPartiesOnce(userId: String): Result<List<Party>>
    suspend fun fetchStockMovementsOnce(userId: String, limit: Long = 500L): Result<List<StockMovement>>
    suspend fun fetchShippingAddressesOnce(userId: String): Result<List<SavedShippingAddress>>
    suspend fun fetchVehiclesOnce(userId: String): Result<List<SavedVehicle>>
    suspend fun fetchExpensesOnce(userId: String, limit: Long = 0L): Result<List<Expense>>
    suspend fun fetchExpensesInDateRange(userId: String, startMillis: Long, endMillis: Long): Result<List<Expense>>
    suspend fun fetchPartyPaymentsOnce(userId: String, limit: Long = 0L): Result<List<PartyLedgerPayment>>
    suspend fun fetchPartyPaymentsInDateRange(userId: String, startMillis: Long, endMillis: Long): Result<List<PartyLedgerPayment>>
    suspend fun fetchSubscriptionConfigOnce(): Result<SubscriptionPlanConfig>
    suspend fun fetchAppSubscriptionSettingsOnce(): Result<AppSubscriptionSettings>
    suspend fun fetchTeamMembersOnce(userId: String): Result<List<TeamMember>>
    suspend fun fetchSharedWorkspacesOnce(memberEmail: String): Result<List<WorkspaceLink>>

    fun observeSubscriptionConfig(): Flow<SubscriptionPlanConfig>
    fun observeAppSubscriptionSettings(): Flow<AppSubscriptionSettings>
    fun observeAllRegisteredUsers(): Flow<List<RegisteredUserEntry>>
    fun observeTeamMembers(userId: String): Flow<List<TeamMember>>
    fun observeSharedWorkspaces(memberEmail: String): Flow<List<WorkspaceLink>>
    fun observeSubscriptionRequests(userId: String, isAdmin: Boolean): Flow<List<SubscriptionMandateRequest>>

    suspend fun saveProfile(userId: String, profile: BusinessProfile): Result<Unit>
    suspend fun syncUserSessionProfile(
        userId: String,
        email: String,
        displayName: String,
        currentPlan: String,
        planStatus: String,
    ): Result<Unit>
    suspend fun completeQuickBusinessProfile(
        userId: String,
        firmName: String,
        mobileNumber: String,
        email: String,
        displayName: String,
    ): Result<Unit>
    suspend fun saveAppSubscriptionSettings(settings: AppSubscriptionSettings): Result<Unit>
    suspend fun ensureTrialInitialized(userId: String, freeTrialDays: Int): Result<Unit>
    suspend fun updateAccountMode(userId: String, accountMode: AccountMode): Result<Unit>
    suspend fun saveSubscriptionConfig(config: SubscriptionPlanConfig): Result<Unit>
    suspend fun saveTeamMember(
        ownerUid: String,
        ownerCompanyName: String,
        ownerEmail: String,
        member: TeamMember,
    ): Result<Unit>
    suspend fun ensureTeamWorkspaceLinksSynced(
        ownerUid: String,
        ownerCompanyName: String,
        ownerEmail: String,
        members: List<TeamMember>,
        existingMemberEmails: List<String>,
    ): Result<Unit> = Result.success(Unit)
    suspend fun deleteTeamMember(ownerUid: String, member: TeamMember): Result<Unit>
    suspend fun submitSubscriptionMandateRequest(request: SubscriptionMandateRequest): Result<Unit>
    suspend fun reviewSubscriptionMandateRequest(
        request: SubscriptionMandateRequest,
        approve: Boolean,
    ): Result<Unit>

    suspend fun saveParty(userId: String, party: Party): Result<Unit>
    suspend fun savePartiesBatch(userId: String, parties: List<Party>): Result<Int>
    suspend fun deleteParty(userId: String, partyId: String): Result<Unit>

    suspend fun saveShippingAddress(userId: String, shipping: SavedShippingAddress): Result<Unit>
    suspend fun deleteShippingAddress(userId: String, addressId: String): Result<Unit>
    suspend fun saveVehicle(userId: String, vehicle: SavedVehicle): Result<Unit>
    suspend fun deleteVehicle(userId: String, vehicleId: String): Result<Unit>

    suspend fun saveInventoryItem(userId: String, item: InventoryItem): Result<String>
    suspend fun saveInventoryItemsBatch(userId: String, items: List<InventoryItem>): Result<Int>
    suspend fun adjustStockManually(
        userId: String,
        item: InventoryItem,
        deltaQty: Double,
        note: String,
    ): Result<Unit>

    suspend fun quickStockIn(
        userId: String,
        item: InventoryItem,
        addQty: Double,
        purchaseCost: Double?,
        supplierOrNote: String,
    ): Result<Unit>

    suspend fun deleteInventoryItem(userId: String, itemId: String): Result<Unit>

    suspend fun saveExpense(userId: String, expense: Expense): Result<Unit>
    suspend fun deleteExpense(userId: String, expenseId: String): Result<Unit>

    suspend fun savePartyPayment(userId: String, payment: PartyLedgerPayment): Result<Unit>
    suspend fun deletePartyPayment(userId: String, paymentId: String): Result<Unit>

    suspend fun saveInvoiceWithAutoStock(
        userId: String,
        rawInvoice: Invoice,
        existingInventory: List<InventoryItem>,
        updateStock: Boolean = true,
        autoCreateMissingItems: Boolean = true,
        incrementProfileCounter: Boolean = true,
    ): Result<Invoice>

    suspend fun bulkImportInvoices(
        userId: String,
        invoices: List<Invoice>,
        existingInventory: List<InventoryItem>,
        updateStock: Boolean,
        autoCreateMissingItems: Boolean,
    ): Result<Int>

    suspend fun restoreFromBackup(
        userId: String,
        bundle: BillingBackupBundle,
        existingProfile: BusinessProfile?,
        existingParties: List<Party>,
        existingInventory: List<InventoryItem>,
        existingInvoices: List<Invoice>,
    ): Result<RestoreSummary>

    suspend fun updateInvoicePaymentStatus(
        userId: String,
        invoiceId: String,
        status: PaymentStatus,
        paymentMode: String,
    ): Result<Unit>

    suspend fun deleteInvoiceWithStockReversal(
        userId: String,
        invoice: Invoice,
        existingInventory: List<InventoryItem>,
    ): Result<Unit>

    suspend fun deleteInvoicesWithStockReversal(
        userId: String,
        invoices: List<Invoice>,
        existingInventory: List<InventoryItem>,
        relatedMovementIds: List<String> = emptyList(),
    ): Result<Int>

    suspend fun deleteStockMovements(
        userId: String,
        movementIds: List<String>,
    ): Result<Int>

    suspend fun deleteAccountData(userId: String): Result<Unit>
}

package com.example.data

import com.example.model.AccountMode
import com.example.model.AppSubscriptionSettings
import com.example.model.BusinessProfile
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.Party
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
    suspend fun adjustStockManually(
        userId: String,
        item: InventoryItem,
        deltaQty: Double,
        note: String,
    ): Result<Unit>

    suspend fun deleteInventoryItem(userId: String, itemId: String): Result<Unit>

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

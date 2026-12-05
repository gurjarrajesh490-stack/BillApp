package com.example.data

import com.example.model.BusinessProfile
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.Party
import com.example.model.PaymentStatus
import com.example.model.SavedShippingAddress
import com.example.model.SavedVehicle
import com.example.model.StockMovement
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

    override fun observeProfile(userId: String): Flow<BusinessProfile?> =
        cloud.observeProfile(userId).onEach { profile ->
            if (!local.hasPendingOfflineWrites()) {
                local.mirrorProfileFromCloud(userId, profile)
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

    override suspend fun saveProfile(userId: String, profile: BusinessProfile): Result<Unit> =
        cloud.saveProfile(userId, profile)

    override suspend fun saveParty(userId: String, party: Party): Result<Unit> =
        cloud.saveParty(userId, party)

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

    override suspend fun adjustStockManually(
        userId: String,
        item: InventoryItem,
        deltaQty: Double,
        note: String,
    ): Result<Unit> = cloud.adjustStockManually(userId, item, deltaQty, note)

    override suspend fun deleteInventoryItem(userId: String, itemId: String): Result<Unit> {
        val result = cloud.deleteInventoryItem(userId, itemId)
        if (result.isSuccess) {
            local.deleteInventoryItem(userId, itemId)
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

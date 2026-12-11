package com.example.data

import android.content.Context
import com.example.R
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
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
import com.example.model.OFFER_MODE_OFFER
import com.example.model.OFFER_MODE_STANDARD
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
import com.example.model.TaxType
import com.example.model.TeamMember
import com.example.model.TeamRole
import com.example.model.WorkspaceLink
import com.example.util.BackupRestoreManager
import com.example.util.BillingBackupBundle
import com.example.util.IndianGstCalculator
import com.example.util.RestoreSummary
import com.example.util.SubscriptionCalculator
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Date
import java.util.Locale

class KhataBillRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) : BillingDataStore {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id),
        ),
    )

    private fun requireAuthenticatedUid(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    /**
     * Resolves the active workspace owner UID. Supports both personal workspaces (`uid == expectedUserId`)
     * and invited multi-user team workspaces (server-side verified by Firestore `canAccessWorkspace`).
     */
    private fun requireUserId(expectedUserId: String? = null): String {
        val signedInUid = requireAuthenticatedUid()
        if (!expectedUserId.isNullOrBlank()) {
            return expectedUserId.trim()
        }
        return signedInUid
    }

    private fun requireOwnUserId(expectedUserId: String): String {
        val uid = requireAuthenticatedUid()
        check(uid == expectedUserId) { "Only the workspace owner can perform this action." }
        return uid
    }

    private fun userDoc(uid: String) = db.collection("users").document(uid)
    private fun partiesCol(uid: String) = userDoc(uid).collection("parties")
    private fun inventoryCol(uid: String) = userDoc(uid).collection("inventory")
    private fun invoicesCol(uid: String) = userDoc(uid).collection("invoices")
    private fun movementsCol(uid: String) = userDoc(uid).collection("stock_movements")
    private fun shippingAddressesCol(uid: String) = userDoc(uid).collection("shipping_addresses")
    private fun vehiclesCol(uid: String) = userDoc(uid).collection("vehicles")
    private fun expensesCol(uid: String) = userDoc(uid).collection("expenses")
    private fun partyPaymentsCol(uid: String) = userDoc(uid).collection("party_payments")
    private fun teamMembersCol(uid: String) = userDoc(uid).collection("team_members")
    private fun subscriptionConfigDoc() = db.collection("app_settings").document("subscription_config")
    private fun appSubscriptionSettingsDoc() = db.collection("app_config").document("subscription_settings")
    private fun workspaceLinksCol() = db.collection("workspace_links")
    private fun subscriptionRequestsCol() = db.collection("subscription_requests")

    // --- REALTIME SNAPSHOT OBSERVERS ---

    override fun observeProfile(userId: String): Flow<BusinessProfile?> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid"
        emitAll(
            userDoc(uid)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(BusinessProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else {
                        null
                    }
                }
                .catch { error ->
                    logStreamError(error, OperationType.GET, path, uid)
                    throw error
                },
        )
    }

    override fun observeInvoices(userId: String): Flow<List<Invoice>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/invoices"
        emitAll(
            invoicesCol(uid)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc -> parseInvoiceSnapshot(doc) }
                }
                .catch { error ->
                    logStreamError(error, OperationType.LIST, path, uid)
                    throw error
                },
        )
    }

    override fun observeInventory(userId: String): Flow<List<InventoryItem>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/inventory"
        emitAll(
            inventoryCol(uid)
                .orderBy("name", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(InventoryItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    logStreamError(error, OperationType.LIST, path, uid)
                    throw error
                },
        )
    }

    override fun observeParties(userId: String): Flow<List<Party>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/parties"
        emitAll(
            partiesCol(uid)
                .orderBy("name", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(Party::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    logStreamError(error, OperationType.LIST, path, uid)
                    throw error
                },
        )
    }

    override fun observeStockMovements(userId: String): Flow<List<StockMovement>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/stock_movements"
        emitAll(
            movementsCol(uid)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(StockMovement::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    logStreamError(error, OperationType.LIST, path, uid)
                    throw error
                },
        )
    }

    override fun observeShippingAddresses(userId: String): Flow<List<SavedShippingAddress>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/shipping_addresses"
        emitAll(
            shippingAddressesCol(uid)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(SavedShippingAddress::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedBy { it.name.ifBlank { it.address }.lowercase(Locale.US) }
                }
                .catch { error ->
                    logStreamError(error, OperationType.LIST, path, uid)
                    throw error
                },
        )
    }

    override fun observeVehicles(userId: String): Flow<List<SavedVehicle>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/vehicles"
        emitAll(
            vehiclesCol(uid)
                .orderBy("vehicleNumber", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(SavedVehicle::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
                .catch { error ->
                    logStreamError(error, OperationType.LIST, path, uid)
                    throw error
                },
        )
    }

    private fun parseInvoiceSnapshot(doc: DocumentSnapshot): Invoice? {
        val data = doc.data ?: return null
        val rawItems = (data["items"] as? List<*>) ?: emptyList<Any>()
        val parsedItems = rawItems.mapNotNull { entry ->
            (entry as? Map<*, *>)?.let { InvoiceLineItem.fromMap(it) }
        }
        return Invoice(
            id = doc.id,
            userId = data["userId"] as? String ?: "",
            invoiceNumber = data["invoiceNumber"] as? String ?: "",
            invoiceDate = data["invoiceDate"] as? String ?: "",
            billType = BillType.fromRaw(data["billType"] as? String).name,
            paymentStatus = PaymentStatus.fromRaw(data["paymentStatus"] as? String).name,
            paymentMode = data["paymentMode"] as? String ?: "",
            source = InvoiceSource.fromRaw(data["source"] as? String).name,
            ewayBillNumber = data["ewayBillNumber"] as? String ?: "",
            deliveryNote = data["deliveryNote"] as? String ?: "",
            vehicleNumber = data["vehicleNumber"] as? String ?: "",
            buyerName = data["buyerName"] as? String ?: "",
            buyerAddress = data["buyerAddress"] as? String ?: "",
            buyerCityPin = data["buyerCityPin"] as? String ?: "",
            buyerGstin = data["buyerGstin"] as? String ?: "",
            buyerState = data["buyerState"] as? String ?: "",
            buyerMobile = data["buyerMobile"] as? String ?: "",
            consigneeName = data["consigneeName"] as? String ?: "",
            consigneeAddress = data["consigneeAddress"] as? String ?: "",
            consigneeState = data["consigneeState"] as? String ?: "",
            buyerOrderNo = data["buyerOrderNo"] as? String ?: "",
            buyerOrderDate = data["buyerOrderDate"] as? String ?: "",
            dispatchDocNo = data["dispatchDocNo"] as? String ?: "",
            deliveryNoteDate = data["deliveryNoteDate"] as? String ?: "",
            dispatchedThrough = data["dispatchedThrough"] as? String ?: "",
            destination = data["destination"] as? String ?: "",
            termsOfDelivery = data["termsOfDelivery"] as? String ?: "",
            taxType = TaxType.fromRaw(data["taxType"] as? String).name,
            items = parsedItems,
            totalQty = (data["totalQty"] as? Number)?.toDouble() ?: 0.0,
            taxableValue = (data["taxableValue"] as? Number)?.toDouble() ?: 0.0,
            igstAmount = (data["igstAmount"] as? Number)?.toDouble() ?: 0.0,
            cgstAmount = (data["cgstAmount"] as? Number)?.toDouble() ?: 0.0,
            sgstAmount = (data["sgstAmount"] as? Number)?.toDouble() ?: 0.0,
            totalTax = (data["totalTax"] as? Number)?.toDouble() ?: 0.0,
            roundOff = (data["roundOff"] as? Number)?.toDouble() ?: 0.0,
            grandTotal = (data["grandTotal"] as? Number)?.toDouble() ?: 0.0,
            amountInWords = data["amountInWords"] as? String ?: "",
            stockUpdated = data["stockUpdated"] as? Boolean ?: false,
            notes = data["notes"] as? String ?: "",
            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
            updatedAt = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
        )
    }

    private fun logStreamError(error: Throwable, op: OperationType, path: String, uid: String) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, op, path)
        }
    }

    override fun observeSubscriptionConfig(): Flow<SubscriptionPlanConfig> = flow {
        val uid = requireAuthenticatedUid()
        val path = "app_settings/subscription_config"
        emitAll(
            subscriptionConfigDoc()
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(SubscriptionPlanConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?: SubscriptionPlanConfig()
                    } else {
                        SubscriptionPlanConfig()
                    }
                }
                .catch { error ->
                    logStreamError(error, OperationType.GET, path, uid)
                    emit(SubscriptionPlanConfig())
                },
        )
    }

    override fun observeAppSubscriptionSettings(): Flow<AppSubscriptionSettings> = flow {
        val uid = requireAuthenticatedUid()
        val path = "app_config/subscription_settings"
        emitAll(
            appSubscriptionSettingsDoc()
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(AppSubscriptionSettings::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?: AppSubscriptionSettings()
                    } else {
                        AppSubscriptionSettings()
                    }
                }
                .catch { error ->
                    logStreamError(error, OperationType.GET, path, uid)
                    emit(AppSubscriptionSettings())
                },
        )
    }

    override fun observeAllRegisteredUsers(): Flow<List<RegisteredUserEntry>> = flow {
        val uid = requireAuthenticatedUid()
        val email = auth.currentUser?.email.orEmpty()
        if (!SubscriptionCalculator.isAppAdminEmail(email)) {
            emit(emptyList())
            return@flow
        }
        val path = "users"
        emitAll(
            db.collection("users")
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        val data = doc.data ?: return@mapNotNull null
                        val firm = (data["firmName"] as? String)?.trim().orEmpty()
                            .ifBlank { (data["companyName"] as? String)?.trim().orEmpty() }
                        val mobile = (data["mobileNumber"] as? String)?.trim().orEmpty()
                            .ifBlank { (data["mobile"] as? String)?.trim().orEmpty() }
                        val plan = (data["currentPlan"] as? String)?.trim().orEmpty().ifBlank { "free" }
                        val status = (data["planStatus"] as? String)?.trim().orEmpty().ifBlank {
                            if (plan != "free") "active" else "free"
                        }
                        RegisteredUserEntry(
                            uid = (data["uid"] as? String)?.ifBlank { doc.id } ?: doc.id,
                            email = (data["email"] as? String)?.trim().orEmpty(),
                            displayName = (data["displayName"] as? String)?.trim().orEmpty(),
                            firmName = firm,
                            mobileNumber = mobile,
                            currentPlan = plan,
                            planStatus = status,
                            createdAt = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                            lastActive = doc.getTimestamp("lastActive", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                                ?: doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                        )
                    }.sortedByDescending { it.lastActive?.seconds ?: it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    logStreamError(error, OperationType.LIST, path, uid)
                    emit(emptyList())
                },
        )
    }

    override fun observeTeamMembers(userId: String): Flow<List<TeamMember>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/team_members"
        emitAll(
            teamMembersCol(uid)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        doc.toObject(TeamMember::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }
                }
                .catch { error ->
                    logStreamError(error, OperationType.LIST, path, uid)
                    throw error
                },
        )
    }

    override fun observeSharedWorkspaces(memberEmail: String): Flow<List<WorkspaceLink>> = flow {
        val uid = requireAuthenticatedUid()
        val cleanEmail = memberEmail.ifBlank { auth.currentUser?.email.orEmpty() }
            .trim()
            .lowercase(Locale.US)
        if (cleanEmail.isBlank()) {
            emit(emptyList())
            return@flow
        }
        val path = "workspace_links"
        emitAll(
            workspaceLinksCol()
                .whereEqualTo("memberEmail", cleanEmail)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        doc.toObject(WorkspaceLink::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }.filter { it.active && it.ownerUid.isNotBlank() && it.ownerUid != uid }
                }
                .catch { error ->
                    logStreamError(error, OperationType.LIST, path, uid)
                    emit(emptyList())
                },
        )
    }

    override fun observeSubscriptionRequests(userId: String, isAdmin: Boolean): Flow<List<SubscriptionMandateRequest>> = flow {
        val uid = requireAuthenticatedUid()
        val path = "subscription_requests"
        val query = if (isAdmin) {
            subscriptionRequestsCol().orderBy("createdAt", Query.Direction.DESCENDING).limit(100)
        } else {
            subscriptionRequestsCol().whereEqualTo("userId", uid)
        }
        emitAll(
            query
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        doc.toObject(SubscriptionMandateRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }.sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
                .catch { error ->
                    logStreamError(error, OperationType.LIST, path, uid)
                    emit(emptyList())
                },
        )
    }

    override fun observeExpenses(userId: String): Flow<List<Expense>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/expenses"
        emitAll(
            expensesCol(uid)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        doc.toObject(Expense::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }
                }
                .catch { error ->
                    logStreamError(error, OperationType.LIST, path, uid)
                    throw error
                },
        )
    }

    override fun observePartyPayments(userId: String): Flow<List<PartyLedgerPayment>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/party_payments"
        emitAll(
            partyPaymentsCol(uid)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        doc.toObject(PartyLedgerPayment::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    }
                }
                .catch { error ->
                    logStreamError(error, OperationType.LIST, path, uid)
                    throw error
                },
        )
    }

    // --- COST-OPTIMIZED ONE-TIME getDocs & DATE-BOUNDED QUERIES (NO CONTINUOUS LISTENERS) ---

    override suspend fun fetchProfileOnce(userId: String): Result<BusinessProfile?> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId(userId)
            val snap = userDoc(uid).get().await()
            val profile = if (snap.exists()) {
                snap.toObject(BusinessProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else {
                null
            }
            Result.success(profile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    override suspend fun fetchInvoicesOnce(userId: String, limit: Long): Result<List<Invoice>> {
        val path = "users/$userId/invoices"
        return try {
            val uid = requireUserId(userId)
            val snap = if (limit > 0L) {
                invoicesCol(uid)
                    .orderBy("createdAt", Query.Direction.DESCENDING)
                    .limit(limit)
                    .get()
                    .await()
            } else {
                // Fetch ALL invoices (unlimited) including any docs without createdAt, then sort descending by invoice number
                invoicesCol(uid)
                    .get()
                    .await()
            }
            val list = snap.documents.mapNotNull { parseInvoiceSnapshot(it) }
            Result.success(IndianGstCalculator.sortInvoicesDescendingByNumber(list))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun fetchInvoicesInDateRange(
        userId: String,
        startMillis: Long,
        endMillis: Long,
    ): Result<List<Invoice>> {
        val path = "users/$userId/invoices"
        return try {
            val uid = requireUserId(userId)
            val startTs = Timestamp(Date(startMillis.coerceAtLeast(0L)))
            val endTs = Timestamp(Date(endMillis.coerceAtLeast(startMillis)))
            val snap = invoicesCol(uid)
                .whereGreaterThanOrEqualTo("createdAt", startTs)
                .whereLessThanOrEqualTo("createdAt", endTs)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .get()
                .await()
            Result.success(snap.documents.mapNotNull { parseInvoiceSnapshot(it) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun fetchInventoryOnce(userId: String): Result<List<InventoryItem>> {
        val path = "users/$userId/inventory"
        return try {
            val uid = requireUserId(userId)
            val snap = inventoryCol(uid)
                .orderBy("name", Query.Direction.ASCENDING)
                .get()
                .await()
            Result.success(snap.toObjects(InventoryItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun fetchPartiesOnce(userId: String): Result<List<Party>> {
        val path = "users/$userId/parties"
        return try {
            val uid = requireUserId(userId)
            val snap = partiesCol(uid)
                .orderBy("name", Query.Direction.ASCENDING)
                .get()
                .await()
            Result.success(snap.toObjects(Party::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun fetchStockMovementsOnce(userId: String, limit: Long): Result<List<StockMovement>> {
        val path = "users/$userId/stock_movements"
        return try {
            val uid = requireUserId(userId)
            val snap = movementsCol(uid)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(limit.coerceIn(1L, 500L))
                .get()
                .await()
            Result.success(snap.toObjects(StockMovement::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun fetchShippingAddressesOnce(userId: String): Result<List<SavedShippingAddress>> {
        val path = "users/$userId/shipping_addresses"
        return try {
            val uid = requireUserId(userId)
            val snap = shippingAddressesCol(uid).get().await()
            val list = snap.toObjects(SavedShippingAddress::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .sortedBy { it.name.ifBlank { it.address }.lowercase(Locale.US) }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun fetchVehiclesOnce(userId: String): Result<List<SavedVehicle>> {
        val path = "users/$userId/vehicles"
        return try {
            val uid = requireUserId(userId)
            val snap = vehiclesCol(uid)
                .orderBy("vehicleNumber", Query.Direction.ASCENDING)
                .get()
                .await()
            Result.success(snap.toObjects(SavedVehicle::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun fetchExpensesOnce(userId: String, limit: Long): Result<List<Expense>> {
        val path = "users/$userId/expenses"
        return try {
            val uid = requireUserId(userId)
            val snap = if (limit > 0L) {
                expensesCol(uid)
                    .orderBy("createdAt", Query.Direction.DESCENDING)
                    .limit(limit)
                    .get()
                    .await()
            } else {
                expensesCol(uid)
                    .orderBy("createdAt", Query.Direction.DESCENDING)
                    .get()
                    .await()
            }
            val list = snap.documents.mapNotNull { doc ->
                doc.toObject(Expense::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun fetchExpensesInDateRange(
        userId: String,
        startMillis: Long,
        endMillis: Long,
    ): Result<List<Expense>> {
        val path = "users/$userId/expenses"
        return try {
            val uid = requireUserId(userId)
            val startTs = Timestamp(Date(startMillis.coerceAtLeast(0L)))
            val endTs = Timestamp(Date(endMillis.coerceAtLeast(startMillis)))
            val snap = expensesCol(uid)
                .whereGreaterThanOrEqualTo("createdAt", startTs)
                .whereLessThanOrEqualTo("createdAt", endTs)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .get()
                .await()
            val list = snap.documents.mapNotNull { doc ->
                doc.toObject(Expense::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun fetchPartyPaymentsOnce(userId: String, limit: Long): Result<List<PartyLedgerPayment>> {
        val path = "users/$userId/party_payments"
        return try {
            val uid = requireUserId(userId)
            val snap = if (limit > 0L) {
                partyPaymentsCol(uid)
                    .orderBy("createdAt", Query.Direction.DESCENDING)
                    .limit(limit)
                    .get()
                    .await()
            } else {
                partyPaymentsCol(uid)
                    .orderBy("createdAt", Query.Direction.DESCENDING)
                    .get()
                    .await()
            }
            val list = snap.documents.mapNotNull { doc ->
                doc.toObject(PartyLedgerPayment::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun fetchPartyPaymentsInDateRange(
        userId: String,
        startMillis: Long,
        endMillis: Long,
    ): Result<List<PartyLedgerPayment>> {
        val path = "users/$userId/party_payments"
        return try {
            val uid = requireUserId(userId)
            val startTs = Timestamp(Date(startMillis.coerceAtLeast(0L)))
            val endTs = Timestamp(Date(endMillis.coerceAtLeast(startMillis)))
            val snap = partyPaymentsCol(uid)
                .whereGreaterThanOrEqualTo("createdAt", startTs)
                .whereLessThanOrEqualTo("createdAt", endTs)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .get()
                .await()
            val list = snap.documents.mapNotNull { doc ->
                doc.toObject(PartyLedgerPayment::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
            Result.success(list)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun fetchSubscriptionConfigOnce(): Result<SubscriptionPlanConfig> {
        val path = "app_settings/subscription_config"
        return try {
            requireAuthenticatedUid()
            val snap = subscriptionConfigDoc().get().await()
            val cfg = if (snap.exists()) {
                snap.toObject(SubscriptionPlanConfig::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    ?: SubscriptionPlanConfig()
            } else {
                SubscriptionPlanConfig()
            }
            Result.success(cfg)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    override suspend fun fetchAppSubscriptionSettingsOnce(): Result<AppSubscriptionSettings> {
        val path = "app_config/subscription_settings"
        return try {
            requireAuthenticatedUid()
            val snap = appSubscriptionSettingsDoc().get().await()
            val parsed = if (snap.exists()) {
                val data = snap.data ?: emptyMap<String, Any>()
                val rawMap = data["planOfferModes"] as? Map<*, *>
                val planModes = rawMap?.entries
                    ?.mapNotNull { (k, v) ->
                        val key = k as? String ?: return@mapNotNull null
                        val mode = (v as? String)?.trim()?.lowercase(Locale.US) ?: OFFER_MODE_STANDARD
                        key to if (mode == OFFER_MODE_OFFER) OFFER_MODE_OFFER else OFFER_MODE_STANDARD
                    }
                    ?.toMap()
                    ?: emptyMap()
                AppSubscriptionSettings(
                    offerBannerEnabled = data["offerBannerEnabled"] as? Boolean ?: false,
                    offerTitle = data["offerTitle"] as? String ?: "",
                    discountBadgeText = data["discountBadgeText"] as? String ?: "",
                    offerExpiryDate = data["offerExpiryDate"] as? String ?: "",
                    activeOfferMode = (data["activeOfferMode"] as? String)?.trim()?.lowercase(Locale.US)
                        ?.takeIf { it == OFFER_MODE_OFFER } ?: OFFER_MODE_STANDARD,
                    activeOfferId = (data["activeOfferId"] as? String)?.trim()?.ifBlank { "offer" } ?: "offer",
                    planOfferModes = planModes,
                    tier1Enabled = data["tier1Enabled"] as? Boolean ?: true,
                    tier2Enabled = data["tier2Enabled"] as? Boolean ?: true,
                    tier3Enabled = data["tier3Enabled"] as? Boolean ?: true,
                    tier4Enabled = data["tier4Enabled"] as? Boolean ?: true,
                    tier5Enabled = data["tier5Enabled"] as? Boolean ?: true,
                    updatedAt = snap.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE),
                )
            } else {
                AppSubscriptionSettings()
            }
            Result.success(parsed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    override suspend fun fetchTeamMembersOnce(userId: String): Result<List<TeamMember>> {
        val path = "users/$userId/team_members"
        return try {
            val uid = requireUserId(userId)
            val snap = teamMembersCol(uid)
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .get()
                .await()
            Result.success(snap.toObjects(TeamMember::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun fetchSharedWorkspacesOnce(memberEmail: String): Result<List<WorkspaceLink>> {
        val path = "workspace_links"
        return try {
            val uid = requireAuthenticatedUid()
            val clean = memberEmail.ifBlank { auth.currentUser?.email.orEmpty() }
                .trim()
                .lowercase(Locale.US)
            if (clean.isBlank()) return Result.success(emptyList())
            val snap = workspaceLinksCol()
                .whereEqualTo("memberEmail", clean)
                .get()
                .await()
            val links = snap.toObjects(WorkspaceLink::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                .filter { it.active && it.ownerUid.isNotBlank() && it.ownerUid != uid }
            Result.success(links)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    // --- BUSINESS PROFILE ---

    override suspend fun saveProfile(userId: String, profile: BusinessProfile): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireOwnUserId(userId)
            val company = profile.companyName.trim().ifBlank { "My Business" }.take(150)
            val firmMirror = profile.firmName.trim().ifBlank {
                if (company.equals("My Business", ignoreCase = true)) "" else company
            }.take(150)
            val mobileClean = profile.mobile.trim().take(30)
            val mobileMirror = profile.mobileNumber.trim().ifBlank { mobileClean }.take(30)
            val state = profile.state.trim().ifBlank { "Rajasthan" }.take(100)
            val nextNo = profile.nextInvoiceNumber.coerceIn(1L, 99999999L)
            val docRef = userDoc(uid)
            val existingSnap = docRef.get().await()

            if (existingSnap.exists()) {
                val updateMap = mapOf(
                    "uid" to uid,
                    "companyName" to company,
                    "firmName" to firmMirror,
                    "address" to profile.address.trim().take(400),
                    "city" to profile.city.trim().take(100),
                    "state" to state,
                    "email" to profile.email.trim().take(150),
                    "gstin" to profile.gstin.trim().uppercase(Locale.US).take(20),
                    "mobile" to mobileClean,
                    "mobileNumber" to mobileMirror,
                    "bankName" to profile.bankName.trim().take(150),
                    "accountNo" to profile.accountNo.trim().take(50),
                    "ifscCode" to profile.ifscCode.trim().uppercase(Locale.US).take(20),
                    "panNo" to profile.panNo.trim().uppercase(Locale.US).take(20),
                    "declaration" to profile.declaration.trim().ifBlank { BusinessProfile.DEFAULT_DECLARATION }.take(500),
                    "jurisdiction" to profile.jurisdiction.trim().take(120),
                    "signatoryName" to profile.signatoryName.trim().ifBlank { "Authorised Signatory" }.take(100),
                    "invoicePrefix" to profile.invoicePrefix.trim().take(20),
                    "nextInvoiceNumber" to nextNo,
                    // Cost Optimization: Keep base64 logo/signature strictly on-device, never store base64 blobs in Firestore
                    "logoBase64" to "",
                    "signatureBase64" to "",
                    "invoiceTemplate" to InvoiceTemplate.fromRaw(profile.invoiceTemplate).name,
                    "accountMode" to AccountMode.fromRaw(profile.accountMode).name,
                    "phonePeUpiId" to profile.phonePeUpiId.trim().take(100),
                    "lastActive" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.update(updateMap).await()
            } else {
                val nowMs = System.currentTimeMillis()
                val trialStart = profile.trialStartMillis.takeIf { it > 0L } ?: nowMs
                val trialEnd = profile.trialEndMillis.takeIf { it > 0L }
                    ?: (trialStart + 3L * SubscriptionCalculator.MILLIS_PER_DAY)
                val createMap = mapOf(
                    "userId" to uid,
                    "uid" to uid,
                    "displayName" to (auth.currentUser?.displayName?.trim().orEmpty()).take(150),
                    "companyName" to company,
                    "firmName" to firmMirror,
                    "address" to profile.address.trim().take(400),
                    "city" to profile.city.trim().take(100),
                    "state" to state,
                    "email" to profile.email.trim().ifBlank { auth.currentUser?.email.orEmpty() }.take(150),
                    "gstin" to profile.gstin.trim().uppercase(Locale.US).take(20),
                    "mobile" to mobileClean,
                    "mobileNumber" to mobileMirror,
                    "bankName" to profile.bankName.trim().take(150),
                    "accountNo" to profile.accountNo.trim().take(50),
                    "ifscCode" to profile.ifscCode.trim().uppercase(Locale.US).take(20),
                    "panNo" to profile.panNo.trim().uppercase(Locale.US).take(20),
                    "declaration" to profile.declaration.trim().ifBlank { BusinessProfile.DEFAULT_DECLARATION }.take(500),
                    "jurisdiction" to profile.jurisdiction.trim().take(120),
                    "signatoryName" to profile.signatoryName.trim().ifBlank { "Authorised Signatory" }.take(100),
                    "invoicePrefix" to profile.invoicePrefix.trim().take(20),
                    "nextInvoiceNumber" to nextNo,
                    // Cost Optimization: Keep base64 logo/signature strictly on-device, never store base64 blobs in Firestore
                    "logoBase64" to "",
                    "signatureBase64" to "",
                    "invoiceTemplate" to InvoiceTemplate.fromRaw(profile.invoiceTemplate).name,
                    "accountMode" to AccountMode.fromRaw(profile.accountMode).name,
                    "subscriptionStatus" to SubscriptionStatus.TRIAL.name,
                    "trialStartMillis" to trialStart,
                    "trialEndMillis" to trialEnd,
                    "subscriptionExpiresMillis" to 0L,
                    "autoPayEnabled" to false,
                    "phonePeUpiId" to profile.phonePeUpiId.trim().take(100),
                    "mandateReferenceId" to "",
                    "paymentMode" to SubscriptionPaymentMode.PHONEPE_AUTOPAY.name,
                    "memberEmails" to emptyList<String>(),
                    "currentPlan" to sanitizePlanId(profile.currentPlan),
                    "planStatus" to sanitizePlanStatus(profile.planStatus),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                    "lastActive" to FieldValue.serverTimestamp(),
                )
                docRef.set(createMap).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private fun sanitizePlanId(raw: String): String {
        val clean = raw.trim().lowercase(Locale.US)
        val valid = setOf(
            "free",
            "user_1_monthly", "user_2_monthly", "user_3_monthly", "user_4_monthly", "user_5_monthly",
            "user_1_yearly", "user_2_yearly", "user_3_yearly", "user_4_yearly", "user_5_yearly",
        )
        return if (clean in valid) clean else "free"
    }

    private fun sanitizePlanStatus(raw: String): String {
        val clean = raw.trim().lowercase(Locale.US)
        return if (clean in setOf("active", "expired", "free")) clean else "free"
    }

    override suspend fun syncUserSessionProfile(
        userId: String,
        email: String,
        displayName: String,
        currentPlan: String,
        planStatus: String,
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireOwnUserId(userId)
            val safeEmail = email.trim().take(150)
            val safeDisplay = displayName.trim().take(150)
            val safePlan = sanitizePlanId(currentPlan)
            val safeStatus = sanitizePlanStatus(planStatus)
            val docRef = userDoc(uid)
            val snap = docRef.get().await()
            if (snap.exists()) {
                val updates = mutableMapOf<String, Any>(
                    "uid" to uid,
                    "displayName" to safeDisplay,
                    "currentPlan" to safePlan,
                    "planStatus" to safeStatus,
                    "lastActive" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                val existingEmail = snap.getString("email").orEmpty()
                if (existingEmail.isBlank() && safeEmail.isNotBlank()) {
                    updates["email"] = safeEmail
                }
                val existingFirm = snap.getString("firmName").orEmpty()
                val existingCompany = snap.getString("companyName").orEmpty()
                if (existingFirm.isBlank() && existingCompany.isNotBlank() && !existingCompany.equals("My Business", ignoreCase = true)) {
                    updates["firmName"] = existingCompany.take(150)
                }
                val existingMobileNum = snap.getString("mobileNumber").orEmpty()
                val existingMobile = snap.getString("mobile").orEmpty()
                if (existingMobileNum.isBlank() && existingMobile.isNotBlank()) {
                    updates["mobileNumber"] = existingMobile.take(30)
                }
                docRef.update(updates).await()
            } else {
                val nowMs = System.currentTimeMillis()
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "uid" to uid,
                        "email" to safeEmail,
                        "displayName" to safeDisplay,
                        "companyName" to "My Business",
                        "firmName" to "",
                        "mobile" to "",
                        "mobileNumber" to "",
                        "state" to "Rajasthan",
                        "nextInvoiceNumber" to 1001L,
                        "accountMode" to AccountMode.SINGLE_USER.name,
                        "subscriptionStatus" to SubscriptionStatus.TRIAL.name,
                        "trialStartMillis" to nowMs,
                        "trialEndMillis" to (nowMs + 3L * SubscriptionCalculator.MILLIS_PER_DAY),
                        "subscriptionExpiresMillis" to 0L,
                        "autoPayEnabled" to false,
                        "paymentMode" to SubscriptionPaymentMode.PHONEPE_AUTOPAY.name,
                        "memberEmails" to emptyList<String>(),
                        "currentPlan" to safePlan,
                        "planStatus" to safeStatus,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                        "lastActive" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun completeQuickBusinessProfile(
        userId: String,
        firmName: String,
        mobileNumber: String,
        email: String,
        displayName: String,
    ): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireOwnUserId(userId)
            val cleanFirm = firmName.trim().take(150)
            require(cleanFirm.isNotBlank()) { "Please enter your Firm / Company Name." }
            val tenDigits = IndianMobileHelper.extractTenDigits(mobileNumber)
            require(tenDigits.length == 10) { "Please enter a valid 10-digit Indian mobile number." }
            val formattedMobile = "+91 $tenDigits"
            val docRef = userDoc(uid)
            val snap = docRef.get().await()
            if (snap.exists()) {
                val updates = mutableMapOf<String, Any>(
                    "uid" to uid,
                    "firmName" to cleanFirm,
                    "companyName" to cleanFirm,
                    "mobileNumber" to formattedMobile,
                    "mobile" to tenDigits,
                    "lastActive" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                if (displayName.isNotBlank()) updates["displayName"] = displayName.trim().take(150)
                if (snap.getString("email").isNullOrBlank() && email.isNotBlank()) {
                    updates["email"] = email.trim().take(150)
                }
                docRef.update(updates).await()
            } else {
                val nowMs = System.currentTimeMillis()
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "uid" to uid,
                        "email" to email.trim().take(150),
                        "displayName" to displayName.trim().take(150),
                        "companyName" to cleanFirm,
                        "firmName" to cleanFirm,
                        "mobile" to tenDigits,
                        "mobileNumber" to formattedMobile,
                        "state" to "Rajasthan",
                        "nextInvoiceNumber" to 1001L,
                        "accountMode" to AccountMode.SINGLE_USER.name,
                        "subscriptionStatus" to SubscriptionStatus.TRIAL.name,
                        "trialStartMillis" to nowMs,
                        "trialEndMillis" to (nowMs + 3L * SubscriptionCalculator.MILLIS_PER_DAY),
                        "subscriptionExpiresMillis" to 0L,
                        "autoPayEnabled" to false,
                        "paymentMode" to SubscriptionPaymentMode.PHONEPE_AUTOPAY.name,
                        "memberEmails" to emptyList<String>(),
                        "currentPlan" to "free",
                        "planStatus" to "free",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                        "lastActive" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun saveAppSubscriptionSettings(settings: AppSubscriptionSettings): Result<Unit> {
        val path = "app_config/subscription_settings"
        return try {
            requireAuthenticatedUid()
            require(SubscriptionCalculator.isAppAdminEmail(auth.currentUser?.email)) {
                "Only the verified App Admin can update global subscription settings."
            }
            val cleanMode = if (settings.activeOfferMode == OFFER_MODE_OFFER) OFFER_MODE_OFFER else OFFER_MODE_STANDARD
            val sanitizedMap = AppSubscriptionSettings.defaultPlanOfferModes(cleanMode).mapValues { (planId, fallback) ->
                val raw = settings.planOfferModes[planId]
                if (raw == OFFER_MODE_OFFER || raw == OFFER_MODE_STANDARD) raw else fallback
            }
            val payload = mapOf(
                "offerBannerEnabled" to settings.offerBannerEnabled,
                "offerTitle" to settings.offerTitle.trim().take(150),
                "discountBadgeText" to settings.discountBadgeText.trim().take(100),
                "offerExpiryDate" to settings.offerExpiryDate.trim().take(40),
                "activeOfferMode" to cleanMode,
                "activeOfferId" to settings.activeOfferId.trim().ifBlank { "offer" }.take(60),
                "planOfferModes" to sanitizedMap,
                "tier1Enabled" to settings.tier1Enabled,
                "tier2Enabled" to settings.tier2Enabled,
                "tier3Enabled" to settings.tier3Enabled,
                "tier4Enabled" to settings.tier4Enabled,
                "tier5Enabled" to settings.tier5Enabled,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            appSubscriptionSettingsDoc().set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun ensureTrialInitialized(userId: String, freeTrialDays: Int): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireOwnUserId(userId)
            val docRef = userDoc(uid)
            val snap = docRef.get().await()
            val days = freeTrialDays.coerceIn(1, 30)
            val nowMs = System.currentTimeMillis()
            val trialEnd = nowMs + days * SubscriptionCalculator.MILLIS_PER_DAY
            if (!snap.exists()) {
                val createMap = mapOf(
                    "userId" to uid,
                    "companyName" to "My Business",
                    "state" to "Rajasthan",
                    "nextInvoiceNumber" to 1001L,
                    "accountMode" to AccountMode.SINGLE_USER.name,
                    "subscriptionStatus" to SubscriptionStatus.TRIAL.name,
                    "trialStartMillis" to nowMs,
                    "trialEndMillis" to trialEnd,
                    "subscriptionExpiresMillis" to 0L,
                    "autoPayEnabled" to false,
                    "paymentMode" to SubscriptionPaymentMode.PHONEPE_AUTOPAY.name,
                    "memberEmails" to emptyList<String>(),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                docRef.set(createMap).await()
            } else {
                val existingStart = snap.getLong("trialStartMillis") ?: 0L
                val existingEnd = snap.getLong("trialEndMillis") ?: 0L
                if (existingStart == 0L || existingEnd == 0L) {
                    val patch = mutableMapOf<String, Any>(
                        "paymentMode" to SubscriptionPaymentMode.PHONEPE_AUTOPAY.name,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    )
                    if (existingStart == 0L) patch["trialStartMillis"] = nowMs
                    if (existingEnd == 0L) patch["trialEndMillis"] = trialEnd
                    if (snap.getString("subscriptionStatus").isNullOrBlank()) {
                        patch["subscriptionStatus"] = SubscriptionStatus.TRIAL.name
                    }
                    docRef.update(patch).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun updateAccountMode(userId: String, accountMode: AccountMode): Result<Unit> {
        val path = "users/$userId"
        return try {
            val uid = requireOwnUserId(userId)
            val docRef = userDoc(uid)
            val snap = docRef.get().await()
            if (snap.exists()) {
                docRef.update(
                    mapOf(
                        "accountMode" to accountMode.name,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            } else {
                ensureTrialInitialized(uid, 3).getOrThrow()
                docRef.update(
                    mapOf(
                        "accountMode" to accountMode.name,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun saveSubscriptionConfig(config: SubscriptionPlanConfig): Result<Unit> {
        val path = "app_settings/subscription_config"
        return try {
            requireAuthenticatedUid()
            val mandateUrl = config.phonePeMandateUrl.trim().take(400)
            require(SubscriptionCalculator.isValidHttpsUrl(mandateUrl)) {
                "PhonePe AutoPay Mandate URL must start with https://"
            }
            val payload = mapOf(
                "singleUserMonthlyFee" to IndianGstCalculator.round2(config.singleUserMonthlyFee.coerceIn(0.0, 100000.0)),
                "multiUserMonthlyFee" to IndianGstCalculator.round2(config.multiUserMonthlyFee.coerceIn(0.0, 500000.0)),
                "extraUserMonthlyFee" to IndianGstCalculator.round2(config.extraUserMonthlyFee.coerceIn(0.0, 100000.0)),
                "multiUserIncludedSeats" to config.multiUserIncludedSeats.coerceIn(2, 100),
                "freeTrialDays" to config.freeTrialDays.coerceIn(0, 30),
                "billingCycleDays" to config.billingCycleDays.coerceIn(7, 365),
                "paymentModeLabel" to config.paymentModeLabel.trim().ifBlank { "PhonePe AutoPay (Monthly)" }.take(100),
                "phonePePayeeUpiId" to config.phonePePayeeUpiId.trim().take(100),
                "phonePePayeeName" to config.phonePePayeeName.trim().ifBlank { "KhataBill" }.take(100),
                "phonePeMandateUrl" to mandateUrl,
                "supportMobile" to config.supportMobile.trim().take(30),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            subscriptionConfigDoc().set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun saveTeamMember(
        ownerUid: String,
        ownerCompanyName: String,
        ownerEmail: String,
        member: TeamMember,
    ): Result<Unit> {
        var path = "users/$ownerUid/team_members"
        return try {
            val uid = requireOwnUserId(ownerUid)
            val cleanName = member.name.trim().take(120)
            val cleanEmail = member.email.trim().lowercase(Locale.US).take(150)
            require(cleanName.isNotEmpty()) { "Team member name is required." }
            require(SubscriptionCalculator.isValidEmail(cleanEmail)) { "Enter a valid Google email address." }
            val role = TeamRole.fromRaw(member.role).name

            // Ensure owner's profile exists before attaching memberEmails
            ensureTrialInitialized(uid, 3).getOrThrow()

            // Reuse existing team_members doc if this Gmail was already added (prevents duplicate seats on retry)
            val existingMembersSnap = teamMembersCol(uid).get().await()
            val matchedByEmailId = if (member.id.isBlank()) {
                existingMembersSnap.documents.firstOrNull { doc ->
                    doc.getString("email")?.trim()?.equals(cleanEmail, ignoreCase = true) == true
                }?.id.orEmpty()
            } else {
                member.id
            }

            val isUpdateExisting = matchedByEmailId.isNotBlank()
            val docRef = if (!isUpdateExisting) teamMembersCol(uid).document() else teamMembersCol(uid).document(matchedByEmailId)
            path = docRef.path
            if (!isUpdateExisting) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "name" to cleanName,
                        "email" to cleanEmail,
                        "mobile" to member.mobile.trim().take(30),
                        "role" to role,
                        "active" to member.active,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "name" to cleanName,
                        "email" to cleanEmail,
                        "mobile" to member.mobile.trim().take(30),
                        "role" to role,
                        "active" to member.active,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }

            // Rebuild active memberEmails array on users/{uid} (capped at 20)
            val allMembersSnap = teamMembersCol(uid).get().await()
            val activeEmails = allMembersSnap.documents
                .mapNotNull { it.toObject(TeamMember::class.java) }
                .filter { it.active && it.email.isNotBlank() }
                .map { it.email.trim().lowercase(Locale.US) }
                .distinct()
                .take(20)

            path = userDoc(uid).path
            userDoc(uid).update(
                mapOf(
                    "memberEmails" to activeEmails,
                    "accountMode" to AccountMode.MULTI_USER.name,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()

            // Create/update discovery link in workspace_links/{linkId}
            val linkId = workspaceLinkId(uid, cleanEmail)
            val linkRef = workspaceLinksCol().document(linkId)
            path = linkRef.path
            val existingLink = linkRef.get().await()
            val firmName = ownerCompanyName.trim().ifBlank { "Shared Workspace" }.take(150)
            if (existingLink.exists()) {
                linkRef.update(
                    mapOf(
                        "ownerCompanyName" to firmName,
                        "ownerEmail" to ownerEmail.trim().lowercase(Locale.US).take(150),
                        "memberName" to cleanName,
                        "role" to role,
                        "active" to member.active,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            } else {
                linkRef.set(
                    mapOf(
                        "ownerUid" to uid,
                        "ownerCompanyName" to firmName,
                        "ownerEmail" to ownerEmail.trim().lowercase(Locale.US).take(150),
                        "memberEmail" to cleanEmail,
                        "memberName" to cleanName,
                        "role" to role,
                        "active" to member.active,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun ensureTeamWorkspaceLinksSynced(
        ownerUid: String,
        ownerCompanyName: String,
        ownerEmail: String,
        members: List<TeamMember>,
        existingMemberEmails: List<String>,
    ): Result<Unit> {
        var path = "users/$ownerUid"
        return try {
            val uid = requireOwnUserId(ownerUid)
            val activeMembers = members.filter { it.active && it.email.isNotBlank() }
            if (activeMembers.isEmpty()) return Result.success(Unit)

            val expectedEmails = activeMembers
                .map { it.email.trim().lowercase(Locale.US) }
                .distinct()
                .take(20)
            val existingSet = existingMemberEmails
                .map { it.trim().lowercase(Locale.US) }
                .filter { it.isNotBlank() }
                .toSet()

            if (expectedEmails.toSet() != existingSet) {
                path = userDoc(uid).path
                userDoc(uid).update(
                    mapOf(
                        "memberEmails" to expectedEmails,
                        "accountMode" to AccountMode.MULTI_USER.name,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }

            val firmName = ownerCompanyName.trim().ifBlank { "Shared Workspace" }.take(150)
            val cleanOwnerEmail = ownerEmail.ifBlank { auth.currentUser?.email.orEmpty() }
                .trim()
                .lowercase(Locale.US)
                .take(150)

            for (member in activeMembers.take(20)) {
                val cleanEmail = member.email.trim().lowercase(Locale.US).take(150)
                if (cleanEmail.isBlank()) continue
                val cleanName = member.name.trim().ifBlank { cleanEmail.substringBefore("@") }.take(120)
                val role = TeamRole.fromRaw(member.role).name
                val linkRef = workspaceLinksCol().document(workspaceLinkId(uid, cleanEmail))
                path = linkRef.path
                val existingLink = linkRef.get().await()
                if (!existingLink.exists()) {
                    linkRef.set(
                        mapOf(
                            "ownerUid" to uid,
                            "ownerCompanyName" to firmName,
                            "ownerEmail" to cleanOwnerEmail,
                            "memberEmail" to cleanEmail,
                            "memberName" to cleanName,
                            "role" to role,
                            "active" to true,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                } else if (existingLink.getBoolean("active") != true ||
                    existingLink.getString("ownerCompanyName").orEmpty() != firmName
                ) {
                    linkRef.update(
                        mapOf(
                            "ownerCompanyName" to firmName,
                            "ownerEmail" to cleanOwnerEmail,
                            "memberName" to cleanName,
                            "role" to role,
                            "active" to true,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun deleteTeamMember(ownerUid: String, member: TeamMember): Result<Unit> {
        val path = "users/$ownerUid/team_members/${member.id}"
        return try {
            val uid = requireOwnUserId(ownerUid)
            if (member.id.isNotBlank()) {
                teamMembersCol(uid).document(member.id).delete().await()
            }
            val cleanEmail = member.email.trim().lowercase(Locale.US)
            if (cleanEmail.isNotBlank()) {
                runCatching { workspaceLinksCol().document(workspaceLinkId(uid, cleanEmail)).delete().await() }
            }
            val remainingEmails = teamMembersCol(uid).get().await().documents
                .mapNotNull { it.toObject(TeamMember::class.java) }
                .filter { it.active && it.email.isNotBlank() }
                .map { it.email.trim().lowercase(Locale.US) }
                .distinct()
                .take(20)
            userDoc(uid).update(
                mapOf(
                    "memberEmails" to remainingEmails,
                    "accountMode" to if (remainingEmails.isEmpty()) AccountMode.SINGLE_USER.name else AccountMode.MULTI_USER.name,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    override suspend fun submitSubscriptionMandateRequest(request: SubscriptionMandateRequest): Result<Unit> {
        var path = "subscription_requests"
        return try {
            val uid = requireOwnUserId(request.userId)
            val mandateRef = request.mandateReferenceId.trim().take(100)
            require(mandateRef.length >= 4) { "Please enter your PhonePe Transaction / Mandate Reference ID (min 4 chars)." }

            ensureTrialInitialized(uid, 3).getOrThrow()

            val docRef = subscriptionRequestsCol().document()
            path = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "userEmail" to request.userEmail.trim().take(150),
                    "companyName" to request.companyName.trim().ifBlank { "My Business" }.take(150),
                    "accountMode" to AccountMode.fromRaw(request.accountMode).name,
                    "teamUserCount" to request.teamUserCount.coerceIn(1, 100),
                    "monthlyAmount" to IndianGstCalculator.round2(request.monthlyAmount.coerceIn(0.0, 500000.0)),
                    "paymentMode" to SubscriptionPaymentMode.PHONEPE_AUTOPAY.name,
                    "phonePeUpiId" to request.phonePeUpiId.trim().take(100),
                    "mandateReferenceId" to mandateRef,
                    "status" to "PENDING",
                    "billingCycleDays" to request.billingCycleDays.coerceIn(7, 365),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()

            userDoc(uid).update(
                mapOf(
                    "accountMode" to AccountMode.fromRaw(request.accountMode).name,
                    "subscriptionStatus" to SubscriptionStatus.PENDING_MANDATE.name,
                    "phonePeUpiId" to request.phonePeUpiId.trim().take(100),
                    "mandateReferenceId" to mandateRef,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun reviewSubscriptionMandateRequest(
        request: SubscriptionMandateRequest,
        approve: Boolean,
    ): Result<Unit> {
        val path = "subscription_requests/${request.id}"
        return try {
            requireAuthenticatedUid()
            require(request.id.isNotBlank()) { "Invalid mandate request ID." }
            val newStatus = if (approve) "APPROVED" else "REJECTED"
            subscriptionRequestsCol().document(request.id).update(
                mapOf(
                    "status" to newStatus,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()

            if (approve && request.userId.isNotBlank()) {
                val cycleDays = request.billingCycleDays.coerceIn(7, 365)
                val expiresMs = System.currentTimeMillis() + cycleDays * SubscriptionCalculator.MILLIS_PER_DAY
                userDoc(request.userId).update(
                    mapOf(
                        "subscriptionStatus" to SubscriptionStatus.ACTIVE.name,
                        "subscriptionExpiresMillis" to expiresMs,
                        "autoPayEnabled" to true,
                        "mandateReferenceId" to request.mandateReferenceId.trim().take(100),
                        "accountMode" to AccountMode.fromRaw(request.accountMode).name,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private fun workspaceLinkId(ownerUid: String, memberEmail: String): String {
        val safeEmailHash = memberEmail.trim().lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]"), "_")
            .take(56)
        return "${ownerUid.take(50)}_$safeEmailHash".take(120)
    }

    // --- PARTIES CRUD ---

    override suspend fun saveParty(userId: String, party: Party): Result<Unit> {
        var path = "users/$userId/parties"
        return try {
            val uid = requireUserId(userId)
            val name = party.name.trim().take(150)
            require(name.isNotEmpty()) { "Party name is required." }
            val partyType = PartyType.fromRaw(party.partyType).name

            if (party.id.isBlank()) {
                val docRef = partiesCol(uid).document()
                path = docRef.path
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "name" to name,
                        "partyType" to partyType,
                        "address" to party.address.trim().take(400),
                        "cityPin" to party.cityPin.trim().take(150),
                        "state" to party.state.trim().take(100),
                        "gstin" to party.gstin.trim().uppercase(Locale.US).take(20),
                        "mobile" to party.mobile.trim().take(30),
                        "email" to party.email.trim().take(150),
                        "consigneeName" to party.consigneeName.trim().take(150),
                        "consigneeAddress" to party.consigneeAddress.trim().take(300),
                        "consigneeState" to party.consigneeState.trim().take(100),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            } else {
                val docRef = partiesCol(uid).document(party.id)
                path = docRef.path
                docRef.update(
                    mapOf(
                        "name" to name,
                        "partyType" to partyType,
                        "address" to party.address.trim().take(400),
                        "cityPin" to party.cityPin.trim().take(150),
                        "state" to party.state.trim().take(100),
                        "gstin" to party.gstin.trim().uppercase(Locale.US).take(20),
                        "mobile" to party.mobile.trim().take(30),
                        "email" to party.email.trim().take(150),
                        "consigneeName" to party.consigneeName.trim().take(150),
                        "consigneeAddress" to party.consigneeAddress.trim().take(300),
                        "consigneeState" to party.consigneeState.trim().take(100),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun savePartiesBatch(userId: String, parties: List<Party>): Result<Int> {
        val path = "users/$userId/parties"
        return try {
            val uid = requireUserId(userId)
            val validParties = parties.filter { it.name.trim().isNotEmpty() }
            if (validParties.isEmpty()) return Result.success(0)

            var written = 0
            validParties.chunked(200).forEach { chunk ->
                val batch = db.batch()
                for (party in chunk) {
                    val name = party.name.trim().take(150)
                    val partyType = PartyType.fromRaw(party.partyType).name
                    if (party.id.isBlank()) {
                        val docRef = partiesCol(uid).document()
                        batch.set(
                            docRef,
                            mapOf(
                                "userId" to uid,
                                "name" to name,
                                "partyType" to partyType,
                                "address" to party.address.trim().take(400),
                                "cityPin" to party.cityPin.trim().take(150),
                                "state" to party.state.trim().take(100),
                                "gstin" to party.gstin.trim().uppercase(Locale.US).take(20),
                                "mobile" to party.mobile.trim().take(30),
                                "email" to party.email.trim().take(150),
                                "consigneeName" to party.consigneeName.trim().take(150),
                                "consigneeAddress" to party.consigneeAddress.trim().take(300),
                                "consigneeState" to party.consigneeState.trim().take(100),
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp(),
                            ),
                        )
                    } else {
                        val docRef = partiesCol(uid).document(party.id)
                        batch.update(
                            docRef,
                            mapOf(
                                "name" to name,
                                "partyType" to partyType,
                                "address" to party.address.trim().take(400),
                                "cityPin" to party.cityPin.trim().take(150),
                                "state" to party.state.trim().take(100),
                                "gstin" to party.gstin.trim().uppercase(Locale.US).take(20),
                                "mobile" to party.mobile.trim().take(30),
                                "email" to party.email.trim().take(150),
                                "consigneeName" to party.consigneeName.trim().take(150),
                                "consigneeAddress" to party.consigneeAddress.trim().take(300),
                                "consigneeState" to party.consigneeState.trim().take(100),
                                "updatedAt" to FieldValue.serverTimestamp(),
                            ),
                        )
                    }
                    written++
                }
                batch.commit().await()
            }
            Result.success(written)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun deleteParty(userId: String, partyId: String): Result<Unit> {
        val path = "users/$userId/parties/$partyId"
        return try {
            val uid = requireUserId(userId)
            require(partyId.isNotBlank())
            partiesCol(uid).document(partyId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- SAVED SHIPPING ADDRESSES & VEHICLES (GADI) ---

    override suspend fun saveShippingAddress(userId: String, shipping: SavedShippingAddress): Result<Unit> {
        var path = "users/$userId/shipping_addresses"
        return try {
            val uid = requireUserId(userId)
            val cleanName = shipping.name.trim().take(150)
            val cleanAddress = shipping.address.trim().take(300)
            val cleanState = shipping.state.trim().take(100)
            require(cleanName.isNotEmpty() || cleanAddress.isNotEmpty()) {
                "Shipping name or address is required."
            }

            if (shipping.id.isBlank()) {
                val docRef = shippingAddressesCol(uid).document()
                path = docRef.path
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "name" to cleanName,
                        "address" to cleanAddress,
                        "state" to cleanState,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            } else {
                val docRef = shippingAddressesCol(uid).document(shipping.id)
                path = docRef.path
                val existingSnap = docRef.get().await()
                if (existingSnap.exists()) {
                    docRef.update(
                        mapOf(
                            "name" to cleanName,
                            "address" to cleanAddress,
                            "state" to cleanState,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                } else {
                    docRef.set(
                        mapOf(
                            "userId" to uid,
                            "name" to cleanName,
                            "address" to cleanAddress,
                            "state" to cleanState,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun deleteShippingAddress(userId: String, addressId: String): Result<Unit> {
        val path = "users/$userId/shipping_addresses/$addressId"
        return try {
            val uid = requireUserId(userId)
            require(addressId.isNotBlank())
            shippingAddressesCol(uid).document(addressId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    override suspend fun saveVehicle(userId: String, vehicle: SavedVehicle): Result<Unit> {
        var path = "users/$userId/vehicles"
        return try {
            val uid = requireUserId(userId)
            val cleanNo = vehicle.vehicleNumber.trim().uppercase(Locale.US).replace(" ", "").take(40)
            val cleanNote = vehicle.driverOrNote.trim().take(100)
            require(cleanNo.isNotEmpty()) { "Vehicle number is required." }

            if (vehicle.id.isBlank()) {
                val existingQuery = vehiclesCol(uid).whereEqualTo("vehicleNumber", cleanNo).get().await()
                val existingDoc = existingQuery.documents.firstOrNull()
                if (existingDoc != null) {
                    path = existingDoc.reference.path
                    val resolvedNote = cleanNote.ifBlank { existingDoc.getString("driverOrNote").orEmpty() }
                    existingDoc.reference.update(
                        mapOf(
                            "vehicleNumber" to cleanNo,
                            "driverOrNote" to resolvedNote,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                } else {
                    val docRef = vehiclesCol(uid).document()
                    path = docRef.path
                    docRef.set(
                        mapOf(
                            "userId" to uid,
                            "vehicleNumber" to cleanNo,
                            "driverOrNote" to cleanNote,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                }
            } else {
                val docRef = vehiclesCol(uid).document(vehicle.id)
                path = docRef.path
                val existingSnap = docRef.get().await()
                if (existingSnap.exists()) {
                    docRef.update(
                        mapOf(
                            "vehicleNumber" to cleanNo,
                            "driverOrNote" to cleanNote,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                } else {
                    docRef.set(
                        mapOf(
                            "userId" to uid,
                            "vehicleNumber" to cleanNo,
                            "driverOrNote" to cleanNote,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun deleteVehicle(userId: String, vehicleId: String): Result<Unit> {
        val path = "users/$userId/vehicles/$vehicleId"
        return try {
            val uid = requireUserId(userId)
            require(vehicleId.isNotBlank())
            vehiclesCol(uid).document(vehicleId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- INVENTORY CRUD & MANUAL STOCK ADJUSTMENT ---

    override suspend fun saveInventoryItem(userId: String, item: InventoryItem): Result<String> {
        var path = "users/$userId/inventory"
        return try {
            val uid = requireUserId(userId)
            val name = item.name.trim().take(150)
            require(name.isNotEmpty()) { "Item name is required." }
            val unit = item.unit.trim().uppercase(Locale.US).ifBlank { "PCS" }.take(20)
            val stock = IndianGstCalculator.round3(item.currentStock.coerceIn(-999999999.0, 999999999.0))
            val minAlert = IndianGstCalculator.round3(item.minStockAlert.coerceIn(0.0, 999999999.0))
            val saleRate = IndianGstCalculator.round2(item.saleRate.coerceIn(0.0, 999999999.0))
            val purchaseRate = IndianGstCalculator.round2(item.purchaseRate.coerceIn(0.0, 999999999.0))
            val gstRate = IndianGstCalculator.round2(item.gstRate.coerceIn(0.0, 100.0))

            if (item.id.isBlank()) {
                val docRef = inventoryCol(uid).document()
                path = docRef.path
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "name" to name,
                        "hsnSac" to item.hsnSac.trim().take(20),
                        "unit" to unit,
                        "currentStock" to stock,
                        "minStockAlert" to minAlert,
                        "saleRate" to saleRate,
                        "purchaseRate" to purchaseRate,
                        "gstRate" to gstRate,
                        "category" to item.category.trim().take(80),
                        "description" to item.description.trim().take(300),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
                if (stock != 0.0) {
                    recordStockMovement(
                        uid = uid,
                        itemId = docRef.id,
                        itemName = name,
                        hsnSac = item.hsnSac,
                        unit = unit,
                        movementType = StockMovementType.ADJUST_IN,
                        quantityDelta = stock,
                        balanceAfter = stock,
                        note = "Opening stock balance",
                    )
                }
                Result.success(docRef.id)
            } else {
                val docRef = inventoryCol(uid).document(item.id)
                path = docRef.path
                docRef.update(
                    mapOf(
                        "name" to name,
                        "hsnSac" to item.hsnSac.trim().take(20),
                        "unit" to unit,
                        "currentStock" to stock,
                        "minStockAlert" to minAlert,
                        "saleRate" to saleRate,
                        "purchaseRate" to purchaseRate,
                        "gstRate" to gstRate,
                        "category" to item.category.trim().take(80),
                        "description" to item.description.trim().take(300),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
                Result.success(item.id)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun saveInventoryItemsBatch(
        userId: String,
        items: List<InventoryItem>,
    ): Result<Int> {
        val path = "users/$userId/inventory"
        return try {
            val uid = requireUserId(userId)
            val validItems = items.filter { it.name.trim().isNotEmpty() }
            if (validItems.isEmpty()) return Result.success(0)

            var written = 0
            validItems.chunked(200).forEach { chunk ->
                val batch = db.batch()
                for (item in chunk) {
                    val name = item.name.trim().take(150)
                    val unit = item.unit.trim().uppercase(Locale.US).ifBlank { "PCS" }.take(20)
                    val stock = IndianGstCalculator.round3(item.currentStock.coerceIn(-999999999.0, 999999999.0))
                    val minAlert = IndianGstCalculator.round3(item.minStockAlert.coerceIn(0.0, 999999999.0))
                    val saleRate = IndianGstCalculator.round2(item.saleRate.coerceIn(0.0, 999999999.0))
                    val purchaseRate = IndianGstCalculator.round2(item.purchaseRate.coerceIn(0.0, 999999999.0))
                    val gstRate = IndianGstCalculator.round2(item.gstRate.coerceIn(0.0, 100.0))

                    if (item.id.isBlank()) {
                        val docRef = inventoryCol(uid).document()
                        batch.set(
                            docRef,
                            mapOf(
                                "userId" to uid,
                                "name" to name,
                                "hsnSac" to item.hsnSac.trim().take(20),
                                "unit" to unit,
                                "currentStock" to stock,
                                "minStockAlert" to minAlert,
                                "saleRate" to saleRate,
                                "purchaseRate" to purchaseRate,
                                "gstRate" to gstRate,
                                "category" to item.category.trim().take(80),
                                "description" to item.description.trim().take(300),
                                "createdAt" to FieldValue.serverTimestamp(),
                                "updatedAt" to FieldValue.serverTimestamp(),
                            ),
                        )
                    } else {
                        val docRef = inventoryCol(uid).document(item.id)
                        // Metadata enrichment only: omit currentStock/minStockAlert so live stock is never overwritten
                        batch.update(
                            docRef,
                            mapOf(
                                "name" to name,
                                "hsnSac" to item.hsnSac.trim().take(20),
                                "unit" to unit,
                                "saleRate" to saleRate,
                                "purchaseRate" to purchaseRate,
                                "gstRate" to gstRate,
                                "updatedAt" to FieldValue.serverTimestamp(),
                            ),
                        )
                    }
                    written++
                }
                batch.commit().await()
            }
            Result.success(written)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun adjustStockManually(
        userId: String,
        item: InventoryItem,
        deltaQty: Double,
        note: String,
    ): Result<Unit> {
        val path = "users/$userId/inventory/${item.id}"
        return try {
            val uid = requireUserId(userId)
            require(item.id.isNotBlank())
            val newBalance = IndianGstCalculator.round3(item.currentStock + deltaQty)
            inventoryCol(uid).document(item.id).update(
                mapOf(
                    "currentStock" to newBalance,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            val moveType = if (deltaQty >= 0) StockMovementType.ADJUST_IN else StockMovementType.ADJUST_OUT
            recordStockMovement(
                uid = uid,
                itemId = item.id,
                itemName = item.name,
                hsnSac = item.hsnSac,
                unit = item.unit,
                movementType = moveType,
                quantityDelta = IndianGstCalculator.round3(deltaQty),
                balanceAfter = newBalance,
                note = note.trim().ifBlank { if (deltaQty >= 0) "Manual stock added" else "Manual stock reduced" },
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    override suspend fun deleteInventoryItem(userId: String, itemId: String): Result<Unit> {
        val path = "users/$userId/inventory/$itemId"
        return try {
            val uid = requireUserId(userId)
            require(itemId.isNotBlank())
            val relatedMovementRefs = runCatching {
                movementsCol(uid).whereEqualTo("itemId", itemId).get().await().documents.map { it.reference }
            }.getOrDefault(emptyList())

            val allDeletes = buildList {
                add(inventoryCol(uid).document(itemId))
                addAll(relatedMovementRefs)
            }
            allDeletes.chunked(450).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { ref -> batch.delete(ref) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    override suspend fun quickStockIn(
        userId: String,
        item: InventoryItem,
        addQty: Double,
        purchaseCost: Double?,
        supplierOrNote: String,
    ): Result<Unit> {
        val path = "users/$userId/inventory/${item.id}"
        return try {
            val uid = requireUserId(userId)
            require(item.id.isNotBlank())
            require(addQty > 0.0) { "Stock-in quantity must be greater than zero." }
            val safeQty = IndianGstCalculator.round3(addQty.coerceIn(0.001, 999999999.0))
            val newBalance = IndianGstCalculator.round3(item.currentStock + safeQty)
            val updates = mutableMapOf<String, Any>(
                "currentStock" to newBalance,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            if (purchaseCost != null && purchaseCost >= 0.0 && purchaseCost.isFinite()) {
                updates["purchaseRate"] = IndianGstCalculator.round2(purchaseCost.coerceIn(0.0, 999999999.0))
            }
            inventoryCol(uid).document(item.id).update(updates).await()
            val cleanedNote = buildString {
                val base = supplierOrNote.trim().ifBlank { "Quick Stock In / Purchase Entry" }
                append(base)
                if (purchaseCost != null && purchaseCost > 0.0) {
                    append(" @ ₹")
                    append(IndianGstCalculator.formatIndianCurrency(purchaseCost))
                }
            }.take(300)
            recordStockMovement(
                uid = uid,
                itemId = item.id,
                itemName = item.name,
                hsnSac = item.hsnSac,
                unit = item.unit,
                movementType = StockMovementType.PURCHASE_IN,
                quantityDelta = safeQty,
                balanceAfter = newBalance,
                note = cleanedNote,
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- OPERATING EXPENSES ---

    override suspend fun saveExpense(userId: String, expense: Expense): Result<Unit> {
        var path = "users/$userId/expenses"
        return try {
            val uid = requireUserId(userId)
            val title = expense.title.trim().take(150)
            require(title.isNotBlank()) { "Expense title is required." }
            val amount = IndianGstCalculator.round2(expense.amount.coerceIn(0.0, 999999999.0))
            require(amount > 0.0) { "Expense amount must be greater than zero." }
            val category = ExpenseCategory.fromRaw(expense.category).name
            val paymentMode = ExpensePaymentMode.fromRaw(expense.paymentMode).name
            val date = IndianGstCalculator.formatDisplayDate(
                expense.date.trim().ifBlank { IndianGstCalculator.todayFormatted() },
            ).take(30)
            val gstInput = IndianGstCalculator.round2(expense.gstInput.coerceIn(0.0, 999999999.0))
            val receiptRef = expense.receiptRef.trim().take(200)
            val notes = expense.notes.trim().take(300)

            val docRef = if (expense.id.isBlank()) {
                expensesCol(uid).document()
            } else {
                expensesCol(uid).document(expense.id)
            }
            path = docRef.path

            if (expense.id.isBlank()) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "title" to title,
                        "category" to category,
                        "amount" to amount,
                        "paymentMode" to paymentMode,
                        "date" to date,
                        "gstInput" to gstInput,
                        "receiptRef" to receiptRef,
                        "notes" to notes,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "title" to title,
                        "category" to category,
                        "amount" to amount,
                        "paymentMode" to paymentMode,
                        "date" to date,
                        "gstInput" to gstInput,
                        "receiptRef" to receiptRef,
                        "notes" to notes,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun deleteExpense(userId: String, expenseId: String): Result<Unit> {
        val path = "users/$userId/expenses/$expenseId"
        return try {
            val uid = requireUserId(userId)
            require(expenseId.isNotBlank())
            expensesCol(uid).document(expenseId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- CUSTOMER / SUPPLIER KHATA (LEDGER PAYMENTS) ---

    override suspend fun savePartyPayment(
        userId: String,
        payment: PartyLedgerPayment,
    ): Result<Unit> {
        var path = "users/$userId/party_payments"
        return try {
            val uid = requireUserId(userId)
            val partyName = payment.partyName.trim().take(150)
            require(partyName.isNotBlank()) { "Party name is required." }
            val amount = IndianGstCalculator.round2(payment.amount.coerceIn(0.0, 999999999.0))
            require(amount >= 0.01) { "Payment amount must be greater than zero." }
            val direction = LedgerDirection.fromRaw(payment.direction).name
            val paymentMode = payment.paymentMode.trim().ifBlank { "CASH" }.take(40)
            val date = IndianGstCalculator.formatDisplayDate(
                payment.date.trim().ifBlank { IndianGstCalculator.todayFormatted() },
            ).take(30)

            val docRef = if (payment.id.isBlank()) {
                partyPaymentsCol(uid).document()
            } else {
                partyPaymentsCol(uid).document(payment.id)
            }
            path = docRef.path

            if (payment.id.isBlank()) {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "partyId" to payment.partyId.trim().take(128),
                        "partyName" to partyName,
                        "direction" to direction,
                        "amount" to amount,
                        "paymentMode" to paymentMode,
                        "date" to date,
                        "referenceInvoiceId" to payment.referenceInvoiceId.trim().take(128),
                        "referenceInvoiceNo" to payment.referenceInvoiceNo.trim().take(50),
                        "notes" to payment.notes.trim().take(300),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            } else {
                docRef.update(
                    mapOf(
                        "partyId" to payment.partyId.trim().take(128),
                        "partyName" to partyName,
                        "direction" to direction,
                        "amount" to amount,
                        "paymentMode" to paymentMode,
                        "date" to date,
                        "referenceInvoiceId" to payment.referenceInvoiceId.trim().take(128),
                        "referenceInvoiceNo" to payment.referenceInvoiceNo.trim().take(50),
                        "notes" to payment.notes.trim().take(300),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun deletePartyPayment(userId: String, paymentId: String): Result<Unit> {
        val path = "users/$userId/party_payments/$paymentId"
        return try {
            val uid = requireUserId(userId)
            require(paymentId.isNotBlank())
            partyPaymentsCol(uid).document(paymentId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- INVOICES + AUTOMATIC STOCK MANAGEMENT ENGINE ---

    override suspend fun saveInvoiceWithAutoStock(
        userId: String,
        rawInvoice: Invoice,
        existingInventory: List<InventoryItem>,
        updateStock: Boolean,
        autoCreateMissingItems: Boolean,
        incrementProfileCounter: Boolean,
    ): Result<Invoice> {
        var path = "users/$userId/invoices"
        return try {
            val uid = requireUserId(userId)
            val isEdit = rawInvoice.id.isNotBlank()
            val preparedInput = if (isEdit) {
                rawInvoice.copy(
                    invoiceDate = IndianGstCalculator.formatDisplayDate(rawInvoice.invoiceDate),
                )
            } else {
                val profileSnap = runCatching { userDoc(uid).get().await() }.getOrNull()
                val sellerState = profileSnap?.getString("state").orEmpty()
                val sellerGstin = profileSnap?.getString("gstin").orEmpty()
                IndianGstCalculator.normalizeInvoice(
                    invoice = rawInvoice,
                    sellerState = sellerState,
                    sellerGstin = sellerGstin,
                )
            }
            val calculated = IndianGstCalculator.recalculateInvoice(preparedInput, enableRoundOff = true)
            val normalizedInvNo = calculated.invoiceNumber.trim()
            require(normalizedInvNo.isNotBlank()) { "Invoice number is required." }
            require(calculated.buyerName.isNotBlank()) { "Buyer / Party name is required." }

            // Strict server-side duplicate invoice number guard (blocks duplicates even across devices)
            val duplicateQuerySnap = runCatching {
                invoicesCol(uid)
                    .whereEqualTo("invoiceNumber", normalizedInvNo)
                    .get()
                    .await()
            }.getOrNull()
            val hasCloudDuplicate = duplicateQuerySnap?.documents?.any { doc ->
                doc.id != calculated.id &&
                    doc.getString("invoiceNumber")?.trim().equals(normalizedInvNo, ignoreCase = true)
            } == true
            if (hasCloudDuplicate) {
                throw IllegalStateException("Duplicate invoice #$normalizedInvNo is not allowed. Use a unique invoice number.")
            }

            val existingInvoice: Invoice? = if (isEdit) {
                val snap = invoicesCol(uid).document(calculated.id).get().await()
                if (snap.exists()) parseInvoiceSnapshot(snap) else null
            } else {
                null
            }

            // Mutable working cache of inventory for accurate sequential math
            val invCache = existingInventory.associateBy { it.id }.toMutableMap()

            // If editing an existing invoice that had updated stock, reverse old stock impact cleanly
            // and remove its old movement rows (no REVERSAL clutter left in Firebase!)
            if (existingInvoice != null) {
                if (existingInvoice.stockUpdated) {
                    applyInvoiceStockDelta(
                        uid = uid,
                        invoiceId = existingInvoice.id,
                        invoiceNo = existingInvoice.invoiceNumber,
                        partyName = existingInvoice.buyerName,
                        items = existingInvoice.items,
                        billType = BillType.fromRaw(existingInvoice.billType),
                        reverse = true,
                        invCache = invCache,
                        autoCreateMissing = false,
                        source = InvoiceSource.fromRaw(existingInvoice.source),
                    )
                }
                val oldMovIds = runCatching {
                    movementsCol(uid).whereEqualTo("referenceInvoiceId", existingInvoice.id)
                        .get().await().documents.map { it.id }
                }.getOrDefault(emptyList())
                if (oldMovIds.isNotEmpty()) {
                    deleteStockMovements(uid, oldMovIds)
                }
            }

            // Link or auto-create inventory items & compute new stock changes
            val resolvedItems = mutableListOf<InvoiceLineItem>()
            val invoiceDocRef = if (isEdit) invoicesCol(uid).document(calculated.id) else invoicesCol(uid).document()
            path = invoiceDocRef.path

            if (updateStock) {
                val linked = applyInvoiceStockDelta(
                    uid = uid,
                    invoiceId = invoiceDocRef.id,
                    invoiceNo = calculated.invoiceNumber,
                    partyName = calculated.buyerName,
                    items = calculated.items,
                    billType = BillType.fromRaw(calculated.billType),
                    reverse = false,
                    invCache = invCache,
                    autoCreateMissing = autoCreateMissingItems,
                    source = InvoiceSource.fromRaw(calculated.source),
                )
                resolvedItems.addAll(linked)
            } else {
                resolvedItems.addAll(calculated.items)
            }

            val finalInvoice = calculated.copy(
                id = invoiceDocRef.id,
                userId = uid,
                items = resolvedItems,
                stockUpdated = updateStock,
            )

            val payload = buildInvoiceFirestoreMap(uid, finalInvoice, isCreate = !isEdit)
            if (isEdit) {
                invoiceDocRef.update(payload).await()
            } else {
                invoiceDocRef.set(payload).await()
                // Increment business profile invoice number if numeric match
                if (incrementProfileCounter) {
                    bumpInvoiceCounterIfNeeded(uid, finalInvoice.invoiceNumber)
                }
            }

            Result.success(finalInvoice)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun bulkImportInvoices(
        userId: String,
        invoices: List<Invoice>,
        existingInventory: List<InventoryItem>,
        updateStock: Boolean,
        autoCreateMissingItems: Boolean,
    ): Result<Int> {
        val path = "users/$userId/invoices"
        return try {
            val uid = requireUserId(userId)
            val invCache = existingInventory.associateBy { it.id }.toMutableMap()
            // Load ALL existing invoice numbers from Firestore so bulk upload NEVER inserts duplicates
            val existingInvoiceNumbers = runCatching {
                invoicesCol(uid).get().await().documents
                    .mapNotNull { it.getString("invoiceNumber")?.trim()?.lowercase(Locale.US) }
                    .filter { it.isNotEmpty() }
                    .toMutableSet()
            }.getOrElse { mutableSetOf() }
            var importedCount = 0

            for (raw in invoices) {
                val calculated = IndianGstCalculator.recalculateInvoice(raw, enableRoundOff = true)
                val invNoTrimmed = calculated.invoiceNumber.trim()
                if (calculated.buyerName.isBlank() || invNoTrimmed.isBlank()) continue
                val invKey = invNoTrimmed.lowercase(Locale.US)
                if (invKey in existingInvoiceNumbers) continue
                existingInvoiceNumbers.add(invKey)

                val docRef = invoicesCol(uid).document()
                val resolvedItems = if (updateStock) {
                    applyInvoiceStockDelta(
                        uid = uid,
                        invoiceId = docRef.id,
                        invoiceNo = invNoTrimmed,
                        partyName = calculated.buyerName,
                        items = calculated.items,
                        billType = BillType.fromRaw(calculated.billType),
                        reverse = false,
                        invCache = invCache,
                        autoCreateMissing = autoCreateMissingItems,
                        source = InvoiceSource.fromRaw(calculated.source),
                    )
                } else {
                    calculated.items
                }

                val finalInv = calculated.copy(
                    id = docRef.id,
                    userId = uid,
                    invoiceNumber = invNoTrimmed,
                    items = resolvedItems,
                    stockUpdated = updateStock,
                )
                docRef.set(buildInvoiceFirestoreMap(uid, finalInv, isCreate = true)).await()
                importedCount++
            }
            if (importedCount > 0) {
                val profileSnap = runCatching { userDoc(uid).get().await() }.getOrNull()
                val currentNext = profileSnap?.getLong("nextInvoiceNumber") ?: 1001L
                val nextCounter = BackupRestoreManager.computeNextInvoiceCounter(
                    profileNextCounter = currentNext,
                    invoices = invoices,
                )
                if (profileSnap?.exists() == true && nextCounter > currentNext) {
                    userDoc(uid).update(
                        mapOf(
                            "nextInvoiceNumber" to nextCounter,
                            "updatedAt" to FieldValue.serverTimestamp(),
                        ),
                    ).await()
                }
            }
            Result.success(importedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    override suspend fun restoreFromBackup(
        userId: String,
        bundle: BillingBackupBundle,
        existingProfile: BusinessProfile?,
        existingParties: List<Party>,
        existingInventory: List<InventoryItem>,
        existingInvoices: List<Invoice>,
    ): Result<RestoreSummary> {
        val path = "users/$userId"
        return try {
            val uid = requireUserId(userId)

            // 1. Merge Parties (deduplicate by normalized name + GSTIN)
            val existingPartyByKey = existingParties.associateBy {
                "${it.name.trim().lowercase(Locale.US)}|${it.gstin.trim().uppercase(Locale.US)}"
            }.toMutableMap()
            var restoredPartiesCount = 0
            for (party in bundle.parties) {
                val key = "${party.name.trim().lowercase(Locale.US)}|${party.gstin.trim().uppercase(Locale.US)}"
                val matched = existingPartyByKey[key]
                val toSave = if (matched != null) party.copy(id = matched.id) else party.copy(id = "")
                saveParty(uid, toSave).getOrThrow()
                existingPartyByKey[key] = toSave
                restoredPartiesCount++
            }

            // 2. Merge Inventory Items (deduplicate by normalized item name)
            val existingInvByName = existingInventory.associateBy {
                it.name.trim().lowercase(Locale.US)
            }.toMutableMap()
            var restoredInventoryCount = 0
            for (item in bundle.inventory) {
                val key = item.name.trim().lowercase(Locale.US)
                val matched = existingInvByName[key]
                val toSave = if (matched != null) item.copy(id = matched.id) else item.copy(id = "")
                val savedId = saveInventoryItem(uid, toSave).getOrThrow()
                existingInvByName[key] = toSave.copy(id = savedId)
                restoredInventoryCount++
            }

            // 3. Merge Invoices (deduplicate by invoiceNumber + billType + buyerName, with full GST & shipping normalization)
            val sellerStateForRestore = bundle.businessProfile?.state?.takeIf { it.isNotBlank() }
                ?: existingProfile?.state?.takeIf { it.isNotBlank() }
                ?: "Rajasthan"
            val sellerGstinForRestore = bundle.businessProfile?.gstin?.takeIf { it.isNotBlank() }
                ?: existingProfile?.gstin.orEmpty()
            val allPartiesForRestore = existingPartyByKey.values.toList()
            val existingBillByKey = existingInvoices
                .filter { it.invoiceNumber.trim().isNotEmpty() }
                .associateBy { it.invoiceNumber.trim().lowercase(Locale.US) }
                .toMutableMap()
            var restoredInvoicesCount = 0
            for (rawInv in bundle.invoices) {
                val inv = IndianGstCalculator.normalizeInvoice(
                    invoice = rawInv,
                    sellerState = sellerStateForRestore,
                    parties = allPartiesForRestore,
                    sellerGstin = sellerGstinForRestore,
                )
                val key = inv.invoiceNumber.trim().lowercase(Locale.US)
                if (key.isEmpty()) continue
                val matched = existingBillByKey[key]
                if (matched != null) {
                    val docRef = invoicesCol(uid).document(matched.id)
                    docRef.update(buildInvoiceFirestoreMap(uid, inv.copy(id = matched.id), isCreate = false)).await()
                } else {
                    val docRef = invoicesCol(uid).document()
                    docRef.set(buildInvoiceFirestoreMap(uid, inv.copy(id = docRef.id), isCreate = true)).await()
                    existingBillByKey[key] = inv.copy(id = docRef.id)
                }
                restoredInvoicesCount++
            }

            // 4. Merge Saved Shipping Addresses & Vehicles (if present in backup / local offline store)
            if (bundle.savedShippingAddresses.isNotEmpty()) {
                val existingShipSnap = runCatching { shippingAddressesCol(uid).get().await() }.getOrNull()
                val existingShipByKey = existingShipSnap?.documents.orEmpty().associateBy { doc ->
                    val n = doc.getString("name").orEmpty().trim().lowercase(Locale.US)
                    val a = doc.getString("address").orEmpty().trim().lowercase(Locale.US)
                    "$n|$a"
                }
                for (ship in bundle.savedShippingAddresses) {
                    val key = "${ship.name.trim().lowercase(Locale.US)}|${ship.address.trim().lowercase(Locale.US)}"
                    val matchedId = existingShipByKey[key]?.id.orEmpty()
                    saveShippingAddress(uid, ship.copy(id = matchedId)).getOrThrow()
                }
            }
            if (bundle.savedVehicles.isNotEmpty()) {
                for (veh in bundle.savedVehicles) {
                    saveVehicle(uid, veh.copy(id = "")).getOrThrow()
                }
            }

            // 5. Advance auto-increment invoice counter to highest restored/existing invoice number + 1
            val combinedInvoices = existingInvoices + bundle.invoices
            val nextCounter = BackupRestoreManager.computeNextInvoiceCounter(
                profileNextCounter = maxOf(
                    existingProfile?.nextInvoiceNumber ?: 1001L,
                    bundle.businessProfile?.nextInvoiceNumber ?: 1001L,
                ),
                invoices = combinedInvoices,
                explicitCounter = bundle.latestInvoiceCounter,
            )

            // 6. Merge Business Settings (NEVER overwrite saved firm/bank/logo details with blanks or placeholders)
            val incoming = bundle.businessProfile
            val existing = existingProfile
            val mergedCompanyName = listOf(
                incoming?.companyName?.takeIf { it.isNotBlank() && !it.equals("My Business", ignoreCase = true) },
                existing?.companyName?.takeIf { it.isNotBlank() && !it.equals("My Business", ignoreCase = true) },
                incoming?.companyName?.takeIf { it.isNotBlank() },
                existing?.companyName?.takeIf { it.isNotBlank() },
            ).firstOrNull().orEmpty().ifBlank { "My Business" }

            val mergedProfile = (existing ?: incoming ?: BusinessProfile()).copy(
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
            )
            saveProfile(uid, mergedProfile).getOrThrow()

            Result.success(
                RestoreSummary(
                    restoredInvoices = restoredInvoicesCount,
                    restoredParties = restoredPartiesCount,
                    restoredInventory = restoredInventoryCount,
                    nextInvoiceNumber = nextCounter,
                ),
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    override suspend fun updateInvoicePaymentStatus(
        userId: String,
        invoiceId: String,
        status: PaymentStatus,
        paymentMode: String,
    ): Result<Unit> {
        val path = "users/$userId/invoices/$invoiceId"
        return try {
            val uid = requireUserId(userId)
            require(invoiceId.isNotBlank())
            invoicesCol(uid).document(invoiceId).update(
                mapOf(
                    "paymentStatus" to status.name,
                    "paymentMode" to paymentMode.trim().take(80),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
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
    ): Result<Int> {
        val validInvoices = invoices.filter { it.id.isNotBlank() }
        if (validInvoices.isEmpty()) return Result.success(0)
        val path = if (validInvoices.size == 1) {
            "users/$userId/invoices/${validInvoices.first().id}"
        } else {
            "users/$userId/invoices"
        }
        return try {
            val uid = requireUserId(userId)

            // 1. Aggregate net stock reversals in memory (NO extra REVERSAL docs written to Firebase!)
            val invById = existingInventory.associateBy { it.id }
            val stockDeltasByItemId = linkedMapOf<String, Double>()
            for (invoice in validInvoices) {
                if (!invoice.stockUpdated) continue
                val billType = BillType.fromRaw(invoice.billType)
                val baseSign = if (billType == BillType.SALE) -1.0 else 1.0
                for (line in invoice.items) {
                    if (line.quantity <= 0.0 || line.description.isBlank()) continue
                    val matched = line.inventoryItemId.takeIf { it.isNotBlank() }?.let { invById[it] }
                        ?: existingInventory.firstOrNull {
                            it.name.trim().equals(line.description.trim(), ignoreCase = true)
                        }
                    if (matched != null) {
                        val reverseDelta = IndianGstCalculator.round3(line.quantity * baseSign * -1.0)
                        stockDeltasByItemId[matched.id] = IndianGstCalculator.round3(
                            (stockDeltasByItemId[matched.id] ?: 0.0) + reverseDelta,
                        )
                    }
                }
            }

            // 2. Collect all stock_movements linked to the deleted invoices so ZERO orphan records stay in Firebase
            val movementIdsToDelete = linkedSetOf<String>()
            relatedMovementIds.filterTo(movementIdsToDelete) { it.isNotBlank() }
            val deletedInvoiceIds = validInvoices.map { it.id }.distinct()
            if (movementIdsToDelete.isEmpty()) {
                for (idChunk in deletedInvoiceIds.chunked(30)) {
                    val snap = runCatching {
                        movementsCol(uid).whereIn("referenceInvoiceId", idChunk).get().await()
                    }.getOrNull()
                    snap?.documents?.forEach { doc -> movementIdsToDelete.add(doc.id) }
                }
            }

            // 3. Build atomic Firestore WriteBatch operations (permanent deletes + net stock balance updates)
            val stockUpdates = stockDeltasByItemId.mapNotNull { (itemId, delta) ->
                val item = invById[itemId] ?: return@mapNotNull null
                if (delta == 0.0) return@mapNotNull null
                val newBalance = IndianGstCalculator.round3(item.currentStock + delta)
                inventoryCol(uid).document(itemId) to mapOf(
                    "currentStock" to newBalance,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            }
            val docRefsToDelete = buildList {
                deletedInvoiceIds.forEach { invId -> add(invoicesCol(uid).document(invId)) }
                movementIdsToDelete.forEach { movId -> add(movementsCol(uid).document(movId)) }
            }

            // Commit in chunks of 450 ops (single batch for typical deletes!)
            var opsInBatch = 0
            var batch = db.batch()
            suspend fun flushBatch() {
                if (opsInBatch > 0) {
                    batch.commit().await()
                    batch = db.batch()
                    opsInBatch = 0
                }
            }

            try {
                for ((ref, updateMap) in stockUpdates) {
                    batch.update(ref, updateMap)
                    opsInBatch++
                    if (opsInBatch >= 450) flushBatch()
                }
                for (ref in docRefsToDelete) {
                    batch.delete(ref)
                    opsInBatch++
                    if (opsInBatch >= 450) flushBatch()
                }
                flushBatch()
            } catch (notFoundErr: FirebaseFirestoreException) {
                if (notFoundErr.code == FirebaseFirestoreException.Code.NOT_FOUND && stockUpdates.isNotEmpty()) {
                    // An inventory item was already removed; permanently delete invoices & movements cleanly
                    docRefsToDelete.chunked(450).forEach { chunk ->
                        val fallbackBatch = db.batch()
                        chunk.forEach { ref -> fallbackBatch.delete(ref) }
                        fallbackBatch.commit().await()
                    }
                } else {
                    throw notFoundErr
                }
            }

            Result.success(validInvoices.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    override suspend fun deleteStockMovements(
        userId: String,
        movementIds: List<String>,
    ): Result<Int> {
        val uniqueIds = movementIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (uniqueIds.isEmpty()) return Result.success(0)
        val path = "users/$userId/stock_movements"
        return try {
            val uid = requireUserId(userId)
            uniqueIds.chunked(450).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { movId ->
                    batch.delete(movementsCol(uid).document(movId))
                }
                batch.commit().await()
            }
            Result.success(uniqueIds.size)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private suspend fun applyInvoiceStockDelta(
        uid: String,
        invoiceId: String,
        invoiceNo: String,
        partyName: String,
        items: List<InvoiceLineItem>,
        billType: BillType,
        reverse: Boolean,
        invCache: MutableMap<String, InventoryItem>,
        autoCreateMissing: Boolean,
        source: InvoiceSource,
    ): List<InvoiceLineItem> {
        val resolved = mutableListOf<InvoiceLineItem>()

        for (line in items) {
            if (line.quantity <= 0.0 || line.description.isBlank()) {
                resolved.add(line)
                continue
            }

            // Direction: SALE deducts (-qty), PURCHASE adds (+qty); reverse flips the sign
            val baseSign = if (billType == BillType.SALE) -1.0 else 1.0
            val delta = IndianGstCalculator.round3(line.quantity * baseSign * if (reverse) -1.0 else 1.0)

            // Match by inventoryItemId, or case-insensitive item name
            var matched = line.inventoryItemId.takeIf { it.isNotBlank() }?.let { invCache[it] }
                ?: invCache.values.firstOrNull {
                    it.name.trim().equals(line.description.trim(), ignoreCase = true)
                }

            if (matched == null && autoCreateMissing && !reverse) {
                // Auto-create new inventory item from invoice / bulk bill
                val newRef = inventoryCol(uid).document()
                val newItem = InventoryItem(
                    id = newRef.id,
                    userId = uid,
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
                )
                newRef.set(
                    mapOf(
                        "userId" to uid,
                        "name" to newItem.name,
                        "hsnSac" to newItem.hsnSac,
                        "unit" to newItem.unit,
                        "currentStock" to newItem.currentStock,
                        "minStockAlert" to newItem.minStockAlert,
                        "saleRate" to newItem.saleRate,
                        "purchaseRate" to newItem.purchaseRate,
                        "gstRate" to newItem.gstRate,
                        "category" to newItem.category,
                        "description" to newItem.description,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
                invCache[newItem.id] = newItem
                matched = newItem

                val moveType = when {
                    source != InvoiceSource.MANUAL -> StockMovementType.BULK_IMPORT
                    billType == BillType.SALE -> StockMovementType.SALE_OUT
                    else -> StockMovementType.PURCHASE_IN
                }
                recordStockMovement(
                    uid = uid,
                    itemId = newItem.id,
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
                resolved.add(line.copy(inventoryItemId = newItem.id))
            } else if (matched != null) {
                val newBalance = IndianGstCalculator.round3(matched.currentStock + delta)
                inventoryCol(uid).document(matched.id).update(
                    mapOf(
                        "currentStock" to newBalance,
                        "updatedAt" to FieldValue.serverTimestamp(),
                    ),
                ).await()
                val updated = matched.copy(currentStock = newBalance)
                invCache[matched.id] = updated

                // Never write REVERSAL clutter docs to Firebase when reversing stock for edits/deletes
                if (!reverse) {
                    val moveType = when {
                        source != InvoiceSource.MANUAL -> StockMovementType.BULK_IMPORT
                        billType == BillType.SALE -> StockMovementType.SALE_OUT
                        else -> StockMovementType.PURCHASE_IN
                    }
                    recordStockMovement(
                        uid = uid,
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
        return resolved
    }

    private suspend fun recordStockMovement(
        uid: String,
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
        val docRef = movementsCol(uid).document()
        docRef.set(
            mapOf(
                "userId" to uid,
                "itemId" to itemId.take(128),
                "itemName" to itemName.take(150),
                "hsnSac" to hsnSac.take(20),
                "unit" to unit.take(20),
                "movementType" to movementType.name,
                "quantityDelta" to quantityDelta,
                "balanceAfter" to balanceAfter,
                "referenceInvoiceId" to referenceInvoiceId.take(128),
                "referenceInvoiceNo" to referenceInvoiceNo.take(50),
                "partyName" to partyName.take(150),
                "note" to note.take(300),
                "createdAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
    }

    private suspend fun bumpInvoiceCounterIfNeeded(uid: String, usedInvoiceNo: String) {
        val numericTail = usedInvoiceNo.filter { it.isDigit() }.toLongOrNull() ?: return
        val docRef = userDoc(uid)
        val snap = docRef.get().await()
        if (!snap.exists()) return
        val currentNext = snap.getLong("nextInvoiceNumber") ?: 1001L
        if (numericTail >= currentNext) {
            docRef.update(
                mapOf(
                    "nextInvoiceNumber" to (numericTail + 1L).coerceAtMost(99999999L),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
        }
    }

    private fun buildInvoiceFirestoreMap(
        uid: String,
        inv: Invoice,
        isCreate: Boolean,
    ): Map<String, Any> {
        val map = mutableMapOf<String, Any>(
            "invoiceNumber" to inv.invoiceNumber.trim().take(50),
            "invoiceDate" to inv.invoiceDate.trim().ifBlank { IndianGstCalculator.todayFormatted() }.take(30),
            "billType" to BillType.fromRaw(inv.billType).name,
            "paymentStatus" to PaymentStatus.fromRaw(inv.paymentStatus).name,
            "paymentMode" to inv.paymentMode.trim().take(80),
            "ewayBillNumber" to inv.ewayBillNumber.trim().take(50),
            "deliveryNote" to inv.deliveryNote.trim().take(100),
            "vehicleNumber" to inv.vehicleNumber.trim().uppercase(Locale.US).take(40),
            "buyerName" to inv.buyerName.trim().take(150),
            "buyerAddress" to inv.buyerAddress.trim().take(400),
            "buyerCityPin" to inv.buyerCityPin.trim().take(150),
            "buyerGstin" to inv.buyerGstin.trim().uppercase(Locale.US).take(25),
            "buyerState" to inv.buyerState.trim().take(100),
            "buyerMobile" to inv.buyerMobile.trim().take(30),
            "consigneeName" to inv.consigneeName.trim().take(150),
            "consigneeAddress" to inv.consigneeAddress.trim().take(400),
            "consigneeState" to inv.consigneeState.trim().take(100),
            "buyerOrderNo" to inv.buyerOrderNo.trim().take(60),
            "buyerOrderDate" to inv.buyerOrderDate.trim().take(30),
            "dispatchDocNo" to inv.dispatchDocNo.trim().take(60),
            "deliveryNoteDate" to inv.deliveryNoteDate.trim().take(30),
            "dispatchedThrough" to inv.dispatchedThrough.trim().take(100),
            "destination" to inv.destination.trim().take(150),
            "termsOfDelivery" to inv.termsOfDelivery.trim().take(200),
            "taxType" to TaxType.fromRaw(inv.taxType).name,
            "items" to inv.items.take(50).map { it.toFirestoreMap() },
            "totalQty" to inv.totalQty.coerceAtLeast(0.0),
            "taxableValue" to inv.taxableValue.coerceAtLeast(0.0),
            "igstAmount" to inv.igstAmount.coerceAtLeast(0.0),
            "cgstAmount" to inv.cgstAmount.coerceAtLeast(0.0),
            "sgstAmount" to inv.sgstAmount.coerceAtLeast(0.0),
            "totalTax" to inv.totalTax.coerceAtLeast(0.0),
            "roundOff" to inv.roundOff.coerceIn(-100.0, 100.0),
            "grandTotal" to inv.grandTotal.coerceAtLeast(0.0),
            "amountInWords" to inv.amountInWords.trim().take(300),
            "stockUpdated" to inv.stockUpdated,
            "notes" to inv.notes.trim().take(500),
            "updatedAt" to FieldValue.serverTimestamp(),
        )
        if (isCreate) {
            map["userId"] = uid
            map["source"] = InvoiceSource.fromRaw(inv.source).name
            map["createdAt"] = FieldValue.serverTimestamp()
        }
        return map
    }

    override suspend fun deleteAccountData(userId: String): Result<Unit> = runCatching {
        val uid = requireOwnUserId(userId)
        val subCollections = listOf(
            invoicesCol(uid),
            partiesCol(uid),
            inventoryCol(uid),
            movementsCol(uid),
            shippingAddressesCol(uid),
            vehiclesCol(uid),
            expensesCol(uid),
            partyPaymentsCol(uid),
            teamMembersCol(uid),
        )
        for (col in subCollections) {
            while (true) {
                val snap = col.limit(200).get().await()
                if (snap.isEmpty) break
                val batch = db.batch()
                snap.documents.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
        }
        // Delete shared workspace links owned by this user
        val ownerLinks = runCatching {
            workspaceLinksCol().whereEqualTo("ownerUid", uid).get().await()
        }.getOrNull()
        if (ownerLinks != null && !ownerLinks.isEmpty) {
            ownerLinks.documents.chunked(200).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
        }
        // Delete user profile document
        userDoc(uid).delete().await()
        Unit
    }.onFailure { err ->
        if (err is CancellationException) throw err
        handleFirestoreError(err, OperationType.DELETE, "users/$userId")
    }
}

package com.example.billing

import android.app.Activity
import android.content.Context
import android.util.Log
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.CopyOnWriteArrayList

sealed interface PurchaseLaunchResult {
    data object LaunchedPlaySheet : PurchaseLaunchResult
    data class PlayUnavailableUseTestMode(val reason: String, val productId: String) : PurchaseLaunchResult
    data class Error(val message: String) : PurchaseLaunchResult
}

sealed interface RestorePurchasesResult {
    data class Restored(val entitlement: SubscriptionEntitlement) : RestorePurchasesResult
    data class NoActivePurchases(val message: String) : RestorePurchasesResult
    data class Unavailable(val reason: String) : RestorePurchasesResult
}

/**
 * Dedicated Google Play Billing Library (v8.3.0) integration layer for KhataBill subscriptions.
 *
 * Exposes clean methods:
 * - [initializeBilling]
 * - [getSubscriptionPlans]
 * - [purchaseSubscription]
 * - [restorePurchases]
 * - [getActiveEntitlement]
 * - [listenToPurchaseUpdates]
 *
 * Strictly uses Google Play Billing for real Android purchases (no Razorpay, Stripe, or UPI checkout)
 * and provides a clearly separated Test Mode simulation flow for emulator / preview environments
 * where Play Store or Play Console subscription SKUs are not yet live.
 */
class PlayBillingService(
    context: Context?,
) {
    private val appContext: Context? = context?.applicationContext
    private val prefs = appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _connectionStatus = MutableStateFlow(BillingConnectionStatus.IDLE)
    val connectionStatusFlow: StateFlow<BillingConnectionStatus> = _connectionStatus.asStateFlow()

    private val _playStatusMessage = MutableStateFlow("Checking Google Play Billing...")
    val playStatusMessageFlow: StateFlow<String> = _playStatusMessage.asStateFlow()

    private val _liveProductDetails = MutableStateFlow<Map<String, ProductDetails>>(emptyMap())

    private val _entitlement = MutableStateFlow(loadPersistedEntitlement())
    val entitlementFlow: StateFlow<SubscriptionEntitlement> = _entitlement.asStateFlow()

    private val purchaseListeners = CopyOnWriteArrayList<(SubscriptionEntitlement) -> Unit>()

    private var billingClient: BillingClient? = null

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                if (!purchases.isNullOrEmpty()) {
                    scope.launch {
                        handleVerifiedPlayPurchases(purchases)
                    }
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                _playStatusMessage.value = "Google Play purchase cancelled."
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                _playStatusMessage.value = "Plan already owned on Google Play. Restoring..."
                scope.launch { restorePurchases() }
            }
            else -> {
                val msg = billingResult.debugMessage.ifBlank {
                    "Play Billing error (code ${billingResult.responseCode})"
                }
                Log.w(TAG, "onPurchasesUpdated error: $msg")
                _playStatusMessage.value = msg
            }
        }
    }

    fun initializeBilling() {
        val ctx = appContext
        if (ctx == null) {
            _connectionStatus.value = BillingConnectionStatus.UNAVAILABLE_TEST_ONLY
            _playStatusMessage.value = "Preview environment detected • Use Test Mode to simulate plans"
            return
        }
        if (_connectionStatus.value == BillingConnectionStatus.CONNECTING ||
            billingClient?.isReady == true
        ) {
            return
        }

        _connectionStatus.value = BillingConnectionStatus.CONNECTING
        _playStatusMessage.value = "Connecting to Google Play Billing..."

        try {
            val client = BillingClient.newBuilder(ctx)
                .setListener(purchasesUpdatedListener)
                .enablePendingPurchases(
                    PendingPurchasesParams.newBuilder()
                        .enableOneTimeProducts()
                        .enablePrepaidPlans()
                        .build(),
                )
                .enableAutoServiceReconnection()
                .build()
            billingClient = client

            client.startConnection(
                object : BillingClientStateListener {
                    override fun onBillingSetupFinished(billingResult: BillingResult) {
                        if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                            scope.launch {
                                queryAllPlaySubscriptionProducts()
                                restorePurchases()
                            }
                        } else {
                            _connectionStatus.value = BillingConnectionStatus.UNAVAILABLE_TEST_ONLY
                            _playStatusMessage.value =
                                "Google Play Billing unavailable on this device/preview. Use Test Mode to preview plans."
                            Log.w(
                                TAG,
                                "Play Billing setup unavailable (${billingResult.responseCode}): ${billingResult.debugMessage}",
                            )
                        }
                    }

                    override fun onBillingServiceDisconnected() {
                        Log.w(TAG, "Google Play Billing service disconnected (auto-reconnect enabled)")
                    }
                },
            )
        } catch (err: Exception) {
            Log.w(TAG, "Failed to initialize BillingClient", err)
            _connectionStatus.value = BillingConnectionStatus.UNAVAILABLE_TEST_ONLY
            _playStatusMessage.value = "Google Play Billing unavailable • Test Mode ready"
        }
    }

    fun getSubscriptionPlans(
        cycle: BillingCycle,
        offerModeProvider: (String) -> String = { "standard" },
        activeOfferId: String = "offer",
    ): List<SubscriptionPlanOption> {
        val livePriceMap = _liveProductDetails.value.mapValues { (productId, details) ->
            val mode = offerModeProvider(productId)
            val chosenOffer = selectOfferDetails(details, mode, activeOfferId)
            extractFormattedPlayPrice(chosenOffer)
        }.filterValues { it != null }.mapValues { it.value!! }
        return SubscriptionCatalog.buildPlansForCycle(cycle, livePriceMap)
    }

    fun purchaseSubscription(
        activity: Activity?,
        productId: String,
        accountId: String? = null,
        offerMode: String = "standard",
        activeOfferId: String = "offer",
    ): PurchaseLaunchResult {
        val parsed = UserTier.fromProductId(productId)
            ?: return PurchaseLaunchResult.Error("Unknown subscription product ID: $productId")

        val client = billingClient
        val details = _liveProductDetails.value[productId]
        val chosenOffer = details?.let { selectOfferDetails(it, offerMode, activeOfferId) }
        val offerToken = chosenOffer?.offerToken

        if (activity == null || client == null || !client.isReady || details == null || offerToken.isNullOrBlank()) {
            val reason = when {
                client == null || !client.isReady ->
                    "Google Play Store billing is not connected on this preview/emulator."
                details == null || offerToken.isNullOrBlank() ->
                    "Product \"$productId\" (${parsed.first.titleEn}) is not yet published in Play Console."
                else ->
                    "Activity unavailable to launch Google Play Billing sheet."
            }
            return PurchaseLaunchResult.PlayUnavailableUseTestMode(
                reason = reason,
                productId = productId,
            )
        }

        val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .setOfferToken(offerToken)
            .build()

        val flowBuilder = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productParams))

        if (!accountId.isNullOrBlank()) {
            flowBuilder.setObfuscatedAccountId(accountId.take(64))
        }

        // Native Google Play Upgrade / Downgrade support when switching from an active Play subscription
        val current = _entitlement.value
        if (current.source == EntitlementSource.GOOGLE_PLAY &&
            current.isActive &&
            current.purchaseToken.isNotBlank() &&
            current.productId != productId
        ) {
            val updateParams = BillingFlowParams.SubscriptionUpdateParams.newBuilder()
                .setOldPurchaseToken(current.purchaseToken)
                .setSubscriptionReplacementMode(
                    BillingFlowParams.SubscriptionUpdateParams.ReplacementMode.WITH_TIME_PRORATION,
                )
                .build()
            flowBuilder.setSubscriptionUpdateParams(updateParams)
        }

        val result = client.launchBillingFlow(activity, flowBuilder.build())
        return if (result.responseCode == BillingClient.BillingResponseCode.OK) {
            PurchaseLaunchResult.LaunchedPlaySheet
        } else {
            PurchaseLaunchResult.Error(
                result.debugMessage.ifBlank {
                    "Could not open Google Play checkout (code ${result.responseCode})"
                },
            )
        }
    }

    suspend fun restorePurchases(): RestorePurchasesResult {
        val client = billingClient
        if (client == null || !client.isReady) {
            return RestorePurchasesResult.Unavailable(
                "Google Play Billing is unavailable on this device/preview. Use Test Mode to test tiers.",
            )
        }

        return withContext(Dispatchers.IO) {
            val params = QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
            val purchasesResult = client.queryPurchasesAsync(params)
            val resultCode = purchasesResult.billingResult.responseCode
            if (resultCode != BillingClient.BillingResponseCode.OK) {
                return@withContext RestorePurchasesResult.Unavailable(
                    purchasesResult.billingResult.debugMessage.ifBlank {
                        "Restore failed (code $resultCode)"
                    },
                )
            }

            val purchases = purchasesResult.purchasesList
            val activeEntitlement = handleVerifiedPlayPurchases(purchases)
            if (activeEntitlement != null) {
                RestorePurchasesResult.Restored(activeEntitlement)
            } else {
                // If no live Google Play purchase exists and current entitlement wasn't Test Mode, reset to Free.
                if (_entitlement.value.source == EntitlementSource.GOOGLE_PLAY) {
                    updateEntitlement(SubscriptionEntitlement())
                }
                RestorePurchasesResult.NoActivePurchases(
                    "No active Google Play subscription found for this Google account.",
                )
            }
        }
    }

    fun getActiveEntitlement(): SubscriptionEntitlement = _entitlement.value

    fun listenToPurchaseUpdates(listener: (SubscriptionEntitlement) -> Unit): () -> Unit {
        purchaseListeners.add(listener)
        listener(_entitlement.value)
        return { purchaseListeners.remove(listener) }
    }

    fun simulateTestSubscription(tier: UserTier, cycle: BillingCycle): SubscriptionEntitlement {
        val productId = tier.productIdFor(cycle)
        val simulated = SubscriptionEntitlement(
            isActive = true,
            tier = tier,
            userLimit = tier.userLimit,
            billingCycle = cycle,
            productId = productId,
            source = EntitlementSource.TEST_MODE,
            orderId = "TEST-${productId.uppercase()}",
            purchaseToken = "test_mode_simulation",
            autoRenewing = true,
            updatedAtMillis = System.currentTimeMillis(),
        )
        updateEntitlement(simulated)
        return simulated
    }

    fun resetToFreePlan(): SubscriptionEntitlement {
        val free = SubscriptionEntitlement(
            isActive = false,
            tier = null,
            userLimit = 1,
            billingCycle = null,
            productId = "",
            source = EntitlementSource.FREE,
            orderId = "",
            purchaseToken = "",
            autoRenewing = false,
            updatedAtMillis = System.currentTimeMillis(),
        )
        updateEntitlement(free)
        return free
    }

    fun endConnection() {
        runCatching { billingClient?.endConnection() }
        billingClient = null
        scope.cancel()
    }

    private suspend fun queryAllPlaySubscriptionProducts() {
        val client = billingClient ?: return
        if (!client.isReady) return

        val productList = SubscriptionCatalog.ALL_PLAY_PRODUCT_IDS.map { productId ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(productId)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        }
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()

        val result = withContext(Dispatchers.IO) {
            client.queryProductDetails(params)
        }

        if (result.billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
            val fetchedList = result.productDetailsList.orEmpty()
            val mapped = fetchedList.associateBy { it.productId }
            _liveProductDetails.value = mapped
            if (mapped.isNotEmpty()) {
                _connectionStatus.value = BillingConnectionStatus.CONNECTED_LIVE
                _playStatusMessage.value = "Google Play Billing connected (${mapped.size}/8 plans synced)"
            } else {
                _connectionStatus.value = BillingConnectionStatus.UNAVAILABLE_TEST_ONLY
                _playStatusMessage.value =
                    "Connected to Play Store • Publish the 8 subscription IDs in Play Console or use Test Mode"
            }
        } else {
            _connectionStatus.value = BillingConnectionStatus.UNAVAILABLE_TEST_ONLY
            _playStatusMessage.value =
                "Google Play plans unavailable (${result.billingResult.responseCode}) • Use Test Mode to preview"
        }
    }

    private suspend fun handleVerifiedPlayPurchases(
        purchases: List<Purchase>,
    ): SubscriptionEntitlement? {
        val client = billingClient
        var highestEntitlement: SubscriptionEntitlement? = null

        for (purchase in purchases) {
            if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED) continue

            if (!purchase.isAcknowledged && client != null && client.isReady) {
                val ackParams = AcknowledgePurchaseParams.newBuilder()
                    .setPurchaseToken(purchase.purchaseToken)
                    .build()
                val ackResult = withContext(Dispatchers.IO) {
                    client.acknowledgePurchase(ackParams)
                }
                if (ackResult.responseCode != BillingClient.BillingResponseCode.OK) {
                    Log.w(TAG, "Failed to acknowledge purchase: ${ackResult.debugMessage}")
                }
            }

            for (productId in purchase.products) {
                val resolved = UserTier.fromProductId(productId) ?: continue
                val (tier, cycle) = resolved
                val candidate = SubscriptionEntitlement(
                    isActive = true,
                    tier = tier,
                    userLimit = tier.userLimit,
                    billingCycle = cycle,
                    productId = productId,
                    source = EntitlementSource.GOOGLE_PLAY,
                    orderId = purchase.orderId.orEmpty(),
                    purchaseToken = purchase.purchaseToken,
                    autoRenewing = purchase.isAutoRenewing,
                    updatedAtMillis = purchase.purchaseTime,
                )
                val currentBest = highestEntitlement
                if (currentBest == null || candidate.userLimit > currentBest.userLimit) {
                    highestEntitlement = candidate
                }
            }
        }

        if (highestEntitlement != null) {
            updateEntitlement(highestEntitlement)
            _playStatusMessage.value =
                "Google Play subscription active: ${highestEntitlement.tier?.titleEn}"
        }
        return highestEntitlement
    }

    private fun selectOfferDetails(
        details: ProductDetails,
        offerMode: String,
        activeOfferId: String,
    ): ProductDetails.SubscriptionOfferDetails? {
        val offers = details.subscriptionOfferDetails.orEmpty()
        if (offers.isEmpty()) return null
        if (offerMode.equals("offer", ignoreCase = true)) {
            val cleanTag = activeOfferId.trim()
            val matchedById = if (cleanTag.isNotBlank()) {
                offers.firstOrNull {
                    it.offerId.equals(cleanTag, ignoreCase = true) ||
                        it.offerTags.any { tag -> tag.equals(cleanTag, ignoreCase = true) }
                }
            } else {
                null
            }
            if (matchedById != null) return matchedById
            val anyPromotionalOffer = offers.firstOrNull { !it.offerId.isNullOrBlank() }
            if (anyPromotionalOffer != null) return anyPromotionalOffer
        }
        return offers.firstOrNull { it.offerId.isNullOrBlank() } ?: offers.firstOrNull()
    }

    private fun extractFormattedPlayPrice(
        offer: ProductDetails.SubscriptionOfferDetails?,
    ): String? {
        return offer
            ?.pricingPhases
            ?.pricingPhaseList
            ?.firstOrNull()
            ?.formattedPrice
    }

    private fun updateEntitlement(entitlement: SubscriptionEntitlement) {
        _entitlement.value = entitlement
        persistEntitlement(entitlement)
        for (listener in purchaseListeners) {
            listener(entitlement)
        }
    }

    private fun persistEntitlement(entitlement: SubscriptionEntitlement) {
        val editor = prefs?.edit() ?: return
        editor
            .putBoolean(KEY_IS_ACTIVE, entitlement.isActive)
            .putString(KEY_PRODUCT_ID, entitlement.productId)
            .putInt(KEY_USER_LIMIT, entitlement.userLimit)
            .putString(KEY_CYCLE, entitlement.billingCycle?.id.orEmpty())
            .putString(KEY_SOURCE, entitlement.source.name)
            .putString(KEY_ORDER_ID, entitlement.orderId)
            .putBoolean(KEY_AUTO_RENEWING, entitlement.autoRenewing)
            .putLong(KEY_UPDATED_AT, entitlement.updatedAtMillis)
            .apply()
    }

    private fun loadPersistedEntitlement(): SubscriptionEntitlement {
        val sp = prefs ?: return SubscriptionEntitlement()
        val isActive = sp.getBoolean(KEY_IS_ACTIVE, false)
        val productId = sp.getString(KEY_PRODUCT_ID, "").orEmpty()
        val sourceRaw = sp.getString(KEY_SOURCE, EntitlementSource.FREE.name).orEmpty()
        val source = EntitlementSource.entries.firstOrNull { it.name == sourceRaw }
            ?: EntitlementSource.FREE
        val parsed = UserTier.fromProductId(productId)
        if (!isActive || parsed == null || source == EntitlementSource.FREE) {
            return SubscriptionEntitlement()
        }
        val (tier, cycle) = parsed
        return SubscriptionEntitlement(
            isActive = true,
            tier = tier,
            userLimit = tier.userLimit,
            billingCycle = cycle,
            productId = productId,
            source = source,
            orderId = sp.getString(KEY_ORDER_ID, "").orEmpty(),
            autoRenewing = sp.getBoolean(KEY_AUTO_RENEWING, false),
            updatedAtMillis = sp.getLong(KEY_UPDATED_AT, 0L),
        )
    }

    private companion object {
        const val TAG = "PlayBillingService"
        const val PREFS_NAME = "khatabill_play_billing_entitlement"
        const val KEY_IS_ACTIVE = "is_active"
        const val KEY_PRODUCT_ID = "product_id"
        const val KEY_USER_LIMIT = "user_limit"
        const val KEY_CYCLE = "billing_cycle"
        const val KEY_SOURCE = "source"
        const val KEY_ORDER_ID = "order_id"
        const val KEY_AUTO_RENEWING = "auto_renewing"
        const val KEY_UPDATED_AT = "updated_at_millis"
    }
}

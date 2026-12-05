package com.example.billing

import java.text.NumberFormat
import java.util.Locale

enum class BillingCycle(
    val id: String,
    val labelEn: String,
    val labelHi: String,
    val periodSuffix: String,
) {
    MONTHLY(
        id = "monthly",
        labelEn = "Monthly",
        labelHi = "मासिक",
        periodSuffix = "/month",
    ),
    YEARLY(
        id = "yearly",
        labelEn = "Yearly",
        labelHi = "वार्षिक",
        periodSuffix = "/year",
    );

    companion object {
        fun fromId(raw: String?): BillingCycle =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) || it.name.equals(raw?.trim(), ignoreCase = true) }
                ?: MONTHLY
    }
}

enum class UserTier(
    val userLimit: Int,
    val titleEn: String,
    val titleHi: String,
    val subtitle: String,
    val monthlyPriceInr: Int,
    val yearlyOriginalPriceInr: Int,
    val yearlyDiscountedPriceInr: Int,
    val monthlyProductId: String,
    val yearlyProductId: String,
    val badge: String? = null,
) {
    USERS_1(
        userLimit = 1,
        titleEn = "1 User (Single User)",
        titleHi = "1 यूज़र (सिंगल)",
        subtitle = "1 owner device • Full GST billing & cloud backup",
        monthlyPriceInr = 30,
        yearlyOriginalPriceInr = 360,
        yearlyDiscountedPriceInr = 324,
        monthlyProductId = "user_1_monthly",
        yearlyProductId = "user_1_yearly",
    ),
    USERS_2(
        userLimit = 2,
        titleEn = "2 Users",
        titleHi = "2 यूज़र्स",
        subtitle = "Owner + 1 billing staff • Live shared Khata & stock",
        monthlyPriceInr = 50,
        yearlyOriginalPriceInr = 600,
        yearlyDiscountedPriceInr = 540,
        monthlyProductId = "user_2_monthly",
        yearlyProductId = "user_2_yearly",
    ),
    USERS_3(
        userLimit = 3,
        titleEn = "3 Users",
        titleHi = "3 यूज़र्स",
        subtitle = "Owner + 2 staff accounts • Real-time sync across devices",
        monthlyPriceInr = 70,
        yearlyOriginalPriceInr = 840,
        yearlyDiscountedPriceInr = 756,
        monthlyProductId = "user_3_monthly",
        yearlyProductId = "user_3_yearly",
        badge = "Popular",
    ),
    USERS_4(
        userLimit = 4,
        titleEn = "4 Users",
        titleHi = "4 यूज़र्स",
        subtitle = "Owner + 3 staff accounts • Multi-counter GST billing & sync",
        monthlyPriceInr = 90,
        yearlyOriginalPriceInr = 1080,
        yearlyDiscountedPriceInr = 972,
        monthlyProductId = "user_4_monthly",
        yearlyProductId = "user_4_yearly",
    ),
    USERS_5(
        userLimit = 5,
        titleEn = "5 Users",
        titleHi = "5 यूज़र्स",
        subtitle = "Owner + 4 team members • Complete multi-counter billing",
        monthlyPriceInr = 100,
        yearlyOriginalPriceInr = 1200,
        yearlyDiscountedPriceInr = 1080,
        monthlyProductId = "user_5_monthly",
        yearlyProductId = "user_5_yearly",
        badge = "Best Value",
    );

    fun productIdFor(cycle: BillingCycle): String = when (cycle) {
        BillingCycle.MONTHLY -> monthlyProductId
        BillingCycle.YEARLY -> yearlyProductId
    }

    fun priceInrFor(cycle: BillingCycle): Int = when (cycle) {
        BillingCycle.MONTHLY -> monthlyPriceInr
        BillingCycle.YEARLY -> yearlyDiscountedPriceInr
    }

    fun yearlySavingsInr(): Int = yearlyOriginalPriceInr - yearlyDiscountedPriceInr

    companion object {
        fun fromUserLimit(limit: Int): UserTier? =
            entries.firstOrNull { it.userLimit == limit }

        fun fromProductId(productId: String): Pair<UserTier, BillingCycle>? {
            val clean = productId.trim().lowercase(Locale.ROOT)
            for (tier in entries) {
                if (tier.monthlyProductId == clean) return tier to BillingCycle.MONTHLY
                if (tier.yearlyProductId == clean) return tier to BillingCycle.YEARLY
            }
            return null
        }
    }
}

enum class EntitlementSource(val label: String) {
    FREE("Free Plan"),
    GOOGLE_PLAY("Google Play"),
    TEST_MODE("Test Mode"),
}

enum class BillingConnectionStatus {
    IDLE,
    CONNECTING,
    CONNECTED_LIVE,
    UNAVAILABLE_TEST_ONLY,
}

data class SubscriptionPlanOption(
    val productId: String,
    val tier: UserTier,
    val billingCycle: BillingCycle,
    val priceInr: Int,
    val originalYearlyPriceInr: Int?,
    val savingsInr: Int,
    val formattedPrice: String,
    val formattedOriginalPrice: String?,
    val formattedPeriod: String,
    val isLivePlayProductLoaded: Boolean = false,
)

data class SubscriptionEntitlement(
    val isActive: Boolean = false,
    val tier: UserTier? = null,
    val userLimit: Int = 1,
    val billingCycle: BillingCycle? = null,
    val productId: String = "",
    val source: EntitlementSource = EntitlementSource.FREE,
    val orderId: String = "",
    val purchaseToken: String = "",
    val autoRenewing: Boolean = false,
    val updatedAtMillis: Long = 0L,
) {
    val isPaidPlan: Boolean
        get() = isActive && tier != null && source != EntitlementSource.FREE

    val statusTitle: String
        get() = if (isPaidPlan && tier != null) {
            "Active • ${tier.titleEn}"
        } else {
            "Free Plan • 1 User"
        }

    val statusSubtitle: String
        get() = if (isPaidPlan && tier != null && billingCycle != null) {
            val cycleText = "${billingCycle.labelEn} (${billingCycle.labelHi})"
            val renewalText = if (autoRenewing) "Auto-renewing" else "Active"
            "Limit: ${tier.userLimit} ${if (tier.userLimit == 1) "User" else "Users"} • $cycleText • $renewalText"
        } else {
            "Limit: 1 User (Owner only) • Upgrade via Google Play for multi-user sync"
        }
}

object SubscriptionCatalog {
    val ALL_PLAY_PRODUCT_IDS: List<String> = UserTier.entries.flatMap { tier ->
        listOf(tier.monthlyProductId, tier.yearlyProductId)
    }

    fun formatInrWhole(amount: Int): String {
        val formatter = NumberFormat.getIntegerInstance(Locale("en", "IN"))
        return "₹${formatter.format(amount)}"
    }

    fun buildPlansForCycle(
        cycle: BillingCycle,
        livePlayPrices: Map<String, String> = emptyMap(),
    ): List<SubscriptionPlanOption> {
        return UserTier.entries.map { tier ->
            val productId = tier.productIdFor(cycle)
            val priceInr = tier.priceInrFor(cycle)
            val livePrice = livePlayPrices[productId]
            val formattedPrice = livePrice ?: formatInrWhole(priceInr)
            val originalYearly = if (cycle == BillingCycle.YEARLY) tier.yearlyOriginalPriceInr else null
            val savings = if (cycle == BillingCycle.YEARLY) tier.yearlySavingsInr() else 0

            SubscriptionPlanOption(
                productId = productId,
                tier = tier,
                billingCycle = cycle,
                priceInr = priceInr,
                originalYearlyPriceInr = originalYearly,
                savingsInr = savings,
                formattedPrice = formattedPrice,
                formattedOriginalPrice = originalYearly?.let(::formatInrWhole),
                formattedPeriod = cycle.periodSuffix,
                isLivePlayProductLoaded = livePrice != null,
            )
        }
    }

    fun allPlans(livePlayPrices: Map<String, String> = emptyMap()): List<SubscriptionPlanOption> =
        buildPlansForCycle(BillingCycle.MONTHLY, livePlayPrices) +
            buildPlansForCycle(BillingCycle.YEARLY, livePlayPrices)
}

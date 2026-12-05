package com.example.model

import androidx.annotation.Keep
import com.example.billing.UserTier
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

const val OFFER_MODE_STANDARD = "standard"
const val OFFER_MODE_OFFER = "offer"

/**
 * Firestore document `app_config/subscription_settings`.
 * Readable by all authenticated users; writable ONLY by `gurjarrajesh490@gmail.com`.
 */
@Keep
@IgnoreExtraProperties
data class AppSubscriptionSettings(
    @DocumentId val id: String = "subscription_settings",
    val offerBannerEnabled: Boolean = false,
    val offerTitle: String = "",
    val discountBadgeText: String = "Special Offer - Extra 15% Off",
    val offerExpiryDate: String = "",
    val activeOfferMode: String = OFFER_MODE_STANDARD,
    val activeOfferId: String = "offer",
    val planOfferModes: Map<String, String> = defaultPlanOfferModes(),
    val tier1Enabled: Boolean = true,
    val tier2Enabled: Boolean = true,
    val tier3Enabled: Boolean = true,
    val tier4Enabled: Boolean = true,
    val tier5Enabled: Boolean = true,
    @ServerTimestamp val updatedAt: Timestamp? = null,
) {
    fun isTierEnabled(tier: UserTier): Boolean = when (tier) {
        UserTier.USERS_1 -> tier1Enabled
        UserTier.USERS_2 -> tier2Enabled
        UserTier.USERS_3 -> tier3Enabled
        UserTier.USERS_4 -> tier4Enabled
        UserTier.USERS_5 -> tier5Enabled
    }

    fun offerModeForProduct(productId: String): String {
        val perPlan = planOfferModes[productId]
        return when {
            perPlan == OFFER_MODE_OFFER || perPlan == OFFER_MODE_STANDARD -> perPlan
            activeOfferMode == OFFER_MODE_OFFER -> OFFER_MODE_OFFER
            else -> OFFER_MODE_STANDARD
        }
    }

    companion object {
        fun defaultPlanOfferModes(mode: String = OFFER_MODE_STANDARD): Map<String, String> = mapOf(
            "user_1_monthly" to mode,
            "user_2_monthly" to mode,
            "user_3_monthly" to mode,
            "user_4_monthly" to mode,
            "user_5_monthly" to mode,
            "user_1_yearly" to mode,
            "user_2_yearly" to mode,
            "user_3_yearly" to mode,
            "user_4_yearly" to mode,
            "user_5_yearly" to mode,
        )
    }
}

/**
 * Admin Users Directory row populated from Firestore `users/{uid}` documents.
 */
data class RegisteredUserEntry(
    val uid: String = "",
    val email: String = "",
    val displayName: String = "",
    val firmName: String = "",
    val mobileNumber: String = "",
    val currentPlan: String = "free",
    val planStatus: String = "free",
    val createdAt: Timestamp? = null,
    val lastActive: Timestamp? = null,
) {
    val isPaidActive: Boolean
        get() = planStatus.equals("active", ignoreCase = true) &&
            !currentPlan.equals("free", ignoreCase = true) &&
            currentPlan.isNotBlank()
}

object IndianMobileHelper {
    fun extractTenDigits(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return when {
            digits.length == 12 && digits.startsWith("91") -> digits.substring(2)
            digits.length == 11 && digits.startsWith("0") -> digits.substring(1)
            digits.length > 10 -> digits.takeLast(10)
            else -> digits
        }
    }

    fun formatPlus91(raw: String): String {
        val ten = extractTenDigits(raw)
        return if (ten.length == 10) "+91 $ten" else raw.trim()
    }

    fun isValidTenDigitIndianMobile(raw: String): Boolean {
        val ten = extractTenDigits(raw)
        return ten.length == 10 && ten.first() in '6'..'9'
    }
}

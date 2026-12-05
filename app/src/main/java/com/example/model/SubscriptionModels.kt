package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class AccountMode(val displayName: String, val subtitle: String) {
    SINGLE_USER("Single User", "1 owner account for solo billing"),
    MULTI_USER("Multi-User Team", "Owner + staff accounts with shared live sync");

    companion object {
        fun fromRaw(raw: String?): AccountMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: SINGLE_USER
    }
}

enum class TeamRole(val displayName: String) {
    MANAGER("Manager"),
    BILLING_STAFF("Billing Staff"),
    VIEWER("View Only");

    companion object {
        fun fromRaw(raw: String?): TeamRole =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: BILLING_STAFF
    }
}

enum class SubscriptionStatus(val displayName: String) {
    TRIAL("3-Day Free Trial"),
    ACTIVE("Active Monthly"),
    PENDING_MANDATE("Mandate Pending"),
    EXPIRED("Trial Expired");

    companion object {
        fun fromRaw(raw: String?): SubscriptionStatus =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: TRIAL
    }
}

enum class SubscriptionPaymentMode(val displayName: String) {
    PHONEPE_AUTOPAY("PhonePe AutoPay (Monthly)");

    companion object {
        fun fromRaw(raw: String?): SubscriptionPaymentMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: PHONEPE_AUTOPAY
    }
}

@Keep
@IgnoreExtraProperties
data class SubscriptionPlanConfig(
    @DocumentId val id: String = "subscription_config",
    val singleUserMonthlyFee: Double = 199.0,
    val multiUserMonthlyFee: Double = 499.0,
    val extraUserMonthlyFee: Double = 99.0,
    val multiUserIncludedSeats: Int = 5,
    val freeTrialDays: Int = 3,
    val billingCycleDays: Int = 30,
    val paymentModeLabel: String = "PhonePe AutoPay (Monthly)",
    val phonePePayeeUpiId: String = "",
    val phonePePayeeName: String = "KhataBill",
    val phonePeMandateUrl: String = "",
    val supportMobile: String = "",
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class TeamMember(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val email: String = "",
    val mobile: String = "",
    val role: String = TeamRole.BILLING_STAFF.name,
    val active: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class WorkspaceLink(
    @DocumentId val id: String = "",
    val ownerUid: String = "",
    val ownerCompanyName: String = "",
    val ownerEmail: String = "",
    val memberEmail: String = "",
    val memberName: String = "",
    val role: String = TeamRole.BILLING_STAFF.name,
    val active: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class SubscriptionMandateRequest(
    @DocumentId val id: String = "",
    val userId: String = "",
    val userEmail: String = "",
    val companyName: String = "",
    val accountMode: String = AccountMode.SINGLE_USER.name,
    val teamUserCount: Int = 1,
    val monthlyAmount: Double = 199.0,
    val paymentMode: String = SubscriptionPaymentMode.PHONEPE_AUTOPAY.name,
    val phonePeUpiId: String = "",
    val mandateReferenceId: String = "",
    val status: String = "PENDING",
    val billingCycleDays: Int = 30,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

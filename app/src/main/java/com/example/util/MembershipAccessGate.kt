package com.example.util

import com.example.billing.SubscriptionEntitlement
import com.example.model.BusinessProfile
import com.example.model.SubscriptionPlanConfig
import com.example.model.SubscriptionStatus

/**
 * Read-only membership access state derived strictly from the app's existing
 * subscription/trial/Play Billing system without altering any pricing, plans, or payment flows.
 */
sealed interface MembershipAccessState {
    /** Waiting for initial lightweight 1-document profile check; blocks historical queries. */
    data object Checking : MembershipAccessState

    /** Membership (Paid Play Plan, Active Cloud Subscription, Active Trial, or App Admin) is active. */
    data class Active(
        val badgeLabel: String,
        val isTrial: Boolean = false,
        val trialDaysRemaining: Int = 0,
    ) : MembershipAccessState

    /**
     * Existing membership/trial has expired.
     * Historical data remains safely stored in Firestore, but ALL historical collection queries,
     * billing creation, stock/expense editing, reports/P&L, and CA exports are strictly blocked
     * to guarantee minimum/zero Firestore read/write cost until renewed.
     */
    data class Expired(
        val expiredDateLabel: String,
        val message: String,
    ) : MembershipAccessState
}

object MembershipAccessGate {

    fun evaluate(
        profileLoaded: Boolean,
        profile: BusinessProfile?,
        entitlement: SubscriptionEntitlement,
        config: SubscriptionPlanConfig,
        teamMemberCount: Int,
        isAppAdmin: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
    ): MembershipAccessState {
        // 1. App Admin always retains active access
        if (isAppAdmin) {
            return MembershipAccessState.Active(badgeLabel = "Admin Active")
        }

        // 2. Active Google Play / Test Mode paid subscription from existing PlayBillingService
        if (entitlement.isPaidPlan) {
            return MembershipAccessState.Active(badgeLabel = entitlement.statusTitle)
        }

        // 3. Do NOT run any historical Firestore queries before the lightweight 1-doc profile finishes loading
        if (!profileLoaded) {
            return MembershipAccessState.Checking
        }

        // 3B. Workspace owner's active cloud/Google Play plan or App Admin workspace grants access
        // (essential for invited staff members whose own Google Play account is on the Free tier)
        if (profile != null && SubscriptionCalculator.isAppAdminEmail(profile.email)) {
            return MembershipAccessState.Active(badgeLabel = "Shared Business Active")
        }
        if (profile != null &&
            profile.planStatus.equals("active", ignoreCase = true) &&
            profile.currentPlan.isNotBlank() &&
            !profile.currentPlan.equals("free", ignoreCase = true)
        ) {
            return MembershipAccessState.Active(badgeLabel = "Active Plan")
        }

        // 4. Read existing BusinessProfile subscription/trial fields via existing SubscriptionCalculator
        val snapshot = SubscriptionCalculator.resolveSnapshot(
            profile = profile,
            config = config,
            teamMemberCount = teamMemberCount,
            nowMillis = nowMillis,
        )

        // Explicit cloud "expired" status when no active Play plan is present
        if (profile != null &&
            profile.planStatus.equals("expired", ignoreCase = true) &&
            snapshot.effectiveStatus != SubscriptionStatus.ACTIVE
        ) {
            return MembershipAccessState.Expired(
                expiredDateLabel = snapshot.renewalDateLabel.ifBlank { snapshot.trialEndLabel },
                message = "Your membership has expired. Your data is safe in the cloud — renew your plan to unlock bills, reports, P&L & CA exports.",
            )
        }

        return when (snapshot.effectiveStatus) {
            SubscriptionStatus.ACTIVE -> MembershipAccessState.Active(
                badgeLabel = if (snapshot.renewalDateLabel.isNotBlank()) {
                    "Active till ${snapshot.renewalDateLabel}"
                } else {
                    "Active Membership"
                },
            )

            SubscriptionStatus.TRIAL -> MembershipAccessState.Active(
                badgeLabel = "Free Trial (${snapshot.trialDaysRemaining}d left)",
                isTrial = true,
                trialDaysRemaining = snapshot.trialDaysRemaining,
            )

            SubscriptionStatus.PENDING_MANDATE -> {
                // Allow only if trial is still active; otherwise gate until approved/renewed
                val trialEnd = profile?.trialEndMillis ?: 0L
                if (trialEnd > nowMillis) {
                    MembershipAccessState.Active(
                        badgeLabel = "Approval Pending (Trial active)",
                        isTrial = true,
                        trialDaysRemaining = snapshot.trialDaysRemaining,
                    )
                } else {
                    MembershipAccessState.Expired(
                        expiredDateLabel = snapshot.trialEndLabel,
                        message = "Membership approval is pending and your trial has ended. Renew or complete activation to access historical data.",
                    )
                }
            }

            SubscriptionStatus.EXPIRED -> MembershipAccessState.Expired(
                expiredDateLabel = snapshot.renewalDateLabel.ifBlank { snapshot.trialEndLabel },
                message = "Your membership has expired. Your business data is safely stored in Firestore — renew to resume billing, reports, P&L & CA exports.",
            )
        }
    }
}

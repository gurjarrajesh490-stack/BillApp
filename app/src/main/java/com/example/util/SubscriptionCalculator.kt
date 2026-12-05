package com.example.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.model.AccountMode
import com.example.model.BusinessProfile
import com.example.model.SubscriptionPlanConfig
import com.example.model.SubscriptionStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

data class SubscriptionStatusSnapshot(
    val effectiveStatus: SubscriptionStatus,
    val accountMode: AccountMode,
    val trialDaysRemaining: Int,
    val trialHoursRemaining: Int,
    val trialEndLabel: String,
    val renewalDateLabel: String,
    val monthlyFee: Double,
    val activeSeatCount: Int,
    val extraSeatCount: Int,
    val autoPayEnabled: Boolean,
)

object SubscriptionCalculator {
    const val APP_ADMIN_EMAIL = "gurjarrajesh490@gmail.com"
    const val MILLIS_PER_HOUR = 60L * 60L * 1000L
    const val MILLIS_PER_DAY = 24L * MILLIS_PER_HOUR

    fun isAppAdminEmail(email: String?): Boolean =
        email?.trim()?.equals(APP_ADMIN_EMAIL, ignoreCase = true) == true

    fun isValidHttpsUrl(url: String): Boolean {
        val clean = url.trim()
        if (clean.isEmpty()) return true
        val parsed = runCatching { Uri.parse(clean) }.getOrNull() ?: return false
        return parsed.scheme.equals("https", ignoreCase = true) && !parsed.host.isNullOrBlank()
    }

    fun isValidUpiId(upiId: String): Boolean {
        val clean = upiId.trim()
        if (clean.isEmpty()) return false
        return Regex("""^[a-zA-Z0-9._-]{2,64}@[a-zA-Z0-9.-]{2,40}$""").matches(clean)
    }

    fun isValidEmail(email: String): Boolean {
        val clean = email.trim()
        return Regex("""^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}$""").matches(clean)
    }

    fun calculateMonthlyFee(
        mode: AccountMode,
        teamMemberCount: Int,
        config: SubscriptionPlanConfig,
    ): Double {
        return when (mode) {
            AccountMode.SINGLE_USER -> IndianGstCalculator.round2(config.singleUserMonthlyFee.coerceAtLeast(0.0))
            AccountMode.MULTI_USER -> {
                val totalSeats = 1 + teamMemberCount.coerceAtLeast(0)
                val included = config.multiUserIncludedSeats.coerceAtLeast(2)
                val extraSeats = max(0, totalSeats - included)
                IndianGstCalculator.round2(
                    config.multiUserMonthlyFee.coerceAtLeast(0.0) +
                        extraSeats * config.extraUserMonthlyFee.coerceAtLeast(0.0),
                )
            }
        }
    }

    fun resolveSnapshot(
        profile: BusinessProfile?,
        config: SubscriptionPlanConfig,
        teamMemberCount: Int,
        nowMillis: Long = System.currentTimeMillis(),
    ): SubscriptionStatusSnapshot {
        val mode = AccountMode.fromRaw(profile?.accountMode)
        val storedStatus = SubscriptionStatus.fromRaw(profile?.subscriptionStatus)
        val trialDays = config.freeTrialDays.coerceIn(1, 30)
        val trialStart = profile?.trialStartMillis?.takeIf { it > 0L } ?: nowMillis
        val trialEnd = profile?.trialEndMillis?.takeIf { it > 0L }
            ?: (trialStart + trialDays * MILLIS_PER_DAY)
        val subExpires = profile?.subscriptionExpiresMillis ?: 0L

        val effectiveStatus = when {
            storedStatus == SubscriptionStatus.ACTIVE && subExpires > nowMillis -> SubscriptionStatus.ACTIVE
            storedStatus == SubscriptionStatus.PENDING_MANDATE -> SubscriptionStatus.PENDING_MANDATE
            trialEnd > nowMillis -> SubscriptionStatus.TRIAL
            else -> SubscriptionStatus.EXPIRED
        }

        val remainingTrialMs = (trialEnd - nowMillis).coerceAtLeast(0L)
        val daysLeft = (remainingTrialMs / MILLIS_PER_DAY).toInt()
        val hoursLeft = ((remainingTrialMs % MILLIS_PER_DAY) / MILLIS_PER_HOUR).toInt()

        val activeSeats = if (mode == AccountMode.MULTI_USER) 1 + teamMemberCount.coerceAtLeast(0) else 1
        val extraSeats = if (mode == AccountMode.MULTI_USER) {
            max(0, activeSeats - config.multiUserIncludedSeats.coerceAtLeast(2))
        } else {
            0
        }
        val fee = calculateMonthlyFee(mode, teamMemberCount, config)

        return SubscriptionStatusSnapshot(
            effectiveStatus = effectiveStatus,
            accountMode = mode,
            trialDaysRemaining = daysLeft,
            trialHoursRemaining = hoursLeft,
            trialEndLabel = formatShortDate(trialEnd),
            renewalDateLabel = if (subExpires > 0L) formatShortDate(subExpires) else "",
            monthlyFee = fee,
            activeSeatCount = activeSeats,
            extraSeatCount = extraSeats,
            autoPayEnabled = profile?.autoPayEnabled == true,
        )
    }

    fun formatShortDate(millis: Long): String {
        if (millis <= 0L) return ""
        return SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date(millis))
    }

    fun buildPhonePeUpiUri(
        payeeUpiId: String,
        payeeName: String,
        amount: Double,
        note: String,
        trRef: String,
    ): Uri {
        val formattedAmount = String.format(Locale.US, "%.2f", amount.coerceAtLeast(1.0))
        return Uri.Builder()
            .scheme("upi")
            .authority("pay")
            .appendQueryParameter("pa", payeeUpiId.trim())
            .appendQueryParameter("pn", payeeName.trim().ifBlank { "KhataBill" })
            .appendQueryParameter("am", formattedAmount)
            .appendQueryParameter("cu", "INR")
            .appendQueryParameter("tn", note.trim().take(80))
            .appendQueryParameter("tr", trRef.trim().take(35))
            .build()
    }

    fun launchPhonePeSubscriptionPayment(
        context: Context,
        config: SubscriptionPlanConfig,
        amount: Double,
        mode: AccountMode,
    ): Result<String> = runCatching {
        val mandateUrl = config.phonePeMandateUrl.trim()
        if (mandateUrl.isNotEmpty()) {
            require(isValidHttpsUrl(mandateUrl)) { "PhonePe AutoPay mandate link must start with https://" }
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(mandateUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(browserIntent)
            return@runCatching "Opened PhonePe AutoPay Mandate link. After authorization, submit your Mandate/UTR Ref ID below."
        }

        val payeeUpi = config.phonePePayeeUpiId.trim()
        require(isValidUpiId(payeeUpi)) {
            "PhonePe UPI ID is not configured yet. Admin can set PhonePe Payee UPI ID or AutoPay Mandate Link in Settings."
        }
        val trRef = "KB${System.currentTimeMillis().toString().takeLast(10)}"
        val note = "KhataBill ${mode.displayName} Monthly AutoPay"
        val upiUri = buildPhonePeUpiUri(
            payeeUpiId = payeeUpi,
            payeeName = config.phonePePayeeName.ifBlank { "KhataBill" },
            amount = amount,
            note = note,
            trRef = trRef,
        )

        val phonePeIntent = Intent(Intent.ACTION_VIEW, upiUri).apply {
            setPackage("com.phonepe.app")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val launchedPhonePe = runCatching {
            context.startActivity(phonePeIntent)
            true
        }.getOrDefault(false)

        if (launchedPhonePe) {
            "PhonePe opened for ₹${String.format(Locale.US, "%.0f", amount)} monthly plan (Ref: $trRef). Submit UTR/Mandate Ref after payment."
        } else {
            val genericUpiIntent = Intent(Intent.ACTION_VIEW, upiUri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(genericUpiIntent, "Pay Monthly Plan via PhonePe / UPI").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            "UPI payment chooser opened for ₹${String.format(Locale.US, "%.0f", amount)} (Ref: $trRef). Submit UTR/Mandate Ref after payment."
        }
    }
}

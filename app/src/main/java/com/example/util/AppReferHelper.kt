package com.example.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import java.util.Locale

object AppReferHelper {

    fun buildPlayStoreUrl(packageName: String): String =
        "https://play.google.com/store/apps/details?id=$packageName"

    /**
     * Generates a clean, stable referral code from the user's firm name or account ID
     * so they can share KhataBill with fellow transporters, crushers, and traders.
     */
    fun buildReferralCode(companyName: String, userId: String): String {
        val cleanCompany = companyName
            .uppercase(Locale.US)
            .replace(Regex("[^A-Z0-9]"), "")
            .take(6)
        val suffix = userId
            .uppercase(Locale.US)
            .replace(Regex("[^A-Z0-9]"), "")
            .takeLast(4)
            .ifBlank { "2026" }
        return if (cleanCompany.length >= 3) {
            "KHATA-$cleanCompany"
        } else {
            "KHATA-$suffix"
        }
    }

    fun buildInviteMessage(
        companyName: String,
        referralCode: String,
        packageName: String = "com.aistudio.khatabill.prokxb",
    ): String {
        val senderLine = companyName.trim().takeIf { it.isNotBlank() }?.let {
            "Recommended by: $it\n"
        }.orEmpty()
        val storeLink = buildPlayStoreUrl(packageName)
        return buildString {
            appendLine("Try KhataBill — Easy Indian GST Billing & Party Ledger App!")
            appendLine()
            appendLine("- GST Tax Invoices with Auto CGST / SGST / IGST & exact decimal tonnage")
            appendLine("- Party-wise Bulk PDF & CSV export, WhatsApp bill share & offline JSON backup")
            appendLine("- Cloud sync & Multi-User staff login with Google Sign-In")
            appendLine()
            if (senderLine.isNotEmpty()) append(senderLine)
            appendLine("Referral Code: $referralCode")
            append("Download on Google Play: $storeLink")
        }
    }

    fun copyReferralToClipboard(context: Context, text: String): Boolean = runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            ?: return false
        clipboard.setPrimaryClip(ClipData.newPlainText("KhataBill Referral", text))
        true
    }.getOrDefault(false)

    fun shareInviteMessage(context: Context, companyName: String, referralCode: String): Result<Unit> =
        runCatching {
            val message = buildInviteMessage(companyName, referralCode, context.packageName)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "KhataBill — GST Billing App")
                putExtra(Intent.EXTRA_TEXT, message)
            }
            val chooser = Intent.createChooser(sendIntent, "Share KhataBill via WhatsApp / Apps").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
}

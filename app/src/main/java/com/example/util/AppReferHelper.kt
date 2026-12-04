package com.example.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale

object AppReferHelper {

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

    fun buildInviteMessage(companyName: String, referralCode: String): String {
        val senderLine = companyName.trim().takeIf { it.isNotBlank() }?.let {
            "Recommended by: $it\n"
        }.orEmpty()
        return buildString {
            appendLine("Try KhataBill — Easy Indian GST Billing & Party Ledger App!")
            appendLine()
            appendLine("- 20MM Grit, MSAND, Dust, GSB & all GST Tax Invoices (HSN 251710)")
            appendLine("- Auto CGST / SGST / IGST calculation & exact decimal tonnage")
            appendLine("- Party-wise Bulk PDF export, WhatsApp bill share & offline JSON backup")
            appendLine("- Cloud sync across phones with Google Sign-In")
            appendLine()
            if (senderLine.isNotEmpty()) append(senderLine)
            append("Referral Code: $referralCode")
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
            val message = buildInviteMessage(companyName, referralCode)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "KhataBill — GST Billing App")
                putExtra(Intent.EXTRA_TEXT, message)
            }
            val chooser = Intent.createChooser(sendIntent, "Refer KhataBill via WhatsApp / Apps").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }

    /**
     * Copies the installed KhataBill APK into the FileProvider exports cache directory
     * and launches Android's share sheet so the user can send the app directly via WhatsApp / Nearby Share.
     */
    fun shareInstalledApk(context: Context, companyName: String, referralCode: String): Result<Unit> =
        runCatching {
            val sourcePath = context.applicationInfo.sourceDir
            val sourceApk = File(sourcePath)
            require(sourceApk.exists() && sourceApk.canRead()) {
                "Installed app package is not accessible on this device."
            }
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val targetApk = File(exportDir, "KhataBill_App.apk")
            sourceApk.inputStream().use { input ->
                targetApk.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                targetApk,
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.android.package-archive"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "KhataBill GST Billing App")
                putExtra(Intent.EXTRA_TEXT, buildInviteMessage(companyName, referralCode))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, "Share KhataBill App APK").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
}

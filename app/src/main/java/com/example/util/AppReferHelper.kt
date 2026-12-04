package com.example.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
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
            appendLine("- 20MM Grit, MSAND, Dust, GSB & all GST Tax Invoices (HSN 251710)")
            appendLine("- Auto CGST / SGST / IGST calculation & exact decimal tonnage")
            appendLine("- Party-wise Bulk PDF export, WhatsApp bill share & offline JSON backup")
            appendLine("- Cloud sync across phones with Google Sign-In")
            appendLine()
            if (senderLine.isNotEmpty()) append(senderLine)
            appendLine("Referral Code: $referralCode")
            append("Download: $storeLink")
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
            val chooser = Intent.createChooser(sendIntent, "Refer KhataBill via WhatsApp / Apps").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }

    /**
     * Copies the currently installed KhataBill APK into the app's FileProvider cache directory
     * (`exports/KhataBill.apk`, zero storage permissions required) and launches the system
     * Share Sheet (WhatsApp / Bluetooth / Nearby Share / Apps) with the APK attached.
     */
    suspend fun shareAppApk(
        context: Context,
        companyName: String,
        referralCode: String,
    ): Result<Unit> = runCatching {
        val apkUri = withContext(Dispatchers.IO) {
            val sourcePath = context.applicationInfo.publicSourceDir
                ?.takeIf { it.isNotBlank() }
                ?: context.applicationInfo.sourceDir
            val sourceFile = File(sourcePath)
            require(sourceFile.exists() && sourceFile.canRead() && sourceFile.length() > 0L) {
                "Installed APK file could not be accessed on this device."
            }
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val destFile = File(exportDir, "KhataBill.apk")
            sourceFile.inputStream().buffered().use { input ->
                destFile.outputStream().buffered().use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            }
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                destFile,
            )
        }

        withContext(Dispatchers.Main) {
            val message = buildInviteMessage(companyName, referralCode, context.packageName)
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/vnd.android.package-archive"
                putExtra(Intent.EXTRA_STREAM, apkUri)
                putExtra(Intent.EXTRA_SUBJECT, "KhataBill — GST Billing App (APK)")
                putExtra(Intent.EXTRA_TEXT, message)
                clipData = ClipData.newRawUri("KhataBill.apk", apkUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, "Share KhataBill.apk via WhatsApp / Apps").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
        }
    }
}

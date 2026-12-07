package com.example.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object VisitingCardRenderer {

    const val CARD_WIDTH_PX = 1400
    const val CARD_HEIGHT_PX = 800

    fun decodeLogo(logoBase64: String): Bitmap? {
        if (logoBase64.isBlank()) return null
        return runCatching {
            val bytes = Base64.decode(logoBase64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    fun renderBitmap(
        data: VisitingCardData,
        design: VisitingCardDesign,
        scale: Float = 1f,
    ): Bitmap {
        val w = (CARD_WIDTH_PX * scale).toInt().coerceAtLeast(350)
        val h = (CARD_HEIGHT_PX * scale).toInt().coerceAtLeast(200)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.scale(w / CARD_WIDTH_PX.toFloat(), h / CARD_HEIGHT_PX.toFloat())
        val logo = decodeLogo(data.logoBase64)

        val fw = CARD_WIDTH_PX.toFloat()
        val fh = CARD_HEIGHT_PX.toFloat()
        when (design) {
            VisitingCardDesign.LUXURY_GOLD_CHARCOAL -> UniqueVisitingCardDrawers.drawLuxuryGoldCharcoal(canvas, data, logo, fw, fh)
            VisitingCardDesign.HEXA_ORANGE_BLACK -> UniqueVisitingCardDrawers.drawHexaOrangeBlack(canvas, data, logo, fw, fh)
            VisitingCardDesign.GEOMETRIC_CYAN_PEAK -> UniqueVisitingCardDrawers.drawGeometricCyanPeak(canvas, data, logo, fw, fh)
            VisitingCardDesign.ROYAL_WAVE_INDIGO -> UniqueVisitingCardDrawers.drawRoyalWaveIndigo(canvas, data, logo, fw, fh)
            VisitingCardDesign.MIDNIGHT_GOLD_LUXURY -> UniqueVisitingCardDrawers.drawMidnightGoldLuxury(canvas, data, logo, fw, fh)
            VisitingCardDesign.CRIMSON_DIAGONAL_PRO -> UniqueVisitingCardDrawers.drawCrimsonDiagonalPro(canvas, data, logo, fw, fh)
        }
        return bmp
    }

    suspend fun shareVisitingCardPng(
        context: Context,
        data: VisitingCardData,
        design: VisitingCardDesign,
    ): Result<Unit> = runCatching {
        val pngUri = withContext(Dispatchers.IO) {
            val bmp = renderBitmap(data, design, scale = 1f)
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val safeName = data.companyName
                .replace(Regex("[^A-Za-z0-9]+"), "_")
                .trim('_')
                .take(24)
                .ifBlank { "KhataBill" }
            val file = File(exportDir, "${safeName}_VisitingCard.png")
            file.outputStream().buffered().use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
        withContext(Dispatchers.Main) {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, pngUri)
                putExtra(Intent.EXTRA_SUBJECT, "${data.companyName} — Visiting Card")
                putExtra(Intent.EXTRA_TEXT, "${data.companyName}\n${data.mobile}".trim())
                clipData = ClipData.newRawUri("Visiting Card", pngUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, "Share Visiting Card via WhatsApp / Apps").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
        }
    }

    suspend fun saveVisitingCardPngToUri(
        context: Context,
        uri: Uri,
        data: VisitingCardData,
        design: VisitingCardDesign,
    ): Result<Unit> = runCatching {
        withContext(Dispatchers.IO) {
            val bmp = renderBitmap(data, design, scale = 1f)
            val outStream = context.contentResolver.openOutputStream(uri)
                ?: error("Could not open selected destination to save visiting card.")
            outStream.buffered().use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }
    }
}

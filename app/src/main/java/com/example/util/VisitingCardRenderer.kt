package com.example.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

object VisitingCardRenderer {

    const val LANDSCAPE_W = 1400
    const val LANDSCAPE_H = 800
    const val PORTRAIT_W = 860
    const val PORTRAIT_H = 1280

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
        val baseW = if (design.isPortrait) PORTRAIT_W else LANDSCAPE_W
        val baseH = if (design.isPortrait) PORTRAIT_H else LANDSCAPE_H
        val w = (baseW * scale).toInt().coerceAtLeast(320)
        val h = (baseH * scale).toInt().coerceAtLeast(320)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.scale(w / baseW.toFloat(), h / baseH.toFloat())
        val logo = decodeLogo(data.logoBase64)

        when (design) {
            VisitingCardDesign.CLEAN_WHITE_BLUE -> drawCleanWhiteBlue(canvas, data, logo, baseW.toFloat(), baseH.toFloat())
            VisitingCardDesign.MINIMAL_RECEIPT -> drawMinimalReceipt(canvas, data, logo, baseW.toFloat(), baseH.toFloat())
            VisitingCardDesign.SOFT_GREEN_WHITE -> drawSoftGreenWhite(canvas, data, logo, baseW.toFloat(), baseH.toFloat())
            VisitingCardDesign.MODERN_DARK -> drawModernDark(canvas, data, logo, baseW.toFloat(), baseH.toFloat())
            VisitingCardDesign.TWO_TONE_SPLIT -> drawTwoToneSplit(canvas, data, logo, baseW.toFloat(), baseH.toFloat())
            VisitingCardDesign.QR_CODE_CARD -> drawQrCodeCard(canvas, data, logo, baseW.toFloat(), baseH.toFloat())
            VisitingCardDesign.VERTICAL_MOBILE -> drawVerticalMobile(canvas, data, logo, baseW.toFloat(), baseH.toFloat())
            VisitingCardDesign.WARM_ORANGE_WHITE -> drawWarmOrangeWhite(canvas, data, logo, baseW.toFloat(), baseH.toFloat())
            VisitingCardDesign.ICON_ROW_BUSINESS -> drawIconRowBusiness(canvas, data, logo, baseW.toFloat(), baseH.toFloat())
            VisitingCardDesign.SOFT_GRAY_TEAL -> drawSoftGrayTeal(canvas, data, logo, baseW.toFloat(), baseH.toFloat())
        }
        return bmp
    }

    // 1. Clean White & Blue: White background, soft blue left bar, minimal document icon/logo, clean contact
    private fun drawCleanWhiteBlue(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        fillBg(canvas, w, h, Color.WHITE)
        canvas.drawRect(0f, 0f, 44f, h, paintFill(0xFF2563EB.toInt()))
        canvas.drawRect(44f, 0f, 56f, h, paintFill(0xFFBFDBFE.toInt()))
        drawSubtleBorder(canvas, w, h)

        val x = 104f
        if (logo != null) {
            drawFramedLogo(canvas, logo, RectF(x, 66f, x + 116f, 182f), 0xFFBFDBFE.toInt())
        } else {
            drawMinimalDocBadge(canvas, RectF(x, 66f, x + 108f, 174f), 0xFFEFF6FF.toInt(), 0xFF2563EB.toInt())
        }

        val titleX = x + 144f
        drawFittedText(canvas, data.companyName.uppercase(Locale.US), titleX, 120f, w - titleX - 64f, boldPaint(46f, 0xFF0F172A.toInt()))
        drawFittedText(canvas, data.tagline, titleX, 168f, w - titleX - 64f, regularPaint(27f, 0xFF2563EB.toInt()))

        canvas.drawLine(x, 224f, w - 64f, 224f, paintStroke(0xFFE2E8F0.toInt(), 3f))

        var y = 296f
        if (data.ownerName.isNotBlank()) {
            drawFittedText(canvas, data.ownerName, x, y, w - x - 64f, boldPaint(38f, 0xFF1E293B.toInt()))
            y += 66f
        }
        drawCleanContactList(canvas, data, x, y, w - x - 64f, 0xFF2563EB.toInt(), 0xFF334155.toInt(), 64f)
    }

    // 2. Minimal Receipt Style: Crisp off-white invoice slip with neat horizontal lines & real sold item rows
    private fun drawMinimalReceipt(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        fillBg(canvas, w, h, 0xFFFDFCF9.toInt())
        canvas.drawRect(24f, 24f, w - 24f, h - 24f, paintStroke(0xFFCBD5E1.toInt(), 3f))

        val x = 72f
        val rightX = w - 72f
        val topTextX = if (logo != null) {
            drawFramedLogo(canvas, logo, RectF(x, 54f, x + 106f, 160f), 0xFFCBD5E1.toInt())
            x + 132f
        } else {
            x
        }

        drawFittedText(canvas, data.companyName.uppercase(Locale.US), topTextX, 108f, rightX - topTextX, boldPaint(44f, 0xFF0F172A.toInt()))
        val sub = data.ownerName.ifBlank { data.tagline }
        drawFittedText(canvas, sub, topTextX, 152f, rightX - topTextX, regularPaint(26f, 0xFF475569.toInt()))

        // Neat horizontal divider line (invoice slip header)
        canvas.drawLine(x, 190f, rightX, 190f, paintStroke(0xFF0F172A.toInt(), 4f))

        // Left column: Real items / services rows (invoice item slip style)
        val midX = w * 0.50f
        canvas.drawText("ITEMS & SERVICES", x, 244f, boldPaint(22f, 0xFF64748B.toInt()))
        canvas.drawLine(x, 260f, midX - 34f, 260f, paintStroke(0xFFE2E8F0.toInt(), 2.5f))

        val itemsToShow = data.featuredItems.take(4).ifEmpty { listOf("Quality Supply", "Wholesale Rates", "Timely Delivery") }
        var iy = 318f
        itemsToShow.forEachIndexed { idx, item ->
            canvas.drawText("0${idx + 1}.", x, iy, boldPaint(26f, 0xFF0F294A.toInt()))
            drawFittedText(canvas, item, x + 56f, iy, midX - x - 96f, boldPaint(28f, 0xFF1E293B.toInt()))
            canvas.drawLine(x, iy + 22f, midX - 34f, iy + 22f, paintStroke(0xFFE2E8F0.toInt(), 2f))
            iy += 82f
        }

        // Vertical receipt divider
        canvas.drawLine(midX, 224f, midX, h - 68f, paintStroke(0xFFE2E8F0.toInt(), 3f))

        // Right column: Contact block
        val rx = midX + 36f
        canvas.drawText("CONTACT DETAILS", rx, 244f, boldPaint(22f, 0xFF64748B.toInt()))
        canvas.drawLine(rx, 260f, rightX, 260f, paintStroke(0xFFE2E8F0.toInt(), 2.5f))
        drawCleanContactList(canvas, data, rx, 324f, rightX - rx, 0xFF0F172A.toInt(), 0xFF334155.toInt(), 70f, labelColW = 128f)
    }

    // 3. Soft Green & White: White card, gentle green accent stripe, minimal check icons on real items
    private fun drawSoftGreenWhite(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        fillBg(canvas, w, h, Color.WHITE)
        canvas.drawRect(0f, 0f, w, 24f, paintFill(0xFF16A34A.toInt()))
        canvas.drawRect(0f, 24f, w, 34f, paintFill(0xFFBBF7D0.toInt()))
        drawSubtleBorder(canvas, w, h)

        val x = 76f
        val logoOffset = if (logo != null) {
            drawFramedLogo(canvas, logo, RectF(w - 216f, 68f, w - 76f, 208f), 0xFFBBF7D0.toInt())
            170f
        } else {
            0f
        }

        drawFittedText(canvas, data.companyName.uppercase(Locale.US), x, 128f, w - x - 76f - logoOffset, boldPaint(48f, 0xFF14532D.toInt()))
        if (data.ownerName.isNotBlank()) {
            drawFittedText(canvas, data.ownerName, x, 182f, w - x - 76f - logoOffset, boldPaint(32f, 0xFF1E293B.toInt()))
        }

        // Checkmark pills for real items sold
        val checkItems = data.featuredItems.take(3)
        var chipX = x
        val chipY = 236f
        for (item in checkItems) {
            val labelPaint = boldPaint(24f, 0xFF166534.toInt())
            val textW = labelPaint.measureText(item).coerceAtMost(350f)
            val pillW = textW + 72f
            if (chipX + pillW > w - 64f) break
            canvas.drawRoundRect(RectF(chipX, chipY, chipX + pillW, chipY + 56f), 28f, 28f, paintFill(0xFFF0FDF4.toInt()))
            canvas.drawRoundRect(RectF(chipX, chipY, chipX + pillW, chipY + 56f), 28f, 28f, paintStroke(0xFF86EFAC.toInt(), 2.5f))
            drawCheckCircle(canvas, chipX + 28f, chipY + 28f, 15f, 0xFF16A34A.toInt())
            drawFittedText(canvas, item, chipX + 54f, chipY + 37f, textW + 4f, labelPaint)
            chipX += pillW + 18f
        }

        canvas.drawLine(x, 336f, w - 76f, 336f, paintStroke(0xFFE2E8F0.toInt(), 3f))
        drawCleanContactList(canvas, data, x, 412f, w - x - 76f, 0xFF16A34A.toInt(), 0xFF1E293B.toInt(), 68f)
    }

    // 4. Modern Dark: Matte charcoal background, white & sky-blue text, minimal receipt icon
    private fun drawModernDark(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, w, h, 0xFF181E25.toInt(), 0xFF232C37.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w, h, bg)
        canvas.drawRect(0f, 0f, w, 12f, paintFill(0xFF38BDF8.toInt()))

        // Subtle sky-blue geometric corner glow
        canvas.drawCircle(w - 90f, 90f, 210f, paintFill(0x1438BDF8))

        val x = 80f
        if (logo != null) {
            drawFramedLogo(canvas, logo, RectF(w - 226f, 70f, w - 80f, 216f), 0xFF38BDF8.toInt())
        } else {
            drawMinimalDocBadge(canvas, RectF(w - 200f, 74f, w - 80f, 194f), 0xFF2B3644.toInt(), 0xFF38BDF8.toInt())
        }

        val maxTitleW = w - x - 260f
        drawFittedText(canvas, data.companyName.uppercase(Locale.US), x, 134f, maxTitleW, boldPaint(50f, Color.WHITE))
        drawFittedText(canvas, data.tagline, x, 188f, maxTitleW, regularPaint(28f, 0xFF38BDF8.toInt()))

        canvas.drawRect(x, 224f, x + 160f, 232f, paintFill(0xFF38BDF8.toInt()))

        var y = 304f
        if (data.ownerName.isNotBlank()) {
            drawFittedText(canvas, data.ownerName, x, y, w - x - 80f, boldPaint(38f, 0xFFF1F5F9.toInt()))
            y += 66f
        }
        drawCleanContactList(canvas, data, x, y, w - x - 80f, 0xFF38BDF8.toInt(), 0xFFE2E8F0.toInt(), 64f)
    }

    // 5. Two-Tone Split: Left half soft indigo, right half pure white, clean typography & emblem
    private fun drawTwoToneSplit(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        fillBg(canvas, w, h, Color.WHITE)
        val splitX = w * 0.43f
        val leftGrad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, splitX, h, 0xFF3730A3.toInt(), 0xFF4F46E5.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, splitX, h, leftGrad)
        drawSubtleBorder(canvas, w, h)

        val cx = splitX / 2f
        if (logo != null) {
            drawFramedLogo(canvas, logo, RectF(cx - 86f, 118f, cx + 86f, 290f), 0xFFC7D2FE.toInt())
        } else {
            drawMinimalDocBadge(canvas, RectF(cx - 72f, 132f, cx + 72f, 276f), 0x29FFFFFF, Color.WHITE)
        }

        val firmPaint = boldPaint(38f, Color.WHITE).apply { textAlign = Paint.Align.CENTER }
        drawWrappedCenteredText(canvas, data.companyName.uppercase(Locale.US), cx, 384f, splitX - 68f, firmPaint, 48f)

        val tagPaint = regularPaint(24f, 0xFFE0E7FF.toInt()).apply { textAlign = Paint.Align.CENTER }
        drawWrappedCenteredText(canvas, data.tagline, cx, 558f, splitX - 72f, tagPaint, 34f)

        // Right half pure white
        val rx = splitX + 64f
        val rMaxW = w - rx - 56f
        var y = 148f
        if (data.ownerName.isNotBlank()) {
            drawFittedText(canvas, data.ownerName, rx, y, rMaxW, boldPaint(42f, 0xFF1E1B4B.toInt()))
            y += 38f
            canvas.drawRect(rx, y, rx + 130f, y + 6f, paintFill(0xFF4F46E5.toInt()))
            y += 74f
        } else {
            drawFittedText(canvas, "CONTACT US", rx, y, rMaxW, boldPaint(28f, 0xFF4F46E5.toInt()))
            y += 28f
            canvas.drawRect(rx, y, rx + 130f, y + 6f, paintFill(0xFF4F46E5.toInt()))
            y += 74f
        }
        drawCleanContactList(canvas, data, rx, y, rMaxW, 0xFF4F46E5.toInt(), 0xFF1E293B.toInt(), 68f, labelColW = 132f)
    }

    // 6. QR Code Card: Clean light background with genuinely scannable QR code on the right
    private fun drawQrCodeCard(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        fillBg(canvas, w, h, 0xFFF8FAFC.toInt())
        canvas.drawRect(0f, 0f, w, 18f, paintFill(0xFF0F294A.toInt()))
        drawSubtleBorder(canvas, w, h)

        val x = 72f
        val qrBoxLeft = w - 410f
        val leftMaxW = qrBoxLeft - x - 44f

        val titleStartX = if (logo != null) {
            drawFramedLogo(canvas, logo, RectF(x, 68f, x + 104f, 172f), 0xFFCBD5E1.toInt())
            x + 128f
        } else {
            x
        }

        drawFittedText(canvas, data.companyName.uppercase(Locale.US), titleStartX, 118f, qrBoxLeft - titleStartX - 36f, boldPaint(42f, 0xFF0F294A.toInt()))
        drawFittedText(canvas, data.tagline, titleStartX, 162f, qrBoxLeft - titleStartX - 36f, regularPaint(24f, 0xFF2563EB.toInt()))

        canvas.drawLine(x, 214f, qrBoxLeft - 44f, 214f, paintStroke(0xFFE2E8F0.toInt(), 3f))

        var y = 286f
        if (data.ownerName.isNotBlank()) {
            drawFittedText(canvas, data.ownerName, x, y, leftMaxW, boldPaint(36f, 0xFF0F172A.toInt()))
            y += 66f
        }
        drawCleanContactList(canvas, data, x, y, leftMaxW, 0xFF0F294A.toInt(), 0xFF334155.toInt(), 64f, labelColW = 132f)

        // Right QR Card panel
        val panelRect = RectF(qrBoxLeft, 76f, w - 58f, h - 76f)
        canvas.drawRoundRect(panelRect, 24f, 24f, paintFill(Color.WHITE))
        canvas.drawRoundRect(panelRect, 24f, 24f, paintStroke(0xFFCBD5E1.toInt(), 3f))

        val qrSize = 270f
        val qrLeft = panelRect.centerX() - qrSize / 2f
        val qrTop = panelRect.top + 48f
        SimpleQrGenerator.drawQrCode(
            canvas = canvas,
            content = data.qrTargetUri,
            dest = RectF(qrLeft, qrTop, qrLeft + qrSize, qrTop + qrSize),
            darkColor = 0xFF0F294A.toInt(),
            lightColor = Color.WHITE,
        )

        val scanLabel = if (data.mobile.isNotBlank()) "Scan to Call" else "Scan Contact"
        val scanPaint = boldPaint(28f, 0xFF0F294A.toInt()).apply { textAlign = Paint.Align.CENTER }
        canvas.drawText(scanLabel, panelRect.centerX(), qrTop + qrSize + 56f, scanPaint)
        val subScan = data.mobile.ifBlank { "Instant Connect" }
        val subScanPaint = regularPaint(23f, 0xFF64748B.toInt()).apply { textAlign = Paint.Align.CENTER }
        canvas.drawText(subScan, panelRect.centerX(), qrTop + qrSize + 96f, subScanPaint)
    }

    // 7. Vertical Mobile Card: Clean portrait card for WhatsApp/mobile viewing with top card frame & items
    private fun drawVerticalMobile(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        fillBg(canvas, w, h, 0xFFF4F6F9.toInt())
        canvas.drawRoundRect(RectF(28f, 28f, w - 28f, h - 28f), 36f, 36f, paintFill(Color.WHITE))
        canvas.drawRoundRect(RectF(28f, 28f, w - 28f, h - 28f), 36f, 36f, paintStroke(0xFFE2E8F0.toInt(), 3f))

        // Top rounded navy-blue header block
        val headerRect = RectF(56f, 56f, w - 56f, 480f)
        val hdrGrad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(headerRect.left, headerRect.top, headerRect.right, headerRect.bottom, 0xFF1E3A8A.toInt(), 0xFF2563EB.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRoundRect(headerRect, 28f, 28f, hdrGrad)

        val cx = w / 2f
        if (logo != null) {
            drawFramedLogo(canvas, logo, RectF(cx - 78f, 96f, cx + 78f, 252f), Color.WHITE)
        } else {
            drawMinimalDocBadge(canvas, RectF(cx - 64f, 108f, cx + 64f, 236f), 0x26FFFFFF, Color.WHITE)
        }

        val firmPaint = boldPaint(42f, Color.WHITE).apply { textAlign = Paint.Align.CENTER }
        drawWrappedCenteredText(canvas, data.companyName.uppercase(Locale.US), cx, 326f, w - 160f, firmPaint, 50f)

        val tagPaint = regularPaint(26f, 0xFFDBEAFE.toInt()).apply { textAlign = Paint.Align.CENTER }
        drawWrappedCenteredText(canvas, data.tagline, cx, 434f, w - 160f, tagPaint, 34f)

        // Highlighted Items pills
        var y = 550f
        if (data.ownerName.isNotBlank()) {
            val ownPaint = boldPaint(40f, 0xFF0F172A.toInt()).apply { textAlign = Paint.Align.CENTER }
            drawFittedCenteredText(canvas, data.ownerName, cx, y, w - 140f, ownPaint)
            y += 46f
        }
        canvas.drawLine(96f, y, w - 96f, y, paintStroke(0xFFE2E8F0.toInt(), 3f))
        y += 58f

        // Real items list
        val items = data.featuredItems.take(3)
        if (items.isNotEmpty()) {
            canvas.drawText("WE DEAL IN", 86f, y, boldPaint(23f, 0xFF2563EB.toInt()))
            y += 44f
            for (item in items) {
                drawCheckCircle(canvas, 102f, y - 9f, 14f, 0xFF2563EB.toInt())
                drawFittedText(canvas, item, 134f, y, w - 220f, boldPaint(30f, 0xFF1E293B.toInt()))
                y += 52f
            }
            y += 18f
            canvas.drawLine(96f, y, w - 96f, y, paintStroke(0xFFE2E8F0.toInt(), 3f))
            y += 62f
        }

        drawCleanContactList(canvas, data, 86f, y, w - 172f, 0xFF2563EB.toInt(), 0xFF1E293B.toInt(), 68f, labelColW = 140f)
    }

    // 8. Warm Orange & White: Crisp white card with warm orange corner accent & clean bill/trade emblem
    private fun drawWarmOrangeWhite(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        fillBg(canvas, w, h, Color.WHITE)

        // Warm orange top-right diagonal corner accent
        val cornerPath = Path().apply {
            moveTo(w - 310f, 0f)
            lineTo(w, 0f)
            lineTo(w, 290f)
            close()
        }
        canvas.drawPath(cornerPath, paintFill(0xFFEA580C.toInt()))
        val softCornerPath = Path().apply {
            moveTo(w - 360f, 0f)
            lineTo(w - 310f, 0f)
            lineTo(w, 290f)
            lineTo(w, 340f)
            close()
        }
        canvas.drawPath(softCornerPath, paintFill(0xFFFED7AA.toInt()))
        canvas.drawRect(0f, h - 20f, w, h, paintFill(0xFFEA580C.toInt()))
        drawSubtleBorder(canvas, w, h)

        val x = 76f
        val startX = if (logo != null) {
            drawFramedLogo(canvas, logo, RectF(x, 66f, x + 116f, 182f), 0xFFFED7AA.toInt())
            x + 144f
        } else {
            drawMinimalDocBadge(canvas, RectF(x, 66f, x + 108f, 174f), 0xFFFFF7ED.toInt(), 0xFFEA580C.toInt())
            x + 136f
        }

        drawFittedText(canvas, data.companyName.uppercase(Locale.US), startX, 120f, w - startX - 240f, boldPaint(46f, 0xFF1C1917.toInt()))
        drawFittedText(canvas, data.tagline, startX, 170f, w - startX - 220f, regularPaint(27f, 0xFFEA580C.toInt()))

        canvas.drawLine(x, 224f, w - 180f, 224f, paintStroke(0xFFFED7AA.toInt(), 3f))

        var y = 296f
        if (data.ownerName.isNotBlank()) {
            drawFittedText(canvas, data.ownerName, x, y, w - x - 80f, boldPaint(38f, 0xFF292524.toInt()))
            y += 66f
        }
        drawCleanContactList(canvas, data, x, y, w - x - 80f, 0xFFEA580C.toInt(), 0xFF292524.toInt(), 64f)
    }

    // 9. Icon Row Business Card: Clean white card with Shop, Wholesale, Transport, Services icon row at bottom
    private fun drawIconRowBusiness(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        fillBg(canvas, w, h, Color.WHITE)
        drawSubtleBorder(canvas, w, h)

        val x = 76f
        val titleMaxW = if (logo != null) {
            drawFramedLogo(canvas, logo, RectF(w - 216f, 58f, w - 76f, 198f), 0xFFE2E8F0.toInt())
            w - x - 250f
        } else {
            w - x - 76f
        }

        drawFittedText(canvas, data.companyName.uppercase(Locale.US), x, 118f, titleMaxW, boldPaint(48f, 0xFF0F294A.toInt()))
        drawFittedText(canvas, data.tagline, x, 168f, titleMaxW, regularPaint(26f, 0xFF0284C7.toInt()))
        if (data.ownerName.isNotBlank()) {
            drawFittedText(canvas, data.ownerName, x, 224f, titleMaxW, boldPaint(34f, 0xFF334155.toInt()))
        }

        canvas.drawLine(x, 260f, w - 76f, 260f, paintStroke(0xFFE2E8F0.toInt(), 3f))
        drawCleanContactList(canvas, data, x, 326f, w - x - 76f, 0xFF0F294A.toInt(), 0xFF334155.toInt(), 60f)

        // Bottom clean 4-category icon bar (Shop, Wholesale, Transport, Services)
        val barTop = h - 160f
        canvas.drawRect(0f, barTop, w, h, paintFill(0xFFF8FAFC.toInt()))
        canvas.drawLine(0f, barTop, w, barTop, paintStroke(0xFFE2E8F0.toInt(), 3f))

        val categories = BusinessCardCategory.entries
        val slotW = w / categories.size.toFloat()
        categories.forEachIndexed { idx, cat ->
            val cx = slotW * idx + slotW / 2f
            val active = data.activeCategories.contains(cat)
            val tint = if (active) 0xFF0F294A.toInt() else 0xFF94A3B8.toInt()
            val badgeBg = if (active) 0xFFE0F2FE.toInt() else 0xFFF1F5F9.toInt()
            canvas.drawCircle(cx, barTop + 56f, 34f, paintFill(badgeBg))
            drawCategoryIcon(canvas, cat, cx, barTop + 56f, tint)
            val lbl = boldPaint(23f, tint).apply { textAlign = Paint.Align.CENTER }
            canvas.drawText(cat.label, cx, barTop + 126f, lbl)
        }
    }

    // 10. Soft Gray & Teal: Minimal light gray & teal palette with clean document badge
    private fun drawSoftGrayTeal(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        fillBg(canvas, w, h, 0xFFF3F4F6.toInt())
        // Inner crisp white floating sheet
        val cardRect = RectF(34f, 34f, w - 34f, h - 34f)
        canvas.drawRoundRect(cardRect, 24f, 24f, paintFill(Color.WHITE))
        canvas.drawRoundRect(cardRect, 24f, 24f, paintStroke(0xFFD1D5DB.toInt(), 2.5f))

        // Teal left pill bar inside floating card
        canvas.drawRoundRect(RectF(66f, 76f, 84f, h - 76f), 9f, 9f, paintFill(0xFF0D9488.toInt()))

        val x = 122f
        if (logo != null) {
            drawFramedLogo(canvas, logo, RectF(w - 230f, 76f, w - 82f, 224f), 0xFF99F6E4.toInt())
        } else {
            drawMinimalDocBadge(canvas, RectF(w - 208f, 80f, w - 82f, 206f), 0xFFF0FDFA.toInt(), 0xFF0D9488.toInt())
        }

        val titleW = w - x - 260f
        drawFittedText(canvas, data.companyName.uppercase(Locale.US), x, 134f, titleW, boldPaint(46f, 0xFF111827.toInt()))
        drawFittedText(canvas, data.tagline, x, 184f, titleW, regularPaint(27f, 0xFF0D9488.toInt()))

        canvas.drawLine(x, 232f, w - 82f, 232f, paintStroke(0xFFE5E7EB.toInt(), 3f))

        var y = 304f
        if (data.ownerName.isNotBlank()) {
            drawFittedText(canvas, data.ownerName, x, y, w - x - 82f, boldPaint(38f, 0xFF1F2937.toInt()))
            y += 66f
        }
        drawCleanContactList(canvas, data, x, y, w - x - 82f, 0xFF0D9488.toInt(), 0xFF374151.toInt(), 64f)
    }

    // --- CLEAN SHARED DRAWING HELPERS (NO GST TEXT, FULL WRAPPED ADDRESS) ---

    private fun drawCleanContactList(
        canvas: Canvas,
        data: VisitingCardData,
        startX: Float,
        startY: Float,
        maxW: Float,
        labelColor: Int,
        valueColor: Int,
        lineSpacing: Float,
        labelColW: Float = 148f,
    ) {
        val labelPaint = boldPaint(26f, labelColor)
        val valuePaint = regularPaint(27f, valueColor)
        var y = startY
        val rows = buildList {
            if (data.mobile.isNotBlank()) add("Phone:" to data.mobile)
            if (data.email.isNotBlank()) add("Email:" to data.email)
            if (data.fullAddress.isNotBlank()) add("Address:" to data.fullAddress)
        }
        for ((label, value) in rows) {
            canvas.drawText(label, startX, y, labelPaint)
            val maxLines = if (label == "Address:") 3 else 1
            val lines = wrapText(value, valuePaint, maxW - labelColW).take(maxLines)
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, startX + labelColW, y + (idx * 36f), valuePaint)
            }
            y += lineSpacing + ((lines.size - 1).coerceAtLeast(0) * 34f)
        }
    }

    private fun drawMinimalDocBadge(canvas: Canvas, rect: RectF, bgColor: Int, strokeColor: Int) {
        canvas.drawRoundRect(rect, 22f, 22f, paintFill(bgColor))
        val p = paintStroke(strokeColor, 5f).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val padX = rect.width() * 0.28f
        val padY = rect.height() * 0.22f
        val doc = RectF(rect.left + padX, rect.top + padY, rect.right - padX, rect.bottom - padY)
        canvas.drawRoundRect(doc, 8f, 8f, p)
        val lx1 = doc.left + doc.width() * 0.22f
        val lx2 = doc.right - doc.width() * 0.22f
        canvas.drawLine(lx1, doc.top + doc.height() * 0.34f, lx2, doc.top + doc.height() * 0.34f, p)
        canvas.drawLine(lx1, doc.top + doc.height() * 0.56f, lx2, doc.top + doc.height() * 0.56f, p)
        canvas.drawLine(lx1, doc.top + doc.height() * 0.76f, doc.centerX() + 4f, doc.top + doc.height() * 0.76f, p)
    }

    private fun drawCheckCircle(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        canvas.drawCircle(cx, cy, r, paintFill(color))
        val p = paintStroke(Color.WHITE, 4f).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val path = Path().apply {
            moveTo(cx - r * 0.42f, cy + r * 0.02f)
            lineTo(cx - r * 0.10f, cy + r * 0.35f)
            lineTo(cx + r * 0.45f, cy - r * 0.30f)
        }
        canvas.drawPath(path, p)
    }

    private fun drawCategoryIcon(canvas: Canvas, cat: BusinessCardCategory, cx: Float, cy: Float, color: Int) {
        val p = paintStroke(color, 3.8f).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        when (cat) {
            BusinessCardCategory.SHOP -> {
                canvas.drawRect(cx - 14f, cy - 2f, cx + 14f, cy + 14f, p)
                canvas.drawLine(cx - 18f, cy - 2f, cx + 18f, cy - 2f, p)
                canvas.drawLine(cx - 18f, cy - 2f, cx - 12f, cy - 13f, p)
                canvas.drawLine(cx + 18f, cy - 2f, cx + 12f, cy - 13f, p)
                canvas.drawLine(cx - 12f, cy - 13f, cx + 12f, cy - 13f, p)
            }
            BusinessCardCategory.WHOLESALE -> {
                canvas.drawRect(cx - 15f, cy - 12f, cx + 15f, cy + 13f, p)
                canvas.drawLine(cx - 15f, cy - 3f, cx + 15f, cy - 3f, p)
                canvas.drawLine(cx, cy - 12f, cx, cy - 3f, p)
            }
            BusinessCardCategory.TRANSPORT -> {
                canvas.drawRect(cx - 18f, cy - 11f, cx + 4f, cy + 8f, p)
                canvas.drawRect(cx + 4f, cy - 4f, cx + 18f, cy + 8f, p)
                canvas.drawCircle(cx - 10f, cy + 12f, 4.5f, p)
                canvas.drawCircle(cx + 11f, cy + 12f, 4.5f, p)
            }
            BusinessCardCategory.SERVICES -> {
                canvas.drawCircle(cx, cy, 13f, p)
                canvas.drawLine(cx - 5f, cy, cx - 1f, cy + 5f, p)
                canvas.drawLine(cx - 1f, cy + 5f, cx + 7f, cy - 5f, p)
            }
        }
    }

    private fun drawFramedLogo(canvas: Canvas, logo: Bitmap, rect: RectF, borderColor: Int) {
        canvas.drawRoundRect(rect, 18f, 18f, paintFill(Color.WHITE))
        val inset = 8f
        val dst = RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
        canvas.drawBitmap(logo, Rect(0, 0, logo.width, logo.height), dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        canvas.drawRoundRect(rect, 18f, 18f, paintStroke(borderColor, 3.5f))
    }

    private fun fillBg(canvas: Canvas, w: Float, h: Float, color: Int) {
        canvas.drawRect(0f, 0f, w, h, paintFill(color))
    }

    private fun drawSubtleBorder(canvas: Canvas, w: Float, h: Float) {
        canvas.drawRect(1f, 1f, w - 1f, h - 1f, paintStroke(0xFFE2E8F0.toInt(), 3f))
    }

    private fun paintFill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        this.style = Paint.Style.FILL
    }

    private fun paintStroke(color: Int, strokeW: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        this.style = Paint.Style.STROKE
        this.strokeWidth = strokeW
    }

    private fun boldPaint(size: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.textSize = size
        this.color = color
        this.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun regularPaint(size: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.textSize = size
        this.color = color
        this.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }

    private fun drawFittedText(canvas: Canvas, text: String, x: Float, y: Float, maxW: Float, paint: Paint) {
        if (text.isBlank()) return
        val p = Paint(paint)
        while (p.measureText(text) > maxW && p.textSize > 20f) p.textSize -= 2f
        val out = if (p.measureText(text) > maxW) {
            var cut = text
            while (cut.length > 4 && p.measureText("$cut...") > maxW) cut = cut.dropLast(1)
            "$cut..."
        } else {
            text
        }
        canvas.drawText(out, x, y, p)
    }

    private fun drawFittedCenteredText(canvas: Canvas, text: String, cx: Float, y: Float, maxW: Float, paint: Paint) {
        drawFittedText(canvas, text, cx, y, maxW, paint)
    }

    private fun drawWrappedCenteredText(
        canvas: Canvas,
        text: String,
        cx: Float,
        startY: Float,
        maxW: Float,
        paint: Paint,
        lineH: Float,
    ) {
        wrapText(text, paint, maxW).take(3).forEachIndexed { idx, line ->
            canvas.drawText(line, cx, startY + idx * lineH, paint)
        }
    }

    private fun wrapText(text: String, paint: Paint, maxW: Float): List<String> {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        val lines = mutableListOf<String>()
        var cur = words.first()
        for (word in words.drop(1)) {
            val cand = "$cur $word"
            if (paint.measureText(cand) <= maxW) {
                cur = cand
            } else {
                lines.add(cur)
                cur = word
            }
        }
        lines.add(cur)
        return lines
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

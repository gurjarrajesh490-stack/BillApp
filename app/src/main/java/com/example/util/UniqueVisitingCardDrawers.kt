package com.example.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * Bespoke designer visiting card renderers inspired by modern geometric,
 * luxury gold-charcoal, and cyan-peak studio templates. Zero GST clutter;
 * highlights the business's real sold items and clean vector iconography.
 */
object UniqueVisitingCardDrawers {

    // 1. Hexa Orange & Jet Black — 3D isometric hexagon pattern split orange top / jet black bottom
    fun drawHexaOrangeBlack(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        val splitY = h * 0.48f

        // Top vibrant orange half + subtle 3D hexagon pattern
        canvas.drawRect(0f, 0f, w, splitY, fill(0xFFF58A1F.toInt()))
        drawHexagonGrid(
            canvas = canvas,
            clipRect = RectF(0f, 0f, w, splitY),
            radius = 52f,
            strokeColor = 0x26A84E00,
            shadeColor = 0x16FFFFFF,
            darkShadeColor = 0x18B45309,
        )

        // Bottom matte jet black half + subtle 3D dark cube/hexagon pattern
        canvas.drawRect(0f, splitY, w, h, fill(0xFF0C0E11.toInt()))
        drawHexagonGrid(
            canvas = canvas,
            clipRect = RectF(0f, splitY, w, h),
            radius = 52f,
            strokeColor = 0x22FFFFFF,
            shadeColor = 0x10FFFFFF,
            darkShadeColor = 0x35000000,
        )

        val cx = w / 2f
        val emblemCy = splitY - 120f

        // Center geometric diamond mark (or crisp diamond/rounded logo badge)
        if (logo != null) {
            val box = RectF(cx - 86f, emblemCy - 86f, cx + 86f, emblemCy + 86f)
            canvas.drawRoundRect(box, 26f, 26f, fill(Color.WHITE))
            val dst = RectF(box.left + 10f, box.top + 10f, box.right - 10f, box.bottom - 10f)
            canvas.drawBitmap(logo, Rect(0, 0, logo.width, logo.height), dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            canvas.drawRoundRect(box, 26f, 26f, stroke(0xFF0C0E11.toInt(), 5f))
        } else {
            drawSignatureDiamondMark(canvas, cx, emblemCy, 92f)
        }

        // Bold Company Name & Items Tagline centered in dark half
        val firmPaint = bold(52f, Color.WHITE).apply { textAlign = Paint.Align.CENTER }
        drawFittedCentered(canvas, data.companyName.uppercase(Locale.US), cx, splitY + 84f, w - 140f, firmPaint)

        val tagPaint = regular(28f, 0xFFE5E7EB.toInt()).apply { textAlign = Paint.Align.CENTER }
        drawFittedCentered(canvas, data.tagline, cx, splitY + 138f, w - 160f, tagPaint)

        // Owner & Address clean centered line
        val ownerAndCity = listOfNotNull(
            data.ownerName.takeIf { it.isNotBlank() },
            data.fullAddress.takeIf { it.isNotBlank() },
        ).joinToString("  •  ")
        if (ownerAndCity.isNotBlank()) {
            val subPaint = regular(24f, 0xFF9CA3AF.toInt()).apply { textAlign = Paint.Align.CENTER }
            drawFittedCentered(canvas, ownerAndCity, cx, splitY + 206f, w - 140f, subPaint)
        }

        // Signature bottom orange hairline with center contact badge
        val footerY = h - 78f
        val contactText = listOfNotNull(
            data.mobile.takeIf { it.isNotBlank() },
            data.email.takeIf { it.isNotBlank() },
        ).joinToString("   |   ").ifBlank { data.companyName }
        val contactPaint = regular(27f, 0xFFF8FAFC.toInt())
        val textW = contactPaint.measureText(contactText).coerceAtMost(w - 360f)
        val totalCenterW = textW + 64f
        val leftLineEnd = (cx - totalCenterW / 2f - 28f).coerceAtLeast(56f)
        val rightLineStart = (cx + totalCenterW / 2f + 28f).coerceAtMost(w - 56f)

        val orangeLine = stroke(0xFFF58A1F.toInt(), 4f)
        canvas.drawLine(0f, footerY, leftLineEnd, footerY, orangeLine)
        canvas.drawLine(rightLineStart, footerY, w, footerY, orangeLine)

        // Orange circular icon + centered contact text
        val badgeCx = cx - totalCenterW / 2f + 22f
        canvas.drawCircle(badgeCx, footerY, 22f, fill(0xFFF58A1F.toInt()))
        drawPhoneLineIcon(canvas, badgeCx, footerY, 12f, Color.WHITE)
        drawFittedLeft(canvas, contactText, badgeCx + 36f, footerY + 10f, textW + 8f, contactPaint)
    }

    // 2. Luxury White, Gold & Charcoal — Off-white matte card, gold & charcoal bottom bar, gold outline icons
    fun drawLuxuryGoldCharcoal(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        // Warm off-white luxury matte card stock
        canvas.drawRect(0f, 0f, w, h, fill(0xFFFAF9F6.toInt()))
        canvas.drawRect(1f, 1f, w - 1f, h - 1f, stroke(0xFFE7E5E4.toInt(), 3f))

        // Bottom signature two-tone ribbon (34% metallic gold + crisp gap + 66% dark charcoal)
        val barTop = h - 98f
        val barBottom = h - 36f
        val splitX = w * 0.35f
        canvas.drawRect(0f, barTop, splitX - 10f, barBottom, fill(0xFFC59B38.toInt()))
        canvas.drawRect(splitX + 10f, barTop, w, barBottom, fill(0xFF2D333B.toInt()))

        // Left Brand Column (centered neatly inside left 35%)
        val leftCx = splitX * 0.50f
        if (logo != null) {
            val box = RectF(leftCx - 82f, 132f, leftCx + 82f, 296f)
            canvas.drawRoundRect(box, 20f, 20f, fill(Color.WHITE))
            val dst = RectF(box.left + 8f, box.top + 8f, box.right - 8f, box.bottom - 8f)
            canvas.drawBitmap(logo, Rect(0, 0, logo.width, logo.height), dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            canvas.drawRoundRect(box, 20f, 20f, stroke(0xFFC59B38.toInt(), 3f))
        } else {
            drawGoldGeometricMonogram(canvas, leftCx, 212f, 64f, 0xFFC59B38.toInt())
        }

        val leftFirmPaint = bold(40f, 0xFF2D333B.toInt()).apply { textAlign = Paint.Align.CENTER }
        drawWrappedCentered(canvas, data.companyName, leftCx, 374f, splitX - 56f, leftFirmPaint, 48f)

        // Subtle vertical divider hairline
        canvas.drawLine(splitX + 16f, 118f, splitX + 16f, barTop - 52f, stroke(0xFFE5E0D5.toInt(), 2.5f))

        // Right Executive Details Column
        val rx = splitX + 68f
        val rMaxW = w - rx - 64f
        val headingName = data.ownerName.ifBlank { data.companyName }
        drawFittedLeft(canvas, headingName, rx, 174f, rMaxW, bold(46f, 0xFF2D333B.toInt()))

        // Elegant spaced gold subtitle (shows real items/work without GST)
        val goldSubtitle = data.tagline.uppercase(Locale.US)
        val goldSubPaint = regular(24f, 0xFFB88E2E.toInt()).apply { letterSpacing = 0.08f }
        drawFittedLeft(canvas, goldSubtitle, rx, 224f, rMaxW, goldSubPaint)

        // Crisp minimalist gold outline icons + contact details
        var y = 324f
        val iconCx = rx + 20f
        val textX = rx + 66f
        val textMaxW = w - textX - 64f
        val valPaint = regular(27f, 0xFF374151.toInt())
        val goldTint = 0xFFC59B38.toInt()

        if (data.fullAddress.isNotBlank()) {
            drawPinLineIcon(canvas, iconCx, y - 8f, 17f, goldTint)
            val lines = wrap(data.fullAddress, valPaint, textMaxW).take(2)
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, textX, y + idx * 36f, valPaint)
            }
            y += if (lines.size > 1) 96f else 70f
        }

        if (data.mobile.isNotBlank()) {
            drawPhoneLineIcon(canvas, iconCx, y - 9f, 15f, goldTint)
            drawFittedLeft(canvas, data.mobile, textX, y, textMaxW, valPaint)
            y += 70f
        }

        if (data.email.isNotBlank()) {
            drawMailLineIcon(canvas, iconCx, y - 9f, 16f, goldTint)
            drawFittedLeft(canvas, data.email, textX, y, textMaxW, valPaint)
            y += 70f
        }

        val itemsLine = data.featuredItems.take(3).joinToString(" • ")
        if (itemsLine.isNotBlank() && y < barTop - 24f) {
            drawBoxLineIcon(canvas, iconCx, y - 9f, 15f, goldTint)
            drawFittedLeft(canvas, itemsLine, textX, y, textMaxW, valPaint)
        }
    }

    // 3. Geometric Cyan Peak & Navy — Crisp white card, two-tone name, cyan square icon badges, angled navy bar + cyan mountain peaks
    fun drawGeometricCyanPeak(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        canvas.drawRect(0f, 0f, w, h, fill(Color.WHITE))
        canvas.drawRect(1f, 1f, w - 1f, h - 1f, stroke(0xFFE2E8F0.toInt(), 3f))

        val cyan = 0xFF1CB5E0.toInt()
        val darkNavy = 0xFF141D28.toInt()
        val lineNavy = 0xFF0E4B75.toInt()

        // Bottom-left angled navy trapezoid + top cyan trim
        val cyanTrim = Path().apply {
            moveTo(0f, h - 126f)
            lineTo(w * 0.48f, h - 126f)
            lineTo(w * 0.56f, h)
            lineTo(0f, h)
            close()
        }
        canvas.drawPath(cyanTrim, fill(cyan))
        val navyBar = Path().apply {
            moveTo(0f, h - 108f)
            lineTo(w * 0.472f, h - 108f)
            lineTo(w * 0.542f, h)
            lineTo(0f, h)
            close()
        }
        canvas.drawPath(navyBar, fill(darkNavy))

        // Bottom-right geometric cyan peak + navy outline mountain triangles
        val peakOutlinePaint = stroke(lineNavy, 5f).apply { strokeJoin = Paint.Join.MITER }
        val leftOutlinePeak = Path().apply {
            moveTo(w * 0.58f, h)
            lineTo(w * 0.72f, h - 226f)
            lineTo(w * 0.86f, h)
        }
        canvas.drawPath(leftOutlinePeak, peakOutlinePaint)

        val rightOutlinePeak = Path().apply {
            moveTo(w * 0.72f, h)
            lineTo(w * 0.855f, h - 224f)
            lineTo(w * 0.99f, h - 42f)
        }
        canvas.drawPath(rightOutlinePeak, peakOutlinePaint)

        val solidPeak = Path().apply {
            moveTo(w * 0.625f, h)
            lineTo(w * 0.775f, h - 236f)
            lineTo(w * 0.945f, h)
            close()
        }
        canvas.drawPath(solidPeak, fill(cyan))

        // Left side: Two-tone Owner Name (dark navy + bright cyan last word) + Role/Tagline
        val lx = 76f
        val leftMaxW = w * 0.50f
        val fullTitle = data.ownerName.ifBlank { data.companyName }
        drawTwoToneName(canvas, fullTitle, lx, 140f, leftMaxW, darkNavy, cyan)
        val subText = if (data.ownerName.isNotBlank()) data.featuredItems.take(2).joinToString(" • ").ifBlank { "Business Owner" } else data.tagline
        drawFittedLeft(canvas, subText, lx, 194f, leftMaxW, regular(30f, 0xFF334155.toInt()))

        // Crisp rounded cyan square icon badges + contact lines
        var y = 274f
        val badgeSize = 54f
        val textX = lx + badgeSize + 24f
        val textMaxW = leftMaxW - badgeSize - 24f
        val contactPaint = regular(27f, 0xFF1E293B.toInt())

        if (data.mobile.isNotBlank()) {
            val rect = RectF(lx, y, lx + badgeSize, y + badgeSize)
            canvas.drawRoundRect(rect, 10f, 10f, fill(cyan))
            drawPhoneLineIcon(canvas, rect.centerX(), rect.centerY(), 15f, Color.WHITE)
            drawFittedLeft(canvas, data.mobile, textX, y + 36f, textMaxW, contactPaint)
            y += 96f
        }

        if (data.email.isNotBlank()) {
            val rect = RectF(lx, y, lx + badgeSize, y + badgeSize)
            canvas.drawRoundRect(rect, 10f, 10f, fill(cyan))
            drawMailLineIcon(canvas, rect.centerX(), rect.centerY(), 16f, Color.WHITE)
            drawFittedLeft(canvas, data.email, textX, y + 36f, textMaxW, contactPaint)
            y += 96f
        }

        if (data.fullAddress.isNotBlank()) {
            val rect = RectF(lx, y, lx + badgeSize, y + badgeSize)
            canvas.drawRoundRect(rect, 10f, 10f, fill(cyan))
            drawPinLineIcon(canvas, rect.centerX(), rect.centerY(), 16f, Color.WHITE)
            val lines = wrap(data.fullAddress, contactPaint, textMaxW).take(3)
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, textX, y + 26f + idx * 34f, contactPaint)
            }
        }

        // Right side: Overlapping cyan square logo mark (or Firm Logo) + Bold BRAND NAME + Items/Tagline
        val rcx = w * 0.76f
        if (logo != null) {
            val box = RectF(rcx - 74f, 174f, rcx + 74f, 322f)
            canvas.drawRoundRect(box, 18f, 18f, fill(Color.WHITE))
            val dst = RectF(box.left + 8f, box.top + 8f, box.right - 8f, box.bottom - 8f)
            canvas.drawBitmap(logo, Rect(0, 0, logo.width, logo.height), dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            canvas.drawRoundRect(box, 18f, 18f, stroke(cyan, 4f))
        } else {
            val sqPaint = stroke(cyan, 8f)
            canvas.drawRect(rcx - 52f, 184f, rcx + 22f, 258f, sqPaint)
            canvas.drawRect(rcx - 20f, 216f, rcx + 54f, 290f, sqPaint)
        }

        val brandPaint = bold(42f, darkNavy).apply { textAlign = Paint.Align.CENTER }
        drawWrappedCentered(canvas, data.companyName.uppercase(Locale.US), rcx, 384f, w * 0.42f, brandPaint, 48f)

        val sloganPaint = regular(25f, 0xFF475569.toInt()).apply { textAlign = Paint.Align.CENTER }
        drawWrappedCentered(canvas, data.tagline, rcx, 496f, w * 0.42f, sloganPaint, 34f)
    }

    // 4. Royal Wave Indigo — Sweeping smooth layered bezier waves on right in indigo + gold accent
    fun drawRoyalWaveIndigo(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        canvas.drawRect(0f, 0f, w, h, fill(Color.WHITE))
        canvas.drawRect(1f, 1f, w - 1f, h - 1f, stroke(0xFFE2E8F0.toInt(), 3f))

        // Flowing gold accent wave ribbon behind the indigo wave
        val goldWave = Path().apply {
            moveTo(w * 0.56f, 0f)
            cubicTo(w * 0.48f, h * 0.34f, w * 0.67f, h * 0.66f, w * 0.51f, h)
            lineTo(w, h)
            lineTo(w, 0f)
            close()
        }
        canvas.drawPath(goldWave, fill(0xFFF59E0B.toInt()))

        // Secondary royal violet wave
        val violetWave = Path().apply {
            moveTo(w * 0.59f, 0f)
            cubicTo(w * 0.51f, h * 0.35f, w * 0.70f, h * 0.65f, w * 0.54f, h)
            lineTo(w, h)
            lineTo(w, 0f)
            close()
        }
        canvas.drawPath(violetWave, fill(0xFF4F46E5.toInt()))

        // Deep midnight indigo primary wave
        val indigoWave = Path().apply {
            moveTo(w * 0.625f, 0f)
            cubicTo(w * 0.55f, h * 0.36f, w * 0.73f, h * 0.65f, w * 0.58f, h)
            lineTo(w, h)
            lineTo(w, 0f)
            close()
        }
        canvas.drawPath(indigoWave, fill(0xFF1E1B4B.toInt()))

        // Left pure white executive contact area
        val lx = 74f
        val leftMaxW = w * 0.49f
        val topName = data.ownerName.ifBlank { data.companyName }
        drawFittedLeft(canvas, topName, lx, 140f, leftMaxW, bold(46f, 0xFF1E1B4B.toInt()))
        drawFittedLeft(canvas, data.featuredItems.take(3).joinToString(" • ").ifBlank { data.tagline }, lx, 192f, leftMaxW, regular(26f, 0xFF4F46E5.toInt()))

        canvas.drawRect(lx, 224f, lx + 140f, 232f, fill(0xFFF59E0B.toInt()))

        var y = 304f
        val iconCx = lx + 24f
        val textX = lx + 68f
        val textMaxW = leftMaxW - 68f
        val valPaint = regular(27f, 0xFF1E293B.toInt())

        if (data.mobile.isNotBlank()) {
            canvas.drawCircle(iconCx, y - 8f, 22f, fill(0xFFEEF2FF.toInt()))
            drawPhoneLineIcon(canvas, iconCx, y - 8f, 13f, 0xFF4F46E5.toInt())
            drawFittedLeft(canvas, data.mobile, textX, y, textMaxW, valPaint)
            y += 78f
        }
        if (data.email.isNotBlank()) {
            canvas.drawCircle(iconCx, y - 8f, 22f, fill(0xFFEEF2FF.toInt()))
            drawMailLineIcon(canvas, iconCx, y - 8f, 14f, 0xFF4F46E5.toInt())
            drawFittedLeft(canvas, data.email, textX, y, textMaxW, valPaint)
            y += 78f
        }
        if (data.fullAddress.isNotBlank()) {
            canvas.drawCircle(iconCx, y - 8f, 22f, fill(0xFFEEF2FF.toInt()))
            drawPinLineIcon(canvas, iconCx, y - 8f, 14f, 0xFF4F46E5.toInt())
            val lines = wrap(data.fullAddress, valPaint, textMaxW).take(3)
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, textX, y + idx * 36f, valPaint)
            }
        }

        // Right wave brand showcase
        val rcx = w * 0.81f
        if (logo != null) {
            val box = RectF(rcx - 76f, 150f, rcx + 76f, 302f)
            canvas.drawRoundRect(box, 22f, 22f, fill(Color.WHITE))
            val dst = RectF(box.left + 8f, box.top + 8f, box.right - 8f, box.bottom - 8f)
            canvas.drawBitmap(logo, Rect(0, 0, logo.width, logo.height), dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            canvas.drawRoundRect(box, 22f, 22f, stroke(0xFFF59E0B.toInt(), 4f))
        } else {
            drawGoldGeometricMonogram(canvas, rcx, 226f, 58f, 0xFFF59E0B.toInt())
        }

        val firmPaint = bold(36f, Color.WHITE).apply { textAlign = Paint.Align.CENTER }
        drawWrappedCentered(canvas, data.companyName.uppercase(Locale.US), rcx, 384f, w * 0.34f, firmPaint, 44f)

        val tagPaint = regular(22f, 0xFFC7D2FE.toInt()).apply { textAlign = Paint.Align.CENTER }
        drawWrappedCentered(canvas, data.tagline, rcx, 540f, w * 0.34f, tagPaint, 32f)
    }

    // 5. Midnight Gold Luxury — Matte obsidian dark card with faceted champagne-gold corner polygons & double gold border
    fun drawMidnightGoldLuxury(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        canvas.drawRect(0f, 0f, w, h, fill(0xFF0D1117.toInt()))

        val gold = 0xFFD4AF37.toInt()
        val goldSoft = 0x26D4AF37
        val goldMid = 0x45D4AF37

        // Faceted luxury corner polygons (top-right & bottom-left)
        canvas.drawPath(
            Path().apply {
                moveTo(w - 340f, 0f)
                lineTo(w, 0f)
                lineTo(w, 280f)
                close()
            },
            fill(goldSoft),
        )
        canvas.drawPath(
            Path().apply {
                moveTo(w - 200f, 0f)
                lineTo(w, 0f)
                lineTo(w, 170f)
                close()
            },
            fill(goldMid),
        )
        canvas.drawPath(
            Path().apply {
                moveTo(0f, h - 220f)
                lineTo(250f, h)
                lineTo(0f, h)
                close()
            },
            fill(goldSoft),
        )

        // Double fine gold luxury frame
        canvas.drawRect(28f, 28f, w - 28f, h - 28f, stroke(gold, 3f))
        canvas.drawRect(40f, 40f, w - 40f, h - 40f, stroke(0x55D4AF37, 1.5f))

        // Top brand header row
        val lx = 88f
        val brandStartX = if (logo != null) {
            val box = RectF(lx, 86f, lx + 124f, 210f)
            canvas.drawRoundRect(box, 18f, 18f, fill(Color.WHITE))
            val dst = RectF(box.left + 8f, box.top + 8f, box.right - 8f, box.bottom - 8f)
            canvas.drawBitmap(logo, Rect(0, 0, logo.width, logo.height), dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            canvas.drawRoundRect(box, 18f, 18f, stroke(gold, 3.5f))
            lx + 154f
        } else {
            drawGoldGeometricMonogram(canvas, lx + 56f, 148f, 52f, gold)
            lx + 136f
        }

        drawFittedLeft(canvas, data.companyName.uppercase(Locale.US), brandStartX, 142f, w - brandStartX - 110f, bold(46f, Color.WHITE))
        val tagP = regular(25f, gold).apply { letterSpacing = 0.06f }
        drawFittedLeft(canvas, data.tagline, brandStartX, 194f, w - brandStartX - 110f, tagP)

        // Hairline divider
        canvas.drawLine(lx, 256f, w - 88f, 256f, stroke(0x55D4AF37, 2f))

        // Bottom two-column executive contact block
        var y = 334f
        if (data.ownerName.isNotBlank()) {
            drawFittedLeft(canvas, data.ownerName, lx, y, w - 176f, bold(40f, 0xFFF8FAFC.toInt()))
            y += 70f
        }

        val iconCx = lx + 18f
        val textX = lx + 64f
        val maxW = w - textX - 92f
        val valPaint = regular(27f, 0xFFE2E8F0.toInt())

        if (data.mobile.isNotBlank()) {
            drawPhoneLineIcon(canvas, iconCx, y - 9f, 14f, gold)
            drawFittedLeft(canvas, data.mobile, textX, y, maxW, valPaint)
            y += 66f
        }
        if (data.email.isNotBlank()) {
            drawMailLineIcon(canvas, iconCx, y - 9f, 15f, gold)
            drawFittedLeft(canvas, data.email, textX, y, maxW, valPaint)
            y += 66f
        }
        if (data.fullAddress.isNotBlank()) {
            drawPinLineIcon(canvas, iconCx, y - 9f, 15f, gold)
            val lines = wrap(data.fullAddress, valPaint, maxW).take(2)
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, textX, y + idx * 36f, valPaint)
            }
        }
    }

    // 6. Crimson Diagonal Pro — Architectural angled charcoal left slab + sharp crimson slash + pure white right panel
    fun drawCrimsonDiagonalPro(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        canvas.drawRect(0f, 0f, w, h, fill(Color.WHITE))
        canvas.drawRect(1f, 1f, w - 1f, h - 1f, stroke(0xFFE4E4E7.toInt(), 3f))

        val charcoal = 0xFF18181B.toInt()
        val crimson = 0xFFDC2626.toInt()
        val softRed = 0xFFFCA5A5.toInt()

        // Crimson slash layer
        canvas.drawPath(
            Path().apply {
                moveTo(0f, 0f)
                lineTo(w * 0.45f, 0f)
                lineTo(w * 0.35f, h)
                lineTo(0f, h)
                close()
            },
            fill(crimson),
        )
        // Soft red thin secondary angle accent
        canvas.drawPath(
            Path().apply {
                moveTo(w * 0.45f, 0f)
                lineTo(w * 0.468f, 0f)
                lineTo(w * 0.368f, h)
                lineTo(w * 0.35f, h)
                close()
            },
            fill(softRed),
        )
        // Primary deep charcoal left slab
        canvas.drawPath(
            Path().apply {
                moveTo(0f, 0f)
                lineTo(w * 0.42f, 0f)
                lineTo(w * 0.32f, h)
                lineTo(0f, h)
                close()
            },
            fill(charcoal),
        )

        // Left dark brand area
        val lcx = w * 0.185f
        if (logo != null) {
            val box = RectF(lcx - 76f, 134f, lcx + 76f, 286f)
            canvas.drawRoundRect(box, 20f, 20f, fill(Color.WHITE))
            val dst = RectF(box.left + 8f, box.top + 8f, box.right - 8f, box.bottom - 8f)
            canvas.drawBitmap(logo, Rect(0, 0, logo.width, logo.height), dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            canvas.drawRoundRect(box, 20f, 20f, stroke(crimson, 4f))
        } else {
            drawSignatureDiamondMark(canvas, lcx, 212f, 66f)
        }

        val firmPaint = bold(36f, Color.WHITE).apply { textAlign = Paint.Align.CENTER }
        drawWrappedCentered(canvas, data.companyName.uppercase(Locale.US), lcx, 376f, w * 0.30f, firmPaint, 44f)

        // Right pure white high-contrast executive info
        val rx = w * 0.49f
        val rMaxW = w - rx - 60f
        val topName = data.ownerName.ifBlank { data.companyName }
        drawTwoToneName(canvas, topName, rx, 152f, rMaxW, charcoal, crimson)
        drawFittedLeft(canvas, data.tagline, rx, 206f, rMaxW, regular(26f, 0xFF52525B.toInt()))

        canvas.drawRect(rx, 240f, rx + 136f, 248f, fill(crimson))

        var y = 324f
        val badge = 50f
        val textX = rx + badge + 22f
        val textMaxW = rMaxW - badge - 22f
        val valPaint = regular(27f, 0xFF18181B.toInt())

        if (data.mobile.isNotBlank()) {
            val rect = RectF(rx, y - 34f, rx + badge, y + 16f)
            canvas.drawRoundRect(rect, 10f, 10f, fill(crimson))
            drawPhoneLineIcon(canvas, rect.centerX(), rect.centerY(), 14f, Color.WHITE)
            drawFittedLeft(canvas, data.mobile, textX, y, textMaxW, valPaint)
            y += 92f
        }
        if (data.email.isNotBlank()) {
            val rect = RectF(rx, y - 34f, rx + badge, y + 16f)
            canvas.drawRoundRect(rect, 10f, 10f, fill(charcoal))
            drawMailLineIcon(canvas, rect.centerX(), rect.centerY(), 14f, Color.WHITE)
            drawFittedLeft(canvas, data.email, textX, y, textMaxW, valPaint)
            y += 92f
        }
        if (data.fullAddress.isNotBlank()) {
            val rect = RectF(rx, y - 34f, rx + badge, y + 16f)
            canvas.drawRoundRect(rect, 10f, 10f, fill(charcoal))
            drawPinLineIcon(canvas, rect.centerX(), rect.centerY(), 15f, Color.WHITE)
            val lines = wrap(data.fullAddress, valPaint, textMaxW).take(3)
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, textX, y - 4f + idx * 35f, valPaint)
            }
        }
    }

    // --- GEOMETRIC PATTERN & VECTOR ICON HELPERS ---

    private fun drawHexagonGrid(
        canvas: Canvas,
        clipRect: RectF,
        radius: Float,
        strokeColor: Int,
        shadeColor: Int,
        darkShadeColor: Int,
    ) {
        canvas.save()
        canvas.clipRect(clipRect)
        val hexStroke = stroke(strokeColor, 1.8f)
        val lightFace = fill(shadeColor)
        val darkFace = fill(darkShadeColor)

        val dx = (radius * 1.732f)
        val dy = radius * 1.5f
        var row = -1
        var y = clipRect.top - radius
        while (y < clipRect.bottom + radius * 2) {
            val xOffset = if (row % 2 == 0) 0f else dx / 2f
            var x = clipRect.left - dx + xOffset
            while (x < clipRect.right + dx) {
                // 3 isometric cube faces inside each hexagon for authentic 3D texture
                val topFace = Path().apply {
                    moveTo(x, y)
                    lineTo(x + dx / 2f, y - radius / 2f)
                    lineTo(x, y - radius)
                    lineTo(x - dx / 2f, y - radius / 2f)
                    close()
                }
                val rightFace = Path().apply {
                    moveTo(x, y)
                    lineTo(x + dx / 2f, y - radius / 2f)
                    lineTo(x + dx / 2f, y + radius / 2f)
                    lineTo(x, y + radius)
                    close()
                }
                canvas.drawPath(topFace, lightFace)
                canvas.drawPath(rightFace, darkFace)

                val hex = Path()
                for (i in 0 until 6) {
                    val angle = Math.toRadians((60 * i - 30).toDouble())
                    val px = x + radius * cos(angle).toFloat()
                    val py = y + radius * sin(angle).toFloat()
                    if (i == 0) hex.moveTo(px, py) else hex.lineTo(px, py)
                }
                hex.close()
                canvas.drawPath(hex, hexStroke)
                x += dx
            }
            y += dy
            row++
        }
        canvas.restore()
    }

    private fun drawSignatureDiamondMark(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val inner = r * 0.48f
        // Top-left white ribbon
        canvas.drawPath(
            Path().apply {
                moveTo(cx, cy - r)
                lineTo(cx - r, cy)
                lineTo(cx - inner, cy + inner * 0.45f)
                lineTo(cx, cy - inner)
                close()
            },
            fill(Color.WHITE),
        )
        // Top-right black ribbon
        canvas.drawPath(
            Path().apply {
                moveTo(cx, cy - r)
                lineTo(cx + r, cy)
                lineTo(cx + inner, cy + inner * 0.45f)
                lineTo(cx, cy - inner)
                close()
            },
            fill(0xFF0C0E11.toInt()),
        )
        // Bottom-left black ribbon
        canvas.drawPath(
            Path().apply {
                moveTo(cx - r * 0.72f, cy + r * 0.28f)
                lineTo(cx - r * 0.22f, cy + r * 0.78f)
                lineTo(cx, cy + inner * 0.85f)
                lineTo(cx - inner, cy)
                close()
            },
            fill(0xFF0C0E11.toInt()),
        )
        // Bottom-right white ribbon
        canvas.drawPath(
            Path().apply {
                moveTo(cx + r * 0.72f, cy + r * 0.28f)
                lineTo(cx + r * 0.22f, cy + r * 0.78f)
                lineTo(cx, cy + inner * 0.85f)
                lineTo(cx + inner, cy)
                close()
            },
            fill(Color.WHITE),
        )
    }

    private fun drawGoldGeometricMonogram(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        val p = stroke(color, 4.5f).apply { strokeJoin = Paint.Join.MITER }
        val leftRibbon = Path().apply {
            moveTo(cx - r * 0.65f, cy - r * 0.55f)
            lineTo(cx + r * 0.10f, cy - r * 0.10f)
            lineTo(cx + r * 0.10f, cy + r * 0.65f)
            lineTo(cx - r * 0.45f, cy + r * 0.20f)
            close()
        }
        val rightRibbon = Path().apply {
            moveTo(cx - r * 0.10f, cy - r * 0.65f)
            lineTo(cx + r * 0.65f, cy - r * 0.15f)
            lineTo(cx + r * 0.45f, cy + r * 0.35f)
            lineTo(cx - r * 0.10f, cy - r * 0.05f)
            close()
        }
        canvas.drawPath(leftRibbon, p)
        canvas.drawPath(rightRibbon, p)
    }

    private fun drawTwoToneName(
        canvas: Canvas,
        fullName: String,
        x: Float,
        y: Float,
        maxW: Float,
        primaryColor: Int,
        accentColor: Int,
    ) {
        val words = fullName.trim().uppercase(Locale.US).split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size <= 1) {
            drawFittedLeft(canvas, fullName.uppercase(Locale.US), x, y, maxW, bold(46f, primaryColor))
            return
        }
        val firstPart = words.dropLast(1).joinToString(" ") + " "
        val lastPart = words.last()
        var size = 46f
        val p1 = bold(size, primaryColor)
        val p2 = bold(size, accentColor)
        while ((p1.measureText(firstPart) + p2.measureText(lastPart)) > maxW && size > 24f) {
            size -= 2f
            p1.textSize = size
            p2.textSize = size
        }
        canvas.drawText(firstPart, x, y, p1)
        canvas.drawText(lastPart, x + p1.measureText(firstPart), y, p2)
    }

    private fun drawPhoneLineIcon(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        val p = stroke(color, 3.4f).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val path = Path().apply {
            moveTo(cx - r * 0.65f, cy - r * 0.70f)
            lineTo(cx - r * 0.25f, cy - r * 0.75f)
            lineTo(cx - r * 0.10f, cy - r * 0.25f)
            lineTo(cx - r * 0.35f, cy - r * 0.05f)
            quadTo(cx - r * 0.05f, cy + r * 0.35f, cx + r * 0.25f, cy + r * 0.45f)
            lineTo(cx + r * 0.45f, cy + r * 0.20f)
            lineTo(cx + r * 0.80f, cy + r * 0.38f)
            lineTo(cx + r * 0.70f, cy + r * 0.78f)
            quadTo(cx - r * 0.55f, cy + r * 0.65f, cx - r * 0.65f, cy - r * 0.70f)
        }
        canvas.drawPath(path, p)
    }

    private fun drawMailLineIcon(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        val p = stroke(color, 3.2f).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val rect = RectF(cx - r, cy - r * 0.72f, cx + r, cy + r * 0.72f)
        canvas.drawRoundRect(rect, 3f, 3f, p)
        canvas.drawLine(rect.left + 2f, rect.top + 2f, cx, cy + r * 0.12f, p)
        canvas.drawLine(rect.right - 2f, rect.top + 2f, cx, cy + r * 0.12f, p)
    }

    private fun drawPinLineIcon(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        val p = stroke(color, 3.2f).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        canvas.drawCircle(cx, cy - r * 0.25f, r * 0.24f, p)
        val path = Path().apply {
            moveTo(cx, cy + r * 0.92f)
            quadTo(cx - r * 0.75f, cy + r * 0.10f, cx - r * 0.68f, cy - r * 0.28f)
            quadTo(cx - r * 0.62f, cy - r * 0.92f, cx, cy - r * 0.92f)
            quadTo(cx + r * 0.62f, cy - r * 0.92f, cx + r * 0.68f, cy - r * 0.28f)
            quadTo(cx + r * 0.75f, cy + r * 0.10f, cx, cy + r * 0.92f)
        }
        canvas.drawPath(path, p)
    }

    private fun drawBoxLineIcon(canvas: Canvas, cx: Float, cy: Float, r: Float, color: Int) {
        val p = stroke(color, 3.2f).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        canvas.drawRoundRect(RectF(cx - r * 0.85f, cy - r * 0.75f, cx + r * 0.85f, cy + r * 0.80f), 3f, 3f, p)
        canvas.drawLine(cx - r * 0.85f, cy - r * 0.20f, cx + r * 0.85f, cy - r * 0.20f, p)
        canvas.drawLine(cx, cy - r * 0.75f, cx, cy - r * 0.20f, p)
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        this.style = Paint.Style.FILL
    }

    private fun stroke(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        this.style = Paint.Style.STROKE
        this.strokeWidth = width
    }

    private fun bold(size: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.textSize = size
        this.color = color
        this.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun regular(size: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.textSize = size
        this.color = color
        this.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }

    private fun drawFittedLeft(canvas: Canvas, text: String, x: Float, y: Float, maxW: Float, paint: Paint) {
        if (text.isBlank()) return
        val p = Paint(paint)
        while (p.measureText(text) > maxW && p.textSize > 19f) p.textSize -= 1.5f
        val out = if (p.measureText(text) > maxW) {
            var cut = text
            while (cut.length > 4 && p.measureText("$cut...") > maxW) cut = cut.dropLast(1)
            "$cut..."
        } else {
            text
        }
        canvas.drawText(out, x, y, p)
    }

    private fun drawFittedCentered(canvas: Canvas, text: String, cx: Float, y: Float, maxW: Float, paint: Paint) {
        drawFittedLeft(canvas, text, cx, y, maxW, paint)
    }

    private fun drawWrappedCentered(
        canvas: Canvas,
        text: String,
        cx: Float,
        startY: Float,
        maxW: Float,
        paint: Paint,
        lineH: Float,
    ) {
        wrap(text, paint, maxW).take(3).forEachIndexed { idx, line ->
            canvas.drawText(line, cx, startY + idx * lineH, paint)
        }
    }

    private fun wrap(text: String, paint: Paint, maxW: Float): List<String> {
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
}

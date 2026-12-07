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
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.util.Base64
import androidx.core.content.FileProvider
import com.example.model.BusinessProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

enum class VisitingCardDesign(
    val id: String,
    val title: String,
    val subtitle: String,
    val primaryColorInt: Int,
    val accentColorInt: Int,
    val bgColorInt: Int,
    val isDark: Boolean,
) {
    CLASSIC_GST(
        id = "CLASSIC_GST",
        title = "Classic GST",
        subtitle = "Invoice style clean header",
        primaryColorInt = 0xFF0F294A.toInt(),
        accentColorInt = 0xFFD97706.toInt(),
        bgColorInt = 0xFFFFFFFF.toInt(),
        isDark = false,
    ),
    SIMPLE_LEDGER(
        id = "SIMPLE_LEDGER",
        title = "Simple Ledger",
        subtitle = "Minimal left accent stripe",
        primaryColorInt = 0xFF1E3A5F.toInt(),
        accentColorInt = 0xFF0F766E.toInt(),
        bgColorInt = 0xFFFAFAFA.toInt(),
        isDark = false,
    ),
    ROYAL_NAVY(
        id = "ROYAL_NAVY",
        title = "Royal Navy",
        subtitle = "Dark executive & gold",
        primaryColorInt = 0xFF0B1F3A.toInt(),
        accentColorInt = 0xFFF59E0B.toInt(),
        bgColorInt = 0xFF0F294A.toInt(),
        isDark = true,
    ),
    VYAPAR_SAFFRON(
        id = "VYAPAR_SAFFRON",
        title = "Vyapar Saffron",
        subtitle = "Bold Indian trade banner",
        primaryColorInt = 0xFFB45309.toInt(),
        accentColorInt = 0xFF0F294A.toInt(),
        bgColorInt = 0xFFFFFBF5.toInt(),
        isDark = false,
    ),
    EMERALD_PRO(
        id = "EMERALD_PRO",
        title = "Emerald Pro",
        subtitle = "Split clean corporate card",
        primaryColorInt = 0xFF065F46.toInt(),
        accentColorInt = 0xFF10B981.toInt(),
        bgColorInt = 0xFFFFFFFF.toInt(),
        isDark = false,
    ),
}

data class VisitingCardData(
    val companyName: String,
    val ownerName: String,
    val tagline: String,
    val mobile: String,
    val email: String,
    val gstin: String,
    val address: String,
    val cityState: String,
    val logoBase64: String = "",
) {
    companion object {
        fun fromProfile(profile: BusinessProfile?, fallbackName: String = "", fallbackEmail: String = ""): VisitingCardData {
            val firm = profile?.effectiveFirmName()?.takeIf { it.isNotBlank() && !it.equals("My Business", ignoreCase = true) }
                ?: profile?.companyName?.takeIf { it.isNotBlank() }
                ?: "YOUR BUSINESS NAME"
            val phone = profile?.mobile?.trim()?.takeIf { it.isNotBlank() }
                ?: profile?.mobileNumber?.trim()?.takeIf { it.isNotBlank() }
                ?: ""
            val cityStateParts = listOfNotNull(
                profile?.city?.trim()?.takeIf { it.isNotBlank() },
                profile?.state?.trim()?.takeIf { it.isNotBlank() },
            ).joinToString(", ")
            val owner = profile?.signatoryName
                ?.trim()
                ?.takeIf { it.isNotBlank() && !it.equals("Authorised Signatory", ignoreCase = true) }
                ?: fallbackName.trim()
            return VisitingCardData(
                companyName = firm,
                ownerName = owner,
                tagline = "GST Billing & Quality Business Services",
                mobile = phone,
                email = profile?.email?.trim()?.ifBlank { fallbackEmail.trim() } ?: fallbackEmail.trim(),
                gstin = profile?.gstin?.trim()?.uppercase(Locale.US).orEmpty(),
                address = profile?.address?.trim().orEmpty(),
                cityState = cityStateParts,
                logoBase64 = profile?.logoBase64.orEmpty(),
            )
        }
    }
}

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
        width: Int = CARD_WIDTH_PX,
        height: Int = CARD_HEIGHT_PX,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val logo = decodeLogo(data.logoBase64)

        when (design) {
            VisitingCardDesign.CLASSIC_GST -> drawClassicGst(canvas, data, logo, width.toFloat(), height.toFloat())
            VisitingCardDesign.SIMPLE_LEDGER -> drawSimpleLedger(canvas, data, logo, width.toFloat(), height.toFloat())
            VisitingCardDesign.ROYAL_NAVY -> drawRoyalNavy(canvas, data, logo, width.toFloat(), height.toFloat())
            VisitingCardDesign.VYAPAR_SAFFRON -> drawVyaparSaffron(canvas, data, logo, width.toFloat(), height.toFloat())
            VisitingCardDesign.EMERALD_PRO -> drawEmeraldPro(canvas, data, logo, width.toFloat(), height.toFloat())
        }
        return bmp
    }

    // 1. Classic GST — Clean white invoice-style header & neat structured details
    private fun drawClassicGst(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Outer crisp invoice border
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFCBD5E1.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        canvas.drawRect(18f, 18f, w - 18f, h - 18f, borderPaint)

        // Top navy banner
        val headerH = h * 0.34f
        val headerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, w, headerH, 0xFF0F294A.toInt(), 0xFF1E3A5F.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(18f, 18f, w - 18f, headerH, headerPaint)

        // Gold accent hairline
        val goldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFD97706.toInt() }
        canvas.drawRect(18f, headerH, w - 18f, headerH + 10f, goldPaint)

        val textStartX = if (logo != null) {
            drawFramedLogo(canvas, logo, RectF(64f, 62f, 224f, 222f), borderColor = 0xFFD97706.toInt())
            258f
        } else {
            68f
        }

        // Company Name & Tagline inside header
        val titlePaint = boldPaint(54f, Color.WHITE)
        drawFittedText(canvas, data.companyName.uppercase(Locale.US), textStartX, 134f, w - textStartX - 64f, titlePaint)
        if (data.tagline.isNotBlank()) {
            val tagPaint = regularPaint(27f, 0xFFFDE68A.toInt())
            drawFittedText(canvas, data.tagline, textStartX, 188f, w - textStartX - 64f, tagPaint)
        }
        if (data.gstin.isNotBlank()) {
            val gstPaint = boldPaint(24f, 0xFFE2E8F0.toInt())
            drawFittedText(canvas, "GSTIN: ${data.gstin}", textStartX, 232f, w - textStartX - 64f, gstPaint)
        }

        // Body section
        var y = headerH + 86f
        if (data.ownerName.isNotBlank()) {
            val ownerPaint = boldPaint(38f, 0xFF0F172A.toInt())
            drawFittedText(canvas, data.ownerName, 68f, y, w - 136f, ownerPaint)
            y += 58f
        }

        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFE2E8F0.toInt()
            strokeWidth = 3f
        }
        canvas.drawLine(68f, y - 18f, w - 68f, y - 18f, dividerPaint)
        y += 28f

        drawContactRows(
            canvas = canvas,
            data = data,
            startX = 68f,
            startY = y,
            maxW = w - 136f,
            labelColor = 0xFF0F294A.toInt(),
            valueColor = 0xFF1E293B.toInt(),
            lineSpacing = 58f,
        )

        // Bottom strip
        canvas.drawRect(18f, h - 38f, w - 18f, h - 18f, Paint().apply { color = 0xFF0F294A.toInt() })
    }

    // 2. Simple Ledger — Ultra-clean minimalist white card with vertical navy/teal stripe
    private fun drawSimpleLedger(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        canvas.drawRect(0f, 0f, w, h, Paint().apply { color = 0xFFFAFAFA.toInt() })

        // Left vertical dual stripe
        canvas.drawRect(0f, 0f, 44f, h, Paint().apply { color = 0xFF0F294A.toInt() })
        canvas.drawRect(44f, 0f, 58f, h, Paint().apply { color = 0xFF0F766E.toInt() })

        // Subtle card frame
        canvas.drawRect(
            0f,
            0f,
            w,
            h,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFE2E8F0.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 4f
            },
        )

        val contentX = 110f
        val maxContentW = w - contentX - 70f

        if (logo != null) {
            drawFramedLogo(canvas, logo, RectF(w - 240f, 64f, w - 72f, 232f), borderColor = 0xFFCBD5E1.toInt())
        }

        val titleMaxW = if (logo != null) maxContentW - 210f else maxContentW
        drawFittedText(canvas, data.companyName.uppercase(Locale.US), contentX, 134f, titleMaxW, boldPaint(54f, 0xFF0F294A.toInt()))
        if (data.tagline.isNotBlank()) {
            drawFittedText(canvas, data.tagline, contentX, 186f, titleMaxW, regularPaint(27f, 0xFF0F766E.toInt()))
        }
        if (data.ownerName.isNotBlank()) {
            drawFittedText(canvas, data.ownerName, contentX, 246f, titleMaxW, boldPaint(34f, 0xFF334155.toInt()))
        }

        // Clean hairline
        canvas.drawLine(contentX, 294f, w - 72f, 294f, Paint().apply { color = 0xFFCBD5E1.toInt(); strokeWidth = 3f })

        drawContactRows(
            canvas = canvas,
            data = data,
            startX = contentX,
            startY = 368f,
            maxW = maxContentW,
            labelColor = 0xFF0F766E.toInt(),
            valueColor = 0xFF0F172A.toInt(),
            includeGstin = true,
            lineSpacing = 66f,
        )
    }

    // 3. Royal Navy — Executive dark navy card with gold border accents
    private fun drawRoyalNavy(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, w, h, 0xFF0A192F.toInt(), 0xFF17365D.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Gold inner frame
        val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF59E0B.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        canvas.drawRoundRect(RectF(28f, 28f, w - 28f, h - 28f), 18f, 18f, framePaint)

        // Soft geometric highlight arc top-right
        val decoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x16F59E0B }
        canvas.drawCircle(w - 80f, 80f, 240f, decoPaint)

        val leftX = 80f
        if (logo != null) {
            drawFramedLogo(canvas, logo, RectF(w - 252f, 72f, w - 84f, 240f), borderColor = 0xFFF59E0B.toInt())
        }
        val titleMaxW = if (logo != null) w - 360f else w - 160f

        drawFittedText(canvas, data.companyName.uppercase(Locale.US), leftX, 140f, titleMaxW, boldPaint(54f, Color.WHITE))
        if (data.tagline.isNotBlank()) {
            drawFittedText(canvas, data.tagline, leftX, 194f, titleMaxW, regularPaint(27f, 0xFFFCD34D.toInt()))
        }

        // Gold short bar
        canvas.drawRect(leftX, 228f, leftX + 220f, 236f, Paint().apply { color = 0xFFF59E0B.toInt() })

        var y = 304f
        if (data.ownerName.isNotBlank()) {
            drawFittedText(canvas, data.ownerName, leftX, y, w - 160f, boldPaint(38f, 0xFFF8FAFC.toInt()))
            y += 66f
        }

        drawContactRows(
            canvas = canvas,
            data = data,
            startX = leftX,
            startY = y,
            maxW = w - 160f,
            labelColor = 0xFFF59E0B.toInt(),
            valueColor = 0xFFE2E8F0.toInt(),
            includeGstin = true,
            lineSpacing = 62f,
        )
    }

    // 4. Vyapar Saffron — Warm ivory card with bold Indian saffron header & navy footer
    private fun drawVyaparSaffron(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        canvas.drawRect(0f, 0f, w, h, Paint().apply { color = 0xFFFFFBF5.toInt() })

        // Top saffron header
        val topH = 250f
        val topPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, w, topH, 0xFFC2410C.toInt(), 0xFFD97706.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w, topH, topPaint)

        val textX = if (logo != null) {
            drawFramedLogo(canvas, logo, RectF(58f, 44f, 214f, 200f), borderColor = Color.WHITE)
            248f
        } else {
            68f
        }
        drawFittedText(canvas, data.companyName.uppercase(Locale.US), textX, 122f, w - textX - 58f, boldPaint(54f, Color.WHITE))
        if (data.tagline.isNotBlank()) {
            drawFittedText(canvas, data.tagline, textX, 178f, w - textX - 58f, regularPaint(28f, 0xFFFEF3C7.toInt()))
        }
        if (data.ownerName.isNotBlank()) {
            drawFittedText(canvas, "Prop. / Contact: ${data.ownerName}", textX, 224f, w - textX - 58f, boldPaint(25f, Color.WHITE))
        }

        // Body contact details
        drawContactRows(
            canvas = canvas,
            data = data,
            startX = 68f,
            startY = 330f,
            maxW = w - 136f,
            labelColor = 0xFFB45309.toInt(),
            valueColor = 0xFF1E293B.toInt(),
            includeGstin = true,
            lineSpacing = 68f,
        )

        // Bottom navy strip with GSTIN or City highlight
        val footerH = 82f
        canvas.drawRect(0f, h - footerH, w, h, Paint().apply { color = 0xFF0F294A.toInt() })
        val footerText = listOfNotNull(
            data.gstin.takeIf { it.isNotBlank() }?.let { "GSTIN: $it" },
            data.cityState.takeIf { it.isNotBlank() },
        ).joinToString("   •   ").ifBlank { data.companyName }
        val footPaint = boldPaint(27f, 0xFFFDE68A.toInt()).apply { textAlign = Paint.Align.CENTER }
        canvas.drawText(footerText, w / 2f, h - 30f, footPaint)
    }

    // 5. Emerald Pro — Modern split card (left emerald identity panel + right clean white contact panel)
    private fun drawEmeraldPro(canvas: Canvas, data: VisitingCardData, logo: Bitmap?, w: Float, h: Float) {
        canvas.drawRect(0f, 0f, w, h, Paint().apply { color = Color.WHITE })

        val leftW = w * 0.37f
        val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, leftW, h, 0xFF064E3B.toInt(), 0xFF0F766E.toInt(), Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, leftW, h, panelPaint)
        canvas.drawRect(leftW, 0f, leftW + 10f, h, Paint().apply { color = 0xFF10B981.toInt() })

        // Left identity column
        val centerX = leftW / 2f
        if (logo != null) {
            drawFramedLogo(canvas, logo, RectF(centerX - 88f, 120f, centerX + 88f, 296f), borderColor = 0xFFA7F3D0.toInt())
        } else {
            val initials = data.companyName
                .split(" ")
                .filter { it.isNotBlank() }
                .take(2)
                .joinToString("") { it.first().uppercaseChar().toString() }
                .ifBlank { "KB" }
            val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x26FFFFFF }
            canvas.drawCircle(centerX, 210f, 90f, circlePaint)
            val initPaint = boldPaint(70f, Color.WHITE).apply { textAlign = Paint.Align.CENTER }
            canvas.drawText(initials, centerX, 236f, initPaint)
        }

        val leftFirmPaint = boldPaint(36f, Color.WHITE).apply { textAlign = Paint.Align.CENTER }
        drawWrappedCenteredText(canvas, data.companyName.uppercase(Locale.US), centerX, 385f, leftW - 60f, leftFirmPaint, 46f)

        if (data.tagline.isNotBlank()) {
            val leftTagPaint = regularPaint(23f, 0xFFA7F3D0.toInt()).apply { textAlign = Paint.Align.CENTER }
            drawWrappedCenteredText(canvas, data.tagline, centerX, 540f, leftW - 64f, leftTagPaint, 34f)
        }

        // Right clean white column
        val rightX = leftW + 64f
        val rightMaxW = w - rightX - 54f
        var y = 136f
        if (data.ownerName.isNotBlank()) {
            drawFittedText(canvas, data.ownerName, rightX, y, rightMaxW, boldPaint(44f, 0xFF064E3B.toInt()))
            y += 42f
            canvas.drawRect(rightX, y, rightX + 140f, y + 6f, Paint().apply { color = 0xFF10B981.toInt() })
            y += 74f
        } else {
            drawFittedText(canvas, "BUSINESS DETAILS", rightX, y, rightMaxW, boldPaint(30f, 0xFF0F766E.toInt()))
            y += 30f
            canvas.drawRect(rightX, y, rightX + 140f, y + 6f, Paint().apply { color = 0xFF10B981.toInt() })
            y += 74f
        }

        drawContactRows(
            canvas = canvas,
            data = data,
            startX = rightX,
            startY = y,
            maxW = rightMaxW,
            labelColor = 0xFF065F46.toInt(),
            valueColor = 0xFF0F172A.toInt(),
            includeGstin = true,
            lineSpacing = 68f,
        )

        // Subtle outer border
        canvas.drawRect(
            0f,
            0f,
            w,
            h,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFE2E8F0.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 4f
            },
        )
    }

    private fun drawContactRows(
        canvas: Canvas,
        data: VisitingCardData,
        startX: Float,
        startY: Float,
        maxW: Float,
        labelColor: Int,
        valueColor: Int,
        includeGstin: Boolean = false,
        lineSpacing: Float = 62f,
    ) {
        val labelPaint = boldPaint(26f, labelColor)
        val valuePaint = regularPaint(28f, valueColor)
        var y = startY
        val rows = buildList {
            if (data.mobile.isNotBlank()) add("Phone:" to data.mobile)
            if (data.email.isNotBlank()) add("Email:" to data.email)
            if (includeGstin && data.gstin.isNotBlank()) add("GSTIN:" to data.gstin)
            val fullAddress = listOfNotNull(
                data.address.takeIf { it.isNotBlank() },
                data.cityState.takeIf { it.isNotBlank() },
            ).joinToString(", ")
            if (fullAddress.isNotBlank()) add("Address:" to fullAddress)
        }

        val labelColW = 148f
        for ((label, value) in rows) {
            canvas.drawText(label, startX, y, labelPaint)
            val lines = wrapText(value, valuePaint, maxW - labelColW).take(2)
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, startX + labelColW, y + (idx * 36f), valuePaint)
            }
            y += if (lines.size > 1) lineSpacing + 30f else lineSpacing
        }
    }

    private fun drawFramedLogo(canvas: Canvas, logo: Bitmap, rect: RectF, borderColor: Int) {
        canvas.drawRoundRect(rect, 18f, 18f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        val inset = 10f
        val dst = RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
        val src = Rect(0, 0, logo.width, logo.height)
        canvas.drawBitmap(logo, src, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        canvas.drawRoundRect(
            rect,
            18f,
            18f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = borderColor
                style = Paint.Style.STROKE
                strokeWidth = 4f
            },
        )
    }

    private fun boldPaint(size: Float, color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.textSize = size
        this.color = color
        this.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private fun regularPaint(size: Float, color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.textSize = size
        this.color = color
        this.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }

    private fun drawFittedText(canvas: Canvas, text: String, x: Float, y: Float, maxW: Float, paint: Paint) {
        if (text.isBlank()) return
        val working = Paint(paint)
        while (working.measureText(text) > maxW && working.textSize > 20f) {
            working.textSize -= 2f
        }
        val finalStr = if (working.measureText(text) > maxW) {
            var cut = text
            while (cut.length > 4 && working.measureText("$cut...") > maxW) {
                cut = cut.dropLast(1)
            }
            "$cut..."
        } else {
            text
        }
        canvas.drawText(finalStr, x, y, working)
    }

    private fun drawWrappedCenteredText(
        canvas: Canvas,
        text: String,
        centerX: Float,
        startY: Float,
        maxW: Float,
        paint: Paint,
        lineHeight: Float,
    ) {
        val lines = wrapText(text, paint, maxW).take(3)
        lines.forEachIndexed { idx, line ->
            canvas.drawText(line, centerX, startY + idx * lineHeight, paint)
        }
    }

    private fun wrapText(text: String, paint: Paint, maxW: Float): List<String> {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        val lines = mutableListOf<String>()
        var current = words.first()
        for (word in words.drop(1)) {
            val candidate = "$current $word"
            if (paint.measureText(candidate) <= maxW) {
                current = candidate
            } else {
                lines.add(current)
                current = word
            }
        }
        lines.add(current)
        return lines
    }

    suspend fun shareVisitingCardPng(
        context: Context,
        data: VisitingCardData,
        design: VisitingCardDesign,
    ): Result<Unit> = runCatching {
        val pngUri = withContext(Dispatchers.IO) {
            val bmp = renderBitmap(data, design)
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
            val bmp = renderBitmap(data, design)
            val outStream = context.contentResolver.openOutputStream(uri)
                ?: error("Could not open selected destination to save visiting card.")
            outStream.buffered().use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        }
    }
}

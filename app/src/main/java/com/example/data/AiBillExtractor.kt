package com.example.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.util.Log
import com.example.model.BillType
import com.example.model.BulkBillDraft
import com.example.model.BusinessProfile
import com.example.model.Invoice
import com.example.model.InvoiceLineItem
import com.example.model.InvoiceSource
import com.example.model.PaymentStatus
import com.example.model.TaxType
import com.example.util.IndianGstCalculator
import com.example.util.OfflineInvoiceTextParser
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.Locale
import java.util.UUID

private const val TAG = "AiBillExtractor"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

/**
 * Extracts Indian GST Tax Invoices from any uploaded format:
 * - Bill Photos / Scans (JPEG, PNG, WebP)
 * - Single & Multi-page PDF Invoices (up to 60 pages via Android PdfRenderer)
 * - Tally XML / RedBill / WhatsApp / Excel / raw text files
 *
 * Uses Firebase AI Logic (gemini-3.8-flash) when Firebase is configured, and seamlessly falls back
 * to 100% on-device ML Kit OCR + OfflineInvoiceTextParser when running offline or in standalone APKs.
 */
class AiBillExtractor {

    private val invoiceItemSchema = Schema.obj(
        properties = mapOf(
            "description" to Schema.string(
                description = "ONLY the exact item / goods name printed in the Description of Goods column (e.g. '20mm Grit', 'MSAND', 'DUST', '20MM', '10MM', 'Rodi'). Strip leading serial numbers (like '1' or '1.') and NEVER return generic 'Goods / Material' or merge HSN, Qty, or Rate into description.",
            ),
            "hsnSac" to Schema.string(description = "4 to 8 digit HSN or SAC code (e.g. '251710'), empty string if absent"),
            "quantity" to Schema.double(description = "Exact decimal quantity or weight from the Qty column (e.g. 43.995 or 3.10). Never multiply by 100."),
            "unit" to Schema.string(description = "Unit from the 'per' or Unit column such as TON, MT, KG, PCS, BAG, MTR, NOS"),
            "rate" to Schema.double(description = "Per-unit price from the Rate column before tax (e.g. 730.00). NEVER pick the Amount or Taxable Value column as rate."),
            "taxableAmount" to Schema.double(description = "Line item Amount / Taxable Value before GST from the Amount column (e.g. 32116.35). Must equal quantity * rate."),
            "gstRate" to Schema.double(description = "Total GST percentage such as 5, 12, 18, 28, or 0"),
        ),
        optionalProperties = listOf("hsnSac", "unit", "taxableAmount", "gstRate"),
    )

    private val invoiceObjectSchema = Schema.obj(
        properties = mapOf(
            "invoiceNumber" to Schema.string(description = "Invoice or bill number from the right header box"),
            "invoiceDate" to Schema.string(description = "Date in dd/MM/yyyy format"),
            "billType" to Schema.enumeration(listOf("SALE", "PURCHASE"), description = "SALE or PURCHASE"),
            "paymentStatus" to Schema.enumeration(listOf("PAID", "UNPAID", "PARTIAL"), description = "Payment status"),
            "paymentMode" to Schema.string(description = "Mode or terms of payment"),
            "ewayBillNumber" to Schema.string(description = "E-Way Bill number if present"),
            "deliveryNote" to Schema.string(description = "Delivery note or challan number"),
            "vehicleNumber" to Schema.string(description = "Vehicle or truck registration number (e.g. RJ32GD0192)"),
            "buyerName" to Schema.string(description = "Buyer (Bill To) party name ONLY from the left Buyer block. Never include right-column labels like Buyer's Order No. or Date."),
            "buyerAddress" to Schema.string(description = "Buyer street address ONLY from the left Buyer block. Strip any right-column labels."),
            "buyerCityPin" to Schema.string(description = "Buyer city, state, and PIN code"),
            "buyerGstin" to Schema.string(description = "Buyer 15-char GSTIN strictly from the Buyer (Bill To) block. NEVER copy the Seller's top-header GSTIN here."),
            "buyerState" to Schema.string(description = "Buyer Indian state name derived from Buyer GSTIN first 2 digits (e.g. 09 -> Uttar Pradesh) or Buyer address"),
            "buyerMobile" to Schema.string(description = "Buyer mobile or phone number"),
            "consigneeName" to Schema.string(description = "Consignee (Ship To) name ONLY when a distinct Consignee / Ship To section exists on the invoice; otherwise empty string"),
            "consigneeAddress" to Schema.string(description = "Consignee (Ship To) address ONLY when a distinct Consignee / Ship To section exists; otherwise empty string"),
            "consigneeState" to Schema.string(description = "Consignee state ONLY when distinct Consignee section exists; otherwise empty string"),
            "buyerOrderNo" to Schema.string(description = "Buyer order number from the right column"),
            "buyerOrderDate" to Schema.string(description = "Buyer order date from the right column"),
            "dispatchDocNo" to Schema.string(description = "Dispatched document number from the right column"),
            "deliveryNoteDate" to Schema.string(description = "Delivery note date from the right column"),
            "dispatchedThrough" to Schema.string(description = "Dispatched through"),
            "destination" to Schema.string(description = "Destination"),
            "termsOfDelivery" to Schema.string(description = "Terms of delivery"),
            "summaryTaxableValue" to Schema.double(description = "Total Taxable Value / Sub-Total before GST from the summary section"),
            "taxType" to Schema.enumeration(listOf("IGST", "CGST_SGST", "EXEMPT"), description = "IGST if Seller State Code != Buyer State Code, CGST_SGST if same state, EXEMPT if 0%"),
            "items" to Schema.array(items = invoiceItemSchema, description = "All goods line items on the bill"),
        ),
        optionalProperties = listOf(
            "paymentMode", "ewayBillNumber", "deliveryNote", "vehicleNumber",
            "buyerAddress", "buyerCityPin", "buyerGstin", "buyerState", "buyerMobile",
            "consigneeName", "consigneeAddress", "consigneeState",
            "buyerOrderNo", "buyerOrderDate", "dispatchDocNo", "deliveryNoteDate",
            "dispatchedThrough", "destination", "termsOfDelivery", "summaryTaxableValue",
        ),
    )

    private val batchResponseSchema = Schema.obj(
        properties = mapOf(
            "invoices" to Schema.array(
                items = invoiceObjectSchema,
                description = "Extracted invoices from the provided document, image, or text",
            ),
        ),
    )

    private val sellerProfileSchema = Schema.obj(
        properties = mapOf(
            "companyName" to Schema.string(description = "Seller / Firm name from the top letterhead of the invoice (NOT the Buyer)"),
            "address" to Schema.string(description = "Seller street address from the top header"),
            "city" to Schema.string(description = "Seller city name"),
            "state" to Schema.string(description = "Seller Indian state name derived from Seller GSTIN first 2 digits or header"),
            "gstin" to Schema.string(description = "Seller 15-character GSTIN from the top seller header"),
            "mobile" to Schema.string(description = "Seller mobile / phone number from the top header"),
            "email" to Schema.string(description = "Seller email address from the top header"),
            "bankName" to Schema.string(description = "Seller bank name & branch from the Bank Details section"),
            "accountNo" to Schema.string(description = "Seller bank account number"),
            "ifscCode" to Schema.string(description = "Seller bank 11-char IFSC code"),
            "panNo" to Schema.string(description = "Seller 10-char PAN number"),
        ),
        optionalProperties = listOf(
            "address", "city", "state", "gstin", "mobile", "email",
            "bankName", "accountNo", "ifscCode", "panNo",
        ),
    )

    private fun createStructuredModel(
        modelName: String,
        schema: Schema,
        level: ThinkingLevel,
        maxTokens: Int,
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = modelName,
        generationConfig = generationConfig {
            responseMimeType = "application/json"
            responseSchema = schema
            maxOutputTokens = maxTokens
            thinkingConfig = thinkingConfig {
                thinkingLevel = level
            }
        },
    )

    private val primaryBatchModel by lazy {
        createStructuredModel(
            modelName = PRIMARY_MODEL_NAME,
            schema = batchResponseSchema,
            level = ThinkingLevel.LOW,
            maxTokens = 8192,
        )
    }

    private val fallbackBatchModel by lazy {
        createStructuredModel(
            modelName = FALLBACK_MODEL_NAME,
            schema = batchResponseSchema,
            level = ThinkingLevel.MINIMAL,
            maxTokens = 8192,
        )
    }

    private val primarySellerProfileModel by lazy {
        createStructuredModel(
            modelName = PRIMARY_MODEL_NAME,
            schema = sellerProfileSchema,
            level = ThinkingLevel.LOW,
            maxTokens = 4096,
        )
    }

    private val fallbackSellerProfileModel by lazy {
        createStructuredModel(
            modelName = FALLBACK_MODEL_NAME,
            schema = sellerProfileSchema,
            level = ThinkingLevel.MINIMAL,
            maxTokens = 4096,
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase(Locale.US)
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun collectStreamedJson(model: GenerativeModel, input: Content): String {
        val buffer = StringBuilder()
        model.generateContentStream(input).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                buffer.append(delta)
            }
        }
        return buffer.toString()
    }

    private suspend fun collectStreamedJson(model: GenerativeModel, prompt: String): String {
        val buffer = StringBuilder()
        model.generateContentStream(prompt).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                buffer.append(delta)
            }
        }
        return buffer.toString()
    }

    private suspend fun runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> String,
    ): String {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back to $FALLBACK_MODEL_NAME", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back to $FALLBACK_MODEL_NAME", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    private fun isFirebaseInitialized(): Boolean =
        runCatching { FirebaseApp.getInstance() }.isSuccess

    suspend fun extractFromImageUri(
        context: Context,
        uri: Uri,
        fileName: String,
        sellerState: String,
        defaultBillType: BillType,
        sellerGstin: String = "",
    ): Result<List<BulkBillDraft>> = withContext(Dispatchers.IO) {
        val bitmap = decodeScaledBitmap(context, uri, maxDimension = 1600)
            ?: return@withContext Result.failure(IllegalArgumentException("Could not decode image: $fileName"))

        try {
            if (isFirebaseInitialized()) {
                val aiAttempt = runCatching {
                    val prompt = buildExtractionPrompt(sellerState, defaultBillType, sellerGstin)
                    val input = content {
                        image(bitmap)
                        text(prompt)
                    }
                    val jsonText = runWithFallback(primaryBatchModel, fallbackBatchModel) { activeModel ->
                        collectStreamedJson(activeModel, input)
                    }
                    if (jsonText.isBlank()) throw IllegalStateException("AI returned empty response for $fileName")
                    parseAiBatchJson(jsonText, fileName, "IMAGE_AI", sellerState, defaultBillType, sellerGstin)
                }
                val aiDrafts = aiAttempt.getOrNull()
                if (!aiDrafts.isNullOrEmpty()) {
                    return@withContext Result.success(aiDrafts)
                }
                aiAttempt.exceptionOrNull()?.let { err ->
                    if (err is CancellationException && err !is TimeoutCancellationException) throw err
                    Log.w(TAG, "Cloud AI image scan unavailable, falling back to on-device OCR: ${err.message}")
                }
            }

            // On-device offline ML Kit OCR + GST Invoice parser
            val ocrText = recognizeTextOnDevice(bitmap)
            val offlineDrafts = OfflineInvoiceTextParser.parseUnstructuredText(
                rawText = ocrText,
                fileName = fileName,
                sourceFormat = "IMAGE_OCR",
                sellerState = sellerState,
                defaultBillType = defaultBillType,
                sellerGstin = sellerGstin,
            )
            if (offlineDrafts.isEmpty()) {
                Result.failure(IllegalStateException("Could not detect clear bill fields in $fileName. Try a sharper bill photo."))
            } else {
                Result.success(offlineDrafts)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Image extraction failed for $fileName", e)
            Result.failure(Exception("Could not read $fileName: ${e.localizedMessage ?: "Unsupported image"}"))
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    suspend fun extractFromPdfUri(
        context: Context,
        uri: Uri,
        fileName: String,
        sellerState: String,
        defaultBillType: BillType,
        sellerGstin: String = "",
        onProgress: (String) -> Unit = {},
    ): Result<List<BulkBillDraft>> = withContext(Dispatchers.IO) {
        try {
            val totalPages = countPdfPages(context, uri)
            if (totalPages <= 0) {
                return@withContext Result.failure(IllegalArgumentException("Could not open PDF: $fileName"))
            }

            // Use Firebase AI Logic for short PDFs (<= 5 pages) when Firebase is configured
            if (isFirebaseInitialized() && totalPages <= 5) {
                val bitmaps = renderPdfPagesToBitmaps(context, uri, maxPages = 5)
                val aiAttempt = try {
                    runCatching {
                        val prompt = buildExtractionPrompt(sellerState, defaultBillType, sellerGstin)
                        val input = content {
                            bitmaps.forEach { pageBmp -> image(pageBmp) }
                            text(prompt)
                        }
                        val jsonText = runWithFallback(primaryBatchModel, fallbackBatchModel) { activeModel ->
                            collectStreamedJson(activeModel, input)
                        }
                        if (jsonText.isBlank()) throw IllegalStateException("AI returned empty response for $fileName")
                        parseAiBatchJson(jsonText, fileName, "PDF_AI", sellerState, defaultBillType, sellerGstin)
                    }
                } finally {
                    bitmaps.forEach { if (!it.isRecycled) it.recycle() }
                }

                val aiDrafts = aiAttempt.getOrNull()
                if (!aiDrafts.isNullOrEmpty()) {
                    return@withContext Result.success(aiDrafts)
                }
                aiAttempt.exceptionOrNull()?.let { err ->
                    if (err is CancellationException && err !is TimeoutCancellationException) throw err
                    Log.w(TAG, "Cloud AI PDF scan unavailable, falling back to on-device OCR: ${err.message}")
                }
            }

            // 100% On-device page-by-page ML Kit OCR (supports large multi-bill PDFs like 34-bill exports!)
            val maxPagesToScan = totalPages.coerceAtMost(60)
            val allDrafts = mutableListOf<BulkBillDraft>()
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: return@withContext Result.failure(IllegalArgumentException("Could not read PDF file: $fileName"))

            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    for (pageIdx in 0 until maxPagesToScan) {
                        onProgress("Reading page ${pageIdx + 1}/$maxPagesToScan of $fileName...")
                        val pageBitmap = renderSinglePdfPage(renderer, pageIdx)
                        val ocrText = try {
                            recognizeTextOnDevice(pageBitmap)
                        } finally {
                            if (!pageBitmap.isRecycled) pageBitmap.recycle()
                        }
                        if (ocrText.isNotBlank()) {
                            val pageDrafts = OfflineInvoiceTextParser.parseUnstructuredText(
                                rawText = ocrText,
                                fileName = fileName,
                                sourceFormat = "PDF_OCR",
                                sellerState = sellerState,
                                defaultBillType = defaultBillType,
                                pageIndex = pageIdx + 1,
                                sellerGstin = sellerGstin,
                            )
                            allDrafts.addAll(pageDrafts)
                        }
                    }
                }
            }

            if (allDrafts.isEmpty()) {
                Result.failure(IllegalStateException("No readable invoice fields detected in $fileName"))
            } else {
                Result.success(allDrafts)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "PDF extraction failed for $fileName", e)
            Result.failure(Exception("Could not scan PDF $fileName: ${e.localizedMessage ?: "Unknown error"}"))
        }
    }

    suspend fun extractFromArbitraryText(
        rawText: String,
        fileName: String,
        sellerState: String,
        defaultBillType: BillType,
        sellerGstin: String = "",
    ): Result<List<BulkBillDraft>> = withContext(Dispatchers.IO) {
        try {
            val trimmed = rawText.trim()
            if (trimmed.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("No bill text provided."))
            }

            // Try Tally XML offline parser first (handles large tallybackup.txt files completely without 24k truncation!)
            if (OfflineInvoiceTextParser.looksLikeTallyXml(trimmed)) {
                val tallyDrafts = OfflineInvoiceTextParser.parseTallyXml(trimmed, fileName, sellerState, defaultBillType)
                if (tallyDrafts.isNotEmpty()) {
                    return@withContext Result.success(tallyDrafts)
                }
            }

            if (isFirebaseInitialized()) {
                val aiAttempt = runCatching {
                    val prompt = buildExtractionPrompt(sellerState, defaultBillType, sellerGstin) +
                        "\n\nRAW BILL DATA:\n${trimmed.take(24_000)}"
                    val jsonText = runWithFallback(primaryBatchModel, fallbackBatchModel) { activeModel ->
                        collectStreamedJson(activeModel, prompt)
                    }
                    if (jsonText.isBlank()) throw IllegalStateException("AI returned empty response.")
                    parseAiBatchJson(jsonText, fileName, "TEXT_AI", sellerState, defaultBillType, sellerGstin)
                }
                val aiDrafts = aiAttempt.getOrNull()
                if (!aiDrafts.isNullOrEmpty()) {
                    return@withContext Result.success(aiDrafts)
                }
                aiAttempt.exceptionOrNull()?.let { err ->
                    if (err is CancellationException && err !is TimeoutCancellationException) throw err
                    Log.w(TAG, "Cloud AI text parse unavailable, falling back to offline parser: ${err.message}")
                }
            }

            // 100% On-device offline multi-bill text parser
            val offlineDrafts = OfflineInvoiceTextParser.parseUnstructuredText(
                rawText = trimmed,
                fileName = fileName,
                sourceFormat = "TEXT_OFFLINE",
                sellerState = sellerState,
                defaultBillType = defaultBillType,
                sellerGstin = sellerGstin,
            )
            if (offlineDrafts.isEmpty()) {
                Result.failure(
                    IllegalStateException(
                        "Could not recognize bill format in $fileName. Try CSV, Tally XML, JSON, PDF, or bill photos.",
                    ),
                )
            } else {
                Result.success(offlineDrafts)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Text extraction failed for $fileName", e)
            Result.failure(Exception("Could not parse $fileName: ${e.localizedMessage ?: "Unsupported format"}"))
        }
    }

    /**
     * Extracts Seller Business Profile (Firm Name, Address, City, State, GSTIN, Mobile, Email,
     * Bank Name, Account No, IFSC, PAN) from a sample bill photo so the user can auto-fill Settings
     * in one tap. Uses Firebase AI Logic (gemini-3.8-flash) with on-device ML Kit OCR fallback.
     */
    suspend fun extractSellerProfileFromImageUri(
        context: Context,
        uri: Uri,
    ): Result<BusinessProfile> = withContext(Dispatchers.IO) {
        val bitmap = decodeScaledBitmap(context, uri, maxDimension = 1600)
            ?: return@withContext Result.failure(IllegalArgumentException("Could not open sample bill photo."))

        try {
            if (isFirebaseInitialized()) {
                val aiAttempt = runCatching {
                    val prompt = """
                        Extract ONLY the SELLER (Issuer / Firm at the top letterhead) business profile and Bank Details from this Indian GST Tax Invoice image into JSON.
                        - Ignore the Buyer (Bill To) and Consignee (Ship To) blocks completely.
                        - Extract companyName, address, city, state (derive from Seller GSTIN first 2 digits if GSTIN is present), gstin (15-char Seller GSTIN from top header), mobile, email.
                        - Extract Seller's bankName (bank + branch), accountNo, ifscCode, panNo from the Bank Details section at the bottom.
                        - Return empty strings for any field not clearly printed.
                    """.trimIndent()
                    val input = content {
                        image(bitmap)
                        text(prompt)
                    }
                    val jsonText = runWithFallback(primarySellerProfileModel, fallbackSellerProfileModel) { activeModel ->
                        collectStreamedJson(activeModel, input)
                    }
                    if (jsonText.isBlank()) throw IllegalStateException("AI returned empty response")
                    parseSellerProfileJson(jsonText)
                }
                val extracted = aiAttempt.getOrNull()
                if (extracted != null && hasAnySellerProfileDetail(extracted)) {
                    return@withContext Result.success(extracted)
                }
                aiAttempt.exceptionOrNull()?.let { err ->
                    if (err is CancellationException && err !is TimeoutCancellationException) throw err
                    Log.w(TAG, "Cloud AI seller profile scan unavailable, falling back to on-device OCR: ${err.message}")
                }
            }

            val ocrText = recognizeTextOnDevice(bitmap)
            val offlineProfile = OfflineInvoiceTextParser.extractSellerProfile(ocrText)
            if (hasAnySellerProfileDetail(offlineProfile)) {
                Result.success(offlineProfile)
            } else {
                Result.failure(IllegalStateException("Could not detect clear Seller company, GSTIN, or bank details in this image."))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Seller profile extraction failed", e)
            Result.failure(Exception("Could not read sample bill: ${e.localizedMessage ?: "Unsupported image"}"))
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    private fun parseSellerProfileJson(jsonText: String): BusinessProfile {
        val obj = JSONObject(jsonText)
        val gstin = obj.optString("gstin").trim().uppercase(Locale.US).take(25)
        val derivedState = IndianGstCalculator.stateNameFromGstin(gstin)
            .ifBlank { IndianGstCalculator.cleanStateName(obj.optString("state").trim(), gstin) }
        return BusinessProfile(
            companyName = obj.optString("companyName").trim().take(150),
            address = obj.optString("address").trim().take(350),
            city = obj.optString("city").trim().take(80),
            state = derivedState.take(80),
            gstin = gstin,
            mobile = obj.optString("mobile").trim().take(30),
            email = obj.optString("email").trim().take(120),
            bankName = obj.optString("bankName").trim().take(150),
            accountNo = obj.optString("accountNo").trim().take(40),
            ifscCode = obj.optString("ifscCode").trim().uppercase(Locale.US).take(20),
            panNo = obj.optString("panNo").trim().uppercase(Locale.US).take(20),
        )
    }

    private fun hasAnySellerProfileDetail(profile: BusinessProfile): Boolean =
        profile.companyName.isNotBlank() ||
            profile.gstin.isNotBlank() ||
            profile.bankName.isNotBlank() ||
            profile.accountNo.isNotBlank() ||
            profile.ifscCode.isNotBlank() ||
            profile.mobile.isNotBlank()

    private suspend fun recognizeTextOnDevice(bitmap: Bitmap): String {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            val result: Text = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
            reconstructVisualRows(result, bitmap.width)
        } finally {
            recognizer.close()
        }
    }

    /**
     * Reconstructs OCR output in visual reading rows (top-to-bottom, left-to-right within each row),
     * inserting a `||` column separator when two boxes on the same row are separated by a wide
     * horizontal gap so two-column Indian GST invoice headers (Buyer on left vs Invoice/Order/Dispatch
     * metadata on right) never bleed into each other.
     */
    private fun reconstructVisualRows(visionText: Text, imageWidth: Int): String {
        val allLines = visionText.textBlocks.flatMap { it.lines }
        if (allLines.isEmpty()) return visionText.text

        val sorted = allLines.sortedWith(
            compareBy<Text.Line> { it.boundingBox?.top ?: Int.MAX_VALUE }
                .thenBy { it.boundingBox?.left ?: Int.MAX_VALUE },
        )

        val rows = mutableListOf<MutableList<Text.Line>>()
        for (line in sorted) {
            val top = line.boundingBox?.top ?: 0
            val height = line.boundingBox?.height()?.coerceAtLeast(12) ?: 18
            val tolerance = (height * 0.6f).toInt().coerceIn(10, 28)

            val matchingRow = rows.lastOrNull { row ->
                val refTop = row.first().boundingBox?.top ?: 0
                kotlin.math.abs(top - refTop) <= tolerance
            }
            if (matchingRow != null) {
                matchingRow.add(line)
            } else {
                rows.add(mutableListOf(line))
            }
        }

        val columnGapThreshold = maxOf(45, (imageWidth * 0.08f).toInt())

        return rows.joinToString("\n") { row ->
            val ordered = row.sortedBy { it.boundingBox?.left ?: 0 }
            val sb = StringBuilder()
            ordered.forEachIndexed { idx, line ->
                val text = line.text.trim()
                if (text.isEmpty()) return@forEachIndexed
                if (sb.isNotEmpty()) {
                    val prevRight = ordered[idx - 1].boundingBox?.right ?: 0
                    val curLeft = line.boundingBox?.left ?: prevRight
                    val gap = curLeft - prevRight
                    if (gap > columnGapThreshold) {
                        sb.append("  ||  ")
                    } else {
                        sb.append("  ")
                    }
                }
                sb.append(text)
            }
            sb.toString()
        }
    }

    private fun countPdfPages(context: Context, uri: Uri): Int {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return 0
        return pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer -> renderer.pageCount }
        }
    }

    private fun renderSinglePdfPage(renderer: PdfRenderer, pageIndex: Int): Bitmap {
        return renderer.openPage(pageIndex).use { page ->
            val scale = 2
            val width = (page.width * scale).coerceIn(600, 1600)
            val height = (page.height * scale).coerceIn(800, 2200)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            bitmap
        }
    }

    /**
     * Quick single-invoice AI Auto-Fill from either a weighbridge/dharamkanta slip / bill photo
     * OR pasted WhatsApp order text (English / Hindi / Hinglish).
     * Preserves distinct Consignee (Ship To) fields when present and leaves them blank when absent
     * so the editor can accurately check/uncheck "Same as Billing Address".
     */
    suspend fun extractSingleOrderForAutoFill(
        context: Context,
        imageUri: Uri? = null,
        pastedText: String = "",
        sellerState: String,
        defaultBillType: BillType,
        sellerGstin: String = "",
    ): Result<Invoice> = withContext(Dispatchers.IO) {
        val result = when {
            imageUri != null -> extractFromImageUri(
                context = context,
                uri = imageUri,
                fileName = "smart_scan_photo.jpg",
                sellerState = sellerState,
                defaultBillType = defaultBillType,
                sellerGstin = sellerGstin,
            )
            pastedText.isNotBlank() -> extractFromArbitraryText(
                rawText = pastedText,
                fileName = "whatsapp_order.txt",
                sellerState = sellerState,
                defaultBillType = defaultBillType,
                sellerGstin = sellerGstin,
            )
            else -> Result.failure(IllegalArgumentException("Please pick a photo or paste order text first."))
        }
        result.mapCatching { drafts ->
            drafts.firstOrNull()?.invoice
                ?: throw IllegalStateException("No bill or order details could be extracted.")
        }
    }

    private fun buildExtractionPrompt(
        sellerState: String,
        defaultBillType: BillType,
        sellerGstin: String,
    ): String {
        val sellerStateCode = IndianGstCalculator.stateCodeFor(sellerState, sellerGstin)
        val sellerIdentityHint = buildString {
            append("Seller home state is \"$sellerState\"")
            if (sellerStateCode.isNotBlank()) append(" (State Code $sellerStateCode)")
            if (sellerGstin.isNotBlank()) append(", Seller own GSTIN is \"${sellerGstin.trim().uppercase(Locale.US)}\"")
            append(".")
        }
        return """
        Extract every Indian GST Tax Invoice (including Tally / Busy / Vyapar two-column layouts), weighbridge / dharamkanta weight slip, commercial bill, or WhatsApp order message (in English, Hindi, or Hinglish) into structured JSON.
        $sellerIdentityHint Default billType is "${defaultBillType.name}" unless clearly marked as a Purchase Bill or Sale Invoice.

        FOLLOW THESE STRICT EXTRACTION RULES:

        1. STRICT GOODS TABLE COLUMN SEPARATION (NEVER SHIFT QTY / RATE / AMOUNT):
           - Respect exact vertical column boundaries in the goods table (e.g. Sr. | Description of Goods | HSN/SAC | Qty | Rate | per | Amount):
             * description: ONLY the exact item / material name printed in the Description of Goods column (e.g. "20mm Grit", "MSAND", "DUST", "20MM", "10MM", "Rodi", "GSB"). NEVER output generic placeholders like "Goods / Material" when an item name is visible. Strip leading serial numbers like "1" or "1." and NEVER merge HSN or Qty into description.
             * hsnSac: 4 to 8 digit HSN/SAC code ONLY (e.g. "251710").
             * quantity: Exact decimal weight/qty from the "Qty" column (e.g. 43.995 or 3.10). NEVER multiply decimals by 100. If a weighbridge slip lists Net Weight in KG (e.g. 3100 kg) and rate is per TON/MT, convert Net Weight to exact Tons (3.10) with unit "TON".
             * rate: Per-unit price from the "Rate" column before tax (e.g. 730.00). NEVER pick the "Amount" or "Taxable Value" column as rate!
             * unit: Unit from the "per" / Unit column (e.g. TON, MT, KG, PCS, BAG).
             * taxableAmount: Line total before GST from the "Amount" column (e.g. 32116.35).
             * MANDATORY MATH CHECK: Verify abs((quantity * rate) - taxableAmount) < 5.0 before outputting!
           - Also extract summaryTaxableValue (the Taxable Value / Sub-Total before GST at the bottom of the table).

        2. STRICT TWO-COLUMN HEADER SEPARATION & BUYER vs SELLER GSTIN:
           - Indian GST invoices have TWO vertical header columns: Left column = Seller (top), Buyer (Bill To), Consignee (Ship To); Right column = Invoice No, Dated, Eway Bill, Mode/Terms of Payment, Delivery Note, Vehicle Number, Buyer's Order No., Date, Dispatched Document No., Delivery Note Date, Dispatched through, Destination, Terms of Delivery.
           - NEVER read straight across both columns into one field! Strip stray right-column labels such as "Buyer's Order No.", "Date", "Dispatched Document No.", "Delivery Note Date", "Dispatched through", or "Destination" from buyerName, buyerAddress, and consigneeAddress.
           - NEVER assign the Seller's own GSTIN (from the top Seller letterhead or configured Seller GSTIN "${sellerGstin.trim().uppercase(Locale.US)}") to buyerGstin. Extract buyerGstin ONLY from the "Buyer (Bill To)" block (e.g. "09CKOPS7953J1Z3").
           - Derive buyerState directly from the first 2 digits of buyerGstin (e.g. "09" -> "Uttar Pradesh", "08" -> "Rajasthan", "06" -> "Haryana", "07" -> "Delhi").

        3. PLACE OF SUPPLY & GST TYPE AUTO-DETECTION:
           - Place of Supply is determined by Buyer's State (from Buyer GSTIN/Address), NOT Seller's state.
           - Set taxType = "IGST" when Seller State Code != Buyer State Code (or IGST is printed on the bill), "CGST_SGST" when Seller State Code == Buyer State Code (or CGST+SGST is printed), and "EXEMPT" only if 0% tax.
           - gstRate is the TOTAL GST percentage (e.g. 5 for IGST 5% or CGST 2.5% + SGST 2.5%).

        4. CONSIGNEE (SHIP TO) EXTRACTION vs BLANK:
           - If the invoice has a distinct "Consignee (Ship To)" block (for example "Technocraft Ventures Limited, Kotputli, Rajasthan"), extract consigneeName, consigneeAddress, and consigneeState cleanly from that block.
           - If there is NO separate Consignee / Ship To section (or it is blank), return empty strings "" for consigneeName, consigneeAddress, and consigneeState. Do NOT copy Buyer into Consignee when absent.

        5. VEHICLE NUMBER & METADATA:
           - Explicitly extract vehicleNumber (e.g. "RJ32GD0192") from the invoice metadata boxes or weighbridge slip.
           - Leave invoiceNumber empty "" for weighbridge slips or WhatsApp orders that have no bill number.
        """.trimIndent()
    }

    private fun parseAiBatchJson(
        jsonString: String,
        fileName: String,
        sourceFormat: String,
        sellerState: String,
        defaultBillType: BillType,
        sellerGstin: String = "",
    ): List<BulkBillDraft> {
        val root = JSONObject(jsonString)
        val arr = root.optJSONArray("invoices") ?: return emptyList()
        val results = mutableListOf<BulkBillDraft>()
        val cleanSellerGstin = sellerGstin.trim().uppercase(Locale.US)

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val summaryTaxable = obj.optDouble("summaryTaxableValue", 0.0)
                .takeIf { it.isFinite() && it > 0.0 } ?: 0.0
            val itemsArr = obj.optJSONArray("items")
            val rawParsedItems = mutableListOf<Pair<InvoiceLineItem, Double>>()

            if (itemsArr != null) {
                for (j in 0 until itemsArr.length().coerceAtMost(50)) {
                    val itemObj = itemsArr.optJSONObject(j) ?: continue
                    val desc = itemObj.optString("description").trim()
                    if (desc.isEmpty()) continue
                    val qty = itemObj.optDouble("quantity", 1.0).let { if (it.isNaN() || it <= 0.0) 1.0 else it }
                    val rate = itemObj.optDouble("rate", 0.0).let { if (it.isNaN() || it < 0.0) 0.0 else it }
                    val extractedTaxable = itemObj.optDouble("taxableAmount", 0.0)
                        .takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                    val item = InvoiceLineItem(
                        description = desc.take(150),
                        hsnSac = itemObj.optString("hsnSac").trim().filter { it.isDigit() }.take(12),
                        quantity = qty,
                        unit = itemObj.optString("unit", "TON").trim().uppercase(Locale.US).ifBlank { "TON" }.take(20),
                        rate = rate,
                        gstRate = itemObj.optDouble("gstRate", 0.0).let { if (it.isNaN()) 0.0 else it.coerceIn(0.0, 100.0) },
                    )
                    rawParsedItems.add(item to extractedTaxable)
                }
            }

            val singleItem = rawParsedItems.size == 1
            val parsedItems = rawParsedItems.map { (rawItem, extractedTaxable) ->
                IndianGstCalculator.validateAndFixLineItemMath(
                    item = rawItem,
                    extractedTaxableAmount = extractedTaxable,
                    summaryTaxable = summaryTaxable,
                    singleItemInvoice = singleItem,
                )
            }.toMutableList()

            if (parsedItems.isEmpty()) {
                parsedItems.add(
                    InvoiceLineItem(description = "Goods / Material", quantity = 1.0, rate = 0.0, unit = "TON", gstRate = 0.0),
                )
            }

            // Strict Seller vs Buyer GSTIN separation
            val rawBuyerGstin = obj.optString("buyerGstin").trim().uppercase(Locale.US).take(25)
            val safeBuyerGstin = if (cleanSellerGstin.isNotBlank() && rawBuyerGstin == cleanSellerGstin) {
                ""
            } else {
                rawBuyerGstin
            }

            // Always derive Buyer State from Buyer GSTIN first 2 digits when valid
            val stateFromBuyerGstin = IndianGstCalculator.stateNameFromGstin(safeBuyerGstin)
            val rawBuyerState = stripRightColumnNoise(obj.optString("buyerState").trim())
            val buyerState = stateFromBuyerGstin.ifBlank {
                IndianGstCalculator.cleanStateName(rawBuyerState, safeBuyerGstin)
            }.ifBlank { sellerState }

            val sellerStateCode = IndianGstCalculator.stateCodeFor(sellerState, cleanSellerGstin)
            val buyerStateCode = IndianGstCalculator.stateCodeFor(buyerState, safeBuyerGstin)
            val hasPositiveGst = parsedItems.any { it.gstRate > 0.0 }
            val taxTypeStr = obj.optString("taxType").trim()
            val resolvedTaxType = when {
                !hasPositiveGst && taxTypeStr.equals("EXEMPT", ignoreCase = true) -> TaxType.EXEMPT
                sellerStateCode.isNotBlank() && buyerStateCode.isNotBlank() && hasPositiveGst ->
                    if (sellerStateCode == buyerStateCode) TaxType.CGST_SGST else TaxType.IGST
                taxTypeStr.isNotBlank() -> TaxType.fromRaw(taxTypeStr)
                else -> IndianGstCalculator.detectTaxType(sellerState, buyerState)
            }

            val rawBillType = obj.optString("billType").trim()
            val resolvedBillType = if (rawBillType.isNotBlank()) BillType.fromRaw(rawBillType) else defaultBillType

            val cleanBuyerName = stripRightColumnNoise(obj.optString("buyerName").trim())
                .ifBlank { "Scanned Party" }
                .take(150)
            val cleanBuyerAddress = stripRightColumnNoise(obj.optString("buyerAddress").trim()).take(400)
            val cleanBuyerCityPin = stripRightColumnNoise(obj.optString("buyerCityPin").trim()).take(150)
            val cleanConsigneeName = stripRightColumnNoise(obj.optString("consigneeName").trim()).take(150)
            val cleanConsigneeAddress = stripRightColumnNoise(obj.optString("consigneeAddress").trim()).take(400)
            val cleanConsigneeState = IndianGstCalculator.cleanStateName(
                stripRightColumnNoise(obj.optString("consigneeState").trim()),
            ).take(100)

            val invoice = IndianGstCalculator.recalculateInvoice(
                Invoice(
                    invoiceNumber = obj.optString("invoiceNumber").trim().take(50),
                    invoiceDate = obj.optString("invoiceDate").trim().ifBlank { IndianGstCalculator.todayFormatted() }.take(30),
                    billType = resolvedBillType.name,
                    paymentStatus = PaymentStatus.fromRaw(obj.optString("paymentStatus")).name,
                    paymentMode = obj.optString("paymentMode").trim().take(80),
                    source = InvoiceSource.BULK_AI.name,
                    ewayBillNumber = obj.optString("ewayBillNumber").trim().take(50),
                    deliveryNote = obj.optString("deliveryNote").trim().take(100),
                    vehicleNumber = obj.optString("vehicleNumber").trim().uppercase(Locale.US).replace(" ", "").take(40),
                    buyerName = cleanBuyerName,
                    buyerAddress = cleanBuyerAddress,
                    buyerCityPin = cleanBuyerCityPin,
                    buyerGstin = safeBuyerGstin,
                    buyerState = buyerState.take(100),
                    buyerMobile = obj.optString("buyerMobile").trim().take(30),
                    consigneeName = cleanConsigneeName,
                    consigneeAddress = cleanConsigneeAddress,
                    consigneeState = cleanConsigneeState,
                    buyerOrderNo = obj.optString("buyerOrderNo").trim().take(60),
                    buyerOrderDate = obj.optString("buyerOrderDate").trim().take(30),
                    dispatchDocNo = obj.optString("dispatchDocNo").trim().take(60),
                    deliveryNoteDate = obj.optString("deliveryNoteDate").trim().take(30),
                    dispatchedThrough = obj.optString("dispatchedThrough").trim().take(100),
                    destination = obj.optString("destination").trim().take(150),
                    termsOfDelivery = obj.optString("termsOfDelivery").trim().take(200),
                    taxType = resolvedTaxType.name,
                    items = parsedItems,
                ),
            )
            results.add(
                BulkBillDraft(
                    localId = UUID.randomUUID().toString(),
                    fileName = fileName,
                    sourceFormat = sourceFormat,
                    invoice = invoice,
                ),
            )
        }
        return results
    }

    private fun stripRightColumnNoise(raw: String): String {
        if (raw.isBlank()) return ""
        val cutRegex = Regex(
            """\s*(?:\|\|.*|\b(?:Buyer'?s?\s*Order\s*No\.?|Dispatched?\s*Document\s*No\.?|Dispatched?\s*Doc\.?\s*No\.?|Delivery\s*Note(?:\s*Date)?|Dispatched?\s*through|Terms\s*of\s*Delivery|Mode/Terms\s*of\s*Payment|E-?Way\s*Bill\s*No\.?|Vehicle\s*Number|Invoice\s*No\.?)\b.*|\bDate\s*[:\-]?\s*$)""",
            RegexOption.IGNORE_CASE,
        )
        return raw
            .replace(cutRegex, "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim(' ', ',', '-', ':', '|')
    }

    private fun decodeScaledBitmap(context: Context, uri: Uri, maxDimension: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
        if (maxSide <= 0) return null

        var sampleSize = 1
        while (maxSide / sampleSize > maxDimension) {
            sampleSize *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, opts)
        }
    }

    private fun renderPdfPagesToBitmaps(context: Context, uri: Uri, maxPages: Int): List<Bitmap> {
        val bitmaps = mutableListOf<Bitmap>()
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return bitmaps
        pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                val count = renderer.pageCount.coerceAtMost(maxPages)
                for (index in 0 until count) {
                    renderer.openPage(index).use { page ->
                        val scale = 2
                        val width = (page.width * scale).coerceAtMost(1400)
                        val height = (page.height * scale).coerceAtMost(2000)
                        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(bitmap)
                        canvas.drawColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bitmaps.add(bitmap)
                    }
                }
            }
        }
        return bitmaps
    }
}

package com.example.util

import com.example.model.BusinessProfile
import com.example.model.InventoryItem
import com.example.model.Invoice
import java.util.Locale

enum class VisitingCardDesign(
    val id: String,
    val title: String,
    val subtitle: String,
    val primaryColorInt: Int,
    val accentColorInt: Int,
    val bgColorInt: Int,
    val isDark: Boolean = false,
    val isPortrait: Boolean = false,
) {
    CLEAN_WHITE_BLUE(
        id = "CLEAN_WHITE_BLUE",
        title = "White & Blue",
        subtitle = "Soft blue left bar",
        primaryColorInt = 0xFF2563EB.toInt(),
        accentColorInt = 0xFF60A5FA.toInt(),
        bgColorInt = 0xFFFFFFFF.toInt(),
    ),
    MINIMAL_RECEIPT(
        id = "MINIMAL_RECEIPT",
        title = "Receipt Slip",
        subtitle = "Invoice-style item rows",
        primaryColorInt = 0xFF1E293B.toInt(),
        accentColorInt = 0xFF475569.toInt(),
        bgColorInt = 0xFFFDFCF9.toInt(),
    ),
    SOFT_GREEN_WHITE(
        id = "SOFT_GREEN_WHITE",
        title = "Green & White",
        subtitle = "Fresh stripe & checkmarks",
        primaryColorInt = 0xFF16A34A.toInt(),
        accentColorInt = 0xFF22C55E.toInt(),
        bgColorInt = 0xFFFFFFFF.toInt(),
    ),
    MODERN_DARK(
        id = "MODERN_DARK",
        title = "Modern Dark",
        subtitle = "Matte charcoal & sky blue",
        primaryColorInt = 0xFF1E242B.toInt(),
        accentColorInt = 0xFF38BDF8.toInt(),
        bgColorInt = 0xFF1E242B.toInt(),
        isDark = true,
    ),
    TWO_TONE_SPLIT(
        id = "TWO_TONE_SPLIT",
        title = "Two-Tone Split",
        subtitle = "Soft indigo & crisp white",
        primaryColorInt = 0xFF4F46E5.toInt(),
        accentColorInt = 0xFF818CF8.toInt(),
        bgColorInt = 0xFFFFFFFF.toInt(),
    ),
    QR_CODE_CARD(
        id = "QR_CODE_CARD",
        title = "QR Code Card",
        subtitle = "Scannable contact QR",
        primaryColorInt = 0xFF0F294A.toInt(),
        accentColorInt = 0xFF2563EB.toInt(),
        bgColorInt = 0xFFF8FAFC.toInt(),
    ),
    VERTICAL_MOBILE(
        id = "VERTICAL_MOBILE",
        title = "Vertical Card",
        subtitle = "Portrait mobile card",
        primaryColorInt = 0xFF1D4ED8.toInt(),
        accentColorInt = 0xFF38BDF8.toInt(),
        bgColorInt = 0xFFF4F6F9.toInt(),
        isPortrait = true,
    ),
    WARM_ORANGE_WHITE(
        id = "WARM_ORANGE_WHITE",
        title = "Orange & White",
        subtitle = "Warm corner accent",
        primaryColorInt = 0xFFEA580C.toInt(),
        accentColorInt = 0xFFFB923C.toInt(),
        bgColorInt = 0xFFFFFFFF.toInt(),
    ),
    ICON_ROW_BUSINESS(
        id = "ICON_ROW_BUSINESS",
        title = "Icon Row Card",
        subtitle = "Shop, Wholesale & Transport",
        primaryColorInt = 0xFF0F294A.toInt(),
        accentColorInt = 0xFF0284C7.toInt(),
        bgColorInt = 0xFFFFFFFF.toInt(),
    ),
    SOFT_GRAY_TEAL(
        id = "SOFT_GRAY_TEAL",
        title = "Gray & Teal",
        subtitle = "Minimal clean slate",
        primaryColorInt = 0xFF0D9488.toInt(),
        accentColorInt = 0xFF14B8A6.toInt(),
        bgColorInt = 0xFFF3F4F6.toInt(),
    ),
}

enum class BusinessCardCategory(val label: String) {
    SHOP("Shop"),
    WHOLESALE("Wholesale"),
    TRANSPORT("Transport"),
    SERVICES("Services"),
}

data class VisitingCardData(
    val companyName: String,
    val ownerName: String,
    val tagline: String,
    val featuredItems: List<String>,
    val mobile: String,
    val email: String,
    val address: String,
    val cityState: String,
    val logoBase64: String = "",
    val activeCategories: Set<BusinessCardCategory> = setOf(
        BusinessCardCategory.SHOP,
        BusinessCardCategory.WHOLESALE,
        BusinessCardCategory.TRANSPORT,
        BusinessCardCategory.SERVICES,
    ),
) {
    val fullAddress: String
        get() = listOfNotNull(
            address.trim().takeIf { it.isNotBlank() },
            cityState.trim().takeIf { it.isNotBlank() },
        ).joinToString(", ")

    val qrTargetUri: String
        get() {
            val digits = mobile.filter { it.isDigit() }
            return when {
                digits.length >= 10 -> "tel:+91${digits.takeLast(10)}"
                email.isNotBlank() -> "mailto:${email.trim().take(24)}"
                else -> companyName.trim().take(28).ifBlank { "KhataBill" }
            }
        }

    companion object {
        /**
         * Inspects the user's real inventory items and past billed items so the visiting card
         * automatically describes what the business actually sells (e.g., 20mm Grit, M-Sand / Dust,
         * GSB, Cement, Hardware, Transport) with ZERO generic "GST" text.
         */
        fun fromBusinessContext(
            profile: BusinessProfile?,
            inventoryItems: List<InventoryItem>,
            invoices: List<Invoice>,
            fallbackName: String = "",
            fallbackEmail: String = "",
        ): VisitingCardData {
            val firm = profile?.effectiveFirmName()
                ?.takeIf { it.isNotBlank() && !it.equals("My Business", ignoreCase = true) }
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

            val detectedItems = extractTopSoldItems(inventoryItems, invoices)
            val inferredTagline = buildSmartTagline(firm, detectedItems)
            val displayItems = if (detectedItems.isNotEmpty()) {
                detectedItems.take(3)
            } else {
                inferDefaultHighlightRows(firm)
            }

            return VisitingCardData(
                companyName = firm,
                ownerName = owner,
                tagline = inferredTagline,
                featuredItems = displayItems,
                mobile = phone,
                email = profile?.email?.trim()?.ifBlank { fallbackEmail.trim() } ?: fallbackEmail.trim(),
                address = profile?.address?.trim().orEmpty(),
                cityState = cityStateParts,
                logoBase64 = profile?.logoBase64.orEmpty(),
                activeCategories = inferCategories(firm, detectedItems),
            )
        }

        private fun extractTopSoldItems(
            inventoryItems: List<InventoryItem>,
            invoices: List<Invoice>,
        ): List<String> {
            val freqMap = LinkedHashMap<String, Pair<String, Int>>()
            fun addItem(raw: String, weight: Int) {
                val cleaned = raw
                    .replace(Regex("(?i)\\b(gst|cgst|sgst|igst|hsn)\\b.*"), "")
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .trim('-', ',', '.', '/')
                if (cleaned.length < 2) return
                val key = cleaned.lowercase(Locale.US)
                val prev = freqMap[key]
                if (prev == null) {
                    freqMap[key] = cleaned to weight
                } else {
                    freqMap[key] = prev.first to (prev.second + weight)
                }
            }
            // Real billed items carry higher priority because they represent what the firm actively sells
            for (inv in invoices) {
                for (line in inv.items) {
                    addItem(line.description, weight = 3)
                }
            }
            for (stock in inventoryItems) {
                addItem(stock.name, weight = 1)
            }
            return freqMap.values
                .sortedByDescending { it.second }
                .map { it.first }
                .take(5)
        }

        private fun buildSmartTagline(firmName: String, items: List<String>): String {
            val combined = (firmName + " " + items.joinToString(" ")).lowercase(Locale.US)
            val isTransport = combined.contains("transport") || combined.contains("logistics") || combined.contains("carriers")
            val isBuildingMaterial = listOf("grit", "rodi", "sand", "dust", "gsb", "stone", "crusher", "bajri", "cement", "brick", "aggregate")
                .any { combined.contains(it) }
            val isHardware = listOf("steel", "tmt", "sariya", "pipe", "paint", "hardware", "tiles", "marble", "plywood")
                .any { combined.contains(it) }
            val isAgroGrocery = listOf("kirana", "grain", "wheat", "rice", "oil", "sugar", "dal", "flour", "atta", "masala")
                .any { combined.contains(it) }

            return when {
                items.isNotEmpty() -> {
                    val topThree = items.take(3).joinToString(" • ")
                    when {
                        isTransport && !topThree.lowercase(Locale.US).contains("transport") ->
                            "Deals in: $topThree & Transport"
                        isBuildingMaterial ->
                            "Supplier: $topThree"
                        else ->
                            "Deals in: $topThree"
                    }
                }
                isTransport -> "Building Material Supply & Transport Services"
                isBuildingMaterial -> "Building Materials & Aggregate Supplier"
                isHardware -> "Hardware, Iron & Building Materials"
                isAgroGrocery -> "Wholesale & Retail General Merchants"
                else -> "Quality Products & Reliable Business Services"
            }
        }

        private fun inferDefaultHighlightRows(firmName: String): List<String> {
            val lower = firmName.lowercase(Locale.US)
            return when {
                lower.contains("transport") || lower.contains("crusher") || lower.contains("stone") ->
                    listOf("Building Materials", "Bulk Supply", "Timely Transport")
                lower.contains("traders") || lower.contains("enterprises") ->
                    listOf("Wholesale Supply", "Quality Materials", "Timely Delivery")
                else ->
                    listOf("Quality Products", "Best Wholesale Rates", "Trusted Service")
            }
        }

        private fun inferCategories(firmName: String, items: List<String>): Set<BusinessCardCategory> {
            val text = (firmName + " " + items.joinToString(" ")).lowercase(Locale.US)
            val result = mutableSetOf<BusinessCardCategory>()
            if (text.contains("transport") || text.contains("logistics") || text.contains("grit") || text.contains("sand") || text.contains("dust")) {
                result.add(BusinessCardCategory.TRANSPORT)
                result.add(BusinessCardCategory.WHOLESALE)
            }
            if (text.contains("traders") || text.contains("wholesale") || text.contains("agency") || text.contains("supplier")) {
                result.add(BusinessCardCategory.WHOLESALE)
            }
            if (text.contains("store") || text.contains("mart") || text.contains("shop") || text.contains("hardware")) {
                result.add(BusinessCardCategory.SHOP)
            }
            if (text.contains("service") || text.contains("works") || text.contains("solution")) {
                result.add(BusinessCardCategory.SERVICES)
            }
            return if (result.isEmpty()) BusinessCardCategory.entries.toSet() else result
        }
    }
}

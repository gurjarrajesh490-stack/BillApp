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
) {
    LUXURY_GOLD_CHARCOAL(
        id = "LUXURY_GOLD_CHARCOAL",
        title = "Gold & Charcoal",
        subtitle = "Luxury ribbon & gold icons",
        primaryColorInt = 0xFF2D333B.toInt(),
        accentColorInt = 0xFFC59B38.toInt(),
        bgColorInt = 0xFFFAF9F6.toInt(),
    ),
    HEXA_ORANGE_BLACK(
        id = "HEXA_ORANGE_BLACK",
        title = "Hexa Orange",
        subtitle = "3D pattern orange & black",
        primaryColorInt = 0xFFF58A1F.toInt(),
        accentColorInt = 0xFF0C0E11.toInt(),
        bgColorInt = 0xFF0C0E11.toInt(),
        isDark = true,
    ),
    GEOMETRIC_CYAN_PEAK(
        id = "GEOMETRIC_CYAN_PEAK",
        title = "Cyan Peak",
        subtitle = "Bold geometric peaks",
        primaryColorInt = 0xFF141D28.toInt(),
        accentColorInt = 0xFF1CB5E0.toInt(),
        bgColorInt = 0xFFFFFFFF.toInt(),
    ),
    ROYAL_WAVE_INDIGO(
        id = "ROYAL_WAVE_INDIGO",
        title = "Royal Wave",
        subtitle = "Flowing indigo & gold wave",
        primaryColorInt = 0xFF1E1B4B.toInt(),
        accentColorInt = 0xFF4F46E5.toInt(),
        bgColorInt = 0xFFFFFFFF.toInt(),
    ),
    MIDNIGHT_GOLD_LUXURY(
        id = "MIDNIGHT_GOLD_LUXURY",
        title = "Midnight Gold",
        subtitle = "Obsidian & faceted gold",
        primaryColorInt = 0xFF0D1117.toInt(),
        accentColorInt = 0xFFD4AF37.toInt(),
        bgColorInt = 0xFF0D1117.toInt(),
        isDark = true,
    ),
    CRIMSON_DIAGONAL_PRO(
        id = "CRIMSON_DIAGONAL_PRO",
        title = "Crimson Slash",
        subtitle = "Angled charcoal & crimson",
        primaryColorInt = 0xFF18181B.toInt(),
        accentColorInt = 0xFFDC2626.toInt(),
        bgColorInt = 0xFFFFFFFF.toInt(),
    ),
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
) {
    val fullAddress: String
        get() = listOfNotNull(
            address.trim().takeIf { it.isNotBlank() },
            cityState.trim().takeIf { it.isNotBlank() },
        ).joinToString(", ")

    companion object {
        /**
         * Reads the business's real inventory items and past billed items to automatically
         * describe what the business sells with ZERO generic "GST" text.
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
    }
}

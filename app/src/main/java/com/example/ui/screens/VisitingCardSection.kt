package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.BusinessProfile
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.util.VisitingCardData
import com.example.util.VisitingCardDesign
import com.example.util.VisitingCardRenderer
import kotlinx.coroutines.launch

@Composable
fun VisitingCardSection(
    profile: BusinessProfile?,
    inventoryItems: List<InventoryItem> = emptyList(),
    invoices: List<Invoice> = emptyList(),
    fallbackOwnerName: String,
    fallbackEmail: String,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val initialData = remember(profile, inventoryItems, invoices, fallbackOwnerName, fallbackEmail) {
        VisitingCardData.fromBusinessContext(
            profile = profile,
            inventoryItems = inventoryItems,
            invoices = invoices,
            fallbackName = fallbackOwnerName,
            fallbackEmail = fallbackEmail,
        )
    }

    var selectedDesign by remember { mutableStateOf(VisitingCardDesign.CLEAN_WHITE_BLUE) }
    var companyName by remember(initialData) { mutableStateOf(initialData.companyName) }
    var ownerName by remember(initialData) { mutableStateOf(initialData.ownerName) }
    var itemsText by remember(initialData) { mutableStateOf(initialData.featuredItems.joinToString(", ")) }
    var tagline by remember(initialData) { mutableStateOf(initialData.tagline) }
    var mobile by remember(initialData) { mutableStateOf(initialData.mobile) }
    var email by remember(initialData) { mutableStateOf(initialData.email) }
    var address by remember(initialData) { mutableStateOf(initialData.address) }
    var cityState by remember(initialData) { mutableStateOf(initialData.cityState) }
    var working by remember { mutableStateOf(false) }

    val parsedItems = remember(itemsText) {
        itemsText
            .split(",", "•", "\n")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .take(4)
    }

    val cardData = remember(
        companyName,
        ownerName,
        parsedItems,
        tagline,
        mobile,
        email,
        address,
        cityState,
        initialData.logoBase64,
        initialData.activeCategories,
    ) {
        VisitingCardData(
            companyName = companyName.trim().ifBlank { "YOUR BUSINESS NAME" },
            ownerName = ownerName.trim(),
            tagline = tagline.trim().ifBlank {
                if (parsedItems.isNotEmpty()) "Deals in: ${parsedItems.take(3).joinToString(" • ")}"
                else "Quality Supply & Reliable Services"
            },
            featuredItems = parsedItems,
            mobile = mobile.trim(),
            email = email.trim(),
            address = address.trim(),
            cityState = cityState.trim(),
            logoBase64 = initialData.logoBase64,
            activeCategories = initialData.activeCategories,
        )
    }

    // Live high-res preview bitmap — exact 1:1 match with exported PNG
    val previewBitmap = remember(cardData, selectedDesign) {
        VisitingCardRenderer.renderBitmap(
            data = cardData,
            design = selectedDesign,
            scale = 0.72f,
        ).asImageBitmap()
    }

    val savePngLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png"),
        onResult = { uri ->
            if (uri != null) {
                scope.launch {
                    working = true
                    val res = VisitingCardRenderer.saveVisitingCardPngToUri(context, uri, cardData, selectedDesign)
                    working = false
                    res.onSuccess {
                        onShowMessage("Visiting Card saved to phone storage!")
                    }.onFailure { err ->
                        onShowMessage(err.localizedMessage ?: "Failed to save Visiting Card.")
                    }
                }
            }
        },
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Live Visiting Card Preview (Landscape 1.75:1 or Portrait 0.67:1 for Vertical Card)
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Card(
                shape = RoundedCornerShape(16.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = if (selectedDesign.isPortrait) {
                    Modifier.widthIn(max = 268.dp).fillMaxWidth().testTag("visiting_card_live_preview")
                } else {
                    Modifier.fillMaxWidth().testTag("visiting_card_live_preview")
                },
            ) {
                Image(
                    bitmap = previewBitmap,
                    contentDescription = "Live Visiting Card Preview — ${selectedDesign.title}",
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(if (selectedDesign.isPortrait) 860f / 1280f else 1400f / 800f),
                )
            }
        }

        // 2. Share & Save Action Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = {
                    if (working) return@Button
                    scope.launch {
                        working = true
                        val res = VisitingCardRenderer.shareVisitingCardPng(context, cardData, selectedDesign)
                        working = false
                        res.onFailure { err ->
                            onShowMessage(err.localizedMessage ?: "Could not share Visiting Card.")
                        }
                    }
                },
                enabled = !working,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .testTag("visiting_card_share_button"),
            ) {
                if (working) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text("Share Card", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }

            OutlinedButton(
                onClick = {
                    if (working) return@OutlinedButton
                    val safeName = cardData.companyName
                        .replace(Regex("[^A-Za-z0-9]+"), "_")
                        .trim('_')
                        .take(20)
                        .ifBlank { "KhataBill" }
                    savePngLauncher.launch("${safeName}_VisitingCard.png")
                },
                enabled = !working,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(50.dp)
                    .testTag("visiting_card_download_button"),
            ) {
                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Save PNG", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
        }

        // 3. Choose 10 Simple Designs
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Choose Design (10 Simple Designs)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                itemsIndexed(VisitingCardDesign.entries) { idx, design ->
                    VisitingCardDesignThumb(
                        index = idx + 1,
                        design = design,
                        selected = design == selectedDesign,
                        onClick = { selectedDesign = design },
                    )
                }
            }
        }

        // 4. Smart Auto-Detected Items Banner + Quick Edit Form
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Customize Card Details (कार्ड डिटेल्स बदलें)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )

                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Items auto-detected from your bills & stock (clean non-GST card). Edit anytime below.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }

                OutlinedTextField(
                    value = companyName,
                    onValueChange = { companyName = it },
                    label = { Text("Firm / Business Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("vc_company_input"),
                )
                OutlinedTextField(
                    value = ownerName,
                    onValueChange = { ownerName = it },
                    label = { Text("Owner / Contact Person Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("vc_owner_input"),
                )
                OutlinedTextField(
                    value = itemsText,
                    onValueChange = {
                        itemsText = it
                        val list = it.split(",", "•").map { s -> s.trim() }.filter { s -> s.isNotBlank() }.take(3)
                        if (list.isNotEmpty()) {
                            tagline = "Deals in: ${list.joinToString(" • ")}"
                        }
                    },
                    label = { Text("Items You Sell (comma separated)") },
                    placeholder = { Text("e.g. 20mm Grit, M-Sand / Dust, 10mm Grit") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("vc_items_input"),
                )
                OutlinedTextField(
                    value = tagline,
                    onValueChange = { tagline = it },
                    label = { Text("Card Tagline (auto-filled from your items)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("vc_tagline_input"),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = mobile,
                        onValueChange = { mobile = it },
                        label = { Text("Phone") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.weight(1f).testTag("vc_mobile_input"),
                    )
                    OutlinedTextField(
                        value = cityState,
                        onValueChange = { cityState = it },
                        label = { Text("City & State") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("vc_city_state_input"),
                    )
                }
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth().testTag("vc_email_input"),
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Shop / Office Address") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth().testTag("vc_address_input"),
                )
            }
        }
    }
}

@Composable
private fun VisitingCardDesignThumb(
    index: Int,
    design: VisitingCardDesign,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val primary = Color(design.primaryColorInt)
    val accent = Color(design.accentColorInt)
    val bg = Color(design.bgColorInt)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 2.2.dp else 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .width(136.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("visiting_card_design_${design.id.lowercase()}"),
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(bg)
                    .border(0.8.dp, Color(0xFFCBD5E1), RoundedCornerShape(8.dp)),
            ) {
                when (design) {
                    VisitingCardDesign.CLEAN_WHITE_BLUE -> {
                        Row(Modifier.fillMaxSize()) {
                            Box(Modifier.width(10.dp).fillMaxHeight().background(primary))
                            Box(Modifier.width(3.dp).fillMaxHeight().background(accent.copy(alpha = 0.5f)))
                        }
                    }
                    VisitingCardDesign.MINIMAL_RECEIPT -> {
                        Column(
                            Modifier.fillMaxSize().padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Box(Modifier.fillMaxWidth().height(3.dp).background(primary))
                            Box(Modifier.fillMaxWidth(0.75f).height(2.dp).background(accent.copy(alpha = 0.5f)))
                            Box(Modifier.fillMaxWidth(0.60f).height(2.dp).background(accent.copy(alpha = 0.4f)))
                            Box(Modifier.fillMaxWidth(0.80f).height(2.dp).background(accent.copy(alpha = 0.4f)))
                        }
                    }
                    VisitingCardDesign.SOFT_GREEN_WHITE -> {
                        Box(Modifier.fillMaxWidth().height(8.dp).background(primary))
                        Row(
                            Modifier.align(Alignment.CenterStart).padding(start = 10.dp, top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            repeat(3) {
                                Box(Modifier.size(10.dp).clip(CircleShape).background(accent))
                            }
                        }
                    }
                    VisitingCardDesign.MODERN_DARK -> {
                        Box(Modifier.fillMaxWidth().height(5.dp).background(accent))
                        Box(
                            Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 10.dp)
                                .width(34.dp)
                                .height(4.dp)
                                .background(accent),
                        )
                    }
                    VisitingCardDesign.TWO_TONE_SPLIT -> {
                        Row(Modifier.fillMaxSize()) {
                            Box(Modifier.width(50.dp).fillMaxHeight().background(primary))
                        }
                    }
                    VisitingCardDesign.QR_CODE_CARD -> {
                        Box(Modifier.fillMaxWidth().height(5.dp).background(primary))
                        Icon(
                            imageVector = Icons.Filled.QrCode2,
                            contentDescription = null,
                            tint = primary,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .padding(end = 10.dp, top = 4.dp)
                                .size(30.dp),
                        )
                    }
                    VisitingCardDesign.VERTICAL_MOBILE -> {
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .width(36.dp)
                                .height(52.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White)
                                .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(6.dp)),
                        ) {
                            Box(Modifier.fillMaxWidth().height(20.dp).background(primary))
                        }
                    }
                    VisitingCardDesign.WARM_ORANGE_WHITE -> {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .size(26.dp)
                                .background(primary, RoundedCornerShape(bottomStart = 20.dp)),
                        )
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(5.dp)
                                .background(primary),
                        )
                    }
                    VisitingCardDesign.ICON_ROW_BUSINESS -> {
                        Row(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(18.dp)
                                .background(Color(0xFFF1F5F9))
                                .padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            repeat(4) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
                            }
                        }
                    }
                    VisitingCardDesign.SOFT_GRAY_TEAL -> {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White),
                        ) {
                            Box(
                                Modifier
                                    .padding(4.dp)
                                    .width(5.dp)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(primary),
                            )
                        }
                    }
                }
                if (selected) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(18.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Selected",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(3.dp),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "$index. ${design.title}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = design.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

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

    var selectedDesign by remember { mutableStateOf(VisitingCardDesign.LUXURY_GOLD_CHARCOAL) }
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
        // 1. Live Studio Visiting Card Preview
        Card(
            shape = RoundedCornerShape(16.dp),
            elevation = CardDefaults.cardElevation(defaultElevation = 6.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("visiting_card_live_preview"),
        ) {
            Image(
                bitmap = previewBitmap,
                contentDescription = "Live Visiting Card Preview — ${selectedDesign.title}",
                contentScale = ContentScale.FillWidth,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.75f),
            )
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

        // 3. Choose Unique Studio Designs (Only the 6 Bespoke Unique Cards)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Choose Unique Design (6 Studio Cards)",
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
            .width(142.dp)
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
                    .height(64.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(bg)
                    .border(0.8.dp, Color(0xFFCBD5E1), RoundedCornerShape(8.dp)),
            ) {
                when (design) {
                    VisitingCardDesign.LUXURY_GOLD_CHARCOAL -> {
                        Row(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                                .height(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Box(Modifier.weight(0.36f).fillMaxHeight().background(accent))
                            Box(Modifier.weight(0.64f).fillMaxHeight().background(primary))
                        }
                    }
                    VisitingCardDesign.HEXA_ORANGE_BLACK -> {
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.fillMaxWidth().weight(0.5f).background(primary))
                            Box(Modifier.fillMaxWidth().weight(0.5f).background(accent))
                        }
                        Box(
                            Modifier
                                .align(Alignment.Center)
                                .size(15.dp)
                                .background(Color.White, RoundedCornerShape(3.dp))
                                .border(1.5.dp, accent, RoundedCornerShape(3.dp)),
                        )
                    }
                    VisitingCardDesign.GEOMETRIC_CYAN_PEAK -> {
                        Box(
                            Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth(0.54f)
                                .height(10.dp)
                                .background(primary),
                        )
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 6.dp)
                                .size(24.dp)
                                .background(accent, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)),
                        )
                        Box(
                            Modifier
                                .align(Alignment.TopStart)
                                .padding(start = 8.dp, top = 14.dp)
                                .size(8.dp)
                                .background(accent, RoundedCornerShape(2.dp)),
                        )
                    }
                    VisitingCardDesign.ROYAL_WAVE_INDIGO -> {
                        Box(
                            Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .width(52.dp)
                                .background(Color(0xFFF59E0B), RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)),
                        )
                        Box(
                            Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .width(46.dp)
                                .background(primary, RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)),
                        )
                    }
                    VisitingCardDesign.MIDNIGHT_GOLD_LUXURY -> {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(5.dp)
                                .border(1.3.dp, accent, RoundedCornerShape(4.dp)),
                        )
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .size(22.dp)
                                .background(accent.copy(alpha = 0.35f), RoundedCornerShape(bottomStart = 22.dp)),
                        )
                    }
                    VisitingCardDesign.CRIMSON_DIAGONAL_PRO -> {
                        Box(
                            Modifier
                                .align(Alignment.CenterStart)
                                .fillMaxHeight()
                                .width(52.dp)
                                .background(accent, RoundedCornerShape(bottomEnd = 26.dp)),
                        )
                        Box(
                            Modifier
                                .align(Alignment.CenterStart)
                                .fillMaxHeight()
                                .width(45.dp)
                                .background(primary, RoundedCornerShape(bottomEnd = 26.dp)),
                        )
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

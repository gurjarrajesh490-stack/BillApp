package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.billing.SubscriptionCatalog
import com.example.billing.UserTier
import com.example.model.AppSubscriptionSettings
import com.example.model.IndianMobileHelper
import com.example.model.OFFER_MODE_OFFER
import com.example.model.OFFER_MODE_STANDARD
import com.example.model.RegisteredUserEntry
import com.example.util.SubscriptionCalculator

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminPanelScreen(
    userEmail: String,
    registeredUsers: List<RegisteredUserEntry>,
    subscriptionSettings: AppSubscriptionSettings,
    busy: Boolean,
    onSaveSubscriptionSettings: (AppSubscriptionSettings) -> Unit,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }

    // Hard guard: Strictly allow ONLY gurjarrajesh490@gmail.com
    if (!SubscriptionCalculator.isAppAdminEmail(userEmail)) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    title = { Text("Restricted") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            },
        ) { pad ->
            Column(
                modifier = Modifier.fillMaxSize().padding(pad).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Access restricted to authorized Admin account.", style = MaterialTheme.typography.titleMedium)
            }
        }
        return
    }

    var selectedTab by remember { mutableStateOf(0) } // 0 = Users Directory, 1 = Offers & Subscription Control

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Admin Panel (एडमिन पैनल)", fontWeight = FontWeight.Bold)
                        Text(
                            text = userEmail,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("admin_panel_back_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPad)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                    icon = { Icon(Icons.Filled.People, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("admin_tab_users"),
                ) {
                    Text("Users (${registeredUsers.size})")
                }
                SegmentedButton(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                    icon = { Icon(Icons.Filled.Campaign, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    modifier = Modifier.testTag("admin_tab_offers"),
                ) {
                    Text("Offers & Plans")
                }
            }

            if (selectedTab == 0) {
                AdminUsersDirectoryTab(
                    users = registeredUsers,
                    onShowMessage = onShowMessage,
                )
            } else {
                AdminOffersControlTab(
                    settings = subscriptionSettings,
                    busy = busy,
                    onSave = onSaveSubscriptionSettings,
                )
            }
        }
    }
}

@Composable
private fun AdminUsersDirectoryTab(
    users: List<RegisteredUserEntry>,
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf("ALL") } // ALL, PAID, FREE

    val totalCount = users.size
    val paidCount = remember(users) { users.count { it.isPaidActive } }
    val freeCount = totalCount - paidCount

    val filteredUsers = remember(users, searchQuery, filterMode) {
        val q = searchQuery.trim().lowercase()
        users.filter { u ->
            val matchesFilter = when (filterMode) {
                "PAID" -> u.isPaidActive
                "FREE" -> !u.isPaidActive
                else -> true
            }
            val matchesQuery = q.isEmpty() ||
                u.firmName.lowercase().contains(q) ||
                u.mobileNumber.lowercase().contains(q) ||
                u.email.lowercase().contains(q) ||
                u.displayName.lowercase().contains(q) ||
                u.currentPlan.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("admin_users_list"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 32.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AdminSummaryStatCard(
                    label = "Total Users",
                    value = totalCount.toString(),
                    modifier = Modifier.weight(1f).testTag("admin_stat_total"),
                )
                AdminSummaryStatCard(
                    label = "Paid",
                    value = paidCount.toString(),
                    highlight = true,
                    modifier = Modifier.weight(1f).testTag("admin_stat_paid"),
                )
                AdminSummaryStatCard(
                    label = "Free",
                    value = freeCount.toString(),
                    modifier = Modifier.weight(1f).testTag("admin_stat_free"),
                )
            }
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search Firm Name, Mobile, or Email...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("admin_users_search_input"),
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = filterMode == "ALL",
                    onClick = { filterMode = "ALL" },
                    label = { Text("All ($totalCount)") },
                )
                FilterChip(
                    selected = filterMode == "PAID",
                    onClick = { filterMode = "PAID" },
                    label = { Text("Paid ($paidCount)") },
                )
                FilterChip(
                    selected = filterMode == "FREE",
                    onClick = { filterMode = "FREE" },
                    label = { Text("Free ($freeCount)") },
                )
            }
        }

        if (filteredUsers.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "No registered users match your current search/filter.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
        } else {
            items(filteredUsers, key = { it.uid }) { entry ->
                AdminUserCard(
                    entry = entry,
                    onCall = { tenDigits -> launchDialer(context, tenDigits, onShowMessage) },
                    onWhatsApp = { tenDigits -> launchWhatsApp(context, tenDigits, onShowMessage) },
                )
            }
        }
    }
}

@Composable
private fun AdminSummaryStatCard(
    label: String,
    value: String,
    highlight: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (highlight) {
                MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = if (highlight) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AdminUserCard(
    entry: RegisteredUserEntry,
    onCall: (String) -> Unit,
    onWhatsApp: (String) -> Unit,
) {
    val tenDigits = remember(entry.mobileNumber) { IndianMobileHelper.extractTenDigits(entry.mobileNumber) }
    val hasValidPhone = tenDigits.length == 10
    val planDisplay = remember(entry.currentPlan) {
        val parsed = UserTier.fromProductId(entry.currentPlan)
        if (parsed != null) {
            "${parsed.first.titleEn} • ${parsed.second.labelEn}"
        } else {
            "Free Plan (1 User)"
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.firmName.ifBlank { "Firm Name Not Set" },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (entry.displayName.isNotBlank()) {
                        Text(
                            text = entry.displayName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = entry.email.ifBlank { "No email" },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    color = if (entry.isPaidActive) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = if (entry.isPaidActive) "Active" else "Free",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (entry.isPaidActive) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Plan: $planDisplay",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (hasValidPhone) "+91 $tenDigits" else "No Mobile",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                )
            }

            if (hasValidPhone) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { onCall(tenDigits) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).height(44.dp),
                    ) {
                        Icon(Icons.Filled.Call, contentDescription = "Call user", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Call")
                    }
                    FilledTonalButton(
                        onClick = { onWhatsApp(tenDigits) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).height(44.dp),
                    ) {
                        Icon(Icons.Filled.Chat, contentDescription = "WhatsApp user", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("WhatsApp")
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminOffersControlTab(
    settings: AppSubscriptionSettings,
    busy: Boolean,
    onSave: (AppSubscriptionSettings) -> Unit,
) {
    var offerBannerEnabled by remember { mutableStateOf(settings.offerBannerEnabled) }
    var offerTitle by remember { mutableStateOf(settings.offerTitle) }
    var discountBadgeText by remember { mutableStateOf(settings.discountBadgeText) }
    var offerExpiryDate by remember { mutableStateOf(settings.offerExpiryDate) }
    var activeOfferMode by remember { mutableStateOf(settings.activeOfferMode) }
    var activeOfferId by remember { mutableStateOf(settings.activeOfferId) }
    var planOfferModes by remember { mutableStateOf(settings.planOfferModes) }
    var tier1Enabled by remember { mutableStateOf(settings.tier1Enabled) }
    var tier2Enabled by remember { mutableStateOf(settings.tier2Enabled) }
    var tier3Enabled by remember { mutableStateOf(settings.tier3Enabled) }
    var tier4Enabled by remember { mutableStateOf(settings.tier4Enabled) }
    var tier5Enabled by remember { mutableStateOf(settings.tier5Enabled) }

    LaunchedEffect(settings) {
        offerBannerEnabled = settings.offerBannerEnabled
        offerTitle = settings.offerTitle
        discountBadgeText = settings.discountBadgeText
        offerExpiryDate = settings.offerExpiryDate
        activeOfferMode = settings.activeOfferMode
        activeOfferId = settings.activeOfferId
        planOfferModes = AppSubscriptionSettings.defaultPlanOfferModes(settings.activeOfferMode) + settings.planOfferModes
        tier1Enabled = settings.tier1Enabled
        tier2Enabled = settings.tier2Enabled
        tier3Enabled = settings.tier3Enabled
        tier4Enabled = settings.tier4Enabled
        tier5Enabled = settings.tier5Enabled
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 1. Global Offer Banner Card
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Global Offer Banner (ऑफ़र बैनर)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Instantly show/hide banner for all app users",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = offerBannerEnabled,
                        onCheckedChange = { offerBannerEnabled = it },
                        modifier = Modifier.testTag("admin_offer_banner_switch"),
                    )
                }

                OutlinedTextField(
                    value = offerTitle,
                    onValueChange = { offerTitle = it.take(150) },
                    label = { Text("Offer Title (ऑफ़र हेडिंग)") },
                    placeholder = { Text("e.g., Festive Business Offer") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("admin_offer_title_input"),
                )
                OutlinedTextField(
                    value = discountBadgeText,
                    onValueChange = { discountBadgeText = it.take(100) },
                    label = { Text("Discount Badge Text") },
                    placeholder = { Text("Special Offer - Extra 15% Off") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("admin_offer_badge_input"),
                )
                OutlinedTextField(
                    value = offerExpiryDate,
                    onValueChange = { offerExpiryDate = it.take(40) },
                    label = { Text("Expiry Date (अंतिम तिथि)") },
                    placeholder = { Text("e.g., 31 Dec 2026") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("admin_offer_expiry_input"),
                )
            }
        }

        // 2. Active Play Billing Base Plan / Offer ID Switcher (8 plans)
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.AdminPanelSettings,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Play Billing Base Plan / Offer Switcher",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Text(
                    text = "Switch each of the 10 Play Store plans (1, 2, 3, 4 & 5 Users) between \"standard\" base plan and \"offer\" promotional offer ID so UI labels and Google Play checkout always match.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = activeOfferMode == OFFER_MODE_STANDARD,
                        onClick = {
                            activeOfferMode = OFFER_MODE_STANDARD
                            planOfferModes = AppSubscriptionSettings.defaultPlanOfferModes(OFFER_MODE_STANDARD)
                        },
                        label = { Text("All Standard") },
                        modifier = Modifier.weight(1f).testTag("admin_all_standard_chip"),
                    )
                    FilterChip(
                        selected = activeOfferMode == OFFER_MODE_OFFER,
                        onClick = {
                            activeOfferMode = OFFER_MODE_OFFER
                            planOfferModes = AppSubscriptionSettings.defaultPlanOfferModes(OFFER_MODE_OFFER)
                        },
                        label = { Text("All Offer") },
                        modifier = Modifier.weight(1f).testTag("admin_all_offer_chip"),
                    )
                }

                OutlinedTextField(
                    value = activeOfferId,
                    onValueChange = { activeOfferId = it.take(60) },
                    label = { Text("Play Console Offer ID / Tag") },
                    placeholder = { Text("offer") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                HorizontalDivider()

                SubscriptionCatalog.ALL_PLAY_PRODUCT_IDS.forEach { productId ->
                    val currentMode = planOfferModes[productId] ?: activeOfferMode
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = productId,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = currentMode == OFFER_MODE_STANDARD,
                                onClick = {
                                    planOfferModes = planOfferModes + (productId to OFFER_MODE_STANDARD)
                                },
                                label = { Text("standard") },
                            )
                            FilterChip(
                                selected = currentMode == OFFER_MODE_OFFER,
                                onClick = {
                                    planOfferModes = planOfferModes + (productId to OFFER_MODE_OFFER)
                                },
                                label = { Text("offer") },
                            )
                        }
                    }
                }
            }
        }

        // 3. Tier Visibility Toggles
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "Tier Visibility Toggles (प्लान दिखाएँ / छिपाएँ)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                TierVisibilityRow("1 User (₹30/mo | ₹324/yr)", tier1Enabled) { tier1Enabled = it }
                TierVisibilityRow("2 Users (₹50/mo | ₹540/yr)", tier2Enabled) { tier2Enabled = it }
                TierVisibilityRow("3 Users (₹70/mo | ₹756/yr)", tier3Enabled) { tier3Enabled = it }
                TierVisibilityRow("4 Users (₹90/mo | ₹972/yr)", tier4Enabled) { tier4Enabled = it }
                TierVisibilityRow("5 Users (₹100/mo | ₹1,080/yr)", tier5Enabled) { tier5Enabled = it }
            }
        }

        Button(
            onClick = {
                onSave(
                    AppSubscriptionSettings(
                        offerBannerEnabled = offerBannerEnabled,
                        offerTitle = offerTitle.trim(),
                        discountBadgeText = discountBadgeText.trim(),
                        offerExpiryDate = offerExpiryDate.trim(),
                        activeOfferMode = activeOfferMode,
                        activeOfferId = activeOfferId.trim().ifBlank { "offer" },
                        planOfferModes = planOfferModes,
                        tier1Enabled = tier1Enabled,
                        tier2Enabled = tier2Enabled,
                        tier3Enabled = tier3Enabled,
                        tier4Enabled = tier4Enabled,
                        tier5Enabled = tier5Enabled,
                    ),
                )
            },
            enabled = !busy,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("admin_save_subscription_settings_button"),
        ) {
            Icon(Icons.Filled.Save, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (busy) "Saving..." else "Save Settings (Live Sync to All Users)")
        }
    }
}

@Composable
private fun TierVisibilityRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun launchDialer(context: Context, tenDigits: String, onShowMessage: (String) -> Unit) {
    val safeDigits = tenDigits.filter { it.isDigit() }.takeLast(10)
    if (safeDigits.length != 10) {
        onShowMessage("Invalid 10-digit mobile number.")
        return
    }
    val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:+91$safeDigits")).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { onShowMessage("No phone dialer app available on this device.") }
}

private fun launchWhatsApp(context: Context, tenDigits: String, onShowMessage: (String) -> Unit) {
    val safeDigits = tenDigits.filter { it.isDigit() }.takeLast(10)
    if (safeDigits.length != 10) {
        onShowMessage("Invalid 10-digit mobile number.")
        return
    }
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/91$safeDigits")).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    runCatching { context.startActivity(intent) }
        .onFailure { onShowMessage("Could not open WhatsApp on this device.") }
}

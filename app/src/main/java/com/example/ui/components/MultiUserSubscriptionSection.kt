package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Shop
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.billing.BillingConnectionStatus
import com.example.billing.BillingCycle
import com.example.billing.EntitlementSource
import com.example.billing.SubscriptionCatalog
import com.example.billing.SubscriptionEntitlement
import com.example.billing.SubscriptionPlanOption
import com.example.billing.UserTier
import com.example.model.AppSubscriptionSettings
import com.example.model.BusinessProfile
import com.example.model.OFFER_MODE_OFFER
import com.example.model.TeamMember
import com.example.model.TeamRole
import com.example.model.WorkspaceLink
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatPlanExpirySummary(
    entitlement: SubscriptionEntitlement,
    profile: BusinessProfile? = null,
): String {
    val formatter = SimpleDateFormat("dd MMM yyyy", Locale("en", "IN"))
    val now = System.currentTimeMillis()
    if (entitlement.isPaidPlan) {
        val cycleDays = if (entitlement.billingCycle == BillingCycle.YEARLY) 365L else 30L
        val baseMillis = entitlement.updatedAtMillis.takeIf { it > 0L } ?: now
        val computedExpiry = maxOf(
            profile?.subscriptionExpiresMillis ?: 0L,
            baseMillis + cycleDays * 86_400_000L,
        )
        val formattedDate = formatter.format(Date(computedExpiry))
        return if (entitlement.autoRenewing) {
            "Expiry / Renewal: $formattedDate (Auto-renew)"
        } else {
            "Valid till: $formattedDate"
        }
    }
    val subExp = profile?.subscriptionExpiresMillis ?: 0L
    if (subExp > now) {
        return "Valid till: ${formatter.format(Date(subExp))}"
    }
    val trialEnd = profile?.trialEndMillis ?: 0L
    if (trialEnd > now) {
        return "Free Trial Ends: ${formatter.format(Date(trialEnd))}"
    }
    return "Validity: Free Plan (No Expiry • Upgrade anytime)"
}

@Composable
fun MultiUserSubscriptionSection(
    entitlement: SubscriptionEntitlement,
    appSubscriptionSettings: AppSubscriptionSettings,
    billingConnectionStatus: BillingConnectionStatus,
    playStatusMessage: String,
    monthlyPlans: List<SubscriptionPlanOption>,
    yearlyPlans: List<SubscriptionPlanOption>,
    teamMembers: List<TeamMember>,
    sharedWorkspaces: List<WorkspaceLink>,
    activeWorkspaceOwnerId: String,
    signedInUserId: String,
    isWorkspaceOwner: Boolean,
    isAppAdmin: Boolean,
    isCloudSignedIn: Boolean,
    busy: Boolean,
    openTestModeSignal: Int,
    onOpenAdminPanel: () -> Unit,
    onSwitchWorkspace: (String) -> Unit,
    onPurchasePlan: (SubscriptionPlanOption) -> Unit,
    onRestorePurchases: () -> Unit,
    onSimulateTestPlan: (UserTier, BillingCycle) -> Unit,
    onResetToFreePlan: () -> Unit,
    onAddTeamMember: (name: String, email: String, mobile: String, role: TeamRole) -> Unit,
    onDeleteTeamMember: (TeamMember) -> Unit,
    profile: BusinessProfile? = null,
    showAdminEntryCard: Boolean = true,
    showTeamSection: Boolean = true,
) {
    var selectedCycle by remember(entitlement.billingCycle) {
        mutableStateOf(entitlement.billingCycle ?: BillingCycle.MONTHLY)
    }
    var selectedTier by remember(entitlement.tier) {
        mutableStateOf(entitlement.tier ?: UserTier.USERS_1)
    }
    var userPickerExpanded by remember { mutableStateOf(false) }
    var showTestModeSheet by remember { mutableStateOf(false) }
    var lastHandledSignal by remember { mutableStateOf(openTestModeSignal) }
    var showAddMemberDialog by remember { mutableStateOf(false) }

    val allowTestMode = BuildConfig.DEBUG
    if (allowTestMode && openTestModeSignal != lastHandledSignal) {
        lastHandledSignal = openTestModeSignal
        showTestModeSheet = true
    }

    val rawVisiblePlans = if (selectedCycle == BillingCycle.MONTHLY) monthlyPlans else yearlyPlans
    val visiblePlans = remember(rawVisiblePlans, appSubscriptionSettings) {
        rawVisiblePlans.filter { appSubscriptionSettings.isTierEnabled(it.tier) }
    }
    val activeSelectedPlan = remember(visiblePlans, selectedTier) {
        visiblePlans.firstOrNull { it.tier == selectedTier } ?: visiblePlans.firstOrNull()
    }
    val activeStaffCount = remember(teamMembers) { teamMembers.count { it.active } }
    val seatsUsed = 1 + activeStaffCount
    val seatLimit = entitlement.userLimit.coerceAtLeast(1)
    val canAddMoreUsers = seatsUsed < seatLimit

    // Admin Panel entry card — STRICTLY visible ONLY to gurjarrajesh490@gmail.com
    if (showAdminEntryCard && isAppAdmin && isCloudSignedIn) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)),
            border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().testTag("open_admin_panel_card"),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.AdminPanelSettings,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(24.dp),
                    )
                    Column {
                        Text(
                            text = "Admin Panel (एडमिन पैनल)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Users Directory, Offers & Play Billing Control",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
                Button(
                    onClick = onOpenAdminPanel,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(44.dp).testTag("open_admin_panel_button"),
                ) {
                    Text("Open")
                }
            }
        }
    }

    // Section Header
    Text(
        text = "MULTI-USER PLANS & GOOGLE PLAY BILLING (प्लान व टीम)",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 6.dp),
    )

    // Real-Time Global Offer Banner (controlled by Admin in app_config/subscription_settings)
    if (appSubscriptionSettings.offerBannerEnabled) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f)),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag("global_offer_banner"),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Campaign,
                    contentDescription = "Special Offer",
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (appSubscriptionSettings.offerTitle.isNotBlank()) {
                        Text(
                            text = appSubscriptionSettings.offerTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                    if (appSubscriptionSettings.discountBadgeText.isNotBlank()) {
                        Text(
                            text = appSubscriptionSettings.discountBadgeText,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    if (appSubscriptionSettings.offerExpiryDate.isNotBlank()) {
                        Text(
                            text = "Valid till: ${appSubscriptionSettings.offerExpiryDate}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                        )
                    }
                }
            }
        }
    }

    // 1. Shared Workspace Switcher (visible when invited as team staff)
    if (isCloudSignedIn && sharedWorkspaces.isNotEmpty()) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth().testTag("workspace_switcher_card"),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.SwapHoriz,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Switch Business Workspace",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = activeWorkspaceOwnerId == signedInUserId,
                        onClick = { onSwitchWorkspace(signedInUserId) },
                        label = { Text("My Business") },
                        modifier = Modifier.testTag("workspace_chip_own"),
                    )
                }
                sharedWorkspaces.forEach { link ->
                    val isCurrent = activeWorkspaceOwnerId == link.ownerUid
                    Surface(
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = link.ownerCompanyName.ifBlank { "Shared Business" },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "Role: ${TeamRole.fromRaw(link.role).displayName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            FilledTonalButton(
                                onClick = { onSwitchWorkspace(link.ownerUid) },
                                enabled = !isCurrent,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("workspace_switch_${link.ownerUid}"),
                            ) {
                                Text(if (isCurrent) "Active" else "Open")
                            }
                        }
                    }
                }
            }
        }
    }

    // 2. Current Plan Status Card + Restore Purchases + Test Mode Button
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (entitlement.isPaidPlan) {
                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
            },
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().testTag("subscription_status_card"),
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = if (entitlement.isPaidPlan) {
                            Icons.Filled.WorkspacePremium
                        } else {
                            Icons.Filled.Person
                        },
                        contentDescription = null,
                        tint = if (entitlement.isPaidPlan) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(22.dp),
                    )
                    Column {
                        Text(
                            text = entitlement.statusTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("current_plan_status_badge"),
                        )
                        Text(
                            text = entitlement.statusSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Surface(
                    color = when (entitlement.source) {
                        EntitlementSource.GOOGLE_PLAY -> MaterialTheme.colorScheme.tertiaryContainer
                        EntitlementSource.TEST_MODE -> MaterialTheme.colorScheme.secondaryContainer
                        EntitlementSource.FREE -> MaterialTheme.colorScheme.surfaceVariant
                    },
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = entitlement.source.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = when (entitlement.source) {
                            EntitlementSource.GOOGLE_PLAY -> MaterialTheme.colorScheme.onTertiaryContainer
                            EntitlementSource.TEST_MODE -> MaterialTheme.colorScheme.onSecondaryContainer
                            EntitlementSource.FREE -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            // Plan Expiry / Renewal Date Row
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().testTag("plan_expiry_date_row"),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.CalendarMonth,
                        contentDescription = "Plan expiry date",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = remember(entitlement, profile) {
                            formatPlanExpirySummary(entitlement, profile)
                        },
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            // Seat usage indicator
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Team Users Used (यूज़र लिमिट)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "$seatsUsed / $seatLimit ${if (seatLimit == 1) "User" else "Users"}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (seatsUsed > seatLimit) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                }
                LinearProgressIndicator(
                    progress = { (seatsUsed.toFloat() / seatLimit.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                )
            }

            // Restore Purchases & Test Mode Action Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onRestorePurchases,
                    enabled = !busy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("restore_purchases_button"),
                ) {
                    Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Restore Purchases", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (allowTestMode) {
                    FilledTonalButton(
                        onClick = { showTestModeSheet = true },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("open_test_mode_drawer_button"),
                    ) {
                        Icon(Icons.Filled.Science, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Test Mode")
                    }
                }
            }

            Text(
                text = playStatusMessage,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    // Upgrade Plan Section Heading
    Text(
        text = "UPGRADE / CHANGE PLAN (प्लान अपग्रेड करें)",
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 4.dp),
    )

    // 3. Billing Cycle Toggle (Monthly vs Yearly with "Save 10%" badge)
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().testTag("billing_cycle_toggle"),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            BillingCycleToggleTab(
                title = "Monthly (मासिक)",
                badgeText = null,
                selected = selectedCycle == BillingCycle.MONTHLY,
                onClick = { selectedCycle = BillingCycle.MONTHLY },
                modifier = Modifier.weight(1f).testTag("cycle_toggle_monthly"),
            )
            BillingCycleToggleTab(
                title = "Yearly (वार्षिक)",
                badgeText = "Save 10%",
                selected = selectedCycle == BillingCycle.YEARLY,
                onClick = { selectedCycle = BillingCycle.YEARLY },
                modifier = Modifier.weight(1f).testTag("cycle_toggle_yearly"),
            )
        }
    }

    // 4. Interactive User Count Picker (Tap "Users" -> Choose 1, 2, 3, 4, or 5 Users -> View Selected Plan)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (visiblePlans.isEmpty() || activeSelectedPlan == null) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Plans are currently paused by admin. Please check back shortly.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        } else {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(
                    width = 1.5.dp,
                    color = if (userPickerExpanded) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    },
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().testTag("users_selector_dropdown_card"),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { userPickerExpanded = !userPickerExpanded }
                            .padding(horizontal = 14.dp, vertical = 14.dp)
                            .testTag("users_selector_toggle_row"),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Group,
                                    contentDescription = "Select users",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(8.dp).size(20.dp),
                                )
                            }
                            Column {
                                Text(
                                    text = "Users (कितने यूज़र चाहिए?)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = "${activeSelectedPlan.tier.titleEn} • ${activeSelectedPlan.formattedPrice}${activeSelectedPlan.formattedPeriod}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = if (userPickerExpanded) "Close" else "Choose",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Icon(
                                    imageVector = if (userPickerExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                    contentDescription = if (userPickerExpanded) "Hide user choices" else "Show user choices",
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = userPickerExpanded) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                                .testTag("users_choice_options_panel"),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                            Text(
                                text = "Select User Plan (यूज़र की संख्या चुनें):",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            visiblePlans.forEach { option ->
                                val isChosen = option.tier == activeSelectedPlan.tier
                                Surface(
                                    onClick = {
                                        selectedTier = option.tier
                                        userPickerExpanded = false
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (isChosen) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                    },
                                    border = BorderStroke(
                                        width = if (isChosen) 1.5.dp else 1.dp,
                                        color = if (isChosen) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                        },
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("user_choice_${option.tier.userLimit}"),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.weight(1f),
                                        ) {
                                            Icon(
                                                imageVector = if (isChosen) Icons.Filled.CheckCircle else Icons.Filled.Person,
                                                contentDescription = null,
                                                tint = if (isChosen) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                                modifier = Modifier.size(18.dp),
                                            )
                                            Column {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                ) {
                                                    Text(
                                                        text = "${option.tier.titleEn} (${option.tier.titleHi})",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = if (isChosen) FontWeight.Bold else FontWeight.SemiBold,
                                                    )
                                                    if (option.tier.badge != null) {
                                                        Surface(
                                                            color = MaterialTheme.colorScheme.tertiaryContainer,
                                                            shape = RoundedCornerShape(6.dp),
                                                        ) {
                                                            Text(
                                                                text = option.tier.badge,
                                                                style = MaterialTheme.typography.labelSmall,
                                                                fontWeight = FontWeight.Bold,
                                                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = "${option.formattedPrice}${option.formattedPeriod}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            if (option.formattedOriginalPrice != null) {
                                                Text(
                                                    text = option.formattedOriginalPrice,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    textDecoration = TextDecoration.LineThrough,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Selected User Plan Detail Card
            val isActivePlan = entitlement.isActive && entitlement.productId == activeSelectedPlan.productId
            val planOfferMode = appSubscriptionSettings.offerModeForProduct(activeSelectedPlan.productId)
            TierPlanCard(
                plan = activeSelectedPlan,
                isActive = isActivePlan,
                isOfferActive = planOfferMode == OFFER_MODE_OFFER,
                offerBadgeLabel = appSubscriptionSettings.discountBadgeText.ifBlank { "Offer" },
                isPlayLive = billingConnectionStatus == BillingConnectionStatus.CONNECTED_LIVE &&
                    activeSelectedPlan.isLivePlayProductLoaded,
                busy = busy,
                onSelect = { onPurchasePlan(activeSelectedPlan) },
            )
        }
    }

    // Google Play compliance footer note
    Text(
        text = "Subscriptions are billed securely via Google Play Store. Cancel or switch user tiers anytime from Google Play Subscriptions.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )

    // 5. Multi-User Team Staff Management Card (enforces tier userLimit)
    if (showTeamSection && isWorkspaceOwner) {
        StaffMultiUserManagementSection(
            entitlement = entitlement,
            teamMembers = teamMembers,
            sharedWorkspaces = sharedWorkspaces,
            activeWorkspaceOwnerId = activeWorkspaceOwnerId,
            signedInUserId = signedInUserId,
            isWorkspaceOwner = isWorkspaceOwner,
            isCloudSignedIn = isCloudSignedIn,
            busy = busy,
            showWorkspaceSwitcher = false,
            onSwitchWorkspace = onSwitchWorkspace,
            onAddTeamMember = onAddTeamMember,
            onDeleteTeamMember = onDeleteTeamMember,
        )
    }

    if (allowTestMode && showTestModeSheet) {
        PlayBillingTestModeSheet(
            currentEntitlement = entitlement,
            initialCycle = selectedCycle,
            statusNote = playStatusMessage,
            onSimulateTier = onSimulateTestPlan,
            onResetToFree = onResetToFreePlan,
            onDismiss = { showTestModeSheet = false },
        )
    }
}

@Composable
fun StaffMultiUserManagementSection(
    entitlement: SubscriptionEntitlement,
    teamMembers: List<TeamMember>,
    sharedWorkspaces: List<WorkspaceLink>,
    activeWorkspaceOwnerId: String,
    signedInUserId: String,
    isWorkspaceOwner: Boolean,
    isCloudSignedIn: Boolean,
    busy: Boolean,
    showWorkspaceSwitcher: Boolean = true,
    onSwitchWorkspace: (String) -> Unit,
    onAddTeamMember: (name: String, email: String, mobile: String, role: TeamRole) -> Unit,
    onDeleteTeamMember: (TeamMember) -> Unit,
) {
    var showAddMemberDialog by remember { mutableStateOf(false) }
    val activeStaffCount = remember(teamMembers) { teamMembers.count { it.active } }
    val seatsUsed = 1 + activeStaffCount
    val seatLimit = entitlement.userLimit.coerceAtLeast(1)
    val canAddMoreUsers = seatsUsed < seatLimit

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (showWorkspaceSwitcher && isCloudSignedIn && sharedWorkspaces.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().testTag("staff_workspace_switcher_card"),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Shared Business Workspaces (स्टाफ लॉगिन)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = activeWorkspaceOwnerId == signedInUserId,
                            onClick = { onSwitchWorkspace(signedInUserId) },
                            label = { Text("My Business") },
                        )
                    }
                    sharedWorkspaces.forEach { link ->
                        val isCurrent = activeWorkspaceOwnerId == link.ownerUid
                        Surface(
                            color = if (isCurrent) {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = link.ownerCompanyName.ifBlank { "Shared Business" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "Role: ${TeamRole.fromRaw(link.role).displayName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                FilledTonalButton(
                                    onClick = { onSwitchWorkspace(link.ownerUid) },
                                    enabled = !isCurrent,
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text(if (isCurrent) "Active" else "Open")
                                }
                            }
                        }
                    }
                }
            }
        }

        if (isWorkspaceOwner) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().testTag("team_members_card"),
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Group,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Column {
                                Text(
                                    text = "Staff Gmail Access ($seatsUsed/$seatLimit Seats)",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text(
                                    text = if (seatLimit > 1) {
                                        "Add staff Gmail IDs so they can login with Google & bill"
                                    } else {
                                        "Upgrade to 2, 3, 4, or 5 Users plan to add staff Gmail IDs"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        FilledTonalButton(
                            onClick = { showAddMemberDialog = true },
                            enabled = !busy && canAddMoreUsers,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.height(48.dp).testTag("add_team_member_button"),
                        ) {
                            Icon(Icons.Filled.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Staff")
                        }
                    }

                    if (!canAddMoreUsers) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = if (seatLimit == 1) {
                                    "Your current plan allows 1 User (Owner only). Upgrade to a 2, 3, 4, or 5 Users plan in My Plan to add staff Gmail IDs."
                                } else {
                                    "All $seatLimit user seats are used. Upgrade to a higher user tier to add more staff Gmail IDs."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }

                    if (teamMembers.isNotEmpty()) {
                        HorizontalDivider()
                        teamMembers.forEach { member ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = member.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                        Text(
                                            text = "${member.email} • ${TeamRole.fromRaw(member.role).displayName}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteTeamMember(member) },
                                        modifier = Modifier.testTag("delete_member_${member.id}"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Delete,
                                            contentDescription = "Remove ${member.name}",
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                        }
                    } else if (seatLimit > 1) {
                        Text(
                            text = "No staff added yet. Tap \"Add Staff\" above and enter your staff member's Gmail ID — once they sign in with Google, they will automatically see your business.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    if (showAddMemberDialog) {
        AddStaffDialog(
            onDismiss = { showAddMemberDialog = false },
            onSave = { name, email, mobile, role ->
                showAddMemberDialog = false
                onAddTeamMember(name, email, mobile, role)
            },
        )
    }
}

@Composable
private fun BillingCycleToggleTab(
    title: String,
    badgeText: String?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(11.dp),
        color = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0f),
        shadowElevation = if (selected) 2.dp else 0.dp,
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)) else null,
        modifier = modifier.height(48.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!badgeText.isNullOrBlank()) {
                Spacer(Modifier.width(6.dp))
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TierPlanCard(
    plan: SubscriptionPlanOption,
    isActive: Boolean,
    isOfferActive: Boolean,
    offerBadgeLabel: String,
    isPlayLive: Boolean,
    busy: Boolean,
    onSelect: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        border = BorderStroke(
            width = if (isActive || plan.tier.badge != null) 1.5.dp else 1.dp,
            color = when {
                isActive -> MaterialTheme.colorScheme.tertiary
                plan.tier.badge != null -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                else -> MaterialTheme.colorScheme.outlineVariant
            },
        ),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().testTag("plan_card_${plan.productId}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = plan.tier.titleEn,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        if (plan.tier.badge != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = plan.tier.badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = "${plan.tier.titleHi} • ${plan.tier.subtitle}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = plan.formattedPrice,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = plan.formattedPeriod,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                    if (plan.formattedOriginalPrice != null && plan.savingsInr > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = plan.formattedOriginalPrice,
                                style = MaterialTheme.typography.labelSmall,
                                textDecoration = TextDecoration.LineThrough,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "10% off • Save ${SubscriptionCatalog.formatInrWhole(plan.savingsInr)}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (isOfferActive) {
                        "Play ID: ${plan.productId} • Offer: $offerBadgeLabel"
                    } else {
                        "Play ID: ${plan.productId}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isOfferActive) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (isActive) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = "Active plan",
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Current Plan",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }

            Button(
                onClick = onSelect,
                enabled = !busy && !isActive,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("subscribe_btn_${plan.productId}"),
            ) {
                Icon(
                    imageVector = if (isActive) Icons.Filled.CheckCircle else Icons.Filled.Shop,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        isActive -> "Active Plan (${plan.tier.userLimit} ${if (plan.tier.userLimit == 1) "User" else "Users"})"
                        isPlayLive -> "Subscribe via Google Play • ${plan.formattedPrice}${plan.formattedPeriod}"
                        else -> "Choose ${plan.tier.titleEn} • ${plan.formattedPrice}${plan.formattedPeriod}"
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AddStaffDialog(
    onDismiss: () -> Unit,
    onSave: (name: String, email: String, mobile: String, role: TeamRole) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var mobile by remember { mutableStateOf("") }
    var selectedRole by remember { mutableStateOf(TeamRole.BILLING_STAFF) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Team Member (स्टाफ जोड़ें)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter your staff member's Google account email. After signing in, they can switch directly to your business workspace.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Staff Name *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("team_dialog_name_input"),
                )
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Staff Gmail Address *") },
                    placeholder = { Text("staff@gmail.com") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("team_dialog_email_input"),
                )
                OutlinedTextField(
                    value = mobile,
                    onValueChange = { mobile = it },
                    label = { Text("Mobile Number") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Role", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    TeamRole.entries.forEach { role ->
                        FilterChip(
                            selected = selectedRole == role,
                            onClick = { selectedRole = role },
                            label = { Text(role.displayName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), email.trim(), mobile.trim(), selectedRole) },
                enabled = name.isNotBlank() && email.contains("@"),
                modifier = Modifier.testTag("team_dialog_save_button"),
            ) {
                Text("Add Staff")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

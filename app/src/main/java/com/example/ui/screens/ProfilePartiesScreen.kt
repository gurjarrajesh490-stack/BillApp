package com.example.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.CardGiftcard
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.billing.BillingConnectionStatus
import com.example.billing.BillingCycle
import com.example.billing.SubscriptionCatalog
import com.example.billing.SubscriptionEntitlement
import com.example.billing.SubscriptionPlanOption
import com.example.billing.UserTier
import com.example.model.AppSubscriptionSettings
import com.example.model.BusinessProfile
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.InvoiceTemplate
import com.example.model.Party
import com.example.model.PartyType
import com.example.model.TeamMember
import com.example.model.TeamRole
import com.example.model.UiState
import com.example.model.WorkspaceLink
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.security.AppSecurityManager
import com.example.ui.components.CompleteBusinessProfileCard
import com.example.ui.components.GoogleProfileAvatar
import com.example.ui.components.MultiUserSubscriptionSection
import com.example.ui.components.SecuritySettingsSection
import com.example.ui.components.StaffMultiUserManagementSection
import com.example.ui.components.formatPlanExpirySummary
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream

private enum class SettingsSection(val title: String) {
    MENU("Settings"),
    PROFILE("Business Profile (व्यापार प्रोफ़ाइल)"),
    SECURITY("Security & App Lock (सुरक्षा)"),
    VISITING_CARD("Visiting Card (विज़िटिंग कार्ड)"),
    PLAN("My Plan & Upgrade (मेरा प्लान)"),
    STAFF("Multi-User Staff Login (स्टाफ)"),
    PARTIES("Parties Directory (पार्टी लिस्ट)"),
}

@Composable
fun ProfilePartiesScreen(
    profileState: UiState<BusinessProfile?>,
    partiesState: UiState<List<Party>>,
    userEmail: String,
    userDisplayName: String = "",
    userPhotoUrl: String = "",
    isCloudSignedIn: Boolean = false,
    isSigningIn: Boolean = false,
    busy: Boolean,
    aiSmartScanEnabled: Boolean = true,
    onToggleAiSmartScan: (Boolean) -> Unit = {},
    onQuickTriggerAiScan: () -> Unit = {},
    onOpenBulkUpload: () -> Unit = {},
    onOpenBulkPdfExport: () -> Unit = {},
    onSaveProfile: (BusinessProfile) -> Unit,
    onSaveParty: (Party) -> Unit,
    onDeleteParty: (String) -> Unit,
    onSignInWithGoogle: () -> Unit = {},
    onSignOut: () -> Unit,
    onBackupData: () -> Unit = {},
    onRestoreBackup: () -> Unit = {},
    onSyncLocalToCloud: () -> Unit = {},
    onReferApp: () -> Unit = {},
    onOpenTemplates: () -> Unit = {},
    onScanSampleBillForProfile: suspend (Uri) -> Result<BusinessProfile> = {
        Result.failure(UnsupportedOperationException("Sample bill scan unavailable"))
    },
    billingEntitlement: SubscriptionEntitlement = SubscriptionEntitlement(),
    billingConnectionStatus: BillingConnectionStatus = BillingConnectionStatus.IDLE,
    playBillingStatusMessage: String = "",
    monthlyPlans: List<SubscriptionPlanOption> = SubscriptionCatalog.buildPlansForCycle(BillingCycle.MONTHLY),
    yearlyPlans: List<SubscriptionPlanOption> = SubscriptionCatalog.buildPlansForCycle(BillingCycle.YEARLY),
    openTestModeSignal: Int = 0,
    teamMembers: List<TeamMember> = emptyList(),
    sharedWorkspaces: List<WorkspaceLink> = emptyList(),
    activeWorkspaceOwnerId: String = "",
    signedInUserId: String = "",
    isWorkspaceOwner: Boolean = true,
    onSwitchWorkspace: (String) -> Unit = {},
    onPurchasePlan: (SubscriptionPlanOption) -> Unit = {},
    onRestorePurchases: () -> Unit = {},
    onSimulateTestPlan: (UserTier, BillingCycle) -> Unit = { _, _ -> },
    onResetToFreePlan: () -> Unit = {},
    onAddTeamMember: (name: String, email: String, mobile: String, role: TeamRole) -> Unit = { _, _, _, _ -> },
    onDeleteTeamMember: (TeamMember) -> Unit = {},
    appSubscriptionSettings: AppSubscriptionSettings = AppSubscriptionSettings(),
    isAppAdmin: Boolean = false,
    onOpenAdminPanel: () -> Unit = {},
    onCompleteQuickProfile: (firmName: String, mobileNumber: String) -> Unit = { _, _ -> },
    onDeleteAccount: () -> Unit = {},
    onShowMessage: (String) -> Unit = {},
    inventoryItems: List<InventoryItem> = emptyList(),
    invoices: List<Invoice> = emptyList(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var activeSection by remember { mutableStateOf(SettingsSection.MENU) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showDeleteAccountDialog by remember { mutableStateOf(false) }
    val currentProfile = (profileState as? UiState.Success)?.data
    val parties = (partiesState as? UiState.Success)?.data ?: emptyList()

    if (activeSection != SettingsSection.MENU) {
        BackHandler { activeSection = SettingsSection.MENU }
    }

    var companyName by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var city by remember { mutableStateOf("") }
    var state by remember { mutableStateOf("Rajasthan") }
    var email by remember { mutableStateOf("") }
    var gstin by remember { mutableStateOf("") }
    var mobile by remember { mutableStateOf("") }
    var bankName by remember { mutableStateOf("") }
    var accountNo by remember { mutableStateOf("") }
    var ifscCode by remember { mutableStateOf("") }
    var panNo by remember { mutableStateOf("") }
    var declaration by remember { mutableStateOf(BusinessProfile.DEFAULT_DECLARATION) }
    var jurisdiction by remember { mutableStateOf("") }
    var signatoryName by remember { mutableStateOf("Authorised Signatory") }
    var invoicePrefix by remember { mutableStateOf("") }
    var nextInvoiceText by remember { mutableStateOf("1001") }
    var logoBase64 by remember { mutableStateOf("") }
    var signatureBase64 by remember { mutableStateOf("") }
    var lastSyncedKey by remember { mutableStateOf("") }

    LaunchedEffect(currentProfile) {
        val syncKey = currentProfile?.let {
            "${it.updatedAt?.seconds ?: 0}:${it.nextInvoiceNumber}:${it.companyName}:${it.city}:${it.jurisdiction}:${it.mobileNumber}"
        } ?: ""
        if (currentProfile != null && syncKey != lastSyncedKey) {
            companyName = currentProfile.companyName
            address = currentProfile.address
            city = currentProfile.city
            state = currentProfile.state.ifBlank { "Rajasthan" }
            email = currentProfile.email
            gstin = currentProfile.gstin
            mobile = currentProfile.mobile.ifBlank { currentProfile.mobileNumber }
            bankName = currentProfile.bankName
            accountNo = currentProfile.accountNo
            ifscCode = currentProfile.ifscCode
            panNo = currentProfile.panNo
            declaration = currentProfile.declaration.ifBlank { BusinessProfile.DEFAULT_DECLARATION }
            jurisdiction = currentProfile.jurisdiction
            signatoryName = currentProfile.signatoryName.ifBlank { "Authorised Signatory" }
            invoicePrefix = currentProfile.invoicePrefix
            nextInvoiceText = currentProfile.nextInvoiceNumber.toString()
            logoBase64 = currentProfile.logoBase64
            signatureBase64 = currentProfile.signatureBase64
            lastSyncedKey = syncKey
        }
    }

    val logoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                encodeCompressedImageBase64(context, uri, maxSize = 240)?.let { logoBase64 = it }
            }
        },
    )

    val signaturePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                encodeCompressedImageBase64(context, uri, maxSize = 280)?.let { signatureBase64 = it }
            }
        },
    )

    var isScanningSampleBill by remember { mutableStateOf(false) }
    var sampleBillStatusMessage by remember { mutableStateOf<String?>(null) }

    val sampleBillProfilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            if (uri != null) {
                scope.launch {
                    isScanningSampleBill = true
                    sampleBillStatusMessage = null
                    val result = onScanSampleBillForProfile(uri)
                    isScanningSampleBill = false
                    result.onSuccess { extracted ->
                        if (extracted.companyName.isNotBlank() && !extracted.companyName.equals("My Business", ignoreCase = true)) {
                            companyName = extracted.companyName
                        }
                        if (extracted.address.isNotBlank()) address = extracted.address
                        if (extracted.city.isNotBlank()) city = extracted.city
                        if (extracted.state.isNotBlank()) state = extracted.state
                        if (extracted.gstin.isNotBlank()) gstin = extracted.gstin
                        if (extracted.mobile.isNotBlank()) mobile = extracted.mobile
                        if (extracted.email.isNotBlank()) email = extracted.email
                        if (extracted.bankName.isNotBlank()) bankName = extracted.bankName
                        if (extracted.accountNo.isNotBlank()) accountNo = extracted.accountNo
                        if (extracted.ifscCode.isNotBlank()) ifscCode = extracted.ifscCode
                        if (extracted.panNo.isNotBlank()) panNo = extracted.panNo
                        if (extracted.jurisdiction.isNotBlank()) jurisdiction = extracted.jurisdiction
                        sampleBillStatusMessage = "Business & Bank details auto-filled from your sample bill! Review below and tap Save Business Profile."
                    }.onFailure { err ->
                        sampleBillStatusMessage = err.localizedMessage ?: "Could not read Seller details from this photo."
                    }
                }
            }
        },
    )

    var showPartyDialog by remember { mutableStateOf(false) }
    var editingParty by remember { mutableStateOf<Party?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        if (activeSection != SettingsSection.MENU) {
            // Sub-section Back Header
            Surface(
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { activeSection = SettingsSection.MENU },
                        modifier = Modifier.testTag("settings_sub_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Settings",
                        )
                    }
                    Text(
                        text = activeSection.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        }

        when (activeSection) {
            SettingsSection.MENU -> {
                val planExpirySummary = remember(billingEntitlement, currentProfile) {
                    formatPlanExpirySummary(billingEntitlement, currentProfile)
                }
                val seatsUsed = 1 + teamMembers.count { it.active }
                val seatLimit = billingEntitlement.userLimit.coerceAtLeast(1)

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .padding(bottom = 84.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Compact Account Header Card
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            GoogleProfileAvatar(
                                photoUrl = userPhotoUrl,
                                displayName = userDisplayName,
                                email = userEmail,
                                size = 50.dp,
                                borderColor = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.testTag("settings_google_avatar"),
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = currentProfile?.effectiveFirmName()?.takeIf { it.isNotBlank() }
                                        ?: userDisplayName.ifBlank { "Settings" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (userEmail.isNotBlank()) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.VerifiedUser,
                                            contentDescription = "Signed in with Google",
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = userEmail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                val planLine = if (!isWorkspaceOwner) {
                                    val firmLabel = currentProfile?.effectiveFirmName()?.takeIf { it.isNotBlank() }
                                        ?: currentProfile?.companyName?.takeIf { it.isNotBlank() }
                                        ?: "Shared Business"
                                    "Staff Access • $firmLabel (Live Shared Data)"
                                } else {
                                    "${billingEntitlement.statusTitle} • Backup & Restore is on Home"
                                }
                                Text(
                                    text = planLine,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    // Quick Business Profile Completion Card if Firm Name or Mobile missing
                    if (isCloudSignedIn && isWorkspaceOwner && (currentProfile == null || currentProfile.needsQuickProfileCompletion())) {
                        CompleteBusinessProfileCard(
                            initialFirmName = currentProfile?.effectiveFirmName().orEmpty(),
                            initialMobileNumber = currentProfile?.effectiveMobileNumber().orEmpty(),
                            busy = busy,
                            onSave = onCompleteQuickProfile,
                        )
                    }

                    // Quick Staff Shared Workspace Banner if invited by an owner
                    if (isCloudSignedIn && sharedWorkspaces.isNotEmpty()) {
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().testTag("settings_shared_workspace_banner"),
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
                                        imageVector = Icons.Filled.SwapHoriz,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                    )
                                    Column {
                                        Text(
                                            text = "Shared Firm Workspace (${sharedWorkspaces.size})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                        )
                                        Text(
                                            text = sharedWorkspaces.first().ownerCompanyName.ifBlank { "Switch to Employer Business" },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    }
                                }
                                FilledTonalButton(
                                    onClick = { activeSection = SettingsSection.STAFF },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Text("Switch")
                                }
                            }
                        }
                    }

                    // 1. Business Profile Tab
                    SettingsMenuTile(
                        icon = Icons.Filled.Business,
                        iconTint = MaterialTheme.colorScheme.primary,
                        iconBg = MaterialTheme.colorScheme.primaryContainer,
                        title = "Business Profile (व्यापार प्रोफ़ाइल)",
                        subtitle = currentProfile?.effectiveFirmName()?.takeIf { it.isNotBlank() }?.let {
                            "$it • GSTIN, Bank, Logo, Signature & Templates"
                        } ?: "Edit Firm Name, GSTIN, Address, Bank, Jurisdiction & Templates",
                        onClick = { activeSection = SettingsSection.PROFILE },
                        testTag = "settings_tab_profile",
                    )

                    // 1B. Security & App Lock Tab
                    val securityState by remember(context) {
                        AppSecurityManager.getInstance(context)
                    }.state.collectAsStateWithLifecycle()
                    SettingsMenuTile(
                        icon = Icons.Filled.Shield,
                        iconTint = MaterialTheme.colorScheme.tertiary,
                        iconBg = MaterialTheme.colorScheme.tertiaryContainer,
                        title = "Security & App Lock (सुरक्षा)",
                        subtitle = buildString {
                            append("Shield ${securityState.securityScore}% • ")
                            append(if (securityState.pinEnabled) "PIN Lock ON" else "Set App PIN")
                            append(" • ")
                            append(if (securityState.screenProtectionEnabled) "Screen Shield ON" else "Encrypted Vault")
                        },
                        onClick = { activeSection = SettingsSection.SECURITY },
                        testTag = "settings_tab_security",
                    )

                    // 2. Visiting Card Tab (10 Simple Non-GST Business Card Designs)
                    SettingsMenuTile(
                        icon = Icons.Filled.Badge,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        iconBg = MaterialTheme.colorScheme.secondaryContainer,
                        title = "Visiting Card (विज़िटिंग कार्ड)",
                        subtitle = "6 unique studio designs • Auto-detects your items • Share & Save PNG",
                        onClick = { activeSection = SettingsSection.VISITING_CARD },
                        testTag = "settings_tab_visiting_card",
                    )

                    // 2. Plan Tab (Active Plan, Expiry Date & Upgrade)
                    SettingsMenuTile(
                        icon = Icons.Filled.WorkspacePremium,
                        iconTint = MaterialTheme.colorScheme.tertiary,
                        iconBg = MaterialTheme.colorScheme.tertiaryContainer,
                        title = "My Plan & Upgrade (मेरा प्लान)",
                        subtitle = "${billingEntitlement.statusTitle} • $planExpirySummary",
                        onClick = { activeSection = SettingsSection.PLAN },
                        testTag = "settings_tab_plan",
                    )

                    // 3. Multi-User Staff Gmail Tab
                    SettingsMenuTile(
                        icon = Icons.Filled.Group,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        iconBg = MaterialTheme.colorScheme.secondaryContainer,
                        title = "Multi-User Staff Login (स्टाफ जोड़ें)",
                        subtitle = "Seats: $seatsUsed/$seatLimit • Add staff Gmail ID so staff can login & bill",
                        onClick = { activeSection = SettingsSection.STAFF },
                        testTag = "settings_tab_staff",
                    )

                    // 4. Parties Directory Tab
                    SettingsMenuTile(
                        icon = Icons.Filled.People,
                        iconTint = MaterialTheme.colorScheme.primary,
                        iconBg = MaterialTheme.colorScheme.surfaceVariant,
                        title = "Parties Directory (पार्टी लिस्ट)",
                        subtitle = "${parties.size} saved Buyers & Suppliers",
                        onClick = { activeSection = SettingsSection.PARTIES },
                        testTag = "settings_tab_parties",
                    )

                    // 5. Refer Tab
                    SettingsMenuTile(
                        icon = Icons.Filled.CardGiftcard,
                        iconTint = MaterialTheme.colorScheme.secondary,
                        iconBg = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        title = "Refer & Earn (ऐप रेफर करें)",
                        subtitle = "Share KhataBill with friends & business owners",
                        onClick = onReferApp,
                        testTag = "settings_tab_refer",
                    )

                    // 6. Admin Panel Tab — STRICTLY ONLY for gurjarrajesh490@gmail.com
                    if (isAppAdmin && isCloudSignedIn) {
                        SettingsMenuTile(
                            icon = Icons.Filled.AdminPanelSettings,
                            iconTint = MaterialTheme.colorScheme.onSecondaryContainer,
                            iconBg = MaterialTheme.colorScheme.secondaryContainer,
                            title = "Admin Panel (एडमिन पैनल)",
                            subtitle = "Users Directory, Live Offers & Play Billing Controls",
                            onClick = onOpenAdminPanel,
                            testTag = "settings_tab_admin",
                        )
                    }

                    // 7. Privacy Policy & Data Safety
                    SettingsMenuTile(
                        icon = Icons.Filled.PrivacyTip,
                        iconTint = MaterialTheme.colorScheme.primary,
                        iconBg = MaterialTheme.colorScheme.surfaceVariant,
                        title = "Privacy Policy (प्राइवेसी पॉलिसी)",
                        subtitle = "How your GST bills, Google account & Play Billing data are protected",
                        onClick = { showPrivacyDialog = true },
                        testTag = "settings_tab_privacy",
                    )

                    // 8. Delete Account & Cloud Data (Google Play Policy requirement)
                    SettingsMenuTile(
                        icon = Icons.Filled.DeleteForever,
                        iconTint = MaterialTheme.colorScheme.error,
                        iconBg = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        title = "Delete Account & Data (अकाउंट डिलीट करें)",
                        subtitle = "Permanently remove your cloud profile, bills, parties & stock",
                        onClick = { showDeleteAccountDialog = true },
                        testTag = "settings_tab_delete_account",
                    )

                    Spacer(Modifier.height(6.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))

                    // LAST ITEM: Log Out Button
                    OutlinedButton(
                        onClick = onSignOut,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("sign_out_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = "Log Out",
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Log Out (लॉग आउट)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            SettingsSection.VISITING_CARD -> {
                VisitingCardSection(
                    profile = currentProfile,
                    inventoryItems = inventoryItems,
                    invoices = invoices,
                    fallbackOwnerName = userDisplayName,
                    fallbackEmail = userEmail,
                    onShowMessage = onShowMessage,
                )
            }

            SettingsSection.PLAN -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MultiUserSubscriptionSection(
                        entitlement = billingEntitlement,
                        appSubscriptionSettings = appSubscriptionSettings,
                        billingConnectionStatus = billingConnectionStatus,
                        playStatusMessage = playBillingStatusMessage,
                        monthlyPlans = monthlyPlans,
                        yearlyPlans = yearlyPlans,
                        teamMembers = teamMembers,
                        sharedWorkspaces = sharedWorkspaces,
                        activeWorkspaceOwnerId = activeWorkspaceOwnerId,
                        signedInUserId = signedInUserId,
                        isWorkspaceOwner = isWorkspaceOwner,
                        isAppAdmin = isAppAdmin,
                        isCloudSignedIn = isCloudSignedIn,
                        busy = busy,
                        openTestModeSignal = openTestModeSignal,
                        onOpenAdminPanel = onOpenAdminPanel,
                        onSwitchWorkspace = onSwitchWorkspace,
                        onPurchasePlan = onPurchasePlan,
                        onRestorePurchases = onRestorePurchases,
                        onSimulateTestPlan = onSimulateTestPlan,
                        onResetToFreePlan = onResetToFreePlan,
                        onAddTeamMember = onAddTeamMember,
                        onDeleteTeamMember = onDeleteTeamMember,
                        profile = currentProfile,
                        showAdminEntryCard = false,
                        showTeamSection = true,
                    )
                }
            }

            SettingsSection.STAFF -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StaffMultiUserManagementSection(
                        entitlement = billingEntitlement,
                        teamMembers = teamMembers,
                        sharedWorkspaces = sharedWorkspaces,
                        activeWorkspaceOwnerId = activeWorkspaceOwnerId,
                        signedInUserId = signedInUserId,
                        isWorkspaceOwner = isWorkspaceOwner,
                        isCloudSignedIn = isCloudSignedIn,
                        busy = busy,
                        showWorkspaceSwitcher = true,
                        onSwitchWorkspace = onSwitchWorkspace,
                        onAddTeamMember = onAddTeamMember,
                        onDeleteTeamMember = onDeleteTeamMember,
                    )
                    if (isWorkspaceOwner && billingEntitlement.userLimit <= 1) {
                        Button(
                            onClick = { activeSection = SettingsSection.PLAN },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("staff_upgrade_plan_button"),
                        ) {
                            Icon(Icons.Filled.WorkspacePremium, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Upgrade to Multi-User Plan (2–5 Users)")
                        }
                    }
                }
            }

            SettingsSection.PROFILE -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Invoice Template Card
                    val activeTemplate = InvoiceTemplate.fromRaw(currentProfile?.invoiceTemplate)
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().testTag("settings_invoice_template_card"),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Palette,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = stringResource(R.string.settings_template_card_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Text(
                                    text = "${activeTemplate.displayName} • ${activeTemplate.tagline}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            FilledTonalButton(
                                onClick = onOpenTemplates,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.height(48.dp).testTag("settings_change_template_button"),
                            ) {
                                Text(stringResource(R.string.settings_template_change_button))
                            }
                        }
                    }

                    // AI Smart Scan & Bulk Tools Card
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().testTag("settings_ai_scan_card"),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.AutoAwesome,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = stringResource(R.string.ai_scan_toggle_title),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.ai_scan_toggle_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Switch(
                                    checked = aiSmartScanEnabled,
                                    onCheckedChange = onToggleAiSmartScan,
                                    modifier = Modifier.testTag("settings_ai_scan_toggle"),
                                )
                            }

                            Button(
                                onClick = onQuickTriggerAiScan,
                                enabled = !busy,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("settings_ai_quick_trigger_button"),
                            ) {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.ai_scan_button_label),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            HorizontalDivider()

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onOpenBulkPdfExport,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("settings_quick_bulk_pdf_button"),
                                ) {
                                    Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Bulk PDF", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = onOpenBulkUpload,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("settings_quick_bulk_upload_button"),
                                ) {
                                    Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Bulk Import", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }

                    // Logo & Signature Card
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Company Logo & Authorised Signature", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    decodeBitmapPreview(logoBase64)?.let { bmp ->
                                        Image(bmp, contentDescription = "Company logo", contentScale = ContentScale.Fit, modifier = Modifier.size(64.dp))
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Pick Logo")
                                    }
                                }
                                Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    decodeBitmapPreview(signatureBase64)?.let { bmp ->
                                        Image(bmp, contentDescription = "Authorised signature", contentScale = ContentScale.Fit, modifier = Modifier.height(64.dp).fillMaxWidth())
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            signaturePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Icon(Icons.Filled.Draw, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Signature")
                                    }
                                }
                            }
                        }
                    }

                    // Seller Details Card
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Seller / Firm Details (Printed on Tax Invoice)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            FilledTonalButton(
                                onClick = {
                                    sampleBillProfilePicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                    )
                                },
                                enabled = !busy && !isScanningSampleBill,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("settings_autofill_profile_button"),
                            ) {
                                if (isScanningSampleBill) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Reading Seller & Bank Details...")
                                } else {
                                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.settings_autofill_profile_button),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (sampleBillStatusMessage != null) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = sampleBillStatusMessage!!,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            } else {
                                Text(
                                    text = stringResource(R.string.settings_autofill_profile_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            OutlinedTextField(companyName, { companyName = it }, label = { Text("Company Name *") }, placeholder = { Text("e.g., SHREE BALAJI TRANSPORT COMPANY") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("profile_company_name"))
                            OutlinedTextField(address, { address = it }, label = { Text("Address") }, modifier = Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(city, { city = it }, label = { Text("City") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(state, { state = it }, label = { Text("State *") }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(gstin, { gstin = it.uppercase() }, label = { Text("GSTIN") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(mobile, { mobile = it }, label = { Text("Mobile") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true, modifier = Modifier.weight(1f))
                            }
                            OutlinedTextField(email, { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        }
                    }

                    // Bank & PAN Card
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Bank, PAN & Invoice Numbering", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            OutlinedTextField(bankName, { bankName = it }, label = { Text("Our Bank & Branch") }, placeholder = { Text("ICICI BANK, KOTPUTLI") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(accountNo, { accountNo = it }, label = { Text("Account No.") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(ifscCode, { ifscCode = it.uppercase() }, label = { Text("IFSC Code") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(panNo, { panNo = it.uppercase() }, label = { Text("PAN Card No.") }, singleLine = true, modifier = Modifier.weight(1f))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(invoicePrefix, { invoicePrefix = it }, label = { Text("Invoice Prefix") }, singleLine = true, modifier = Modifier.weight(1f))
                                OutlinedTextField(nextInvoiceText, { nextInvoiceText = it.filter { ch -> ch.isDigit() } }, label = { Text("Next Invoice #") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                            }
                            OutlinedTextField(signatoryName, { signatoryName = it }, label = { Text("Signatory Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(
                                value = jurisdiction,
                                onValueChange = { jurisdiction = it },
                                label = { Text("Jurisdiction City (Bill Footer)") },
                                placeholder = { Text("e.g., Kotputli, Jaipur, Delhi (blank = auto from City)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("profile_jurisdiction_input"),
                            )
                            Text(
                                text = "Bill Footer Preview: ${
                                    com.example.util.IndianGstCalculator.formatJurisdictionFooter(
                                        BusinessProfile(
                                            city = city,
                                            state = state,
                                            gstin = gstin,
                                            jurisdiction = jurisdiction,
                                        ),
                                    )
                                }",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedTextField(declaration, { declaration = it }, label = { Text("Invoice Declaration") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                        }
                    }

                    Button(
                        onClick = {
                            val existingName = currentProfile?.companyName?.trim().orEmpty()
                            val resolvedCompanyName = companyName.trim().ifBlank {
                                existingName.ifBlank { "My Business" }
                            }
                            onSaveProfile(
                                (currentProfile ?: BusinessProfile()).copy(
                                    companyName = resolvedCompanyName,
                                    firmName = resolvedCompanyName,
                                    address = address.trim(),
                                    city = city.trim(),
                                    state = state.trim().ifBlank { "Rajasthan" },
                                    email = email.trim(),
                                    gstin = gstin.trim().uppercase(),
                                    mobile = mobile.trim(),
                                    mobileNumber = mobile.trim(),
                                    bankName = bankName.trim(),
                                    accountNo = accountNo.trim(),
                                    ifscCode = ifscCode.trim().uppercase(),
                                    panNo = panNo.trim().uppercase(),
                                    declaration = declaration.trim().ifBlank { BusinessProfile.DEFAULT_DECLARATION },
                                    jurisdiction = jurisdiction.trim(),
                                    signatoryName = signatoryName.trim().ifBlank { "Authorised Signatory" },
                                    invoicePrefix = invoicePrefix.trim(),
                                    nextInvoiceNumber = nextInvoiceText.toLongOrNull()?.coerceAtLeast(1L) ?: 1001L,
                                    logoBase64 = logoBase64,
                                    signatureBase64 = signatureBase64,
                                ),
                            )
                        },
                        enabled = !busy && isWorkspaceOwner,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("save_profile_button"),
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            when {
                                !isWorkspaceOwner -> "Only Workspace Owner Can Edit Profile"
                                busy -> "Saving..."
                                else -> "Save Business Profile"
                            },
                        )
                    }

                    if (isCloudSignedIn) {
                        OutlinedButton(
                            onClick = onSyncLocalToCloud,
                            enabled = !busy,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("settings_sync_local_to_cloud_button"),
                        ) {
                            Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_sync_local_to_cloud))
                        }
                    }
                }
            }

            SettingsSection.PARTIES -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item {
                        Button(
                            onClick = {
                                editingParty = null
                                showPartyDialog = true
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("add_party_button"),
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Add Buyer / Supplier Party")
                        }
                    }

                    if (parties.isEmpty()) {
                        item {
                            Text(
                                text = "Save regular buyers, consignees, and suppliers here for 1-tap auto-fill when creating Tax Invoices.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    } else {
                        items(parties, key = { it.id }) { party ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(party.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                            StatusChip(party.partyType, MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                                        }
                                        if (party.gstin.isNotBlank()) {
                                            Text("GSTIN: ${party.gstin}", style = MaterialTheme.typography.bodySmall)
                                        }
                                        Text(
                                            listOf(party.state, party.mobile).filter { it.isNotBlank() }.joinToString(" • "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Row {
                                        IconButton(onClick = {
                                            editingParty = party
                                            showPartyDialog = true
                                        }) {
                                            Icon(Icons.Filled.Edit, contentDescription = "Edit party")
                                        }
                                        IconButton(onClick = { onDeleteParty(party.id) }) {
                                            Icon(Icons.Filled.Delete, contentDescription = "Delete party", tint = MaterialTheme.colorScheme.error)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            SettingsSection.SECURITY -> {
                SecuritySettingsSection(onShowMessage = onShowMessage)
            }
        }
    }

    if (showPartyDialog) {
        PartyEditorDialog(
            initial = editingParty,
            onDismiss = { showPartyDialog = false },
            onSave = { party ->
                showPartyDialog = false
                onSaveParty(party)
            },
        )
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text("Privacy Policy & Data Safety") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "KhataBill GST Billing respects your business privacy:",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "• Google Sign-In: We use your Google email and display name only to authenticate your account and sync your business workspace across devices.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "• Business & Billing Data: Your firm profile, GST invoices, party directory, inventory, and staff Gmail access links are securely stored in your private Firebase Firestore workspace protected by owner-only security rules.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "• Subscriptions & Payments: All paid multi-user plans are processed exclusively by Google Play Billing. KhataBill never collects or stores your credit/debit card or bank password.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "• Backup & Deletion: You can export a full JSON backup anytime from the Home screen, or permanently delete your account and all cloud data from Settings -> Delete Account & Data.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showPrivacyDialog = false },
                    modifier = Modifier.testTag("privacy_dialog_close_button"),
                ) {
                    Text("Close")
                }
            },
        )
    }

    if (showDeleteAccountDialog) {
        AlertDialog(
            onDismissRequest = { if (!busy) showDeleteAccountDialog = false },
            title = {
                Text(
                    text = "Delete Account & All Data?",
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "This will permanently delete your KhataBill profile, saved GST bills, parties, inventory, stock ledger, and staff workspace links from Firebase and this phone.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        text = "Tip: If you want a copy of your bills first, tap Cancel and use Backup Data on the Home screen. Active Google Play subscriptions can be managed anytime in Google Play Store -> Payments & subscriptions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteAccountDialog = false
                        onDeleteAccount()
                    },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                    modifier = Modifier.testTag("confirm_delete_account_button"),
                ) {
                    Text("Delete Permanently")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteAccountDialog = false },
                    enabled = !busy,
                    modifier = Modifier.testTag("cancel_delete_account_button"),
                ) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SettingsMenuTile(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String,
) {
    Card(
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                color = iconBg,
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.padding(10.dp).size(22.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Open $title",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PartyEditorDialog(
    initial: Party?,
    onDismiss: () -> Unit,
    onSave: (Party) -> Unit,
) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var partyType by remember { mutableStateOf(PartyType.fromRaw(initial?.partyType)) }
    var address by remember { mutableStateOf(initial?.address ?: "") }
    var cityPin by remember { mutableStateOf(initial?.cityPin ?: "") }
    var state by remember { mutableStateOf(initial?.state ?: "") }
    var gstin by remember { mutableStateOf(initial?.gstin ?: "") }
    var mobile by remember { mutableStateOf(initial?.mobile ?: "") }
    var consigneeName by remember { mutableStateOf(initial?.consigneeName ?: "") }
    var consigneeAddress by remember { mutableStateOf(initial?.consigneeAddress ?: "") }
    var consigneeState by remember { mutableStateOf(initial?.consigneeState ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Party" else "Edit Party") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PartyType.entries.forEach { t ->
                        FilterChip(
                            selected = partyType == t,
                            onClick = { partyType = t },
                            label = { Text(t.name) },
                        )
                    }
                }
                OutlinedTextField(name, { name = it }, label = { Text("Party Name *") }, singleLine = true, modifier = Modifier.fillMaxWidth().testTag("party_name_input"))
                OutlinedTextField(address, { address = it }, label = { Text("Billing Address") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(cityPin, { cityPin = it }, label = { Text("City & PIN") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(state, { state = it }, label = { Text("State") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(mobile, { mobile = it }, label = { Text("Mobile") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                OutlinedTextField(gstin, { gstin = it.uppercase() }, label = { Text("GSTIN") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(consigneeName, { consigneeName = it }, label = { Text("Default Consignee (Ship To)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(consigneeAddress, { consigneeAddress = it }, label = { Text("Ship Address") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(consigneeState, { consigneeState = it }, label = { Text("Ship State") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onSave(
                            (initial ?: Party()).copy(
                                name = name.trim(),
                                partyType = partyType.name,
                                address = address.trim(),
                                cityPin = cityPin.trim(),
                                state = state.trim(),
                                gstin = gstin.trim().uppercase(),
                                mobile = mobile.trim(),
                                consigneeName = consigneeName.trim(),
                                consigneeAddress = consigneeAddress.trim(),
                                consigneeState = consigneeState.trim(),
                            ),
                        )
                    }
                },
                modifier = Modifier.testTag("save_party_button"),
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private fun decodeBitmapPreview(base64: String) =
    if (base64.isBlank()) null
    else runCatching {
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()

private fun encodeCompressedImageBase64(context: Context, uri: Uri, maxSize: Int): String? = runCatching {
    val raw = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return null
    val scale = minOf(maxSize.toFloat() / raw.width, maxSize.toFloat() / raw.height, 1f)
    val scaled = if (scale < 1f) {
        Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(1), (raw.height * scale).toInt().coerceAtLeast(1), true)
    } else {
        raw
    }
    val out = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
    if (scaled !== raw) scaled.recycle()
    raw.recycle()
    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}.getOrNull()

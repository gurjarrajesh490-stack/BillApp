package com.example.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.AiBillExtractor
import com.example.data.BillingDataStore
import com.example.data.KhataBillRepository
import com.example.data.LocalBillingStore
import com.example.data.SyncedBillingDataStore
import com.example.firebase.onGoogleSignInClicked
import com.example.firebase.signOut
import com.example.security.AppSecurityManager
import com.example.model.BillType
import java.io.File
import com.example.model.BusinessProfile
import com.example.model.Invoice
import com.example.model.MonthlyReportSnapshot
import com.example.model.Party
import com.example.model.PaymentStatus
import com.example.model.ReportDateFilter
import com.example.model.UiState
import com.example.ui.components.AppReferDialog
import com.example.ui.components.CaQuickShareBottomSheet
import com.example.ui.components.CompleteBusinessProfileCard
import com.example.ui.components.ExpiredMembershipGateScreen
import com.example.ui.components.MembershipCheckingPlaceholder
import com.example.ui.components.MultiUserSubscriptionSection
import com.example.ui.screens.AdminPanelScreen
import com.example.ui.screens.BillsScreen
import com.example.ui.screens.BulkUploadScreen
import com.example.ui.screens.CustomersScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.ExpensesScreen
import com.example.ui.screens.InventoryScreen
import com.example.ui.screens.InvoiceEditorScreen
import com.example.ui.screens.InvoiceTemplatesScreen
import com.example.ui.screens.ProfilePartiesScreen
import com.example.ui.screens.ReportsAnalyticsScreen
import com.example.ui.screens.TaxInvoicePreviewScreen
import com.example.util.BackupRestoreManager
import com.example.util.CaShareExporter
import com.example.util.MembershipAccessState
import com.example.util.MonthlyReportCalculator
import com.example.util.MonthlyReportExporter
import com.example.viewmodel.KhataBillViewModel
import com.google.firebase.firestore.FirebaseFirestore

private enum class MainTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    DASHBOARD("Home", Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    BILLS("Bills", Icons.Filled.ReceiptLong, Icons.Outlined.ReceiptLong),
    CUSTOMERS("Customers", Icons.Filled.People, Icons.Outlined.People),
    INVENTORY("Stock", Icons.Filled.Inventory2, Icons.Outlined.Inventory2),
    PROFILE("Settings", Icons.Filled.Business, Icons.Outlined.Business),
}

private sealed interface SubScreen {
    data object None : SubScreen
    data object BulkUpload : SubScreen
    data object Plans : SubScreen
    data object AdminPanel : SubScreen
    data class Reports(val initialTab: Int = 0) : SubScreen
    data object Expenses : SubScreen
    data class InvoiceTemplates(val returnToInvoiceId: String? = null) : SubScreen
    data class PreviewInvoice(val invoiceId: String) : SubScreen
    data class EditInvoice(
        val invoice: Invoice?,
        val defaultType: BillType,
        val initialCustomer: Party? = null,
        val openAiScanOnStart: Boolean = false,
    ) : SubScreen
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KhataBillApp(
    currentUserId: String,
    isCloudSignedIn: Boolean,
    userEmail: String,
    userDisplayName: String = "",
    userPhotoUrl: String = "",
    onAuthStateUpdated: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var activeWorkspaceOwnerId by remember(currentUserId, isCloudSignedIn) {
        mutableStateOf(currentUserId)
    }
    var userManuallyChoseOwnWorkspace by remember(currentUserId, isCloudSignedIn) {
        mutableStateOf(false)
    }
    val selectWorkspace: (String) -> Unit = { ownerId ->
        val target = ownerId.ifBlank { currentUserId }
        userManuallyChoseOwnWorkspace = (target == currentUserId)
        activeWorkspaceOwnerId = target
    }

    val viewModel: KhataBillViewModel = viewModel(
        key = "${activeWorkspaceOwnerId}_${currentUserId}_$isCloudSignedIn",
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val localStore = LocalBillingStore(app)
                val dataStore: BillingDataStore = if (isCloudSignedIn) {
                    val databaseId = app.getString(R.string.firestore_database_id)
                    val db = FirebaseFirestore.getInstance(databaseId)
                    SyncedBillingDataStore(
                        cloud = KhataBillRepository(db),
                        local = localStore,
                    )
                } else {
                    localStore
                }
                KhataBillViewModel(
                    repository = dataStore,
                    aiBillExtractor = AiBillExtractor(),
                    currentUserId = activeWorkspaceOwnerId,
                    appContext = app.applicationContext,
                    signedInUserId = currentUserId,
                    userEmail = userEmail,
                    userDisplayName = userDisplayName,
                )
            }
        },
    )

    val profileState by viewModel.profileState.collectAsStateWithLifecycle()
    val invoicesState by viewModel.invoicesState.collectAsStateWithLifecycle()
    val inventoryState by viewModel.inventoryState.collectAsStateWithLifecycle()
    val partiesState by viewModel.partiesState.collectAsStateWithLifecycle()
    val movementsState by viewModel.stockMovementsState.collectAsStateWithLifecycle()
    val expensesState by viewModel.expensesState.collectAsStateWithLifecycle()
    val partyPaymentsState by viewModel.partyPaymentsState.collectAsStateWithLifecycle()
    val bulkState by viewModel.bulkState.collectAsStateWithLifecycle()
    val aiSmartScanEnabled by viewModel.aiSmartScanEnabled.collectAsStateWithLifecycle()
    val savedShippingAddresses by viewModel.savedShippingAddresses.collectAsStateWithLifecycle()
    val savedVehicles by viewModel.savedVehicles.collectAsStateWithLifecycle()
    val billingEntitlement by viewModel.billingEntitlement.collectAsStateWithLifecycle()
    val billingConnectionStatus by viewModel.billingConnectionStatus.collectAsStateWithLifecycle()
    val playBillingStatusMessage by viewModel.playBillingStatusMessage.collectAsStateWithLifecycle()
    val monthlyPlans by viewModel.monthlySubscriptionPlans.collectAsStateWithLifecycle()
    val yearlyPlans by viewModel.yearlySubscriptionPlans.collectAsStateWithLifecycle()
    val openTestModeSignal by viewModel.openTestModeSignal.collectAsStateWithLifecycle()
    val appSubscriptionSettings by viewModel.appSubscriptionSettings.collectAsStateWithLifecycle()
    val registeredUsersDirectory by viewModel.registeredUsersDirectory.collectAsStateWithLifecycle()
    val teamMembers by viewModel.teamMembers.collectAsStateWithLifecycle()
    val sharedWorkspaces by viewModel.sharedWorkspaces.collectAsStateWithLifecycle()
    val sharedWorkspacesLoaded by viewModel.sharedWorkspacesLoaded.collectAsStateWithLifecycle()
    val membershipAccessState by viewModel.membershipAccessState.collectAsStateWithLifecycle()
    val periodReportsCache by viewModel.periodReportsCache.collectAsStateWithLifecycle()
    val reportLoading by viewModel.reportLoading.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    // Automatically open the employer's shared business workspace for invited staff so they
    // immediately see all bills, customers, inventory, expenses, khata & reports on sign-in.
    LaunchedEffect(
        isCloudSignedIn,
        currentUserId,
        activeWorkspaceOwnerId,
        sharedWorkspaces,
        sharedWorkspacesLoaded,
        userManuallyChoseOwnWorkspace,
    ) {
        if (!isCloudSignedIn) return@LaunchedEffect
        if (activeWorkspaceOwnerId == currentUserId &&
            !userManuallyChoseOwnWorkspace &&
            sharedWorkspaces.isNotEmpty()
        ) {
            activeWorkspaceOwnerId = sharedWorkspaces.first().ownerUid
        } else if (activeWorkspaceOwnerId != currentUserId &&
            sharedWorkspacesLoaded &&
            sharedWorkspaces.none { it.ownerUid == activeWorkspaceOwnerId }
        ) {
            activeWorkspaceOwnerId = currentUserId
        }
    }

    // Keep shared team workspaces fresh whenever the app resumes to the foreground
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshWorkspaceOnResume()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    var currentTab by remember { mutableStateOf(MainTab.DASHBOARD) }
    var subScreen by remember { mutableStateOf<SubScreen>(SubScreen.None) }
    var showBackupOptionsDialog by remember { mutableStateOf(false) }
    var showReferDialog by remember { mutableStateOf(false) }
    var showDashboardCaShareSheet by remember { mutableStateOf(false) }
    var isSigningInWithGoogle by remember { mutableStateOf(false) }

    val isMembershipActive = membershipAccessState is MembershipAccessState.Active
    val isMembershipExpired = membershipAccessState is MembershipAccessState.Expired

    val openProtectedSubScreen: (SubScreen) -> Unit = { target ->
        if (isMembershipActive) {
            subScreen = target
        } else {
            subScreen = SubScreen.Plans
            viewModel.showMessage("Membership expired. Renew your plan to unlock billing, reports & CA exports.")
        }
    }

    // Automatically route away from protected sub-screens & close CA sheet if membership expires
    LaunchedEffect(isMembershipExpired, subScreen) {
        if (isMembershipExpired) {
            showDashboardCaShareSheet = false
            when (subScreen) {
                is SubScreen.EditInvoice,
                SubScreen.BulkUpload,
                is SubScreen.Reports,
                SubScreen.Expenses,
                is SubScreen.PreviewInvoice,
                -> {
                    subScreen = SubScreen.Plans
                }
                else -> Unit
            }
        }
    }

    val triggerGoogleSignIn: () -> Unit = {
        if (!isSigningInWithGoogle) {
            isSigningInWithGoogle = true
            onGoogleSignInClicked(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {
                    isSigningInWithGoogle = false
                    onAuthStateUpdated()
                },
                onAuthError = { msg ->
                    isSigningInWithGoogle = false
                    viewModel.showMessage(
                        "Google Sign-In unavailable on this device ($msg). Continuing in Offline Mode.",
                    )
                },
                scope = scope,
                onAuthCancelled = {
                    isSigningInWithGoogle = false
                },
            )
        }
    }

    val createBackupDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
        onResult = { uri ->
            if (uri != null) {
                viewModel.saveBackupToUri(context, uri)
            }
        },
    )

    val openRestoreDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            if (uri != null) {
                viewModel.restoreBackupFromUri(context, uri)
            }
        },
    )

    val triggerBackupData: () -> Unit = { showBackupOptionsDialog = true }
    val triggerRestoreBackup: () -> Unit = {
        openRestoreDocLauncher.launch(
            arrayOf("application/json", "text/csv", "text/comma-separated-values", "text/plain", "*/*"),
        )
    }

    val activeProfile = (profileState as? UiState.Success)?.data ?: BusinessProfile()
    val invoicesList = (invoicesState as? UiState.Success)?.data ?: emptyList()
    val inventoryList = (inventoryState as? UiState.Success)?.data ?: emptyList()
    val partiesList = (partiesState as? UiState.Success)?.data ?: emptyList()
    val expensesList = (expensesState as? UiState.Success)?.data ?: emptyList()
    val partyPaymentsList = (partyPaymentsState as? UiState.Success)?.data ?: emptyList()
    val partyLedgersList = remember(partiesList, invoicesList, partyPaymentsList) {
        MonthlyReportCalculator.computePartyLedgers(partiesList, invoicesList, partyPaymentsList)
    }

    var pendingReportCsv by remember { mutableStateOf<MonthlyReportSnapshot?>(null) }
    val createReportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
        onResult = { uri ->
            val snapshot = pendingReportCsv
            pendingReportCsv = null
            if (uri != null && snapshot != null) {
                MonthlyReportExporter.saveCsvToUri(context, uri, snapshot, activeProfile)
                    .onSuccess { viewModel.showMessage("Monthly report CSV saved!") }
                    .onFailure { err -> viewModel.showMessage(err.localizedMessage ?: "Failed to save CSV") }
            }
        },
    )

    var pendingCaPackCsv by remember { mutableStateOf<MonthlyReportSnapshot?>(null) }
    val createCaPackCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
        onResult = { uri ->
            val snapshot = pendingCaPackCsv
            pendingCaPackCsv = null
            if (uri != null && snapshot != null) {
                CaShareExporter.saveCaPackCsvToUri(
                    context = context,
                    uri = uri,
                    report = snapshot,
                    profile = activeProfile,
                    inventory = inventoryList,
                    partyLedgers = partyLedgersList,
                )
                    .onSuccess { viewModel.showMessage("Complete CA Excel/CSV Pack saved!") }
                    .onFailure { err -> viewModel.showMessage(err.localizedMessage ?: "Failed to save CA Pack") }
            }
        },
    )

    var pendingTallyXmlReport by remember { mutableStateOf<MonthlyReportSnapshot?>(null) }
    val createTallyXmlLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/xml"),
        onResult = { uri ->
            val snapshot = pendingTallyXmlReport
            pendingTallyXmlReport = null
            if (uri != null && snapshot != null) {
                CaShareExporter.saveTallyXmlToUri(context, uri, snapshot, activeProfile)
                    .onSuccess { viewModel.showMessage("Tally XML exported successfully!") }
                    .onFailure { err -> viewModel.showMessage(err.localizedMessage ?: "Failed to export Tally XML") }
            }
        },
    )

    var billsSelectedCount by remember { mutableStateOf(0) }

    when (val active = subScreen) {
        is SubScreen.EditInvoice -> {
            InvoiceEditorScreen(
                initialInvoice = active.invoice,
                defaultBillType = active.defaultType,
                profile = activeProfile,
                inventory = inventoryList,
                parties = partiesList,
                busy = busy,
                onBack = { subScreen = SubScreen.None },
                onSave = { invoice, autoUpdateStock ->
                    viewModel.saveInvoice(invoice, autoUpdateStock) { saved ->
                        subScreen = SubScreen.PreviewInvoice(saved.id)
                    }
                },
                initialCustomer = active.initialCustomer,
                onQuickAddCustomer = { viewModel.saveParty(it) },
                existingInvoices = invoicesList,
                aiSmartScanEnabled = aiSmartScanEnabled,
                openAiScanOnStart = active.openAiScanOnStart,
                onScanOrderImage = { uri, bType ->
                    viewModel.scanOrderForAutoFill(context = context, imageUri = uri, billType = bType)
                },
                onScanOrderText = { text, bType ->
                    viewModel.scanOrderForAutoFill(context = context, pastedText = text, billType = bType)
                },
                savedShippingAddresses = savedShippingAddresses,
                savedVehicles = savedVehicles,
                onSaveShippingAddress = { viewModel.saveShippingAddress(it) },
                onDeleteShippingAddress = { viewModel.deleteShippingAddress(it) },
                onSaveVehicle = { viewModel.saveVehicle(it) },
                onDeleteVehicle = { viewModel.deleteVehicle(it) },
            )
            return
        }
        SubScreen.BulkUpload -> {
            BackHandler { subScreen = SubScreen.None }
            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    TopAppBar(
                        title = { Text("Bulk Upload Old Bills") },
                        navigationIcon = {
                            IconButton(
                                onClick = { subScreen = SubScreen.None },
                                modifier = Modifier.testTag("bulk_back_button"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        },
                    )
                },
            ) { innerPad ->
                Box(modifier = Modifier.fillMaxSize().padding(innerPad)) {
                    BulkUploadScreen(
                        bulkState = bulkState,
                        onSetDefaultBillType = viewModel::setBulkDefaultBillType,
                        onSetAutoUpdateStock = viewModel::setBulkAutoUpdateStock,
                        onSetAutoCreateMissing = viewModel::setBulkAutoCreateMissing,
                        onScanImages = { uris -> viewModel.scanBulkImages(context, uris) },
                        onImportFiles = { uris -> viewModel.importBulkFiles(context, uris) },
                        onParsePastedText = viewModel::parsePastedText,
                        onToggleSelect = viewModel::toggleDraftSelected,
                        onToggleDraftType = viewModel::toggleDraftBillType,
                        onRemoveDraft = viewModel::removeDraft,
                        onClearQueue = viewModel::clearBulkQueue,
                        onCommitImport = {
                            viewModel.commitBulkImport {
                                subScreen = SubScreen.None
                                currentTab = MainTab.BILLS
                            }
                        },
                        onShowMessage = viewModel::showMessage,
                    )
                }
            }
            return
        }
        is SubScreen.InvoiceTemplates -> {
            val previewSource = active.returnToInvoiceId?.let { id ->
                invoicesList.firstOrNull { it.id == id }
            } ?: invoicesList.firstOrNull()
            InvoiceTemplatesScreen(
                profile = activeProfile,
                sampleSourceInvoice = previewSource,
                busy = busy,
                onBack = {
                    subScreen = active.returnToInvoiceId?.let { SubScreen.PreviewInvoice(it) }
                        ?: SubScreen.None
                },
                onApplyTemplate = { selected ->
                    viewModel.updateInvoiceTemplate(selected) {
                        subScreen = active.returnToInvoiceId?.let { SubScreen.PreviewInvoice(it) }
                            ?: SubScreen.None
                    }
                },
            )
            return
        }
        is SubScreen.PreviewInvoice -> {
            val found = invoicesList.firstOrNull { it.id == active.invoiceId }
            if (found != null) {
                TaxInvoicePreviewScreen(
                    invoice = found,
                    profile = activeProfile,
                    onBack = { subScreen = SubScreen.None },
                    onEdit = {
                        subScreen = SubScreen.EditInvoice(found, BillType.fromRaw(found.billType))
                    },
                    onOpenTemplates = {
                        subScreen = SubScreen.InvoiceTemplates(returnToInvoiceId = found.id)
                    },
                    onTogglePaid = {
                        val next = if (found.paymentStatus == PaymentStatus.PAID.name) {
                            PaymentStatus.UNPAID
                        } else {
                            PaymentStatus.PAID
                        }
                        viewModel.updatePaymentStatus(found.id, next, found.paymentMode)
                    },
                    onDelete = {
                        viewModel.deleteInvoice(found) {
                            subScreen = SubScreen.None
                        }
                    },
                    onShowMessage = { viewModel.showMessage(it) },
                )
                return
            } else {
                subScreen = SubScreen.None
            }
        }
        SubScreen.Plans -> {
            BackHandler { subScreen = SubScreen.None }
            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    TopAppBar(
                        title = { Text("Subscription Plans (प्लान)") },
                        navigationIcon = {
                            IconButton(
                                onClick = { subScreen = SubScreen.None },
                                modifier = Modifier.testTag("plans_back_button"),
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
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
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
                        signedInUserId = currentUserId,
                        isWorkspaceOwner = viewModel.isWorkspaceOwner,
                        isAppAdmin = viewModel.isAppAdmin,
                        isCloudSignedIn = isCloudSignedIn,
                        busy = busy,
                        openTestModeSignal = openTestModeSignal,
                        onOpenAdminPanel = {
                            if (viewModel.isAppAdmin && isCloudSignedIn) {
                                subScreen = SubScreen.AdminPanel
                            }
                        },
                        onSwitchWorkspace = { ownerId ->
                            selectWorkspace(ownerId)
                        },
                        onPurchasePlan = { plan ->
                            viewModel.purchasePlaySubscription(context.findActivity(), plan)
                        },
                        onRestorePurchases = {
                            viewModel.restorePlayPurchases()
                        },
                        onSimulateTestPlan = { tier, cycle ->
                            viewModel.simulateTestSubscription(tier, cycle)
                        },
                        onResetToFreePlan = {
                            viewModel.resetSubscriptionToFree()
                        },
                        onAddTeamMember = { name, email, mobile, role ->
                            viewModel.saveTeamMember(name, email, mobile, role)
                        },
                        onDeleteTeamMember = { member ->
                            viewModel.deleteTeamMember(member)
                        },
                        profile = activeProfile,
                    )
                    Spacer(Modifier.height(24.dp))
                }
            }
            return
        }
        SubScreen.AdminPanel -> {
            if (viewModel.isAppAdmin && isCloudSignedIn) {
                AdminPanelScreen(
                    userEmail = userEmail,
                    registeredUsers = registeredUsersDirectory,
                    subscriptionSettings = appSubscriptionSettings,
                    busy = busy,
                    onSaveSubscriptionSettings = { viewModel.saveAppSubscriptionSettings(it) },
                    onShowMessage = viewModel::showMessage,
                    onBack = { subScreen = SubScreen.None },
                )
                return
            } else {
                subScreen = SubScreen.None
            }
        }
        is SubScreen.Reports -> {
            if (!isMembershipActive) {
                subScreen = SubScreen.Plans
            } else {
                ReportsAnalyticsScreen(
                    profile = activeProfile,
                    invoices = invoicesList,
                    inventory = inventoryList,
                    expensesState = expensesState,
                    partyPayments = partyPaymentsList,
                    busy = busy,
                    initialTab = active.initialTab,
                    partyLedgers = partyLedgersList,
                    periodReportsCache = periodReportsCache,
                    reportLoading = reportLoading,
                    onLoadPeriodReport = { f, y, m -> viewModel.loadPeriodReport(f, y, m) },
                    onSaveExpense = { exp, done -> viewModel.saveExpense(exp, done) },
                    onDeleteExpense = { viewModel.deleteExpense(it) },
                    onRequestSaveCsv = { snapshot ->
                        pendingReportCsv = snapshot
                        createReportCsvLauncher.launch(MonthlyReportExporter.defaultCsvFileName(snapshot.periodLabel))
                    },
                    onRequestSaveCaPackCsv = { snapshot ->
                        pendingCaPackCsv = snapshot
                        createCaPackCsvLauncher.launch(CaShareExporter.defaultCaPackCsvFileName(snapshot.periodLabel))
                    },
                    onRequestSaveTallyXml = { snapshot ->
                        pendingTallyXmlReport = snapshot
                        createTallyXmlLauncher.launch(CaShareExporter.defaultTallyXmlFileName(snapshot.periodLabel))
                    },
                    onOpenInventory = {
                        subScreen = SubScreen.None
                        currentTab = MainTab.INVENTORY
                    },
                    onShowMessage = viewModel::showMessage,
                    onBack = { subScreen = SubScreen.None },
                )
                return
            }
        }
        SubScreen.Expenses -> {
            if (!isMembershipActive) {
                subScreen = SubScreen.Plans
            } else {
                ExpensesScreen(
                    expensesState = expensesState,
                    busy = busy,
                    onSaveExpense = { exp, done -> viewModel.saveExpense(exp, done) },
                    onDeleteExpense = { viewModel.deleteExpense(it) },
                    onBack = { subScreen = SubScreen.None },
                )
                return
            }
        }
        SubScreen.None -> Unit
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            floatingActionButton = {
                if (currentTab == MainTab.BILLS && billsSelectedCount == 0 && isMembershipActive) {
                    ExtendedFloatingActionButton(
                        onClick = { openProtectedSubScreen(SubScreen.EditInvoice(null, BillType.SALE)) },
                        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                        text = { Text(stringResource(R.string.dashboard_fab_new_invoice)) },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.testTag("fab_new_invoice_bills"),
                    )
                }
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (useNavRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        MainTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label,
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }

                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (activeWorkspaceOwnerId != currentUserId) {
                        val activeLinkName = sharedWorkspaces
                            .firstOrNull { it.ownerUid == activeWorkspaceOwnerId }
                            ?.ownerCompanyName
                            .orEmpty()
                        val workspaceLabel = activeProfile.effectiveFirmName()
                            .ifBlank { activeProfile.companyName }
                            .ifBlank { activeLinkName }
                            .ifBlank { "Shared Firm" }
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth().testTag("shared_workspace_banner"),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Staff Access: $workspaceLabel",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { viewModel.refreshWorkspaceNow(showFeedback = true) },
                                    modifier = Modifier.testTag("refresh_shared_workspace_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Refresh,
                                        contentDescription = "Sync latest business data",
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                }
                                TextButton(
                                    onClick = { selectWorkspace(currentUserId) },
                                    modifier = Modifier.testTag("switch_back_own_workspace"),
                                ) {
                                    Text("My Business")
                                }
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    val gateActiveTab = currentTab != MainTab.PROFILE
                    if (gateActiveTab && membershipAccessState is MembershipAccessState.Expired) {
                        ExpiredMembershipGateScreen(
                            expiredState = membershipAccessState as MembershipAccessState.Expired,
                            onRenewMembership = { subScreen = SubScreen.Plans },
                            onOpenSettings = { currentTab = MainTab.PROFILE },
                            onRestorePurchases = { viewModel.restorePlayPurchases() },
                        )
                    } else if (gateActiveTab && membershipAccessState is MembershipAccessState.Checking) {
                        MembershipCheckingPlaceholder()
                    } else when (currentTab) {
                        MainTab.DASHBOARD -> {
                            val showQuickProfileCard = isCloudSignedIn &&
                                viewModel.isWorkspaceOwner &&
                                profileState is UiState.Success &&
                                activeProfile.needsQuickProfileCompletion()
                            Column(modifier = Modifier.fillMaxSize()) {
                                if (sharedWorkspaces.isNotEmpty() && activeWorkspaceOwnerId == currentUserId) {
                                    val firstFirm = sharedWorkspaces.first()
                                    Surface(
                                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 6.dp)
                                            .testTag("dashboard_staff_shared_firm_banner"),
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
                                                    text = "Staff Access: ${firstFirm.ownerCompanyName.ifBlank { "Shared Firm" }}",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = "Tap Open to bill in your employer's shared workspace",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                                                )
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            Button(
                                                onClick = { selectWorkspace(firstFirm.ownerUid) },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier.testTag("dashboard_open_shared_firm_button"),
                                            ) {
                                                Text("Open")
                                            }
                                        }
                                    }
                                }
                                if (showQuickProfileCard && sharedWorkspaces.isEmpty()) {
                                    CompleteBusinessProfileCard(
                                        initialFirmName = activeProfile.effectiveFirmName(),
                                        initialMobileNumber = activeProfile.effectiveMobileNumber(),
                                        busy = busy,
                                        onSave = { firm, mob ->
                                            viewModel.completeQuickBusinessProfile(firm, mob)
                                        },
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    )
                                }
                                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                    DashboardScreen(
                                        profileState = profileState,
                                        invoicesState = invoicesState,
                                        inventoryState = inventoryState,
                                        onNewSaleBill = { openProtectedSubScreen(SubScreen.EditInvoice(null, BillType.SALE)) },
                                        onNewPurchaseBill = { openProtectedSubScreen(SubScreen.EditInvoice(null, BillType.PURCHASE)) },
                                        onOpenBulkUpload = { openProtectedSubScreen(SubScreen.BulkUpload) },
                                        onOpenInventory = { currentTab = MainTab.INVENTORY },
                                        onOpenProfile = { currentTab = MainTab.PROFILE },
                                        onOpenInvoice = { inv -> openProtectedSubScreen(SubScreen.PreviewInvoice(inv.id)) },
                                        onOpenAllBills = { currentTab = MainTab.BILLS },
                                        onBackupData = triggerBackupData,
                                        onRestoreBackup = triggerRestoreBackup,
                                        onOpenTemplates = { subScreen = SubScreen.InvoiceTemplates() },
                                        isCloudSignedIn = isCloudSignedIn,
                                        isSigningIn = isSigningInWithGoogle,
                                        userEmail = userEmail,
                                        userDisplayName = userDisplayName,
                                        userPhotoUrl = userPhotoUrl,
                                        onSignInWithGoogle = triggerGoogleSignIn,
                                        onReferApp = { showReferDialog = true },
                                        currentPlanLabel = billingEntitlement.statusTitle,
                                        onOpenPlans = { subScreen = SubScreen.Plans },
                                        expensesState = expensesState,
                                        onOpenReports = { initialTab -> openProtectedSubScreen(SubScreen.Reports(initialTab)) },
                                        onOpenExpenses = { openProtectedSubScreen(SubScreen.Expenses) },
                                        onOpenCaQuickShare = {
                                            if (isMembershipActive) {
                                                showDashboardCaShareSheet = true
                                            } else {
                                                subScreen = SubScreen.Plans
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        MainTab.BILLS -> BillsScreen(
                            invoicesState = invoicesState,
                            profile = activeProfile,
                            onOpenInvoice = { inv -> openProtectedSubScreen(SubScreen.PreviewInvoice(inv.id)) },
                            onCreateSale = { openProtectedSubScreen(SubScreen.EditInvoice(null, BillType.SALE)) },
                            onCreatePurchase = { openProtectedSubScreen(SubScreen.EditInvoice(null, BillType.PURCHASE)) },
                            onOpenBulkUpload = { openProtectedSubScreen(SubScreen.BulkUpload) },
                            onShowMessage = viewModel::showMessage,
                            onSelectionCountChanged = { billsSelectedCount = it },
                            onDeleteInvoices = { list -> viewModel.deleteInvoices(list) },
                        )

                        MainTab.CUSTOMERS -> CustomersScreen(
                            partiesState = partiesState,
                            onSaveCustomer = { viewModel.saveParty(it) },
                            onDeleteCustomer = { viewModel.deleteParty(it) },
                            onCreateInvoiceForCustomer = { customer ->
                                val billType = if (customer.partyType == com.example.model.PartyType.SUPPLIER.name) {
                                    BillType.PURCHASE
                                } else {
                                    BillType.SALE
                                }
                                openProtectedSubScreen(
                                    SubScreen.EditInvoice(
                                        invoice = null,
                                        defaultType = billType,
                                        initialCustomer = customer,
                                    ),
                                )
                            },
                            invoices = invoicesList,
                            partyPayments = partyPaymentsList,
                            busy = busy,
                            onRecordPartyPayment = { payment, linkedInv, done ->
                                viewModel.savePartyPayment(payment, linkedInv, done)
                            },
                            onDeletePartyPayment = { viewModel.deletePartyPayment(it) },
                        )

                        MainTab.INVENTORY -> InventoryScreen(
                            inventoryState = inventoryState,
                            movementsState = movementsState,
                            onSaveItem = { viewModel.saveInventoryItem(it) },
                            onAdjustStock = { item, delta, note -> viewModel.adjustStock(item, delta, note) },
                            onDeleteItem = { viewModel.deleteInventoryItem(it) },
                            onDeleteMovement = { viewModel.deleteStockMovement(it) },
                            onClearLedger = { viewModel.clearAllStockMovements() },
                            onQuickStockIn = { item, qty, cost, note ->
                                viewModel.quickStockIn(item, qty, cost, note)
                            },
                        )

                        MainTab.PROFILE -> ProfilePartiesScreen(
                            profileState = profileState,
                            partiesState = partiesState,
                            userEmail = userEmail,
                            userDisplayName = userDisplayName,
                            userPhotoUrl = userPhotoUrl,
                            isCloudSignedIn = isCloudSignedIn,
                            isSigningIn = isSigningInWithGoogle,
                            busy = busy,
                            aiSmartScanEnabled = aiSmartScanEnabled,
                            onToggleAiSmartScan = viewModel::setAiSmartScanEnabled,
                            onQuickTriggerAiScan = {
                                openProtectedSubScreen(
                                    SubScreen.EditInvoice(
                                        invoice = null,
                                        defaultType = BillType.SALE,
                                        openAiScanOnStart = true,
                                    ),
                                )
                            },
                            onOpenBulkUpload = { openProtectedSubScreen(SubScreen.BulkUpload) },
                            onOpenBulkPdfExport = { currentTab = MainTab.BILLS },
                            onSaveProfile = { viewModel.saveProfile(it) },
                            onSaveParty = { viewModel.saveParty(it) },
                            onDeleteParty = { viewModel.deleteParty(it) },
                            onSignInWithGoogle = triggerGoogleSignIn,
                            onSignOut = {
                                runCatching { File(context.cacheDir, "exports").deleteRecursively() }
                                signOut(
                                    credentialManager = credentialManager,
                                    scope = scope,
                                    onSignOutComplete = onAuthStateUpdated,
                                )
                            },
                            onBackupData = triggerBackupData,
                            onRestoreBackup = triggerRestoreBackup,
                            onSyncLocalToCloud = { viewModel.syncLocalDataToCloud() },
                            onReferApp = { showReferDialog = true },
                            onOpenTemplates = { subScreen = SubScreen.InvoiceTemplates() },
                            onScanSampleBillForProfile = { uri ->
                                viewModel.extractBusinessProfileFromSampleBill(context, uri)
                            },
                            billingEntitlement = billingEntitlement,
                            billingConnectionStatus = billingConnectionStatus,
                            playBillingStatusMessage = playBillingStatusMessage,
                            monthlyPlans = monthlyPlans,
                            yearlyPlans = yearlyPlans,
                            openTestModeSignal = openTestModeSignal,
                            teamMembers = teamMembers,
                            sharedWorkspaces = sharedWorkspaces,
                            activeWorkspaceOwnerId = activeWorkspaceOwnerId,
                            signedInUserId = currentUserId,
                            isWorkspaceOwner = viewModel.isWorkspaceOwner,
                            onSwitchWorkspace = { ownerId ->
                                selectWorkspace(ownerId)
                            },
                            onPurchasePlan = { plan ->
                                viewModel.purchasePlaySubscription(context.findActivity(), plan)
                            },
                            onRestorePurchases = {
                                viewModel.restorePlayPurchases()
                            },
                            onSimulateTestPlan = { tier, cycle ->
                                viewModel.simulateTestSubscription(tier, cycle)
                            },
                            onResetToFreePlan = {
                                viewModel.resetSubscriptionToFree()
                            },
                            onAddTeamMember = { name, email, mobile, role ->
                                viewModel.saveTeamMember(name, email, mobile, role)
                            },
                            onDeleteTeamMember = { member ->
                                viewModel.deleteTeamMember(member)
                            },
                            appSubscriptionSettings = appSubscriptionSettings,
                            isAppAdmin = viewModel.isAppAdmin,
                            onOpenAdminPanel = {
                                if (viewModel.isAppAdmin && isCloudSignedIn) {
                                    subScreen = SubScreen.AdminPanel
                                }
                            },
                            onCompleteQuickProfile = { firm, mob ->
                                viewModel.completeQuickBusinessProfile(firm, mob)
                            },
                            onDeleteAccount = {
                                viewModel.deleteAccountAndData {
                                    runCatching { File(context.cacheDir, "exports").deleteRecursively() }
                                    AppSecurityManager.getInstance(context).resetPinOnSignOut()
                                    signOut(
                                        credentialManager = credentialManager,
                                        scope = scope,
                                        onSignOutComplete = onAuthStateUpdated,
                                    )
                                }
                            },
                            onShowMessage = viewModel::showMessage,
                            inventoryItems = (inventoryState as? UiState.Success)?.data ?: emptyList(),
                            invoices = (invoicesState as? UiState.Success)?.data ?: emptyList(),
                        )
                    }
                    }
                }
            }
        }
    }

    if (showBackupOptionsDialog) {
        val suggestedName = remember { BackupRestoreManager.defaultBackupFileName() }
        AlertDialog(
            onDismissRequest = { showBackupOptionsDialog = false },
            title = { Text(stringResource(R.string.backup_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.backup_dialog_body),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "File: $suggestedName (${invoicesList.size} bills • ${partiesList.size} parties • ${inventoryList.size} stock items)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(
                        onClick = {
                            showBackupOptionsDialog = false
                            viewModel.shareBackup(context)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("backup_dialog_share_button"),
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.backup_share_whatsapp))
                    }
                    OutlinedButton(
                        onClick = {
                            showBackupOptionsDialog = false
                            createBackupDocLauncher.launch(suggestedName)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("backup_dialog_save_button"),
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.backup_save_storage))
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showBackupOptionsDialog = false }) {
                    Text("Close")
                }
            },
        )
    }

    if (showReferDialog) {
        AppReferDialog(
            companyName = activeProfile.companyName,
            userId = currentUserId,
            onDismiss = { showReferDialog = false },
            onShowMessage = viewModel::showMessage,
        )
    }

    if (showDashboardCaShareSheet && isMembershipActive) {
        CaQuickShareBottomSheet(
            profile = activeProfile,
            invoices = invoicesList,
            inventory = inventoryList,
            expenses = expensesList,
            partyPayments = partyPaymentsList,
            partyLedgers = partyLedgersList,
            periodReportsCache = periodReportsCache,
            onEnsureMonthLoaded = { year, month ->
                viewModel.loadPeriodReport(ReportDateFilter.CUSTOM_MONTH, year, month)
            },
            onDownloadCsv = { snapshot ->
                pendingCaPackCsv = snapshot
                createCaPackCsvLauncher.launch(CaShareExporter.defaultCaPackCsvFileName(snapshot.periodLabel))
            },
            onDownloadTallyXml = { snapshot ->
                pendingTallyXmlReport = snapshot
                createTallyXmlLauncher.launch(CaShareExporter.defaultTallyXmlFileName(snapshot.periodLabel))
            },
            onShowMessage = viewModel::showMessage,
            onDismiss = { showDashboardCaShareSheet = false },
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

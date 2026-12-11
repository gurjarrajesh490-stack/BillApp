package com.example.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BusinessProfile
import com.example.model.Expense
import com.example.model.InventoryItem
import com.example.model.Invoice
import com.example.model.MonthlyReportSnapshot
import com.example.model.PartyLedgerPayment
import com.example.model.PartyLedgerSummary
import com.example.model.ReportDateFilter
import com.example.ui.theme.MonoCodeStyle
import com.example.util.CaShareExporter
import com.example.util.IndianGstCalculator
import com.example.util.MonthlyReportCalculator
import kotlinx.coroutines.delay
import java.util.Calendar
import kotlin.math.abs

/**
 * Compact, high-visibility "CA" quick button placed in Dashboard and Reports headers.
 */
@Composable
fun CaHeaderButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilledTonalButton(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag("ca_quick_share_button"),
    ) {
        Icon(
            imageVector = Icons.Filled.AccountBalance,
            contentDescription = stringResource(R.string.ca_quick_share_cd),
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = stringResource(R.string.ca_button_label),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/**
 * Instant CA Quick-Share Bottom Sheet.
 * Reuses already-loaded / session-cached monthly data (zero redundant Firestore reads).
 * Includes:
 * - Pre-Export CA Readiness Checklist
 * - Instant WhatsApp, Email, and Copy Summary
 * - Complete 4-Section CA Excel/CSV Pack download & share
 * - Tally XML (with deduplicated Ledger Masters & Vouchers) download & share
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaQuickShareBottomSheet(
    profile: BusinessProfile,
    fixedReport: MonthlyReportSnapshot? = null,
    invoices: List<Invoice> = emptyList(),
    inventory: List<InventoryItem> = emptyList(),
    expenses: List<Expense> = emptyList(),
    partyPayments: List<PartyLedgerPayment> = emptyList(),
    partyLedgers: List<PartyLedgerSummary> = emptyList(),
    periodReportsCache: Map<String, MonthlyReportSnapshot> = emptyMap(),
    onEnsureMonthLoaded: ((Int, Int) -> Unit)? = null,
    onDownloadCsv: (MonthlyReportSnapshot) -> Unit,
    onDownloadTallyXml: (MonthlyReportSnapshot) -> Unit,
    onShowMessage: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val nowCal = remember { Calendar.getInstance() }

    var selectedYear by remember { mutableIntStateOf(nowCal.get(Calendar.YEAR)) }
    var selectedMonth by remember { mutableIntStateOf(nowCal.get(Calendar.MONTH) + 1) }
    var copiedFeedback by remember { mutableStateOf(false) }
    var checklistExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(2000)
            copiedFeedback = false
        }
    }

    LaunchedEffect(fixedReport, selectedYear, selectedMonth) {
        if (fixedReport == null) {
            onEnsureMonthLoaded?.invoke(selectedYear, selectedMonth)
        }
    }

    val cacheKey = "${ReportDateFilter.CUSTOM_MONTH.name}_${selectedYear}_${selectedMonth}"
    val activeReport = fixedReport
        ?: periodReportsCache[cacheKey]
        ?: remember(
            invoices,
            inventory,
            expenses,
            partyPayments,
            selectedYear,
            selectedMonth,
        ) {
            MonthlyReportCalculator.calculateMonthlyReport(
                invoices = invoices,
                inventory = inventory,
                expenses = expenses,
                partyPayments = partyPayments,
                filter = ReportDateFilter.CUSTOM_MONTH,
                customYear = selectedYear,
                customMonth1Based = selectedMonth,
            )
        }

    val readinessItems = remember(activeReport, profile, inventory) {
        CaShareExporter.evaluateReadinessChecklist(activeReport, profile, inventory)
    }
    val passedChecks = readinessItems.count { it.passed }

    val isProfit = activeReport.netProfit >= 0.0
    val profitColor = if (isProfit) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error
    val profitContainer = if (isProfit) {
        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("ca_quick_share_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Sheet Title
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AccountBalance,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(10.dp).size(20.dp),
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.ca_sheet_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "GSTR-1, ITC, P&L, Stock, Khata & Tally XML",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            // Month Switcher (reuses session cache; fetches date-bounded slice only on cache miss)
            if (fixedReport == null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = {
                                if (selectedMonth == 1) {
                                    selectedMonth = 12
                                    selectedYear -= 1
                                } else {
                                    selectedMonth -= 1
                                }
                            },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("ca_month_prev"),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                        }
                        Text(
                            text = activeReport.periodLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        IconButton(
                            onClick = {
                                if (selectedMonth == 12) {
                                    selectedMonth = 1
                                    selectedYear += 1
                                } else {
                                    selectedMonth += 1
                                }
                            },
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("ca_month_next"),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                ) {
                    Text(
                        text = "Period: ${activeReport.periodLabel}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }

            // Live CA Summary Preview Card (Sales, Expenses, Net Profit/Loss, GST/ITC)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CaMiniMetric(
                            label = "Net Sales",
                            value = "₹${IndianGstCalculator.formatIndianCurrency(activeReport.totalRevenue, false)}",
                            valueColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        CaMiniMetric(
                            label = "Expenses",
                            value = "₹${IndianGstCalculator.formatIndianCurrency(activeReport.totalOperatingExpenses, false)}",
                            valueColor = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f),
                        )
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            color = profitContainer,
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                                Text(
                                    text = if (isProfit) "Net Profit" else "Net Loss",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = profitColor,
                                    maxLines = 1,
                                )
                                Text(
                                    text = "${if (activeReport.netProfit < 0) "-" else ""}₹${IndianGstCalculator.formatIndianCurrency(abs(activeReport.netProfit), false)}",
                                    style = MonoCodeStyle.copy(fontWeight = FontWeight.Bold),
                                    color = profitColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Output GST: ₹${IndianGstCalculator.formatIndianCurrency(activeReport.totalGstCollected, false)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "Total ITC: ₹${IndianGstCalculator.formatIndianCurrency(activeReport.inputTaxCreditGst, false)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val netGst = activeReport.netGstPayable
                        Text(
                            text = "${if (netGst >= 0) "GST Due" else "ITC Cr"}: ₹${IndianGstCalculator.formatIndianCurrency(abs(netGst), false)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (netGst >= 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                        )
                    }
                }
            }

            // Pre-Export Readiness Checklist Card (Expandable)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (passedChecks == readinessItems.size) {
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)
                } else {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.4f)
                },
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { checklistExpanded = !checklistExpanded }
                    .testTag("ca_readiness_checklist_card"),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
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
                                imageVector = if (passedChecks == readinessItems.size) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                                contentDescription = null,
                                tint = if (passedChecks == readinessItems.size) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                },
                                modifier = Modifier.size(18.dp),
                            )
                            Column {
                                Text(
                                    text = "Pre-Export Readiness ($passedChecks/${readinessItems.size} ready)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = if (checklistExpanded) "Tap to hide details" else "Tap to review GSTIN, COGS & ITC checks",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Icon(
                            imageVector = if (checklistExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = "Toggle checklist",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (checklistExpanded) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        readinessItems.forEach { check ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = if (check.passed) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                                    contentDescription = null,
                                    tint = if (check.passed) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(top = 2.dp).size(15.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = check.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = check.detail,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Instant Share Actions: WhatsApp, Email, Copy Summary
            Text(
                text = "Quick Share Summary",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        CaShareExporter.shareViaWhatsApp(context, activeReport, profile)
                            .onFailure { err ->
                                onShowMessage(err.localizedMessage ?: "Unable to open WhatsApp")
                            }
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.tertiary,
                        contentColor = MaterialTheme.colorScheme.onTertiary,
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("ca_share_whatsapp_button"),
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("WhatsApp", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                FilledTonalButton(
                    onClick = {
                        CaShareExporter.shareViaEmail(context, activeReport, profile)
                            .onFailure { err ->
                                onShowMessage(err.localizedMessage ?: "Unable to open email client")
                            }
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("ca_share_email_button"),
                ) {
                    Icon(Icons.Filled.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Email", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                OutlinedButton(
                    onClick = {
                        val summary = CaShareExporter.buildCaSummaryText(activeReport, profile)
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        clipboard?.setPrimaryClip(ClipData.newPlainText("CA Monthly Summary", summary))
                        copiedFeedback = true
                        onShowMessage("Copied CA monthly summary!")
                    },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("ca_copy_summary_button"),
                ) {
                    Icon(
                        imageVector = if (copiedFeedback) Icons.Filled.Check else Icons.Filled.ContentCopy,
                        contentDescription = null,
                        tint = if (copiedFeedback) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (copiedFeedback) "Copied" else "Copy",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Direct Download / Export for CA (4-Section CA Excel/CSV Pack & Tally XML)
            Text(
                text = "Download / Export Files for CA",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onDownloadCsv(activeReport)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("ca_download_csv_button"),
                ) {
                    Icon(Icons.Filled.TableChart, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("CA Excel/CSV Pack (4 Registers)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(
                    onClick = {
                        CaShareExporter.exportAndShareCaPackCsv(
                            context = context,
                            report = activeReport,
                            profile = profile,
                            inventory = inventory,
                            partyLedgers = partyLedgers,
                        ).onFailure { err ->
                            onShowMessage(err.localizedMessage ?: "Failed to share CA Pack")
                        }
                    },
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("ca_share_csv_file_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = "Share CA Excel/CSV Pack",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onDownloadTallyXml(activeReport)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("ca_download_tally_xml_button"),
                ) {
                    Icon(Icons.Filled.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Tally XML (Masters + ${activeReport.periodInvoices.size + activeReport.filteredExpenses.size} Vouchers)",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = {
                        CaShareExporter.exportAndShareTallyXml(context, activeReport, profile)
                            .onFailure { err -> onShowMessage(err.localizedMessage ?: "Failed to share Tally XML") }
                    },
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("ca_share_tally_xml_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = "Share Tally XML file",
                        tint = MaterialTheme.colorScheme.secondary,
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun CaMiniMetric(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        Text(
            text = value,
            style = MonoCodeStyle.copy(fontWeight = FontWeight.Bold),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

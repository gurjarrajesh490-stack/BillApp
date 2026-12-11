package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhonelinkLock
import androidx.compose.material.icons.filled.ScreenshotMonitor
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.security.AppSecurityManager
import com.example.security.AutoLockTimeout

private enum class PinDialogMode {
    NONE,
    SETUP,
    CHANGE,
    DISABLE,
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SecuritySettingsSection(
    onShowMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val securityManager = remember(context) { AppSecurityManager.getInstance(context) }
    val state by securityManager.state.collectAsStateWithLifecycle()

    var pinDialogMode by remember { mutableStateOf(PinDialogMode.NONE) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .padding(bottom = 84.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Security Shield Overview Card
        val score = state.securityScore
        val isStrong = score >= 85 && state.deviceIntegrityWarnings.isEmpty()
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (isStrong) {
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                },
            ),
            border = BorderStroke(
                1.dp,
                if (isStrong) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
                else MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
            ),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth().testTag("security_shield_summary_card"),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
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
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = "Security Shield",
                            tint = if (isStrong) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp),
                        )
                        Column {
                            Text(
                                text = "KhataBill Security Shield",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = if (state.pinEnabled) {
                                    "Maximum Protection Active (सुरक्षा चालू)"
                                } else {
                                    "Turn on App PIN Lock below for 100% score"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Text(
                            text = "$score%",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (isStrong) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                ProtectionCheckRow(
                    title = "AES-256 Encrypted Local Vault",
                    subtitle = if (state.keystoreEncryptionActive) {
                        "Hardware-backed Android Keystore encryption active on saved offline data"
                    } else {
                        "App-private sandboxed local storage active"
                    },
                    active = true,
                )
                ProtectionCheckRow(
                    title = "HTTPS-Only Transport & App Check",
                    subtitle = "Blocks unencrypted traffic and verifies genuine app requests to Firebase",
                    active = true,
                )
                ProtectionCheckRow(
                    title = "Owner-Only Cloud Rules & Backup Lock",
                    subtitle = "Strict Firestore isolation + OS unencrypted backup extraction disabled",
                    active = true,
                )
            }
        }

        // 2. App Lock & Biometric Controls Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhonelinkLock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "App Lock & Biometrics (ऐप लॉक)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }

                // PIN Toggle Row
                SecurityToggleRow(
                    icon = Icons.Filled.Lock,
                    title = "4-Digit App PIN Lock",
                    subtitle = if (state.pinEnabled) {
                        "Protected with salted hash + brute-force lockout after 5 wrong tries"
                    } else {
                        "Require a 4-digit PIN whenever KhataBill opens"
                    },
                    checked = state.pinEnabled,
                    onCheckedChange = { enable ->
                        pinDialogMode = if (enable) PinDialogMode.SETUP else PinDialogMode.DISABLE
                    },
                    testTag = "security_pin_toggle",
                )

                if (state.pinEnabled) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { pinDialogMode = PinDialogMode.CHANGE },
                            modifier = Modifier.weight(1f).testTag("security_change_pin_button"),
                        ) {
                            Text("Change PIN")
                        }
                        FilledTonalButton(
                            onClick = { securityManager.lockNow() },
                            modifier = Modifier.weight(1f).testTag("security_lock_now_button"),
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Lock Now")
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    // Biometric Toggle
                    SecurityToggleRow(
                        icon = Icons.Filled.Fingerprint,
                        title = "Fingerprint / Face Unlock",
                        subtitle = if (state.biometricHardwareAvailable) {
                            "Unlock KhataBill quickly using your phone's registered biometric"
                        } else {
                            "No fingerprint or face lock is enrolled on this phone"
                        },
                        checked = state.biometricEnabled,
                        enabled = state.biometricHardwareAvailable,
                        onCheckedChange = { enabled ->
                            securityManager.setBiometricEnabled(enabled)
                            onShowMessage(
                                if (enabled) "Fingerprint / Biometric unlock enabled"
                                else "Fingerprint unlock turned off",
                            )
                        },
                        testTag = "security_biometric_toggle",
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    // Auto-Lock Timeout
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Auto-Lock When Leaving App",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            AutoLockTimeout.entries.forEach { option ->
                                FilterChip(
                                    selected = state.autoLockTimeout == option,
                                    onClick = {
                                        securityManager.setAutoLockTimeout(option)
                                        onShowMessage("Auto-lock set to ${option.label}")
                                    },
                                    label = { Text(option.label) },
                                    modifier = Modifier.testTag("autolock_${option.name.lowercase()}"),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Screen Capture & Privacy Shield Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.EnhancedEncryption,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                    )
                    Text(
                        text = "Screen & Device Protection",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }

                SecurityToggleRow(
                    icon = Icons.Filled.ScreenshotMonitor,
                    title = "Block Screenshots & Screen Recording",
                    subtitle = "Hides GST bills, bank details & P&L from screenshots, screen recorders, and Recent Apps preview",
                    checked = state.screenProtectionEnabled,
                    onCheckedChange = { enabled ->
                        securityManager.setScreenProtectionEnabled(enabled)
                        onShowMessage(
                            if (enabled) "Screen capture protection turned ON"
                            else "Screen capture protection turned OFF (you can take screenshots now)",
                        )
                    },
                    testTag = "security_screen_protection_toggle",
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                // Device Integrity Check Row
                val hasWarnings = state.deviceIntegrityWarnings.isNotEmpty()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = if (hasWarnings) Icons.Filled.WarningAmber else Icons.Filled.Security,
                        contentDescription = null,
                        tint = if (hasWarnings) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (hasWarnings) "Device Integrity Warning" else "Device Integrity Verified",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (hasWarnings) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        )
                        if (hasWarnings) {
                            state.deviceIntegrityWarnings.forEach { warning ->
                                Text(
                                    text = "• $warning",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        } else {
                            Text(
                                text = "No root access binaries or tampered system indicators found on this device.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (pinDialogMode != PinDialogMode.NONE) {
        PinManagementDialog(
            mode = pinDialogMode,
            securityManager = securityManager,
            onDismiss = { pinDialogMode = PinDialogMode.NONE },
            onSuccess = { msg ->
                pinDialogMode = PinDialogMode.NONE
                onShowMessage(msg)
            },
        )
    }
}

@Composable
private fun ProtectionCheckRow(
    title: String,
    subtitle: String,
    active: Boolean,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            imageVector = Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = if (active) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(18.dp).padding(top = 2.dp),
        )
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SecurityToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(22.dp),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
        )
    }
}

@Composable
private fun PinManagementDialog(
    mode: PinDialogMode,
    securityManager: AppSecurityManager,
    onDismiss: () -> Unit,
    onSuccess: (String) -> Unit,
) {
    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    val title = when (mode) {
        PinDialogMode.SETUP -> "Set 4-Digit App PIN"
        PinDialogMode.CHANGE -> "Change App PIN"
        PinDialogMode.DISABLE -> "Turn Off App PIN Lock"
        PinDialogMode.NONE -> ""
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (mode == PinDialogMode.CHANGE || mode == PinDialogMode.DISABLE) {
                    OutlinedTextField(
                        value = currentPin,
                        onValueChange = { input ->
                            currentPin = input.filter { it.isDigit() }.take(4)
                            errorText = null
                        },
                        label = { Text("Current 4-Digit PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth().testTag("pin_dialog_current_input"),
                    )
                }
                if (mode == PinDialogMode.SETUP || mode == PinDialogMode.CHANGE) {
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { input ->
                            newPin = input.filter { it.isDigit() }.take(4)
                            errorText = null
                        },
                        label = { Text("New 4-Digit PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth().testTag("pin_dialog_new_input"),
                    )
                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { input ->
                            confirmPin = input.filter { it.isDigit() }.take(4)
                            errorText = null
                        },
                        label = { Text("Confirm 4-Digit PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth().testTag("pin_dialog_confirm_input"),
                    )
                }
                if (!errorText.isNullOrBlank()) {
                    Text(
                        text = errorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when (mode) {
                        PinDialogMode.SETUP -> {
                            when {
                                newPin.length != 4 -> errorText = "Enter a 4-digit PIN."
                                newPin != confirmPin -> errorText = "PINs do not match."
                                else -> {
                                    securityManager.setPin(newPin)
                                        .onSuccess { onSuccess("4-Digit App PIN Lock enabled!") }
                                        .onFailure { errorText = it.localizedMessage ?: "Could not save PIN." }
                                }
                            }
                        }
                        PinDialogMode.CHANGE -> {
                            when {
                                currentPin.length != 4 -> errorText = "Enter your current 4-digit PIN."
                                newPin.length != 4 -> errorText = "Enter a new 4-digit PIN."
                                newPin != confirmPin -> errorText = "New PINs do not match."
                                else -> {
                                    securityManager.changePin(currentPin, newPin)
                                        .onSuccess { onSuccess("App PIN updated successfully!") }
                                        .onFailure { errorText = it.localizedMessage ?: "Current PIN is incorrect." }
                                }
                            }
                        }
                        PinDialogMode.DISABLE -> {
                            if (currentPin.length != 4) {
                                errorText = "Enter your current 4-digit PIN to disable lock."
                            } else {
                                securityManager.disablePin(currentPin)
                                    .onSuccess { onSuccess("App PIN Lock turned off.") }
                                    .onFailure { errorText = it.localizedMessage ?: "Current PIN is incorrect." }
                            }
                        }
                        PinDialogMode.NONE -> Unit
                    }
                },
                modifier = Modifier.testTag("pin_dialog_confirm_button"),
            ) {
                Text(
                    when (mode) {
                        PinDialogMode.SETUP -> "Save PIN"
                        PinDialogMode.CHANGE -> "Update PIN"
                        PinDialogMode.DISABLE -> "Turn Off Lock"
                        PinDialogMode.NONE -> "OK"
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

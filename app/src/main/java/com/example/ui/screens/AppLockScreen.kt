package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.security.AppSecurityManager
import com.example.security.AppSecurityState
import com.example.security.PinVerifyResult
import kotlinx.coroutines.delay

private const val PIN_LENGTH = 4

private tailrec fun Context.findActivityOrNull(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivityOrNull()
    else -> null
}

@Composable
fun AppLockScreen(
    securityState: AppSecurityState,
    securityManager: AppSecurityManager,
    userEmail: String,
    onForgotPinSignOut: () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivityOrNull() }
    var enteredPin by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showForgotDialog by remember { mutableStateOf(false) }
    var lockoutRemainingSec by remember(securityState.lockoutUntilMillis) {
        mutableIntStateOf(securityState.remainingLockoutSeconds())
    }

    // Live countdown during brute-force lockout
    LaunchedEffect(securityState.lockoutUntilMillis) {
        while (true) {
            val left = securityState.remainingLockoutSeconds()
            lockoutRemainingSec = left
            if (left <= 0) break
            delay(1_000L)
        }
    }

    // Auto-prompt biometric once when lock screen opens if enabled and not locked out
    LaunchedEffect(securityState.biometricEnabled, securityState.isLocked) {
        if (securityState.isLocked &&
            securityState.biometricEnabled &&
            securityState.biometricHardwareAvailable &&
            !securityState.isInLockout &&
            activity != null
        ) {
            securityManager.launchBiometricPrompt(
                activity = activity,
                onSuccess = { errorMessage = null },
                onError = { msg -> errorMessage = msg },
            )
        }
    }

    val isLockedOut = lockoutRemainingSec > 0

    fun handleDigit(digit: String) {
        if (isLockedOut || enteredPin.length >= PIN_LENGTH) return
        errorMessage = null
        val updated = enteredPin + digit
        enteredPin = updated
        if (updated.length == PIN_LENGTH) {
            when (val res = securityManager.unlockWithPin(updated)) {
                PinVerifyResult.Unlocked -> {
                    enteredPin = ""
                    errorMessage = null
                }
                is PinVerifyResult.WrongPin -> {
                    enteredPin = ""
                    errorMessage = "Wrong PIN. ${res.remainingAttempts} attempt(s) left before lockout."
                }
                is PinVerifyResult.LockedOut -> {
                    enteredPin = ""
                    lockoutRemainingSec = res.waitSeconds
                    errorMessage = "Too many wrong attempts. Try again in ${res.waitSeconds}s."
                }
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .testTag("app_lock_screen"),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                            MaterialTheme.colorScheme.background,
                            MaterialTheme.colorScheme.background,
                        ),
                    ),
                )
                .windowInsetsPadding(WindowInsets.safeDrawing),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                // Shield Emblem
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier.size(72.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "KhataBill Locked",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "KhataBill Protected",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = if (isLockedOut) {
                            "Security lockout active — wait ${lockoutRemainingSec}s"
                        } else {
                            "Enter your 4-digit App PIN to unlock"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isLockedOut) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    if (userEmail.isNotBlank()) {
                        Text(
                            text = userEmail,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                // PIN Dots Indicator
                Row(
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 8.dp),
                ) {
                    repeat(PIN_LENGTH) { index ->
                        val filled = index < enteredPin.length
                        val scale by animateFloatAsState(
                            targetValue = if (filled) 1.18f else 1f,
                            animationSpec = spring(dampingRatio = 0.55f),
                            label = "pinDotScale",
                        )
                        val dotColor by animateColorAsState(
                            targetValue = when {
                                isLockedOut -> MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                                filled -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.outlineVariant
                            },
                            label = "pinDotColor",
                        )
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .scale(scale)
                                .clip(CircleShape)
                                .background(dotColor),
                        )
                    }
                }

                // Error / Lockout Banner
                if (!errorMessage.isNullOrBlank() || isLockedOut) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.8f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (isLockedOut) {
                                "Too many failed attempts. Locked for ${lockoutRemainingSec} seconds."
                            } else {
                                errorMessage.orEmpty()
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                } else {
                    Spacer(Modifier.height(6.dp))
                }

                // Numeric Keypad
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    for (row in rows) {
                        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                            for (digit in row) {
                                PinKeyButton(
                                    label = digit,
                                    enabled = !isLockedOut,
                                    onClick = { handleDigit(digit) },
                                    testTag = "pin_key_$digit",
                                )
                            }
                        }
                    }

                    // Bottom row: Biometric | 0 | Backspace
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(22.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (securityState.biometricEnabled && securityState.biometricHardwareAvailable && activity != null) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier
                                    .size(68.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = !isLockedOut) {
                                        securityManager.launchBiometricPrompt(
                                            activity = activity,
                                            onSuccess = { errorMessage = null },
                                            onError = { msg -> errorMessage = msg },
                                        )
                                    }
                                    .testTag("pin_biometric_button"),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Fingerprint,
                                        contentDescription = "Unlock with Fingerprint",
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(30.dp),
                                    )
                                }
                            }
                        } else {
                            Spacer(Modifier.size(68.dp))
                        }

                        PinKeyButton(
                            label = "0",
                            enabled = !isLockedOut,
                            onClick = { handleDigit("0") },
                            testTag = "pin_key_0",
                        )

                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .clickable(enabled = !isLockedOut && enteredPin.isNotEmpty()) {
                                    enteredPin = enteredPin.dropLast(1)
                                }
                                .testTag("pin_key_backspace"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Backspace,
                                    contentDescription = "Delete digit",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))

                // Safe Recovery Path
                TextButton(
                    onClick = { showForgotDialog = true },
                    modifier = Modifier.testTag("app_lock_forgot_pin_button"),
                ) {
                    Text("Forgot PIN? Verify via Google Sign-In")
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Encrypted Local Vault • Zero-Trust Cloud Rules",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showForgotDialog) {
        AlertDialog(
            onDismissRequest = { showForgotDialog = false },
            title = { Text("Reset App PIN?") },
            text = {
                Text(
                    "To protect your business bills, resetting a forgotten PIN requires signing out and signing back in with your verified Google account. Your cloud bills and data will stay completely safe.",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showForgotDialog = false
                        onForgotPinSignOut()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier.testTag("confirm_forgot_pin_signout"),
                ) {
                    Text("Sign Out & Reset PIN")
                }
            },
            dismissButton = {
                TextButton(onClick = { showForgotDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun PinKeyButton(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    testTag: String,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .size(68.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                },
            )
        }
    }
}

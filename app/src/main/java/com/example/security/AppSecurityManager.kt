package com.example.security

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import com.example.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

enum class AutoLockTimeout(val seconds: Int, val label: String) {
    IMMEDIATE(0, "Immediate"),
    THIRTY_SEC(30, "30 sec"),
    ONE_MIN(60, "1 min"),
    FIVE_MIN(300, "5 min"),
    ;

    companion object {
        fun fromSeconds(seconds: Int): AutoLockTimeout =
            entries.firstOrNull { it.seconds == seconds } ?: THIRTY_SEC
    }
}

data class AppSecurityState(
    val pinEnabled: Boolean = false,
    val biometricEnabled: Boolean = false,
    val biometricHardwareAvailable: Boolean = false,
    val screenProtectionEnabled: Boolean = true,
    val autoLockTimeout: AutoLockTimeout = AutoLockTimeout.THIRTY_SEC,
    val isLocked: Boolean = false,
    val failedAttempts: Int = 0,
    val lockoutUntilMillis: Long = 0L,
    val keystoreEncryptionActive: Boolean = false,
    val deviceIntegrityWarnings: List<String> = emptyList(),
) {
    val isInLockout: Boolean
        get() = lockoutUntilMillis > System.currentTimeMillis()

    fun remainingLockoutSeconds(nowMillis: Long = System.currentTimeMillis()): Int =
        (((lockoutUntilMillis - nowMillis) + 999L) / 1000L).toInt().coerceAtLeast(0)

    /**
     * Overall security readiness score (0..100) reflecting active real protections.
     */
    val securityScore: Int
        get() {
            var score = 40 // Base: Google Auth + Zero-Trust Firestore + HTTPS-Only + App Check
            if (keystoreEncryptionActive) score += 20
            if (screenProtectionEnabled) score += 15
            if (pinEnabled) score += 20
            if (pinEnabled && biometricEnabled && biometricHardwareAvailable) score += 5
            if (deviceIntegrityWarnings.isNotEmpty()) score = (score - 15).coerceAtLeast(25)
            return score.coerceIn(0, 100)
        }
}

sealed interface PinVerifyResult {
    data object Unlocked : PinVerifyResult
    data class WrongPin(val remainingAttempts: Int) : PinVerifyResult
    data class LockedOut(val waitSeconds: Int) : PinVerifyResult
}

/**
 * Central application security controller managing:
 * - Salted PBKDF2 App Lock PIN & brute-force lockout
 * - Platform BiometricPrompt unlock (API 28+)
 * - Auto-lock timeout when returning from background
 * - Screen capture & recent-apps thumbnail protection (FLAG_SECURE)
 * - Device integrity / tamper checks
 */
class AppSecurityManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var backgroundedAtMillis: Long = 0L

    private val _state = MutableStateFlow(buildInitialState())
    val state: StateFlow<AppSecurityState> = _state.asStateFlow()

    private fun buildInitialState(): AppSecurityState {
        val storedHash = prefs.getString(KEY_PIN_HASH, "").orEmpty()
        val pinEnabled = prefs.getBoolean(KEY_PIN_ENABLED, false) && storedHash.isNotBlank()
        val bioAvailable = checkBiometricAvailable(appContext)
        val bioEnabled = pinEnabled && bioAvailable && prefs.getBoolean(KEY_BIOMETRIC_ENABLED, false)
        val screenProtect = prefs.getBoolean(KEY_SCREEN_PROTECTION, true)
        val timeout = AutoLockTimeout.fromSeconds(prefs.getInt(KEY_AUTO_LOCK_SECONDS, AutoLockTimeout.THIRTY_SEC.seconds))
        val failed = prefs.getInt(KEY_FAILED_ATTEMPTS, 0).coerceAtLeast(0)
        val lockoutUntil = prefs.getLong(KEY_LOCKOUT_UNTIL, 0L)
        return AppSecurityState(
            pinEnabled = pinEnabled,
            biometricEnabled = bioEnabled,
            biometricHardwareAvailable = bioAvailable,
            screenProtectionEnabled = screenProtect,
            autoLockTimeout = timeout,
            isLocked = pinEnabled, // Always lock on cold start when PIN is enabled
            failedAttempts = failed,
            lockoutUntilMillis = lockoutUntil,
            keystoreEncryptionActive = AppCryptoVault.isKeystoreEncryptionAvailable(),
            deviceIntegrityWarnings = detectDeviceIntegrityWarnings(),
        )
    }

    fun setPin(newPin: String): Result<Unit> = runCatching {
        val hash = AppCryptoVault.hashPin(newPin)
        prefs.edit()
            .putString(KEY_PIN_HASH, hash)
            .putBoolean(KEY_PIN_ENABLED, true)
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL, 0L)
            .apply()
        _state.value = _state.value.copy(
            pinEnabled = true,
            isLocked = false,
            failedAttempts = 0,
            lockoutUntilMillis = 0L,
        )
    }

    fun verifyCurrentPin(pin: String): Boolean {
        val storedHash = prefs.getString(KEY_PIN_HASH, "").orEmpty()
        if (storedHash.isBlank()) return false
        return AppCryptoVault.verifyPin(pin, storedHash)
    }

    fun changePin(currentPin: String, newPin: String): Result<Unit> = runCatching {
        require(verifyCurrentPin(currentPin)) { "Current PIN is incorrect." }
        val hash = AppCryptoVault.hashPin(newPin)
        prefs.edit()
            .putString(KEY_PIN_HASH, hash)
            .putBoolean(KEY_PIN_ENABLED, true)
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL, 0L)
            .apply()
        _state.value = _state.value.copy(
            pinEnabled = true,
            failedAttempts = 0,
            lockoutUntilMillis = 0L,
        )
    }

    fun disablePin(currentPin: String): Result<Unit> = runCatching {
        require(verifyCurrentPin(currentPin)) { "Current PIN is incorrect." }
        clearPinLockInternal()
    }

    /**
     * Called only after a full Google Sign-Out recovery flow so a forgotten PIN never permanently
     * traps the verified account owner, while preventing unauthorized bypass without Google re-auth.
     */
    fun resetPinOnSignOut() {
        clearPinLockInternal()
    }

    private fun clearPinLockInternal() {
        prefs.edit()
            .remove(KEY_PIN_HASH)
            .putBoolean(KEY_PIN_ENABLED, false)
            .putBoolean(KEY_BIOMETRIC_ENABLED, false)
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL, 0L)
            .putInt(KEY_LOCKOUT_COUNT, 0)
            .apply()
        _state.value = _state.value.copy(
            pinEnabled = false,
            biometricEnabled = false,
            isLocked = false,
            failedAttempts = 0,
            lockoutUntilMillis = 0L,
        )
    }

    fun unlockWithPin(candidatePin: String, nowMillis: Long = System.currentTimeMillis()): PinVerifyResult {
        val current = _state.value
        if (!current.pinEnabled) {
            _state.value = current.copy(isLocked = false)
            return PinVerifyResult.Unlocked
        }
        if (current.lockoutUntilMillis > nowMillis) {
            return PinVerifyResult.LockedOut(current.remainingLockoutSeconds(nowMillis))
        }

        val storedHash = prefs.getString(KEY_PIN_HASH, "").orEmpty()
        if (AppCryptoVault.verifyPin(candidatePin, storedHash)) {
            prefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL, 0L)
                .putInt(KEY_LOCKOUT_COUNT, 0)
                .apply()
            backgroundedAtMillis = 0L
            _state.value = current.copy(
                isLocked = false,
                failedAttempts = 0,
                lockoutUntilMillis = 0L,
            )
            return PinVerifyResult.Unlocked
        }

        val newFailures = current.failedAttempts + 1
        return if (newFailures >= MAX_ATTEMPTS_BEFORE_LOCKOUT) {
            val lockoutCount = (prefs.getInt(KEY_LOCKOUT_COUNT, 0) + 1).coerceAtMost(4)
            val waitSeconds = LOCKOUT_BASE_SECONDS * lockoutCount
            val until = nowMillis + waitSeconds * 1000L
            prefs.edit()
                .putInt(KEY_FAILED_ATTEMPTS, 0)
                .putLong(KEY_LOCKOUT_UNTIL, until)
                .putInt(KEY_LOCKOUT_COUNT, lockoutCount)
                .apply()
            _state.value = current.copy(
                failedAttempts = 0,
                lockoutUntilMillis = until,
            )
            PinVerifyResult.LockedOut(waitSeconds)
        } else {
            prefs.edit().putInt(KEY_FAILED_ATTEMPTS, newFailures).apply()
            _state.value = current.copy(failedAttempts = newFailures)
            PinVerifyResult.WrongPin(MAX_ATTEMPTS_BEFORE_LOCKOUT - newFailures)
        }
    }

    fun markBiometricUnlocked() {
        prefs.edit()
            .putInt(KEY_FAILED_ATTEMPTS, 0)
            .putLong(KEY_LOCKOUT_UNTIL, 0L)
            .putInt(KEY_LOCKOUT_COUNT, 0)
            .apply()
        backgroundedAtMillis = 0L
        _state.value = _state.value.copy(
            isLocked = false,
            failedAttempts = 0,
            lockoutUntilMillis = 0L,
        )
    }

    fun setBiometricEnabled(enabled: Boolean) {
        val current = _state.value
        val effective = enabled && current.pinEnabled && current.biometricHardwareAvailable
        prefs.edit().putBoolean(KEY_BIOMETRIC_ENABLED, effective).apply()
        _state.value = current.copy(biometricEnabled = effective)
    }

    fun setScreenProtectionEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SCREEN_PROTECTION, enabled).apply()
        _state.value = _state.value.copy(screenProtectionEnabled = enabled)
    }

    fun setAutoLockTimeout(timeout: AutoLockTimeout) {
        prefs.edit().putInt(KEY_AUTO_LOCK_SECONDS, timeout.seconds).apply()
        _state.value = _state.value.copy(autoLockTimeout = timeout)
    }

    fun lockNow() {
        if (_state.value.pinEnabled) {
            _state.value = _state.value.copy(isLocked = true)
        }
    }

    fun onAppBackgrounded(nowMillis: Long = System.currentTimeMillis()) {
        if (_state.value.pinEnabled && !_state.value.isLocked) {
            backgroundedAtMillis = nowMillis
        }
    }

    fun onAppForegrounded(nowMillis: Long = System.currentTimeMillis()) {
        val current = _state.value
        if (!current.pinEnabled) return
        if (current.isLocked) return
        val bgAt = backgroundedAtMillis
        backgroundedAtMillis = 0L
        if (bgAt <= 0L) return
        val elapsedMillis = (nowMillis - bgAt).coerceAtLeast(0L)
        val thresholdMillis = current.autoLockTimeout.seconds * 1000L
        if (elapsedMillis >= thresholdMillis) {
            _state.value = current.copy(isLocked = true)
        }
    }

    /**
     * Launches Android's native BiometricPrompt (API 28+) without requiring extra dependencies.
     */
    fun launchBiometricPrompt(
        activity: Activity,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onError("Biometric unlock requires Android 9 or newer. Use your App PIN.")
            return
        }
        runCatching {
            val builder = BiometricPrompt.Builder(activity)
                .setTitle("Unlock KhataBill")
                .setSubtitle("Verify your fingerprint or face to access business bills")
                .setNegativeButton(
                    "Use PIN",
                    activity.mainExecutor,
                ) { _, _ -> /* User chose PIN fallback */ }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.BIOMETRIC_WEAK,
                )
            }

            val prompt = builder.build()
            val cancellationSignal = CancellationSignal()
            prompt.authenticate(
                cancellationSignal,
                activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        markBiometricUnlocked()
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        if (errorCode != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED &&
                            errorCode != BiometricPrompt.BIOMETRIC_ERROR_CANCELED
                        ) {
                            onError(errString?.toString().orEmpty().ifBlank { "Biometric authentication failed." })
                        }
                    }

                    override fun onAuthenticationFailed() {
                        onError("Fingerprint not recognized. Try again or enter your PIN.")
                    }
                },
            )
        }.onFailure { err ->
            onError(err.localizedMessage ?: "Biometric unlock unavailable on this device.")
        }
    }

    companion object {
        private const val PREFS_NAME = "khatabill_security_prefs"
        private const val KEY_PIN_HASH = "pin_hash_v1"
        private const val KEY_PIN_ENABLED = "pin_enabled_v1"
        private const val KEY_BIOMETRIC_ENABLED = "biometric_enabled_v1"
        private const val KEY_SCREEN_PROTECTION = "screen_protection_v1"
        private const val KEY_AUTO_LOCK_SECONDS = "auto_lock_seconds_v1"
        private const val KEY_FAILED_ATTEMPTS = "failed_attempts_v1"
        private const val KEY_LOCKOUT_UNTIL = "lockout_until_v1"
        private const val KEY_LOCKOUT_COUNT = "lockout_count_v1"

        const val MAX_ATTEMPTS_BEFORE_LOCKOUT = 5
        const val LOCKOUT_BASE_SECONDS = 30

        @Volatile
        private var instance: AppSecurityManager? = null

        fun getInstance(context: Context): AppSecurityManager =
            instance ?: synchronized(this) {
                instance ?: AppSecurityManager(context).also { instance = it }
            }

        fun checkBiometricAvailable(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val bm = context.getSystemService(BiometricManager::class.java)
                if (bm != null) {
                    val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        bm.canAuthenticate(
                            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                                BiometricManager.Authenticators.BIOMETRIC_WEAK,
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        bm.canAuthenticate()
                    }
                    return result == BiometricManager.BIOMETRIC_SUCCESS
                }
            }
            val pm = context.packageManager
            val hasFp = pm.hasSystemFeature(PackageManager.FEATURE_FINGERPRINT)
            val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            return hasFp && (km?.isDeviceSecure == true)
        }

        /**
         * Lightweight, honest runtime integrity check for rooted devices or test-key OS builds.
         */
        fun detectDeviceIntegrityWarnings(): List<String> {
            val warnings = mutableListOf<String>()
            val suPaths = listOf(
                "/system/app/Superuser.apk",
                "/sbin/su",
                "/system/bin/su",
                "/system/xbin/su",
                "/data/local/xbin/su",
                "/data/local/bin/su",
                "/system/sd/xbin/su",
                "/su/bin/su",
            )
            if (suPaths.any { runCatching { File(it).exists() }.getOrDefault(false) }) {
                warnings += "Root access binary detected on this device. Avoid sharing this phone."
            }
            if (!BuildConfig.DEBUG && Build.TAGS?.contains("test-keys", ignoreCase = true) == true) {
                warnings += "Unofficial Android system build detected (test-keys)."
            }
            return warnings
        }
    }
}

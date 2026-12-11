package com.example

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.firebase.configureAppCheck
import com.example.firebase.onGoogleSignInClicked
import com.example.firebase.signOut
import com.example.security.AppSecurityManager
import com.example.ui.KhataBillApp
import com.example.ui.screens.AppLockScreen
import com.example.ui.screens.GoogleLoginGateScreen
import com.example.ui.theme.KhataBillTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

class MainActivity : ComponentActivity() {

    private lateinit var securityManager: AppSecurityManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // STEP 1: Configure App Check with launch intent before any UI, ViewModels, or Firebase ops
        configureAppCheck(this, intent)

        // STEP 2: Initialize app security manager and apply initial FLAG_SECURE screen protection
        securityManager = AppSecurityManager.getInstance(this)
        applyScreenProtectionFlag(securityManager.state.value.screenProtectionEnabled)

        enableEdgeToEdge()

        setContent {
            KhataBillTheme {
                AppContent(
                    securityManager = securityManager,
                    onScreenProtectionChanged = ::applyScreenProtectionFlag,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (::securityManager.isInitialized) {
            securityManager.onAppForegrounded()
        }
    }

    override fun onStop() {
        if (::securityManager.isInitialized) {
            securityManager.onAppBackgrounded()
        }
        super.onStop()
    }

    private fun applyScreenProtectionFlag(enabled: Boolean) {
        if (enabled) {
            window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE,
            )
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

@Composable
private fun AppContent(
    securityManager: AppSecurityManager,
    onScreenProtectionChanged: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val firebaseAuth = remember { runCatching { Firebase.auth }.getOrNull() }
    var currentUser by remember { mutableStateOf(firebaseAuth?.currentUser) }
    var isSigningIn by remember { mutableStateOf(false) }
    var loginError by remember { mutableStateOf<String?>(null) }

    val securityState by securityManager.state.collectAsStateWithLifecycle()

    LaunchedEffect(securityState.screenProtectionEnabled) {
        onScreenProtectionChanged(securityState.screenProtectionEnabled)
    }

    DisposableEffect(firebaseAuth) {
        if (firebaseAuth == null) {
            onDispose { }
        } else {
            val listener = FirebaseAuth.AuthStateListener { auth ->
                currentUser = auth.currentUser
                if (auth.currentUser != null) {
                    loginError = null
                    isSigningIn = false
                }
            }
            firebaseAuth.addAuthStateListener(listener)
            onDispose { firebaseAuth.removeAuthStateListener(listener) }
        }
    }

    val user = currentUser
    if (user == null) {
        GoogleLoginGateScreen(
            isSigningIn = isSigningIn,
            errorMessage = loginError,
            onLoginWithGoogle = {
                if (!isSigningIn) {
                    isSigningIn = true
                    loginError = null
                    onGoogleSignInClicked(
                        context = context,
                        credentialManager = credentialManager,
                        onAuthSuccess = {
                            isSigningIn = false
                            loginError = null
                            currentUser = firebaseAuth?.currentUser
                        },
                        onAuthError = { msg ->
                            isSigningIn = false
                            loginError = msg
                        },
                        scope = scope,
                        onAuthCancelled = {
                            isSigningIn = false
                        },
                    )
                }
            },
        )
        return
    }

    if (securityState.pinEnabled && securityState.isLocked) {
        AppLockScreen(
            securityState = securityState,
            securityManager = securityManager,
            userEmail = user.email.orEmpty(),
            onForgotPinSignOut = {
                securityManager.resetPinOnSignOut()
                signOut(
                    credentialManager = credentialManager,
                    scope = scope,
                    onSignOutComplete = {
                        currentUser = firebaseAuth?.currentUser
                    },
                )
            },
        )
        return
    }

    val activeUserId = user.uid
    val resolvedPhotoUrl = user.photoUrl?.toString()?.takeIf { it.isNotBlank() }
        ?: user.providerData.firstNotNullOfOrNull { info ->
            info.photoUrl?.toString()?.takeIf { it.isNotBlank() }
        }.orEmpty()
    val resolvedDisplayName = user.displayName?.takeIf { it.isNotBlank() }
        ?: user.providerData.firstNotNullOfOrNull { info ->
            info.displayName?.takeIf { it.isNotBlank() }
        }.orEmpty()

    key(activeUserId) {
        KhataBillApp(
            currentUserId = activeUserId,
            isCloudSignedIn = true,
            userEmail = user.email.orEmpty(),
            userDisplayName = resolvedDisplayName,
            userPhotoUrl = resolvedPhotoUrl,
            onAuthStateUpdated = { currentUser = firebaseAuth?.currentUser },
        )
    }
}

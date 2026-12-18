package com.clipvault.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipvault.auth.AuthManager
import com.clipvault.auth.AuthState
import com.clipvault.auth.BiometricAuthenticator
import com.clipvault.ui.lock.LockScreen
import com.clipvault.ui.navigation.ClipVaultNavHost

private fun Context.findFragmentActivity(): FragmentActivity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is FragmentActivity) return c
        c = c.baseContext
    }
    return null
}

/**
 * Top-level composable: lock gate + navigation. The NavHost (and everything that shows
 * clip data) is only composed while the vault is [AuthState.Unlocked].
 */
@Composable
fun ClipVaultRoot(
    authManager: AuthManager,
    authenticator: BiometricAuthenticator,
) {
    val authState by authManager.state.collectAsStateWithLifecycle()
    val activity = LocalContext.current.findFragmentActivity()

    var errorMessage by remember { mutableStateOf<String?>(null) }
    var promptActive by remember { mutableStateOf(false) }
    var autoTried by remember { mutableStateOf(false) }

    fun startUnlock() {
        if (activity == null) return
        if (authManager.state.value == AuthState.Authenticating && !promptActive) {
            // Stale attempt (e.g. activity was recreated mid-prompt): reset and retry.
            authManager.onAuthFailed()
        }
        if (!authManager.beginAuthentication()) return
        errorMessage = null
        promptActive = true
        authenticator.authenticate(
            activity = activity,
            onSuccess = {
                promptActive = false
                authManager.onAuthSucceeded()
            },
            onFailure = { code, msg ->
                promptActive = false
                authManager.onAuthFailed()
                val cancelled = code == BiometricPrompt.ERROR_USER_CANCELED ||
                    code == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                    code == BiometricPrompt.ERROR_CANCELED
                errorMessage = if (cancelled) null else msg.toString()
            },
        )
    }

    // Auto-prompt once per lock session when the screen resumes.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (authManager.state.value == AuthState.Locked && !autoTried) {
            autoTried = true
            startUnlock()
        }
    }
    LaunchedEffect(authState is AuthState.Unlocked) {
        if (authState is AuthState.Unlocked) {
            autoTried = false
            errorMessage = null
        }
    }

    if (authState is AuthState.Unlocked) {
        ClipVaultNavHost()
    } else {
        LockScreen(
            authenticating = authState is AuthState.Authenticating,
            errorMessage = errorMessage,
            onUnlock = { startUnlock() },
        )
    }
}

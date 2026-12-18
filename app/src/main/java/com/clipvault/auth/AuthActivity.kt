package com.clipvault.auth

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.fragment.app.FragmentActivity
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Transparent host for BiometricPrompt, used by the overlay and tile. The result is
 * reported through [AuthManager.state]; callers must have called beginAuthentication().
 */
@AndroidEntryPoint
class AuthActivity : FragmentActivity() {

    @Inject lateinit var authManager: AuthManager
    @Inject lateinit var authenticator: BiometricAuthenticator

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

        if (authManager.state.value != AuthState.Authenticating) {
            // Nothing pending (already unlocked, or stale launch): nothing to do.
            finish()
            return
        }
        if (savedInstanceState == null) {
            window.decorView.post {
                if (isFinishing || isDestroyed) return@post
                authenticator.authenticate(
                    this,
                    onSuccess = {
                        authManager.onAuthSucceeded()
                        finish()
                    },
                    onFailure = { _, _ ->
                        authManager.onAuthFailed()
                        finish()
                    },
                )
            }
        }
    }

    override fun onDestroy() {
        if (isFinishing && authManager.state.value == AuthState.Authenticating) {
            authManager.onAuthFailed()
        }
        super.onDestroy()
    }

    override fun finish() {
        super.finish()
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        fun intent(context: Context): Intent =
            Intent(context, AuthActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS,
            )
    }
}

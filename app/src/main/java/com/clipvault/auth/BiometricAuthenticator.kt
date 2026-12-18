package com.clipvault.auth

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.clipvault.R
import com.clipvault.util.isDeviceSecure
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs a BiometricPrompt (biometric or device credential) without a CryptoObject.
 * The CryptoObject is deliberately omitted: BIOMETRIC_*|DEVICE_CREDENTIAL with a
 * CryptoObject is unsupported on API 28-29.
 */
@Singleton
class BiometricAuthenticator @Inject constructor(
    @ApplicationContext private val appContext: Context,
) {

    fun authenticate(
        activity: FragmentActivity,
        onSuccess: () -> Unit,
        onFailure: (code: Int, msg: CharSequence) -> Unit,
    ) {
        val authenticators = authenticators()
        val canAuth = BiometricManager.from(activity).canAuthenticate(authenticators)
        if (canAuth != BiometricManager.BIOMETRIC_SUCCESS && !isDeviceSecure(activity)) {
            onFailure(NO_SECURE_LOCK, activity.getString(R.string.auth_no_secure_lock))
            return
        }

        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                onFailure(errorCode, errString)
            }

            // onAuthenticationFailed (unrecognized finger) is not terminal: ignore.
        }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), callback)
        // No negative button: illegal together with DEVICE_CREDENTIAL.
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(activity.getString(R.string.auth_prompt_title))
            .setSubtitle(activity.getString(R.string.auth_prompt_subtitle))
            .setAllowedAuthenticators(authenticators)
            .setConfirmationRequired(false)
            .build()
        try {
            prompt.authenticate(info)
        } catch (e: IllegalStateException) {
            onFailure(PROMPT_ERROR, e.message ?: "")
        } catch (e: IllegalArgumentException) {
            onFailure(PROMPT_ERROR, e.message ?: "")
        }
    }

    private fun authenticators(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
            Build.VERSION.SDK_INT < Build.VERSION_CODES.R
        ) {
            // API 28-29: BIOMETRIC_STRONG | DEVICE_CREDENTIAL is unsupported.
            BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        } else {
            BIOMETRIC_STRONG or DEVICE_CREDENTIAL
        }

    companion object {
        /** Synthetic error code: no biometric enrolled and no screen lock set. */
        const val NO_SECURE_LOCK = -1000

        /** Synthetic error code: prompt could not be shown. */
        const val PROMPT_ERROR = -1001
    }
}

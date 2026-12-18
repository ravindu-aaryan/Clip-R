package com.clipvault

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.clipvault.auth.AuthManager
import com.clipvault.auth.BiometricAuthenticator
import com.clipvault.capture.CaptureCoordinator
import com.clipvault.capture.CaptureTrigger
import com.clipvault.ui.ClipVaultRoot
import com.clipvault.ui.theme.ClipVaultTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject lateinit var authManager: AuthManager
    @Inject lateinit var authenticator: BiometricAuthenticator
    @Inject lateinit var captureCoordinator: CaptureCoordinator

    override fun onCreate(savedInstanceState: Bundle?) {
        // Block screenshots, screen recording and the recents thumbnail.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) {
            setRecentsScreenshotEnabled(false)
        }
        setContent {
            ClipVaultTheme {
                ClipVaultRoot(authManager = authManager, authenticator = authenticator)
            }
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        authManager.touch()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) readClipboardOnFocus()
    }

    /** While focused, this app may read the clipboard on Android 10+. */
    private fun readClipboardOnFocus() {
        val clip: ClipData? = try {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
        } catch (e: Exception) {
            null
        }
        if (clip == null) return
        lifecycleScope.launch {
            captureCoordinator.ingest(clip, null, CaptureTrigger.APP_FOCUS)
        }
    }
}

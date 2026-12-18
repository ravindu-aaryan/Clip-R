package com.clipvault.auth

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Locks the vault whenever the screen turns off. Started once from ClipVaultApp. */
@Singleton
class ScreenOffLocker @Inject constructor(
    @ApplicationContext private val context: Context,
    private val authManager: AuthManager,
) {
    private var started = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) authManager.lock()
        }
    }

    @Synchronized
    fun start() {
        if (started) return
        started = true
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }
}

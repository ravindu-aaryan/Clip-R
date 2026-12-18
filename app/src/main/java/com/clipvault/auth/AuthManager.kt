package com.clipvault.auth

import com.clipvault.data.settings.SettingsRepository
import com.clipvault.di.ApplicationScope
import com.clipvault.domain.Clock
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Locked -> Authenticating -> Unlocked state machine with an inactivity timer.
 * Pure: holds no Context. All transitions are serialized by [guard].
 */
@Singleton
class AuthManager @Inject constructor(
    private val clock: Clock,
    @ApplicationScope private val scope: CoroutineScope,
    private val settings: SettingsRepository,
) {
    private val _state = MutableStateFlow<AuthState>(AuthState.Locked)
    val state: StateFlow<AuthState> = _state.asStateFlow()

    private val guard = Any()
    private var timerJob: Job? = null

    @Volatile
    private var timeoutSec: Int = DEFAULT_TIMEOUT_SEC

    init {
        scope.launch {
            settings.settings.collect { timeoutSec = it.lockTimeoutSec }
        }
    }

    fun isUnlocked(): Boolean = _state.value is AuthState.Unlocked

    /** Locked -> Authenticating. Returns false (no-op) in any other state. */
    fun beginAuthentication(): Boolean = synchronized(guard) {
        if (_state.value != AuthState.Locked) return false
        _state.value = AuthState.Authenticating
        restartTimer(AUTHENTICATING_GUARD_MS) { expireAuthenticating() }
        true
    }

    /** Authenticating -> Unlocked. Ignored in any other state (fail closed). */
    fun onAuthSucceeded() {
        synchronized(guard) {
            if (_state.value != AuthState.Authenticating) return
            unlockNow()
        }
    }

    /** Authenticating -> Locked (cancel, error, lockout, activity destroyed). */
    fun onAuthFailed() {
        synchronized(guard) {
            if (_state.value != AuthState.Authenticating) return
            cancelTimer()
            _state.value = AuthState.Locked
        }
    }

    /** User activity: extends the unlock window if currently Unlocked. */
    fun touch() {
        synchronized(guard) {
            if (_state.value !is AuthState.Unlocked) return
            unlockNow()
        }
    }

    /** Any -> Locked. */
    fun lock() {
        synchronized(guard) {
            cancelTimer()
            _state.value = AuthState.Locked
        }
    }

    // Must be called holding [guard].
    private fun unlockNow() {
        val timeoutMs = timeoutSec.coerceAtLeast(1) * 1000L
        val expiresAt = clock.elapsedRealtime() + timeoutMs
        _state.value = AuthState.Unlocked(expiresAt)
        restartTimer(timeoutMs) { expireUnlocked() }
    }

    // Must be called holding [guard].
    private fun restartTimer(delayMs: Long, onExpire: () -> Unit) {
        timerJob?.cancel()
        timerJob = scope.launch {
            delay(delayMs)
            onExpire()
        }
    }

    // Must be called holding [guard].
    private fun cancelTimer() {
        timerJob?.cancel()
        timerJob = null
    }

    private fun expireUnlocked() {
        synchronized(guard) {
            val s = _state.value
            // Ignore a stale timer that raced with touch().
            if (s is AuthState.Unlocked && clock.elapsedRealtime() >= s.expiresAtElapsed) {
                timerJob = null
                _state.value = AuthState.Locked
            }
        }
    }

    private fun expireAuthenticating() {
        synchronized(guard) {
            if (_state.value == AuthState.Authenticating) {
                timerJob = null
                _state.value = AuthState.Locked
            }
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_SEC = 30
        const val AUTHENTICATING_GUARD_MS = 120_000L
    }
}

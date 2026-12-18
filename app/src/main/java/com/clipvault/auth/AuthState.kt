package com.clipvault.auth

/** Authentication state of the vault. Never persisted: a new process always starts [Locked]. */
sealed interface AuthState {
    data object Locked : AuthState

    data object Authenticating : AuthState

    /** [expiresAtElapsed] is in [com.clipvault.domain.Clock.elapsedRealtime] milliseconds. */
    data class Unlocked(val expiresAtElapsed: Long) : AuthState
}

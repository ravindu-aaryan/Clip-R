package com.clipvault.auth

import com.clipvault.data.settings.AppSettings
import com.clipvault.testutil.FakeClock
import com.clipvault.testutil.FakeSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthManagerTest {
    private val scheduler = TestCoroutineScheduler()
    private val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(scheduler))
    private val clock = FakeClock(elapsed = 0L)
    private val settings = FakeSettingsRepository(AppSettings(lockTimeoutSec = 30))
    private lateinit var auth: AuthManager

    @Before fun setUp() {
        auth = AuthManager(clock, scope, settings)
        scheduler.runCurrent() // let init{} collect the settings
    }

    @After fun tearDown() { scope.cancel() }

    /** Advance both the fake clock and the virtual-time scheduler, running tasks due at the end. */
    private fun advance(ms: Long) {
        clock.elapsed += ms
        scheduler.advanceTimeBy(ms)
        scheduler.runCurrent()
    }

    private fun unlock() {
        assertTrue(auth.beginAuthentication())
        auth.onAuthSucceeded()
    }

    @Test fun startsLocked() {
        assertEquals(AuthState.Locked, auth.state.value)
        assertFalse(auth.isUnlocked())
    }

    @Test fun beginMovesToAuthenticating_andDoubleBeginIsFalse() {
        assertTrue(auth.beginAuthentication())
        assertEquals(AuthState.Authenticating, auth.state.value)
        assertFalse(auth.beginAuthentication())
        assertEquals(AuthState.Authenticating, auth.state.value)
    }

    @Test fun successUnlocksWithExpiry() {
        unlock()
        assertEquals(AuthState.Unlocked(30_000L), auth.state.value)
        assertTrue(auth.isUnlocked())
    }

    @Test fun beginWhileUnlockedIsFalse() {
        unlock()
        assertFalse(auth.beginAuthentication())
        assertTrue(auth.isUnlocked())
    }

    @Test fun failureReturnsToLocked() {
        auth.beginAuthentication()
        auth.onAuthFailed()
        assertEquals(AuthState.Locked, auth.state.value)
        // can try again
        assertTrue(auth.beginAuthentication())
    }

    @Test fun failureWhileLockedOrUnlockedIsIgnored() {
        auth.onAuthFailed()
        assertEquals(AuthState.Locked, auth.state.value)
        unlock()
        auth.onAuthFailed()
        assertTrue(auth.isUnlocked())
    }

    @Test fun successWithoutBeginIsIgnored() {
        auth.onAuthSucceeded()
        assertEquals(AuthState.Locked, auth.state.value)
    }

    @Test fun lateSuccessAfterFailureIsIgnored() {
        auth.beginAuthentication()
        auth.onAuthFailed()
        auth.onAuthSucceeded()
        assertEquals(AuthState.Locked, auth.state.value)
    }

    @Test fun lateSuccessAfterLockIsIgnored() {
        auth.beginAuthentication()
        auth.lock()
        auth.onAuthSucceeded()
        assertEquals(AuthState.Locked, auth.state.value)
    }

    @Test fun lateSuccessAfterAuthenticatingGuardIsIgnored() {
        auth.beginAuthentication()
        advance(AuthManager.AUTHENTICATING_GUARD_MS)
        assertEquals(AuthState.Locked, auth.state.value)
        auth.onAuthSucceeded()
        assertEquals(AuthState.Locked, auth.state.value)
    }

    @Test fun authenticatingGuardLocksAfter120s() {
        auth.beginAuthentication()
        advance(119_999)
        assertEquals(AuthState.Authenticating, auth.state.value)
        advance(1)
        assertEquals(AuthState.Locked, auth.state.value)
    }

    @Test fun failureCancelsOldAuthenticatingGuard() {
        auth.beginAuthentication()
        advance(60_000)
        auth.onAuthFailed()
        auth.beginAuthentication() // new guard runs until t=180_000
        advance(100_000) // t=160_000: the old guard would have fired at 120_000
        assertEquals(AuthState.Authenticating, auth.state.value)
        advance(20_000)
        assertEquals(AuthState.Locked, auth.state.value)
    }

    @Test fun timeoutLocks() {
        unlock()
        advance(29_999)
        assertTrue(auth.isUnlocked())
        advance(1)
        assertEquals(AuthState.Locked, auth.state.value)
    }

    @Test fun touchExtendsExpiry() {
        unlock()
        advance(20_000)
        auth.touch()
        assertEquals(AuthState.Unlocked(50_000L), auth.state.value)
        advance(10_000) // t=30_000, the original deadline
        assertTrue(auth.isUnlocked())
        advance(19_999)
        assertTrue(auth.isUnlocked())
        advance(1)
        assertEquals(AuthState.Locked, auth.state.value)
    }

    @Test fun touchWhileLockedOrAuthenticatingDoesNothing() {
        auth.touch()
        assertEquals(AuthState.Locked, auth.state.value)
        auth.beginAuthentication()
        auth.touch()
        assertEquals(AuthState.Authenticating, auth.state.value)
    }

    @Test fun lockFromUnlockedLocksAndStaleTimerDoesNotRelockNewSession() {
        unlock()
        advance(10_000)
        auth.lock() // e.g. screen off
        assertEquals(AuthState.Locked, auth.state.value)
        unlock() // new session at t=10_000, expires 40_000
        advance(20_000) // t=30_000: where the cancelled timer would have fired
        assertEquals(AuthState.Unlocked(40_000L), auth.state.value)
        advance(10_000)
        assertEquals(AuthState.Locked, auth.state.value)
    }

    @Test fun lockWhileAuthenticatingLocks() {
        auth.beginAuthentication()
        auth.lock()
        assertEquals(AuthState.Locked, auth.state.value)
    }

    @Test fun lockWhileLockedIsNoop() {
        auth.lock()
        assertEquals(AuthState.Locked, auth.state.value)
    }

    @Test fun timeoutFollowsSettings() {
        settings.state.value = AppSettings(lockTimeoutSec = 15)
        scheduler.runCurrent()
        unlock()
        assertEquals(AuthState.Unlocked(15_000L), auth.state.value)
        advance(15_000)
        assertEquals(AuthState.Locked, auth.state.value)
    }

    @Test fun zeroTimeoutIsClampedToOneSecond() {
        settings.state.value = AppSettings(lockTimeoutSec = 0)
        scheduler.runCurrent()
        unlock()
        assertEquals(AuthState.Unlocked(1_000L), auth.state.value)
    }
}

package com.clipvault.ui

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.clipvault.R
import com.clipvault.auth.AuthManager
import com.clipvault.auth.AuthState
import com.clipvault.auth.BiometricAuthenticator
import com.clipvault.testutil.FakeClipRepository
import com.clipvault.testutil.FakeClock
import com.clipvault.testutil.FakeSettingsRepository
import com.clipvault.testutil.clip
import com.clipvault.ui.lock.LockScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LockScreenTest {
    @get:Rule val rule = createComposeRule()

    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val secret = "SECRET-CLIP-TEXT-8472"
    // A repository that holds clip text exists in the process while the vault is locked;
    // the Locked UI must never surface it.
    private val repo = FakeClipRepository(listOf(clip(1, secret), clip(2, "another private clip")))
    private val auth = AuthManager(FakeClock(), scope, FakeSettingsRepository())

    @After fun tearDown() { scope.cancel() }

    private fun assertNoClipTextShown() {
        for (c in repo.snapshot) {
            rule.onAllNodesWithText(c.content, substring = true).fetchSemanticsNodes().let {
                assertTrue("clip text leaked on lock screen: ${c.content}", it.isEmpty())
            }
        }
    }

    @Test fun rootShowsLockScreenAndNoClipTextWhileLocked() {
        rule.setContent { MaterialTheme { ClipVaultRoot(auth, BiometricAuthenticator(ctx)) } }
        rule.waitForIdle()

        assertEquals(AuthState.Locked, auth.state.value)
        rule.onNodeWithText(ctx.getString(R.string.lock_title)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.lock_unlock)).assertIsDisplayed()
        assertNoClipTextShown()
    }

    @Test fun rootShowsNoClipTextWhileAuthenticating() {
        rule.setContent { MaterialTheme { ClipVaultRoot(auth, BiometricAuthenticator(ctx)) } }
        rule.waitForIdle()
        assertTrue(auth.beginAuthentication())
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.lock_authenticating)).assertIsDisplayed()
        assertNoClipTextShown()
    }

    @Test fun rootReturnsToLockScreenAfterLock() {
        rule.setContent { MaterialTheme { ClipVaultRoot(auth, BiometricAuthenticator(ctx)) } }
        auth.beginAuthentication()
        auth.onAuthFailed()
        auth.lock()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.lock_title)).assertIsDisplayed()
        assertNoClipTextShown()
    }

    @Test fun lockScreenButtonInvokesCallbackAndShowsError() {
        var clicks = 0
        rule.setContent {
            MaterialTheme { LockScreen(authenticating = false, errorMessage = "Too many attempts", onUnlock = { clicks++ }) }
        }
        rule.onNodeWithText("Too many attempts").assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.lock_unlock)).performClick()
        assertEquals(1, clicks)
        assertNoClipTextShown()
    }
}

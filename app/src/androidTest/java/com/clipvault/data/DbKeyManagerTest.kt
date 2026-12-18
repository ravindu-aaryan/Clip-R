package com.clipvault.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.clipvault.data.security.DbKeyManager
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Uses the app's real Keystore alias and key file (the test APK shares the app's data dir), so it
 * only creates/reads the key and never deletes it. Run on a test device/emulator.
 */
@RunWith(AndroidJUnit4::class)
class DbKeyManagerTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()

    @Test fun passphraseIs32Bytes() {
        assertEquals(32, DbKeyManager(ctx).getOrCreatePassphrase().size)
    }

    @Test fun samePassphraseTwiceFromSameInstance() {
        val m = DbKeyManager(ctx)
        assertArrayEquals(m.getOrCreatePassphrase(), m.getOrCreatePassphrase())
    }

    @Test fun roundTripAcrossInstances() {
        val first = DbKeyManager(ctx).getOrCreatePassphrase()
        val second = DbKeyManager(ctx)
        assertArrayEquals(first, second.getOrCreatePassphrase())
        assertFalse(second.keyResetHappened)
    }
}

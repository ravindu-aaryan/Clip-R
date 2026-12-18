package com.clipvault.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.clipvault.data.settings.AppSettings
import com.clipvault.data.settings.SettingsRepositoryImpl
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsRepositoryImplTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var scope: CoroutineScope
    private lateinit var repo: SettingsRepositoryImpl

    @Before fun setUp() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope) { File(tmp.root, "settings.preferences_pb") }
        repo = SettingsRepositoryImpl(store)
    }

    @After fun tearDown() { scope.cancel() }

    @Test fun defaults() = runBlocking {
        assertEquals(AppSettings(), repo.current())
    }

    @Test fun maxItemsClampedToBounds() = runBlocking {
        repo.update { it.copy(maxItems = 5) }
        assertEquals(10, repo.current().maxItems)
        repo.update { it.copy(maxItems = 0) }
        assertEquals(10, repo.current().maxItems)
        repo.update { it.copy(maxItems = -100) }
        assertEquals(10, repo.current().maxItems)
        repo.update { it.copy(maxItems = 9999) }
        assertEquals(500, repo.current().maxItems)
        repo.update { it.copy(maxItems = 10) }
        assertEquals(10, repo.current().maxItems)
        repo.update { it.copy(maxItems = 500) }
        assertEquals(500, repo.current().maxItems)
        repo.update { it.copy(maxItems = 250) }
        assertEquals(250, repo.current().maxItems)
    }

    @Test fun negativeExpiryBecomesOff() = runBlocking {
        repo.update { it.copy(expiryHours = -5) }
        assertEquals(0, repo.current().expiryHours)
        repo.update { it.copy(expiryHours = 24) }
        assertEquals(24, repo.current().expiryHours)
    }

    @Test fun roundTripsAllFields() = runBlocking {
        val s = AppSettings(
            captureEnabled = false, maxItems = 77, expiryHours = 6, lockTimeoutSec = 120,
            maskPreviews = false, aggressiveDetection = true, bubbleEnabled = false,
            bubbleX = 12, bubbleY = 345, blocklist = setOf("a.b", "c.d"), setupDismissed = true,
        )
        repo.update { s }
        assertEquals(s, repo.current())
    }

    @Test fun updateKeepsUntouchedFields() = runBlocking {
        repo.update { it.copy(blocklist = setOf("x.y")) }
        repo.update { it.copy(maxItems = 20) }
        val cur = repo.current()
        assertEquals(setOf("x.y"), cur.blocklist)
        assertEquals(20, cur.maxItems)
    }
}

package com.clipvault.ui

import android.content.ContextWrapper
import com.clipvault.data.settings.AppSettings
import com.clipvault.testutil.FakeClipRepository
import com.clipvault.testutil.FakeSettingsRepository
import com.clipvault.testutil.clip
import com.clipvault.ui.settings.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {
    private val settings = FakeSettingsRepository()
    private val repo = FakeClipRepository(
        listOf(clip(1, "keep me", pinned = true), clip(2, "drop me")),
    )
    private lateinit var vm: SettingsViewModel

    @Before fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        // The ViewModel only stores the context (used by setBubbleEnabled, not exercised here).
        vm = SettingsViewModel(object : ContextWrapper(null) {}, settings, repo)
    }

    @After fun tearDown() { Dispatchers.resetMain() }

    private fun maxItems() = runBlocking { settings.current().maxItems }

    @Test fun maxItemsBoundsAre10To500() {
        vm.setMaxItems(5); assertEquals(10, maxItems())
        vm.setMaxItems(-1); assertEquals(10, maxItems())
        vm.setMaxItems(10); assertEquals(10, maxItems())
        vm.setMaxItems(11); assertEquals(11, maxItems())
        vm.setMaxItems(500); assertEquals(500, maxItems())
        vm.setMaxItems(501); assertEquals(500, maxItems())
        vm.setMaxItems(100000); assertEquals(500, maxItems())
    }

    @Test fun simpleSettersWrite() = runBlocking {
        vm.setCaptureEnabled(false)
        vm.setExpiryHours(12)
        vm.setLockTimeoutSec(60)
        vm.setMaskPreviews(false)
        vm.setAggressiveDetection(true)
        val s = settings.current()
        assertEquals(false, s.captureEnabled)
        assertEquals(12, s.expiryHours)
        assertEquals(60, s.lockTimeoutSec)
        assertEquals(false, s.maskPreviews)
        assertEquals(true, s.aggressiveDetection)
        assertEquals(AppSettings().maxItems, s.maxItems)
    }

    @Test fun clearUnpinnedKeepsPinned() {
        vm.clearUnpinned()
        assertEquals(listOf(1L), repo.snapshot.map { it.id })
    }

    @Test fun clearAllRemovesEverything() {
        vm.clearAll()
        assertEquals(emptyList<Any>(), repo.snapshot)
    }

    @Test fun lockTimeoutOptionsMatchSpec() {
        assertEquals(listOf(15, 30, 60, 120, 300), AppSettings.LOCK_TIMEOUTS_SEC)
    }
}

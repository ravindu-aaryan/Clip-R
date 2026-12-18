package com.clipvault.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.clipvault.auth.AuthManager
import com.clipvault.data.clipboard.ClipboardWriter
import com.clipvault.domain.ClipType
import com.clipvault.testutil.FakeClipRepository
import com.clipvault.testutil.FakeClock
import com.clipvault.testutil.FakeSettingsRepository
import com.clipvault.testutil.clip
import com.clipvault.ui.history.HistoryViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Instrumented (needs a real Context for AppLabels). Uses fakes for repositories. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class HistoryViewModelTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val dispatcher = UnconfinedTestDispatcher()
    private val authScope = CoroutineScope(SupervisorJob() + dispatcher)
    private val settings = FakeSettingsRepository()
    private val repo = FakeClipRepository(
        listOf(
            clip(1, "https://example.com", at = 1),
            clip(2, "hello google", at = 2),
            clip(3, "123456", at = 3),
            clip(4, "Google Maps note", at = 4, pkg = "com.nonexistent.pkg"),
        ),
    )
    private lateinit var auth: AuthManager
    private lateinit var vm: HistoryViewModel

    @Before fun setUp() {
        Dispatchers.setMain(dispatcher)
        auth = AuthManager(FakeClock(), authScope, settings)
        vm = HistoryViewModel(ctx, repo, settings, ClipboardWriter(ctx), auth)
    }

    @After fun tearDown() {
        authScope.cancel()
        Dispatchers.resetMain()
    }

    private fun kotlinx.coroutines.test.TestScope.collect() {
        backgroundScope.launch(dispatcher) { vm.uiState.collect {} }
    }

    @Test fun loadsAllNewestFirstAfterDebounce() = runTest(dispatcher) {
        collect()
        advanceTimeBy(200); runCurrent()
        val s = vm.uiState.value
        assertTrue(s.loaded)
        assertEquals(listOf(4L, 3L, 2L, 1L), s.items.map { it.clip.id })
    }

    @Test fun searchFiltersAfterDebounce() = runTest(dispatcher) {
        collect()
        advanceTimeBy(200); runCurrent()
        vm.onQueryChange("google")
        advanceTimeBy(100); runCurrent()
        assertEquals(4, vm.uiState.value.items.size) // still debouncing
        assertEquals("google", vm.uiState.value.query)
        advanceTimeBy(100); runCurrent()
        assertEquals(listOf(4L, 2L), vm.uiState.value.items.map { it.clip.id })
    }

    @Test fun typeFilterAppliesOnTopOfSearchAndClears() = runTest(dispatcher) {
        collect()
        advanceTimeBy(200); runCurrent()
        vm.onFilterChange(ClipType.URL)
        runCurrent()
        assertEquals(listOf(1L), vm.uiState.value.items.map { it.clip.id })
        vm.onFilterChange(ClipType.OTP)
        runCurrent()
        assertEquals(listOf(3L), vm.uiState.value.items.map { it.clip.id })
        vm.onQueryChange("google")
        advanceTimeBy(200); runCurrent()
        assertEquals(emptyList<Long>(), vm.uiState.value.items.map { it.clip.id }) // no OTP matches "google"
        vm.onFilterChange(null)
        runCurrent()
        assertEquals(2, vm.uiState.value.items.size)
    }

    @Test fun sourceLabelFallsBackToPackageName() = runTest(dispatcher) {
        collect()
        advanceTimeBy(200); runCurrent()
        val item = vm.uiState.value.items.first { it.clip.id == 4L }
        assertEquals("com.nonexistent.pkg", item.sourceLabel)
        assertEquals(null, vm.uiState.value.items.first { it.clip.id == 1L }.sourceLabel)
    }

    @Test fun revealsClearedWhenVaultLocks() = runTest(dispatcher) {
        collect()
        advanceTimeBy(200); runCurrent()
        auth.beginAuthentication()
        auth.onAuthSucceeded()
        vm.toggleReveal(2)
        runCurrent()
        assertEquals(setOf(2L), vm.uiState.value.revealedIds)
        vm.toggleReveal(2)
        runCurrent()
        assertEquals(emptySet<Long>(), vm.uiState.value.revealedIds)
        vm.toggleReveal(3)
        auth.lock()
        runCurrent()
        assertEquals(emptySet<Long>(), vm.uiState.value.revealedIds)
    }

    @Test fun pinAndDelete() = runTest(dispatcher) {
        collect()
        advanceTimeBy(200); runCurrent()
        vm.togglePin(repo.snapshot.first { it.id == 1L })
        runCurrent()
        assertEquals(1L, vm.uiState.value.items.first().clip.id) // pinned goes first
        vm.delete(repo.snapshot.first { it.id == 1L })
        runCurrent()
        assertEquals(listOf(4L, 3L, 2L), vm.uiState.value.items.map { it.clip.id })
    }
}

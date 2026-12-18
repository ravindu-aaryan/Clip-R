package com.clipvault.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.clipvault.data.db.ClipVaultDatabase
import com.clipvault.data.repo.ClipRepositoryImpl
import com.clipvault.data.settings.AppSettings
import com.clipvault.domain.ClipType
import com.clipvault.domain.MAX_CONTENT_CHARS
import com.clipvault.domain.SaveResult
import com.clipvault.testutil.FakeClock
import com.clipvault.testutil.FakeSettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClipRepositoryImplTest {
    private lateinit var db: ClipVaultDatabase
    private lateinit var repo: ClipRepositoryImpl
    private val clock = FakeClock(wall = 1_000_000L)
    private val settings = FakeSettingsRepository(AppSettings(maxItems = 3))

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, ClipVaultDatabase::class.java).build()
        repo = ClipRepositoryImpl(db.clipDao(), settings, clock, Dispatchers.IO)
    }

    @After fun tearDown() { db.close() }

    private suspend fun contents(q: String = "") = repo.observeClips(q).first().map { it.content }

    @Test fun blankAndTooLarge() = runBlocking {
        assertEquals(SaveResult.SkippedBlank, repo.save("  \n", null))
        assertEquals(SaveResult.SkippedTooLarge, repo.save("a".repeat(MAX_CONTENT_CHARS + 1), null))
        assertEquals(emptyList<String>(), contents())
    }

    @Test fun insertThenMovedOnDuplicate() = runBlocking {
        val r1 = repo.save("hello", "com.a") as SaveResult.Inserted
        clock.wall += 10
        repo.save("other", null)
        clock.wall += 10
        val r2 = repo.save("hello", null)
        assertEquals(SaveResult.Moved(r1.id), r2)
        assertEquals(listOf("hello", "other"), contents())
    }

    @Test fun duplicateKeepsPinned() = runBlocking {
        val id = (repo.save("pinme", null) as SaveResult.Inserted).id
        repo.setPinned(id, true)
        clock.wall += 10
        repo.save("newer", null)
        clock.wall += 10
        repo.save("pinme", null)
        assertTrue(repo.get(id)!!.pinned)
    }

    @Test fun exactContentHashedSoTrailingSpaceIsDistinct() = runBlocking {
        repo.save("abc", null)
        clock.wall += 1
        val r = repo.save("abc ", null)
        assertTrue(r is SaveResult.Inserted)
    }

    @Test fun detectsType() = runBlocking {
        val id = (repo.save("123456", null) as SaveResult.Inserted).id
        assertEquals(ClipType.OTP, repo.get(id)!!.type)
    }

    @Test fun capFromSettingsEvictsOldestUnpinnedKeepsPinned() = runBlocking {
        val pinnedId = (repo.save("p", null) as SaveResult.Inserted).id
        repo.setPinned(pinnedId, true)
        for (i in 1..5) { clock.wall += 10; repo.save("c$i", null) }
        assertEquals(listOf("p", "c5", "c4", "c3"), contents())
    }

    @Test fun expiryUsesHoursFromSettingsOnSaveAndPrune() = runBlocking {
        repo.save("old", null)
        val pinId = (repo.save("oldPinned", null) as SaveResult.Inserted).id
        repo.setPinned(pinId, true)
        settings.state.value = settings.state.value.copy(expiryHours = 1)
        clock.wall += 2 * 3_600_000L
        repo.save("fresh", null)
        assertEquals(listOf("oldPinned", "fresh"), contents())

        clock.wall += 30 * 60_000L
        repo.prune() // 30 min old: still inside the 1 h window
        assertEquals(listOf("oldPinned", "fresh"), contents())
        clock.wall += 31 * 60_000L
        repo.prune()
        assertEquals(listOf("oldPinned"), contents())
    }

    @Test fun expiryOffKeepsEverything() = runBlocking {
        repo.save("old", null)
        clock.wall += 1_000L * 3_600_000L
        repo.prune()
        assertEquals(listOf("old"), contents())
    }

    @Test fun searchEscapesLikeWildcards() = runBlocking {
        settings.state.value = AppSettings(maxItems = 50)
        for (s in listOf("100% sure", "1000 sure", "a_b", "axb", "back\\slash", "backXslash")) {
            clock.wall += 1
            repo.save(s, null)
        }
        assertEquals(listOf("100% sure"), contents("100%"))
        assertEquals(listOf("a_b"), contents("a_b"))
        assertEquals(listOf("back\\slash"), contents("\\"))
        assertEquals(listOf("1000 sure", "100% sure").sorted(), contents("SURE").sorted()) // case-insensitive
        assertEquals(6, contents("   ").size) // blank query = all
    }

    @Test fun clearUnpinnedAndClearAll() = runBlocking {
        val id = (repo.save("keep", null) as SaveResult.Inserted).id
        repo.setPinned(id, true)
        clock.wall += 1
        repo.save("drop", null)
        repo.clearUnpinned()
        assertEquals(listOf("keep"), contents())
        repo.clearAll()
        assertEquals(emptyList<String>(), contents())
    }

    @Test fun deleteRemovesRow() = runBlocking {
        val id = (repo.save("x", null) as SaveResult.Inserted).id
        repo.delete(id)
        assertEquals(null, repo.get(id))
    }
}

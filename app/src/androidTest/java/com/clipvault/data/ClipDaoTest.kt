package com.clipvault.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.clipvault.data.db.ClipDao
import com.clipvault.data.db.ClipEntity
import com.clipvault.data.db.ClipVaultDatabase
import com.clipvault.domain.ClipType
import com.clipvault.domain.ContentHasher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ClipDaoTest {
    private lateinit var db: ClipVaultDatabase
    private lateinit var dao: ClipDao

    @Before fun setUp() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(ctx, ClipVaultDatabase::class.java).build()
        dao = db.clipDao()
    }

    @After fun tearDown() { db.close() }

    private fun entity(content: String, at: Long, pinned: Boolean = false, pkg: String? = null) = ClipEntity(
        content = content,
        contentHash = ContentHasher.sha256Hex(content),
        type = ClipType.TEXT,
        sourcePackage = pkg,
        createdAt = at,
        lastCopiedAt = at,
        pinned = pinned,
    )

    private suspend fun contents() = dao.observeAll().first().map { it.content }

    @Test fun insertThenNewestFirst() = runBlocking {
        dao.saveAndPrune(entity("a", 1), cap = 50, expiryCutoff = null)
        dao.saveAndPrune(entity("b", 2), cap = 50, expiryCutoff = null)
        assertEquals(listOf("b", "a"), contents())
    }

    @Test fun dedupMovesExistingToTop_singleRow() = runBlocking {
        val (idA, existingA) = dao.saveAndPrune(entity("a", 1), 50, null)
        dao.saveAndPrune(entity("b", 2), 50, null)
        assertEquals(false, existingA)

        val (idA2, existing) = dao.saveAndPrune(entity("a", 3), 50, null)

        assertEquals(idA, idA2)
        assertTrue(existing)
        assertEquals(listOf("a", "b"), contents())
        assertEquals(2, dao.observeAll().first().size)
        val a = dao.getById(idA)!!
        assertEquals(3L, a.lastCopiedAt)
        assertEquals(1L, a.createdAt) // createdAt preserved
    }

    @Test fun dedupKeepsPinnedState() = runBlocking {
        val (idA, _) = dao.saveAndPrune(entity("a", 1), 50, null)
        dao.setPinned(idA, true)
        dao.saveAndPrune(entity("b", 2), 50, null)

        dao.saveAndPrune(entity("a", 9), 50, null)

        val a = dao.getById(idA)!!
        assertTrue(a.pinned)
        assertEquals(9L, a.lastCopiedAt)
        assertEquals(listOf("a", "b"), contents()) // pinned first
    }

    @Test fun dedupSourcePackageCoalesce() = runBlocking {
        val (id, _) = dao.saveAndPrune(entity("a", 1, pkg = "com.first"), 50, null)
        dao.saveAndPrune(entity("a", 2, pkg = null), 50, null)
        assertEquals("com.first", dao.getById(id)!!.sourcePackage)
        dao.saveAndPrune(entity("a", 3, pkg = "com.second"), 50, null)
        assertEquals("com.second", dao.getById(id)!!.sourcePackage)
    }

    @Test fun capTrimsOldestUnpinned() = runBlocking {
        for (i in 1..5) dao.saveAndPrune(entity("c$i", i.toLong()), cap = 3, expiryCutoff = null)
        assertEquals(listOf("c5", "c4", "c3"), contents())
    }

    @Test fun capNeverRemovesPinnedAndPinnedDoNotCount() = runBlocking {
        val (id1, _) = dao.saveAndPrune(entity("c1", 1), cap = 2, expiryCutoff = null)
        dao.setPinned(id1, true) // oldest, pinned
        for (i in 2..6) dao.saveAndPrune(entity("c$i", i.toLong()), cap = 2, expiryCutoff = null)
        // pinned c1 + the 2 newest unpinned
        assertEquals(listOf("c1", "c6", "c5"), contents())
    }

    @Test fun capOneKeepsJustSavedRow() = runBlocking {
        dao.saveAndPrune(entity("old", 1), 1, null)
        val (id, _) = dao.saveAndPrune(entity("new", 2), 1, null)
        assertEquals(listOf("new"), contents())
        assertNotNull(dao.getById(id))
    }

    @Test fun capTieBreakKeepsHigherId() = runBlocking {
        dao.saveAndPrune(entity("first", 5), 1, null)
        dao.saveAndPrune(entity("second", 5), 1, null) // same lastCopiedAt, higher id
        assertEquals(listOf("second"), contents())
    }

    @Test fun reSavingOldEntryRefreshesItSoCapEvictsAnotherOne() = runBlocking {
        for (i in 1..3) dao.saveAndPrune(entity("c$i", i.toLong()), 3, null)
        dao.saveAndPrune(entity("c1", 10), 3, null) // moves c1 to top
        dao.saveAndPrune(entity("c4", 11), 3, null) // evicts c2 (now oldest)
        assertEquals(listOf("c4", "c1", "c3"), contents())
    }

    @Test fun expiryDeletesOldUnpinnedKeepsPinnedAndNew() = runBlocking {
        val (idOld, _) = dao.saveAndPrune(entity("oldPinned", 10), 50, null)
        dao.setPinned(idOld, true)
        dao.saveAndPrune(entity("oldUnpinned", 20), 50, null)
        dao.saveAndPrune(entity("boundary", 100), 50, null)
        // cutoff 100: strictly older than 100 is deleted; "boundary" stays
        dao.saveAndPrune(entity("fresh", 200), 50, expiryCutoff = 100)
        assertEquals(listOf("oldPinned", "fresh", "boundary"), contents())
    }

    @Test fun justSavedExistingRowSurvivesExpiry() = runBlocking {
        dao.saveAndPrune(entity("a", 1), 50, null)
        // Re-copy "a" at t=1000 with a cutoff of 500: touch makes it fresh before expiry runs
        dao.saveAndPrune(entity("a", 1000), 50, expiryCutoff = 500)
        assertEquals(listOf("a"), contents())
    }

    @Test fun pruneAppliesExpiryAndCapWithoutInsert() = runBlocking {
        for (i in 1..5) dao.saveAndPrune(entity("c$i", (i * 10).toLong()), 50, null)
        dao.prune(cap = 3, expiryCutoff = 30)   // removes c1,c2 by expiry (10,20); cap keeps c5,c4,c3
        assertEquals(listOf("c5", "c4", "c3"), contents())
        dao.prune(cap = 1, expiryCutoff = null)
        assertEquals(listOf("c5"), contents())
    }

    @Test fun clearUnpinnedKeepsPinned() = runBlocking {
        val (id, _) = dao.saveAndPrune(entity("keep", 1), 50, null)
        dao.setPinned(id, true)
        dao.saveAndPrune(entity("drop", 2), 50, null)
        assertEquals(1, dao.clearUnpinned())
        assertEquals(listOf("keep"), contents())
        dao.clearAll()
        assertEquals(emptyList<String>(), contents())
    }

    @Test fun searchLikeWithEscapedPattern() = runBlocking {
        dao.saveAndPrune(entity("100% sure", 1), 50, null)
        dao.saveAndPrune(entity("1000 sure", 2), 50, null)
        // pre-escaped by the repository: % -> \%
        val r = dao.search("100\\%").first().map { it.content }
        assertEquals(listOf("100% sure"), r)
    }
}

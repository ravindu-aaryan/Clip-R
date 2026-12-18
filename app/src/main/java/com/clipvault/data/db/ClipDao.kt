package com.clipvault.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
abstract class ClipDao {
    @Query("SELECT * FROM clips ORDER BY pinned DESC, lastCopiedAt DESC, id DESC")
    abstract fun observeAll(): Flow<List<ClipEntity>>

    @Query("SELECT * FROM clips WHERE content LIKE '%' || :escaped || '%' ESCAPE '\\' ORDER BY pinned DESC, lastCopiedAt DESC, id DESC")
    abstract fun search(escaped: String): Flow<List<ClipEntity>>

    @Query("SELECT * FROM clips WHERE id = :id")
    abstract suspend fun getById(id: Long): ClipEntity?

    @Query("SELECT * FROM clips WHERE contentHash = :hash LIMIT 1")
    abstract suspend fun findByHash(hash: String): ClipEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    abstract suspend fun insert(e: ClipEntity): Long

    @Query("UPDATE clips SET lastCopiedAt = :ts, sourcePackage = COALESCE(:pkg, sourcePackage) WHERE id = :id")
    abstract suspend fun touch(id: Long, ts: Long, pkg: String?)

    @Query("UPDATE clips SET pinned = :pinned WHERE id = :id")
    abstract suspend fun setPinned(id: Long, pinned: Boolean)

    @Query("DELETE FROM clips WHERE id = :id")
    abstract suspend fun delete(id: Long)

    @Query("DELETE FROM clips WHERE pinned = 0")
    abstract suspend fun clearUnpinned(): Int

    @Query("DELETE FROM clips")
    abstract suspend fun clearAll()

    @Query("DELETE FROM clips WHERE pinned = 0 AND lastCopiedAt < :cutoff")
    abstract suspend fun deleteUnpinnedOlderThan(cutoff: Long): Int

    @Query("DELETE FROM clips WHERE pinned = 0 AND id NOT IN (SELECT id FROM clips WHERE pinned = 0 ORDER BY lastCopiedAt DESC, id DESC LIMIT :cap)")
    abstract suspend fun trimUnpinnedTo(cap: Int): Int

    /**
     * Inserts [candidate] or, if its hash already exists, moves the existing row to the top
     * (pinned state kept). Then applies expiry and the unpinned cap. Returns (id, wasExisting).
     * [candidate].lastCopiedAt is used as "now".
     */
    @Transaction
    open suspend fun saveAndPrune(candidate: ClipEntity, cap: Int, expiryCutoff: Long?): Pair<Long, Boolean> {
        val existing = findByHash(candidate.contentHash)
        val id: Long
        val wasExisting: Boolean
        if (existing != null) {
            touch(existing.id, candidate.lastCopiedAt, candidate.sourcePackage)
            id = existing.id
            wasExisting = true
        } else {
            id = insert(candidate)
            wasExisting = false
        }
        if (expiryCutoff != null) deleteUnpinnedOlderThan(expiryCutoff)
        trimUnpinnedTo(cap)
        return id to wasExisting
    }

    @Transaction
    open suspend fun prune(cap: Int, expiryCutoff: Long?) {
        if (expiryCutoff != null) deleteUnpinnedOlderThan(expiryCutoff)
        trimUnpinnedTo(cap)
    }
}

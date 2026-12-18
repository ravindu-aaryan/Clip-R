package com.clipvault.data.repo

import com.clipvault.domain.Clip
import com.clipvault.domain.SaveResult
import kotlinx.coroutines.flow.Flow

interface ClipRepository {
    fun observeClips(query: String = ""): Flow<List<Clip>>
    suspend fun save(content: String, sourcePackage: String?): SaveResult
    suspend fun get(id: Long): Clip?
    suspend fun setPinned(id: Long, pinned: Boolean)
    suspend fun delete(id: Long)
    suspend fun clearUnpinned()
    suspend fun clearAll()
    suspend fun prune()
}

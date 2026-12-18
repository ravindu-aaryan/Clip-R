package com.clipvault.data.repo

import com.clipvault.data.db.ClipDao
import com.clipvault.data.db.ClipEntity
import com.clipvault.data.settings.SettingsRepository
import com.clipvault.di.IoDispatcher
import com.clipvault.domain.Clip
import com.clipvault.domain.ClipTypeDetector
import com.clipvault.domain.Clock
import com.clipvault.domain.ContentHasher
import com.clipvault.domain.MAX_CONTENT_CHARS
import com.clipvault.domain.SaveResult
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Singleton
class ClipRepositoryImpl @Inject constructor(
    private val dao: ClipDao,
    private val settingsRepository: SettingsRepository,
    private val clock: Clock,
    @IoDispatcher private val io: CoroutineDispatcher,
) : ClipRepository {

    override fun observeClips(query: String): Flow<List<Clip>> {
        val source = if (query.isBlank()) dao.observeAll() else dao.search(escapeLike(query))
        return source.map { list -> list.map { it.toDomain() } }
    }

    override suspend fun save(content: String, sourcePackage: String?): SaveResult = withContext(io) {
        if (content.isBlank()) return@withContext SaveResult.SkippedBlank
        if (content.length > MAX_CONTENT_CHARS) return@withContext SaveResult.SkippedTooLarge
        val settings = settingsRepository.current()
        val now = clock.now()
        val candidate = ClipEntity(
            content = content,
            contentHash = ContentHasher.sha256Hex(content),
            type = ClipTypeDetector.detect(content),
            sourcePackage = sourcePackage,
            createdAt = now,
            lastCopiedAt = now,
            pinned = false,
        )
        val (id, existing) = dao.saveAndPrune(candidate, settings.maxItems, expiryCutoff(settings.expiryHours, now))
        if (existing) SaveResult.Moved(id) else SaveResult.Inserted(id)
    }

    override suspend fun get(id: Long): Clip? = withContext(io) { dao.getById(id)?.toDomain() }

    override suspend fun setPinned(id: Long, pinned: Boolean) = withContext(io) { dao.setPinned(id, pinned) }

    override suspend fun delete(id: Long) = withContext(io) { dao.delete(id) }

    override suspend fun clearUnpinned() = withContext(io) { dao.clearUnpinned(); Unit }

    override suspend fun clearAll() = withContext(io) { dao.clearAll() }

    override suspend fun prune() = withContext(io) {
        val settings = settingsRepository.current()
        dao.prune(settings.maxItems, expiryCutoff(settings.expiryHours, clock.now()))
    }

    private fun expiryCutoff(expiryHours: Int, now: Long): Long? =
        if (expiryHours > 0) now - expiryHours * 3_600_000L else null

    private fun escapeLike(q: String): String =
        q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    private fun ClipEntity.toDomain() = Clip(
        id = id,
        content = content,
        type = type,
        sourcePackage = sourcePackage,
        createdAt = createdAt,
        lastCopiedAt = lastCopiedAt,
        pinned = pinned,
    )
}

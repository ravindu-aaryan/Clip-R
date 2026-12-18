package com.clipvault.testutil

import com.clipvault.data.repo.ClipRepository
import com.clipvault.data.settings.AppSettings
import com.clipvault.data.settings.SettingsRepository
import com.clipvault.domain.Clip
import com.clipvault.domain.Clock
import com.clipvault.domain.ClipType
import com.clipvault.domain.ClipTypeDetector
import com.clipvault.domain.MAX_CONTENT_CHARS
import com.clipvault.domain.SaveResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

class FakeClock(var wall: Long = 1_000_000L, var elapsed: Long = 0L) : Clock {
    override fun now(): Long = wall
    override fun elapsedRealtime(): Long = elapsed
}

class FakeSettingsRepository(initial: AppSettings = AppSettings()) : SettingsRepository {
    val state = MutableStateFlow(initial)
    override val settings: Flow<AppSettings> = state
    override suspend fun current(): AppSettings = state.value
    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        state.value = transform(state.value)
    }
}

/** In-memory ClipRepository. Same ordering as the DAO: pinned first, then lastCopiedAt, then id (all DESC). */
class FakeClipRepository(initial: List<Clip> = emptyList()) : ClipRepository {
    private val clips = MutableStateFlow(initial)
    private var nextId = (initial.maxOfOrNull { it.id } ?: 0L) + 1

    val snapshot: List<Clip> get() = clips.value

    private fun sorted(list: List<Clip>) =
        list.sortedWith(
            compareByDescending<Clip> { it.pinned }.thenByDescending { it.lastCopiedAt }.thenByDescending { it.id },
        )

    override fun observeClips(query: String): Flow<List<Clip>> = clips.map { list ->
        sorted(list.filter { query.isBlank() || it.content.contains(query, ignoreCase = true) })
    }

    override suspend fun save(content: String, sourcePackage: String?): SaveResult {
        if (content.isBlank()) return SaveResult.SkippedBlank
        if (content.length > MAX_CONTENT_CHARS) return SaveResult.SkippedTooLarge
        val now = (clips.value.maxOfOrNull { it.lastCopiedAt } ?: 0L) + 1
        val existing = clips.value.firstOrNull { it.content == content }
        return if (existing != null) {
            clips.value = clips.value.map { if (it.id == existing.id) it.copy(lastCopiedAt = now) else it }
            SaveResult.Moved(existing.id)
        } else {
            val id = nextId++
            clips.value = clips.value + Clip(id, content, ClipTypeDetector.detect(content), sourcePackage, now, now, false)
            SaveResult.Inserted(id)
        }
    }

    override suspend fun get(id: Long): Clip? = clips.value.firstOrNull { it.id == id }
    override suspend fun setPinned(id: Long, pinned: Boolean) {
        clips.value = clips.value.map { if (it.id == id) it.copy(pinned = pinned) else it }
    }
    override suspend fun delete(id: Long) { clips.value = clips.value.filter { it.id != id } }
    override suspend fun clearUnpinned() { clips.value = clips.value.filter { it.pinned } }
    override suspend fun clearAll() { clips.value = emptyList() }
    override suspend fun prune() = Unit
}

fun clip(
    id: Long,
    content: String,
    type: ClipType = ClipTypeDetector.detect(content),
    pinned: Boolean = false,
    at: Long = id,
    pkg: String? = null,
) = Clip(id, content, type, pkg, at, at, pinned)

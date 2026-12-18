package com.clipvault.domain

/** Maximum number of characters stored for a single clip. */
const val MAX_CONTENT_CHARS = 100_000

data class Clip(
    val id: Long,
    val content: String,
    val type: ClipType,
    val sourcePackage: String?,
    val createdAt: Long,
    val lastCopiedAt: Long,
    val pinned: Boolean,
)

sealed interface SaveResult {
    data class Inserted(val id: Long) : SaveResult
    data class Moved(val id: Long) : SaveResult
    data object SkippedBlank : SaveResult
    data object SkippedTooLarge : SaveResult
}

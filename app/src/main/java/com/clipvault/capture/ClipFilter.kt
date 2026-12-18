package com.clipvault.capture

import com.clipvault.data.settings.AppSettings
import com.clipvault.domain.MAX_CONTENT_CHARS

/** Why a clip was not captured. [code] is the stable string used in CaptureOutcome.Skipped. */
enum class SkipReason(val code: String) {
    CAPTURE_DISABLED("capture_disabled"),
    OWN_PACKAGE("own_package"),
    BLOCKLISTED("blocklisted"),
    SENSITIVE("sensitive"),
    BLANK("blank"),
    TOO_LARGE("too_large"),
    DUPLICATE("duplicate"),
}

sealed interface FilterDecision {
    data object Accept : FilterDecision
    data class Skip(val reason: SkipReason) : FilterDecision
}

/**
 * Pure capture filter (no Android dependencies, JVM-testable).
 * Rules, in order: capture disabled, own package, blocklisted package, sensitive flag,
 * blank text, longer than [MAX_CONTENT_CHARS].
 */
object ClipFilter {

    fun evaluate(
        text: String,
        isSensitive: Boolean,
        sourcePackage: String?,
        settings: AppSettings,
        ownPackage: String,
    ): FilterDecision {
        preCheck(sourcePackage, settings, ownPackage)?.let { return FilterDecision.Skip(it) }
        if (isSensitive) return FilterDecision.Skip(SkipReason.SENSITIVE)
        if (text.isBlank()) return FilterDecision.Skip(SkipReason.BLANK)
        if (text.length > MAX_CONTENT_CHARS) return FilterDecision.Skip(SkipReason.TOO_LARGE)
        return FilterDecision.Accept
    }

    /**
     * The content-independent part of [evaluate]. Used before reading the clipboard so that
     * no read (and no Android 12+ "pasted from your clipboard" toast) happens when the result
     * would be discarded anyway.
     */
    fun preCheck(sourcePackage: String?, settings: AppSettings, ownPackage: String): SkipReason? {
        if (!settings.captureEnabled) return SkipReason.CAPTURE_DISABLED
        if (sourcePackage != null && sourcePackage == ownPackage) return SkipReason.OWN_PACKAGE
        if (sourcePackage != null && sourcePackage in settings.blocklist) return SkipReason.BLOCKLISTED
        return null
    }
}

/**
 * Drops repeated captures of the same content that arrive within [windowMs] of each other
 * (e.g. a "Copy" click followed by the System UI clipboard overlay for the same copy).
 * For APP_FOCUS reads the clip is also dropped when it equals the last captured content at any
 * age, so merely opening the app does not reorder history. MANUAL captures are never dropped.
 * Only SHA-256 hashes are kept, never content. Not thread-safe: callers synchronize.
 */
class RecentDuplicateFilter(private val windowMs: Long = DEFAULT_WINDOW_MS) {

    private var lastHash: String? = null
    private var lastAtMs: Long = Long.MIN_VALUE

    fun isDuplicate(hash: String, trigger: CaptureTrigger, nowMs: Long): Boolean {
        if (trigger == CaptureTrigger.MANUAL) return false
        if (hash != lastHash) return false
        if (trigger == CaptureTrigger.APP_FOCUS) return true
        return nowMs - lastAtMs in 0..windowMs
    }

    fun record(hash: String, nowMs: Long) {
        lastHash = hash
        lastAtMs = nowMs
    }

    fun clear() {
        lastHash = null
        lastAtMs = Long.MIN_VALUE
    }

    companion object {
        const val DEFAULT_WINDOW_MS = 1_500L
    }
}

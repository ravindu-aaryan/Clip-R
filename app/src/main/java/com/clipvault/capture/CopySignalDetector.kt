package com.clipvault.capture

import android.view.accessibility.AccessibilityEvent

/**
 * Immutable copy of the fields of an [AccessibilityEvent] that the detector needs.
 * Built immediately in onAccessibilityEvent; the event itself is never retained.
 * The text fields are only compared against labels here and are never logged or stored.
 */
data class EventSnapshot(
    val eventType: Int,
    val packageName: String?,
    val className: String?,
    val text: List<String>,
    val contentDescription: String?,
    val fromIndex: Int,
    val toIndex: Int,
    val timeMs: Long,
)

enum class SignalStrength { STRONG, WEAK }

data class CopySignal(val strength: SignalStrength, val packageName: String?)

/**
 * Pure classifier: decides whether an accessibility event means "something was just copied".
 * Stateful only for text-selection tracking (WEAK signals).
 *
 * STRONG:
 *  (a) a click / long-click on a view whose text or content description equals a copy label;
 *  (b) a window-state change from System UI whose class name mentions "clipboard"
 *      (Android 13+ clipboard editor overlay);
 *  (c) an announcement whose text contains "copied".
 * WEAK (only when [aggressiveDetection] is true): a non-empty selection collapses within
 * [SELECTION_COLLAPSE_WINDOW_MS] in the same package.
 */
class CopySignalDetector(copyLabels: Set<String>) {

    private val labels: Set<String> = copyLabels
        .map { it.trim().lowercase() }
        .filter { it.isNotEmpty() }
        .toSet()

    /** Mirrors AppSettings.aggressiveDetection; WEAK signals are produced only when true. */
    @Volatile
    var aggressiveDetection: Boolean = false

    // Selection tracking (no content kept: only package and time).
    private var selectionPackage: String? = null
    private var selectionTimeMs: Long = 0L
    private var hasOpenSelection: Boolean = false

    fun classify(e: EventSnapshot): CopySignal? = when (e.eventType) {
        AccessibilityEvent.TYPE_VIEW_CLICKED,
        AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> classifyClick(e)
        AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> classifyWindow(e)
        AccessibilityEvent.TYPE_ANNOUNCEMENT -> classifyAnnouncement(e)
        AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> classifySelection(e)
        else -> null
    }

    /** Forget selection state (e.g. when the service disconnects). */
    fun reset() {
        hasOpenSelection = false
        selectionPackage = null
        selectionTimeMs = 0L
    }

    private fun classifyClick(e: EventSnapshot): CopySignal? {
        val matches = e.text.any { matchesLabel(it) } || matchesLabel(e.contentDescription)
        return if (matches) CopySignal(SignalStrength.STRONG, e.packageName) else null
    }

    private fun classifyWindow(e: EventSnapshot): CopySignal? {
        if (e.packageName != SYSTEM_UI_PACKAGE) return null
        val cls = e.className ?: return null
        return if (cls.contains("clipboard", ignoreCase = true)) {
            CopySignal(SignalStrength.STRONG, e.packageName)
        } else {
            null
        }
    }

    private fun classifyAnnouncement(e: EventSnapshot): CopySignal? {
        val copied = e.text.any { it.contains("copied", ignoreCase = true) } ||
            (e.contentDescription?.contains("copied", ignoreCase = true) == true)
        return if (copied) CopySignal(SignalStrength.STRONG, e.packageName) else null
    }

    private fun classifySelection(e: EventSnapshot): CopySignal? {
        val from = e.fromIndex
        val to = e.toIndex
        if (from < 0 || to < 0) return null
        if (from != to) {
            // Non-empty selection (re)opened or extended.
            hasOpenSelection = true
            selectionPackage = e.packageName
            selectionTimeMs = e.timeMs
            return null
        }
        // Collapsed selection.
        if (!hasOpenSelection) return null
        val samePackage = selectionPackage == e.packageName
        val elapsed = e.timeMs - selectionTimeMs
        hasOpenSelection = false
        selectionPackage = null
        if (!samePackage || elapsed < 0 || elapsed > SELECTION_COLLAPSE_WINDOW_MS) return null
        return if (aggressiveDetection) CopySignal(SignalStrength.WEAK, e.packageName) else null
    }

    private fun matchesLabel(value: CharSequence?): Boolean {
        if (value == null) return false
        val v = value.toString().trim().lowercase()
        return v.isNotEmpty() && v in labels
    }

    companion object {
        const val SYSTEM_UI_PACKAGE = "com.android.systemui"
        const val SELECTION_COLLAPSE_WINDOW_MS = 3_000L

        /** English fallbacks always included in addition to android.R.string.copy. */
        val DEFAULT_LABELS: Set<String> = setOf("Copy", "Copy link", "Copy text", "Copy link address")
    }
}

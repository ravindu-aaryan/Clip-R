package com.clipvault.capture

import android.view.accessibility.AccessibilityEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CopySignalDetectorTest {
    private val detector = CopySignalDetector(CopySignalDetector.DEFAULT_LABELS + "Kopieren")

    private fun ev(
        type: Int,
        pkg: String? = "com.app",
        cls: String? = null,
        text: List<String> = emptyList(),
        desc: String? = null,
        from: Int = -1,
        to: Int = -1,
        t: Long = 0,
    ) = EventSnapshot(type, pkg, cls, text, desc, from, to, t)

    @Test fun copyClickIsStrong() {
        val s = detector.classify(ev(AccessibilityEvent.TYPE_VIEW_CLICKED, text = listOf("Copy")))
        assertEquals(CopySignal(SignalStrength.STRONG, "com.app"), s)
    }

    @Test fun longClickAndCaseInsensitiveAndDescription() {
        assertEquals(SignalStrength.STRONG, detector.classify(ev(AccessibilityEvent.TYPE_VIEW_LONG_CLICKED, text = listOf("COPY LINK")))?.strength)
        assertEquals(SignalStrength.STRONG, detector.classify(ev(AccessibilityEvent.TYPE_VIEW_CLICKED, desc = "copy text"))?.strength)
        assertEquals(SignalStrength.STRONG, detector.classify(ev(AccessibilityEvent.TYPE_VIEW_CLICKED, text = listOf(" Kopieren ")))?.strength)
    }

    @Test fun otherClicksIgnored() {
        assertNull(detector.classify(ev(AccessibilityEvent.TYPE_VIEW_CLICKED, text = listOf("Paste"))))
        assertNull(detector.classify(ev(AccessibilityEvent.TYPE_VIEW_CLICKED, text = listOf("Copy of my homework"))))
        assertNull(detector.classify(ev(AccessibilityEvent.TYPE_VIEW_CLICKED)))
    }

    @Test fun systemUiClipboardWindow() {
        val s = detector.classify(
            ev(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, pkg = "com.android.systemui", cls = "com.android.systemui.clipboardoverlay.ClipboardOverlay"),
        )
        assertEquals(CopySignal(SignalStrength.STRONG, "com.android.systemui"), s)
    }

    @Test fun windowChangesElsewhereIgnored() {
        assertNull(detector.classify(ev(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, pkg = "com.android.systemui", cls = "android.widget.FrameLayout")))
        assertNull(detector.classify(ev(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, pkg = "com.app", cls = "ClipboardActivity")))
        assertNull(detector.classify(ev(AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED, pkg = "com.android.systemui", cls = null)))
    }

    @Test fun announcementCopied() {
        assertEquals(SignalStrength.STRONG, detector.classify(ev(AccessibilityEvent.TYPE_ANNOUNCEMENT, text = listOf("Link Copied")))?.strength)
        assertNull(detector.classify(ev(AccessibilityEvent.TYPE_ANNOUNCEMENT, text = listOf("Saved"))))
    }

    @Test fun weakSelectionOnlyWhenAggressive() {
        fun sequence(): CopySignal? {
            detector.classify(ev(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED, from = 2, to = 8, t = 1_000))
            return detector.classify(ev(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED, from = 8, to = 8, t = 2_000))
        }
        detector.aggressiveDetection = false
        assertNull(sequence())
        detector.aggressiveDetection = true
        assertEquals(CopySignal(SignalStrength.WEAK, "com.app"), sequence())
    }

    @Test fun weakSelectionRequiresWindowAndSamePackage() {
        detector.aggressiveDetection = true
        detector.classify(ev(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED, from = 0, to = 5, t = 0))
        assertNull(detector.classify(ev(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED, from = 5, to = 5, t = 3_001)))
        detector.classify(ev(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED, from = 0, to = 5, t = 10_000))
        assertNull(detector.classify(ev(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED, pkg = "com.other", from = 5, to = 5, t = 10_500)))
    }

    @Test fun collapseWithoutOpenSelectionIsNull() {
        detector.aggressiveDetection = true
        assertNull(detector.classify(ev(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED, from = 3, to = 3, t = 0)))
    }

    @Test fun resetForgetsSelection() {
        detector.aggressiveDetection = true
        detector.classify(ev(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED, from = 0, to = 5, t = 0))
        detector.reset()
        assertNull(detector.classify(ev(AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED, from = 5, to = 5, t = 100)))
    }
}

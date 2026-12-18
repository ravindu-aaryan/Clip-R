package com.clipvault.capture

import android.accessibilityservice.AccessibilityService
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import com.clipvault.data.settings.SettingsRepository
import com.clipvault.overlay.OverlayService
import com.clipvault.util.canDrawOverlays
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Learns that a copy happened in another app (copy-signal heuristics) and provides the
 * TYPE_ACCESSIBILITY_OVERLAY window context needed for the API 29+ focus-trick read.
 * Tracks the foreground package for source attribution. Never logs or stores event text.
 */
@AndroidEntryPoint
class ClipCaptureAccessibilityService : AccessibilityService() {

    @Inject lateinit var coordinator: CaptureCoordinator
    @Inject lateinit var settingsRepository: SettingsRepository

    private var scope: CoroutineScope? = null
    private lateinit var detector: CopySignalDetector
    private var imePackages: Set<String> = emptySet()
    private var clipboardManager: ClipboardManager? = null

    /** API < 29 only: the clipboard can be read from the background, so listen directly. */
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        val clip = ClipboardReader.readDirect(this)
        coordinator.ingestAsync(clip, coordinator.lastForegroundPackage.value, CaptureTrigger.LISTENER)
    }

    override fun onCreate() {
        super.onCreate()
        detector = CopySignalDetector(buildCopyLabels())
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        scope?.cancel()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        imePackages = loadImePackages()

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) registerClipListener()

        s.launch {
            settingsRepository.settings
                .map { it.aggressiveDetection }
                .distinctUntilChanged()
                .catch { /* settings unreadable: keep default (off) */ }
                .collect { detector.aggressiveDetection = it }
        }
        s.launch {
            val settings = try {
                settingsRepository.current()
            } catch (e: Exception) {
                Log.w(TAG, "settings unavailable: ${e.javaClass.simpleName}")
                return@launch
            }
            if (settings.bubbleEnabled && safeCanDrawOverlays()) startOverlayService()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        // Copy everything we need now; the event is recycled after this call.
        val snapshot = try {
            snapshotOf(event)
        } catch (e: RuntimeException) {
            return
        }
        val pkg = snapshot.packageName
        if (pkg == packageName) return // our own windows (probe, panel, reader activity)

        if (snapshot.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            pkg != null &&
            pkg != CopySignalDetector.SYSTEM_UI_PACKAGE &&
            pkg !in imePackages
        ) {
            coordinator.setForegroundPackage(pkg)
        }

        val signal: CopySignal = runCatching { detector.classify(snapshot) }.getOrNull() ?: return
        coordinator.onCopySignal(this, signal)
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    private fun teardown() {
        unregisterClipListener()
        coordinator.onServiceDisconnected()
        if (::detector.isInitialized) detector.reset()
        scope?.cancel()
        scope = null
    }

    private fun snapshotOf(event: AccessibilityEvent): EventSnapshot = EventSnapshot(
        eventType = event.eventType,
        packageName = event.packageName?.toString(),
        className = event.className?.toString(),
        text = event.text?.mapNotNull { it?.toString() } ?: emptyList(),
        contentDescription = event.contentDescription?.toString(),
        fromIndex = event.fromIndex,
        toIndex = event.toIndex,
        timeMs = SystemClock.uptimeMillis(),
    )

    private fun buildCopyLabels(): Set<String> {
        val labels = LinkedHashSet<String>()
        try {
            labels += getString(android.R.string.copy)
        } catch (e: RuntimeException) {
            // Resource missing on some OEM builds; fall back to the English labels.
        }
        labels += CopySignalDetector.DEFAULT_LABELS
        try {
            labels += resources.getStringArray(com.clipvault.R.array.capture_copy_labels)
        } catch (e: RuntimeException) {
            // ignore
        }
        return labels
    }

    private fun loadImePackages(): Set<String> = try {
        getSystemService(InputMethodManager::class.java)
            ?.enabledInputMethodList
            ?.mapTo(HashSet()) { it.packageName }
            ?: emptySet()
    } catch (e: RuntimeException) {
        emptySet()
    }

    private fun registerClipListener() {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            cm.addPrimaryClipChangedListener(clipListener)
            clipboardManager = cm
        } catch (e: RuntimeException) {
            Log.w(TAG, "clipboard listener unavailable: ${e.javaClass.simpleName}")
        }
    }

    private fun unregisterClipListener() {
        try {
            clipboardManager?.removePrimaryClipChangedListener(clipListener)
        } catch (e: RuntimeException) {
            // ignore
        }
        clipboardManager = null
    }

    private fun startOverlayService() {
        try {
            OverlayService.start(this)
        } catch (e: Exception) {
            // ForegroundServiceStartNotAllowedException (31+) / IllegalStateException /
            // SecurityException: the bubble can still be started from the app or the tile.
            Log.w(TAG, "overlay service not started: ${e.javaClass.simpleName}")
        }
    }

    private fun safeCanDrawOverlays(): Boolean = try {
        canDrawOverlays(this)
    } catch (e: RuntimeException) {
        false
    }

    private companion object {
        const val TAG = "ClipCaptureA11y"
    }
}

package com.clipvault.capture

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.clipvault.util.canDrawOverlays
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Reads the primary clip.
 *
 * API < 29: direct read (background apps may still read the clipboard).
 * API 29+: only the focused app (or default IME) may read, so a 1x1 px, fully transparent,
 * *focusable* window is added; once it gains window focus the clip is read and the window is
 * removed. [windowType] must be TYPE_ACCESSIBILITY_OVERLAY with an AccessibilityService
 * context, or TYPE_APPLICATION_OVERLAY with any context when overlay permission is granted.
 *
 * Android 12+ shows "ClipVault pasted from your clipboard" for every successful read; callers
 * must therefore only read when there is a reason to (strong copy signal / explicit user action).
 *
 * Never logs clip contents.
 */
object ClipboardReader {

    private const val TAG = "ClipboardReader"

    /** Detailed outcome, used by CaptureCoordinator to decide on the activity fallback. */
    sealed interface ReadResult {
        /** Window focus was obtained and the clipboard was queried; [clip] may be null (empty or denied). */
        data class Read(val clip: ClipData?) : ReadResult
        /** The probe window was added but never received focus in time. */
        data object TimedOut : ReadResult
        /** The probe window could not be added (permission missing/revoked, bad token, ...). */
        data object Failed : ReadResult
    }

    suspend fun read(context: Context, windowType: Int, timeoutMs: Long = 600): ClipData? =
        when (val r = readDetailed(context, windowType, timeoutMs)) {
            is ReadResult.Read -> r.clip
            ReadResult.TimedOut, ReadResult.Failed -> null
        }

    suspend fun readDetailed(context: Context, windowType: Int, timeoutMs: Long = 600): ReadResult =
        withContext(Dispatchers.Main.immediate) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                return@withContext ReadResult.Read(readDirect(context))
            }
            if (windowType == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY &&
                !safeCanDrawOverlays(context)
            ) {
                return@withContext ReadResult.Failed
            }
            val wm = context.getSystemService(WindowManager::class.java)
                ?: return@withContext ReadResult.Failed
            focusTrickRead(context, wm, windowType, timeoutMs)
        }

    /** Direct read; only succeeds on API < 29 or while one of our windows has focus. */
    fun readDirect(context: Context): ClipData? = try {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.primaryClip
    } catch (e: SecurityException) {
        Log.w(TAG, "clipboard read denied")
        null
    } catch (e: RuntimeException) {
        Log.w(TAG, "clipboard read failed: ${e.javaClass.simpleName}")
        null
    }

    private suspend fun focusTrickRead(
        context: Context,
        wm: WindowManager,
        windowType: Int,
        timeoutMs: Long,
    ): ReadResult {
        var probe: FocusProbeView? = null
        var added = false
        try {
            val result = withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine<ReadResult> { cont ->
                    val view = FocusProbeView(context) { clip ->
                        if (cont.isActive) cont.resume(ReadResult.Read(clip))
                    }
                    probe = view
                    try {
                        wm.addView(view, probeLayoutParams(windowType))
                        added = true
                    } catch (e: WindowManager.BadTokenException) {
                        Log.w(TAG, "probe window rejected (bad token)")
                        if (cont.isActive) cont.resume(ReadResult.Failed)
                    } catch (e: SecurityException) {
                        Log.w(TAG, "probe window rejected (permission)")
                        if (cont.isActive) cont.resume(ReadResult.Failed)
                    } catch (e: RuntimeException) {
                        // IllegalStateException / InvalidDisplayException etc.
                        Log.w(TAG, "probe window failed: ${e.javaClass.simpleName}")
                        if (cont.isActive) cont.resume(ReadResult.Failed)
                    }
                }
            }
            return result ?: ReadResult.TimedOut
        } finally {
            probe?.let { v ->
                v.disarm()
                if (added) {
                    try {
                        wm.removeViewImmediate(v)
                    } catch (e: RuntimeException) {
                        // Already detached (e.g. service unbound / permission revoked).
                    }
                }
            }
        }
    }

    private fun probeLayoutParams(windowType: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            1,
            1,
            windowType,
            // Deliberately NOT FLAG_NOT_FOCUSABLE: the window must take focus to be allowed to read.
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            alpha = 0f
            title = "ClipVaultReader"
        }

    private fun safeCanDrawOverlays(context: Context): Boolean = try {
        canDrawOverlays(context)
    } catch (e: RuntimeException) {
        false
    }

    /** 1x1 invisible view that reads the clipboard the moment its window gains focus. */
    @SuppressLint("ViewConstructor")
    private class FocusProbeView(
        context: Context,
        private var onRead: ((ClipData?) -> Unit)?,
    ) : View(context) {

        init {
            setFocusable(true)
            setFocusableInTouchMode(true)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }

        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            super.onWindowFocusChanged(hasWindowFocus)
            if (!hasWindowFocus) return
            val callback = onRead ?: return
            onRead = null
            callback(readDirect(context))
        }

        fun disarm() {
            onRead = null
        }
    }
}

package com.clipvault.capture

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.WindowManager
import dagger.hilt.android.EntryPointAccessors

/**
 * Transparent, no-history fallback used when the 1x1 overlay focus trick cannot obtain focus.
 * An activity in front naturally gets window focus, which (API 29+) permits a clipboard read.
 * Reads once in onWindowFocusChanged(true), hands the clip to [CaptureCoordinator], finishes
 * without animation. Never logs clip contents.
 */
class ClipReaderActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var done = false
    private var requestId: Long = NO_REQUEST
    private var sourcePackage: String? = null
    private var trigger: CaptureTrigger = CaptureTrigger.SIGNAL

    private val giveUp = Runnable { complete(null, readSucceeded = false) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        disableTransition(opening = true)
        if (savedInstanceState != null) {
            // Recreated (config change / process restore): the original request is gone.
            done = true
            finishQuietly()
            return
        }
        requestId = intent?.getLongExtra(EXTRA_REQUEST_ID, NO_REQUEST) ?: NO_REQUEST
        sourcePackage = intent?.getStringExtra(EXTRA_SOURCE_PACKAGE)
        trigger = intent?.getStringExtra(EXTRA_TRIGGER)
            ?.let { name -> CaptureTrigger.entries.firstOrNull { it.name == name } }
            ?: CaptureTrigger.SIGNAL
        handler.postDelayed(giveUp, FOCUS_TIMEOUT_MS)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || done) return
        complete(ClipboardReader.readDirect(this), readSucceeded = true)
    }

    private fun complete(clip: android.content.ClipData?, readSucceeded: Boolean) {
        if (done) return
        done = true
        handler.removeCallbacks(giveUp)
        if (readSucceeded) {
            try {
                val coordinator = EntryPointAccessors
                    .fromApplication(applicationContext, CaptureEntryPoint::class.java)
                    .captureCoordinator()
                val consumed = requestId != NO_REQUEST && coordinator.deliverFallbackRead(requestId, clip)
                if (!consumed) {
                    // Nobody is waiting any more (timed out / process restarted): ingest directly.
                    coordinator.ingestAsync(clip, sourcePackage, trigger)
                }
            } catch (e: RuntimeException) {
                Log.w(TAG, "fallback hand-off failed: ${e.javaClass.simpleName}")
            }
        }
        // If the read did not happen, the waiting coordinator times out and counts a failure.
        finishQuietly()
    }

    private fun finishQuietly() {
        finish()
        disableTransition(opening = false)
    }

    @Suppress("DEPRECATION")
    private fun disableTransition(opening: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(
                if (opening) OVERRIDE_TRANSITION_OPEN else OVERRIDE_TRANSITION_CLOSE,
                0,
                0,
            )
        } else {
            overridePendingTransition(0, 0)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(giveUp)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ClipReaderActivity"
        private const val NO_REQUEST = -1L
        private const val FOCUS_TIMEOUT_MS = 2_000L

        private const val EXTRA_REQUEST_ID = "com.clipvault.capture.extra.REQUEST_ID"
        private const val EXTRA_SOURCE_PACKAGE = "com.clipvault.capture.extra.SOURCE_PACKAGE"
        private const val EXTRA_TRIGGER = "com.clipvault.capture.extra.TRIGGER"

        fun intent(
            context: Context,
            requestId: Long,
            sourcePackage: String?,
            trigger: CaptureTrigger,
        ): Intent = Intent(context, ClipReaderActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS or
                    Intent.FLAG_ACTIVITY_MULTIPLE_TASK,
            )
            putExtra(EXTRA_REQUEST_ID, requestId)
            putExtra(EXTRA_SOURCE_PACKAGE, sourcePackage)
            putExtra(EXTRA_TRIGGER, trigger.name)
        }
    }
}

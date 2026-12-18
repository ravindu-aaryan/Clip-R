package com.clipvault.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.clipvault.R
import kotlin.math.hypot
import kotlin.math.min

/** Receives raw-coordinate drags detected by [OverlayRootView] (used by the bubble). */
interface OverlayDragHandler {
    fun onDragStart()
    /** [dx]/[dy] are screen-space distances from the initial touch-down. */
    fun onDrag(dx: Float, dy: Float)
    fun onDragEnd()
}

/**
 * Root view added to WindowManager. Handles: outside touches (panel), BACK key (panel) and
 * raw-coordinate dragging (bubble; Compose local coordinates jitter while the window moves).
 */
class OverlayRootView(context: Context) : FrameLayout(context) {
    var onOutsideTouch: (() -> Unit)? = null
    var onBack: (() -> Unit)? = null
    var dragHandler: OverlayDragHandler? = null

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var dragging = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            onOutsideTouch?.invoke()
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val back = onBack
        if (back != null && event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) back()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        val handler = dragHandler ?: return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> if (!dragging &&
                hypot(ev.rawX - downX, ev.rawY - downY) > slop
            ) {
                dragging = true
                handler.onDragStart()
                return true // child (tap/long-press detector) gets ACTION_CANCEL
            }
        }
        return dragging
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val handler = dragHandler ?: return super.onTouchEvent(ev)
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> if (dragging) handler.onDrag(ev.rawX - downX, ev.rawY - downY)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
                dragging = false
                handler.onDragEnd()
            }
        }
        return true
    }
}

/** One WindowManager window hosting a ComposeView, with its own lifecycle owner. */
class OverlayWindow(
    private val context: Context,
    private val windowManager: WindowManager,
    val params: WindowManager.LayoutParams,
    private val wrapContent: Boolean,
) {
    val owner = OverlayLifecycleOwner().also { it.onCreate() }
    val root = OverlayRootView(context)
    var isShown = false
        private set

    /** Adds the window. Returns false (and cleans up) if WindowManager refuses it. */
    fun show(content: @Composable () -> Unit): Boolean {
        if (isShown) return true
        val composeView = ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(owner))
            setContent(content)
        }
        val size = if (wrapContent) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT
        root.addView(composeView, FrameLayout.LayoutParams(size, size))
        owner.attachTo(root)
        return try {
            windowManager.addView(root, params)
            isShown = true
            owner.onResume()
            true
        } catch (e: RuntimeException) {
            // BadTokenException / SecurityException: overlay permission revoked, etc.
            owner.onDestroy()
            false
        }
    }

    fun update() {
        if (!isShown) return
        try {
            windowManager.updateViewLayout(root, params)
        } catch (e: RuntimeException) {
            // view already detached
        }
    }

    fun dismiss() {
        if (isShown) {
            isShown = false
            try {
                windowManager.removeViewImmediate(root)
            } catch (e: RuntimeException) {
                // already removed
            }
        }
        owner.onDestroy()
    }
}

object OverlayWindows {
    const val PANEL_MAX_WIDTH_DP = 360
    const val PANEL_MARGIN_DP = 32
    const val PANEL_HEIGHT_FRACTION = 0.6f
    const val BUBBLE_SIZE_DP = 60

    fun dp(context: Context, value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    fun screenSize(context: Context, wm: WindowManager): Point {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            Point(b.width(), b.height())
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(dm)
            Point(dm.widthPixels, dm.heightPixels)
        }
    }

    fun bubbleParams(context: Context, x: Int, y: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            this.y = y
            title = context.getString(R.string.overlay_window_title)
        }

    fun panelParams(context: Context, wm: WindowManager): WindowManager.LayoutParams {
        val screen = screenSize(context, wm)
        return WindowManager.LayoutParams(
            min(dp(context, PANEL_MAX_WIDTH_DP), screen.x - dp(context, PANEL_MARGIN_DP)),
            (screen.y * PANEL_HEIGHT_FRACTION).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_SECURE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_DIM_BEHIND,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
            dimAmount = 0.3f
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            title = context.getString(R.string.overlay_window_title)
        }
    }
}

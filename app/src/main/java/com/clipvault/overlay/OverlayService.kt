package com.clipvault.overlay

import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.clipvault.MainActivity
import com.clipvault.R
import com.clipvault.auth.AuthActivity
import com.clipvault.auth.AuthManager
import com.clipvault.auth.AuthState
import com.clipvault.capture.CaptureCoordinator
import com.clipvault.capture.CaptureOutcome
import com.clipvault.capture.messageRes
import com.clipvault.data.clipboard.ClipboardWriter
import com.clipvault.data.repo.ClipRepository
import com.clipvault.data.settings.SettingsRepository
import com.clipvault.di.ApplicationScope
import com.clipvault.domain.SaveResult
import com.clipvault.util.canDrawOverlays
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Foreground service (type specialUse) owning the floating bubble window and the clip panel window.
 * Clip content is only ever shown in the panel, and only while [AuthManager] is Unlocked.
 */
@AndroidEntryPoint
class OverlayService : LifecycleService() {

    @Inject lateinit var authManager: AuthManager
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var repositoryLazy: dagger.Lazy<ClipRepository>
    @Inject lateinit var clipboardWriter: ClipboardWriter
    @Inject lateinit var captureCoordinator: CaptureCoordinator
    @Inject @ApplicationScope lateinit var appScope: CoroutineScope

    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null

    private var bubble: OverlayWindow? = null
    private var panel: OverlayWindow? = null
    private var snapAnimator: ValueAnimator? = null
    private var bubbleFeedback by mutableStateOf(BubbleFeedback.NONE)
    private var feedbackJob: kotlinx.coroutines.Job? = null

    /** True between a bubble tap that started authentication and its outcome. */
    private var pendingPanel = false

    override fun onCreate() {
        super.onCreate() // Hilt injects here
        _running.value = true

        try {
            OverlayNotification.ensureChannel(this)
            ServiceCompat.startForeground(
                this,
                OverlayNotification.NOTIFICATION_ID,
                OverlayNotification.build(this),
                if (Build.VERSION.SDK_INT >= 34) {
                    android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    0
                },
            )
        } catch (e: Exception) {
            // ForegroundServiceStartNotAllowedException (restart from background), SecurityException...
            stopSelf()
            return
        }

        if (!canDrawOverlays(this)) {
            stopSelf()
            return
        }
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        lifecycleScope.launch {
            val s = try {
                settingsRepository.current()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            addBubble(s?.bubbleX ?: 0, s?.bubbleY ?: DEFAULT_BUBBLE_Y)
        }
        lifecycleScope.launch {
            // Only a true -> false transition stops us: a caller may start the service just before
            // it flips bubbleEnabled on (tile), so an initial "false" must not kill it.
            var wasEnabled = false
            settingsRepository.settings.collect {
                if (it.bubbleEnabled) {
                    wasEnabled = true
                } else if (wasEnabled) {
                    stopSelf()
                }
            }
        }
        lifecycleScope.launch {
            authManager.state.collect { s ->
                when (s) {
                    is AuthState.Unlocked -> if (pendingPanel) {
                        pendingPanel = false
                        showPanel()
                    }
                    AuthState.Locked -> {
                        pendingPanel = false
                        hidePanel() // re-lock hides the panel immediately
                    }
                    AuthState.Authenticating -> Unit
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) {
            appScope.launch {
                try {
                    settingsRepository.update { it.copy(bubbleEnabled = false) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // ignore
                }
            }
            stopSelf()
            return START_NOT_STICKY
        }
        // A null intent means a system restart after process death: onCreate already rebuilt everything.
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val wm = windowManager ?: return
        bubble?.let { snapBubble(it, persist = true) }
        panel?.let {
            val fresh = OverlayWindows.panelParams(this, wm)
            it.params.width = fresh.width
            it.params.height = fresh.height
            it.update()
        }
    }

    // ---------------------------------------------------------------- bubble

    private fun addBubble(x: Int, y: Int) {
        val wm = windowManager ?: return
        if (bubble != null) return
        val window = OverlayWindow(this, wm, OverlayWindows.bubbleParams(this, x, y), wrapContent = true)
        window.root.dragHandler = object : OverlayDragHandler {
            private var startX = 0
            private var startY = 0
            override fun onDragStart() {
                snapAnimator?.cancel()
                startX = window.params.x
                startY = window.params.y
            }

            override fun onDrag(dx: Float, dy: Float) {
                val (maxX, maxY) = bubbleBounds(window)
                window.params.x = (startX + dx).toInt().coerceIn(0, maxX)
                window.params.y = (startY + dy).toInt().coerceIn(0, maxY)
                window.update()
            }

            override fun onDragEnd() = snapBubble(window, persist = true)
        }
        val ok = window.show {
            BubbleContent(
                feedback = bubbleFeedback,
                onTap = ::onBubbleTap,
                onLongPress = ::onBubbleLongPress,
            )
        }
        if (!ok) {
            stopSelf()
            return
        }
        bubble = window
        // Clamp a restored position into the current screen.
        window.root.post { snapBubble(window, persist = false) }
    }

    private fun bubbleSize(window: OverlayWindow): Pair<Int, Int> {
        val fallback = OverlayWindows.dp(this, OverlayWindows.BUBBLE_SIZE_DP)
        return (window.root.width.takeIf { it > 0 } ?: fallback) to
            (window.root.height.takeIf { it > 0 } ?: fallback)
    }

    private fun bubbleBounds(window: OverlayWindow): Pair<Int, Int> {
        val wm = windowManager ?: return 0 to 0
        val screen = OverlayWindows.screenSize(this, wm)
        val (w, h) = bubbleSize(window)
        return (screen.x - w).coerceAtLeast(0) to (screen.y - h).coerceAtLeast(0)
    }

    /** Animates the bubble to the nearest horizontal screen edge and optionally persists it. */
    private fun snapBubble(window: OverlayWindow, persist: Boolean) {
        val (maxX, maxY) = bubbleBounds(window)
        val (w, _) = bubbleSize(window)
        val y = window.params.y.coerceIn(0, maxY)
        window.params.y = y
        val centerX = window.params.x + w / 2
        val targetX = if (centerX < (maxX + w) / 2) 0 else maxX
        snapAnimator?.cancel()
        if (window.params.x == targetX) {
            window.update()
            if (persist) persistBubble(targetX, y)
            return
        }
        snapAnimator = ValueAnimator.ofInt(window.params.x, targetX).apply {
            duration = 280
            interpolator = OvershootInterpolator(1.2f)
            addUpdateListener {
                window.params.x = (it.animatedValue as Int).coerceIn(0, maxX)
                window.update()
            }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (cancelled) return
                    window.params.x = targetX
                    window.update()
                    if (persist) persistBubble(targetX, y)
                }
            })
            start()
        }
    }

    private fun persistBubble(x: Int, y: Int) {
        appScope.launch {
            try {
                settingsRepository.update { it.copy(bubbleX = x, bubbleY = y) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // position is a nicety
            }
        }
    }

    private fun onBubbleTap() {
        if (panel != null) return
        if (authManager.isUnlocked()) {
            showPanel()
            return
        }
        // Never show clip content before unlock: authenticate first, show the panel on Unlocked.
        if (authManager.beginAuthentication()) {
            pendingPanel = true
            try {
                startActivity(AuthActivity.intent(this))
            } catch (e: Exception) {
                pendingPanel = false
                authManager.onAuthFailed()
                Toast.makeText(this, R.string.overlay_auth_failed, Toast.LENGTH_LONG).show()
            }
        }
        // else: another authentication is already running; ignore the tap.
    }

    private fun onBubbleLongPress() {
        lifecycleScope.launch {
            val outcome: CaptureOutcome? = try {
                captureManually()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            val saved = outcome is CaptureOutcome.Saved &&
                (outcome.result is SaveResult.Inserted || outcome.result is SaveResult.Moved)
            Toast.makeText(
                this@OverlayService,
                outcome?.messageRes() ?: R.string.overlay_auth_failed,
                Toast.LENGTH_SHORT,
            ).show()
            bubbleFeedback = if (saved) BubbleFeedback.SAVED else BubbleFeedback.FAILED
            feedbackJob?.cancel()
            feedbackJob = launch {
                delay(1500)
                bubbleFeedback = BubbleFeedback.NONE
            }
        }
    }

    private suspend fun captureManually(): CaptureOutcome = captureCoordinator.captureManually(this)

    // ----------------------------------------------------------------- panel

    private fun showPanel() {
        val wm = windowManager ?: return
        if (panel != null || !authManager.isUnlocked() || !canDrawOverlays(this)) return
        val window = OverlayWindow(this, wm, OverlayWindows.panelParams(this, wm), wrapContent = false)
        val controller = OverlayPanelController(
            scope = window.owner.lifecycleScope,
            appScope = appScope,
            context = this,
            repositoryLazy = repositoryLazy,
            settingsRepository = settingsRepository,
            clipboardWriter = clipboardWriter,
            captureCoordinator = captureCoordinator,
            authManager = authManager,
            onRequestClose = ::requestHidePanel,
        )
        window.root.onOutsideTouch = ::requestHidePanel
        window.root.onBack = ::requestHidePanel
        val ok = window.show {
            PanelContent(
                controller = controller,
                onClose = ::requestHidePanel,
                onOpenApp = ::openApp,
            )
        }
        if (ok) panel = window
    }

    /** Posts the removal so a window is never removed from inside its own touch/key dispatch. */
    private fun requestHidePanel() {
        mainHandler.post { hidePanel() }
    }

    private fun hidePanel() {
        val p = panel ?: return
        panel = null
        p.dismiss()
    }

    private fun openApp() {
        hidePanel()
        try {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            // background start refused; nothing else to do
        }
    }

    override fun onDestroy() {
        _running.value = false
        mainHandler.removeCallbacksAndMessages(null)
        snapAnimator?.cancel()
        snapAnimator = null
        feedbackJob?.cancel()
        pendingPanel = false
        hidePanel()
        bubble?.dismiss()
        bubble = null
        super.onDestroy() // cancels lifecycleScope
    }

    companion object {
        const val ACTION_STOP = "com.clipvault.overlay.action.STOP"
        private const val DEFAULT_BUBBLE_Y = 300

        private val _running = MutableStateFlow(false)
        /** True while the service instance exists (onCreate..onDestroy). */
        val running: StateFlow<Boolean> = _running.asStateFlow()

        /** Starts the foreground service. May throw (e.g. background start refused); callers catch. */
        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, OverlayService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, OverlayService::class.java))
        }
    }
}

package com.clipvault.capture

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipDescription
import android.content.Context
import android.os.Build
import android.util.Log
import android.view.WindowManager
import com.clipvault.data.clipboard.ClipboardWriter
import com.clipvault.data.repo.ClipRepository
import com.clipvault.data.settings.AppSettings
import com.clipvault.data.settings.SettingsRepository
import com.clipvault.di.ApplicationScope
import com.clipvault.domain.Clock
import com.clipvault.domain.ContentHasher
import com.clipvault.domain.SaveResult
import com.clipvault.util.canDrawOverlays
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

enum class CaptureTrigger { SIGNAL, MANUAL, APP_FOCUS, LISTENER }

sealed interface CaptureOutcome {
    data class Saved(val result: SaveResult) : CaptureOutcome
    data class Skipped(val reason: String) : CaptureOutcome
    data object ReadFailed : CaptureOutcome
}

/** Lets non-Hilt components (ClipReaderActivity) reach the singleton coordinator. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface CaptureEntryPoint {
    fun captureCoordinator(): CaptureCoordinator
}

/**
 * Single entry point for every clipboard capture: debounces copy signals, reads the clipboard
 * (focus trick, then activity fallback), filters, and saves via [ClipRepository.save].
 *
 * Privacy: clip contents are never logged; only SHA-256 hashes are retained in memory
 * (for duplicate suppression).
 */
@Singleton
class CaptureCoordinator @Inject constructor(
    @ApplicationContext private val appContext: Context,
    // Lazy: building the repository opens the SQLCipher DB and unwraps the Keystore key; keep
    // that off the main thread where the accessibility service / activity get injected.
    private val repositoryLazy: dagger.Lazy<ClipRepository>,
    private val settingsRepository: SettingsRepository,
    private val clock: Clock,
    @ApplicationScope private val scope: CoroutineScope,
) {

    private val ownPackage: String = appContext.packageName

    private val _lastForegroundPackage = MutableStateFlow<String?>(null)
    val lastForegroundPackage: StateFlow<String?> = _lastForegroundPackage.asStateFlow()

    private val _failureCount = MutableStateFlow(0)
    /** Consecutive reads where both the focus trick and the activity fallback failed. */
    val failureCount: StateFlow<Int> = _failureCount.asStateFlow()

    /** Latest settings for non-suspending decisions (signal gating). ingest() re-reads fresh. */
    private val settingsCache: StateFlow<AppSettings> = settingsRepository.settings
        .catch { emit(AppSettings()) }
        .stateIn(scope, SharingStarted.Eagerly, AppSettings())

    private val lock = Any()
    private val duplicates = RecentDuplicateFilter()
    private val readMutex = Mutex()

    // Debounce state (guarded by [lock]).
    private var pendingJob: Job? = null
    private var pendingSignal: CopySignal? = null
    private var pendingService: WeakReference<AccessibilityService>? = null
    private var lastWeakReadAt: Long = Long.MIN_VALUE / 2
    private var lastReadStartedAt: Long = Long.MIN_VALUE / 2

    // Activity fallback hand-off.
    private val fallbackIds = AtomicLong(0)
    private val pendingFallbacks = HashMap<Long, CompletableDeferred<ClipData?>>()

    fun setForegroundPackage(pkg: String?) {
        if (pkg == null || pkg == ownPackage) return
        _lastForegroundPackage.value = pkg
    }

    /**
     * Called by the accessibility service on the main thread for every copy signal.
     * Coalesces bursts within [DEBOUNCE_MS], rate-limits WEAK signals, and skips the read
     * entirely (no Android 12+ toast) when the result would be filtered out anyway.
     */
    fun onCopySignal(service: AccessibilityService, signal: CopySignal) {
        val settings = settingsCache.value
        if (signal.strength == SignalStrength.WEAK && !settings.aggressiveDetection) return
        if (signal.packageName == ownPackage) return
        val now = clock.elapsedRealtime()
        synchronized(lock) {
            // The System UI clipboard overlay usually follows a copy we already reacted to.
            if (signal.packageName == CopySignalDetector.SYSTEM_UI_PACKAGE &&
                now - lastReadStartedAt < SYSTEMUI_FOLLOWUP_SUPPRESS_MS
            ) return
            if (signal.strength == SignalStrength.WEAK && pendingSignal == null &&
                now - lastWeakReadAt < WEAK_RATE_LIMIT_MS
            ) return

            val previous = pendingSignal
            // Prefer the strongest (and most specific, i.e. non-systemui) signal of a burst.
            pendingSignal = when {
                previous == null -> signal
                previous.strength == SignalStrength.WEAK && signal.strength == SignalStrength.STRONG -> signal
                previous.strength == signal.strength &&
                    previous.packageName == CopySignalDetector.SYSTEM_UI_PACKAGE -> signal
                else -> previous
            }
            pendingService = WeakReference(service)
            pendingJob?.cancel()
            pendingJob = scope.launch {
                delay(DEBOUNCE_MS)
                val (sig, svc) = synchronized(lock) {
                    // Cancelled by a newer signal between delay() and here: leave its state alone.
                    if (!isActive) return@synchronized null to null
                    val s = pendingSignal
                    val v = pendingService?.get()
                    pendingSignal = null
                    pendingService = null
                    // Past the debounce phase: later signals must not cancel this in-flight read.
                    pendingJob = null
                    s to v
                }
                if (sig != null && svc != null) performSignalRead(svc, sig)
            }
        }
    }

    /** Called by the service when it is unbound/destroyed so no read uses a dead context. */
    fun onServiceDisconnected() {
        synchronized(lock) {
            pendingJob?.cancel()
            pendingJob = null
            pendingSignal = null
            pendingService = null
        }
    }

    private suspend fun performSignalRead(service: AccessibilityService, signal: CopySignal) {
        val source = resolveSource(signal.packageName)
        if (ClipFilter.preCheck(source, settingsCache.value, ownPackage) != null) return
        readMutex.withLock {
            val now = clock.elapsedRealtime()
            synchronized(lock) {
                lastReadStartedAt = now
                if (signal.strength == SignalStrength.WEAK) lastWeakReadAt = now
            }
            val clip = readWithFallback(
                context = service,
                windowType = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                sourcePackage = source,
                trigger = CaptureTrigger.SIGNAL,
            ) ?: return
            ingest(clip.data, source, CaptureTrigger.SIGNAL)
        }
    }

    /**
     * Manual capture used by the bubble long-press (fallback C) and by the panel. Works
     * without the accessibility service: uses a TYPE_APPLICATION_OVERLAY probe window when
     * overlay permission is granted, otherwise (or on timeout) the transparent activity.
     */
    suspend fun captureManually(context: Context): CaptureOutcome {
        val source = _lastForegroundPackage.value
        return readMutex.withLock {
            synchronized(lock) { lastReadStartedAt = clock.elapsedRealtime() }
            val windowType = if (safeCanDrawOverlays(context)) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                -1 // no overlay window possible; go straight to the activity fallback
            }
            val clip = readWithFallback(context, windowType, source, CaptureTrigger.MANUAL)
                ?: return@withLock CaptureOutcome.ReadFailed
            ingest(clip.data, source, CaptureTrigger.MANUAL)
        }
    }

    /** Boxed so that "read succeeded but clipboard empty" (data == null) differs from failure. */
    private class ReadClip(val data: ClipData?)

    private suspend fun readWithFallback(
        context: Context,
        windowType: Int,
        sourcePackage: String?,
        trigger: CaptureTrigger,
    ): ReadClip? {
        if (windowType != -1) {
            val first = try {
                ClipboardReader.readDetailed(context, windowType, READ_TIMEOUT_MS)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "focus read crashed: ${e.javaClass.simpleName}")
                ClipboardReader.ReadResult.Failed
            }
            if (first is ClipboardReader.ReadResult.Read) {
                _failureCount.value = 0
                return ReadClip(first.clip)
            }
        }
        // Fallback: transparent activity that reads once it has window focus.
        val fallback = readViaActivity(context, sourcePackage, trigger)
        if (fallback != null) {
            _failureCount.value = 0
            return fallback
        }
        _failureCount.update { it + 1 }
        Log.w(TAG, "clipboard read failed (trigger=$trigger)")
        return null
    }

    private suspend fun readViaActivity(
        context: Context,
        sourcePackage: String?,
        trigger: CaptureTrigger,
    ): ReadClip? {
        val id = fallbackIds.incrementAndGet()
        val deferred = CompletableDeferred<ClipData?>()
        synchronized(pendingFallbacks) { pendingFallbacks[id] = deferred }
        try {
            val started = try {
                context.startActivity(ClipReaderActivity.intent(context, id, sourcePackage, trigger))
                true
            } catch (e: RuntimeException) {
                // ActivityNotFound, background-start refusal, dead service context, ...
                Log.w(TAG, "reader activity not started: ${e.javaClass.simpleName}")
                false
            }
            if (!started) return null
            val delivered = withTimeoutOrNull(FALLBACK_TIMEOUT_MS) {
                ReadClip(deferred.await())
            }
            return delivered
        } finally {
            synchronized(pendingFallbacks) { pendingFallbacks.remove(id) }
        }
    }

    /**
     * Called by [ClipReaderActivity] with the clip it read (null when empty/denied).
     * Returns true when a waiting read consumed it; otherwise the caller should ingest itself.
     */
    internal fun deliverFallbackRead(requestId: Long, clip: ClipData?): Boolean {
        val deferred = synchronized(pendingFallbacks) { pendingFallbacks.remove(requestId) }
        return deferred?.complete(clip) == true
    }

    /** Launch [ingest] on the application scope (for callers that are about to finish). */
    fun ingestAsync(clip: ClipData?, sourcePackage: String?, trigger: CaptureTrigger) {
        scope.launch { ingest(clip, sourcePackage, trigger) }
    }

    /**
     * Filters [clip] and saves its text. Never throws (except cancellation) and never logs content.
     */
    suspend fun ingest(clip: ClipData?, sourcePackage: String?, trigger: CaptureTrigger): CaptureOutcome {
        val outcome = try {
            ingestInternal(clip, sourcePackage, trigger)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "ingest failed: ${e.javaClass.simpleName}")
            CaptureOutcome.Skipped(REASON_ERROR)
        }
        if (Log.isLoggable(TAG, Log.DEBUG)) {
            Log.d(TAG, "ingest trigger=$trigger outcome=${describe(outcome)}")
        }
        return outcome
    }

    private suspend fun ingestInternal(
        clip: ClipData?,
        sourcePackage: String?,
        trigger: CaptureTrigger,
    ): CaptureOutcome {
        if (clip == null || clip.itemCount == 0) return CaptureOutcome.Skipped(REASON_EMPTY)
        val description: ClipDescription? = clip.description
        if (description?.label?.toString() == ClipboardWriter.LABEL) {
            return CaptureOutcome.Skipped(REASON_SELF)
        }
        // Never coerceToText(): that could open URIs / content providers of other apps.
        val text = clip.getItemAt(0)?.text?.toString()
            ?: return CaptureOutcome.Skipped(REASON_NON_TEXT)

        val settings = settingsRepository.current()
        val decision = ClipFilter.evaluate(
            text = text,
            isSensitive = isSensitive(description),
            sourcePackage = sourcePackage,
            settings = settings,
            ownPackage = ownPackage,
        )
        if (decision is FilterDecision.Skip) return CaptureOutcome.Skipped(decision.reason.code)

        val hash = ContentHasher.sha256Hex(text)
        val now = clock.elapsedRealtime()
        val duplicate = synchronized(lock) { duplicates.isDuplicate(hash, trigger, now) }
        if (duplicate) return CaptureOutcome.Skipped(SkipReason.DUPLICATE.code)

        val repository = withContext(Dispatchers.IO) { repositoryLazy.get() }
        val result = repository.save(text, sourcePackage)
        if (result is SaveResult.Inserted || result is SaveResult.Moved) {
            synchronized(lock) { duplicates.record(hash, now) }
        }
        return CaptureOutcome.Saved(result)
    }

    private fun resolveSource(signalPackage: String?): String? =
        if (signalPackage == null || signalPackage == CopySignalDetector.SYSTEM_UI_PACKAGE) {
            _lastForegroundPackage.value
        } else {
            signalPackage
        }

    private fun safeCanDrawOverlays(context: Context): Boolean = try {
        canDrawOverlays(context)
    } catch (e: RuntimeException) {
        false
    }

    private fun describe(o: CaptureOutcome): String = when (o) {
        is CaptureOutcome.Saved -> "saved:${o.result.javaClass.simpleName}"
        is CaptureOutcome.Skipped -> "skipped:${o.reason}"
        CaptureOutcome.ReadFailed -> "read_failed"
    }

    companion object {
        private const val TAG = "CaptureCoordinator"

        const val DEBOUNCE_MS = 300L
        const val WEAK_RATE_LIMIT_MS = 2_000L
        const val SYSTEMUI_FOLLOWUP_SUPPRESS_MS = 1_500L
        const val READ_TIMEOUT_MS = 600L
        const val FALLBACK_TIMEOUT_MS = 2_500L

        const val REASON_EMPTY = "empty"
        const val REASON_SELF = "self"
        const val REASON_NON_TEXT = "non-text"
        const val REASON_ERROR = "error"

        /** Same string as ClipDescription.EXTRA_IS_SENSITIVE (API 33); some apps set it earlier. */
        private const val EXTRA_IS_SENSITIVE_KEY = "android.content.extra.IS_SENSITIVE"

        fun isSensitive(description: ClipDescription?): Boolean {
            val extras = description?.extras ?: return false
            val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ClipDescription.EXTRA_IS_SENSITIVE
            } else {
                EXTRA_IS_SENSITIVE_KEY
            }
            return try {
                extras.getBoolean(key, false)
            } catch (e: RuntimeException) {
                false
            }
        }
    }
}

/** Lets callers turn an outcome into a short user-facing message (bubble badge, toasts). */
fun CaptureOutcome.messageRes(): Int = when (this) {
    is CaptureOutcome.Saved -> when (result) {
        is SaveResult.Inserted, is SaveResult.Moved -> com.clipvault.R.string.capture_saved
        SaveResult.SkippedBlank -> com.clipvault.R.string.capture_nothing_to_save
        SaveResult.SkippedTooLarge -> com.clipvault.R.string.capture_skipped_too_large
    }
    is CaptureOutcome.Skipped -> when (reason) {
        SkipReason.SENSITIVE.code -> com.clipvault.R.string.capture_skipped_sensitive
        SkipReason.BLOCKLISTED.code -> com.clipvault.R.string.capture_skipped_blocklisted
        SkipReason.CAPTURE_DISABLED.code -> com.clipvault.R.string.capture_skipped_disabled
        SkipReason.TOO_LARGE.code -> com.clipvault.R.string.capture_skipped_too_large
        SkipReason.DUPLICATE.code, CaptureCoordinator.REASON_SELF -> com.clipvault.R.string.capture_already_saved
        else -> com.clipvault.R.string.capture_nothing_to_save
    }
    CaptureOutcome.ReadFailed -> com.clipvault.R.string.capture_read_failed
}

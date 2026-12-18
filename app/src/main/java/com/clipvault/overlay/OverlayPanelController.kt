package com.clipvault.overlay

import android.content.Context
import androidx.annotation.StringRes
import com.clipvault.auth.AuthManager
import com.clipvault.capture.CaptureCoordinator
import com.clipvault.capture.messageRes
import com.clipvault.data.clipboard.ClipboardWriter
import com.clipvault.data.repo.ClipRepository
import com.clipvault.data.settings.SettingsRepository
import com.clipvault.domain.Clip
import com.clipvault.domain.ClipType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class PanelUiState(
    val query: String = "",
    val typeFilter: ClipType? = null,
    val clips: List<Clip> = emptyList(),
    val masked: Boolean = true,
    val loaded: Boolean = false,
    @StringRes val message: Int? = null,
)

/**
 * State holder for the overlay panel. [scope] is the panel window's lifecycle scope (cancelled when
 * the panel is removed); [appScope] outlives it for work that must finish after the panel closes.
 * Database access happens only on Dispatchers.IO via the lazy repository.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
class OverlayPanelController(
    private val scope: CoroutineScope,
    private val appScope: CoroutineScope,
    private val context: Context,
    private val repositoryLazy: dagger.Lazy<ClipRepository>,
    settingsRepository: SettingsRepository,
    private val clipboardWriter: ClipboardWriter,
    private val captureCoordinator: CaptureCoordinator,
    private val authManager: AuthManager,
    private val onRequestClose: () -> Unit,
) {
    private val query = MutableStateFlow("")
    private val typeFilter = MutableStateFlow<ClipType?>(null)
    private val message = MutableStateFlow<Int?>(null)

    private val clips: StateFlow<List<Clip>?> = query
        .debounce { if (it.isEmpty()) 0L else 150L }
        .distinctUntilChanged()
        .flatMapLatest { q ->
            flow {
                // repositoryLazy.get() builds the SQLCipher DB: must not run on main.
                emitAll(repositoryLazy.get().observeClips(q))
            }.flowOn(Dispatchers.IO)
        }
        .map<List<Clip>, List<Clip>?> { it }
        .catch { emit(emptyList()) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    private val masked: StateFlow<Boolean> = settingsRepository.settings
        .map { it.maskPreviews }
        .distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, true)

    val state: StateFlow<PanelUiState> = combine(query, typeFilter, clips, masked, message) { q, f, list, m, msg ->
        PanelUiState(
            query = q,
            typeFilter = f,
            clips = list.orEmpty().filter { f == null || it.type == f },
            masked = m,
            loaded = list != null,
            message = msg,
        )
    }.stateIn(scope, SharingStarted.Eagerly, PanelUiState())

    fun setQuery(value: String) {
        query.value = value
        touch()
    }

    fun setTypeFilter(type: ClipType?) {
        typeFilter.value = type
        touch()
    }

    fun touch() = authManager.touch()

    /** Tap on a row: copy back to the clipboard, move it to the top, close the panel. */
    fun copyClip(clip: Clip) {
        authManager.touch()
        try {
            clipboardWriter.copy(clip.content, sensitive = clip.type == ClipType.OTP)
        } catch (e: RuntimeException) {
            showMessage(com.clipvault.R.string.capture_read_failed)
            return
        }
        val content = clip.content
        appScope.launch(Dispatchers.IO) {
            try {
                repositoryLazy.get().save(content, null) // existing hash -> moves to top
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // best effort
            }
        }
        onRequestClose()
    }

    fun togglePin(clip: Clip) {
        authManager.touch()
        scope.launch(Dispatchers.IO) {
            try {
                repositoryLazy.get().setPinned(clip.id, !clip.pinned)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // ignore; list re-emits current state
            }
        }
    }

    /** Manual capture of the current clipboard (works without the accessibility service). */
    fun captureNow() {
        authManager.touch()
        scope.launch {
            val outcome = try {
                captureCoordinator.captureManually(context)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            showMessage(outcome?.messageRes() ?: com.clipvault.R.string.capture_read_failed)
        }
    }

    private fun showMessage(@StringRes res: Int) {
        message.value = res
        scope.launch {
            delay(2500)
            if (message.value == res) message.value = null
        }
    }
}

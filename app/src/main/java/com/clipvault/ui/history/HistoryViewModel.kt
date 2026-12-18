package com.clipvault.ui.history

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipvault.auth.AuthManager
import com.clipvault.auth.AuthState
import com.clipvault.data.clipboard.ClipboardWriter
import com.clipvault.data.repo.ClipRepository
import com.clipvault.data.settings.AppSettings
import com.clipvault.data.settings.SettingsRepository
import com.clipvault.domain.Clip
import com.clipvault.domain.ClipType
import com.clipvault.overlay.OverlayService
import com.clipvault.ui.common.AppLabels
import com.clipvault.util.canDrawOverlays
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HistoryItem(val clip: Clip, val sourceLabel: String?)

data class HistoryUiState(
    val items: List<HistoryItem> = emptyList(),
    val query: String = "",
    val filter: ClipType? = null,
    val revealedIds: Set<Long> = emptySet(),
    val settings: AppSettings = AppSettings(),
    val loaded: Boolean = false,
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val repository: ClipRepository,
    private val settingsRepository: SettingsRepository,
    private val clipboardWriter: ClipboardWriter,
    private val authManager: AuthManager,
) : ViewModel() {

    private val labels = AppLabels(appContext)
    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow<ClipType?>(null)
    private val revealed = MutableStateFlow<Set<Long>>(emptySet())

    private val clips = query
        .debounce(150)
        .distinctUntilChanged()
        .flatMapLatest { repository.observeClips(it) }

    val uiState: StateFlow<HistoryUiState> = combine(
        clips,
        query,
        filter,
        revealed,
        settingsRepository.settings,
    ) { list, q, f, rev, settings ->
        HistoryUiState(
            items = list.filter { f == null || it.type == f }
                .map { HistoryItem(it, labels.labelFor(it.sourcePackage)) },
            query = q,
            filter = f,
            revealedIds = rev,
            settings = settings,
            loaded = true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryUiState())

    init {
        // Forget per-item reveals whenever the vault locks.
        viewModelScope.launch {
            authManager.state.collect { s ->
                if (s !is AuthState.Unlocked) revealed.value = emptySet()
            }
        }
    }

    fun onQueryChange(value: String) { query.value = value }

    fun onFilterChange(type: ClipType?) { filter.value = type }

    fun toggleReveal(id: Long) {
        revealed.update { if (id in it) it - id else it + id }
    }

    /** Copies the clip back to the system clipboard and moves it to the top. */
    fun copy(clip: Clip) {
        clipboardWriter.copy(clip.content, sensitive = clip.type == ClipType.OTP)
        viewModelScope.launch { repository.save(clip.content, null) }
    }

    fun togglePin(clip: Clip) {
        viewModelScope.launch { repository.setPinned(clip.id, !clip.pinned) }
    }

    fun delete(clip: Clip) {
        viewModelScope.launch { repository.delete(clip.id) }
    }

    fun setBubbleEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(bubbleEnabled = enabled) }
            if (enabled && canDrawOverlays(appContext)) {
                try {
                    OverlayService.start(appContext)
                } catch (e: Exception) {
                    // Foreground start may be refused; the bubble starts next time the service can.
                }
            }
        }
    }
}

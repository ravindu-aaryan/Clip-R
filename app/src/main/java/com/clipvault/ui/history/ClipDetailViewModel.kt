package com.clipvault.ui.history

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipvault.auth.AuthManager
import com.clipvault.auth.AuthState
import com.clipvault.data.clipboard.ClipboardWriter
import com.clipvault.data.repo.ClipRepository
import com.clipvault.data.settings.SettingsRepository
import com.clipvault.domain.Clip
import com.clipvault.domain.ClipType
import com.clipvault.ui.common.AppLabels
import com.clipvault.ui.navigation.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DetailUiState(
    val clip: Clip? = null,
    val sourceLabel: String? = null,
    val masked: Boolean = true,
    val revealed: Boolean = false,
    val loading: Boolean = true,
    val deleted: Boolean = false,
)

@HiltViewModel
class ClipDetailViewModel @Inject constructor(
    @ApplicationContext appContext: Context,
    savedStateHandle: SavedStateHandle,
    private val repository: ClipRepository,
    private val settingsRepository: SettingsRepository,
    private val clipboardWriter: ClipboardWriter,
    private val authManager: AuthManager,
) : ViewModel() {

    private val clipId: Long = savedStateHandle.get<String>(Routes.ARG_CLIP_ID)?.toLongOrNull() ?: -1L
    private val labels = AppLabels(appContext)
    private val _state = MutableStateFlow(DetailUiState())
    val state: StateFlow<DetailUiState> = _state.asStateFlow()

    init {
        reload()
        viewModelScope.launch {
            authManager.state.collect { s ->
                if (s !is AuthState.Unlocked) _state.value = _state.value.copy(revealed = false)
            }
        }
    }

    private fun reload() {
        viewModelScope.launch {
            val clip = repository.get(clipId)
            val masked = settingsRepository.current().maskPreviews
            _state.value = _state.value.copy(
                clip = clip,
                sourceLabel = labels.labelFor(clip?.sourcePackage),
                masked = masked,
                loading = false,
                deleted = clip == null,
            )
        }
    }

    fun toggleReveal() { _state.value = _state.value.copy(revealed = !_state.value.revealed) }

    fun copy() {
        val clip = _state.value.clip ?: return
        clipboardWriter.copy(clip.content, sensitive = clip.type == ClipType.OTP)
        viewModelScope.launch { repository.save(clip.content, null) }
    }

    fun togglePin() {
        val clip = _state.value.clip ?: return
        viewModelScope.launch {
            repository.setPinned(clip.id, !clip.pinned)
            reload()
        }
    }

    fun delete() {
        val clip = _state.value.clip ?: return
        viewModelScope.launch {
            repository.delete(clip.id)
            _state.value = _state.value.copy(deleted = true)
        }
    }
}

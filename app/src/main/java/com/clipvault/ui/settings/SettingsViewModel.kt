package com.clipvault.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipvault.data.repo.ClipRepository
import com.clipvault.data.settings.AppSettings
import com.clipvault.data.settings.SettingsRepository
import com.clipvault.overlay.OverlayService
import com.clipvault.util.canDrawOverlays
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val settingsRepository: SettingsRepository,
    private val repository: ClipRepository,
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    private fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settingsRepository.update(transform) }
    }

    fun setCaptureEnabled(v: Boolean) = update { it.copy(captureEnabled = v) }
    fun setMaxItems(v: Int) = update { it.copy(maxItems = v.coerceIn(AppSettings.MIN_ITEMS, AppSettings.MAX_ITEMS)) }
    fun setExpiryHours(v: Int) = update { it.copy(expiryHours = v) }
    fun setLockTimeoutSec(v: Int) = update { it.copy(lockTimeoutSec = v) }
    fun setMaskPreviews(v: Boolean) = update { it.copy(maskPreviews = v) }
    fun setAggressiveDetection(v: Boolean) = update { it.copy(aggressiveDetection = v) }

    fun setBubbleEnabled(v: Boolean) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(bubbleEnabled = v) }
            if (v && canDrawOverlays(appContext)) {
                try {
                    OverlayService.start(appContext)
                } catch (e: Exception) {
                    // Foreground start may be refused; ignored.
                }
            }
        }
    }

    fun clearUnpinned() {
        viewModelScope.launch { repository.clearUnpinned() }
    }

    fun clearAll() {
        viewModelScope.launch { repository.clearAll() }
    }
}

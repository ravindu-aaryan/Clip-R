package com.clipvault.ui.setup

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipvault.data.security.DbKeyManager
import com.clipvault.data.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.launch

@HiltViewModel
class SetupViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val dbKeyManager: DbKeyManager,
) : ViewModel() {

    /** True if the database key was lost and the vault was reset. */
    val keyResetHappened: Boolean get() = dbKeyManager.keyResetHappened

    /** Marks setup as done and calls [onDone] afterwards. */
    fun dismiss(onDone: () -> Unit) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(setupDismissed = true) }
            onDone()
        }
    }
}

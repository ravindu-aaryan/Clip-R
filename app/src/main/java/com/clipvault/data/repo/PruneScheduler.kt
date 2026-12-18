package com.clipvault.data.repo

import com.clipvault.data.settings.SettingsRepository
import com.clipvault.di.ApplicationScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Re-prunes on start, whenever maxItems/expiry change, and every 15 min (when expiry is on). */
@Singleton
class PruneScheduler @Inject constructor(
    private val repository: ClipRepository,
    private val settingsRepository: SettingsRepository,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private var started = false

    @Synchronized
    fun start() {
        if (started) return
        started = true
        scope.launch {
            settingsRepository.settings
                .map { it.maxItems to it.expiryHours }
                .distinctUntilChanged()
                .collect { runCatching { repository.prune() } }
        }
        scope.launch {
            while (true) {
                delay(INTERVAL_MS)
                if (settingsRepository.current().expiryHours > 0) {
                    runCatching { repository.prune() }
                }
            }
        }
    }

    private companion object {
        const val INTERVAL_MS = 15 * 60 * 1000L
    }
}

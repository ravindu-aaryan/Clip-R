package com.clipvault.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun current(): AppSettings
    suspend fun update(transform: (AppSettings) -> AppSettings)
}

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : SettingsRepository {

    override val settings: Flow<AppSettings> = dataStore.data
        .catch { e ->
            if (e is IOException) emit(emptyPreferences()) else throw e
        }
        .map { it.toSettings() }
        .distinctUntilChanged()

    override suspend fun current(): AppSettings = settings.first()

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        dataStore.edit { prefs ->
            val updated = transform(prefs.toSettings()).sanitized()
            prefs.write(updated)
        }
    }

    private fun AppSettings.sanitized(): AppSettings = copy(
        maxItems = maxItems.coerceIn(AppSettings.MIN_ITEMS, AppSettings.MAX_ITEMS),
        expiryHours = expiryHours.coerceAtLeast(0),
    )

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            captureEnabled = this[CAPTURE_ENABLED] ?: d.captureEnabled,
            maxItems = (this[MAX_ITEMS] ?: d.maxItems).coerceIn(AppSettings.MIN_ITEMS, AppSettings.MAX_ITEMS),
            expiryHours = this[EXPIRY_HOURS] ?: d.expiryHours,
            lockTimeoutSec = (this[LOCK_TIMEOUT_SEC] ?: d.lockTimeoutSec)
                .let { if (it in AppSettings.LOCK_TIMEOUTS_SEC) it else d.lockTimeoutSec },
            maskPreviews = this[MASK_PREVIEWS] ?: d.maskPreviews,
            aggressiveDetection = this[AGGRESSIVE] ?: d.aggressiveDetection,
            bubbleEnabled = this[BUBBLE_ENABLED] ?: d.bubbleEnabled,
            bubbleX = this[BUBBLE_X] ?: d.bubbleX,
            bubbleY = this[BUBBLE_Y] ?: d.bubbleY,
            blocklist = this[BLOCKLIST] ?: d.blocklist,
            setupDismissed = this[SETUP_DISMISSED] ?: d.setupDismissed,
        )
    }

    private fun MutablePreferences.write(s: AppSettings) {
        this[CAPTURE_ENABLED] = s.captureEnabled
        this[MAX_ITEMS] = s.maxItems
        this[EXPIRY_HOURS] = s.expiryHours
        this[LOCK_TIMEOUT_SEC] = s.lockTimeoutSec
        this[MASK_PREVIEWS] = s.maskPreviews
        this[AGGRESSIVE] = s.aggressiveDetection
        this[BUBBLE_ENABLED] = s.bubbleEnabled
        this[BUBBLE_X] = s.bubbleX
        this[BUBBLE_Y] = s.bubbleY
        this[BLOCKLIST] = s.blocklist
        this[SETUP_DISMISSED] = s.setupDismissed
    }

    private companion object {
        val CAPTURE_ENABLED = booleanPreferencesKey("capture_enabled")
        val MAX_ITEMS = intPreferencesKey("max_items")
        val EXPIRY_HOURS = intPreferencesKey("expiry_hours")
        val LOCK_TIMEOUT_SEC = intPreferencesKey("lock_timeout_sec")
        val MASK_PREVIEWS = booleanPreferencesKey("mask_previews")
        val AGGRESSIVE = booleanPreferencesKey("aggressive_detection")
        val BUBBLE_ENABLED = booleanPreferencesKey("bubble_enabled")
        val BUBBLE_X = intPreferencesKey("bubble_x")
        val BUBBLE_Y = intPreferencesKey("bubble_y")
        val BLOCKLIST = stringSetPreferencesKey("blocklist")
        val SETUP_DISMISSED = booleanPreferencesKey("setup_dismissed")
    }
}

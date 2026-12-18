package com.clipvault.ui.blocklist

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.clipvault.data.settings.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class AppEntry(val packageName: String, val label: String)

data class BlocklistUiState(
    val apps: List<AppEntry> = emptyList(),
    val blocked: Set<String> = emptySet(),
    val query: String = "",
    val loading: Boolean = true,
)

@HiltViewModel
class BlocklistViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val allApps = MutableStateFlow<List<AppEntry>?>(null)
    private val query = MutableStateFlow("")

    val uiState: StateFlow<BlocklistUiState> = combine(
        allApps,
        settingsRepository.settings,
        query,
    ) { apps, settings, q ->
        val blocked = settings.blocklist
        val filtered = (apps ?: emptyList())
            .filter {
                q.isBlank() ||
                    it.label.contains(q, ignoreCase = true) ||
                    it.packageName.contains(q, ignoreCase = true)
            }
        // Blocked apps first, then alphabetical.
        val sorted = filtered.sortedWith(
            compareByDescending<AppEntry> { it.packageName in blocked }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.label },
        )
        // Also surface blocked packages that are not launcher apps / not installed anymore.
        val extra = blocked
            .filter { pkg -> apps != null && apps.none { it.packageName == pkg } }
            .filter { q.isBlank() || it.contains(q, ignoreCase = true) }
            .map { AppEntry(it, it) }
        BlocklistUiState(
            apps = extra + sorted,
            blocked = blocked,
            query = q,
            loading = apps == null,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BlocklistUiState())

    init {
        viewModelScope.launch { allApps.value = withContext(Dispatchers.IO) { loadLauncherApps() } }
    }

    fun onQueryChange(value: String) { query.value = value }

    fun setBlocked(pkg: String, blocked: Boolean) {
        viewModelScope.launch {
            settingsRepository.update {
                it.copy(blocklist = if (blocked) it.blocklist + pkg else it.blocklist - pkg)
            }
        }
    }

    private fun loadLauncherApps(): List<AppEntry> {
        val pm = appContext.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved: List<ResolveInfo> = if (Build.VERSION.SDK_INT >= 33) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, 0)
        }
        return resolved
            .map { AppEntry(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .filter { it.packageName != appContext.packageName }
            .distinctBy { it.packageName }
    }
}

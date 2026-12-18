package com.clipvault.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.toggleable
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.clipvault.R
import com.clipvault.data.settings.AppSettings
import kotlin.math.roundToInt

private val EXPIRY_OPTIONS = listOf(0, 1, 6, 24, 72, 168)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenBlocklist: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmClearUnpinned by remember { mutableStateOf(false) }
    var confirmClearAll by remember { mutableStateOf(false) }

    // Local slider value so dragging does not write on every frame.
    var sliderValue by remember { mutableFloatStateOf(settings.maxItems.toFloat()) }
    LaunchedEffect(settings.maxItems) { sliderValue = settings.maxItems.toFloat() }

    val versionName = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SectionHeader(R.string.settings_section_capture)
            SwitchRow(
                title = stringResource(R.string.setting_capture),
                subtitle = stringResource(R.string.setting_capture_desc),
                checked = settings.captureEnabled,
                onCheckedChange = viewModel::setCaptureEnabled,
            )
            SwitchRow(
                title = stringResource(R.string.setting_aggressive),
                subtitle = stringResource(R.string.setting_aggressive_desc),
                checked = settings.aggressiveDetection,
                onCheckedChange = viewModel::setAggressiveDetection,
            )
            TextButton(onClick = onOpenBlocklist, modifier = Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.setting_blocklist, settings.blocklist.size),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            HorizontalDivider()
            SectionHeader(R.string.settings_section_storage)
            Text(
                stringResource(R.string.setting_max_items, sliderValue.roundToInt()),
                style = MaterialTheme.typography.titleMedium,
            )
            val sliderDesc = stringResource(R.string.cd_max_items_slider)
            Slider(
                value = sliderValue,
                onValueChange = { sliderValue = it },
                onValueChangeFinished = { viewModel.setMaxItems(sliderValue.roundToInt()) },
                valueRange = AppSettings.MIN_ITEMS.toFloat()..AppSettings.MAX_ITEMS.toFloat(),
                steps = (AppSettings.MAX_ITEMS - AppSettings.MIN_ITEMS) / 10 - 1,
                modifier = Modifier.semantics { contentDescription = sliderDesc },
            )
            Text(stringResource(R.string.setting_expiry), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val options = if (settings.expiryHours in EXPIRY_OPTIONS) EXPIRY_OPTIONS
                else (EXPIRY_OPTIONS + settings.expiryHours).sorted()
                options.forEach { h ->
                    FilterChip(
                        selected = settings.expiryHours == h,
                        onClick = { viewModel.setExpiryHours(h) },
                        label = {
                            Text(
                                if (h == 0) stringResource(R.string.expiry_off)
                                else stringResource(R.string.expiry_hours, h),
                            )
                        },
                    )
                }
            }

            HorizontalDivider()
            SectionHeader(R.string.settings_section_privacy)
            SwitchRow(
                title = stringResource(R.string.setting_mask),
                subtitle = stringResource(R.string.setting_mask_desc),
                checked = settings.maskPreviews,
                onCheckedChange = viewModel::setMaskPreviews,
            )
            Text(stringResource(R.string.setting_lock_timeout), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val options = if (settings.lockTimeoutSec in AppSettings.LOCK_TIMEOUTS_SEC) {
                    AppSettings.LOCK_TIMEOUTS_SEC
                } else {
                    (AppSettings.LOCK_TIMEOUTS_SEC + settings.lockTimeoutSec).sorted()
                }
                options.forEach { s ->
                    FilterChip(
                        selected = settings.lockTimeoutSec == s,
                        onClick = { viewModel.setLockTimeoutSec(s) },
                        label = { Text(stringResource(R.string.timeout_seconds, s)) },
                    )
                }
            }

            HorizontalDivider()
            SectionHeader(R.string.settings_section_bubble)
            SwitchRow(
                title = stringResource(R.string.setting_bubble),
                subtitle = stringResource(R.string.setting_bubble_desc),
                checked = settings.bubbleEnabled,
                onCheckedChange = viewModel::setBubbleEnabled,
            )

            HorizontalDivider()
            SectionHeader(R.string.settings_section_data)
            OutlinedButton(onClick = { confirmClearUnpinned = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.action_clear_unpinned))
            }
            OutlinedButton(onClick = { confirmClearAll = true }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.action_clear_all))
            }
            Text(
                text = stringResource(R.string.settings_version, versionName),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp),
            )
        }
    }

    if (confirmClearUnpinned) {
        ConfirmDialog(
            title = stringResource(R.string.clear_unpinned_title),
            body = stringResource(R.string.clear_unpinned_body),
            confirmLabel = stringResource(R.string.action_clear_unpinned),
            onConfirm = { confirmClearUnpinned = false; viewModel.clearUnpinned() },
            onDismiss = { confirmClearUnpinned = false },
        )
    }
    if (confirmClearAll) {
        ConfirmDialog(
            title = stringResource(R.string.clear_all_title),
            body = stringResource(R.string.clear_all_body),
            confirmLabel = stringResource(R.string.action_clear_all),
            onConfirm = { confirmClearAll = false; viewModel.clearAll() },
            onDismiss = { confirmClearAll = false },
        )
    }
}

@Composable
private fun SectionHeader(titleRes: Int) {
    Text(
        text = stringResource(titleRes),
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp),
    )
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = null, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun ConfirmDialog(
    title: String,
    body: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}

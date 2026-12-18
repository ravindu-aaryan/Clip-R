package com.clipvault.overlay

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.clipvault.R
import com.clipvault.ui.common.AppLabels
import com.clipvault.ui.history.ClipListItem
import com.clipvault.ui.history.ClipTypeFilterRow
import com.clipvault.ui.history.PinToggleButton
import com.clipvault.ui.theme.ClipVaultTheme

/** Compact panel: header, search, type filter, clip rows. Shown only while the vault is unlocked. */
@Composable
fun PanelContent(
    controller: OverlayPanelController,
    onClose: () -> Unit,
    onOpenApp: () -> Unit,
) {
    ClipVaultTheme {
        val state by controller.state.collectAsState()
        val context = LocalContext.current
        val labels = remember { AppLabels(context) }
        val now = remember(state.clips) { System.currentTimeMillis() }

        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            shadowElevation = 8.dp,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent(PointerEventPass.Initial)
                            controller.touch()
                        }
                    }
                },
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.overlay_panel_title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = controller::captureNow) {
                        Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.overlay_capture_cd))
                    }
                    IconButton(onClick = onClose) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.overlay_close_cd))
                    }
                }
                OutlinedTextField(
                    value = state.query,
                    onValueChange = controller::setQuery,
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.overlay_search_hint)) },
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
                ClipTypeFilterRow(
                    selected = state.typeFilter,
                    onSelected = controller::setTypeFilter,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
                state.message?.let {
                    Text(
                        text = stringResource(it),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (state.loaded && state.clips.isEmpty()) {
                        Text(
                            text = stringResource(
                                if (state.query.isEmpty() && state.typeFilter == null) {
                                    R.string.overlay_empty
                                } else {
                                    R.string.overlay_empty_filtered
                                },
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(0.dp),
                        ) {
                            items(state.clips, key = { it.id }) { clip ->
                                ClipListItem(
                                    clip = clip,
                                    masked = state.masked,
                                    sourceLabel = labels.labelFor(clip.sourcePackage),
                                    nowMillis = now,
                                    onClick = { controller.copyClip(clip) },
                                    compact = true,
                                    trailingContent = {
                                        PinToggleButton(
                                            pinned = clip.pinned,
                                            onToggle = { controller.togglePin(clip) },
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onOpenApp) { Text(stringResource(R.string.overlay_open_app)) }
                }
            }
        }
    }
}

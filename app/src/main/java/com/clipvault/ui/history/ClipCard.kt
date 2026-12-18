package com.clipvault.ui.history

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.clipvault.R
import com.clipvault.domain.Clip
import com.clipvault.domain.ClipType
import com.clipvault.domain.Masking
import com.clipvault.ui.common.clipTypeIcon
import com.clipvault.ui.common.clipTypeLabelRes

/** Short relative time such as "5 minutes ago". */
fun formatRelativeTime(thenMillis: Long, nowMillis: Long): String =
    DateUtils.getRelativeTimeSpanString(
        thenMillis,
        nowMillis,
        DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE,
    ).toString()

/**
 * Reusable clip row (also used by the overlay panel).
 *
 * @param masked true to show the masked preview ([Masking.preview] with masked=true).
 * @param trailingContent optional slot shown at the end of the row (e.g. a pin button or menu).
 * @param compact smaller padding and 1-line preview for the overlay panel.
 */
@Composable
fun ClipListItem(
    clip: Clip,
    masked: Boolean,
    sourceLabel: String?,
    nowMillis: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val typeLabel = stringResource(clipTypeLabelRes(clip.type))
    val preview = Masking.preview(clip.content, clip.type, masked)
    val whenText = formatRelativeTime(clip.lastCopiedAt, nowMillis)
    val pinnedText = if (clip.pinned) stringResource(R.string.cd_pinned) else ""
    val summary = if (masked) {
        stringResource(R.string.cd_clip_masked, typeLabel, whenText, pinnedText)
    } else {
        stringResource(R.string.cd_clip_revealed, typeLabel, preview, whenText, pinnedText)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.action_copy), onClick = onClick)
            .padding(horizontal = 16.dp, vertical = if (compact) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .semantics(mergeDescendants = true) { contentDescription = summary },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 36.dp else 44.dp)
                    .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = clipTypeIcon(clip.type),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(if (compact) 18.dp else 22.dp),
                )
            }
            Column(modifier = Modifier.padding(start = 12.dp)) {
                Text(
                    text = preview,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = listOfNotNull(whenText, sourceLabel).joinToString(" \u00B7 ")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (clip.pinned) {
                        Icon(
                            imageVector = Icons.Filled.Star,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Box(modifier = Modifier.width(4.dp))
                    }
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (trailingContent != null) trailingContent()
    }
}

/** Pin/unpin star button; reusable in the overlay panel. */
@Composable
fun PinToggleButton(pinned: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onToggle, modifier = modifier) {
        Icon(
            imageVector = if (pinned) Icons.Filled.Star else Icons.Outlined.Star,
            contentDescription = stringResource(if (pinned) R.string.action_unpin else R.string.action_pin),
            tint = if (pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** History-screen card: [ClipListItem] plus an overflow menu (pin, reveal, details, delete). */
@Composable
fun ClipCard(
    clip: Clip,
    masked: Boolean,
    revealed: Boolean,
    sourceLabel: String?,
    nowMillis: Long,
    onClick: () -> Unit,
    onTogglePin: () -> Unit,
    onToggleReveal: () -> Unit,
    onOpenDetail: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        ClipListItem(
            clip = clip,
            masked = masked && !revealed,
            sourceLabel = sourceLabel,
            nowMillis = nowMillis,
            onClick = onClick,
            trailingContent = {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.cd_more_actions),
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = {
                                Text(stringResource(if (clip.pinned) R.string.action_unpin else R.string.action_pin))
                            },
                            onClick = { menuOpen = false; onTogglePin() },
                        )
                        if (masked) {
                            DropdownMenuItem(
                                text = {
                                    Text(stringResource(if (revealed) R.string.action_hide else R.string.action_reveal))
                                },
                                onClick = { menuOpen = false; onToggleReveal() },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_details)) },
                            onClick = { menuOpen = false; onOpenDetail() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_delete)) },
                            onClick = { menuOpen = false; onDelete() },
                        )
                    }
                }
            },
        )
    }
}

/** Row of type filter chips: All, URL, Email, Phone, OTP, Text. null = All. Reusable in the overlay. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClipTypeFilterRow(
    selected: ClipType?,
    onSelected: (ClipType?) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = selected == null,
            onClick = { onSelected(null) },
            label = { Text(stringResource(R.string.filter_all)) },
        )
        listOf(ClipType.URL, ClipType.EMAIL, ClipType.PHONE, ClipType.OTP, ClipType.TEXT).forEach { t ->
            FilterChip(
                selected = selected == t,
                onClick = { onSelected(if (selected == t) null else t) },
                label = { Text(stringResource(clipTypeLabelRes(t))) },
            )
        }
    }
}

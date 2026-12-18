package com.clipvault.overlay

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.clipvault.R
import com.clipvault.ui.theme.ClipMotion
import com.clipvault.ui.theme.ClipVaultTheme

enum class BubbleFeedback { NONE, SAVED, FAILED }

/**
 * The floating bubble. Tap and long-press are handled here; dragging is handled by
 * [OverlayRootView] with raw screen coordinates.
 */
@Composable
fun BubbleContent(
    feedback: BubbleFeedback,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
) {
    ClipVaultTheme {
        val haptic = LocalHapticFeedback.current
        val scale by animateFloatAsState(
            targetValue = if (feedback == BubbleFeedback.NONE) 1f else 1.15f,
            animationSpec = ClipMotion.spatial(),
            label = "bubbleScale",
        )
        val description = stringResource(R.string.overlay_bubble_cd)
        val captureLabel = stringResource(R.string.overlay_bubble_capture_label)
        val longPress = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onLongPress()
        }
        Box(
            modifier = Modifier
                .size(OverlayWindows.BUBBLE_SIZE_DP.dp)
                .padding(6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = CircleShape,
                color = when (feedback) {
                    BubbleFeedback.FAILED -> MaterialTheme.colorScheme.errorContainer
                    else -> MaterialTheme.colorScheme.primaryContainer
                },
                shadowElevation = 6.dp,
                modifier = Modifier
                    .size(48.dp)
                    .scale(scale)
                    .semantics {
                        role = Role.Button
                        contentDescription = description
                        onClick { onTap(); true }
                        onLongClick(label = captureLabel) { longPress(); true }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { onTap() },
                            onLongPress = { longPress() },
                        )
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    when (feedback) {
                        BubbleFeedback.SAVED -> Icon(
                            Icons.Filled.Check, contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(24.dp),
                        )
                        BubbleFeedback.FAILED -> Icon(
                            Icons.Filled.Warning, contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(24.dp),
                        )
                        BubbleFeedback.NONE -> Icon(
                            painterResource(R.drawable.ic_bubble), contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
            }
        }
    }
}

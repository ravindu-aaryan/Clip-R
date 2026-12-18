package com.clipvault.ui.setup

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.clipvault.R
import com.clipvault.util.canDrawOverlays
import com.clipvault.util.isAccessibilityServiceEnabled
import com.clipvault.util.isDeviceSecure
import com.clipvault.util.notificationsGranted

private fun Context.safeStart(intent: Intent) {
    try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        try {
            startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            // Nothing else we can do.
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(
    onContinue: () -> Unit,
    viewModel: SetupViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Bumped on every ON_RESUME so statuses are re-read after returning from system settings.
    var refreshTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val a11yOk = remember(refreshTick) { isAccessibilityServiceEnabled(context) }
    val overlayOk = remember(refreshTick) { canDrawOverlays(context) }
    val notifOk = remember(refreshTick) { notificationsGranted(context) }
    val lockOk = remember(refreshTick) { isDeviceSecure(context) }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshTick++
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.setup_title)) }) },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.setup_intro),
                style = MaterialTheme.typography.bodyLarge,
            )
            if (viewModel.keyResetHappened) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Text(
                        stringResource(R.string.setup_key_reset),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }

            SetupCard(
                title = stringResource(R.string.setup_a11y_title),
                body = stringResource(R.string.setup_a11y_body),
                done = a11yOk,
            ) {
                OutlinedButton(onClick = {
                    context.safeStart(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }) { Text(stringResource(R.string.setup_open_a11y)) }
                if (Build.VERSION.SDK_INT >= 33) {
                    OutlinedButton(onClick = {
                        context.safeStart(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}"),
                            ),
                        )
                    }) { Text(stringResource(R.string.setup_open_app_info)) }
                }
            }

            SetupCard(
                title = stringResource(R.string.setup_overlay_title),
                body = stringResource(R.string.setup_overlay_body),
                done = overlayOk,
            ) {
                OutlinedButton(onClick = {
                    context.safeStart(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:${context.packageName}"),
                        ),
                    )
                }) { Text(stringResource(R.string.setup_grant)) }
            }

            SetupCard(
                title = stringResource(R.string.setup_notif_title),
                body = stringResource(R.string.setup_notif_body),
                done = notifOk,
            ) {
                OutlinedButton(onClick = {
                    if (Build.VERSION.SDK_INT >= 33) {
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }) { Text(stringResource(R.string.setup_grant)) }
            }

            SetupCard(
                title = stringResource(R.string.setup_lock_title),
                body = stringResource(R.string.setup_lock_body),
                done = lockOk,
            ) {
                OutlinedButton(onClick = {
                    context.safeStart(Intent(Settings.ACTION_SECURITY_SETTINGS))
                }) { Text(stringResource(R.string.setup_open_security)) }
            }

            SetupCard(
                title = stringResource(R.string.setup_battery_title),
                body = stringResource(R.string.setup_battery_body),
                done = null,
            ) {
                OutlinedButton(onClick = {
                    context.safeStart(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }) { Text(stringResource(R.string.setup_open_battery)) }
            }

            Button(
                onClick = { viewModel.dismiss(onContinue) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.setup_continue)) }
        }
    }
}

/** [done] = null means "no status available" (informational card). */
@Composable
private fun SetupCard(
    title: String,
    body: String,
    done: Boolean?,
    actions: @Composable () -> Unit,
) {
    val statusText = when (done) {
        true -> stringResource(R.string.setup_status_done)
        false -> stringResource(R.string.setup_status_todo)
        null -> ""
    }
    val summary = if (statusText.isEmpty()) title else "$title, $statusText"
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) { contentDescription = summary },
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (done != null) {
                    Text(
                        statusText,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            }
            Text(body, style = MaterialTheme.typography.bodyMedium)
            if (done != true) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { actions() }
            }
        }
    }
}

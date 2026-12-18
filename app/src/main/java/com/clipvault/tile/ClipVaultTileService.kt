package com.clipvault.tile

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.clipvault.MainActivity
import com.clipvault.R
import com.clipvault.data.settings.SettingsRepository
import com.clipvault.di.ApplicationScope
import com.clipvault.overlay.OverlayService
import com.clipvault.util.canDrawOverlays
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Quick Settings tile that toggles the floating clipboard bubble.
 *
 * If the overlay permission is missing, or the overlay service cannot be started
 * from the background, the tile opens MainActivity instead. MainActivity hosts
 * ClipVaultRoot, so the vault stays behind the lock gate in every case.
 */
@AndroidEntryPoint
class ClipVaultTileService : TileService() {

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    @field:ApplicationScope
    lateinit var appScope: CoroutineScope

    override fun onStartListening() {
        super.onStartListening()
        refreshTile(if (OverlayService.running.value) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE)
    }

    override fun onClick() {
        super.onClick()

        if (!canDrawOverlays(this)) {
            Toast.makeText(this, R.string.tile_overlay_needed, Toast.LENGTH_LONG).show()
            openApp()
            return
        }

        if (OverlayService.running.value) {
            OverlayService.stop(this)
            refreshTile(Tile.STATE_INACTIVE)
            setBubbleEnabled(false)
            return
        }

        try {
            OverlayService.start(this)
        } catch (e: Exception) {
            // Background FGS start can be refused on Android 15+ when no overlay is visible.
            openApp()
            return
        }
        refreshTile(Tile.STATE_ACTIVE)
        setBubbleEnabled(true)
    }

    private fun refreshTile(state: Int) {
        qsTile?.apply {
            this.state = state
            updateTile()
        }
    }

    private fun setBubbleEnabled(enabled: Boolean) {
        appScope.launch {
            settingsRepository.update { it.copy(bubbleEnabled = enabled) }
        }
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14+: startActivityAndCollapse(Intent) throws, a PendingIntent is required.
            val pending = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            startActivityAndCollapse(pending)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}

/*
 * Stays in com.example.service on purpose: the system stores added Quick Settings tiles by
 * component name, and renaming the class would remove the tile for every existing user.
 * The rest of the app lives in ru.redpillcloud.redshift.
 */
package com.example.service

import ru.redpillcloud.redshift.service.RedShiftVpnService
import ru.redpillcloud.redshift.model.ConnectionState
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import ru.redpillcloud.redshift.MainActivity
import ru.redpillcloud.redshift.ui.RedShiftState

/**
 * Quick Settings tile that toggles the VPN from the notification shade.
 *
 * Every action goes through RedShiftState (the same path as the main screen), so the app
 * UI, timer, sing-box and the service stay in sync. RedShiftState also asks the system to
 * refresh this tile on each state change (see ShadeControls.requestTileUpdate).
 */
class RedShiftTileService : TileService() {

    companion object {
        const val EXTRA_TOGGLE_FROM_TILE = "extra_toggle_from_tile"
        const val ACTION_TOGGLE_VPN = "ru.redpillcloud.redshift.action.TOGGLE_VPN"
    }

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated") // Pre-34 branch only.
    override fun onClick() {
        super.onClick()
        val live = RedShiftVpnService.tunReady ||
            (RedShiftState.isInitialized && RedShiftState.connectionState != ConnectionState.DISCONNECTED)
        if (live) {
            // Live (or connecting) tunnel -> disconnect straight from the tile.
            if (RedShiftState.isInitialized) {
                RedShiftState.disconnectFromSystem()
            } else {
                runCatching {
                    startService(Intent(this, RedShiftVpnService::class.java).setAction(RedShiftVpnService.ACTION_DISCONNECT))
                }
            }
            updateTile()
            return
        }
        if (RedShiftState.canConnectInBackground(this)) {
            // App state is alive and VPN consent was granted: connect to the current
            // server without opening the app.
            RedShiftState.connectFromSystem()
            updateTile()
            return
        }
        // Otherwise open the app and start the VPN there (VpnService consent and the full
        // sing-box setup need the app's state).
        val launch = Intent(this, MainActivity::class.java).apply {
            action = ACTION_TOGGLE_VPN
            putExtra(EXTRA_TOGGLE_FROM_TILE, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        if (Build.VERSION.SDK_INT >= 34) {
            // Android 14+: activities must be launched from a tile via a PendingIntent.
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(launch)
        }
    }

    /** Keeps the tile visuals in sync with the real tunnel state. */
    fun updateTile() {
        val tile = qsTile ?: return
        val state = if (RedShiftState.isInitialized) RedShiftState.connectionState else null
        tile.state = when {
            RedShiftVpnService.tunReady || state == ConnectionState.CONNECTED -> Tile.STATE_ACTIVE
            state == ConnectionState.CONNECTING -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.label = when {
            state == ConnectionState.CONNECTING -> "RedShift…"
            tile.state == Tile.STATE_ACTIVE -> "RedShift: ON"
            else -> "RedShift"
        }
        tile.updateTile()
    }
}

package ru.redpillcloud.redshift.service

import com.example.service.RedShiftTileService
import ru.redpillcloud.redshift.model.ConnectionState
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.TileService
import ru.redpillcloud.redshift.MainActivity
import ru.redpillcloud.redshift.R
import ru.redpillcloud.redshift.ui.t

/**
 * Connect / disconnect controls in the notification shade.
 *
 *  * While the tunnel is up, the foreground VPN notification carries a "Disconnect" button
 *    ([disconnectAction]) and opens the app on tap ([openAppIntent]).
 *  * After the user disconnected from that button, a dismissible "Disconnected" notification
 *    with a "Connect" button for the same server stays in the shade, so the tunnel can be
 *    brought back without opening the app.
 *
 * Both buttons go through [ShadeActionReceiver] -> RedShiftState, i.e. the same connect /
 * disconnect path as the main screen, so UI state, timer, sing-box and the service never
 * diverge. When the app process is gone (state not initialised) or VPN consent is missing,
 * "Connect" falls back to opening the app with the existing tile toggle intent.
 */
object ShadeControls {
    const val ACTION_SHADE_DISCONNECT = "ru.redpillcloud.redshift.action.SHADE_DISCONNECT"
    const val ACTION_SHADE_CONNECT = "ru.redpillcloud.redshift.action.SHADE_CONNECT"

    private const val CHANNEL_ID = "redshift_shade"
    const val DISCONNECTED_NOTIFICATION_ID = 2

    private const val RC_OPEN_APP = 100
    private const val RC_DISCONNECT = 101
    private const val RC_CONNECT = 102
    private const val RC_CONNECT_VIA_APP = 103

    /** Set when the user pressed "Disconnect" in the shade; cleared on the next connect. */
    @Volatile
    var disconnectedFromShade = false

    private val immutable: Int
        get() = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

    fun openAppIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(ctx, RC_OPEN_APP, intent, immutable)
    }

    /** Opens the app and starts the connect sequence there (same intent as the QS tile). */
    fun connectViaAppIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            action = RedShiftTileService.ACTION_TOGGLE_VPN
            putExtra(RedShiftTileService.EXTRA_TOGGLE_FROM_TILE, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(ctx, RC_CONNECT_VIA_APP, intent, immutable)
    }

    private fun receiverIntent(ctx: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(ctx, ShadeActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(ctx, requestCode, intent, immutable)
    }

    fun disconnectAction(ctx: Context): Notification.Action =
        Notification.Action.Builder(
            Icon.createWithResource(ctx, R.drawable.ic_redshift_tile),
            t("disconnect"),
            receiverIntent(ctx, ACTION_SHADE_DISCONNECT, RC_DISCONNECT)
        ).build()

    private fun connectAction(ctx: Context, inBackground: Boolean): Notification.Action =
        Notification.Action.Builder(
            Icon.createWithResource(ctx, R.drawable.ic_redshift_tile),
            t("connect"),
            if (inBackground) receiverIntent(ctx, ACTION_SHADE_CONNECT, RC_CONNECT) else connectViaAppIntent(ctx)
        ).build()

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(CHANNEL_ID, "RedShift", NotificationManager.IMPORTANCE_LOW)
        channel.setShowBadge(false)
        channel.description = "Connect / disconnect from the notification shade"
        nm.createNotificationChannel(channel)
    }

    /**
     * Posts the dismissible "Disconnected · <server>" notification with a "Connect" button.
     * [canConnectInBackground] picks a background connect (receiver) or the open-app fallback.
     */
    fun showDisconnected(ctx: Context, serverLabel: String, canConnectInBackground: Boolean) {
        runCatching {
            ensureChannel(ctx)
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(ctx, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(ctx)
            }
            val text = if (serverLabel.isBlank()) t("disconnected") else "${t("disconnected")} · $serverLabel"
            val notification = builder
                .setContentTitle("RedShift VPN")
                .setContentText(text)
                .setSmallIcon(R.drawable.ic_redshift_tile)
                .setContentIntent(openAppIntent(ctx))
                .setOngoing(false)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .addAction(connectAction(ctx, canConnectInBackground))
                .build()
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(DISCONNECTED_NOTIFICATION_ID, notification)
        }.onFailure { DiagLog.d("ShadeControls", "showDisconnected failed: ${it.message}") }
    }

    fun cancelDisconnected(ctx: Context) {
        runCatching {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(DISCONNECTED_NOTIFICATION_ID)
        }
    }

    /** Asks the system to rebind the QS tile so it re-reads the current state. */
    fun requestTileUpdate(ctx: Context) {
        runCatching {
            TileService.requestListeningState(ctx, ComponentName(ctx, RedShiftTileService::class.java))
        }
    }

    /**
     * Single hook for every connection state change (called from RedShiftState).
     * Keeps the tile and the "Disconnected" notification consistent with the real state.
     */
    fun onConnectionStateChanged(
        ctx: Context,
        state: ConnectionState,
        serverLabel: String,
        notificationsEnabled: Boolean,
        canConnectInBackground: Boolean
    ) {
        when (state) {
            ConnectionState.CONNECTING, ConnectionState.CONNECTED -> {
                disconnectedFromShade = false
                cancelDisconnected(ctx)
            }
            ConnectionState.DISCONNECTED -> {
                if (disconnectedFromShade && notificationsEnabled) {
                    showDisconnected(ctx, serverLabel, canConnectInBackground)
                }
            }
        }
        requestTileUpdate(ctx)
    }
}

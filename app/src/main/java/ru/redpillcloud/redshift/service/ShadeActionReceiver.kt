package ru.redpillcloud.redshift.service

import com.example.service.RedShiftTileService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import ru.redpillcloud.redshift.MainActivity
import ru.redpillcloud.redshift.ui.RedShiftState

/**
 * Handles the "Disconnect" / "Connect" buttons of the shade notifications.
 * Runs on the main thread, which is what RedShiftState expects.
 */
class ShadeActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        when (intent.action) {
            ShadeControls.ACTION_SHADE_DISCONNECT -> {
                DiagLog.d("ShadeControls", "disconnect from shade, stateReady=${RedShiftState.isInitialized}")
                ShadeControls.disconnectedFromShade = true
                if (RedShiftState.isInitialized) {
                    // Full path: state -> DISCONNECTED, sing-box stop, service ACTION_DISCONNECT.
                    // The state observer then posts the "Disconnected · Connect" notification.
                    RedShiftState.disconnectFromSystem()
                } else {
                    // No app state in this process (should not happen while the tunnel is up):
                    // stop the service directly and offer reconnect via the app.
                    runCatching {
                        app.startService(
                            Intent(app, RedShiftVpnService::class.java)
                                .setAction(RedShiftVpnService.ACTION_DISCONNECT)
                        )
                    }
                    ShadeControls.showDisconnected(app, "", canConnectInBackground = false)
                    ShadeControls.requestTileUpdate(app)
                }
            }
            ShadeControls.ACTION_SHADE_CONNECT -> {
                ShadeControls.cancelDisconnected(app)
                if (RedShiftState.canConnectInBackground(app)) {
                    DiagLog.d("ShadeControls", "connect from shade in background")
                    RedShiftState.connectFromSystem()
                } else {
                    DiagLog.d("ShadeControls", "connect from shade needs the app")
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                        runCatching {
                            app.startActivity(
                                Intent(app, MainActivity::class.java).apply {
                                    action = RedShiftTileService.ACTION_TOGGLE_VPN
                                    putExtra(RedShiftTileService.EXTRA_TOGGLE_FROM_TILE, true)
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                }
                            )
                        }
                    } else {
                        // Android 12+ forbids starting an activity from a notification
                        // broadcast; re-post the notification whose button opens the app.
                        ShadeControls.showDisconnected(app, "", canConnectInBackground = false)
                    }
                }
            }
        }
    }
}

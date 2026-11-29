package ru.redpillcloud.redshift

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.VpnService
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import com.example.service.RedShiftTileService
import ru.redpillcloud.redshift.service.RedShiftVpnService
import ru.redpillcloud.redshift.ui.MainAppContainer
import ru.redpillcloud.redshift.ui.RedShiftState
import ru.redpillcloud.redshift.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        RedShiftState.init(this)
        RedShiftState.currentActivity = this

        setContent {
            MyApplicationTheme {
                val context = LocalContext.current

                DisposableEffect(Unit) {
                    val receiver = object : BroadcastReceiver() {
                        override fun onReceive(ctx: Context, intent: Intent) {
                            if (intent.action == "ru.redpillcloud.redshift.VPN_DISCONNECTED") {
                                RedShiftState.connectionState = ru.redpillcloud.redshift.model.ConnectionState.DISCONNECTED
                            }
                        }
                    }
                    androidx.core.content.ContextCompat.registerReceiver(context, receiver, IntentFilter("ru.redpillcloud.redshift.VPN_DISCONNECTED"), androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)

                    onDispose {
                        context.unregisterReceiver(receiver)
                    }
                }

                MainAppContainer()
            }
        }

        handleTileToggleIfNeeded(intent, savedInstanceState)
        if (savedInstanceState == null) handleImportLink(intent)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == RedShiftState.VPN_CONSENT_REQUEST) {
            if (resultCode == RESULT_OK) {
                Log.d("RedShiftVPN", "consent granted, resuming connect")
                RedShiftState.toggleVpn()
            } else {
                RedShiftState.connectionState = ru.redpillcloud.redshift.model.ConnectionState.DISCONNECTED
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == RedShiftVpnService.ACTION_DISCONNECT) {
            RedShiftState.connectionState = ru.redpillcloud.redshift.model.ConnectionState.DISCONNECTED
        }
        handleTileToggleIfNeeded(intent, null)
        handleImportLink(intent)
    }

    /**
     * redshift://import/<subscription url> (or redshift://import?url=<encoded url>) from the
     * "Add to app" page of the bot/cabinet. Only https links on redpillcloud.ru are imported,
     * so a link from a stranger cannot slip foreign servers into the app.
     */
    private fun handleImportLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (intent.action != Intent.ACTION_VIEW || data.scheme != "redshift" || data.host != "import") return
        val raw = data.getQueryParameter("url")
            ?: data.toString().substringAfter("redshift://import/", "").takeIf { it.isNotBlank() }
            ?: return
        val url = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw).trim()
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return
        val host = uri.host?.lowercase() ?: return
        val trusted = uri.scheme.equals("https", true) && uri.userInfo == null &&
            (host == "redpillcloud.ru" || host.endsWith(".redpillcloud.ru"))
        if (!trusted) {
            Log.w("RedShiftImport", "rejected import link host=$host")
            return
        }
        Log.d("RedShiftImport", "import from deep link host=$host")
        RedShiftState.importSubscription(url)
        intent.data = null // do not re-import on recreation
    }

    /**
     * A Quick Settings tile tap arrives as this activity's intent. When no tunnel
     * is live we kick off the normal connect sequence right away.
     */
    private fun handleTileToggleIfNeeded(intent: Intent?, savedInstanceState: Bundle?) {
        if (intent == null) return
        if (intent.action != RedShiftTileService.ACTION_TOGGLE_VPN) return
        if (!intent.getBooleanExtra(RedShiftTileService.EXTRA_TOGGLE_FROM_TILE, false)) return
        if (savedInstanceState != null) return
        RedShiftState.toggleVpn()
    }
}

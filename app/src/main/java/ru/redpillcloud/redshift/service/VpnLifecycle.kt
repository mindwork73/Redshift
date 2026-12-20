package ru.redpillcloud.redshift.service

import android.content.Context

/** Keep the last service transitions across process restarts. No intent extras or log text. */
internal object VpnLifecycle {
    enum class Event {
        CREATE, CONNECT, ALWAYS_ON, STICKY_RESTART, TUN_READY, START_FAILED,
        DISCONNECT_COMMAND, REVOKED, DESTROY, RESUME_ATTEMPT, RESUME_SKIPPED
    }

    private const val KEY = "vpn_service_events"
    private const val LIMIT = 16
    private val allowed = Regex("[0-9]{10,15} (" + Event.values().joinToString("|") { it.name } + ")")
    private fun prefs(context: Context) =
        context.getSharedPreferences("redshift_diag_state", Context.MODE_PRIVATE)

    fun snapshot(context: Context): List<String> = runCatching {
        prefs(context).getString(KEY, "").orEmpty().lines().takeLast(LIMIT).filter(allowed::matches)
    }.getOrDefault(emptyList())

    @Synchronized
    fun record(context: Context, event: Event) {
        // A diagnostic write must never prevent stopping or starting the VPN.
        try {
            val entries = snapshot(context) + "${System.currentTimeMillis()} ${event.name}"
            prefs(context).edit().putString(KEY, entries.takeLast(LIMIT).joinToString("\n")).apply()
        } catch (_: RuntimeException) { }
    }
}

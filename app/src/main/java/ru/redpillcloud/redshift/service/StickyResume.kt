package ru.redpillcloud.redshift.service

import android.content.Context
import android.os.SystemClock

/** One opportunity to resume a previously working tunnel on Android's null-intent restart. */
internal object StickyResume {
    private const val ARMED = "was_connected"
    private const val LAST = "last_resume_elapsed"
    private const val RETRY_MS = 120_000L
    private fun prefs(c: Context) = c.getSharedPreferences("vpn_resume", Context.MODE_PRIVATE)

    @Synchronized
    fun set(c: Context, enabled: Boolean) {
        prefs(c).edit().putBoolean(ARMED, enabled).apply()
    }

    @Synchronized
    fun consume(c: Context, now: Long = SystemClock.elapsedRealtime()): Boolean {
        val p = prefs(c)
        if (!p.getBoolean(ARMED, false)) return false
        val last = p.getLong(LAST, -1L)
        // elapsedRealtime starts over after a reboot.
        val permitted = last < 0 || now < last || now - last >= RETRY_MS
        val edit = p.edit().remove(ARMED)
        if (permitted) edit.putLong(LAST, now)
        edit.apply()
        return permitted
    }
}

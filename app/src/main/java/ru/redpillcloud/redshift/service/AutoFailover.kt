package ru.redpillcloud.redshift.service

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Sticky automatic selection.
 *
 * The core runs a `selector` group over the candidates (in [autoSelectionOrder] order) and
 * this class drives it through the core's local clash API:
 *  - at start the first candidate *in priority order* that answers wins (not the lowest ping);
 *  - afterwards the current route is kept while it works; it is replaced only after
 *    [FAILS_TO_SWITCH] failed checks in a row, by the next working candidate in order;
 *  - a reserve route is left again as soon as a regular one works.
 *
 * Unlike `urltest`, nothing switches just because another server pinged 100 ms faster, so the
 * exit IP stays the same and open connections are not cut for no reason.
 */
class AutoFailover(
    private val group: String,
    private val tags: List<String>,
    private val reserve: Set<String>,
    private val api: Api = ClashApi()
) {
    companion object {
        const val FAILS_TO_SWITCH = 2
    }

    interface Api {
        suspend fun delay(tag: String): Int?
        suspend fun select(group: String, tag: String): Boolean
    }

    var current: String? = null
        private set
    private var failures = 0

    /** Tests every candidate at once and keeps the first one, in priority order, that works. */
    suspend fun pickBest(exclude: String? = null): String? {
        val order = tags.filter { it != exclude }
        val results = coroutineScope { order.map { tag -> async { tag to api.delay(tag) } }.awaitAll() }
        val winner = results.firstOrNull { it.second != null }?.first ?: return null
        if (winner != current && api.select(group, winner)) current = winner
        failures = 0
        return current
    }

    /**
     * One periodic check. [tryLeaveReserve] lets the caller rate-limit the extra probes that
     * move the session off a reserve route. Returns true when the active route changed.
     */
    suspend fun tick(tryLeaveReserve: Boolean = false): Boolean {
        val active = current ?: return pickBest() != null
        val ok = api.delay(active) != null
        if (ok) {
            failures = 0
            if (active in reserve && tryLeaveReserve) {
                val regular = tags.filter { it !in reserve }
                val results = coroutineScope { regular.map { tag -> async { tag to api.delay(tag) } }.awaitAll() }
                val winner = results.firstOrNull { it.second != null }?.first
                if (winner != null && api.select(group, winner)) { current = winner; return true }
            }
            return false
        }
        failures++
        if (failures < FAILS_TO_SWITCH) return false
        val before = current
        pickBest(exclude = active)
        return current != before
    }
}

/** Minimal client for the core's local clash API (127.0.0.1 only). */
class ClashApi(
    private val port: Int = SingBoxConfigGenerator.CLASH_API_PORT,
    private val testUrl: String = "https://1.1.1.1/cdn-cgi/trace",
    private val timeoutMs: Int = 6000
) : AutoFailover.Api {
    private val client = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout((timeoutMs + 3000).toLong(), TimeUnit.MILLISECONDS)
        .callTimeout((timeoutMs + 4000).toLong(), TimeUnit.MILLISECONDS)
        .build()

    override suspend fun delay(tag: String): Int? = withContext(Dispatchers.IO) {
        val url = "http://127.0.0.1:$port/proxies/$tag/delay?timeout=$timeoutMs&url=" +
            java.net.URLEncoder.encode(testUrl, "UTF-8")
        runCatching {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                JSONObject(response.body?.string().orEmpty()).optInt("delay", 0).takeIf { it > 0 }
            }
        }.getOrNull()
    }

    override suspend fun select(group: String, tag: String): Boolean = withContext(Dispatchers.IO) {
        val body = JSONObject().put("name", tag).toString().toRequestBody("application/json".toMediaType())
        runCatching {
            client.newCall(Request.Builder().url("http://127.0.0.1:$port/proxies/$group").put(body).build())
                .execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }
}

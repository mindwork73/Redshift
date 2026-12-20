package ru.redpillcloud.redshift.service

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Sticky automatic selection.
 *
 * The core runs a `selector` group over the candidates (in [autoSelectionOrder] order) and
 * this class drives it through the core's local clash API:
 *  - at start prefer earlier candidates within the selection window;
 *  - afterwards the current route is kept while it works; it is replaced only after
 *    [FAILS_TO_SWITCH] failed checks in a row, by the next working candidate in order;
 *  - a healthy reserve is left only after the same candidate answers on two ticks.
 *
 * Unlike `urltest`, nothing switches just because another server pinged 100 ms faster, so the
 * exit IP stays the same and open connections are not cut for no reason.
 */
class AutoFailover(
    private val group: String,
    private val tags: List<String>,
    private val reserve: Set<String>,
    private val api: Api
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
    private var recoveryCandidate: String? = null

    // autoSelectionOrder groups regular routes before reserves. Give earlier routes
    // in the same tier a grace period, but never let a reserve preempt a regular.
    private suspend fun probeOrder(order: List<String>): String? = coroutineScope {
        if (order.isEmpty()) return@coroutineScope null
        val responses = Channel<Pair<Int, Boolean>>(order.size)
        val jobs = order.mapIndexed { index, tag ->
            launch {
                val ok = try {
                    api.delay(tag) != null
                } catch (_: kotlinx.coroutines.CancellationException) {
                    // A probe's own deadline must still produce a result.
                    currentCoroutineContext().ensureActive()
                    false
                }
                responses.send(index to ok)
            }
        }
        val completed = BooleanArray(order.size)
        var best = order.size
        var firstPending = 0
        suspend fun next() {
            val (index, ok) = responses.receive()
            completed[index] = true
            if (ok && index < best) best = index
            while (firstPending < order.size && completed[firstPending]) firstPending++
        }
        try {
            while (firstPending < best && (best == order.size ||
                    (order[best] in reserve && order[firstPending] !in reserve))) next()
            if (firstPending < best) {
                withTimeoutOrNull(1_500L) {
                    while (firstPending < best) next()
                }
            }
            order.getOrNull(best)
        } finally {
            jobs.forEach { it.cancel() }
            responses.cancel()
        }
    }

    val nextCheckMs: Long
        get() = when {
            current == null -> 10_000L
            failures == 1 -> 3_000L
            failures > 1 -> 10_000L
            else -> 30_000L
        }

    suspend fun pickBest(exclude: String? = null): String? {
        recoveryCandidate = null
        val order = tags.filter { it != exclude }
        val winner = probeOrder(order) ?: return null
        currentCoroutineContext().ensureActive()
        if (winner != current) {
            if (!api.select(group, winner)) return current
            current = winner
        }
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
            val confirm = recoveryCandidate
            recoveryCandidate = null
            if (active in reserve && confirm != null) {
                // Confirm only this route on the next tick, without another fan-out.
                if (api.delay(confirm) != null && api.select(group, confirm)) {
                    current = confirm
                    return true
                }
            } else if (active in reserve && tryLeaveReserve) {
                val regular = tags.filter { it !in reserve }
                recoveryCandidate = probeOrder(regular)
            }
            return false
        }
        recoveryCandidate = null
        failures++
        if (failures < FAILS_TO_SWITCH) return false
        val before = current
        pickBest(exclude = active)
        return current != before
    }
}

/** Minimal client for the core's local clash API (127.0.0.1 only). */
class ClashApi(
    controller: ControllerSession,
    private val port: Int = SingBoxConfigGenerator.CLASH_API_PORT,
    private val testUrl: String = "https://1.1.1.1/cdn-cgi/trace",
    private val timeoutMs: Int = 6000,
    private val fallbackUrl: String = "https://connectivitycheck.gstatic.com/generate_204"
) : AutoFailover.Api {
    private val client = controller.client(port)
        .dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 24 })
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout((timeoutMs + 3000).toLong(), TimeUnit.MILLISECONDS)
        .callTimeout((timeoutMs + 4000).toLong(), TimeUnit.MILLISECONDS)
        .build()

    override suspend fun delay(tag: String): Int? = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val primary = async { probe(tag, testUrl, timeoutMs) }
        // Avoid a second request on a healthy path. A slow target keeps its full
        // budget if the other target fails, even when that failure arrives first.
        val first = withTimeoutOrNull(1_200L) { primary.await() }
        if (first != null) return@withContext first
        currentCoroutineContext().ensureActive()
        if (primary.isCompleted || testUrl == fallbackUrl) {
            return@withContext primary.await() ?: probe(tag, fallbackUrl, minOf(timeoutMs, 3500))
        }
        val secondary = async { probe(tag, fallbackUrl, minOf(timeoutMs, 3500)) }
        try {
            select<Int?> {
                primary.onAwait { it ?: secondary.await() }
                secondary.onAwait { it ?: primary.await() }
            }
        } finally {
            primary.cancel()
            secondary.cancel()
        }
    }

    private suspend fun probe(tag: String, target: String, budgetMs: Int): Int? {
        val url = "http://127.0.0.1:$port/proxies/$tag/delay?timeout=$budgetMs&url=" +
            java.net.URLEncoder.encode(target, "UTF-8")
        return suspendCancellableCoroutine { result ->
            val call = client.newCall(Request.Builder().url(url).build())
            call.timeout().timeout(budgetMs + 1500L, TimeUnit.MILLISECONDS)
            result.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    result.resume(null)
                }

                override fun onResponse(call: Call, response: Response) {
                    val delay = runCatching {
                        response.use {
                            if (!it.isSuccessful) return@use null
                            val data = it.peekBody(4097)
                            if (data.contentLength() > 4096) return@use null
                            JSONObject(data.string()).optInt("delay", 0).takeIf { ms -> ms in 1..budgetMs }
                        }
                    }.getOrNull()
                    result.resume(delay)
                }
            })
        }
    }

    override suspend fun select(group: String, tag: String): Boolean = withContext(Dispatchers.IO) {
        currentCoroutineContext().ensureActive()
        val body = JSONObject().put("name", tag).toString().toRequestBody("application/json".toMediaType())
        runCatching {
            client.newCall(Request.Builder().url("http://127.0.0.1:$port/proxies/$group").put(body).build())
                .execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }
}

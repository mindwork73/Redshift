package ru.redpillcloud.redshift.service

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/**
 * Measures only through the tunnel's local HTTP proxy; never falls back to a direct connection.
 *
 * Each direction runs several parallel HTTP/1.1 streams (one TCP connection each, so the
 * tunnel's congestion window is not the bottleneck) for a fixed time, and the reported
 * speed ignores the first [Limits.warmupNanos] while TCP ramps up. A traffic cap keeps the
 * test cheap on mobile data.
 */
class SpeedTest(
    private val client: OkHttpClient = defaultClient(),
    private val baseUrl: String = "https://speed.cloudflare.com",
    private val limits: Limits = Limits()
) {
    companion object {
        const val DOWNLOAD_CHUNK_BYTES = 10_000_000L
        const val PROGRESS_INTERVAL_MS = 200L

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", SingBoxManager.MIXED_PORT)))
            // HTTP/2 would multiplex every stream over one connection and defeat parallelism.
            .protocols(listOf(Protocol.HTTP_1_1))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .callTimeout(40, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()

        fun mbps(bytes: Long, elapsedNanos: Long): Double =
            if (elapsedNanos <= 0) 0.0 else bytes * 8_000.0 / elapsedNanos

        internal fun shouldContinue(bytes: Long, cap: Long, elapsedNanos: Long, targetNanos: Long): Boolean =
            bytes < cap && (bytes == 0L || elapsedNanos < targetNanos)

        /** Mean absolute difference between consecutive samples. */
        fun jitter(samples: List<Long>): Long =
            if (samples.size < 2) 0 else samples.zipWithNext { a, b -> abs(b - a) }.average().toLong()
    }

    data class Limits(
        val maxDownloadBytes: Long = 150_000_000L,
        val maxUploadBytes: Long = 40_000_000L,
        val downloadChunkBytes: Long = DOWNLOAD_CHUNK_BYTES,
        val uploadChunkBytes: Long = 2_000_000L,
        val downloadStreams: Int = 4,
        val uploadStreams: Int = 3,
        val targetNanos: Long = 10_000_000_000L,
        val warmupNanos: Long = 2_000_000_000L,
        val pings: Int = 6
    ) {
        init {
            require(maxDownloadBytes > 0 && maxUploadBytes > 0 && downloadChunkBytes in 1..DOWNLOAD_CHUNK_BYTES &&
                uploadChunkBytes > 0 && targetNanos >= 0 && warmupNanos >= 0 && downloadStreams > 0 && uploadStreams > 0 && pings > 0)
        }
    }

    enum class Phase { LATENCY, DOWNLOAD, UPLOAD }
    data class Progress(
        val phase: Phase,
        val mbps: Double = 0.0,
        val latencyMs: Long? = null,
        val downloadMbps: Double? = null,
        val jitterMs: Long? = null
    )
    data class Result(val latencyMs: Long, val downloadMbps: Double, val uploadMbps: Double, val jitterMs: Long = 0)
    class HttpFailure(val status: Int) : IOException("Speed test HTTP $status")

    private val activeCalls = Collections.synchronizedSet(mutableSetOf<Call>())
    @Volatile private var cancelled = false

    fun cancel() {
        cancelled = true
        synchronized(activeCalls) { activeCalls.toList() }.forEach { it.cancel() }
    }

    private fun execute(request: Request, action: (okhttp3.Response) -> Unit) {
        if (cancelled) throw IOException("Speed test cancelled")
        val call = client.newCall(request)
        activeCalls += call
        try {
            if (cancelled) call.cancel()
            call.execute().use { response ->
                if (!response.isSuccessful) throw HttpFailure(response.code)
                action(response)
            }
        } finally { activeCalls -= call }
    }

    /**
     * Throughput meter shared by the parallel streams: total bytes, plus the byte count at the
     * end of warm-up so the result excludes TCP slow start.
     */
    private class Meter(private val warmupNanos: Long) {
        val bytes = AtomicLong()
        val start = System.nanoTime()
        @Volatile private var warmBytes = -1L
        @Volatile private var warmAt = 0L
        fun add(n: Long) { bytes.addAndGet(n) }
        fun elapsed() = System.nanoTime() - start
        fun mbps(): Double {
            val now = System.nanoTime()
            if (warmBytes < 0 && now - start >= warmupNanos) { warmBytes = bytes.get(); warmAt = now }
            return if (warmBytes >= 0 && now - warmAt > 300_000_000L) mbps(bytes.get() - warmBytes, now - warmAt)
            else mbps(bytes.get(), now - start)
        }
    }

    suspend fun run(onProgress: (Progress) -> Unit = {}): Result = withContext(Dispatchers.IO) {
        // ── Latency: one warm-up request opens the connection, then timed round trips. ──
        onProgress(Progress(Phase.LATENCY))
        execute(Request.Builder().url("$baseUrl/__down?bytes=0").build()) { it.body?.close() }
        val timings = mutableListOf<Long>()
        repeat(limits.pings) {
            if (!isActive) throw CancellationException()
            val start = System.nanoTime()
            execute(Request.Builder().url("$baseUrl/__down?bytes=0").build()) { it.body?.close() }
            timings += TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
            onProgress(Progress(Phase.LATENCY, latencyMs = timings.sorted()[timings.size / 2]))
        }
        val latencyMs = timings.sorted()[timings.size / 2]
        val jitterMs = jitter(timings)

        // ── Download ──
        onProgress(Progress(Phase.DOWNLOAD, latencyMs = latencyMs, jitterMs = jitterMs))
        val down = Meter(limits.warmupNanos)
        val reserved = AtomicLong()
        coroutineScope {
            val ticker = launch {
                while (isActive) {
                    delay(PROGRESS_INTERVAL_MS)
                    onProgress(Progress(Phase.DOWNLOAD, down.mbps(), latencyMs, jitterMs = jitterMs))
                }
            }
            (0 until limits.downloadStreams).map {
                async {
                    while (isActive && down.elapsed() < limits.targetNanos) {
                        val requested = minOf(limits.downloadChunkBytes, limits.maxDownloadBytes - reserved.get())
                        if (requested <= 0 || reserved.addAndGet(requested) > limits.maxDownloadBytes) break
                        execute(Request.Builder().url("$baseUrl/__down?bytes=$requested").build()) { response ->
                            val source = response.body?.byteStream() ?: throw IOException("Empty response")
                            val buffer = ByteArray(64 * 1024)
                            var got = 0L
                            while (got < requested) {
                                if (cancelled) throw IOException("Speed test cancelled")
                                // Stop mid-chunk when time is up instead of finishing 10 MB.
                                if (down.elapsed() >= limits.targetNanos) return@execute
                                val n = source.read(buffer, 0, minOf(buffer.size.toLong(), requested - got).toInt())
                                if (n < 0) break
                                got += n
                                down.add(n.toLong())
                            }
                            if (got != requested) throw IOException("Incomplete speed test download")
                        }
                    }
                }
            }.awaitAll()
            ticker.cancel()
        }
        val downloadMbps = down.mbps()

        // ── Upload ──
        onProgress(Progress(Phase.UPLOAD, latencyMs = latencyMs, downloadMbps = downloadMbps, jitterMs = jitterMs))
        val up = Meter(limits.warmupNanos)
        val upReserved = AtomicLong()
        coroutineScope {
            val ticker = launch {
                while (isActive) {
                    delay(PROGRESS_INTERVAL_MS)
                    onProgress(Progress(Phase.UPLOAD, up.mbps(), latencyMs, downloadMbps, jitterMs))
                }
            }
            (0 until limits.uploadStreams).map {
                async {
                    while (isActive && up.elapsed() < limits.targetNanos) {
                        val chunk = minOf(limits.uploadChunkBytes, limits.maxUploadBytes - upReserved.get())
                        if (chunk <= 0 || upReserved.addAndGet(chunk) > limits.maxUploadBytes) break
                        val body = object : RequestBody() {
                            override fun contentType() = "application/octet-stream".toMediaType()
                            override fun contentLength() = chunk
                            override fun writeTo(sink: BufferedSink) {
                                val buffer = ByteArray(32 * 1024)
                                var sent = 0L
                                while (sent < chunk) {
                                    if (cancelled) throw IOException("Speed test cancelled")
                                    val n = minOf(buffer.size.toLong(), chunk - sent).toInt()
                                    sink.write(buffer, 0, n)
                                    sink.flush()
                                    sent += n
                                    up.add(n.toLong())
                                }
                            }
                        }
                        execute(Request.Builder().url("$baseUrl/__up").post(body).build()) { it.body?.close() }
                    }
                }
            }.awaitAll()
            ticker.cancel()
        }
        Result(latencyMs, downloadMbps, up.mbps(), jitterMs)
    }
}

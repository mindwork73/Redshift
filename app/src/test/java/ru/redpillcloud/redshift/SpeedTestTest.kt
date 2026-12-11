package ru.redpillcloud.redshift

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.*
import org.junit.Test
import java.net.InetSocketAddress
import java.net.Proxy
import ru.redpillcloud.redshift.service.SpeedTest

class SpeedTestTest {
    @Test fun durationAndTrafficCapBoundAdaptiveMeasurement() {
        assertTrue(SpeedTest.shouldContinue(0, 100, 10, 0))
        assertTrue(SpeedTest.shouldContinue(50, 100, 9, 10))
        assertFalse(SpeedTest.shouldContinue(50, 100, 10, 10))
        assertFalse(SpeedTest.shouldContinue(100, 100, 1, 10))
    }
    @Test fun jitterIsMeanConsecutiveDifference() {
        assertEquals(0L, SpeedTest.jitter(listOf(40L)))
        assertEquals(10L, SpeedTest.jitter(listOf(40L, 50L, 40L)))
    }
    @Test fun measuresActualBytesAndRequestsBothDirections() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val uploaded = java.util.concurrent.atomic.AtomicLong()
        val downloadRequests = java.util.Collections.synchronizedList(mutableListOf<Long>())
        server.executor = java.util.concurrent.Executors.newFixedThreadPool(8)
        server.createContext("/__down") { exchange ->
            val size = exchange.requestURI.query.substringAfter("bytes=").toLong()
            downloadRequests += size
            if (size > SpeedTest.DOWNLOAD_CHUNK_BYTES) {
                exchange.sendResponseHeaders(403, -1)
                exchange.close()
                return@createContext
            }
            exchange.sendResponseHeaders(200, if (size == 0L) -1 else size)
            if (size > 0) exchange.responseBody.use { out ->
                val chunk = ByteArray(32 * 1024)
                var left = size
                while (left > 0) { val n = minOf(left, chunk.size.toLong()).toInt(); out.write(chunk, 0, n); left -= n }
            } else exchange.close()
        }
        server.createContext("/__up") { exchange ->
            exchange.requestBody.use { input ->
                val chunk = ByteArray(32 * 1024)
                while (true) { val n = input.read(chunk); if (n < 0) break; uploaded.addAndGet(n.toLong()) }
            }
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        server.start()
        try {
            val phases = mutableSetOf<SpeedTest.Phase>()
            // A loopback HTTP proxy receives the request for a deliberately nonexistent
            // remote hostname: it must work through the proxy and cannot resolve directly.
            val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", server.address.port))
            val client = OkHttpClient.Builder().proxy(proxy).build()
            val limits = SpeedTest.Limits(maxDownloadBytes = 10_000_000L, maxUploadBytes = 4_000_000L,
                downloadChunkBytes = 5_000_000L, uploadChunkBytes = 2_000_000L, targetNanos = Long.MAX_VALUE,
                warmupNanos = 0, pings = 3, downloadStreams = 2, uploadStreams = 2)
            val result = SpeedTest(client, "http://speedtest.invalid", limits).run { phases += it.phase }
            assertEquals(4_000_000L, uploaded.get())
            // 1 warm-up + 3 timed pings, then the traffic cap split across parallel streams.
            assertEquals(listOf(0L, 0L, 0L, 0L, 5_000_000L, 5_000_000L), downloadRequests.toList().sorted())
            assertEquals(setOf(SpeedTest.Phase.LATENCY, SpeedTest.Phase.DOWNLOAD, SpeedTest.Phase.UPLOAD), phases)
            assertTrue(result.downloadMbps > 0 && result.uploadMbps > 0)
            assertEquals(8.0, SpeedTest.mbps(1_000_000, 1_000_000_000), 0.00001)
        } finally { server.stop(0) }
    }
}

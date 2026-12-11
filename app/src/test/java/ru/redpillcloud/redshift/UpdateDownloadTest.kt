package ru.redpillcloud.redshift

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import ru.redpillcloud.redshift.service.UpdateChecker
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.ServerSocket
import java.security.MessageDigest
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateDownloadTest {
    @Test fun resumesInterruptedDownloadAndVerifiesHash() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val socket = ServerSocket(0).apply { soTimeout = 10000 }
        val requests = mutableListOf<String>()
        val worker = thread(isDaemon = true) {
            repeat(2) { index ->
                socket.accept().use { peer ->
                    val reader = peer.getInputStream().bufferedReader()
                    val headers = mutableListOf<String>()
                    while (true) { val line = reader.readLine() ?: break; if (line.isEmpty()) break; headers += line }
                    requests += headers.joinToString("\n")
                    val response = if (index == 0) "HTTP/1.1 200 OK\r\nContent-Length: 10\r\nConnection: close\r\n\r\nabcde"
                        else "HTTP/1.1 206 Partial Content\r\nContent-Length: 5\r\nContent-Range: bytes 5-9/10\r\nConnection: close\r\n\r\nfghij"
                    peer.getOutputStream().apply { write(response.toByteArray()); flush() }
                }
            }
        }
        try {
            val url = "http://127.0.0.1:${socket.localPort}/update.apk"
            val sha = MessageDigest.getInstance("SHA-256").digest("abcdefghij".toByteArray()).joinToString("") { "%02x".format(it) }
            val progress = mutableListOf<Pair<Long, Long>>()
            val result = UpdateChecker.downloadApkFromRoutes(context, listOf(UpdateChecker.DownloadRoute(url), UpdateChecker.DownloadRoute(url)), sha) { n, total -> progress += n to total }
            assertEquals("abcdefghij", result?.readText())
            assertTrue(requests[1].contains("Range: bytes=5-", ignoreCase = true))
            assertEquals(10L to 10L, progress.last())
        } finally { socket.close(); worker.join(1000) }
    }

    @Test fun trustedUpdateUsesTunnelAndHashVerifiedMirror() {
        val sha = "a".repeat(64)
        val routes = UpdateChecker.downloadRoutes("https://www.redpillcloud.ru/app/RedShift-0.4.8.apk", sha, true)
        assertEquals(10809, routes.first().proxyPort)
        assertTrue(routes.any { it.url == "https://github.com/mindwork73/Redshift/releases/download/v0.4.8/RedShift-0.4.8.apk" })
        assertEquals(1, UpdateChecker.downloadRoutes("http://127.0.0.1/test.apk", "", false).size)
    }

    @Test fun hashMismatchDiscardsUntrustedBytesBeforeRetry() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val socket = ServerSocket(0).apply { soTimeout = 10000 }
        val requests = mutableListOf<String>()
        val worker = thread(isDaemon = true) {
            repeat(2) { index ->
                socket.accept().use { peer ->
                    val reader = peer.getInputStream().bufferedReader()
                    val headers = mutableListOf<String>()
                    while (true) { val line = reader.readLine() ?: break; if (line.isEmpty()) break; headers += line }
                    requests += headers.joinToString("\n")
                    val body = if (index == 0) "corrupt" else "correct"
                    peer.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Length: 7\r\nConnection: close\r\n\r\n$body".toByteArray()); flush()
                    }
                }
            }
        }
        try {
            val url = "http://127.0.0.1:${socket.localPort}/update.apk"
            val sha = MessageDigest.getInstance("SHA-256").digest("correct".toByteArray()).joinToString("") { "%02x".format(it) }
            val result = UpdateChecker.downloadApkFromRoutes(context, listOf(UpdateChecker.DownloadRoute(url), UpdateChecker.DownloadRoute(url)), sha)
            assertEquals("correct", result?.readText())
            assertFalse(requests[1].contains("Range:", ignoreCase = true))
        } finally { socket.close(); worker.join(1000) }
    }
    @Test fun truncatedDownloadDoesNotReplaceLastCompleteApk() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val socket = ServerSocket(0).apply { soTimeout = 10000 }
        val worker = thread(isDaemon = true) {
            repeat(2) { index ->
                socket.accept().use { peer ->
                    val reader = peer.getInputStream().bufferedReader()
                    while (true) { val line = reader.readLine() ?: break; if (line.isEmpty()) break }
                    val body = if (index == 0) "complete" else "short"
                    val declared = if (index == 0) body.length else 50
                    peer.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Length: $declared\r\nConnection: close\r\n\r\n$body".toByteArray())
                        flush()
                    }
                }
            }
        }
        try {
            val url = "http://127.0.0.1:${socket.localPort}/update.apk"
            val first = UpdateChecker.downloadApk(context, url)
            assertNotNull(first)
            assertEquals("complete", first!!.readText())
            assertNull(UpdateChecker.downloadApk(context, url))
            assertEquals("complete", first.readText())
            assertFalse(first.resolveSibling("redshift-update.apk.part").exists())
        } finally {
            socket.close()
            worker.join(1000)
        }
    }
}

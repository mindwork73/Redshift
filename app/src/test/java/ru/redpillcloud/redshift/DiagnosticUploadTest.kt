package ru.redpillcloud.redshift

import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.redpillcloud.redshift.service.DiagnosticExporter
import ru.redpillcloud.redshift.service.DiagnosticExporter.UploadResult
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiagnosticUploadTest {
    private var server: HttpServer? = null
    private var gotToken: String? = null
    private var gotBody: String = ""

    private fun serve(code: Int, reply: String): String {
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/api/v1/diag") { ex ->
            gotToken = ex.requestHeaders.getFirst("X-Sub-Token")
            gotBody = ex.requestBody.readBytes().toString(Charsets.UTF_8)
            val bytes = reply.toByteArray()
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        s.start()
        server = s
        return "http://127.0.0.1:${s.address.port}"
    }

    @After fun stop() { server?.stop(0) }

    @Test fun sendsBundleWithTokenAndReturnsId() = runBlocking {
        val url = serve(200, """{"ok":true,"id":"AB12CD"}""")
        val result = DiagnosticExporter.upload(ApplicationProvider.getApplicationContext(), url, "tok123tok123tok123")
        assertEquals(UploadResult.Sent("AB12CD"), result)
        assertEquals("tok123tok123tok123", gotToken)
        assertTrue(gotBody.startsWith("RedShift diagnostics"))
    }

    @Test fun rateLimitIsReported() = runBlocking {
        val url = serve(429, "{}")
        assertEquals(UploadResult.TooMany, DiagnosticExporter.upload(ApplicationProvider.getApplicationContext(), url, null))
    }

    @Test fun serverErrorIsFailure() = runBlocking {
        val url = serve(500, "oops")
        assertEquals(UploadResult.Failed, DiagnosticExporter.upload(ApplicationProvider.getApplicationContext(), url, null))
    }

    @Test fun fallsBackToNextRouteWhenFirstIsUnreachable() = runBlocking {
        val url = serve(200, """{"ok":true,"id":"FA11BK"}""")
        val dead = java.net.ServerSocket(0).use { "http://127.0.0.1:${it.localPort}" } // closed port
        val routes = listOf(DiagnosticExporter.Route(dead), DiagnosticExporter.Route(url))
        assertEquals(UploadResult.Sent("FA11BK"), DiagnosticExporter.upload(ApplicationProvider.getApplicationContext(), routes, null))
    }

    @Test fun rateLimitStopsTheFallbackLoop() = runBlocking {
        val url = serve(429, "{}")
        val routes = listOf(DiagnosticExporter.Route(url), DiagnosticExporter.Route("http://127.0.0.1:1"))
        assertEquals(UploadResult.TooMany, DiagnosticExporter.upload(ApplicationProvider.getApplicationContext(), routes, null))
    }
}

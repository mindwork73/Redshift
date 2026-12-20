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
import ru.redpillcloud.redshift.service.VpnLifecycle
import java.net.InetSocketAddress

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiagnosticUploadTest {
    @Test fun exitDetailsNeverEchoSystemText() {
        assertEquals("background_restriction", DiagnosticExporter.exitDetail("bg-restricted uid 123 secret"))
        assertEquals("power_saving", DiagnosticExporter.exitDetail("Power saving: private"))
        assertEquals("force_stop", DiagnosticExporter.exitDetail("Force stop private"))
        assertEquals("unclassified", DiagnosticExporter.exitDetail("private\nexit=foo"))
        assertEquals("absent", DiagnosticExporter.exitDetail(null))
    }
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

    private fun preview() = checkNotNull(DiagnosticExporter.prepare(ApplicationProvider.getApplicationContext()))

    @Test fun serviceEventsSurviveRecreationAndRejectUnknownData() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val prefs = context.getSharedPreferences("redshift_diag_state", 0)
        try {
            prefs.edit().putString("vpn_service_events", "1797802389049 REVOKED sensitive-value\n1797802389050 sensitive-value").commit()
            assertTrue(!preview().text.contains("sensitive-value"))
            repeat(17) { VpnLifecycle.record(context, VpnLifecycle.Event.CONNECT) }
            val events = listOf(VpnLifecycle.Event.TUN_READY, VpnLifecycle.Event.REVOKED,
                VpnLifecycle.Event.DESTROY, VpnLifecycle.Event.CREATE, VpnLifecycle.Event.STICKY_RESTART)
            events.forEach { VpnLifecycle.record(context, it) }
            val lines = preview().text.lines().filter { it.startsWith("vpn_service_event=") }
            assertEquals(16, lines.size)
            assertEquals(events.map { it.name }, lines.takeLast(events.size).map { it.substringAfterLast(' ') })
        } finally {
            prefs.edit().remove("vpn_service_events").commit()
        }
    }

    @Test fun safeProbeHistoryPreservesOnlyKnownEvents() {
        for (line in listOf("1797802389049 tunnel_started probe_pending",
            "1797802509784 cloudflare=http_200:348ms:response_started gstatic=not_run",
            "1797802509784 cloudflare=dns_failure:20ms:request_created gstatic=tls_failure:35ms:tls_started")) {
            assertEquals(line, DiagnosticExporter.safeHistory(line))
            assertEquals("other", DiagnosticExporter.safeHistory("$line sensitive-value"))
        }
    }

    @Test fun rejectsRedirectAndDoesNotForwardBody() = runBlocking {
        var forwarded = false
        val s = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        s.createContext("/api/v1/diag") { ex ->
            ex.requestBody.readBytes()
            ex.responseHeaders.add("Location", "/sink")
            ex.sendResponseHeaders(307, -1)
            ex.close()
        }
        s.createContext("/sink") { ex -> forwarded = true; ex.sendResponseHeaders(500, -1); ex.close() }
        s.start()
        server = s
        val route = DiagnosticExporter.Route("http://127.0.0.1:${s.address.port}")
        assertEquals(UploadResult.Failed, DiagnosticExporter.upload(preview(), listOf(route)))
        assertTrue(!forwarded)
    }

    @Test fun rejectsUnknownDestinationAndInvalidReportNumber() = runBlocking {
        val url = serve(200, """{"ok":true,"id":"bad id"}""")
        assertEquals(UploadResult.Failed, DiagnosticExporter.upload(preview(), listOf(DiagnosticExporter.Route("$url/"))))
        assertEquals("", gotBody)
        assertEquals(UploadResult.Failed, DiagnosticExporter.upload(preview(), listOf(DiagnosticExporter.Route(url))))
        assertTrue(gotBody.isNotBlank())
    }

    @Test fun noCrashTextsOrUntrustedPreferencesInPreview() {
        val c = ApplicationProvider.getApplicationContext<android.content.Context>()
        val marker = "ShortSensitiveValue"
        val file = java.io.File(c.filesDir, "crashes/$marker.txt")
        file.parentFile?.mkdirs()
        val native = java.io.File(c.filesDir, RedShiftApp.NATIVE_STDERR_FILE)
        val prefs = c.getSharedPreferences("redshift_diag_state", 0)
        try {
            file.writeText(marker)
            native.writeText(marker)
            prefs.edit().putString("provider",marker).putString("stage",marker).putString("failure",marker)
                .putString("import_route",marker).putString("probe_history",marker).commit()
            val text = preview().text
            assertTrue(!text.contains(marker))
            assertTrue(text.contains("saved_crash_count="))
        } finally {
            file.delete()
            native.delete()
            prefs.edit().clear().commit()
        }
    }

    @Test fun sendsReviewedSnapshotWithoutTokenAndReturnsId() = runBlocking {
        val url = serve(200, """{"ok":true,"id":"AB12CD"}""")
        val reviewed = preview()
        val result = DiagnosticExporter.upload(reviewed, listOf(DiagnosticExporter.Route(url)))
        assertEquals(reviewed.text, gotBody)
        assertEquals(UploadResult.Sent("AB12CD"), result)
        assertEquals(null, gotToken)
        assertTrue(gotBody.startsWith("RedShift diagnostics"))
    }

    @Test fun rateLimitIsReported() = runBlocking {
        val url = serve(429, "{}")
        assertEquals(UploadResult.TooMany, DiagnosticExporter.upload(preview(), listOf(DiagnosticExporter.Route(url))))
    }

    @Test fun serverErrorIsFailure() = runBlocking {
        val url = serve(500, "oops")
        assertEquals(UploadResult.Failed, DiagnosticExporter.upload(preview(), listOf(DiagnosticExporter.Route(url))))
    }

    @Test fun fallsBackToNextRouteWhenFirstIsUnreachable() = runBlocking {
        val url = serve(200, """{"ok":true,"id":"FA11BK"}""")
        val dead = java.net.ServerSocket(0).use { "http://127.0.0.1:${it.localPort}" } // closed port
        val routes = listOf(DiagnosticExporter.Route(dead), DiagnosticExporter.Route(url))
        assertEquals(UploadResult.Sent("FA11BK"), DiagnosticExporter.upload(preview(), routes))
    }

    @Test fun rateLimitStopsTheFallbackLoop() = runBlocking {
        val url = serve(429, "{}")
        val routes = listOf(DiagnosticExporter.Route(url), DiagnosticExporter.Route("http://127.0.0.1:1"))
        assertEquals(UploadResult.TooMany, DiagnosticExporter.upload(preview(), routes))
    }
}

package ru.redpillcloud.redshift

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.redpillcloud.redshift.service.SubscriptionClient
import ru.redpillcloud.redshift.service.SubscriptionRecovery

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SubscriptionRecoveryTest {
    @Test fun neverCopiesArbitraryURLs() {
        for (u in listOf("https://redpillcloud.ru.evil.invalid/sub/a", "https://redpillcloud.ru/sub/a?q=x",
            "https://redpillcloud.ru/sub/%2Fa", "https://user@redpillcloud.ru/sub/a", "http://redpillcloud.ru/sub/a",
            "https://redpillcloud.ru:8443/sub/a", "https://redpillcloud.ru/other/a")) {
            assertTrue(SubscriptionRecovery.alternatives(u).isEmpty())
        }
        val a = "https://www.redpillcloud.ru/sub/white/a"
        val b = "https://sub-backup.redpillcloud.ru/sub/white/a"
        val c = "https://sub-alt.redpillcloud.ru:8443/sub/white/a"
        assertEquals(listOf(a,c), SubscriptionRecovery.alternatives(b))
        assertEquals(listOf(a,b), SubscriptionRecovery.alternatives(c))
        for (bad in listOf(c.replace(":8443",""), c.replace(":8443",":443"), c+"?test", c+"#test")) {
            assertTrue(SubscriptionRecovery.alternatives(bad).isEmpty())
        }
    }

    @Test fun secondReserveHandlesFailureButNotRefusal() {
        val original = "https://redpillcloud.ru/sub/white/test"
        for (second in listOf(200, 503, 401, 403, 404, 410, 429, 302)) {
            val urls = mutableListOf<String>()
            val http = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                urls += request.url.toString()
                if (urls.size == 1) throw java.net.SocketTimeoutException()
                val final = urls.size == 3
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(if (final) 200 else second).message("mock")
                    .body((if (final) "vless://test-id@127.0.0.1:443#Test" else "").toResponseBody()).build()
            }.build()
            val result = SubscriptionClient(useReserve=true).fetchWithRecovery(original, http)
            val expected = listOf("https://www.redpillcloud.ru/sub/white/test") +
                SubscriptionRecovery.alternatives(original)
            val retry = second == 200 || second == 503
            assertEquals(expected.take(if (retry) 3 else 2), urls)
            assertEquals(original, result.url)
            assertEquals(if (retry) 1 else 0, result.servers.size)
        }
    }

    @Test fun limitedSupportCode() {
        val id = "76543210abcd00001111222233334444"
        val base = "https://www.redpillcloud.ru/sub/"
        assertEquals(id.take(12), SubscriptionRecovery.supportCode(base + "test", listOf(id)))
        for (u in listOf("https://other.invalid/sub/test", base + id, base + id.take(9), base + "test?x")) {
            assertNull(SubscriptionRecovery.supportCode(u, listOf(id)))
        }
        for (h in listOf(emptyList(), listOf(id,id), listOf(id + "secret"), listOf("hidden"))) {
            assertNull(SubscriptionRecovery.supportCode(base + "test", h))
        }
    }

    @Test fun keepsOriginalOnRecoveryAndRespectsRefusal() {
        val original = "https://redpillcloud.ru/sub/example-token"
        for (code in listOf(200, 302, 401, 403, 404, 410, 429, 503)) {
            val hosts = mutableListOf<String>()
            val client = OkHttpClient.Builder().followRedirects(false).addInterceptor { chain ->
                val request = chain.request()
                hosts.add(request.url.host)
                val first = hosts.size == 1
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(if (first) code else 200).message("mock")
                    .header("X-Request-ID", "76543210abcd00001111222233334444")
                    .body((if (first) "" else "vless://test-id@127.0.0.1:443#Test").toResponseBody()).build()
            }.build()
            val result = SubscriptionClient(useReserve=true).fetchWithRecovery(original, client)
            assertEquals(original, result.url)
            assertEquals("www.redpillcloud.ru", hosts.first())
            if (code == 200 || code == 503) {
                assertEquals(2, hosts.size)
                assertEquals("sub-backup.redpillcloud.ru", hosts.last())
                assertEquals(1, result.servers.size)
                assertNull(result.supportCode)
                hosts.clear()
                SubscriptionClient(useReserve=false).fetchWithRecovery(original,client)
                assertEquals(listOf("www.redpillcloud.ru"),hosts)
            } else {
                assertEquals(1, hosts.size)
                assertEquals("http_"+code, result.failureCode)
                assertEquals("76543210abcd", result.supportCode)
            }
        }
    }
}

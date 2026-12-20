package ru.redpillcloud.redshift

import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.redpillcloud.redshift.service.RedPillApiClient
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ApiBoundariesTest {
    private val fake = "fake_fixture-1234567890"

    @Test fun tokenParsingRequiresFirstPartyHttps() {
        for (domain in listOf("redpillcloud.ru","www.redpillcloud.ru","sub-backup.redpillcloud.ru","sub-alt.redpillcloud.ru:8443")) {
            for (prefix in listOf("", "xauto-select/", "white/", "auto/")) {
                assertEquals(fake, RedPillApiClient.subTokenFromUrl("https://$domain/sub/$prefix$fake"))
            }
        }
        for (url in listOf("https://other.redpillcloud.ru/sub/$fake","http://redpillcloud.ru/sub/$fake",
            "https://redpillcloud.ru/other/sub/$fake","https://redpillcloud.ru/sub/$fake?x=1",
            "https://user@redpillcloud.ru/sub/$fake","https://redpillcloud.ru/sub/123456789012345678",
            "https://redpillcloud.ru:8080/sub/$fake","https://redpillcloud.ru/sub/$fake#fragment")) {
            assertNull(RedPillApiClient.subTokenFromUrl(url))
        }
    }

    @Test fun onlyApiCanReceiveCredentials() {
        for (name in listOf("token","X-Sub-Token")) {
            fun checked(url: String) = RedPillApiClient.approvedDestination(
                Request.Builder().url(url).header(name, fake).build())
            assertTrue(checked("https://api.redpillcloud.ru/api/v1/user/1"))
            for (invalid in listOf("http://api.redpillcloud.ru/api/v1/test","https://api.redpillcloud.ru:8443/api/v1/test",
                "https://api.redpillcloud.ru.unit.invalid/api/v1/test","https://www.redpillcloud.ru/api/v1/test",
                "https://api.redpillcloud.ru/test","https://test@api.redpillcloud.ru/api/v1/test")) {
                assertFalse(checked(invalid))
            }
        }
    }

    @Test fun realTransportBlocksWrongDestinationAndRedirect() {
        val loop = InetAddress.getByName("127.0.0.1")
        ServerSocket(0, 4, loop).use { other ->
            other.soTimeout = 400
            val destination = "http://127.0.0.1:${other.localPort}"
            runBlocking {
                assertNull(RedPillApiClient(destination, subToken = fake).getUser(3))
                assertNull(RedPillApiClient(destination, adminToken = fake).adminStats())
            }
            ServerSocket(0, 2, loop).use { first ->
                first.soTimeout = 3000
                val responder = thread(isDaemon = true) {
                    first.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        while (!reader.readLine().isNullOrEmpty()) { }
                        socket.getOutputStream().write(("HTTP/1.1 302 Found\r\n" +
                            "Location: $destination/redirected\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").toByteArray())
                    }
                }
                runBlocking { assertFalse(RedPillApiClient("http://127.0.0.1:${first.localPort}").ping()) }
                responder.join(4000)
                assertFalse(responder.isAlive)
            }
            try {
                other.accept().use { fail("unexpected connection to second port") }
            } catch (_: SocketTimeoutException) { }
        }
    }
}

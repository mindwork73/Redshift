package ru.redpillcloud.redshift

import android.util.Base64
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.redpillcloud.redshift.service.SubscriptionClient
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.Protocol
import okhttp3.ResponseBody.Companion.toResponseBody

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class JsonDeliveryTest {
    private val source="https://www.redpillcloud.ru/sub/fixture"
    private val valid="""{"address":"test.invalid","id":"fake"}"""
    private fun load(body: String, backup: String): Int {
        var requests=0
        val client=OkHttpClient.Builder().addInterceptor { chain ->
            val raw=if (++requests==1) body else backup
            val expected = listOf("https://www.redpillcloud.ru", "https://sub-backup.redpillcloud.ru",
                "https://sub-alt.redpillcloud.ru:8443")
            assertEquals(expected[requests-1] + "/sub/fixture", chain.request().url.toString())
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(raw.toResponseBody()).build()
        }.build()
        val r=SubscriptionClient().fetchWithRecovery(source,client)
        if (backup=="[]") assertTrue(r.servers.isEmpty())
        else assertEquals("test.invalid",r.servers.single().address)
        return requests
    }
    @Test fun errorObjectFallsBack() { assertEquals(2,load("""[{"error":"unavailable"}]""","[$valid]")) }
    @Test fun mixedResponseNeverPublishesPrefix() {
        for (invalid in listOf("null","{}","42","""{"address":"bad.invalid","id":null}""",
            """{"address":"bad.invalid","id":"x","port":0}""","""{"address":"bad.invalid","id":"x","port":65536}""",
            """{"address":"bad host","id":"x"}""","""{"address":"bad.invalid","id":"x","port":"abc"}""")) {
            assertEquals(3,load("[$valid,$invalid]","[]"))
        }
    }
    @Test fun encodedEmptyRejected() {assertEquals(3, load(Base64.encodeToString("[{}]".toByteArray(),Base64.NO_WRAP),"[]"))}
    @Test fun validJsonUsesPrimary() {assertEquals(1,load("[$valid]","[$valid]"))}
    @Test fun trailingDataRejected() {assertEquals(3,load("[$valid]garbage","[]"))}
}

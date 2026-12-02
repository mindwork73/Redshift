package ru.redpillcloud.redshift

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.redpillcloud.redshift.service.SingBoxConfigGenerator
import ru.redpillcloud.redshift.service.SubServer
import ru.redpillcloud.redshift.service.SubscriptionClient

/** "🇺🇸 США · XHTTP" connected in Happ (xray) but not in RedShift: the Host went in the header map. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class XhttpTransportTest {

    private val usLink = "vless://00000000-0000-0000-0000-000000000000@109.248.59.122:443?encryption=none" +
        "&security=reality&sni=www.microsoft.com&fp=chrome&pbk=K-GOmm9ov-vqggAsv792MxzTaMVhlxYj5EhnivRixxk" +
        "&sid=e3bbd725931cd80d&type=xhttp&path=%2F3e974b0f78f7&mode=auto#%F0%9F%87%BA%F0%9F%87%B8%20US%20XHTTP"

    @Suppress("UNCHECKED_CAST")
    private fun parse(body: String): List<SubServer> {
        val m = SubscriptionClient::class.java.getDeclaredMethod("parseSubscriptionBody", String::class.java)
        m.isAccessible = true
        return m.invoke(SubscriptionClient(), body) as List<SubServer>
    }

    private fun transportOf(s: SubServer): JSONObject =
        JSONObject(SingBoxConfigGenerator().generateConfig(s)).getJSONArray("outbounds").getJSONObject(0)
            .getJSONObject("transport")

    @Test
    fun xhttpHostGoesIntoTheHostOptionNotTheHeaderMap() {
        val server = parse(usLink).single()
        assertEquals("xhttp", server.network)
        val t = transportOf(server)
        assertEquals("xhttp", t.getString("type"))
        assertEquals("/3e974b0f78f7", t.getString("path"))
        assertEquals("www.microsoft.com", t.getString("host"))
        assertFalse("Host must not be in headers", t.optJSONObject("headers")?.has("Host") == true)
        assertFalse("mode=auto leaves the core default", t.has("mode"))
    }

    @Test
    fun explicitXhttpModeIsPassedOn() {
        val server = parse(usLink.replace("mode=auto", "mode=stream-one")).single()
        assertEquals("stream-one", transportOf(server).getString("mode"))
    }

    @Test
    fun websocketKeepsHostHeader() {
        val ws = parse(usLink.replace("type=xhttp", "type=ws").replace("&security=reality", "&security=tls")).single()
        val t = transportOf(ws)
        assertTrue(t.getJSONObject("headers").has("Host"))
        assertFalse(t.has("host"))
    }
}

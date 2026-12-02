package ru.redpillcloud.redshift

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.redpillcloud.redshift.service.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Hysteria2ObfsTest {
    private fun parse(uri: String): SubServer {
        val method = SubscriptionClient::class.java
            .getDeclaredMethod("parseSubscriptionBody", String::class.java).apply { isAccessible = true }
        return (method.invoke(SubscriptionClient(), uri) as List<*>).single() as SubServer
    }

    private fun outbound(server: SubServer): JSONObject {
        val config = JSONObject(SingBoxConfigGenerator().generateConfig(server, 10808, "", emptyList(), false, "global", true, false, false))
        val outbounds = config.getJSONArray("outbounds")
        return (0 until outbounds.length()).map { outbounds.getJSONObject(it) }.single { it.optString("type") == "hysteria2" }
    }

    @Test fun salamanderSurvivesCacheAndReachesTheCoreConfig() {
        val parsed = parse("hy2://user:pass@198.51.100.1:53444?security=tls&sni=example.org&alpn=h3&obfs=salamander&obfs-password=a%2Bb%3Dc#Test")
        val restored = serverFromCacheObject(parsed.toCacheJson("https://example.invalid/sub")).toSubServer()
        val out = outbound(restored)
        assertEquals("user:pass", out.getString("password"))
        assertEquals(53444, out.getInt("server_port"))
        assertEquals("salamander", out.getJSONObject("obfs").getString("type"))
        assertEquals("a+b=c", out.getJSONObject("obfs").getString("password"))
    }

    @Test fun plainHysteriaHasNoObfsBlock() {
        assertFalse(outbound(parse("hy2://user:pass@198.51.100.1:52443?sni=example.org&alpn=h3#Test")).has("obfs"))
    }
}

package ru.redpillcloud.redshift

import ru.redpillcloud.redshift.model.Server
import ru.redpillcloud.redshift.service.OVERLOADED_SCORE
import ru.redpillcloud.redshift.service.RegionLoad
import ru.redpillcloud.redshift.service.SubServer
import ru.redpillcloud.redshift.service.dedupeServerArray
import ru.redpillcloud.redshift.service.endpointKey
import ru.redpillcloud.redshift.service.hideKeysFor
import ru.redpillcloud.redshift.service.isAmneziaServer
import ru.redpillcloud.redshift.service.isOlcrtcProtocol
import ru.redpillcloud.redshift.service.loadKeyFor
import ru.redpillcloud.redshift.service.loadScoreOf
import ru.redpillcloud.redshift.service.olcrtcFailoverOrder
import ru.redpillcloud.redshift.service.sameEndpointAs
import ru.redpillcloud.redshift.service.sameNamedAs
import ru.redpillcloud.redshift.service.scoreRegions
import ru.redpillcloud.redshift.service.serverFromCacheObject
import ru.redpillcloud.redshift.service.toCacheJson
import ru.redpillcloud.redshift.service.toSubServer
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Server identity, cache codec and selection rules that used to be private helpers inside
 * RedShiftState. Robolectric only because org.json is an Android stub on the plain JVM.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ServerCatalogTest {

    private fun server(
        id: String,
        name: String = id,
        protocol: String = "VLESS",
        address: String = "10.0.0.1",
        port: Int = 443,
        latency: Int = 0
    ) = Server(id = id, flag = "", name = name, protocol = protocol, address = address, port = port, latency = latency)

    @Test
    fun endpointKeyNeedsAddressAndPortAndNormalisesProtocol() {
        assertEquals("1.2.3.4:443:VLESSREALITY:ya.ru:xhttp", endpointKey("vless+reality", " 1.2.3.4 ", 443, "Ya.Ru", "xhttp"))
        assertEquals("1.2.3.4:443:TROJAN::tcp", endpointKey("trojan", "1.2.3.4", 443, "", ""))
        assertNull(endpointKey("VLESS", "", 443, "", ""))
        assertNull(endpointKey("VLESS", "1.2.3.4", 0, "", ""))
    }

    @Test
    fun serversSharingABridgeAddressButNotTheSniStayDistinct() {
        // Bridge-1 serves NL XHTTP (ya.ru), NL REALITY (vk.com) and US XHTTP (www.microsoft.com)
        // on the same 109.248.59.122:443. Before the fix only the first one survived an import.
        val nl = server("nl", name = "NL Основной 2", address = "109.248.59.122").copy(subSni = "ya.ru", subNetwork = "xhttp")
        val stealth = server("st", name = "NL Стелс 2", address = "109.248.59.122").copy(subSni = "vk.com", subNetwork = "tcp")
        val us = server("us", name = "США XHTTP", address = "109.248.59.122").copy(subSni = "www.microsoft.com", subNetwork = "xhttp")
        assertFalse(nl.sameEndpointAs(stealth))
        assertFalse(nl.sameEndpointAs(us))
        assertTrue(nl.sameEndpointAs(nl.copy(id = "rotated")))

        val arr = JSONArray()
        listOf(nl, stealth, us).forEach { arr.put(it.toSubServer().toCacheJson("https://sub")) }
        assertEquals(3, dedupeServerArray(arr).length())
    }

    @Test
    fun rotatedNodeIsRecognisedByNameWithinTheSameProtocolFamily() {
        val old = server("a", name = "NL #1", protocol = "VLESS+REALITY", address = "1.1.1.1")
        val rotated = server("b", name = "nl #1", protocol = "VLESS", address = "2.2.2.2")
        assertFalse(old.sameEndpointAs(rotated))
        assertTrue(old.sameNamedAs(rotated))
        assertFalse(old.sameNamedAs(rotated.copy(protocol = "AMNEZIAWG")))
        // A deletion must hide the rotated node too: they share the name key.
        assertTrue(hideKeysFor(old).intersect(hideKeysFor(rotated).toSet()).isNotEmpty())
    }

    @Test
    fun dedupeDropsDuplicateEndpointsThenDuplicateNamesPerSubscription() {
        val sub = SubServer(id = "x", name = "NL", protocol = "VLESS", address = "1.1.1.1", port = 443, flag = "")
        val arr = JSONArray()
            .put(sub.toCacheJson(""))                                       // stale, url-less
            .put(sub.copy(id = "y", address = "9.9.9.9").toCacheJson("https://s/1"))
            .put(sub.copy(id = "z").toCacheJson("https://s/1"))
            .put(sub.copy(id = "z2").toCacheJson("https://s/1"))            // same endpoint as z
        val out = dedupeServerArray(arr)
        val ids = (0 until out.length()).map { out.getJSONObject(it).getString("id") }
        // z2 shares z's endpoint; z then shares y's subscription + name key, first one stays.
        assertEquals(listOf("x", "y"), ids)
    }

    @Test
    fun cacheCodecRoundTripsEveryField() {
        val sub = SubServer(
            id = "id1", name = "AWG", protocol = "AMNEZIAWG", address = "5.5.5.5", port = 51820, flag = "🇳🇱",
            uuid = "u", password = "p", flow = "f", encryption = "e", network = "ws", tls = true, sni = "sni",
            publicKey = "pk", shortId = "sid", fingerprint = "firefox", privateKey = "priv", presharedKey = "psk",
            serverPublicKey = "spk", localAddress = "10.8.0.2/32", mtu = 1280, awgParams = "jc=4", dns = "1.1.1.1",
            path = "/p", host = "h", extra = "x", alpn = "h2"
        )
        val restored = serverFromCacheObject(sub.toCacheJson("https://sub", cacheId = "kept"))
        assertEquals("kept", restored.id)
        assertEquals("https://sub", restored.subscriptionUrl)
        assertEquals(sub.copy(id = "kept"), restored.toSubServer())
    }

    @Test
    fun regionScoringPushesOnlyRegionsWorseOnBothSignals() {
        val scores = scoreRegions(
            mapOf("nl" to RegionLoad(active = 3, devices = 6), "eu1" to RegionLoad(active = 5, devices = 250))
        )
        // EU has more devices but not 2x the live peers: ranked by devices, not pushed back.
        assertEquals(6, scores["nl"])
        assertEquals(250, scores["eu1"])
        val overloaded = scoreRegions(
            mapOf("nl" to RegionLoad(active = 30, devices = 300), "eu1" to RegionLoad(active = 5, devices = 250))
        )
        assertEquals(OVERLOADED_SCORE, overloaded["nl"])
    }

    @Test
    fun loadScoreFallsBackToPingWhenThereIsNoMetric() {
        val nl = server("nl", address = "37.220.1.1")
        assertEquals("nl", loadKeyFor(nl))
        assertEquals("eu1", loadKeyFor(server("o", name = "RedPill EU", address = "https://meet.x/room")))
        assertEquals(0, loadScoreOf(nl, emptyMap()))
        assertEquals(6, loadScoreOf(nl, mapOf("nl" to 6)))
        assertEquals(OVERLOADED_SCORE, loadScoreOf(server("x", address = "8.8.8.8"), mapOf("nl" to 6)))
    }

    @Test
    fun olcrtcFailoverKeepsThePickFirstAndRanksOtherOlcrtcServers() {
        val pick = server("a", protocol = "OLCRTC", address = "https://meet/redpill-olcrtc-eu1")
        val nl = server("b", protocol = "OLCRTC", address = "https://meet/redpill-olcrtc-nl", latency = 90)
        val eu = server("c", protocol = "OLCRTC", address = "https://meet/redpill-olcrtc-eu1", latency = 10)
        val vless = server("d")
        val order = olcrtcFailoverOrder(pick, listOf(pick, eu, vless, nl), mapOf("nl" to 6, "eu1" to 250))
        assertEquals(listOf("a", "b", "c"), order.map { it.id })
        assertEquals(listOf(vless), olcrtcFailoverOrder(vless, listOf(pick, vless), emptyMap()))
        assertTrue(isOlcrtcProtocol(pick))
        assertTrue(isAmneziaServer(server("w", protocol = "WG")))
    }
}

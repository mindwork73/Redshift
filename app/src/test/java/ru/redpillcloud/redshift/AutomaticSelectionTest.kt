package ru.redpillcloud.redshift

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.redpillcloud.redshift.model.Server
import ru.redpillcloud.redshift.service.AUTO_SERVER_ID
import ru.redpillcloud.redshift.service.SingBoxConfigGenerator
import ru.redpillcloud.redshift.service.SubServer
import ru.redpillcloud.redshift.service.autoSelectionCandidates
import ru.redpillcloud.redshift.service.autoSelectionOrder
import ru.redpillcloud.redshift.service.AutoFailover
import kotlinx.coroutines.runBlocking
import ru.redpillcloud.redshift.ui.RedShiftState

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutomaticSelectionTest {
    @Test fun automaticGroupUsesRealProbesAndIncludesUdpAndAmnezia() {
        val generator = SingBoxConfigGenerator()
        val uuid = "00000000-0000-0000-0000-000000000001"
        val tls = SubServer(id = "one", name = "One", protocol = "VLESS", address = "127.0.0.1", port = 443, flag = "", uuid = uuid, tls = true, sni = "example.org")
        val hy2 = tls.copy(id = "two", protocol = "Hysteria2", password = "test-password")
        val wgKey = java.util.Base64.getEncoder().encodeToString(ByteArray(32) { (it + 1).toByte() })
        val awg = tls.copy(id = "three", protocol = "AmneziaWG", privateKey = wgKey, serverPublicKey = wgKey)
        val config = JSONObject(generator.generateAutoConfig(listOf(tls, hy2, awg), routingMode = "global"))
        fun auth(cfg: JSONObject) = cfg.getJSONObject("experimental").getJSONObject("clash_api").getString("secret")
        val key = auth(config)
        assertTrue(key.matches(Regex("[0-9a-f]{64}")))
        assertTrue(key == auth(JSONObject(generator.generateConfig(tls))))
        assertTrue(key != auth(JSONObject(SingBoxConfigGenerator().generateConfig(tls))))
        val outbounds = config.getJSONArray("outbounds")
        val group = (0 until outbounds.length()).map { outbounds.getJSONObject(it) }.first { it.optString("type") == "selector" }
        assertEquals("redshift-auto", group.getString("tag"))
        assertEquals(3, group.getJSONArray("outbounds").length())
        assertEquals("hysteria2", outbounds.getJSONObject(1).getString("type"))
        assertEquals("wireguard", config.getJSONArray("endpoints").getJSONObject(0).getString("type"))
        assertEquals("redshift-auto", config.getJSONObject("route").getString("final"))
        assertEquals("redshift-auto", config.getJSONObject("dns").getJSONArray("servers").getJSONObject(0).getString("detour"))
        val dns = config.getJSONObject("dns")
        val backup = dns.getJSONArray("servers").getJSONObject(1)
        assertEquals("redshift-auto", backup.getString("detour"))
        assertEquals("https", backup.getString("type"))
        assertEquals("1.1.1.1", backup.getString("server"))
        val dnsRules = dns.getJSONArray("rules")
        assertEquals("evaluate", dnsRules.getJSONObject(0).getString("action"))
        assertEquals("NOERROR", dnsRules.getJSONObject(1).getString("response_rcode"))
        assertEquals(backup.getString("tag"), dnsRules.getJSONObject(2).getString("server"))
        assertTrue(config.getJSONObject("route").getJSONArray("rules").toString().contains("hijack-dns"))
        assertEquals("redshift-auto-0", group.getString("default"))
        // Optional integration check against the same released core version as the app.
        val core = System.getenv("REDSHIFT_TEST_CORE")
        if (!core.isNullOrBlank()) {
            val file = java.io.File.createTempFile("redshift-auto-test", ".json")
            try {
                file.writeText(config.toString())
                val process = ProcessBuilder(core, "check", "-c", file.absolutePath).redirectErrorStream(true).start()
                val output = process.inputStream.bufferedReader().readText()
                assertEquals("Core rejected automatic configuration: $output", 0, process.waitFor())
            } finally { file.delete() }
        }
    }

    @Test fun candidatesExcludeInvalidProfilesAndGhostlane() {
        val base = Server(id = "t", name = "T", flag = "", protocol = "Trojan", address = "192.0.2.1", port = 443, subPassword = "secret")
        val wgKey = java.util.Base64.getEncoder().encodeToString(ByteArray(32) { (it + 1).toByte() })
        val awg = base.copy(id = "w", protocol = "AmneziaWG", subPrivateKey = wgKey, subServerPublicKey = wgKey)
        val hy2 = base.copy(id = "h", protocol = "Hysteria2")
        val ghost = base.copy(id = "g", protocol = "OLCRTC")
        val invalid = base.copy(id = "bad", protocol = "VLESS", subUuid = "invalid")
        val badWg = awg.copy(id = "bad-wg", subPrivateKey = "invalid")
        val badPsk = awg.copy(id = "bad-psk", subPresharedKey = "invalid")
        assertEquals(listOf("t", "w", "h"), autoSelectionCandidates(listOf(base, awg, hy2, ghost, invalid, badWg, badPsk)).map { it.id })
    }

    @Test fun reserveEntriesAreTriedLast() {
        val base = Server(id = "a", name = "⚡ Авто", flag = "", protocol = "Trojan", address = "192.0.2.1", port = 443, subPassword = "secret")
        val slow = base.copy(id = "slow", name = "\uD83D\uDC22 Авто резерв")
        val city = base.copy(id = "city", name = "🇳🇱 Амстердам")
        assertEquals(listOf("a", "city", "slow"), autoSelectionOrder(listOf(base, slow, city)).map { it.id })
    }

    private class FakeApi(val alive: MutableSet<String>) : AutoFailover.Api {
        var selected: String? = null
        override suspend fun delay(tag: String) = if (tag in alive) 100 else null
        override suspend fun select(group: String, tag: String): Boolean { selected = tag; return true }
    }

    @Test fun failoverIsStickyAndFollowsPriority() = runBlocking {
        val api = FakeApi(mutableSetOf("b", "c", "r"))
        val failover = AutoFailover("auto", listOf("a", "b", "c", "r"), setOf("r"), api)
        assertEquals("b", failover.pickBest())          // first working in order, not fastest
        api.alive.add("a")
        assertFalse(failover.tick())                     // b still works: stay, even though a is back
        assertEquals("b", failover.current)
        api.alive.remove("b")
        assertFalse(failover.tick())                     // one failure is tolerated
        assertTrue(failover.tick())                      // second failure switches
        assertEquals("a", failover.current)
        api.alive.clear(); api.alive.add("r")
        failover.tick(); failover.tick()
        assertEquals("r", failover.current)              // only the reserve is left
        api.alive.add("c")
        assertFalse(failover.tick(tryLeaveReserve = false))
        assertFalse(failover.tick(tryLeaveReserve = true))
        assertEquals("r", api.selected)
        assertTrue(failover.tick()) // consecutive success on the same route
        assertEquals("c", api.selected)
    }

    @Test fun subscriptionRowsCannotBeDeletedIndividually() {
        val old = RedShiftState.servers.toList()
        val selected = RedShiftState.selectedServerId
        val row = Server(id = "sub", name = "S", flag = "", protocol = "VLESS", address = "192.0.2.1", port = 443, subscriptionUrl = "https://example.test/sub")
        try {
            RedShiftState.servers.clear(); RedShiftState.servers.add(row)
            RedShiftState.selectedServerId = AUTO_SERVER_ID
            RedShiftState.removeServer(row.id)
            assertEquals(listOf(row), RedShiftState.servers.toList())
        } finally {
            RedShiftState.servers.clear(); RedShiftState.servers.addAll(old); RedShiftState.selectedServerId = selected
        }
    }
}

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
        val outbounds = config.getJSONArray("outbounds")
        val group = (0 until outbounds.length()).map { outbounds.getJSONObject(it) }.first { it.optString("type") == "urltest" }
        assertEquals("redshift-auto", group.getString("tag"))
        assertEquals(3, group.getJSONArray("outbounds").length())
        assertEquals("hysteria2", outbounds.getJSONObject(1).getString("type"))
        assertEquals("wireguard", config.getJSONArray("endpoints").getJSONObject(0).getString("type"))
        assertEquals("redshift-auto", config.getJSONObject("route").getString("final"))
        assertEquals("redshift-auto", config.getJSONObject("dns").getJSONArray("servers").getJSONObject(0).getString("detour"))
        assertEquals("https://1.1.1.1/cdn-cgi/trace", group.getString("url"))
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

package ru.redpillcloud.redshift.service

import ru.redpillcloud.redshift.model.Server

const val AUTO_SERVER_ID = "__redshift_auto__"

private fun validWireGuardKey(key: String): Boolean =
    runCatching { android.util.Base64.decode(key, android.util.Base64.DEFAULT).size == 32 }.getOrDefault(false)

/** Only profiles the core can start independently; Ghostlane has a separate runtime. */
fun autoSelectionCandidates(servers: List<Server>): List<Server> = servers.filter { server ->
    val p = server.protocol.uppercase(java.util.Locale.ROOT)
    val addressValid = server.address.isNotBlank() && server.port in 1..65535
    val supported = when {
        p.contains("OLCRTC") -> false
        p.contains("AMNEZIA") || p.contains("AWG") || p.contains("WIREGUARD") || p == "WG" ->
            validWireGuardKey(server.subPrivateKey) && validWireGuardKey(server.subServerPublicKey) &&
                (server.subPresharedKey.isBlank() || validWireGuardKey(server.subPresharedKey))
        p.contains("VLESS") || p.contains("VMESS") -> runCatching { java.util.UUID.fromString(server.subUuid) }.isSuccess
        p.contains("TROJAN") || p.contains("HYSTERIA") || p.contains("HY2") || p.contains("SHADOWSOCKS") || p == "SS" ->
            server.subPassword.isNotBlank()
        else -> false
    }
    addressValid && supported
}

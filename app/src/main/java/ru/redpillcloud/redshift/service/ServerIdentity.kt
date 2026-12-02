package ru.redpillcloud.redshift.service

import ru.redpillcloud.redshift.model.Server
import org.json.JSONArray
import org.json.JSONObject

/*
 * Server identity and the on-disk server cache format.
 *
 * A subscription rotates node ids and IPs, so a server is recognised by a set of keys
 * (id, endpoint, protocol family + normalised name) rather than by its id alone. The same
 * keys drive cache de-duplication, "deleted server" hiding and selection carry-over, so
 * they live in one place and are shared by RedShiftState and the background refresher.
 */

/** Dedupe by exact endpoint, then by logical node name (same name = rotated/regenerated node). */
internal fun dedupeServerArray(arr: JSONArray): JSONArray {
    val survivors = mutableListOf<JSONObject>()
    val seenEndpoint = HashSet<String>()
    for (i in 0 until arr.length()) {
        val obj = arr.getJSONObject(i)
        val key = endpointKey(
            obj.optString("protocol", ""),
            obj.optString("address", ""),
            obj.optInt("port", 0),
            obj.optString("sni", ""),
            obj.optString("network", "")
        )
        if (key != null && !seenEndpoint.add(obj.optString("url", "") + "|" + key)) continue
        survivors.add(obj)
    }
    val byName = LinkedHashMap<String, MutableList<JSONObject>>()
    for (obj in survivors) {
        byName.getOrPut(nameKey(obj)) { mutableListOf() }.add(obj)
    }
    val out = JSONArray()
    val seenName = HashSet<String>()
    for (obj in survivors) {
        val nk = nameKey(obj)
        if (!seenName.add(nk)) continue
        val party = byName[nk] ?: continue
        // Prefer the row tied to a real subscription url (current), drop stale url-less artifacts.
        val winner = party.maxWithOrNull(
            compareBy({ it.optString("url", "").isNotBlank() }, { it.optString("id", "").isNotBlank() })
        ) ?: obj
        out.put(winner)
    }
    return out
}

internal fun nameKey(obj: JSONObject): String {
    val name = obj.optString("name", "").uppercase().trim().filter { it.isLetterOrDigit() || it == ' ' }.trim()
    val protoFamily = obj.optString("protocol", "").uppercase().substringBefore('+').trim()
    return obj.optString("url", "") + "|$protoFamily::$name"
}

/**
 * Endpoint identity: address, port, protocol family, TLS server name and transport.
 * The bridges multiplex several servers on one address:port and tell them apart by SNI
 * (e.g. 109.248.59.122:443 serves NL XHTTP `ya.ru`, NL REALITY `vk.com` and US XHTTP
 * `www.microsoft.com`), so address:port alone would merge different servers into one.
 */
internal fun endpointKey(protocol: String, address: String, port: Int, sni: String, network: String): String? {
    val addr = address.trim()
    val proto = protocol.uppercase().filter { it.isLetterOrDigit() }
    if (addr.isBlank() || port <= 0) return null
    val serverName = sni.trim().lowercase()
    val transport = network.trim().lowercase().ifBlank { "tcp" }
    return "$addr:$port:$proto:$serverName:$transport"
}

/**
 * Identity keys of a server used to recognise it after it comes back from the cache or
 * the subscription. The importer already treats a rotated node (same logical name, new
 * id/IP) as the same server, so a deletion has to match on the same set of keys —
 * otherwise the deleted server simply reappears once the subscription rotates its IP.
 */
internal fun hideKeysForParts(
    id: String, name: String, protocol: String, address: String, port: Int, sni: String, network: String
): List<String> {
    val keys = mutableListOf<String>()
    if (id.isNotBlank()) keys.add("id:$id")
    endpointKey(protocol, address, port, sni, network)?.let { keys.add("ep:$it") }
    val norm = name.uppercase().trim().filter { it.isLetterOrDigit() || it == ' ' }.trim()
    if (norm.isNotBlank()) {
        keys.add("nm:${protocol.uppercase().substringBefore('+').trim()}::$norm")
    }
    return keys
}

internal fun hideKeysFor(s: Server): List<String> =
    hideKeysForParts(s.id, s.name, s.protocol, s.address, s.port, s.subSni, s.subNetwork)

internal fun Server.sameEndpointAs(other: Server): Boolean {
    val mine = endpointKey(protocol, address, port, subSni, subNetwork) ?: return false
    return mine == endpointKey(other.protocol, other.address, other.port, other.subSni, other.subNetwork)
}

internal fun Server.sameNamedAs(other: Server): Boolean {
    val protoFamily = protocol.uppercase().substringBefore('+').trim()
    val otherFamily = other.protocol.uppercase().substringBefore('+').trim()
    if (protoFamily != otherFamily) return false
    if (name.isBlank() || other.name.isBlank()) return false
    return name.uppercase().trim().filter { it.isLetterOrDigit() || it == ' ' }.trim() ==
        other.name.uppercase().trim().filter { it.isLetterOrDigit() || it == ' ' }.trim()
}

internal fun serverFromCacheObject(obj: JSONObject): Server {
    return Server(
        id = obj.getString("id"),
        name = obj.optString("name", ""),
        protocol = obj.optString("protocol", ""),
        address = obj.optString("address", ""),
        port = obj.optInt("port", 443),
        flag = obj.optString("flag", "🌍"),
        subUuid = obj.optString("uuid", ""),
        subPassword = obj.optString("password", ""),
        subFlow = obj.optString("flow", ""),
        subEncryption = obj.optString("encryption", "none"),
        subNetwork = obj.optString("network", "tcp"),
        subTls = obj.optBoolean("tls", false),
        subSni = obj.optString("sni", ""),
        subPublicKey = obj.optString("publicKey", ""),
        subShortId = obj.optString("shortId", ""),
        subFingerprint = obj.optString("fingerprint", "chrome"),
        subscriptionUrl = obj.optString("url", ""),
        subPrivateKey = obj.optString("privateKey", ""),
        subPresharedKey = obj.optString("presharedKey", ""),
        subServerPublicKey = obj.optString("serverPublicKey", ""),
        subLocalAddress = obj.optString("localAddress", ""),
        subMtu = obj.optInt("mtu", 0),
        subAwgParams = obj.optString("awgParams", ""),
        subDns = obj.optString("dns", ""),
        subPath = obj.optString("path", ""),
        subHost = obj.optString("host", ""),
        subExtra = obj.optString("extra", ""),
        subAlpn = obj.optString("alpn", ""),
        subObfs = obj.optString("obfs", ""),
        subObfsPassword = obj.optString("obfsPassword", "")
    )
}

internal fun Server.toSubServer(): SubServer {
    return SubServer(
        id = id,
        name = name,
        protocol = protocol,
        address = address,
        port = port,
        flag = flag,
        uuid = subUuid,
        password = subPassword,
        flow = subFlow,
        encryption = subEncryption,
        network = subNetwork,
        tls = subTls,
        sni = subSni,
        publicKey = subPublicKey,
        shortId = subShortId,
        fingerprint = subFingerprint,
        privateKey = subPrivateKey,
        presharedKey = subPresharedKey,
        serverPublicKey = subServerPublicKey,
        localAddress = subLocalAddress,
        mtu = subMtu,
        awgParams = subAwgParams,
        dns = subDns,
        path = subPath,
        host = subHost,
        extra = subExtra,
        alpn = subAlpn,
        obfs = subObfs,
        obfsPassword = subObfsPassword
    )
}

/** Serialises an imported server into the cache row format read back by [serverFromCacheObject]. */
internal fun SubServer.toCacheJson(subscriptionUrl: String, cacheId: String = id): JSONObject =
    JSONObject().apply {
        put("id", cacheId)
        put("name", name)
        put("protocol", protocol)
        put("address", address)
        put("port", port)
        put("flag", flag)
        put("uuid", uuid)
        put("password", password)
        put("flow", flow)
        put("encryption", encryption)
        put("network", network)
        put("tls", tls)
        put("sni", sni)
        put("publicKey", publicKey)
        put("shortId", shortId)
        put("fingerprint", fingerprint)
        put("privateKey", privateKey)
        put("presharedKey", presharedKey)
        put("serverPublicKey", serverPublicKey)
        put("localAddress", localAddress)
        put("mtu", mtu)
        put("awgParams", awgParams)
        put("dns", dns)
        put("path", path)
        put("host", host)
        put("extra", extra)
        put("alpn", alpn)
        put("obfs", obfs)
        put("obfsPassword", obfsPassword)
        put("url", subscriptionUrl)
    }

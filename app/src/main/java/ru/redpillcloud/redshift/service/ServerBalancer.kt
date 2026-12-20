package ru.redpillcloud.redshift.service

import ru.redpillcloud.redshift.model.Server
import java.util.Locale

/*
 * Server selection rules: region detection, balancer load scoring, auto-select and the
 * olcRTC failover order. Pure functions over the server list and the load map, so they
 * can be unit-tested and reused outside the Android UI state.
 */

/** Score of a server the balancer has no metric for: behind every known region. */
internal const val OVERLOADED_SCORE = Int.MAX_VALUE

/** Region token bounded by separators, so "Premium" does not read as "eu". */
private val REGION_TOKEN = Regex("(?i)(?:^|[-_/.\\s])(nl|eu1|eu|de|us|uk|sg)(?:$|[-_/.\\s])")

/**
 * Turn the raw API metric into the score used by the auto-select.
 *
 * Issued devices are the primary signal: they say how much spare capacity a region
 * still has, and NL (6 devices) has far more of it than EU (250) even though their
 * live peer counts are comparable — which is exactly the imbalance this selection
 * exists to correct. A region is only pushed behind every other region when it is
 * worse on BOTH signals (at least as many devices and more than twice the live
 * peers), so a small region that happens to have a couple of busy peers is not
 * mistaken for a full one.
 */
internal fun scoreRegions(raw: Map<String, RegionLoad>): Map<String, Int> {
    if (raw.isEmpty()) return emptyMap()
    val overloaded = raw.filter { (region, me) ->
        me.active >= 0 && raw.any { (other, theirs) ->
            other != region &&
                theirs.active >= 0 &&
                theirs.devices <= me.devices &&
                me.active > 2 * theirs.active
        }
    }.keys
    return raw.mapValues { (region, load) ->
        if (region in overloaded) OVERLOADED_SCORE else load.devices.coerceAtLeast(0)
    }
}

/**
 * Maps a server onto a balancer region key ("nl" / "eu1"), or "" when it belongs to
 * no region we track.
 *
 * Plain VPN rows carry an IP, which [deriveRegionFromAddress] already handles. The
 * olcRTC rows do not — their address is a room URL
 * (https://meet.egovm.ru/redpill-olcrtc-nl) — so for those the region token is
 * matched in the room URL and in the server name instead.
 */
internal fun loadKeyFor(s: Server): String {
    val region = deriveRegionFromAddress(s.address).ifBlank {
        regionTokenIn("${s.address} ${s.name}")
    }
    return when (region) {
        "NL" -> "nl"
        "EU" -> "eu1"
        else -> region.lowercase(Locale.US)
    }
}

/** "…-nl", "…/eu1…", "RedPill EU" → NL / EU / …, anything else → "". */
internal fun regionTokenIn(text: String): String {
    val m = REGION_TOKEN.find(text) ?: return ""
    return when (m.groupValues[1].lowercase(Locale.US)) {
        "nl" -> "NL"
        "eu", "eu1", "de" -> "EU"
        "us" -> "US"
        "uk" -> "UK"
        "sg" -> "SG"
        else -> ""
    }
}

internal fun deriveRegionFromAddress(address: String): String {
    val ip = address.trim()
    return when {
        ip.startsWith("37.220.") -> "NL"
        ip.startsWith("217.156.") -> "EU"
        ip.contains("amsterdam") || ip.contains("nl.") -> "NL"
        ip.contains("frankfurt") || ip.contains("de.") || ip.contains("eu.") -> "EU"
        ip.contains("us.") || ip.contains("usa") -> "US"
        ip.contains("uk.") || ip.contains("gb.") -> "UK"
        ip.contains("sg.") -> "SG"
        else -> ""
    }
}

internal fun flagFromRegion(region: String): String = SubscriptionClient.flagForRegion(region)

internal fun isAmneziaServer(server: Server?): Boolean {
    val p = server?.protocol?.uppercase() ?: return false
    return p.contains("AMNEZIA") || p.contains("AWG") || p.contains("WIREGUARD") || p == "WG"
}

fun isOlcrtcProtocol(s: Server?): Boolean =
    s?.protocol?.uppercase(Locale.US)?.contains("OLCRTC") == true

/**
 * Score of a single server. A server whose region has no metric gets
 * [OVERLOADED_SCORE] so it never beats a region we actually have data for — but
 * when no metric is available at all every score is 0 and the comparison collapses
 * to the old fastest-ping behaviour.
 */
internal fun loadScoreOf(s: Server, serverLoad: Map<String, Int>): Int {
    if (serverLoad.isEmpty()) return 0
    return serverLoad[loadKeyFor(s)] ?: OVERLOADED_SCORE
}

/**
 * olcRTC connect failover order: the picked server first, then every other olcRTC
 * server ranked by the same balancer order the auto-select uses. Non-olcRTC servers
 * get a single-element list so a manual pick of another protocol is never overridden.
 *
 * olcRTC rooms sit on third-party meet services, so one of them can be unreachable
 * or flaky for a given operator while another is fine — the client has to move on
 * by itself instead of leaving the user with a dead tunnel.
 */
internal fun olcrtcFailoverOrder(selected: Server, all: List<Server>, serverLoad: Map<String, Int>): List<Server> {
    if (!isOlcrtcProtocol(selected)) return listOf(selected)
    val ranked = all
        .filter { isOlcrtcProtocol(it) && it.id != selected.id && it.subscriptionUrl == selected.subscriptionUrl }
        .sortedWith(compareBy({ loadScoreOf(it, serverLoad) }, { it.latency }))
    return listOf(selected) + ranked
}

/** Flag emoji for a server: its own flag, a flag in its name, or one derived from name/address. */
fun serverFlagFor(server: Server?): String {
    if (server == null) return ""
    if (server.flag.codePoints().filter { it in 0x1F1E6..0x1F1FF }.count() == 2L) return server.flag
    val codepoints = server.name.codePoints().toArray()
    for (i in 0 until codepoints.size - 1) {
        if (codepoints[i] in 0x1F1E6..0x1F1FF && codepoints[i + 1] in 0x1F1E6..0x1F1FF) {
            return String(Character.toChars(codepoints[i])) + String(Character.toChars(codepoints[i + 1]))
        }
    }
    val name = server.name.lowercase(Locale.ROOT)
    val regions = listOf(
        "RU" to listOf("ru", "russia", "росси", "москв"),
        "NL" to listOf("nl", "netherlands", "нидерланд", "амстердам"),
        "DE" to listOf("de", "germany", "герман", "франкфурт"),
        "US" to listOf("us", "usa", "united states", "сша"),
        "UK" to listOf("uk", "gb", "britain", "великобрит"),
        "MD" to listOf("md", "moldova", "молдов"),
        "TR" to listOf("tr", "turkey", "турци"),
        "SG" to listOf("sg", "singapore", "сингапур")
    )
    val region = regions.firstOrNull { (_, aliases) -> aliases.any { alias ->
        if (alias.length == 2) Regex("(?<![a-z])" + alias + "(?![a-z])").containsMatchIn(name)
        else name.contains(alias)
    } }?.first ?: SubscriptionClient.deriveRegionFromAddress(server.address)
    return flagFromRegion(region)
}

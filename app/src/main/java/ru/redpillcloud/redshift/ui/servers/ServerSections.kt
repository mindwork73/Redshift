package ru.redpillcloud.redshift.ui.servers

import ru.redpillcloud.redshift.model.Server
import ru.redpillcloud.redshift.service.isAmneziaServer
import java.util.Locale

/** Sections of the Servers tab, in display order. */
internal enum class ServerSection(val titleKey: String) {
    SUBSCRIPTION("servers_section_subscription"),
    AMNEZIA("servers_section_amnezia"),
    WHITELIST("whitelist_servers"),
    OTHER("servers_section_other")
}

/** Servers whose name marks them as a whitelist ("БС"/"BS"), plus any olcRTC (Ghostlane) connection. */
internal fun isWhitelistServer(server: Server): Boolean {
    val name = server.name.uppercase(Locale.US)
    val protocol = server.protocol.uppercase(Locale.US)
    return name.contains("БС") || name.contains("BS") || protocol.contains("OLCRTC")
}

/** The subscription's "⚡ Авто | Умное подключение" entry: always shown first, as in Happ. */
internal fun isAutoServer(server: Server): Boolean {
    val name = server.name.uppercase(Locale.ROOT)
    return name.contains("⚡") || name.contains("АВТО") || name.contains("AUTO")
}

internal fun sectionOf(server: Server): ServerSection = when {
    isWhitelistServer(server) -> ServerSection.WHITELIST
    isAmneziaServer(server) -> ServerSection.AMNEZIA
    server.subscriptionUrl.isNotBlank() -> ServerSection.SUBSCRIPTION
    else -> ServerSection.OTHER
}

/**
 * Groups the server list into sections. Inside a section the original order is kept — for
 * a subscription that is the order the subscription itself lists its servers in. With
 * "sort by ping" the measured servers come first by latency; the auto entry stays on top
 * either way. Empty sections are left out.
 */
internal fun groupServers(servers: List<Server>, sortByPing: Boolean): List<Pair<ServerSection, List<Server>>> {
    val bySection = servers.groupBy(::sectionOf)
    return ServerSection.values().mapNotNull { section ->
        val list = bySection[section].orEmpty()
        if (list.isEmpty()) return@mapNotNull null
        val ordered = list.sortedWith(
            compareBy<Server> { !isAutoServer(it) }
                .thenBy { if (sortByPing && it.latency > 0) it.latency else Int.MAX_VALUE }
        )
        section to ordered
    }
}

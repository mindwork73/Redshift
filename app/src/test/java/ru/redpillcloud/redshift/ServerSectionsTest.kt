package ru.redpillcloud.redshift

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.redpillcloud.redshift.model.Server
import ru.redpillcloud.redshift.ui.servers.ServerSection
import ru.redpillcloud.redshift.ui.servers.groupServers

class ServerSectionsTest {

    private fun s(id: String, name: String, protocol: String = "VLESS", sub: String = "https://sub", latency: Int = 0) =
        Server(id = id, flag = "", name = name, protocol = protocol, address = "1.1.1.1", port = 443,
            latency = latency, subscriptionUrl = sub)

    // Order as the subscription lists it (same as Happ shows it).
    private val list = listOf(
        s("awg", "Мой AWG ключ", protocol = "AMNEZIAWG", sub = ""),
        s("auto", "⚡ Авто | Умное подключение", protocol = "TROJAN", latency = 300),
        s("nl1", "🇳🇱 Нидерланды · Основной", latency = 80),
        s("nl3", "🇳🇱 Нидерланды · Турбо", protocol = "HYSTERIA2", latency = 40),
        s("bs", "🇷🇺 БС · Москва"),
        s("ghost", "Ghostlane", protocol = "OLCRTC"),
        s("manual", "мой vless", sub = "")
    )

    @Test
    fun sectionsComeInFixedOrderAndKeepSubscriptionOrder() {
        val g = groupServers(list, sortByPing = false)
        assertEquals(
            listOf(ServerSection.SUBSCRIPTION, ServerSection.AMNEZIA, ServerSection.WHITELIST, ServerSection.OTHER),
            g.map { it.first }
        )
        assertEquals(listOf("auto", "nl1", "nl3"), g[0].second.map { it.id })
        assertEquals(listOf("bs", "ghost"), g[2].second.map { it.id })
    }

    @Test
    fun sortByPingKeepsAutoOnTop() {
        val g = groupServers(list, sortByPing = true)
        assertEquals(listOf("auto", "nl3", "nl1"), g[0].second.map { it.id })
    }
}

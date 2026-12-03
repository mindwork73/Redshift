package ru.redpillcloud.redshift

import ru.redpillcloud.redshift.model.ConnectionState
import ru.redpillcloud.redshift.model.Server
import ru.redpillcloud.redshift.ui.RedShiftState
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RefreshWhileConnectedTest {
    private val url = "https://example.invalid/sub"
    private val active = Server(id = "a", flag = "", name = "NL One", protocol = "VLESS", address = "198.51.100.1", port = 443, subscriptionUrl = url)
    private lateinit var oldServers: List<Server>
    private lateinit var oldState: ConnectionState
    private lateinit var oldSelected: String

    private fun row(id: String, name: String, address: String) = JSONObject().put("url", url).put("id", id)
        .put("name", name).put("protocol", "VLESS").put("address", address).put("port", 443)

    @Before fun setUp() {
        oldServers = RedShiftState.servers.toList()
        oldState = RedShiftState.connectionState
        oldSelected = RedShiftState.selectedServerId
        RedShiftState.servers.clear()
        RedShiftState.servers.add(active)
        RedShiftState.selectedServerId = "a"
        RedShiftState.connectionState = ConnectionState.CONNECTED
    }

    @After fun tearDown() {
        RedShiftState.connectionState = oldState
        RedShiftState.selectedServerId = oldSelected
        RedShiftState.servers.clear()
        RedShiftState.servers.addAll(oldServers)
    }

    @Test fun newServerAppearsAndActiveRowIsKept() {
        val json = JSONArray().put(row("a", "NL One", "198.51.100.9")).put(row("b", "NL Two", "198.51.100.2")).toString()
        assertTrue(RedShiftState.applyCacheWhileConnected(json, emptySet()))
        assertEquals(listOf("a", "b"), RedShiftState.servers.map { it.id })
        assertEquals(active, RedShiftState.servers.first())
        assertEquals("a", RedShiftState.selectedServerId)
    }

    @Test fun activeServerDroppedBySubscriptionStaysUntilDisconnect() {
        assertTrue(RedShiftState.applyCacheWhileConnected(JSONArray().put(row("b", "NL Two", "198.51.100.2")).toString(), emptySet()))
        assertEquals(listOf("b", "a"), RedShiftState.servers.map { it.id })
    }

    @Test fun nothingChangesWhileConnecting() {
        RedShiftState.connectionState = ConnectionState.CONNECTING
        assertFalse(RedShiftState.applyCacheWhileConnected(JSONArray().put(row("b", "NL Two", "198.51.100.2")).toString(), emptySet()))
        assertEquals(listOf(active), RedShiftState.servers.toList())
    }
}

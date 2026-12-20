package ru.redpillcloud.redshift

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.redpillcloud.redshift.model.Server
import ru.redpillcloud.redshift.service.*
import ru.redpillcloud.redshift.ui.RedShiftState

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutoSourceTest {
    private val a = Server(id = "a", flag = "", name = "A", protocol = "Trojan", address = "192.0.2.1",
        port = 443, subscriptionUrl = "https://example.test/sub/sensitive", subPassword = "sample")
    private val b = a.copy(id = "b", name = "B", address = "192.0.2.2")
    private val work = b.copy(id = "work", subscriptionUrl = "https://example.test/sub/another")
    private val key = b.copy(id = "manual", subscriptionUrl = "vpn://sensitive")
    private val all = listOf(a,b,work,key)
    @Test fun staysPinnedAcrossReorderAndRefresh() {
        val options = autoSources(all)
        assertEquals(3, options.size)
        assertEquals(listOf(2,1,1),options.map { it.count })
        assertFalse(options.toString().contains("sensitive"))
        assertNull(options.last().host)
        val id = options.first().choice
        assertTrue(id.isAutoChoice())
        assertEquals(listOf(b,a), scopedAutoOrder(id, all.reversed()))
        val renewed = a.copy(id="renewed",port=7443)
        assertEquals(listOf(renewed), scopedAutoOrder(id,listOf(work,renewed,key)))
        assertTrue(scopedAutoOrder(id,listOf(work,key)).isEmpty())
        assertTrue(scopedAutoOrder(id.dropLast(2),all).isEmpty())
        assertEquals(all,scopedAutoOrder(AUTO_SERVER_ID,all))
        assertEquals(listOf(key),scopedAutoOrder(options.last().choice,all))
    }
    @Test fun removingOtherSubscriptionDoesNotReplaceChoice() {
        val before = RedShiftState.servers.toList()
        val selected = RedShiftState.selectedServerId
        try {
            RedShiftState.servers.clear()
            RedShiftState.servers.addAll(all)
            RedShiftState.selectedServerId = autoSources(all).first().choice
            assertEquals(AUTO_SERVER_ID,RedShiftState.getSelectedServer()?.id)
            RedShiftState.servers.remove(work)
            assertEquals(AUTO_SERVER_ID,RedShiftState.getSelectedServer()?.id)
            RedShiftState.servers.removeAll(listOf(a,b))
            assertNull(RedShiftState.getSelectedServer())
        } finally {
            RedShiftState.servers.clear()
            RedShiftState.servers.addAll(before)
            RedShiftState.selectedServerId = selected
        }
    }
    @Test fun manualRoomReservesDoNotMixSources() {
        val rooms = all.map { it.copy(protocol="OLCRTC") }
        val ordered = olcrtcFailoverOrder(rooms.first(),rooms,emptyMap())
        assertEquals(listOf("a","b"),ordered.map { it.id })
    }
}

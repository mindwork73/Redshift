package ru.redpillcloud.redshift

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.redpillcloud.redshift.service.SettingsStore
import ru.redpillcloud.redshift.service.SubscriptionRefresher

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RefreshIdentityTest {
    private fun exercise(old: List<Triple<String,String,Int>>, next: List<Pair<String,Int>>,
                         other: String? = null): Map<String,String> = runBlocking {
        val store = SettingsStore(ApplicationProvider.getApplicationContext())
        val socket = java.net.ServerSocket(0,1,java.net.InetAddress.getByName("127.0.0.1")).apply { soTimeout=10000 }
        val url="http://127.0.0.1:${socket.localPort}/fixture"
        val body=next.joinToString("\n") { (name,n) -> "vless://test@198.51.100.$n:443#$name" }.toByteArray()
        val responder=kotlin.concurrent.thread(isDaemon=true) {
            socket.accept().use { peer ->
                peer.soTimeout=5000
                val reader=peer.getInputStream().bufferedReader()
                while (true) { val line=reader.readLine() ?: break; if (line.isEmpty()) break }
                peer.getOutputStream().apply {
                    write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    write(body); flush()
                }
            }
        }
        try {
            val existing=JSONArray()
            fun row(id:String,name:String,n:Int,source:String) {
                existing.put(JSONObject().put("url",source).put("name",name).put("id",id)
                    .put("address","198.51.100.$n").put("port",443).put("protocol","VLESS"))
            }
            if (other!=null) row(other,"Other",5,"https://other.invalid/sub")
            old.forEach { (id,name,n) -> row(id,name,n,url) }
            store.setSubscriptionUrl(url)
            store.setCachedServersJson(existing.toString())
            assertTrue(SubscriptionRefresher.refreshOne(store,url))
            val items=JSONArray(store.cachedServersJson.first())
            val rows=(0 until items.length()).map { items.getJSONObject(it) }
            assertEquals(next.size+(if (other==null) 0 else 1),rows.size)
            assertEquals(rows.size,rows.map { it.getString("id") }.toSet().size)
            rows.associate { it.getString("name") to it.getString("id") }
        } finally { socket.close();responder.join(1500) }
    }
    @Test fun rotatedNameDoesNotStealExactEndpoint() {
        val ids=exercise(listOf(Triple("saved","One",1)),listOf("One" to 3,"Two" to 1))
        assertEquals("saved",ids["Two"])
        assertNotEquals("saved",ids["One"])
    }
    @Test fun swappedEndpointsSurviveInBothOrders() {
        val ids=exercise(listOf(Triple("a","One",1),Triple("b","Two",2)),listOf("One" to 2,"Two" to 1))
        assertEquals(mapOf("One" to "b","Two" to "a"),ids)
    }
    @Test fun duplicateIdFromOldCacheIsRepaired() {
        val ids=exercise(listOf(Triple("saved","One",1),Triple("saved","Two",2)),listOf("Two" to 2,"One" to 1))
        assertEquals("saved",ids["One"])
    }
    @Test fun independentSourceKeepsItsId() {
        val ids=exercise(listOf(Triple("same","One",1)),listOf("One" to 1),"same")
        assertEquals("same",ids["Other"])
    }
    @Test fun removedEndpointAndStableNameKeepIdentity() {
        assertEquals(mapOf("One" to "saved"),exercise(listOf(Triple("saved","One",1)),listOf("One" to 8)))
    }
}

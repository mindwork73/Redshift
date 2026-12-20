package ru.redpillcloud.redshift

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.redpillcloud.redshift.service.*

/** Optional host-core integration. All test destinations are local. Never install a TUN. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutoCoreLabTest {
    @Test fun ruleListAndLiveSelector() {
        val binary = System.getenv("REDSHIFT_TEST_CORE")?.takeIf { it.isNotBlank() } ?: return
        val session = ControllerSession()
        val sample = SubServer(id="a", name="A", flag="", address="127.0.0.1", port=443,
            protocol="VLESS", sni="example.invalid", tls=true,
            uuid="00000000-0000-0000-0000-000000000001", password="fixture")
        val profiles = List(15) { i ->
            when (i % 4) {
                1 -> sample.copy(protocol="HYSTERIA2")
                2 -> sample.copy(protocol="Trojan")
                3 -> sample.copy(network="xhttp")
                else -> sample
            }.copy(id="id$i", name="test$i", port=if (i==1) 52443 else 20000+i)
        }
        // Relative path to avoid interpreting a drive letter as a URI scheme.
        val assets = File("src/main/assets")
        check(File(assets, "geoip-ru.srs").isFile)
        val config = JSONObject(SingBoxConfigGenerator(session).generateAutoConfig(profiles, assets.invariantSeparatorsPath, routingMode="rule"))
        val group = config.getJSONArray("outbounds").getJSONObject(15)
        val tags = profiles.indices.map { "redshift-auto-$it" }
        assertEquals(tags, tags.indices.map { group.getJSONArray("outbounds").getString(it) })
        val file = File.createTempFile("auto-core-test-", ".json")
        val local = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        local.createContext("/") { req ->
            Thread.sleep(22)
            req.sendResponseHeaders(204,-1)
            req.close()
        }
        local.start()
        try {
            file.writeText(config.toString())
            val syntax = ProcessBuilder(binary,"check","-c",file.path).redirectErrorStream(true).start()
            try {
                assertTrue(syntax.waitFor(15,TimeUnit.SECONDS))
                assertEquals(syntax.inputStream.bufferedReader().readText().takeLast(900),0,syntax.exitValue())
            } finally { syntax.destroyForcibly() }
            // Keep the generated controller + selector. Only run with local stand-ins.
            val loop = "127.0.0.1"
            val port = ServerSocket(0,1,java.net.InetAddress.getByName(loop)).use { it.localPort }
            val exp = config.getJSONObject("experimental")
            exp.getJSONObject("clash_api").put("external_controller","$loop:$port")
            val outs = JSONArray().put(group)
            fun outbound(type:String,tag:String) = JSONObject().put("type",type).put("tag",tag)
            outs.put(outbound("direct","healthy")).put(outbound("block","down"))
            outs.put(outbound("selector",tags.first()).put("outbounds",JSONArray(listOf("healthy","down"))))
            for (tag in tags.drop(1).dropLast(1)) outs.put(outbound("block",tag))
            outs.put(outbound("direct",tags.last()))
            file.writeText(JSONObject().put("outbounds",outs).put("experimental",exp).toString())
            val proc = ProcessBuilder(binary,"run","-c",file.path).directory(file.parentFile)
                .redirectErrorStream(true).start()
            kotlin.concurrent.thread(isDaemon = true) { runCatching { proc.inputStream.bufferedReader().useLines { it.forEach { _ -> } } } }
            try {
                val url = "http://$loop:${local.address.port}/"
                val api = ClashApi(session,port,url,1500,url)
                val label = group.getString("tag")
                val auto = AutoFailover(label,tags,setOf(tags.last()),api)
                val client = session.client(port).build()
                fun route():String = client.newCall(Request.Builder().url("http://$loop:$port/proxies/$label").build())
                    .execute().use { r -> check(r.isSuccessful); JSONObject(r.body!!.string()).getString("now") }
                for (i in 1..50) {
                    check(proc.isAlive)
                    if (runCatching { route() }.isSuccess) break
                    Thread.sleep(100)
                }
                runBlocking {
                    assertEquals(tags.first(),auto.pickBest())
                    assertEquals(tags.first(),route())
                    assertTrue(api.select(tags.first(),"down"))
                    assertFalse(auto.tick())
                    assertEquals(tags.first(),route())
                    assertTrue(auto.tick())
                    assertEquals(tags.last(),route())
                    assertTrue(api.select(tags.first(),"healthy"))
                    assertFalse(auto.tick(tryLeaveReserve=true))
                    assertEquals(tags.last(),route())
                    assertTrue(auto.tick())
                    assertEquals(tags.first(),route())
                }
            } finally {
                proc.destroyForcibly()
                proc.waitFor(5,TimeUnit.SECONDS)
            }
        } finally {
            local.stop(0)
            file.delete()
        }
    }
}

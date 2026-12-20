package ru.redpillcloud.redshift

import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.redpillcloud.redshift.service.*

/** Real selector, fixed loopback destination, no TUN and no external network. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutoTransferLabTest {
    @Test fun sharedExitFailureAndRecovery() {
        val binary = System.getenv("REDSHIFT_TEST_CORE")?.takeIf { it.isNotBlank() } ?: return
        val loop = "127.0.0.1"
        val payload = ByteArray(128 * 1024) { (it * 31).toByte() }
        val server = HttpServer.create(InetSocketAddress(loop, 0), 0)
        server.createContext("/") { req ->
            try {
                if (req.requestURI.path == "/data") {
                    req.sendResponseHeaders(200, payload.size.toLong())
                    req.responseBody.use { it.write(payload) }
                } else {
                    Thread.sleep(25)
                    req.sendResponseHeaders(204, -1)
                }
            } finally { req.close() }
        }
        val directory = java.nio.file.Files.createTempDirectory("auto-transfer-").toFile()
        val file = File(directory, "test.json")
        server.start()
        try {
            val controller = ControllerSession()
            val profile = SubServer(id="test", name="local", flag="", address=loop, port=443,
                protocol="Trojan", sni="example.invalid", tls=true, uuid="", password="fixture")
            val cfg = JSONObject(SingBoxConfigGenerator(controller).generateAutoConfig(
                List(17) { profile.copy(id="s$it", port=20000+it) }, "src/main/assets"))
            val group = cfg.getJSONArray("outbounds").getJSONObject(17)
            val groupName = group.getString("tag")
            val names = (0..16).map { group.getJSONArray("outbounds").getString(it) }
            fun port() = ServerSocket(0, 1, InetAddress.getByName(loop))
            val (apiPort, dataPort) = port().use { a -> port().use { b -> a.localPort to b.localPort } }
            val exp = cfg.getJSONObject("experimental")
            exp.getJSONObject("clash_api").put("external_controller", "$loop:$apiPort")
            val outs = JSONArray().put(group)
            fun add(type: String, tag: String, vararg choices: String) {
                val dest = JSONObject().put("type", type).put("tag", tag)
                if (choices.isNotEmpty()) dest.put("outbounds", JSONArray(choices.toList()))
                outs.put(dest)
            }
            add("direct", "up")
            add("block", "down")
            add("selector", "eu", "up", "down")
            // Three nominally different routes depend on a single exit.
            for (name in names.take(3)) add("selector", name, "eu")
            add("selector", names[3], "up", "down")
            for (name in names.drop(4).dropLast(1)) add("block", name)
            add("direct", names.last())
            val incoming = JSONObject().put("type", "direct").put("listen", loop)
                .put("listen_port", dataPort).put("network", "tcp")
                .put("override_address", loop).put("override_port", server.address.port)
            val isolated = JSONObject().put("experimental", exp).put("outbounds", outs)
                .put("inbounds", JSONArray().put(incoming)).put("route", JSONObject().put("final", groupName))
            file.writeText(isolated.toString())
            val proc = ProcessBuilder(binary, "run", "-c", file.path).directory(directory)
                .redirectErrorStream(true).start()
            kotlin.concurrent.thread(isDaemon=true) {
                runCatching { proc.inputStream.bufferedReader().useLines { it.forEach { _ -> } } }
            }
            try {
                val health = "http://$loop:${server.address.port}"
                val api = ClashApi(controller, apiPort, "$health/first", 1500, "$health/second")
                val auto = AutoFailover(groupName, names, setOf(names.last()), api)
                val ctl = controller.client(apiPort).build()
                val http = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY)
                    .retryOnConnectionFailure(false).followRedirects(false)
                    .callTimeout(2, TimeUnit.SECONDS).build()
                fun route() = ctl.newCall(Request.Builder().url("http://$loop:$apiPort/proxies/$groupName").build())
                    .execute().use { check(it.isSuccessful); JSONObject(it.body!!.string()).getString("now") }
                fun delivered() = runCatching {
                    http.newCall(Request.Builder().url("http://$loop:$dataPort/data")
                        .header("Connection", "close").build()).execute().use {
                        it.code == 200 && payload.contentEquals(it.body!!.bytes())
                    }
                }.getOrDefault(false)
                for (i in 1..50) {
                    check(proc.isAlive)
                    if (runCatching { route() }.isSuccess) break
                    Thread.sleep(100)
                }
                runBlocking {
                    assertEquals(names.first(), auto.pickBest())
                    assertTrue(delivered())
                    assertTrue(api.select("eu", "down"))
                    assertFalse(delivered())
                    assertFalse(auto.tick())
                    assertEquals(names.first(), route())
                    assertTrue(auto.tick())
                    assertEquals(names[3], route())
                    assertTrue(delivered())
                    assertTrue(api.select(names[3], "down"))
                    assertFalse(delivered())
                    assertFalse(auto.tick())
                    assertTrue(auto.tick())
                    assertEquals(names.last(), route())
                    assertTrue(delivered())
                    assertTrue(api.select("eu", "up"))
                    assertFalse(auto.tick(tryLeaveReserve=true))
                    assertEquals(names.last(), route())
                    assertTrue(delivered())
                    assertTrue(auto.tick())
                    assertEquals(names.first(), route())
                    assertTrue(delivered())
                }
            } finally {
                proc.destroyForcibly()
                proc.waitFor(5, TimeUnit.SECONDS)
            }
        } finally {
            server.stop(0)
            file.delete()
            directory.delete()
        }
    }
}

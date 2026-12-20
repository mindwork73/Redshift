package ru.redpillcloud.redshift

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.redpillcloud.redshift.service.AutoFailover
import ru.redpillcloud.redshift.service.ClashApi
import ru.redpillcloud.redshift.service.ControllerSession

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutoRouteHealthTest {
    private fun overlappingChecks(secondaryHealthy: Boolean) = runBlocking {
        val local = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val workers = java.util.concurrent.Executors.newFixedThreadPool(3)
        val observed = java.util.concurrent.CountDownLatch(1)
        val unblock = java.util.concurrent.CountDownLatch(1)
        val hits = CopyOnWriteArrayList<String>()
        local.executor = workers
        local.createContext("/") { req ->
            try {
                req.requestBody.close()
                val first = "1.1.1.1/" in URLDecoder.decode(req.requestURI.rawQuery, "UTF-8")
                hits.add(if (first) "first" else "second")
                if (first) {
                    if (secondaryHealthy) unblock.await(6, java.util.concurrent.TimeUnit.SECONDS)
                    else {
                        if (!observed.await(5, java.util.concurrent.TimeUnit.SECONDS)) return@createContext
                        Thread.sleep(150)
                    }
                } else {
                    observed.countDown()
                    if (!secondaryHealthy) {
                        req.sendResponseHeaders(503, -1)
                        return@createContext
                    }
                }
                val data = if (first) """{"delay":83}""" else """{"delay":51}"""
                req.sendResponseHeaders(200, data.length.toLong())
                req.responseBody.use { it.write(data.toByteArray()) }
            } finally { req.close() }
        }
        local.start()
        try {
            val real = ClashApi(session, port = local.address.port)
            val actual = kotlinx.coroutines.withTimeout(3_500) { real.delay("primary") }
            assertEquals(if (secondaryHealthy) 51 else 83, actual)
            assertEquals(listOf("first", "second"), hits.toList())
        } finally {
            unblock.countDown()
            local.stop(0)
            workers.shutdownNow()
        }
    }

    @Test fun healthyAlternativeCanWinWhilePrimaryIsStalled() = overlappingChecks(true)
    @Test fun earlySecondaryFailureKeepsSlowPrimaryAlive() = overlappingChecks(false)

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val calls = CopyOnWriteArrayList<String>()
    private val unavailable = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val session = ControllerSession()
    private val api: ClashApi
    private val auto: AutoFailover

    init {
        server.createContext("/") { req ->
            if (req.requestHeaders.getFirst("Authorization") != "Bearer " + session.config().getString("secret")) {
                req.sendResponseHeaders(401, -1)
                req.close()
                return@createContext
            }
            val route = req.requestURI.path.split('/')[2]
            val url = URLDecoder.decode(req.requestURI.rawQuery.orEmpty(), "UTF-8")
            val target = when {
                "1.1.1.1/" in url -> "first"
                "connectivitycheck.gstatic.com/generate_204" in url -> "second"
                else -> "unknown"
            }
            val key = if (req.requestMethod == "PUT") "select" else "$route/$target"
            calls.add(key)
            req.requestBody.close()
            val status = when {
                key in unavailable -> 503
                key == "select" -> 204
                key == "redirect/first" -> 302
                else -> 200
            }
            if (status == 302) req.responseHeaders.add("Location", "/proxies/unexpected/delay")
            req.responseHeaders.add("Connection", "close")
            val data = """{"delay":42}""".toByteArray()
            req.sendResponseHeaders(status, if (status == 200) data.size.toLong() else -1)
            if (status == 200) req.responseBody.use { it.write(data) }
            req.close()
        }
        server.start()
        api = ClashApi(session, port = server.address.port, timeoutMs = 1000)
        auto = AutoFailover("auto", listOf("primary", "reserve"), setOf("reserve"), api)
    }

    @After fun done() { server.stop(0) }

    @Test fun stalledControllerRequestDoesNotDelayAHealthyFirstRoute() = runBlocking {
        val local = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val workers = java.util.concurrent.Executors.newFixedThreadPool(3)
        val waiting = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        local.executor = workers
        local.createContext("/") { req ->
            try {
                req.requestBody.close()
                if (req.requestMethod == "PUT") {
                    req.sendResponseHeaders(204, -1)
                } else if (req.requestURI.path.contains("/slow/")) {
                    waiting.countDown()
                    release.await(8, java.util.concurrent.TimeUnit.SECONDS)
                } else {
                    val both = waiting.await(2, java.util.concurrent.TimeUnit.SECONDS)
                    val data = """{"delay":42}""".toByteArray()
                    req.sendResponseHeaders(if (both) 200 else 500, data.size.toLong())
                    req.responseBody.use { it.write(data) }
                }
            } finally { req.close() }
        }
        local.start()
        try {
            val real = ClashApi(session, port = local.address.port)
            val selector = AutoFailover("group", listOf("fast", "slow"), emptySet(), real)
            assertEquals("fast", kotlinx.coroutines.withTimeout(3_000) { selector.pickBest() })
        } finally {
            release.countDown()
            local.stop(0)
            workers.shutdownNow()
        }
    }

    @Test fun activeRouteSurvivesPrimaryCheckFailure() = runBlocking {
        assertEquals("primary", auto.pickBest())
        calls.clear()
        unavailable.add("primary/first")
        repeat(3) { assertFalse(auto.tick()) }
        assertEquals("primary", auto.current)
        assertEquals(3, calls.count { it == "primary/second" })
        assertFalse("select" in calls)
    }

    @Test fun prioritySurvivesOneUnreachableWebsite() = runBlocking {
        unavailable.add("primary/first")
        assertEquals("primary", auto.pickBest())
        assertFalse("reserve/second" in calls)
    }

    @Test fun switchOnlyIfBothChecksFailTwice() = runBlocking {
        assertEquals("primary", auto.pickBest())
        unavailable.addAll(listOf("primary/first", "primary/second"))
        assertFalse(auto.tick())
        assertTrue(auto.tick())
        assertEquals("reserve", auto.current)
        assertEquals(2, calls.count { it == "primary/second" })
    }

    @Test fun redirectsCannotMoveLocalChecks() = runBlocking {
        assertEquals(42, api.delay("redirect"))
        assertEquals(listOf("redirect/first", "redirect/second"), calls.toList())
    }

    @Test fun failedSelectionIsRetriedNextTick() = runBlocking {
        assertEquals("primary", auto.pickBest())
        unavailable.addAll(listOf("primary/first", "primary/second", "select"))
        repeat(2) { assertFalse(auto.tick()) }
        assertEquals("primary", auto.current)
        unavailable.remove("select")
        assertTrue(auto.tick())
        assertEquals("reserve", auto.current)
    }

    @Test fun newSessionCannotUseOldController() = runBlocking {
        val other = ClashApi(ControllerSession(), port = server.address.port, timeoutMs = 1000)
        assertNull(other.delay("primary"))
        assertFalse(other.select("auto", "reserve"))
        assertTrue(calls.isEmpty())
    }

    @Test fun oneGoodSampleDoesNotInterruptAWorkingReserve() = runBlocking {
        unavailable.addAll(listOf("primary/first", "primary/second"))
        assertEquals("reserve", auto.pickBest())
        unavailable.clear()
        assertFalse(auto.tick(tryLeaveReserve = true))
        unavailable.addAll(listOf("primary/first", "primary/second"))
        assertFalse(auto.tick())
        unavailable.clear()
        assertFalse(auto.tick())
        assertEquals("reserve", auto.current)
        assertEquals(1, calls.count { it == "select" })
        assertFalse(auto.tick(tryLeaveReserve = true))
        assertTrue(auto.tick())
        assertEquals("primary", auto.current)
    }

    @Test fun failedReserveCanStillSwitchAfterTwoFailures() = runBlocking {
        unavailable.addAll(listOf("primary/first", "primary/second"))
        assertEquals("reserve", auto.pickBest())
        unavailable.clear()
        assertFalse(auto.tick(tryLeaveReserve = true))
        unavailable.addAll(listOf("reserve/first", "reserve/second"))
        assertFalse(auto.tick())
        assertTrue(auto.tick())
        assertEquals("primary", auto.current)
    }

    @Test fun healthyRouteNeedsOneCheck() = runBlocking {
        assertEquals(42, api.delay("primary"))
        assertEquals(listOf("primary/first"), calls.toList())
    }
}

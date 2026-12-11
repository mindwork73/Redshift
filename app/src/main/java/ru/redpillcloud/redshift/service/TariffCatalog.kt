package ru.redpillcloud.redshift.service

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/** Prices come from the same public endpoint as the RedPill Cloud website. */
object TariffCatalog {
    data class Offer(val key: String, val price: Int)
    fun parse(body: String): List<Offer> {
        val array = JSONObject(body).getJSONArray("tariffs")
        val keys = listOf("starter", "pro", "family").flatMap { plan -> listOf(1, 3, 6, 12).map { "${plan}_${it}m" } }
        val offers = (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val key = item.optString("key")
            val price = item.optInt("price", -1)
            if (key in keys && price in 1..1_000_000) Offer(key, price) else null
        }
        return keys.mapNotNull { key -> offers.firstOrNull { it.key == key } }
    }

    suspend fun load(connected: Boolean): List<Offer> = withContext(Dispatchers.IO) {
        val routes = if (connected) listOf(true, false) else listOf(false)
        for (tunnel in routes) {
            val offers = runCatching {
                val client = OkHttpClient.Builder()
                    .connectTimeout(6, TimeUnit.SECONDS).callTimeout(10, TimeUnit.SECONDS)
                    .apply { if (tunnel) proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", SingBoxManager.MIXED_PORT))) }
                    .build()
                client.newCall(Request.Builder().url("https://www.redpillcloud.ru/api/v1/tariffs").build()).execute().use { response ->
                    if (!response.isSuccessful) error("Tariffs unavailable")
                    val body = response.body ?: error("Empty tariff response")
                    if (body.contentLength() > 64_000) error("Tariff response too large")
                    val source = body.source()
                    if (source.request(64_001)) error("Tariff response too large")
                    val content = source.readUtf8()
                    parse(content)
                }
            }.getOrNull()
            if (!offers.isNullOrEmpty()) return@withContext offers
        }
        emptyList()
    }
}

package ru.redpillcloud.redshift.service

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class SubInfo(
    val id: Int,
    val tariff: String,
    val status: String,
    val region: String,
    val devicesLimit: Int,
    val startsAt: String,
    val expiresAt: String,
    val devices: List<DeviceInfo> = emptyList()
)

data class DeviceInfo(
    val id: Int,
    val subscriptionId: Int,
    val userId: Long,
    val deviceIndex: Int,
    val deviceName: String,
    val region: String,
    val status: String
)

data class UserInfo(
    val userId: Long,
    val username: String,
    val createdAt: String,
    val subscription: SubInfo?,
    val deviceCount: Int
)

data class AdminStats(
    val totalUsers: Int,
    val activeSubscriptions: Int,
    val totalDevices: Int
)

data class ServerInfo(
    val code: String,
    val name: String,
    val host: String,
    val endpoint: String,
    val publicKey: String,
    val isEnabled: Boolean
)

/**
 * Balancer metric for one region, as returned by GET /api/v1/load.
 * [active] is -1 when the server could not measure it (ssh to EU down) — callers then
 * fall back to [devices]; [devices] is how many devices are issued on the region.
 */
data class RegionLoad(
    val active: Int,
    val devices: Int
)

class RedPillApiClient(
    private val baseUrl: String = "https://api.redpillcloud.ru",
    private val adminToken: String = "",
    /**
     * Secret part of the user's subscription link. Since 0.3.22 the API answers per-user
     * requests only with this token (X-Sub-Token): knowing a Telegram ID is no longer enough.
     */
    private val subToken: String? = null
) {
    companion object {
        /** Accept only the same first-party HTTPS subscriptions as recovery. */
        fun subTokenFromUrl(url: String?): String? {
            val value = url?.trim() ?: return null
            if (SubscriptionRecovery.alternatives(value.removeSuffix("/")).isEmpty()) return null
            val token = value.removeSuffix("/").substringAfterLast('/')
            return token.takeIf { it.length in 16..128 && !it.all(Char::isDigit) }
        }

        internal fun approvedDestination(req: Request): Boolean {
            if (req.header("X-Sub-Token").isNullOrBlank() && req.header("token").isNullOrBlank()) return true
            val u = req.url
            return u.isHttps && u.host == "api.redpillcloud.ru" && u.port == 443 &&
                u.username.isEmpty() && u.password.isEmpty() && u.encodedPath.startsWith("/api/v1/")
        }
    }

    private fun Request.Builder.withSubToken(): Request.Builder =
        if (subToken.isNullOrBlank()) this else header("X-Sub-Token", subToken)

    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor { chain ->
            val request = chain.request()
            if (!approvedDestination(request)) throw java.io.IOException("Unexpected API destination")
            chain.proceed(request)
        }
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun requestJson(req: Request): JSONObject? = client.newCall(req).execute().use { response ->
        if (!response.isSuccessful) return@use null
        val source = response.body?.source() ?: return@use null
        if (source.request(4_194_305L)) return@use null
        JSONObject(source.readUtf8())
    }

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    data class ProxyConfig(
        val host: String,
        val port: Int,
        val protocol: String,
        val socksLogin: String = "",
        val socksPassword: String = ""
    )

    suspend fun ping(): Boolean = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$baseUrl/api/v1/ping").build()
            client.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) { false }
    }

    suspend fun getProxy(userId: Long? = null): ProxyConfig? = withContext(Dispatchers.IO) {
        try {
            val url = if (userId != null) "$baseUrl/api/v1/proxy?user_id=$userId" else "$baseUrl/api/v1/proxy"
            val req = Request.Builder().url(url).withSubToken().build()
            val json = requestJson(req) ?: return@withContext null
            ProxyConfig(
                host = json.getString("host"),
                port = json.getInt("port"),
                protocol = json.getString("protocol"),
                socksLogin = json.optString("socks_login", ""),
                socksPassword = json.optString("socks_password", "")
            )
        } catch (_: Exception) { null }
    }

    suspend fun getUser(tgId: Long): UserInfo? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$baseUrl/api/v1/user/$tgId").withSubToken().build()
            val json = requestJson(req) ?: return@withContext null
            val subJson = json.optJSONObject("subscription")
            UserInfo(
                userId = json.getLong("user_id"),
                username = json.optString("username", ""),
                createdAt = json.optString("created_at", ""),
                subscription = subJson?.let { parseSubInfo(it) },
                deviceCount = json.optInt("device_count", 0)
            )
        } catch (_: Exception) { null }
    }

    suspend fun getSubscription(tgId: Long): SubInfo? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$baseUrl/api/v1/user/$tgId/subscription").withSubToken().build()
            val json = requestJson(req) ?: return@withContext null
            parseSubInfo(json)
        } catch (_: Exception) { null }
    }

    suspend fun getDevices(tgId: Long): List<DeviceInfo> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$baseUrl/api/v1/user/$tgId/devices").withSubToken().build()
            val arr = requestJson(req)?.getJSONArray("devices") ?: return@withContext emptyList()
            (0 until arr.length()).map { i -> parseDeviceInfo(arr.getJSONObject(i)) }
        } catch (_: Exception) { emptyList() }
    }

    // Admin

    suspend fun adminGrant(userId: Long, tariff: String = "pro_1m", days: Int = 30, region: String = "nl"): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("user_id", userId)
                put("tariff", tariff)
                put("days", days)
                put("region", region)
            }
            val req = Request.Builder()
                .url("$baseUrl/api/v1/admin/user/grant")
                .header("token", adminToken)
                .post(body.toString().toRequestBody(jsonType))
                .build()
            requestJson(req)
        } catch (_: Exception) { null }
    }

    suspend fun adminExtend(userId: Long, days: Int = 30): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("user_id", userId)
                put("days", days)
            }
            val req = Request.Builder()
                .url("$baseUrl/api/v1/admin/user/extend")
                .header("token", adminToken)
                .post(body.toString().toRequestBody(jsonType))
                .build()
            requestJson(req)
        } catch (_: Exception) { null }
    }

    suspend fun adminRevoke(userId: Long): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply { put("user_id", userId) }
            val req = Request.Builder()
                .url("$baseUrl/api/v1/admin/user/revoke")
                .header("token", adminToken)
                .post(body.toString().toRequestBody(jsonType))
                .build()
            requestJson(req)
        } catch (_: Exception) { null }
    }

    suspend fun adminReissue(userId: Long, deviceIndex: Int = 0, region: String = "nl"): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("user_id", userId)
                put("device_index", deviceIndex)
                put("region", region)
            }
            val req = Request.Builder()
                .url("$baseUrl/api/v1/admin/user/reissue")
                .header("token", adminToken)
                .post(body.toString().toRequestBody(jsonType))
                .build()
            requestJson(req)
        } catch (_: Exception) { null }
    }

    suspend fun adminListUsers(): JSONArray? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$baseUrl/api/v1/admin/users")
                .header("token", adminToken)
                .build()
            requestJson(req)?.getJSONArray("users")
        } catch (_: Exception) { null }
    }

    suspend fun adminStats(): AdminStats? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("$baseUrl/api/v1/admin/stats")
                .header("token", adminToken)
                .build()
            val json = requestJson(req) ?: return@withContext null
            AdminStats(
                totalUsers = json.getInt("total_users"),
                activeSubscriptions = json.getInt("active_subscriptions"),
                totalDevices = json.getInt("total_devices")
            )
        } catch (_: Exception) { null }
    }

    suspend fun listServers(): List<ServerInfo> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$baseUrl/api/v1/servers").build()
            val arr = requestJson(req)?.getJSONArray("servers") ?: return@withContext emptyList()
            (0 until arr.length()).map { i ->
                val s = arr.getJSONObject(i)
                ServerInfo(
                    code = s.getString("code"),
                    name = s.getString("name"),
                    host = s.getString("host"),
                    endpoint = s.optString("endpoint", ""),
                    publicKey = s.optString("public_key", ""),
                    isEnabled = s.optInt("is_enabled", 1) == 1
                )
            }
        } catch (_: Exception) { emptyList() }
    }

    /**
     * GET /api/v1/load → {"nl": {"active": 41, "devices": 6}, "eu1": {...}}.
     *
     * Always degrades to an empty map: the balancer must keep working when
     * api.redpillcloud.ru is unreachable, it just falls back to ranking by ping.
     */
    suspend fun getLoad(): Map<String, RegionLoad> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$baseUrl/api/v1/load").build()
            val json = requestJson(req) ?: return@withContext emptyMap()
            val out = HashMap<String, RegionLoad>()
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = json.optJSONObject(key) ?: continue
                out[key] = RegionLoad(
                    active = obj.optInt("active", -1),
                    devices = obj.optInt("devices", 0)
                )
            }
            out
        } catch (_: Exception) { emptyMap() }
    }

    private fun parseSubInfo(json: JSONObject): SubInfo {
        val devicesArr = json.optJSONArray("devices")
        val devices = if (devicesArr != null) {
            (0 until devicesArr.length()).map { parseDeviceInfo(devicesArr.getJSONObject(it)) }
        } else emptyList()
        return SubInfo(
            id = json.getInt("id"),
            tariff = json.optString("tariff", ""),
            status = json.optString("status", ""),
            region = json.optString("region", ""),
            devicesLimit = json.optInt("devices_limit", 1),
            startsAt = json.optString("starts_at", ""),
            expiresAt = json.optString("expires_at", ""),
            devices = devices
        )
    }

    private fun parseDeviceInfo(json: JSONObject) = DeviceInfo(
        id = json.getInt("id"),
        subscriptionId = json.optInt("subscription_id", 0),
        userId = json.getLong("user_id"),
        deviceIndex = json.getInt("device_index"),
        deviceName = json.optString("device_name", ""),
        region = json.optString("region", ""),
        status = json.optString("status", "")
    )
}

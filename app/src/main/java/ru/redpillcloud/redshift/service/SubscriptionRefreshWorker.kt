package ru.redpillcloud.redshift.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject

class SubscriptionRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val store = SettingsStore(applicationContext)
        val urls = store.getBlockingSubscriptionUrls().sorted()
        var failed = false
        for (url in urls) {
            if (!SubscriptionRefresher.refreshOne(store, url)) failed = true
        }
        return if (failed) Result.retry() else Result.success()
    }

}

/** Shared by periodic and user-requested refreshes. */
object SubscriptionRefresher {
    suspend fun refreshOne(store: SettingsStore, url: String): Boolean {
        val client = SubscriptionClient(useVpnProxy =
            ru.redpillcloud.redshift.ui.RedShiftState.connectionState == ru.redpillcloud.redshift.model.ConnectionState.CONNECTED && RedShiftVpnService.tunReady)
        val result = client.fetchSubscription(url)

        if (result.error.isNotEmpty() || result.servers.isEmpty()) return false

        // Merge: keep servers of other subscriptions (e.g. Amnezia vpn:// nodes),
        // replace only this subscription's cached servers. Deduplicate within each
        // source so two independent subscriptions cannot erase one another.
        val serversJson = JSONArray()
        val seen = HashSet<String>()
        val previous = mutableListOf<JSONObject>()
        val originalCache = store.getBlockingCachedServersJson()
        val existing = try { JSONArray(originalCache.ifBlank { "[]" }) } catch (_: org.json.JSONException) { return false }
        run {
            for (i in 0 until existing.length()) {
                val obj = existing.getJSONObject(i)
                if (obj.optString("url") == url) {
                    previous.add(obj)
                    continue
                }
                val key = endpointKey(
                    obj.optString("protocol", ""),
                    obj.optString("address", ""),
                    obj.optInt("port", 0),
                    obj.optString("sni", ""),
                    obj.optString("network", "")
                )
                if (key != null && !seen.add(obj.optString("url", "") + "|" + key)) continue
                serversJson.put(obj)
            }
        }

        for (server in result.servers) {
            val key = endpointKey(server.protocol, server.address, server.port, server.sni, server.network)
            if (key != null && !seen.add(url + "|" + key)) continue
            val candidate = JSONObject().put("url", url).put("name", server.name).put("protocol", server.protocol)
            val old = previous.firstOrNull { item ->
                (key != null && endpointKey(
                    item.optString("protocol"), item.optString("address"), item.optInt("port"),
                    item.optString("sni"), item.optString("network")
                ) == key) ||
                    nameKey(item) == nameKey(candidate)
            }
            serversJson.put(server.toCacheJson(url, cacheId = old?.optString("id")?.takeIf { it.isNotBlank() } ?: server.id))
        }

        val finalJson = dedupeServerArray(serversJson)
        val restoreKeys = ru.redpillcloud.redshift.ui.RedShiftState.hiddenKeysForImported(result.servers)
        return store.saveRefreshIfUnchanged(url, originalCache, finalJson.toString(), finalJson.length(), restoreKeys)
    }
}

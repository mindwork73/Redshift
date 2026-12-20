package ru.redpillcloud.redshift.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

class SubscriptionRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val store = SettingsStore(applicationContext)
        if (!store.autoRefresh.first()) return Result.success()
        val urls = store.subscriptionUrls.first().sorted()
        var transientFailure = false
        var deferBatch = false
        for (url in urls) {
            var failure: String? = null
            if (!SubscriptionRefresher.refreshOne(store, url, periodic = true, onFailure = { failure = it })) {
                if (!store.autoRefresh.first()) return Result.success()
                if (url !in store.subscriptionUrls.first()) continue
                val code = failure ?: continue
                if (SubscriptionRecovery.temporaryFailure(code)) transientFailure = true
                else deferBatch = true
            }
        }
        // WorkManager retries the entire batch. Don't replay a refusal or
        // throttle because another source timed out. Keep the normal schedule.
        return if (transientFailure && !deferBatch && runAttemptCount < 2) Result.retry() else Result.success()
    }

}

/** Shared by periodic and user-requested refreshes. */
object SubscriptionRefresher {
    suspend fun refreshOne(store: SettingsStore, url: String, periodic: Boolean = false,
                           onSupportCode: (String) -> Unit = {},
                           onFailure: (String) -> Unit = {}): Boolean {
        val originalCache = store.refreshSnapshot(url, periodic) ?: return false
        val client = SubscriptionClient(useVpnProxy =
            ru.redpillcloud.redshift.ui.RedShiftState.connectionState == ru.redpillcloud.redshift.model.ConnectionState.CONNECTED && RedShiftVpnService.tunReady)
        val result = client.fetchSubscription(url)

        if (result.error.isNotEmpty() || result.servers.isEmpty()) {
            result.supportCode?.let(onSupportCode)
            onFailure(result.failureCode)
            return false
        }

        // Merge: keep servers of other subscriptions (e.g. Amnezia vpn:// nodes),
        // replace only this subscription's cached servers. Deduplicate within each
        // source so two independent subscriptions cannot erase one another.
        val serversJson = JSONArray()
        val seen = HashSet<String>()
        val previous = mutableListOf<JSONObject>()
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
            serversJson.put(server.toCacheJson(url))
        }

        val finalJson = dedupeServerArray(serversJson)
        carryIds(finalJson, url, previous)
        val restoreKeys = ru.redpillcloud.redshift.ui.RedShiftState.hiddenKeysForImported(result.servers)
        return store.saveRefreshIfUnchanged(url, originalCache, finalJson.toString(), finalJson.length(), restoreKeys, periodic)
    }

    // An endpoint can be renamed while its old name moves to another address.
    // Allocate each old ID once, reserving exact endpoints across the entire batch
    // before considering name-only matches. Never reuse another source's ID.
    private fun carryIds(rows: JSONArray, url: String, previous: List<JSONObject>) {
        fun endpoint(row: JSONObject) = endpointKey(
            row.optString("protocol"), row.optString("address"), row.optInt("port"),
            row.optString("sni"), row.optString("network")
        )
        val used = hashSetOf<String>()
        val pending = ArrayList<JSONObject>()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            if (row.optString("url") == url) pending.add(row)
            else used.add(row.optString("id"))
        }
        val byEndpoint = pending.mapNotNull { row -> endpoint(row)?.let { it to row } }.toMap()
        val byName = pending.associateBy { nameKey(it) }
        val assigned = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<JSONObject, Boolean>())
        fun claim(old: JSONObject, row: JSONObject?) {
            val id = old.optString("id")
            if (row == null || row in assigned || id.isBlank() || !used.add(id)) return
            row.put("id", id)
            assigned.add(row)
        }
        for (old in previous) claim(old, endpoint(old)?.let { byEndpoint[it] })
        for (old in previous) claim(old, byName[nameKey(old)])
        val retired = previous.mapTo(hashSetOf()) { it.optString("id") }
        val suffixes = hashMapOf<String, Int>()
        for (row in pending) {
            if (row in assigned) continue
            val base = row.optString("id").ifBlank { "sub" }
            var id = base
            var suffix = suffixes[base] ?: 0
            while (id in retired || !used.add(id)) id = "${base}_${++suffix}"
            suffixes[base] = suffix
            row.put("id", id)
        }
    }
}

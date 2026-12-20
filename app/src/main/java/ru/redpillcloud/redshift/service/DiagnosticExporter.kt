package ru.redpillcloud.redshift.service

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import ru.redpillcloud.redshift.BuildConfig
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Only the reviewed snapshot may be shared or uploaded. */
object DiagnosticExporter {
    class Preview internal constructor(val text: String)

    private val categories = setOf(
        "none", "vpn", "direct", "empty", "timeout", "dns", "tls", "connection", "network",
        "jitsi", "salutejazz", "jazz", "telemost", "datachannel", "vp8channel",
        "service-started", "engine-starting", "engine-ready", "always-on-start", "engine-start-call",
        "engine-waiting-room", "connection-failed", "tun-ready", "network-permission", "invalid-profile",
        "engine-error", "tun-error"
    )
    private val probe = "(http_[1-5][0-9]{2}|timeout|dns|tls|connection|network|error|io|dns_failure|connect_failure|tls_failure|socket_failure|interrupted_or_timeout|io_failure|unexpected_failure):[0-9]{1,9}ms:(request_created|connect_started|tls_started|tls_complete|request_sent|response_started|unknown)"
    private val probeLine = Regex("([0-9]{10,15} )?cloudflare=$probe gstatic=(not_run|$probe)")
    private val probeStart = Regex("[0-9]{10,15} tunnel_started probe_pending")
    internal fun safeHistory(line: String) = if (probeStart.matches(line)) line else safeProbe(line)
    private fun safeProbe(line: String) = if (line in setOf("none","pending") || probeLine.matches(line)) line else "other"

    private fun fingerprint(value: String): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .take(8).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    fun prepare(context: Context): Preview? {
        val out = java.io.StringWriter()
        return try {
            out.use { w ->
                w.write("RedShift diagnostics\n")
                w.write("generated: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}\n")
                w.write("app: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) debug=${BuildConfig.DEBUG}\n")
                w.write("android: ${Build.VERSION.RELEASE} (api ${Build.VERSION.SDK_INT}) ${Build.MANUFACTURER} ${Build.MODEL}\n")
                w.write("abi: ${Build.SUPPORTED_ABIS.joinToString()}\n")
                w.write("vpn state: ${ru.redpillcloud.redshift.ui.RedShiftState.connectionState}")
                w.write("\n")
                w.write("connectivity_probe=${ru.redpillcloud.redshift.ui.RedShiftState.connectivityStatus}\n")
                w.write("connectivity_details=${safeProbe(ru.redpillcloud.redshift.ui.RedShiftState.lastConnectivityDetails)}\n")
                for (event in ru.redpillcloud.redshift.ui.RedShiftState.connectivityHistorySnapshot()) {
                    w.write("probe_history=${safeHistory(event)}\n")
                }
                for (event in VpnLifecycle.snapshot(context)) w.write("vpn_service_event=$event\n")
                w.write("automatic_recovery_attempts=${ru.redpillcloud.redshift.ui.RedShiftState.recoveryAttempts}\n")
                val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
                val networks = cm.allNetworks.mapNotNull { cm.getNetworkCapabilities(it) }
                    .filter { it.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN) }
                val types = networks.mapNotNull {
                    when {
                        it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                        it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                        it.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                        else -> null
                    }
                }.distinct().sorted()
                w.write("underlying_networks=${types.joinToString(",").ifEmpty { "none" }}\n")
                w.write("underlying_validated=${networks.any { it.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) }}\n")
                w.write("auto_reconnect=${ru.redpillcloud.redshift.ui.RedShiftState.autoReconnect}\n")
                w.write("tunReady=${RedShiftVpnService.tunReady}")
                w.write("\n")
                // Raw logs, URLs and tunnel configuration may contain credentials.
                // Export only a small allowlisted summary.
                val state = ru.redpillcloud.redshift.ui.RedShiftState
                w.write("servers=${state.servers.size}\n")
                val protocol = state.getSelectedServer()?.protocol.orEmpty().uppercase(Locale.ROOT)
                val safeProtocol = when {
                    "OLCRTC" in protocol -> "OLCRTC"
                    "AMNEZIA" in protocol || "AWG" in protocol || "WIREGUARD" in protocol -> "AMNEZIAWG"
                    "VLESS" in protocol -> "VLESS"
                    "VMESS" in protocol -> "VMESS"
                    "TROJAN" in protocol -> "TROJAN"
                    "HYSTERIA" in protocol || "HY2" in protocol -> "HYSTERIA2"
                    "SHADOWSOCKS" in protocol || protocol == "SS" -> "SHADOWSOCKS"
                    else -> "OTHER"
                }
                w.write("selected_protocol=$safeProtocol routing=${state.routingMode.name}\n")
                state.getSelectedServer()?.let { server ->
                    val endpoint = "${server.address.trim().lowercase(Locale.ROOT)}:${server.port}"
                    w.write("endpoint_fingerprint=${fingerprint(endpoint)} port=${server.port}\n")
                    if (safeProtocol == "AMNEZIAWG") {
                        val params = try { org.json.JSONObject(server.subAwgParams) } catch (_: Exception) { org.json.JSONObject() }
                        val names = listOf("jc", "jmin", "jmax", "s1", "s2", "s3", "s4", "h1", "h2", "h3", "h4", "i1", "i2", "i3", "i4", "i5")
                        val present = names.filter { params.has(it) && params.optString(it).isNotBlank() }
                        w.write("awg_private_key_present=${server.subPrivateKey.isNotBlank()} server_key_present=${server.subServerPublicKey.isNotBlank()} preshared_key_present=${server.subPresharedKey.isNotBlank()} address_present=${server.subLocalAddress.isNotBlank()} mtu=${server.subMtu}\n")
                        w.write("awg_parameters_present=${present.joinToString(",").ifEmpty { "none" }}\n")
                        if (server.subServerPublicKey.isNotBlank()) w.write("awg_server_key_fingerprint=${fingerprint(server.subServerPublicKey.trim())}\n")
                        if (server.subLocalAddress.isNotBlank()) w.write("awg_client_address_fingerprint=${fingerprint(server.subLocalAddress.trim().substringBefore('/'))}\n")
                        val normalized = present.joinToString(";") { "$it=${params.optString(it).trim()}" }
                        if (normalized.isNotEmpty()) w.write("awg_parameters_fingerprint=${fingerprint(normalized)}\n")
                    }
                }
                w.write("split_enabled=${state.splitTunnelEnabled} split_by_apps=${state.splitTunnelByApps} split_only=${state.splitTunnelOnly}\n")
                val diag = context.getSharedPreferences("redshift_diag_state", Context.MODE_PRIVATE)
                fun category(k: String) = diag.getString(k, "none")?.takeIf {
                    it in categories || (k=="import_result" && Regex("http_[1-5][0-9]{2}").matches(it))
                } ?: "other"
                w.write("last_import_result=${category("import_result")} route=${category("import_route")}\n")
                val phase = diag.getString("auto_stage", null)
                if (phase in setOf("config", "tun-request", "tun-failed", "core-start", "core-failed", "selector-start", "no-route", "selected", "switched")) {
                    val count = diag.getInt("auto_candidates", 0).coerceIn(0, 10000)
                    val at = diag.getLong("auto_time", 0)
                    w.write("last_auto_stage=$phase candidates=$count at_ms=$at\n")
                }
                val provider = category("provider")
                val olcrtc = if (provider == "none") "inactive" else if (RedShiftVpnService.tunReady) "tun-ready" else "starting-or-stopped"
                w.write("olcrtc=$olcrtc\n")
                w.write("provider=$provider transport=${category("transport")}\n")
                w.write("last_stage=${category("stage")}\n")
                w.write("last_failure=${category("failure")}\n")
                val config = try { org.json.JSONObject(File(context.filesDir, "singbox/config.json").readText()) } catch (_: Exception) { null }
                val outbounds = config?.optJSONArray("outbounds")
                val actual = (0 until (outbounds?.length() ?: 0)).asSequence().mapNotNull { outbounds?.optJSONObject(it) }
                    .firstOrNull { it.optString("type") == "wireguard" }
                if (actual != null) {
                    val peer = actual.optJSONArray("peers")?.optJSONObject(0)
                    val address = peer?.optString("address").orEmpty()
                    val port = peer?.optInt("port") ?: 0
                    if (address.isNotBlank()) {
                        val endpoint = "${address.trim().lowercase(Locale.ROOT)}:$port"
                        w.write("saved_core_awg_endpoint_fingerprint=${fingerprint(endpoint)} port=$port\n")
                    }
                    w.write("saved_core_awg_peer_present=${peer != null} private_key_present=${actual.optString("private_key").isNotBlank()}\n")
                    val clientIp = actual.optJSONArray("address")?.optString(0).orEmpty().trim().substringBefore('/')
                    if (clientIp.isNotBlank()) w.write("saved_core_awg_client_address_fingerprint=${fingerprint(clientIp)}\n")
                    val pubkey = peer?.optString("public_key").orEmpty().trim()
                    if (pubkey.isNotBlank()) w.write("saved_core_awg_server_key_fingerprint=${fingerprint(pubkey)}\n")
                }
                val coreEvents = SafeCoreLog.read(File(context.filesDir, "singbox/run.log")) + SafeCoreLog.read(File(context.filesDir, "singbox/err.txt"))
                w.write("core_events=${coreEvents.size}\n")
                coreEvents.takeLast(40).forEach { w.write("core_event=$it\n") }
                w.write("note=core_events_are_allowlisted_categories_not_raw_logs; no_handshake_event_does_not_prove_no_handshake\n")
                w.write("Diagnostic details containing subscription credentials are omitted.\n")
                writeCrashInfo(context, w)
            }
            val text = out.toString()
            if (text.toByteArray().size in 1..MAX_UPLOAD_BYTES) Preview(text) else null
        } catch (e: Exception) {
            null
        }
    }

    // Never include crash text, filenames, native stderr, or system descriptions.
    // Framework and OEM descriptions may contain arbitrary text. Export fixed categories only.
    internal fun exitDetail(description: String?): String {
        val d = description?.take(512)?.lowercase(Locale.ROOT).orEmpty()
        return when {
            d.isBlank() -> "absent"
            "bg-restricted" in d || "background restricted" in d || "bg restriction" in d -> "background_restriction"
            "excessive cpu" in d || "excessive_cpu" in d -> "cpu_limit"
            "battery saver" in d || "power saving" in d || "power save" in d -> "power_saving"
            "force stop" in d || "force-stop" in d -> "force_stop"
            "remove task" in d || "remove-task" in d || "task removed" in d -> "task_removed"
            "low memory" in d || "low-memory" in d || "lmkd" in d -> "memory_pressure"
            "cached idle" in d || "empty for" in d || "too many cached" in d -> "cached_process"
            "package updated" in d || "package update" in d -> "package_update"
            "freezer" in d || "froze" in d -> "freezer"
            else -> "unclassified"
        }
    }

    private fun writeCrashInfo(context: Context, w: java.io.Writer) {
        w.write("\n================ process exits ================\n")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
                runCatching {
                    val power = context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
                    w.write("power_now restricted=${am.isBackgroundRestricted} saver=${power.isPowerSaveMode} " +
                        "ignoring_optimizations=${power.isIgnoringBatteryOptimizations(context.packageName)}\n")
                }
                val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                am.getHistoricalProcessExitReasons(context.packageName, 0, 5).forEach { e ->
                    val role = if (e.processName == context.packageName) "main" else "other"
                    w.write("exit=${fmt.format(Date(e.timestamp))} reason=${exitReason(e.reason)} status=${e.status} " +
                        "importance=${e.importance} process=$role detail=${exitDetail(e.description)}\n")
                }
            } catch (e: Exception) {
                w.write("(unavailable)\n")
            }
        } else {
            w.write("(android < 11)\n")
        }
        val count = File(context.filesDir, "crashes").listFiles()?.count { it.isFile } ?: 0
        w.write("saved_crash_count=$count\n")
    }

    private fun exitReason(code: Int): String = when (code) {
        1 -> "EXIT_SELF"; 2 -> "SIGNALED"; 3 -> "LOW_MEMORY"; 4 -> "CRASH"; 5 -> "CRASH_NATIVE"
        6 -> "ANR"; 7 -> "INITIALIZATION_FAILURE"; 8 -> "PERMISSION_CHANGE"; 9 -> "EXCESSIVE_RESOURCE_USAGE"
        10 -> "USER_REQUESTED"; 11 -> "USER_STOPPED"; 12 -> "DEPENDENCY_DIED"; 13 -> "OTHER"
        14 -> "FREEZER"; 15 -> "PACKAGE_STATE_CHANGE"; 16 -> "PACKAGE_UPDATED"
        else -> "UNKNOWN($code)"
    }

    sealed class UploadResult {
        data class Sent(val id: String) : UploadResult()
        object TooMany : UploadResult()
        object Failed : UploadResult()
    }

    private const val MAX_UPLOAD_BYTES = 380_000

    /** Where a report can be sent. [proxyPort] = through the running VPN tunnel. */
    data class Route(val baseUrl: String, val proxyPort: Int? = null)

    /** Same endpoint behind three different paths into our servers, tried in order. */
    val FALLBACK_URLS = listOf(
        "https://api.redpillcloud.ru", // NL directly
        "https://www.redpillcloud.ru", // Russian bridge (Bridge-1), for networks that cut foreign IPs
        "https://lk.redpillcloud.ru",  // EU1
    )

    suspend fun upload(report: Preview, routes: List<Route>): UploadResult =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val bytes = report.text.toByteArray(Charsets.UTF_8)
            if (bytes.size !in 1..MAX_UPLOAD_BYTES) return@withContext UploadResult.Failed
            for (route in routes.distinct()) {
                if (route.baseUrl !in FALLBACK_URLS &&
                    !(BuildConfig.DEBUG && Regex("http://127[.]0[.]0[.]1:[0-9]{1,5}").matches(route.baseUrl))) continue
                val result = post(route, bytes)
                if (result != UploadResult.Failed) return@withContext result
            }
            UploadResult.Failed
        }

    private fun post(route: Route, bytes: ByteArray): UploadResult = try {
        val client = okhttp3.OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
            .apply {
                route.proxyPort?.let {
                    proxy(java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress("127.0.0.1", it)))
                }
            }
            .build()
        val req = okhttp3.Request.Builder()
            .url(route.baseUrl.trimEnd('/') + "/api/v1/diag")
            .post(bytes.toRequestBody("text/plain; charset=utf-8".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            when {
                resp.code == 429 -> UploadResult.TooMany
                !resp.isSuccessful -> UploadResult.Failed
                else -> {
                    val id = org.json.JSONObject(resp.body?.string().orEmpty()).optString("id")
                    if (!Regex("[A-Za-z0-9]{6}").matches(id)) UploadResult.Failed else UploadResult.Sent(id)
                }
            }
        }
    } catch (e: Exception) {
        UploadResult.Failed
    }

    fun share(context: Context, report: Preview): Boolean {
        return try {
            val dir = File(context.cacheDir, "diag").apply { mkdirs() }
            dir.listFiles()?.filter { it.isFile && it.name.startsWith("redshift_diag") &&
                it.lastModified() < System.currentTimeMillis() - 86_400_000L }?.forEach { it.delete() }
            val file = File.createTempFile("redshift_diag_", ".txt", dir)
            file.writeText(report.text, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "RedShift diagnostics")
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, "RedShift diagnostics").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
            true
        } catch (e: Exception) {
            false
        }
    }
}

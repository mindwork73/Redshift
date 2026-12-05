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

/**
 * Collects the app's own diagnostics (verbose debug log, sing-box error output, saved
 * crash reports and a short device/build header) into one text file and hands it to the
 * system share sheet.
 *
 * Why this exists: the interesting failures happen on the user's device (the olcRTC room
 * join, native sing-box start, process death), and the app's filesDir is unreadable
 * without adb. Everything is written by the app itself, so nothing here needs extra
 * permissions.
 */
object DiagnosticExporter {

    private const val FILE_NAME = "redshift_diag.txt"
    private const val MAX_LOG_CHARS = 120_000
    private const val MAX_CRASHES = 5
    private fun fingerprint(value: String): String = java.security.MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .take(8).joinToString("") { "%02x".format(it.toInt() and 0xff) }

    /** Writes the bundle and returns the file to share, or null when nothing could be read. */
    fun build(context: Context): File? {
        val dir = File(context.cacheDir, "diag").apply { mkdirs() }
        val out = File(dir, FILE_NAME)
        return try {
            out.bufferedWriter(Charsets.UTF_8).use { w ->
                w.write("RedShift diagnostics\n")
                w.write("generated: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}\n")
                w.write("app: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) debug=${BuildConfig.DEBUG}\n")
                w.write("android: ${Build.VERSION.RELEASE} (api ${Build.VERSION.SDK_INT}) ${Build.MANUFACTURER} ${Build.MODEL}\n")
                w.write("abi: ${Build.SUPPORTED_ABIS.joinToString()}\n")
                w.write("vpn state: ${ru.redpillcloud.redshift.ui.RedShiftState.connectionState}")
                w.write("\n")
                w.write("connectivity_probe=${ru.redpillcloud.redshift.ui.RedShiftState.connectivityStatus}\n")
                w.write("connectivity_details=${ru.redpillcloud.redshift.ui.RedShiftState.lastConnectivityDetails}\n")
                for (event in ru.redpillcloud.redshift.ui.RedShiftState.connectivityHistorySnapshot()) w.write("probe_history=$event\n")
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
                w.write("tunReady=${RedShiftVpnService.tunReady} tunFd=${RedShiftVpnService.tunFdRaw}")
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
                w.write("last_import_result=${diag.getString("import_result", "none")} route=${diag.getString("import_route", "none")}\n")
                val provider = diag.getString("provider", "none") ?: "none"
                val olcrtc = if (provider == "none") "inactive" else if (RedShiftVpnService.tunReady) "tun-ready" else "starting-or-stopped"
                w.write("olcrtc=$olcrtc\n")
                w.write("provider=$provider transport=${diag.getString("transport", "none")}\n")
                w.write("last_stage=${diag.getString("stage", "none")}\n")
                w.write("last_failure=${diag.getString("failure", "none")}\n")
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
            out
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Why the process died recently (Android 11+), the newest saved Kotlin crash and the tail
     * of the Go core's panic output. Stack traces carry no subscription data; anything shaped
     * like a key or UUID is masked anyway.
     */
    private fun writeCrashInfo(context: Context, w: java.io.Writer) {
        w.write("\n================ process exits ================\n")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
                val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
                am.getHistoricalProcessExitReasons(context.packageName, 0, 5).forEach { e ->
                    w.write("exit=${fmt.format(Date(e.timestamp))} reason=${exitReason(e.reason)} status=${e.status} " +
                        "importance=${e.importance} desc=${mask(e.description.orEmpty())}\n")
                }
            } catch (e: Exception) {
                w.write("(unavailable: ${e.javaClass.simpleName})\n")
            }
        } else {
            w.write("(android < 11)\n")
        }
        val crashes = File(context.filesDir, "crashes").listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
        w.write("\n================ kotlin crashes (${crashes.size}) ================\n")
        crashes.take(2).forEach { f ->
            w.write("--- ${f.name}\n")
            w.write(mask(f.readText().take(6_000)))
            w.write("\n")
        }
        val stderr = File(context.filesDir, ru.redpillcloud.redshift.RedShiftApp.NATIVE_STDERR_FILE)
        w.write("\n================ core stderr (tail) ================\n")
        if (stderr.exists()) w.write(mask(stderr.readText().takeLast(12_000))) else w.write("(none)\n")
    }

    private fun exitReason(code: Int): String = when (code) {
        1 -> "EXIT_SELF"; 2 -> "SIGNALED"; 3 -> "LOW_MEMORY"; 4 -> "CRASH"; 5 -> "CRASH_NATIVE"
        6 -> "ANR"; 7 -> "INITIALIZATION_FAILURE"; 8 -> "PERMISSION_CHANGE"; 9 -> "EXCESSIVE_RESOURCE_USAGE"
        10 -> "USER_REQUESTED"; 11 -> "USER_STOPPED"; 12 -> "DEPENDENCY_DIED"; 13 -> "OTHER"
        14 -> "FREEZER"; 15 -> "PACKAGE_STATE_CHANGE"; 16 -> "PACKAGE_UPDATED"
        else -> "UNKNOWN($code)"
    }

    private val UUID_RE = Regex("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
    private val KEYLIKE_RE = Regex("[A-Za-z0-9+_=-]{32,}")
    private fun mask(text: String): String = KEYLIKE_RE.replace(UUID_RE.replace(text, "<uuid>"), "<masked>")

    private fun section(w: java.io.Writer, title: String, file: File) {
        w.write("\n================ $title ================\n")
        if (!file.exists()) {
            w.write("(missing)\n")
            return
        }
        try {
            val text = file.readText()
            w.write(if (text.length > MAX_LOG_CHARS) text.takeLast(MAX_LOG_CHARS) else text)
            if (text.length > MAX_LOG_CHARS) w.write("\n… truncated to last $MAX_LOG_CHARS chars\n")
        } catch (e: Exception) {
            w.write("(read failed: ${e.message})\n")
        }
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

    /**
     * Builds the bundle and sends it to the RedPill API, which forwards it to the support chat.
     * The text is the same allowlisted, masked summary the share sheet gets. The subscription
     * token (if any) only tells support whose report it is. Routes are tried in order until
     * one answers; a rate-limit answer stops the loop.
     */
    suspend fun upload(context: Context, routes: List<Route>, subToken: String?): UploadResult =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val file = build(context) ?: return@withContext UploadResult.Failed
            var bytes = try { file.readBytes() } catch (e: Exception) { return@withContext UploadResult.Failed }
            // Keep the end of the bundle: the newest log lines and crash info matter most.
            if (bytes.size > MAX_UPLOAD_BYTES) {
                val head = bytes.copyOfRange(0, 4_000)
                val tail = bytes.copyOfRange(bytes.size - (MAX_UPLOAD_BYTES - 4_100), bytes.size)
                bytes = head + "\n… cut for upload …\n".toByteArray() + tail
            }
            for (route in routes) {
                val r = post(route, bytes, subToken)
                if (r != UploadResult.Failed) return@withContext r
            }
            UploadResult.Failed
        }

    suspend fun upload(context: Context, baseUrl: String, subToken: String?): UploadResult =
        upload(context, listOf(Route(baseUrl)), subToken)

    private fun post(route: Route, bytes: ByteArray, subToken: String?): UploadResult = try {
        val client = okhttp3.OkHttpClient.Builder()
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
            .apply { if (!subToken.isNullOrBlank()) header("X-Sub-Token", subToken) }
            .build()
        client.newCall(req).execute().use { resp ->
            when {
                resp.code == 429 -> UploadResult.TooMany
                !resp.isSuccessful -> UploadResult.Failed
                else -> {
                    val id = org.json.JSONObject(resp.body?.string().orEmpty()).optString("id")
                    if (id.isBlank()) UploadResult.Failed else UploadResult.Sent(id)
                }
            }
        }
    } catch (e: Exception) {
        UploadResult.Failed
    }

    /** Builds the bundle and opens the share sheet. Returns false when there was nothing to share. */
    fun share(context: Context): Boolean {
        val file = build(context) ?: return false
        return try {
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

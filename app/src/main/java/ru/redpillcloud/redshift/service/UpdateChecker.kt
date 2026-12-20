package ru.redpillcloud.redshift.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import ru.redpillcloud.redshift.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit

/**
 * Auto-update. Since 0.3.22 the app first asks our own site
 * (https://www.redpillcloud.ru/app/latest.json, reachable in Russia through the bridges)
 * and falls back to GitHub Releases (mindwork73/Redshift). On demand it downloads the APK
 * into the app cache, checks its SHA-256 when the manifest gives one, and hands it to the
 * Android package installer. Android itself refuses an update signed with another key.
 */
object UpdateChecker {

    const val REPO = "mindwork73/Redshift"
    val API_URL = "https://api.github.com/repos/$REPO/releases/latest"
    const val OWN_URL = "https://www.redpillcloud.ru/app/latest.json"
    private val OWN_HOSTS = setOf("redpillcloud.ru", "www.redpillcloud.ru")

    data class UpdateInfo(
        val versionName: String,
        val tagName: String,
        val changelog: String,
        val apkUrl: String,
        val sizeBytes: Long,
        val sha256: String = ""
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(false)
        .build()

    /** Semantic version compare: "0.1.4" > "0.1.2", handles prerelease suffixes. */
    fun isNewerVersion(latest: String, installed: String): Boolean {
        fun parts(v: String): List<Int> {
            val clean = v.trim().lowercase().removePrefix("v")
            val body = clean.substringBefore('-').substringBefore('+')
            return body.split('.').mapNotNull { it.toIntOrNull() }
        }
        val a = parts(latest)
        val b = parts(installed)
        val max = maxOf(a.size, b.size)
        for (i in 0 until max) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av > bv
        }
        return false
    }

    /** Latest release: our site first, GitHub as a fallback; null on network/parse errors. */
    suspend fun checkLatest(): UpdateInfo? = withContext(Dispatchers.IO) {
        checkOwn() ?: checkGithub()
    }

    /**
     * {"version":"0.3.22","apk_url":"https://www.redpillcloud.ru/app/RedShift-0.3.22.apk",
     *  "size":123,"sha256":"<hex>","changelog":"..."} — the APK must be on our own host.
     */
    private fun checkOwn(): UpdateInfo? = try {
        val req = Request.Builder().url(OWN_URL)
            .header("User-Agent", "RedShift/${BuildConfig.VERSION_NAME}")
            .build()
        val json = client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null else JSONObject(resp.body?.string() ?: "")
        }
        json?.let {
            val version = it.optString("version", "").removePrefix("v")
            val apkUrl = it.optString("apk_url", "")
            val host = runCatching { java.net.URI(apkUrl).host?.lowercase() }.getOrNull()
            val sha = it.optString("sha256", "").lowercase()
            if (!version.matches(Regex("\\d+(\\.\\d+){1,3}([+-][0-9A-Za-z.-]+)?")) ||
                !apkUrl.startsWith("https://") || host !in OWN_HOSTS ||
                !sha.matches(Regex("[0-9a-f]{64}"))
            ) null else UpdateInfo(
                versionName = version,
                tagName = "v$version",
                changelog = it.optString("changelog", ""),
                apkUrl = apkUrl,
                sizeBytes = it.optLong("size", 0L),
                sha256 = sha
            )
        }
    } catch (_: Exception) {
        null
    }

    private fun checkGithub(): UpdateInfo? {
        return try {
            val req = Request.Builder().url(API_URL)
                .header("User-Agent", "RedShift/${BuildConfig.VERSION_NAME}")
                .build()
            val json = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                JSONObject(resp.body?.string() ?: return null)
            }
            val tag = json.optString("tag_name", "").removePrefix("v")
            if (!tag.matches(Regex("\\d+(\\.\\d+){1,3}([+-][0-9A-Za-z.-]+)?"))) return null
            val assets = json.optJSONArray("assets")
            var apkUrl = ""
            var digest = ""
            var sizeBytes = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val name = a.optString("name", "")
                    if (name.endsWith(".apk") && a.optString("digest").matches(Regex("sha256:[0-9a-fA-F]{64}"))) {
                        digest = a.optString("digest").substringAfter(':')
                        apkUrl = a.optString("browser_download_url", "")
                        sizeBytes = a.optLong("size", 0L)
                        break
                    }
                }
            }
            if (!apkUrl.startsWith("https://github.com/$REPO/releases/download/")) return null
            UpdateInfo(
                versionName = tag,
                tagName = json.optString("tag_name", tag),
                changelog = json.optString("body", ""),
                apkUrl = apkUrl,
                sizeBytes = sizeBytes,
                sha256 = digest
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Downloads the release APK into cacheDir/apk and returns the file, or null.
     * Call on a background dispatcher.
     */
    internal data class DownloadRoute(val url: String, val proxyPort: Int? = null)

    /** The tunnel is preferred when active; every mirror is verified using the same digest. */
    internal fun downloadRoutes(url: String, sha256: String, tunnelReady: Boolean): List<DownloadRoute> {
        val uri = runCatching { java.net.URI(url) }.getOrNull()
        val trusted = uri?.scheme.equals("https", true) && uri?.host?.lowercase() in (OWN_HOSTS + "github.com")
        if (!trusted || uri == null || uri.userInfo != null || uri.port !in listOf(-1,443) ||
            !sha256.matches(Regex("[0-9a-fA-F]{64}")) ||
            (uri.host.equals("github.com",true) && !uri.path.startsWith("/$REPO/releases/download/"))
        ) return emptyList()
        val result = mutableListOf<DownloadRoute>()
        if (tunnelReady) result += DownloadRoute(url, SingBoxManager.MIXED_PORT)
        result += DownloadRoute(url)
        result += DownloadRoute(url) // one more attempt can resume an interrupted transfer
        val file = uri?.path?.substringAfterLast('/').orEmpty()
        val match = Regex("^RedShift-(\\d+(?:\\.\\d+){1,3})\\.apk$", RegexOption.IGNORE_CASE).matchEntire(file)
        if (uri?.host?.lowercase() in OWN_HOSTS && match != null && sha256.matches(Regex("[0-9a-fA-F]{64}"))) {
            val mirror = "https://github.com/$REPO/releases/download/v${match.groupValues[1]}/$file"
            if (tunnelReady) result += DownloadRoute(mirror, SingBoxManager.MIXED_PORT)
            result += DownloadRoute(mirror)
        }
        return result
    }

    private val updateLock = Mutex()
    private const val MAX_BYTES = 256L * 1024 * 1024

    private fun matchesDigest(file: File, sha256: String): Boolean {
        if (!sha256.matches(Regex("[0-9a-fA-F]{64}")) || !file.isFile || file.length() !in 1..MAX_BYTES) return false
        val md = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }.equals(sha256, ignoreCase = true)
    }

    private fun cachedFile(context: Context) = File(context.cacheDir, "apk/redshift-update.apk")

    private fun pendingFile(context: Context) = File(context.cacheDir, "pending-install.json")

    private fun validatedCache(context: Context, update: UpdateInfo): File? {
        if (downloadRoutes(update.apkUrl, update.sha256, false).isEmpty()) return null
        val file = cachedFile(context)
        return try {
            file.takeIf { matchesDigest(it, update.sha256) && UpdateIdentity.accepts(context, it) }
        } catch (_: IOException) { null }
    }

    suspend fun cachedApk(context: Context, update: UpdateInfo, returnedFromSettings: Boolean = false): File? =
        withContext(Dispatchers.IO) {
            updateLock.withLock {
                if (returnedFromSettings) pendingFile(context).delete()
                validatedCache(context, update)
            }
        }

    // Unknown-sources settings can outlive the entire process. Keep a single-use
    // receipt outside the FileProvider directories. It never authorizes installation.
    internal suspend fun rememberPermissionRequest(context: Context, update: UpdateInfo) =
        withContext(Dispatchers.IO) {
            updateLock.withLock {
                val receipt = pendingFile(context)
                receipt.delete()
                if (validatedCache(context, update) == null) return@withLock false
                val tmp = File(context.cacheDir, "pending-install.tmp")
                try {
                    if (update.apkUrl.length <= 2048 && '?' !in update.apkUrl && '#' !in update.apkUrl) {
                        val obj = JSONObject().put("version", update.versionName)
                            .put("url", update.apkUrl).put("digest", update.sha256)
                            .put("created", System.currentTimeMillis())
                        tmp.writeText(obj.toString())
                        tmp.renameTo(receipt)
                    }
                } catch (_: IOException) {
                    // Pending metadata is optional when the current process survives.
                } finally { tmp.delete() }
                true
            }
        }

    internal suspend fun takePendingUpdate(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
        updateLock.withLock {
            val receipt = pendingFile(context)
            if (!receipt.isFile) return@withLock null
            try {
                if (receipt.length() !in 1..8192) return@withLock null
                val data = JSONObject(receipt.readText())
                val age = System.currentTimeMillis() - data.getLong("created")
                val version = data.getString("version")
                if (age !in 0L..3_600_000L ||
                    !version.matches(Regex("\\d+(\\.\\d+){1,3}([+-][0-9A-Za-z.-]+)?")) ||
                    !isNewerVersion(version, BuildConfig.VERSION_NAME)) return@withLock null
                val update = UpdateInfo(version, "v$version", "", data.getString("url"),
                    cachedFile(context).length(), data.getString("digest"))
                update.takeIf { validatedCache(context, it) != null }
            } catch (_: IOException) { null }
              catch (_: org.json.JSONException) { null }
            finally { receipt.delete() }
        }
    }

    suspend fun downloadApk(context: Context, url: String, sha256: String = "", onProgress: (Long, Long) -> Unit = { _, _ -> }): File? =
        withContext(Dispatchers.IO) {
            val routes = downloadRoutes(url, sha256, RedShiftVpnService.tunReady)
            if (routes.isEmpty()) return@withContext null
            downloadApkFromRoutes(context, routes, sha256, onProgress)?.takeIf {
                UpdateIdentity.accepts(context,it)
            }
        }

    internal suspend fun downloadApkFromRoutes(context: Context, routes: List<DownloadRoute>, sha256: String = "", onProgress: (Long, Long) -> Unit = { _, _ -> }): File? = withContext(Dispatchers.IO) {
        updateLock.withLock { downloadLocked(context, routes, sha256, onProgress) }
    }

    private suspend fun downloadLocked(context: Context, routes: List<DownloadRoute>, sha256: String, onProgress: (Long, Long) -> Unit): File? {
        val out = cachedFile(context)
        val dir = requireNotNull(out.parentFile).apply { mkdirs() }
        try {
            if (matchesDigest(out, sha256)) {
                onProgress(out.length(), out.length())
                return out
            }
        } catch (_: IOException) {
            // Eviction by Android can race the initial lookup.
        }
        val partial = File(dir, "redshift-update.apk.part")
        try {
            partial.delete()
            for (route in routes) {
                currentCoroutineContext().ensureActive()
                try {
                    // Resume only when the expected digest will verify the assembled file.
                    val offset = if (sha256.isNotBlank()) partial.length() else 0L
                    val req = Request.Builder().url(route.url)
                        .header("User-Agent", "RedShift/${BuildConfig.VERSION_NAME}")
                        .header("Accept-Encoding", "identity")
                        .apply { if (offset > 0) header("Range", "bytes=$offset-") }
                        .build()
                    val routeClient = client.newBuilder().readTimeout(45, TimeUnit.SECONDS)
                        .apply { if (route.proxyPort != null) proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", route.proxyPort))) }
                        .build()
                    routeClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IOException("Update HTTP ${resp.code}")
                        val body = resp.body ?: throw IOException("Empty update response")
                        if (resp.code == 206 && offset == 0L) throw IOException("Unexpected partial update")
                        val append = offset > 0 && resp.code == 206
                        val range = if (append) Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(resp.header("Content-Range").orEmpty()) else null
                        if (append && (range == null || range.groupValues[1].toLongOrNull() != offset)) {
                            partial.delete()
                            throw IOException("Invalid update range")
                        }
                        val expected = if (append) range!!.groupValues[3].toLong() else body.contentLength()
                        val start = if (append) offset else 0L
                        val maxBytes = MAX_BYTES
                        if (expected > maxBytes || start > maxBytes) throw IOException("Update too large")
                        var copied = start
                        var lastReported = 0L
                        body.byteStream().use { input ->
                            FileOutputStream(partial, append).use { output ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    copied += n
                                    if (copied > maxBytes) throw IOException("Update too large")
                                    output.write(buf, 0, n)
                                    val now = System.nanoTime()
                                    if (now - lastReported >= 200_000_000L) { onProgress(copied, expected); lastReported = now }
                                }
                            }
                        }
                        if (copied == 0L || (expected >= 0 && copied != expected)) throw IOException("Incomplete update")
                        if (sha256.isNotBlank() && !matchesDigest(partial, sha256)) {
                            partial.delete()
                            throw IOException("Update hash mismatch")
                        }
                        if (!partial.renameTo(out)) throw IOException("Cannot save update")
                        onProgress(copied, expected)
                        return out
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Try the next route; retain verified-range bytes only for digest-checked files.
                    if (sha256.isBlank()) partial.delete()
                }
            }
            return null
        } finally {
            partial.delete()
        }
    }

    /**
     * Launches the Android package installer with a FileProvider URI. Returns
     * false when the app is not allowed to install unknown apps yet.
     */
    fun canInstall(context: Context) = android.os.Build.VERSION.SDK_INT < 26 ||
        context.packageManager.canRequestPackageInstalls()

    fun installApk(context: Context, apkFile: File): Boolean {
        if (!canInstall(context)) return false
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(intent)
        }.onFailure {
            return false
        }
        return true
    }

    /** Deep-links to the "install unknown apps" settings for our package. */
    fun installPermissionIntent(context: Context) = Intent(
        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}")
    )
}

package ru.redpillcloud.redshift.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import ru.redpillcloud.redshift.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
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
            var sizeBytes = 0L
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val name = a.optString("name", "")
                    if (name.endsWith(".apk")) {
                        apkUrl = a.optString("browser_download_url", "")
                        sizeBytes = a.optLong("size", 0L)
                        break
                    }
                }
            }
            if (apkUrl.isBlank()) return null
            UpdateInfo(
                versionName = tag,
                tagName = json.optString("tag_name", tag),
                changelog = json.optString("body", ""),
                apkUrl = apkUrl,
                sizeBytes = sizeBytes
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Downloads the release APK into cacheDir/apk and returns the file, or null.
     * Call on a background dispatcher.
     */
    suspend fun downloadApk(context: Context, url: String, sha256: String = ""): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "apk").apply { mkdirs() }
        val out = File(dir, "redshift-update.apk")
        val partial = File(dir, "redshift-update.apk.part")
        try {
            partial.delete()
            val req = Request.Builder().url(url)
                .header("User-Agent", "RedShift/${BuildConfig.VERSION_NAME}")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val body = resp.body ?: return@withContext null
                val expected = body.contentLength()
                val copied = body.byteStream().use { input ->
                    partial.outputStream().use { output -> input.copyTo(output) }
                }
                if (copied == 0L || (expected >= 0 && copied != expected)) return@withContext null
            }
            if (sha256.isNotBlank()) {
                val md = java.security.MessageDigest.getInstance("SHA-256")
                partial.inputStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        md.update(buf, 0, n)
                    }
                }
                val actual = md.digest().joinToString("") { "%02x".format(it) }
                if (!actual.equals(sha256, ignoreCase = true)) return@withContext null
            }
            if (out.exists() && !out.delete()) return@withContext null
            if (!partial.renameTo(out)) return@withContext null
            out
        } catch (_: Exception) {
            null
        } finally {
            partial.delete()
        }
    }

    /**
     * Launches the Android package installer with a FileProvider URI. Returns
     * false when the app is not allowed to install unknown apps yet.
     */
    fun installApk(context: Context, apkFile: File): Boolean {
        val pm = context.packageManager
        if (android.os.Build.VERSION.SDK_INT >= 26 && !pm.canRequestPackageInstalls()) return false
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
    fun openInstallPermissionSettings(context: Context) {
        val intent = Intent(
            android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}

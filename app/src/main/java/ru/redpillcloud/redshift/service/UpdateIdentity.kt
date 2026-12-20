package ru.redpillcloud.redshift.service

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

internal object UpdateIdentity {
    data class Identity(val name: String, val version: Long, val signers: Set<String>)

    fun matches(current: Identity, next: Identity): Boolean =
        current.name.isNotBlank() && current.name == next.name && current.version < next.version &&
            current.signers.isNotEmpty() && current.signers == next.signers

    @Suppress("DEPRECATION")
    private fun identity(p: PackageInfo): Identity {
        val certs = if (Build.VERSION.SDK_INT >= 28) p.signingInfo?.apkContentsSigners else p.signatures
        val signers = certs.orEmpty().map { sig ->
            MessageDigest.getInstance("SHA-256").digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
        val version = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong()
        return Identity(p.packageName,version,signers)
    }

    // Intentional signer changes need an explicit migration. Android's installer
    // remains the final authority and verifies the APK again.
    @Suppress("DEPRECATION")
    fun accepts(context: Context, apk: File): Boolean = runCatching {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val current = pm.getPackageInfo(context.packageName,flags)
        val next = pm.getPackageArchiveInfo(apk.absolutePath,flags) ?: return false
        matches(identity(current),identity(next))
    }.getOrDefault(false)
}

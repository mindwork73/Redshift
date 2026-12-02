package ru.redpillcloud.redshift.service

import java.io.File
import java.io.InputStream

/**
 * Makes [target] identical to the file bundled in the APK, so an app update also updates the
 * copies made by an earlier version. The new content goes to a temporary file first: a failed
 * copy leaves the old file in place. Returns true when the file was (re)written.
 */
internal fun syncBundledFile(target: File, openBundled: () -> InputStream): Boolean {
    val tmp = File(target.path + ".tmp")
    return try {
        val bundled = openBundled().use { it.readBytes() }
        if (target.isFile && target.length() == bundled.size.toLong() && target.readBytes().contentEquals(bundled)) {
            return false
        }
        tmp.writeBytes(bundled)
        // Android replaces the target in one step; Windows (unit tests) needs it deleted first.
        tmp.renameTo(target) || (target.delete() && tmp.renameTo(target))
    } catch (_: Exception) {
        false
    } finally {
        tmp.delete()
    }
}

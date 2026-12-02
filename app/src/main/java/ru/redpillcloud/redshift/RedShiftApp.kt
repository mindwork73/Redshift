package ru.redpillcloud.redshift

import android.app.Application
import android.util.Log
import ru.redpillcloud.redshift.service.DiagLog
import ru.redpillcloud.redshift.service.SettingsStore
import java.io.File
import java.io.FileWriter

class RedShiftApp : Application() {

    lateinit var settingsStore: SettingsStore
        private set

    override fun onCreate() {
        super.onCreate()
        DiagLog.init(filesDir)
        captureNativeStderr()
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                // One line in the shared log keeps the crash in sequence with the events
                // that led to it (the stack itself goes to the crashes/ folder).
                DiagLog.d("Crash", "uncaught on ${thread.name}: $throwable")
                val crashDir = File(filesDir, "crashes")
                crashDir.mkdirs()
                val crashFile = File(crashDir, "crash_${System.currentTimeMillis()}.txt")
                FileWriter(crashFile).use { w ->
                    w.write("Thread: ${thread.name}\n")
                    w.write("Time: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(java.util.Date())}\n\n")
                    throwable.printStackTrace(java.io.PrintWriter(w))
                }
                Log.e("RedShiftCrash", "Crash saved to ${crashFile.absolutePath}", throwable)
            } catch (_: Exception) {}
            defaultHandler?.uncaughtException(thread, throwable)
        }
        settingsStore = SettingsStore(this)
    }

    /**
     * The tunnel core is Go inside libsingbox.so: when it panics, Go prints the reason and
     * stack to file descriptor 2 and kills the process. On Android fd 2 goes nowhere, so a
     * native crash left no trace at all. Point fd 2 at a file the diagnostics can include.
     */
    private fun captureNativeStderr() {
        try {
            val file = File(filesDir, NATIVE_STDERR_FILE)
            if (file.length() > NATIVE_STDERR_MAX_BYTES) {
                val tail = file.readBytes().takeLast(NATIVE_STDERR_MAX_BYTES / 2).toByteArray()
                file.writeBytes(tail)
            }
            val out = java.io.FileOutputStream(file, true)
            out.write("\n--- process start ${System.currentTimeMillis()} ---\n".toByteArray())
            out.flush()
            android.system.Os.dup2(out.fd, 2)
            nativeStderr = out
        } catch (_: Throwable) {
        }
    }

    companion object {
        const val NATIVE_STDERR_FILE = "native_stderr.log"
        private const val NATIVE_STDERR_MAX_BYTES = 256 * 1024
        /** Kept open for the life of the process: fd 2 points at it. */
        private var nativeStderr: java.io.FileOutputStream? = null
    }
}

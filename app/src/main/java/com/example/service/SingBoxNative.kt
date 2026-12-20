/*
 * JNI bridge: libsingbox.so exports Java_com_example_service_SingBoxNative_*, so this class
 * must stay in package com.example.service to match the JNI symbols in the packaged library.
 * The rest of the app lives in ru.redpillcloud.redshift.
 */
package com.example.service

import android.util.Log

object SingBoxNative {
    private const val TAG = "SingBoxNative"

    init {
        try {
            System.loadLibrary("singbox")
        } catch (t: Throwable) {
            Log.e(TAG, "loadLibrary failed: ${t.message}")
        }
    }

    external fun borrowsTunFd(): Int
    external fun start(tunFd: Int): Int
    external fun stop()
    external fun alive(): Int
}

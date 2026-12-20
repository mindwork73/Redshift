package ru.redpillcloud.redshift.service

import java.security.SecureRandom
import okhttp3.OkHttpClient
import org.json.JSONObject

/** New for each VPN connection. Not a data class: never print the bearer. */
class ControllerSession {
    private val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }
        .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

    internal fun config() = JSONObject().apply {
        put("external_controller", "127.0.0.1:${SingBoxConfigGenerator.CLASH_API_PORT}")
        put("secret", secret)
        put("default_mode", "Rule")
    }

    internal fun client(port: Int) = OkHttpClient.Builder()
        .proxy(java.net.Proxy.NO_PROXY)
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor { chain ->
            val request = chain.request()
            val url = request.url
            if (url.scheme != "http" || url.host != "127.0.0.1" || url.port != port) {
                throw java.io.IOException("Unexpected controller endpoint")
            }
            chain.proceed(request.newBuilder().header("Authorization", "Bearer $secret").build())
        }
}

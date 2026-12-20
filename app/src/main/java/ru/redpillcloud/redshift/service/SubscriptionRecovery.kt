package ru.redpillcloud.redshift.service

internal object SubscriptionRecovery {
    private val pattern = Regex(
        """https://(www\.redpillcloud\.ru|redpillcloud\.ru|sub-backup\.redpillcloud\.ru|sub-alt\.redpillcloud\.ru:8443)(/sub/(?:white/|hy2/|v2box/|auto/|olcrtc/|xauto/|xauto-select/)?[a-zA-Z0-9_-]{1,128})"""
    )

    private val requestId = Regex("[a-f0-9]{32}")

    fun supportCode(target: String, headers: List<String>): String? {
        val id = headers.singleOrNull() ?: return null
        if (!requestId.matches(id) || !pattern.matches(target)) return null
        val short = id.take(12)
        val token = target.substringAfterLast('/').lowercase()
        return short.takeUnless { token.contains(it) || it.contains(token) }
    }

    fun temporaryFailure(code: String): Boolean =
        code in setOf("timeout", "dns", "connection", "network") ||
            code.matches(Regex("http_5[0-9][0-9]"))

    // A numeric name in an ordinary third-party feed does not identify a RedPill user.
    // Even a first-party hint requires a matching account API response.
    fun accountHint(url: String, apiBase: String, profileName: String?): Long? {
        val path = pattern.matchEntire(url.removeSuffix("/"))?.groupValues?.get(2)
            ?: url.removePrefix(apiBase.trimEnd('/')).takeIf {
                it != url && it.matches(Regex("/sub/[0-9]{1,19}"))
            } ?: return null
        val raw = path.substringAfterLast("/")
        val hint = if (raw.all { it in '0'..'9' }) raw else profileName?.trim()
        return hint?.toLongOrNull()?.takeIf { it > 0 }
    }

    fun usesLegacyNumber(raw: String): Boolean {
        val path = pattern.matchEntire(raw)?.groupValues?.get(2) ?: return false
        val number = path.substringAfterLast('/')
        return number.all { it in '0'..'9' } && (number.toLongOrNull() ?: 0L) > 0L
    }

    private val hosts = listOf("www.redpillcloud.ru", "sub-backup.redpillcloud.ru", "sub-alt.redpillcloud.ru:8443")

    fun alternatives(raw: String): List<String> {
        val match = pattern.matchEntire(raw) ?: return emptyList()
        val current = if (match.groupValues[1] == "redpillcloud.ru") hosts.first() else match.groupValues[1]
        return hosts.filterNot { it == current }.map { "https://" + it + match.groupValues[2] }
    }
}

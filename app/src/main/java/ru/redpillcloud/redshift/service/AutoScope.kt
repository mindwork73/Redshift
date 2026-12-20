package ru.redpillcloud.redshift.service

import ru.redpillcloud.redshift.model.Server
import java.security.MessageDigest

// Keep the existing, explicitly global id for upgrades. A newly chosen source
// stays pinned across refreshes and must never expand when that source vanishes.
private const val PREFIX = AUTO_SERVER_ID + "."
internal fun preserveAutoChoice(selected: String, candidate: String): String =
    if (candidate == AUTO_SERVER_ID && selected.isAutoChoice()) selected else candidate

fun String.isAutoChoice() = this == AUTO_SERVER_ID || startsWith(PREFIX)

private fun identity(server: Server): String = server.subscriptionUrl.ifBlank { "manual:" + server.id }

private fun scopeId(source: String) = PREFIX + MessageDigest.getInstance("SHA-256")
    .digest(source.toByteArray(Charsets.UTF_8)).joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }

internal data class AutoSource(val choice: String, val host: String?, val count: Int)

internal fun autoSources(servers: List<Server>): List<AutoSource> =
    autoSelectionCandidates(servers).groupBy(::identity).map { (source, group) ->
        val host = runCatching { java.net.URI(source).takeIf {
            it.scheme.equals("https", true) || it.scheme.equals("http", true)
        }?.host }.getOrNull()
        AutoSource(scopeId(source), host, group.size)
    }

internal fun autoIncludes(choice: String, server: Server): Boolean = choice == AUTO_SERVER_ID ||
    (choice.startsWith(PREFIX) && choice == scopeId(identity(server)))

internal fun scopedAutoOrder(choice: String, servers: List<Server>): List<Server> {
    if (choice == AUTO_SERVER_ID) return autoSelectionOrder(servers)
    if (!choice.startsWith(PREFIX)) return emptyList()
    val eligible = servers.groupBy(::identity).entries.singleOrNull { scopeId(it.key) == choice }
    return eligible?.let { autoSelectionOrder(it.value) }.orEmpty()
}

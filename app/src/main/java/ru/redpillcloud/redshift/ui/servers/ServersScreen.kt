package ru.redpillcloud.redshift.ui.servers

import ru.redpillcloud.redshift.model.Server
import ru.redpillcloud.redshift.model.ConnectionState
import ru.redpillcloud.redshift.ui.icons.AppIcons
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.redpillcloud.redshift.ui.DASH
import ru.redpillcloud.redshift.ui.RedShiftState
import ru.redpillcloud.redshift.ui.components.GlassSurface
import ru.redpillcloud.redshift.ui.components.GlassIconButton
import ru.redpillcloud.redshift.ui.components.GradientButton
import ru.redpillcloud.redshift.ui.components.ImportSubscriptionSheet
import ru.redpillcloud.redshift.ui.components.PingPill
import ru.redpillcloud.redshift.ui.components.ProtocolPill
import ru.redpillcloud.redshift.ui.components.Screen
import ru.redpillcloud.redshift.ui.components.ScreenHeader
import ru.redpillcloud.redshift.ui.components.SectionTitle
import ru.redpillcloud.redshift.ui.t
import ru.redpillcloud.redshift.ui.theme.RedRadius
import ru.redpillcloud.redshift.ui.theme.RedSize
import ru.redpillcloud.redshift.ui.theme.RedSpace
import ru.redpillcloud.redshift.ui.theme.RedType
import ru.redpillcloud.redshift.ui.theme.VpnColors
import java.util.Locale

/** Servers whose name marks them as a whitelist ("БС"/"BS"), plus any OLCRTC connection,
 *  go into a separate trailing section. */
private fun isWhitelistServer(server: Server): Boolean {
    val name = server.name.uppercase(Locale.US)
    val protocol = server.protocol.uppercase(Locale.US)
    return name.contains("БС") || name.contains("BS") || protocol.contains("OLCRTC")
}

/**
 * Servers tab (REDESIGN.md §8.2): the real `RedShiftState.servers` list — no limits,
 * no free/premium split, no invented counts.
 */
@Composable
fun ServersScreen() {
    var showImportSheet by remember { mutableStateOf(false) }
    var serverToDelete by remember { mutableStateOf<Server?>(null) }

    val servers = RedShiftState.servers.toList()
    val selectedId = RedShiftState.selectedServerId
    val sortByPing = RedShiftState.sortByPing

    // Whitelisted ("БС"/"BS") servers form their own trailing section (§ user request).
    val whitelistedServers = servers.filter { isWhitelistServer(it) }
    val regularServers = servers.filterNot { isWhitelistServer(it) }

    // Order: Amnezia -> Hysteria -> Trojan/SS -> other protocols; active first, then latency, then name.
    fun protocolGroup(server: Server): Int {
        val p = server.protocol.uppercase(Locale.US)
        return when {
            p.contains("AMNEZIA") -> 0
            p.contains("HYSTERIA") -> 1
            p.contains("TROJAN") || p.contains("SHADOWSOCKS") || p == "SS" -> 2
            p.contains("OLCRTC") -> 3
            else -> 4
        }
    }

    val ordered = regularServers.sortedWith(
        compareBy<Server> { protocolGroup(it) }
            .thenBy { if (sortByPing && it.latency > 0) it.latency else Int.MAX_VALUE }
            .thenBy { it.name }
    )

    val whitelistOrdered = whitelistedServers.sortedWith(
        compareBy<Server> { isWhitelistServer(it) }
            .thenBy { if (sortByPing && it.latency > 0) it.latency else Int.MAX_VALUE }
            .thenBy { it.name }
    )

    Screen(scrollable = true) {
        ScreenHeader(
            title = t("nav_servers"),
            actions = {
                GlassIconButton(
                    icon = AppIcons.Sort,
                    contentDescription = t("cd_sort_by_ping"),
                    onClick = { RedShiftState.setSortByPingEnabled(!RedShiftState.sortByPing) },
                    tint = if (sortByPing) VpnColors.Accent else VpnColors.TextPrimary
                )
                GlassIconButton(
                    icon = AppIcons.NetworkPing,
                    contentDescription = t("cd_ping_all"),
                    onClick = { RedShiftState.pingAllServers() }
                )
                GlassIconButton(
                    icon = AppIcons.Add,
                    contentDescription = t("add_server_btn"),
                    onClick = { showImportSheet = true }
                )
            }
        )

        Spacer(Modifier.height(RedSpace.L))
        if (RedShiftState.subscriptionUrls.isNotEmpty()) {
            GradientButton(
                text = if (RedShiftState.isRefreshingSubscriptions) t("subscription_refreshing") else t("refresh_all_subscriptions"),
                enabled = !RedShiftState.isRefreshingSubscriptions && !RedShiftState.isImporting,
                icon = AppIcons.Refresh,
                onClick = { RedShiftState.refreshSubscriptions() }
            )
            RedShiftState.subscriptionRefreshMessage?.let { message ->
                Spacer(Modifier.height(RedSpace.Xs))
                Text(message, style = RedType.Caption, color = VpnColors.TextSecondary)
            }
            Spacer(Modifier.height(RedSpace.M))
        }
        if (RedShiftState.connectionState == ConnectionState.DISCONNECTED && RedShiftState.vpnError != null) {
            GlassSurface(modifier = Modifier.fillMaxWidth()) {
                Text(t("vpn_connect_failed"), style = RedType.BodyMedium, color = VpnColors.Danger)
                Text(t("vpn_error_${RedShiftState.vpnError}"), style = RedType.Caption, color = VpnColors.TextSecondary)
            }
            Spacer(Modifier.height(RedSpace.M))
        }

        if (servers.isEmpty()) {
            EmptyServers(onAddSubscription = { showImportSheet = true })
        } else {
            SectionTitle(text = "${t("all_servers")} (${ordered.size})")
            Text(
                text = t("delete_server_hint"),
                style = RedType.Caption,
                color = VpnColors.TextTertiary
            )
            Spacer(Modifier.height(RedSpace.Xs))

            GlassSurface(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 0.dp, vertical = RedSpace.Xs)
            ) {
                ordered.forEachIndexed { index, server ->
                    ServerRow(
                        server = server,
                        isActive = server.id == selectedId,
                        showDivider = index != ordered.lastIndex,
                        onClick = {
                            // Always means "tunnel me through this server": while a session
                            // is live (or still connecting) the old one is torn down first,
                            // otherwise the service keeps the olcRTC room / SOCKS port and
                            // the new attempt fails behind the dying one.
                            RedShiftState.selectServer(server.id)
                            RedShiftState.restartConnection()
                        },
                        onLongClick = { serverToDelete = server }
                    )
                }
            }

            if (whitelistOrdered.isNotEmpty()) {
                Spacer(Modifier.height(RedSpace.M))
                SectionTitle(text = t("whitelist_servers"))
                Spacer(Modifier.height(RedSpace.Xs))

                GlassSurface(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = RedSpace.Xs)
                ) {
                    whitelistOrdered.forEachIndexed { index, server ->
                        ServerRow(
                            server = server,
                            isActive = server.id == selectedId,
                            showDivider = index != whitelistOrdered.lastIndex,
                            onClick = {
                                RedShiftState.selectServer(server.id)
                                RedShiftState.restartConnection()
                            },
                            onLongClick = { serverToDelete = server }
                        )
                    }
                }
            }
        }

        // Shown whenever the user deleted something, so deleted servers can be brought back
        // even when the visible list is (almost) empty.
        if (RedShiftState.hiddenServers.isNotEmpty()) {
            Spacer(Modifier.height(RedSpace.S))
            GradientButton(
                text = t("restore_hidden_servers"),
                onClick = { RedShiftState.restoreHiddenServers() }
            )
        }

        Spacer(Modifier.height(RedSpace.M))
    }

    if (showImportSheet) {
        ImportSubscriptionSheet(onDismissRequest = { showImportSheet = false })
    }

    serverToDelete?.let { server ->
        AlertDialog(
            onDismissRequest = { serverToDelete = null },
            title = { Text(text = t("delete_server")) },
            text = { Text(text = "${server.name}\n\n${t("delete_server_confirm")}") },
            containerColor = VpnColors.Background,
            titleContentColor = VpnColors.TextPrimary,
            textContentColor = VpnColors.TextSecondary,
            confirmButton = {
                TextButton(onClick = {
                    RedShiftState.removeServer(server.id)
                    serverToDelete = null
                }) {
                    Text(text = t("delete"), color = VpnColors.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { serverToDelete = null }) {
                    Text(text = t("cancel"), color = VpnColors.TextSecondary)
                }
            }
        )
    }
}

/** Placeholder shown when there is not a single server yet (§8.2). */
@Composable
private fun EmptyServers(onAddSubscription: () -> Unit) {
    GlassSurface(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(RedSpace.Xl)
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(VpnColors.GlassFillStrong),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = AppIcons.Cloud,
                contentDescription = null,
                tint = VpnColors.TextTertiary,
                modifier = Modifier.size(28.dp)
            )
        }

        Spacer(Modifier.height(RedSpace.M))

        Text(
            text = t("empty_servers"),
            style = RedType.Title,
            color = VpnColors.TextPrimary
        )

        Spacer(Modifier.height(RedSpace.Xs))

        Text(
            text = t("empty_servers_desc"),
            style = RedType.Caption,
            color = VpnColors.TextSecondary
        )

        Spacer(Modifier.height(RedSpace.L))

        GradientButton(
            text = t("add_subscription"),
            onClick = onAddSubscription
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ServerRow(
    server: Server,
    isActive: Boolean,
    showDivider: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = RedSize.ServerRow)
                .clip(RoundedCornerShape(RedRadius.Small))
                .background(if (isActive) VpnColors.SuccessSoft else Color.Transparent)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick
                )
                .padding(horizontal = RedSpace.M, vertical = RedSpace.S),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ru.redpillcloud.redshift.ui.components.ServerIcon(active = isActive, flag = RedShiftState.serverFlag(server))
            Spacer(Modifier.width(RedSpace.S))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = server.name,
                    style = RedType.BodyMedium,
                    color = VpnColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(RedSpace.Xxs))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(RedSpace.Xxs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ProtocolPill(protocol = server.protocol)
                    if (isActive) {
                        Text(t("server_active"), style = RedType.CaptionMedium, color = VpnColors.Success)
                    } else {
                        PingPill(latencyMs = server.latency)
                    }
                }
            }
            IconButton(onClick = onLongClick, modifier = Modifier.size(36.dp)) {
                Icon(AppIcons.Delete, contentDescription = t("delete_server"), tint = VpnColors.TextTertiary, modifier = Modifier.size(19.dp))
            }
        }

        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 68.dp)
                    .height(0.5.dp)
                    .background(VpnColors.Divider)
            )
        }
    }
}

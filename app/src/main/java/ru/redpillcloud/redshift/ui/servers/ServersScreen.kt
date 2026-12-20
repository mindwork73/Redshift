package ru.redpillcloud.redshift.ui.servers

import ru.redpillcloud.redshift.ui.components.FlagBadge
import ru.redpillcloud.redshift.ui.components.Neon
import ru.redpillcloud.redshift.ui.components.NeonRadio
import ru.redpillcloud.redshift.ui.components.SignalBars

import ru.redpillcloud.redshift.model.Server
import ru.redpillcloud.redshift.model.ConnectionState
import ru.redpillcloud.redshift.ui.icons.AppIcons
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.redpillcloud.redshift.ui.DASH
import ru.redpillcloud.redshift.ui.RedShiftState
import ru.redpillcloud.redshift.ui.components.GlassSurface
import ru.redpillcloud.redshift.ui.components.GlassIconButton
import ru.redpillcloud.redshift.ui.components.GradientButton
import ru.redpillcloud.redshift.ui.components.ImportSubscriptionSheet
import ru.redpillcloud.redshift.service.SubscriptionRecovery
import ru.redpillcloud.redshift.ui.components.PingPill
import ru.redpillcloud.redshift.ui.components.ProtocolPill
import ru.redpillcloud.redshift.ui.components.Screen
import ru.redpillcloud.redshift.ui.components.ScreenHeader
import ru.redpillcloud.redshift.ui.components.SectionTitle
import ru.redpillcloud.redshift.ui.t
import ru.redpillcloud.redshift.ui.rememberAutoAction
import ru.redpillcloud.redshift.service.isAutoChoice
import ru.redpillcloud.redshift.service.AUTO_SERVER_ID
import ru.redpillcloud.redshift.service.autoSelectionCandidates
import ru.redpillcloud.redshift.ui.theme.RedRadius
import ru.redpillcloud.redshift.ui.theme.RedSize
import ru.redpillcloud.redshift.ui.theme.RedSpace
import ru.redpillcloud.redshift.ui.theme.RedType
import ru.redpillcloud.redshift.ui.theme.VpnColors

/**
 * Servers tab (REDESIGN.md §8.2): the real `RedShiftState.servers` list — no limits,
 * no free/premium split, no invented counts.
 */
@Composable
fun ServersScreen() {
    var showImportSheet by remember { mutableStateOf(false) }
    var serverToDelete by remember { mutableStateOf<Server?>(null) }
    var search by remember { mutableStateOf("") }
    var showAutoInfo by remember { mutableStateOf(false) }

    val servers = RedShiftState.servers.toList()
    val chooseAuto = rememberAutoAction()
    val selectedId = RedShiftState.selectedServerId
    val sortByPing = RedShiftState.sortByPing

    // Sections: subscription (in the subscription's own order, "⚡ Авто" first as in Happ),
    // Amnezia keys, whitelist servers, then anything added by hand.
    val filteredServers = servers.filter { search.isBlank() || it.name.contains(search.trim(), true) || it.protocol.contains(search.trim(), true) }
    val sections = groupServers(filteredServers, sortByPing)

    Screen(scrollable = true) {
        ScreenHeader(
            title = t("nav_servers"),
            actions = {
                GlassIconButton(
                    icon = AppIcons.Add,
                    contentDescription = t("add_server_btn"),
                    onClick = { showImportSheet = true }
                )
            }
        )

        Spacer(Modifier.height(RedSpace.M))
        OutlinedTextField(
            value = search, onValueChange = { search = it }, singleLine = true,
            placeholder = { Text(t("servers_search"), color = VpnColors.TextTertiary, fontSize = 14.sp) },
            trailingIcon = { Icon(AppIcons.Search, contentDescription = null, tint = Color.White) },
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(50),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Neon.Mint.copy(alpha = .6f),
                unfocusedBorderColor = Neon.CardBorder,
                focusedContainerColor = Color(0xFF14261B),
                unfocusedContainerColor = Color(0xFF14261B)
            )
        )
        Spacer(Modifier.height(RedSpace.S))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            ServerAction(t(if (RedShiftState.isPingingServers) "servers_pinging" else "cd_ping_all"), AppIcons.NetworkPing, Modifier.weight(1f), enabled = !RedShiftState.isPingingServers) { RedShiftState.pingAllServers() }
            ServerAction(t("cd_sort_by_ping"), AppIcons.Sort, Modifier.weight(1f), active = sortByPing) { RedShiftState.setSortByPingEnabled(!sortByPing) }
        }
        Spacer(Modifier.height(RedSpace.S))
        if (RedShiftState.subscriptionUrls.isNotEmpty()) {
            if (RedShiftState.subscriptionUrls.any(SubscriptionRecovery::usesLegacyNumber)) {
                Text(t("legacy_link_help"), style = RedType.Caption, color = VpnColors.TextSecondary)
                Spacer(Modifier.height(RedSpace.Xs))
            }
            TextButton(onClick = { RedShiftState.refreshSubscriptions() }, enabled = !RedShiftState.isRefreshingSubscriptions && !RedShiftState.isImporting) {
                Icon(AppIcons.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (RedShiftState.isRefreshingSubscriptions) t("subscription_refreshing") else t("refresh_all_subscriptions"), fontSize = 12.sp)
            }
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
            if (filteredServers.isEmpty()) Text(t("servers_no_matches"), color = VpnColors.TextSecondary, modifier = Modifier.padding(vertical = 20.dp))
            sections.forEachIndexed { sectionIndex, (section, list) ->
                Spacer(Modifier.height(RedSpace.M))
                SectionTitle(text = "${t(section.titleKey)} (${list.size})")
                Spacer(Modifier.height(RedSpace.Xs))
                Column(Modifier.fillMaxWidth()) {
                    if (sectionIndex == 0 && search.isBlank() && autoSelectionCandidates(servers).isNotEmpty()) {
                        AutoServerRow(active = selectedId.isAutoChoice(), onInfo = { showAutoInfo = true }, onClick = chooseAuto)
                    }
                    list.forEachIndexed { index, server ->
                        ServerRow(
                            server = server,
                            isActive = server.id == selectedId,
                            showDivider = index != list.lastIndex,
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
            }
        }

        Spacer(Modifier.height(RedSpace.M))
    }

    if (showAutoInfo) {
        AlertDialog(
            onDismissRequest = { showAutoInfo = false },
            title = { Text(t("servers_auto_info")) },
            text = { Text(t("servers_auto_explain")) },
            confirmButton = { TextButton(onClick = { showAutoInfo = false }) { Text(t("done")) } },
            containerColor = VpnColors.Background,
            titleContentColor = VpnColors.TextPrimary,
            textContentColor = VpnColors.TextSecondary
        )
    }
    if (showImportSheet) {
        ImportSubscriptionSheet(onDismissRequest = { showImportSheet = false })
    }

    serverToDelete?.let { server ->
        val isSubscription = RedShiftState.isSubscriptionServer(server)
        AlertDialog(
            onDismissRequest = { serverToDelete = null },
            title = { Text(text = t(if (isSubscription) "subscription_remove" else "delete_server")) },
            text = { Text(text = "${server.name}\n\n${t(if (isSubscription) "subscription_remove_confirm" else "delete_server_confirm")}") },
            containerColor = VpnColors.Background,
            titleContentColor = VpnColors.TextPrimary,
            textContentColor = VpnColors.TextSecondary,
            confirmButton = {
                TextButton(onClick = {
                    if (isSubscription) RedShiftState.removeSubscription(server.subscriptionUrl)
                    else RedShiftState.removeServer(server.id)
                    serverToDelete = null
                }) {
                    Text(text = t(if (isSubscription) "subscription_remove" else "delete"), color = VpnColors.Danger)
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

@Composable
private fun ServerAction(label: String, icon: ImageVector, modifier: Modifier = Modifier, active: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Row(modifier.clip(RoundedCornerShape(14.dp)).background(if (active) VpnColors.SuccessSoft else VpnColors.GlassFillStrong)
        .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = VpnColors.Accent, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = VpnColors.TextPrimary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AutoServerRow(active: Boolean, onInfo: () -> Unit, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (active) VpnColors.SuccessSoft else Color.Transparent)
        .clickable(onClick = onClick).padding(horizontal = RedSpace.M, vertical = RedSpace.S), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Neon.MintSoft).border(1.dp, Neon.Mint.copy(alpha = .5f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(AppIcons.Route, contentDescription = null, tint = Neon.Mint, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(RedSpace.S))
        Column(Modifier.weight(1f)) {
            val activeName = RedShiftState.autoActiveServerId?.let { id -> RedShiftState.servers.find { it.id == id }?.name }
            Text(t("servers_auto_title"), color = VpnColors.TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            val hint = if (active && RedShiftState.selectedServerId == AUTO_SERVER_ID) t("auto_global") else t("servers_auto_subtitle")
            Text(if (active && activeName != null) "→ $activeName" else hint, color = Neon.Muted, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = onInfo, modifier = Modifier.size(40.dp)) {
            Icon(AppIcons.Info, contentDescription = t("servers_auto_info"), tint = VpnColors.TextSecondary, modifier = Modifier.size(19.dp))
        }
        SelectionDot(active)
    }
}

@Composable
private fun SelectionDot(selected: Boolean) {
    NeonRadio(selected)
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
                .background(if (isActive) Neon.MintSoft.copy(alpha = .12f) else Color.Transparent)
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = onLongClick
                )
                .padding(horizontal = RedSpace.M, vertical = RedSpace.S),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FlagBadge(RedShiftState.serverFlag(server), size = 40.dp, active = isActive)
            Spacer(Modifier.width(RedSpace.S))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = server.name.replace(Regex("^[\\x{1F1E6}-\\x{1F1FF}]{2}\\s*"), "").ifBlank { server.name },
                    color = Color.White,
                    fontSize = 16.sp,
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
                        Text(t(if (RedShiftState.connectionState == ConnectionState.CONNECTED) "server_active" else "server_selected"), style = RedType.CaptionMedium, color = VpnColors.Success)
                    } else {
                        PingPill(latencyMs = server.latency)
                    }
                }
            }
            SignalBars(server.latency)
            IconButton(onClick = onLongClick, modifier = Modifier.size(34.dp)) {
                Icon(AppIcons.Delete, contentDescription = t("delete_server"), tint = VpnColors.TextTertiary.copy(alpha = .7f), modifier = Modifier.size(17.dp))
            }
            SelectionDot(isActive)
        }

        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp)
                    .height(1.dp)
                    .background(VpnColors.Divider)
            )
        }
    }
}

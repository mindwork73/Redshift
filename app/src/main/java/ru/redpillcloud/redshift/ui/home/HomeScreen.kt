package ru.redpillcloud.redshift.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.redpillcloud.redshift.model.ConnectionState
import ru.redpillcloud.redshift.model.ConnectivityStatus
import ru.redpillcloud.redshift.model.Server
import ru.redpillcloud.redshift.service.AUTO_SERVER_ID
import ru.redpillcloud.redshift.service.autoSelectionCandidates
import ru.redpillcloud.redshift.ui.RedShiftState
import ru.redpillcloud.redshift.ui.components.BrandTopBar
import ru.redpillcloud.redshift.ui.components.Eyebrow
import ru.redpillcloud.redshift.ui.components.FlagBadge
import ru.redpillcloud.redshift.ui.components.Neon
import ru.redpillcloud.redshift.ui.components.SignalBars
import ru.redpillcloud.redshift.ui.formatDuration
import ru.redpillcloud.redshift.ui.formatPing
import ru.redpillcloud.redshift.ui.formatSpeedLabel
import ru.redpillcloud.redshift.ui.icons.AppIcons
import ru.redpillcloud.redshift.ui.t
import ru.redpillcloud.redshift.ui.rememberAutoAction
import ru.redpillcloud.redshift.service.isAutoChoice

private val SceneTop = Color(0xFF041A0E)
private val SceneBottom = Color(0xFF020B06)

@Composable
fun HomeScreen(onOpenServers: () -> Unit, onOpenSpeedTest: () -> Unit) {
    val state = RedShiftState.connectionState
    val server = RedShiftState.getSelectedServer()
    val mapServer = if (server?.id == AUTO_SERVER_ID) RedShiftState.autoActiveServerId?.let { id -> RedShiftState.servers.find { it.id == id } } else server
    val connected = state == ConnectionState.CONNECTED
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(SceneTop, SceneBottom)))) {
        val compact = maxHeight < 640.dp
        val mapHeight = maxHeight * (if (compact) .40f else .44f)
        // Map lives in the upper part of the screen, fading into the scene at its bottom edge.
        Box(Modifier.fillMaxWidth().height(mapHeight + 70.dp).padding(top = 70.dp)
            .clipToBounds().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(0f to Color.Transparent, .16f to Color.White,
                    .70f to Color.White, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
            }) {
            WorldMapBackground(state, mapServer, Modifier.fillMaxSize())
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 20.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            BrandTopBar(
                left = AppIcons.Gauge, leftDescription = t("speed_test"), onLeft = onOpenSpeedTest,
                right = AppIcons.NetworkPing, rightDescription = t("nav_servers"), onRight = onOpenServers,
                rightTint = if (connected) Neon.Mint else Color.White
            )
            Spacer(Modifier.height(6.dp))
            StatusPill(state)
            Box(Modifier.fillMaxWidth().height(mapHeight - 40.dp), contentAlignment = Alignment.Center) {
                PowerButton(state, size = if (compact) 132.dp else 158.dp) { RedShiftState.toggleVpn() }
            }
            ConnectionMessage(state)
            Spacer(Modifier.weight(1f))
            ServerCard(server, connected, onOpenServers)
            Spacer(Modifier.height(if (compact) 14.dp else 22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(AppIcons.Zap, contentDescription = null, tint = Neon.Mint, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Eyebrow(t("home_quick_pick"))
            }
            Spacer(Modifier.height(if (compact) 10.dp else 14.dp))
            QuickPick(server, compact, onOpenServers)
            Spacer(Modifier.height(10.dp))
        }
    }
}

@Composable
private fun StatusPill(state: ConnectionState) {
    val (dot, text) = when (state) {
        ConnectionState.CONNECTED -> when (RedShiftState.connectivityStatus) {
            ConnectivityStatus.CHECKING -> Color(0xFFFFD60A) to t("tunnel_pending")
            ConnectivityStatus.UNCONFIRMED -> Color(0xFFFFD60A) to t("tunnel_no_confirmation")
            else -> Neon.Mint to "${t("connected")} · ${formatDuration(RedShiftState.sessionDurationSeconds)}"
        }
        ConnectionState.CONNECTING -> Color(0xFFFFD60A) to t("connecting")
        ConnectionState.DISCONNECTED -> Color(0xFFFF6B5E) to t("home_not_protected")
    }
    Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF14261B)).border(1.dp, Neon.CardBorder, RoundedCornerShape(50))
        .padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).background(dot, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Glowing power button over the map. Pulses while connecting, dims when disconnected. */
@Composable
private fun PowerButton(state: ConnectionState, size: Dp, onClick: () -> Unit) {
    val connected = state == ConnectionState.CONNECTED
    val pulse = rememberInfiniteTransition(label = "power")
    val wave by pulse.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "wave")
    val breathe by pulse.animateFloat(.96f, 1.04f, infiniteRepeatable(tween(1300, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breathe")
    val ring by animateColorAsState(
        when (state) { ConnectionState.CONNECTED -> Neon.Mint; ConnectionState.CONNECTING -> Neon.Mint.copy(alpha = .7f); else -> Color(0x66FFFFFF) },
        tween(500), label = "ring")
    val glow = if (connected) .55f else if (state == ConnectionState.CONNECTING) .35f else .12f
    Box(Modifier.size(size * 1.45f).drawBehind {
        val r = this.size.minDimension / 2
        drawCircle(Brush.radialGradient(listOf(Neon.Mint.copy(alpha = glow), Color.Transparent), center, r), r)
        if (state == ConnectionState.CONNECTING) {
            drawCircle(Neon.Mint.copy(alpha = (1f - wave) * .5f), r * (.62f + .38f * wave), style = Stroke(2.dp.toPx()))
        }
    }, contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(size).scale(if (state == ConnectionState.CONNECTING) breathe else 1f)
                .clip(CircleShape)
                .background(Brush.radialGradient(listOf(Color(0xFF2E8F5A), Color(0xFF0F3A22), Color(0xFF0A2416))))
                .border(5.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = .9f), ring, ring.copy(alpha = .5f))), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Box(Modifier.size(size * .78f).border(1.dp, Color.White.copy(alpha = .12f), CircleShape))
            Icon(AppIcons.PowerSettingsNew, contentDescription = t("app_title"), tint = Color.White, modifier = Modifier.size(size * .3f))
        }
    }
}

@Composable
private fun ConnectionMessage(state: ConnectionState) {
    val error = RedShiftState.vpnError
    val text = when {
        state == ConnectionState.DISCONNECTED && error != null -> t("vpn_connect_failed") + " · " + t("vpn_error_$error")
        state == ConnectionState.CONNECTED -> when (RedShiftState.connectivityStatus) {
            ConnectivityStatus.CHECKING -> t("tunnel_checking")
            ConnectivityStatus.UNCONFIRMED -> t("tunnel_unconfirmed")
            else -> ""
        }
        state == ConnectionState.DISCONNECTED -> t("home_tap_to_connect")
        else -> ""
    }
    if (text.isNotEmpty()) Text(text, color = if (error != null && state == ConnectionState.DISCONNECTED) Color(0xFFFFB4A9) else Neon.Muted,
        fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 2, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun ServerCard(server: Server?, connected: Boolean, onOpenServers: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
            .background(Brush.horizontalGradient(listOf(Color(0xFF1A3324), Color(0xFF12261A))))
            .border(1.dp, Neon.CardBorder, RoundedCornerShape(22.dp))
            .clickable(onClick = onOpenServers).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FlagBadge(RedShiftState.serverFlag(server), size = 42.dp, active = connected)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(if (server == null) t("no_server_selected") else shortName(server), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            if (connected) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(AppIcons.ArrowDown, contentDescription = null, tint = Neon.Mint, modifier = Modifier.size(13.dp))
                    Text(formatSpeedLabel(RedShiftState.downloadSpeed), color = Neon.Muted, fontSize = 12.sp)
                    Spacer(Modifier.width(10.dp))
                    Icon(AppIcons.ArrowUp, contentDescription = null, tint = Neon.Mint, modifier = Modifier.size(13.dp))
                    Text(formatSpeedLabel(RedShiftState.uploadSpeed), color = Neon.Muted, fontSize = 12.sp)
                }
            } else {
                Text(server?.protocol?.takeIf { it.isNotBlank() && it != "AUTO" } ?: t("servers_auto_subtitle"),
                    color = Neon.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        SignalBars(server?.latency ?: 0)
        Spacer(Modifier.width(10.dp))
        Icon(AppIcons.ChevronRight, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

/** Auto · current server · all servers — the three round shortcuts under the card. */
@Composable
private fun QuickPick(server: Server?, compact: Boolean, onOpenServers: () -> Unit) {
    val autoAvailable = autoSelectionCandidates(RedShiftState.servers.toList()).isNotEmpty()
    val autoActive = RedShiftState.selectedServerId.isAutoChoice()
    val chooseAuto = rememberAutoAction()
    val big = if (compact) 64.dp else 74.dp
    val small = if (compact) 46.dp else 52.dp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top) {
        Shortcut(Modifier.weight(1f), label = t("smart_auto_name"), caption = null) {
            Box(Modifier.size(small).clip(CircleShape).background(if (autoActive) Neon.MintSoft else Color(0xFF1C3326))
                .border(if (autoActive) 2.dp else 1.dp, if (autoActive) Neon.Mint else Neon.CardBorder, CircleShape)
                .clickable(enabled = autoAvailable, onClick = chooseAuto),
                contentAlignment = Alignment.Center) {
                Icon(AppIcons.Route, contentDescription = t("smart_auto_name"), tint = if (autoActive) Neon.Mint else Color.White, modifier = Modifier.size(22.dp))
            }
        }
        Shortcut(Modifier.weight(1.4f), label = shortName(server), caption = formatPing(server?.latency ?: 0).takeIf { (server?.latency ?: 0) > 0 }) {
            FlagBadge(RedShiftState.serverFlag(server), size = big, active = RedShiftState.connectionState == ConnectionState.CONNECTED,
                modifier = Modifier.clickable(onClick = onOpenServers))
        }
        Shortcut(Modifier.weight(1f), label = t("home_all_servers"), caption = RedShiftState.servers.size.toString()) {
            Box(Modifier.size(small).clip(CircleShape).background(Color(0xFF1C3326)).border(1.dp, Neon.CardBorder, CircleShape)
                .clickable(onClick = onOpenServers), contentAlignment = Alignment.Center) {
                Icon(AppIcons.More, contentDescription = t("home_all_servers"), tint = Neon.Mint, modifier = Modifier.size(24.dp))
            }
        }
    }
}

private fun shortName(server: Server?): String {
    val name = server?.name ?: return "—"
    // Drop the leading flag emoji: the badge above already shows it.
    return name.replace(Regex("^[\\x{1F1E6}-\\x{1F1FF}]{2}\\s*"), "").ifBlank { name }
}

@Composable
private fun Shortcut(modifier: Modifier, label: String, caption: String?, icon: @Composable () -> Unit) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.height(78.dp), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.height(6.dp))
        Text(label, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, letterSpacing = .5.sp)
        if (caption != null) Text(caption, color = Neon.Muted, fontSize = 12.sp, maxLines = 1)
    }
}

package ru.redpillcloud.redshift.ui.profile

import ru.redpillcloud.redshift.model.Subscription
import ru.redpillcloud.redshift.ui.icons.AppIcons
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.Intent
import android.net.Uri
import ru.redpillcloud.redshift.ui.DASH
import ru.redpillcloud.redshift.ui.RedShiftState
import ru.redpillcloud.redshift.ui.UiText
import ru.redpillcloud.redshift.ui.components.GlassSurface
import ru.redpillcloud.redshift.ui.components.Neon
import ru.redpillcloud.redshift.ui.components.GlassIconButton
import ru.redpillcloud.redshift.ui.components.GradientButton
import ru.redpillcloud.redshift.ui.components.ListItem
import ru.redpillcloud.redshift.ui.components.PlanPill
import ru.redpillcloud.redshift.ui.components.Screen
import ru.redpillcloud.redshift.ui.components.ScreenHeader
import ru.redpillcloud.redshift.ui.isPremiumPlan
import ru.redpillcloud.redshift.ui.t
import ru.redpillcloud.redshift.ui.theme.RedSpace
import ru.redpillcloud.redshift.ui.theme.RedType
import ru.redpillcloud.redshift.ui.theme.VpnColors

/** Support bot handle — the one the user reaches for real (typo for @redpillcloudbot handle is 100% broken). */
private const val SupportBot = "@redpillcloud_bot"

/**
 * Profile tab (REDESIGN.md §8.4): account identity, the real subscription and logout.
 * Anything the API has not returned renders as a dash, never as a guess.
 */
@Composable
fun ProfileScreen() {
    var showLogoutDialog by remember { mutableStateOf(false) }

    val userInfo = RedShiftState.userInfo
    val telegramId = RedShiftState.telegramToken
    val isLoadingUser = RedShiftState.isLoadingUser
    val plan = RedShiftState.subscriptionPlan
    val expiry = RedShiftState.subscriptionExpiry

    val username = userInfo?.username?.takeIf { it.isNotBlank() }
    val deviceLimit = userInfo?.subscription?.devicesLimit ?: 0
    val devicesUsed = userInfo?.let {
        if (it.deviceCount > 0) it.deviceCount else it.subscription?.devices?.size ?: 0
    } ?: 0

    Screen(scrollable = true) {
        ScreenHeader(
            title = t("profile_title"),
            actions = {
                if (isLoadingUser) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = VpnColors.Accent,
                        strokeWidth = 2.dp
                    )
                } else {
                    GlassIconButton(
                        icon = AppIcons.Refresh,
                        contentDescription = t("cd_refresh"),
                        enabled = RedShiftState.isLoggedIn,
                        onClick = {
                            telegramId.toLongOrNull()?.let { id ->
                                RedShiftState.refreshUserData(id)
                            }
                        }
                    )
                }
            }
        )

        Spacer(Modifier.height(RedSpace.L))

        ProfileSummary(
            username = if (RedShiftState.isLoggedIn) username ?: t("signed_in") else t("not_signed_in"),
            telegramId = telegramId,
            plan = plan,
            expiry = expiry,
            devicesUsed = devicesUsed,
            deviceLimit = deviceLimit
        )

        Spacer(Modifier.height(RedSpace.M))

        SubscriptionOffers()

        Spacer(Modifier.height(RedSpace.M))

        // ── Support ──
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = RedSpace.M, vertical = RedSpace.Xs)
        ) {
            val context = LocalContext.current
            ListItem(
                title = t("support_bot"),
                subtitle = SupportBot,
                leadingIcon = AppIcons.Shield,
                showChevron = true,
                onClick = {
                    val tg = Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?domain=redpillcloud_bot"))
                    try {
                        context.startActivity(tg)
                    } catch (_: Exception) {
                        try {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/redpillcloud_bot"))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (_: Exception) {}
                    }
                }
            )
        }

        Spacer(Modifier.height(RedSpace.Xl))

        GradientButton(
            text = t("logout"),
            icon = AppIcons.Logout,
            enabled = RedShiftState.isLoggedIn,
            onClick = { showLogoutDialog = true }
        )

        Spacer(Modifier.height(RedSpace.M))
    }

    if (showLogoutDialog) {
        AlertDialog(
            onDismissRequest = { showLogoutDialog = false },
            title = { Text(text = t("logout")) },
            text = { Text(text = t("logout_confirm")) },
            containerColor = VpnColors.Background,
            titleContentColor = VpnColors.TextPrimary,
            textContentColor = VpnColors.TextSecondary,
            confirmButton = {
                TextButton(onClick = {
                    RedShiftState.logout()
                    showLogoutDialog = false
                }) {
                    Text(text = t("logout"), color = VpnColors.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutDialog = false }) {
                    Text(text = t("cancel"), color = VpnColors.TextSecondary)
                }
            }
        )
    }
}


/** Account details use real server data; no subscription values are inferred. */
@Composable
private fun ProfileSummary(username: String, telegramId: String, plan: String, expiry: String, devicesUsed: Int, deviceLimit: Int) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
        .background(Brush.verticalGradient(listOf(Color(0xFF1B4830), Color(0xFF0C2517))))
        .border(1.dp, Neon.Mint.copy(alpha = .24f), RoundedCornerShape(24.dp))
        .padding(18.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(18.dp)).background(Neon.MintSoft), contentAlignment = Alignment.Center) {
                Icon(AppIcons.Person, contentDescription = null, tint = Neon.Mint, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(username, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Text("${t("telegram_id")}: ${telegramId.ifBlank { DASH }}", color = Neon.Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(18.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Neon.Mint.copy(alpha = .16f)))
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth()) {
            ProfileMetric(t("subscription_plan"), readablePlan(plan), Modifier.weight(1f))
            ProfileMetric(t("subscription_expiry"), readableExpiry(expiry), Modifier.weight(1.25f))
        }
        if (deviceLimit > 0) {
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(AppIcons.Shield, contentDescription = null, tint = Neon.Mint, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(7.dp))
                Text("${t("devices")}: ${UiText.format("device_count", devicesUsed, deviceLimit)}", color = Neon.Muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun ProfileMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(label, color = Neon.Muted, fontSize = 11.sp)
        Spacer(Modifier.height(5.dp))
        Text(value, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private fun readablePlan(plan: String): String {
    val match = Regex("^(starter|pro|family)_(1|3|6|12)m$", RegexOption.IGNORE_CASE).matchEntire(plan)
        ?: return plan.ifBlank { DASH }
    val name = match.groupValues[1].lowercase().replaceFirstChar { it.uppercase() }
    return "$name · ${match.groupValues[2]} ${t("offers_month_short")}"
}

private fun readableExpiry(expiry: String): String {
    val match = Regex("^(\\d{4})-(\\d{2})-(\\d{2})(.*)$").matchEntire(expiry.trim())
        ?: return expiry.ifBlank { DASH }
    return "${match.groupValues[3]}.${match.groupValues[2]}.${match.groupValues[1]}${match.groupValues[4]}"
}

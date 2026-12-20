package ru.redpillcloud.redshift.ui.settings

import ru.redpillcloud.redshift.model.Subscription
import ru.redpillcloud.redshift.service.SubscriptionRecovery
import ru.redpillcloud.redshift.model.RoutingMode
import ru.redpillcloud.redshift.model.ConnectionState
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ru.redpillcloud.redshift.ui.icons.AppIcons
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.LaunchedEffect
import ru.redpillcloud.redshift.service.DiagnosticExporter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import ru.redpillcloud.redshift.BuildConfig
import ru.redpillcloud.redshift.ui.LocalizationState
import ru.redpillcloud.redshift.ui.RedShiftState
import ru.redpillcloud.redshift.ui.UiText
import ru.redpillcloud.redshift.ui.components.GlassSurface
import ru.redpillcloud.redshift.ui.components.Neon
import ru.redpillcloud.redshift.ui.components.GradientButton
import ru.redpillcloud.redshift.ui.components.GlassSheet
import ru.redpillcloud.redshift.ui.components.ImportSubscriptionSheet
import ru.redpillcloud.redshift.ui.components.LanguageSheet
import ru.redpillcloud.redshift.ui.components.ListItem
import ru.redpillcloud.redshift.ui.components.Screen
import ru.redpillcloud.redshift.ui.components.ScreenHeader
import ru.redpillcloud.redshift.ui.components.SectionTitle
import ru.redpillcloud.redshift.ui.components.SegmentedControl
import ru.redpillcloud.redshift.ui.components.ToggleRow
import ru.redpillcloud.redshift.ui.DASH
import ru.redpillcloud.redshift.ui.shortenUrl
import ru.redpillcloud.redshift.ui.t
import ru.redpillcloud.redshift.ui.theme.RedRadius
import ru.redpillcloud.redshift.ui.theme.RedSpace
import ru.redpillcloud.redshift.ui.theme.RedType
import ru.redpillcloud.redshift.ui.theme.VpnColors

/** Support bot handle — the same one the onboarding mentions (REDESIGN.md §8.0). */
private const val SupportBot = "@redpillcloud_bot"

/** Opens the support bot in Telegram, falling back to the web client. */
private fun openSupportBot(context: android.content.Context) {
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

/**
 * Settings tab (REDESIGN.md §8.3). Every row is bound to a real [RedShiftState] field;
 * nothing here is decorative or invented.
 */
@Composable
fun SettingsScreen(onOpenSplitApps: () -> Unit = {}) {
    var showSubscriptionSheet by remember { mutableStateOf(false) }
    var showImportSheet by remember { mutableStateOf(false) }
    var showLanguageSheet by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    var showDomainSheet by remember { mutableStateOf(false) }
    var showKillSwitchDialog by remember { mutableStateOf(false) }
    val screenContext = LocalContext.current
    var reportOpen by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<DiagnosticExporter.Preview?>(null) }
    var previewFailed by remember { mutableStateOf(false) }
    fun openReport() {
        if (RedShiftState.reportStatus == "sending" || reportOpen) return
        previewFailed = false
        preview = null
        reportOpen = true
    }
    fun closeReport() {
        reportOpen = false
        preview = null
    }

    Screen(scrollable = true) {
        ScreenHeader(title = t("nav_settings"))
        Spacer(Modifier.height(RedSpace.M))
        SettingsStatusCard()
        Spacer(Modifier.height(RedSpace.L))

        // ── 1. Subscription ──
        SectionTitle(text = t("subscription"))
        Spacer(Modifier.height(RedSpace.Xs))
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = RedSpace.M, vertical = RedSpace.Xs)
        ) {
            ListItem(
                title = t("subscription"),
                subtitle = if (RedShiftState.subscriptionPlan.isBlank()) {
                    t("no_subscription")
                } else {
                    RedShiftState.subscriptionPlan
                },
                leadingIcon = AppIcons.Cloud,
                showChevron = true,
                showDivider = true,
                onClick = { showSubscriptionSheet = true }
            )
            ListItem(
                title = t("import_title"),
                subtitle = t("import_hint"),
                wrapLabels = true,
                leadingIcon = AppIcons.SdStorage,
                showChevron = true,
                onClick = { showImportSheet = true }
            )
        }

        SectionSpacer()

        // ── 2. Connection ──
        SectionTitle(text = t("section_connection"))
        Spacer(Modifier.height(RedSpace.Xs))
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = RedSpace.M, vertical = RedSpace.Xs)
        ) {
            ToggleRow(
                title = t("auto_reconnect"),
                checked = RedShiftState.autoReconnect,
                onCheckedChange = { RedShiftState.updateAutoReconnect(it) },
                leadingIcon = AppIcons.Refresh,
                showDivider = true
            )
            BackgroundPowerRow()
            // Kill switch is the system Always-on VPN with "Block connections without VPN":
            // Android itself drops traffic while the tunnel is down, so it cannot be bypassed
            // by a crash of the app. This row opens the system VPN screen where it is enabled.
            ListItem(
                title = t("kill_switch"),
                subtitle = t("kill_switch_hint"),
                wrapLabels = true,
                leadingIcon = AppIcons.Lock,
                showChevron = true,
                onClick = { showKillSwitchDialog = true }
            )
        }

        SectionSpacer()

        // ── 3. Routing ──
        SectionTitle(text = t("section_routing"))
        Spacer(Modifier.height(RedSpace.Xs))
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = RedSpace.M, vertical = RedSpace.S)
        ) {
            Text(
                text = t("routing_hint"),
                style = RedType.Caption,
                color = VpnColors.TextTertiary
            )
            Spacer(Modifier.height(RedSpace.S))
            SegmentedControl(
                options = listOf(RoutingMode.GLOBAL, RoutingMode.RULE),
                selected = RedShiftState.routingMode,
                onSelect = { RedShiftState.applyRoutingMode(it) },
                label = { mode ->
                    when (mode) {
                        RoutingMode.GLOBAL -> t("routing_global")
                        RoutingMode.RULE -> t("routing_rule")
                        RoutingMode.DIRECT -> t("routing_direct")
                    }
                }
            )
            Spacer(Modifier.height(RedSpace.S))
            Text(
                text = when (RedShiftState.routingMode) {
                    RoutingMode.GLOBAL -> t("routing_global_desc")
                    RoutingMode.RULE -> t("routing_rule_desc")
                    RoutingMode.DIRECT -> t("routing_direct_desc")
                },
                style = RedType.Caption,
                color = VpnColors.TextSecondary
            )
            Spacer(Modifier.height(RedSpace.S))
            ToggleRow(
                title = t("block_ads"),
                subtitle = t("block_ads_desc"),
                checked = RedShiftState.blockAds,
                onCheckedChange = { RedShiftState.applyBlockAds(it) },
                leadingIcon = AppIcons.Shield
            )
        }

        SectionSpacer()

        // ── 3.5. Split tunneling ──
        SectionTitle(text = t("section_split_tunnel"))
        Spacer(Modifier.height(RedSpace.Xs))
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = RedSpace.M, vertical = RedSpace.S)
        ) {
            ToggleRow(
                title = t("split_tunnel"),
                subtitle = t("split_tunnel_desc"),
                checked = RedShiftState.splitTunnelEnabled,
                onCheckedChange = { RedShiftState.setSplitEnabled(it) },
                leadingIcon = AppIcons.Lock,
                checkedTrackColor = VpnColors.Success,
                showDivider = RedShiftState.splitTunnelEnabled
            )
            if (RedShiftState.splitTunnelEnabled) {
                SegmentedControl(
                    options = listOf(true, false),
                    selected = RedShiftState.splitTunnelByApps,
                    onSelect = { RedShiftState.setSplitByApps(it) },
                    label = { byApps -> if (byApps) t("split_by_apps") else t("split_by_domains") }
                )
                Spacer(Modifier.height(RedSpace.S))
                val byApps = RedShiftState.splitTunnelByApps
                val count = if (byApps) RedShiftState.splitApps.size else RedShiftState.splitDomains.size
                ListItem(
                    title = if (byApps) t("split_apps_title") else t("split_domains_title"),
                    trailingText = UiText.format("split_selected_count", count),
                    showChevron = true,
                    showDivider = true,
                    onClick = {
                        if (byApps) onOpenSplitApps() else showDomainSheet = true
                    }
                )
                ToggleRow(
                    title = if (RedShiftState.splitTunnelOnly) {
                        t("split_only_selected")
                    } else {
                        t("split_exclude_selected")
                    },
                    subtitle = if (RedShiftState.splitTunnelOnly) {
                        t("split_only_selected_desc")
                    } else {
                        t("split_exclude_selected_desc")
                    },
                    checked = RedShiftState.splitTunnelOnly,
                    onCheckedChange = { RedShiftState.setSplitOnly(it) },
                    checkedTrackColor = VpnColors.Success
                )
            }
        }

        SectionSpacer()

        // ── 4. Language ──
        SectionTitle(text = t("language"))
        Spacer(Modifier.height(RedSpace.Xs))
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = RedSpace.M, vertical = RedSpace.Xs)
        ) {
            ListItem(
                title = t("language"),
                subtitle = LocalizationState.currentLanguage.nativeName,
                leadingIcon = AppIcons.Public,
                showChevron = true,
                onClick = { showLanguageSheet = true }
            )
        }

        SectionSpacer()

        // ── 5. Auto refresh ──
        SectionTitle(text = t("section_auto_refresh"))
        Spacer(Modifier.height(RedSpace.Xs))
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = RedSpace.M, vertical = RedSpace.S)
        ) {
            ToggleRow(
                title = t("auto_refresh"),
                checked = RedShiftState.autoRefresh,
                onCheckedChange = { enabled ->
                    RedShiftState.setAutoRefreshEnabled(enabled, RedShiftState.autoRefreshInterval)
                }
            )
            Spacer(Modifier.height(RedSpace.S))
            Text(
                text = t("refresh_interval"),
                style = RedType.Caption,
                color = VpnColors.TextTertiary
            )
            Spacer(Modifier.height(RedSpace.Xs))
            SegmentedControl(
                options = listOf(6, 12, 24),
                selected = RedShiftState.autoRefreshInterval,
                onSelect = { hours ->
                    RedShiftState.setAutoRefreshEnabled(RedShiftState.autoRefresh, hours)
                },
                label = { hours -> UiText.format("every_n_hours", hours) }
            )
            Spacer(Modifier.height(RedSpace.S))
            ListItem(
                title = t("last_refresh"),
                trailingText = if (RedShiftState.lastRefreshTime > 0L) {
                    LocalizationState.formatDate(RedShiftState.lastRefreshTime)
                } else {
                    t("never")
                },
                leadingIcon = AppIcons.Refresh
            )
        }

        SectionSpacer()

        // ── 6. Data ──
        SectionTitle(text = t("section_data"))
        Spacer(Modifier.height(RedSpace.Xs))
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = RedSpace.M, vertical = RedSpace.Xs)
        ) {
            ListItem(
                title = t("reset_cache"),
                leadingIcon = AppIcons.DataUsage,
                titleColor = VpnColors.Danger,
                onClick = { showResetDialog = true }
            )
        }

        SectionSpacer()

        // ── 7. About ──
        SectionTitle(text = t("section_about"))
        Spacer(Modifier.height(RedSpace.Xs))
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = RedSpace.M, vertical = RedSpace.Xs)
        ) {
            // Support tool: bundles the app's own debug log, sing-box err.txt and saved
            // crash reports and opens the share sheet, so a device-only failure can be
            // diagnosed without adb. Tapping the version row is the entry point.
            ListItem(
                title = t("version"),
                trailingText = BuildConfig.VERSION_NAME,
                leadingIcon = AppIcons.Info,
                showDivider = true,
                onClick = { openReport() }
            )
            ListItem(
                title = t("check_updates"),
                subtitle = when {
                    RedShiftState.isCheckingUpdate -> t("checking_updates")
                    RedShiftState.updateCheckError == "up_to_date" -> t("up_to_date")
                    RedShiftState.updateCheckError == "update_check_failed" -> t("update_check_failed")
                    else -> ""
                },
                leadingIcon = AppIcons.Refresh,
                showDivider = true,
                onClick = {
                    if (!RedShiftState.isCheckingUpdate) {
                        RedShiftState.checkForUpdates()
                    }
                }
            )
            val report = RedShiftState.reportStatus
            ListItem(
                title = t("send_report"),
                subtitle = when {
                    report == "sending" -> t("send_report_sending")
                    report?.startsWith("sent:") == true -> t("send_report_sent").replace("{id}", report.removePrefix("sent:"))
                    report == "too_many" -> t("send_report_too_many")
                    report == "failed" -> t("send_report_failed")
                    else -> t("send_report_hint")
                },
                leadingIcon = AppIcons.Share,
                showDivider = true,
                onClick = { openReport() }
            )
            ListItem(
                title = t("support"),
                subtitle = SupportBot,
                leadingIcon = AppIcons.VerifiedUser,
                showChevron = true,
                onClick = { openSupportBot(screenContext) }
            )
        }

        Spacer(Modifier.height(RedSpace.M))
    }

    if (reportOpen) {
        LaunchedEffect(Unit) {
            val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                DiagnosticExporter.prepare(screenContext.applicationContext)
            }
            preview = result
            previewFailed = result == null
        }
        val snapshot = preview
        AlertDialog(
            onDismissRequest = { closeReport() },
            title = { Text(t("report_preview")) },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                    if (snapshot == null) {
                        Text(t(if (previewFailed) "report_error" else "report_wait"))
                    } else {
                        Text(t("report_privacy"))
                        TextButton(onClick = {
                            if (DiagnosticExporter.share(screenContext, snapshot)) closeReport()
                            else android.widget.Toast.makeText(screenContext, t("report_error"), android.widget.Toast.LENGTH_SHORT).show()
                        }) { Text(t("report_share")) }
                        Text(snapshot.text, fontSize = 12.sp, lineHeight = 17.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = snapshot != null, onClick = {
                    snapshot?.let { closeReport(); RedShiftState.sendDiagnosticReport(it) }
                }) { Text(t("report_send")) }
            },
            dismissButton = { TextButton(onClick = { closeReport() }) { Text(t("cancel")) } }
        )
    }

    if (showKillSwitchDialog) {
        AlertDialog(
            onDismissRequest = { showKillSwitchDialog = false },
            title = { Text(t("kill_switch")) },
            text = { Text(t("kill_switch_explain")) },
            confirmButton = { TextButton(onClick = {
                showKillSwitchDialog = false
                runCatching { screenContext.startActivity(Intent(android.provider.Settings.ACTION_VPN_SETTINGS)) }
            }) { Text(t("open_android_settings")) } },
            dismissButton = { TextButton(onClick = { showKillSwitchDialog = false }) { Text(t("cancel")) } }
        )
    }
    if (showSubscriptionSheet) {
        SubscriptionSheet(onDismissRequest = { showSubscriptionSheet = false })
    }
    if (showImportSheet) {
        ImportSubscriptionSheet(onDismissRequest = { showImportSheet = false })
    }
    if (showLanguageSheet) {
        LanguageSheet(onDismissRequest = { showLanguageSheet = false })
    }
    if (showDomainSheet) {
        SplitDomainsSheet(onDismissRequest = { showDomainSheet = false })
    }
    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text(text = t("reset_cache")) },
            text = { Text(text = t("reset_cache_confirm")) },
            containerColor = VpnColors.Background,
            titleContentColor = VpnColors.TextPrimary,
            textContentColor = VpnColors.TextSecondary,
            confirmButton = {
                TextButton(onClick = {
                    RedShiftState.clearSavedServersAndSubscriptions()
                    showResetDialog = false
                }) {
                    Text(text = t("reset_cache"), color = VpnColors.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog = false }) {
                    Text(text = t("cancel"), color = VpnColors.TextSecondary)
                }
            }
        )
    }
}

// A cold start may be restoring the installer. Only ask about power on an explicit tap.
@Composable
internal fun BackgroundPowerRow() {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    fun exempt() = runCatching {
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true
    }.getOrDefault(false)
    var allowed by remember(context) { mutableStateOf(exempt()) }
    var failed by remember { mutableStateOf(false) }
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) allowed = exempt()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    ListItem(
        title = t("background_power"),
        wrapLabels = true,
        subtitle = t(when {
            allowed -> "background_power_allowed"
            failed -> "background_power_error"
            else -> "background_power_hint"
        }),
        leadingIcon = AppIcons.PowerSettingsNew,
        showChevron = true,
        showDivider = true,
        onClick = {
            val packageUri = Uri.fromParts("package", context.packageName, null)
            val action = if (exempt()) Settings.ACTION_APPLICATION_DETAILS_SETTINGS
                else Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
            failed = runCatching { context.startActivity(Intent(action, packageUri)) }
                .recoverCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)) }
                .isFailure
        }
    )
}

@Composable
private fun SettingsStatusCard() {
    val state = RedShiftState.connectionState
    val status = when (state) {
        ConnectionState.CONNECTED -> t("connected")
        ConnectionState.CONNECTING -> t("connecting")
        ConnectionState.DISCONNECTED -> t("disconnected")
    }
    val shape = RoundedCornerShape(20.dp)
    Row(Modifier.fillMaxWidth().clip(shape)
        .background(Brush.horizontalGradient(listOf(Color(0xFF1C4E31), Color(0xFF0D2919))))
        .border(1.dp, Neon.Mint.copy(alpha = .22f), shape).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(AppIcons.Shield, contentDescription = null, tint = Neon.Mint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(t("section_connection"), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(status, color = Neon.Muted, fontSize = 12.sp)
        }
        Box(Modifier.size(8.dp).background(if (state == ConnectionState.CONNECTED) Neon.Mint else Neon.Muted, androidx.compose.foundation.shape.CircleShape))
    }
}

@Composable
private fun SectionSpacer() {
    Spacer(Modifier.height(RedSpace.Xxl))
}

/**
 * Subscription details sheet (REDESIGN.md §8.3.1): tariff, expiry, link, refresh and remove.
 * Values come straight from [RedShiftState]; missing values render as a dash.
 */
@Composable
private fun SubscriptionSheet(onDismissRequest: () -> Unit) {
    val plan = RedShiftState.subscriptionPlan
    val expiry = RedShiftState.subscriptionExpiry
    val url = RedShiftState.subscriptionUrl
    var confirmRemoval by remember(url) { mutableStateOf(false) }
    val legacy = SubscriptionRecovery.usesLegacyNumber(url)
    val importing = RedShiftState.isImporting || RedShiftState.isRefreshingSubscriptions

    GlassSheet(onDismissRequest = onDismissRequest, title = t("subscription")) {
        if (RedShiftState.subscriptionUrls.size > 1) {
            RedShiftState.subscriptionUrls.forEachIndexed { index, item ->
                val host = runCatching { Uri.parse(item).host }.getOrNull().orEmpty()
                TextButton(enabled = !importing, onClick = { RedShiftState.selectSubscription(item) }) {
                    val suffix = if (SubscriptionRecovery.usesLegacyNumber(item)) " · " + t("legacy_link_label") else ""
                    Text("${if (item == url) "✓ " else ""}${index + 1}. $host$suffix")
                }
            }
        }
        DetailRow(label = t("subscription_plan"), value = plan.ifBlank { DASH })
        DetailRow(label = t("subscription_expiry"), value = expiry.ifBlank { DASH })
        DetailRow(label = t("subscription_url"), value = shortenUrl(url))
        if (legacy) {
            Spacer(Modifier.height(RedSpace.S))
            Text(t("legacy_link_help"), style = RedType.Caption, color = VpnColors.TextSecondary)
        }

        RedShiftState.subscriptionRefreshMessage?.let { message ->
            Spacer(Modifier.height(RedSpace.S))
            Text(message, style = RedType.Caption, color = VpnColors.TextSecondary)
        }

        Spacer(Modifier.height(RedSpace.L))

        if (importing) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = VpnColors.Accent,
                    strokeWidth = 2.dp
                )
            }
        } else {
            GradientButton(
                text = t("subscription_refresh"),
                enabled = url.isNotBlank(),
                onClick = { RedShiftState.refreshSubscriptions(url) }
            )
            Spacer(Modifier.height(RedSpace.Xs))
            GradientButton(
                text = t("subscription_remove"),
                enabled = url.isNotBlank(),
                onClick = { confirmRemoval = true }
            )
        }
    }
    if (confirmRemoval) {
        AlertDialog(
            onDismissRequest = { confirmRemoval = false },
            title = { Text(t("subscription_remove")) },
            text = {
                val label = if (legacy) t("legacy_link_label") else t("subscription")
                val position = RedShiftState.subscriptionUrls.indexOf(url)
                val ordinal = if (position >= 0) " ${position + 1}" else ""
                Text("$label$ordinal · ${shortenUrl(url)}\n\n${t("subscription_remove_confirm")}")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemoval = false
                    if (url == RedShiftState.subscriptionUrl) RedShiftState.removeSubscription(url)
                }) { Text(t("subscription_remove")) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemoval = false }) { Text(t("cancel")) }
            }
        )
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = RedSpace.Xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = RedType.Caption,
            color = VpnColors.TextTertiary,
            modifier = Modifier.width(120.dp)
        )
        Text(
            text = value,
            style = RedType.BodyMedium,
            color = VpnColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

private data class SplitAppItem(val packageName: String, val label: String)

/**
 * Domain list editor for split tunneling by sites: add a domain, remove with a tap.
 */
@Composable
private fun SplitDomainsSheet(onDismissRequest: () -> Unit) {
    var input by remember { mutableStateOf("") }

    GlassSheet(onDismissRequest = onDismissRequest, title = t("split_domains_title")) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.weight(1f)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text(text = t("split_domain_hint"), style = RedType.Caption) },
                    textStyle = RedType.BodyMedium,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = VpnColors.Accent,
                        unfocusedBorderColor = VpnColors.GlassBorder,
                        focusedTextColor = VpnColors.TextPrimary,
                        unfocusedTextColor = VpnColors.TextPrimary,
                        cursorColor = VpnColors.Accent
                    )
                )
            }
            Spacer(Modifier.width(RedSpace.S))
            GradientButton(
                text = t("split_add_domain"),
                onClick = {
                    if (input.isNotBlank()) {
                        RedShiftState.addSplitDomain(input)
                        input = ""
                    }
                }
            )
        }

        Spacer(Modifier.height(RedSpace.M))

        if (RedShiftState.splitDomains.isEmpty()) {
            Text(
                text = t("split_empty"),
                style = RedType.Caption,
                color = VpnColors.TextTertiary
            )
        } else {
            RedShiftState.splitDomains.forEach { domain ->
                ListItem(
                    title = domain,
                    trailingText = "✕",
                    trailingColor = VpnColors.TextTertiary,
                    onClick = { RedShiftState.removeSplitDomain(domain) }
                )
            }
        }
    }
}

package ru.redpillcloud.redshift.ui

import android.content.Context
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.core.content.ContextCompat
import ru.redpillcloud.redshift.ui.components.NavBar
import ru.redpillcloud.redshift.ui.home.HomeScreen
import ru.redpillcloud.redshift.ui.home.SpeedTestScreen
import ru.redpillcloud.redshift.ui.onboarding.OnboardingScreen
import ru.redpillcloud.redshift.ui.profile.ProfileScreen
import ru.redpillcloud.redshift.ui.servers.ServersScreen
import ru.redpillcloud.redshift.ui.settings.SettingsScreen
import ru.redpillcloud.redshift.ui.settings.SplitTunnelAppsScreen
import ru.redpillcloud.redshift.ui.theme.VpnColors
import kotlinx.coroutines.launch

/** The four bottom-navigation tabs (REDESIGN.md section 6). */
enum class MainTab(val labelKey: String) {
    Home("nav_home"),
    Servers("nav_servers"),
    Settings("nav_settings"),
    Profile("nav_profile")
}

/**
 * Root composable of the app - the signature is frozen, MainActivity calls it (REDESIGN.md section 2).
 *
 * Shows onboarding while the user has not completed it yet, otherwise a [Scaffold] with the
 * four-tab [NavBar] and a 250ms cross-fade between tabs. There are no nested navigation stacks:
 * every tab owns its whole screen.
 *
 * The onboarding "done" flag is persisted in the `redshift_ui_prefs` SharedPreferences
 * (ui layer only, service code is untouched), so it survives restarts.
 */
@Composable
fun MainAppContainer() {
    var currentTab by rememberSaveable { mutableStateOf(MainTab.Home) }
    var splitAppsOpen by rememberSaveable { mutableStateOf(false) }
    var speedTestOpen by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val prefs = remember(context) {
        context.getSharedPreferences("redshift_ui_prefs", Context.MODE_PRIVATE)
    }
    var isOnboarded by rememberSaveable {
        mutableStateOf(prefs.getBoolean("onboarded", RedShiftState.isOnboarded))
    }

    // Android 13+ needs a runtime grant before the expiry reminder can post.
    // Ask once; the worker silently skips if the user declines.
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            !prefs.getBoolean("notif_prompted", false) &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            prefs.edit().putBoolean("notif_prompted", true).apply()
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides LocalizationState.getLayoutDirection()
    ) {
        if (!isOnboarded) {
            OnboardingScreen(onFinished = {
                prefs.edit().putBoolean("onboarded", true).apply()
                RedShiftState.isOnboarded = true
                isOnboarded = true
            })
        } else {
            // System back returns to Home from any other tab; sheets close themselves.
            BackHandler(enabled = speedTestOpen || splitAppsOpen || currentTab != MainTab.Home) {
                if (speedTestOpen) {
                    speedTestOpen = false
                } else if (splitAppsOpen) {
                    splitAppsOpen = false
                } else {
                    currentTab = MainTab.Home
                }
            }

            Scaffold(
                bottomBar = {
                    if (!splitAppsOpen && !speedTestOpen) {
                        NavBar(
                            selected = currentTab,
                            onSelect = { currentTab = it }
                        )
                    }
                },
                containerColor = VpnColors.Background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0)
            ) { paddingValues ->
                if (speedTestOpen) {
                    SpeedTestScreen(onBack = { speedTestOpen = false })
                } else if (splitAppsOpen) {
                    SplitTunnelAppsScreen(onBack = { splitAppsOpen = false })
                } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                ) {
                    AnimatedContent(
                        targetState = currentTab,
                        transitionSpec = {
                            fadeIn(tween(durationMillis = 250)) togetherWith
                                fadeOut(tween(durationMillis = 250))
                        },
                        label = "tab_switch"
                    ) { tab ->
                        when (tab) {
                            MainTab.Home -> HomeScreen(
                                onOpenServers = { currentTab = MainTab.Servers },
                                onOpenSpeedTest = { speedTestOpen = true }
                            )

                            MainTab.Servers -> ServersScreen()
                            MainTab.Settings -> SettingsScreen(
                                onOpenSplitApps = { splitAppsOpen = true }
                            )
                            MainTab.Profile -> ProfileScreen()
                        }
                    }
                }
                }
            }

            UpdateDialog()
        }
    }
}

@Composable
private fun UpdateDialog() {
    val update = RedShiftState.availableUpdate ?: return
    val installing = remember { mutableStateOf(false) }
    var downloadProgress by remember(update.tagName) { mutableStateOf<Int?>(null) }
    var downloadFailed by remember(update.tagName) { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    AlertDialog(
        onDismissRequest = { RedShiftState.clearUpdateDialog() },
        title = { Text(text = t("update_available")) },
        text = {
            Text(
                text = "${update.versionName}\n\n${update.changelog.take(500)}" +
                    if (downloadFailed) "\n\n${t("update_download_failed")}" else "",
                color = VpnColors.TextSecondary
            )
        },
        containerColor = VpnColors.Background,
        titleContentColor = VpnColors.TextPrimary,
        textContentColor = VpnColors.TextSecondary,
        confirmButton = {
            TextButton(
                enabled = !installing.value,
                onClick = {
                    installing.value = true
                    downloadFailed = false
                    downloadProgress = null
                    val appCtx = context.applicationContext
                    scope.launch {
                        val apk = ru.redpillcloud.redshift.service.UpdateChecker.downloadApk(appCtx, update.apkUrl, update.sha256) { copied, total ->
                            val expected = total.takeIf { it > 0 } ?: update.sizeBytes
                            if (expected > 0) scope.launch { downloadProgress = ((copied * 100 / expected).coerceIn(0, 100)).toInt() }
                        }
                        installing.value = false
                        if (apk != null) {
                            val started = ru.redpillcloud.redshift.service.UpdateChecker.installApk(appCtx, apk)
                            if (!started) {
                                ru.redpillcloud.redshift.service.UpdateChecker.openInstallPermissionSettings(appCtx)
                            }
                            RedShiftState.clearUpdateDialog()
                        } else {
                            downloadFailed = true
                        }
                    }
                }
            ) {
                Text(
                    text = if (installing.value) t("update_downloading") + (downloadProgress?.let { " $it%" } ?: "") else t("update_now"),
                    color = VpnColors.Accent
                )
            }
        },
        dismissButton = {
            TextButton(onClick = { RedShiftState.clearUpdateDialog() }) {
                Text(text = t("cancel"), color = VpnColors.TextSecondary)
            }
        }
    )
}

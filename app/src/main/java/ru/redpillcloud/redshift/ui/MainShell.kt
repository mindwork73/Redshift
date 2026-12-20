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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.unit.dp
import ru.redpillcloud.redshift.service.UpdateChecker
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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

private enum class UpdatePhase { CHECK, OFFER, DOWNLOAD, READY, PERMISSION, ERROR, INSTALL_ERROR }

@Composable
private fun UpdateDialog() {
    val update = RedShiftState.availableUpdate ?: return
    androidx.compose.runtime.key(update.tagName, update.sha256) { UpdatePrompt(update) }
}

@Composable
internal fun UpdatePrompt(
    update: UpdateChecker.UpdateInfo,
    launchInstaller: (Context, java.io.File) -> Boolean = UpdateChecker::installApk
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    var phase by remember { mutableStateOf(UpdatePhase.CHECK) }
    var received by remember { mutableStateOf(0L) }
    var expected by remember { mutableStateOf(update.sizeBytes) }
    var waitingFor by rememberSaveable { mutableStateOf("") }

    fun showInstaller(file: java.io.File) {
        phase = when {
            !UpdateChecker.canInstall(app) -> UpdatePhase.PERMISSION
            runCatching { launchInstaller(app, file) }.getOrDefault(false) -> UpdatePhase.READY
            else -> UpdatePhase.INSTALL_ERROR
        }
    }

    fun finishPermissionRequest() {
        // Consume on the UI thread before launching work. The activity result
        // and ON_RESUME can arrive in either order, or only one may arrive.
        val requested = waitingFor
        if (requested.isEmpty()) return
        waitingFor = ""
        if (requested == update.sha256) {
            phase = UpdatePhase.CHECK
            scope.launch {
                val file = UpdateChecker.cachedApk(app, update, returnedFromSettings = true)
                if (file != null) showInstaller(file) else phase = UpdatePhase.OFFER
            }
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        finishPermissionRequest()
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, update.sha256) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) finishPermissionRequest()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        val cached = UpdateChecker.cachedApk(app, update)
        if (phase == UpdatePhase.CHECK && waitingFor.isEmpty()) {
            phase = when {
                cached == null -> UpdatePhase.OFFER
                UpdateChecker.canInstall(app) -> UpdatePhase.READY
                else -> UpdatePhase.PERMISSION
            }
        }
    }

    fun requestPermission() {
        phase = UpdatePhase.CHECK
        scope.launch {
            if (!UpdateChecker.rememberPermissionRequest(app, update)) {
                phase = UpdatePhase.OFFER
                return@launch
            }
            waitingFor = update.sha256
            phase = UpdatePhase.PERMISSION
            runCatching { permission.launch(UpdateChecker.installPermissionIntent(context)) }
                .onFailure { finishPermissionRequest() }
        }
    }

    val busy = phase == UpdatePhase.DOWNLOAD || phase == UpdatePhase.CHECK
    val ready = phase == UpdatePhase.READY || phase == UpdatePhase.PERMISSION || phase == UpdatePhase.INSTALL_ERROR
    AlertDialog(
        onDismissRequest = { if (!busy) RedShiftState.clearUpdateDialog() },
        title = { Text(text = t("update_available") + " " + update.versionName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (busy || ready) {
                    val progress = when {
                        ready -> 1f
                        expected > 0 && phase == UpdatePhase.DOWNLOAD -> (received.toFloat() / expected).coerceIn(0f, 1f)
                        else -> null
                    }
                    val bar = Modifier.fillMaxWidth().height(6.dp)
                    if (progress == null) {
                        LinearProgressIndicator(modifier = bar, color = VpnColors.Accent)
                    } else {
                        LinearProgressIndicator(progress = { progress }, modifier = bar, color = VpnColors.Accent)
                    }
                    val status = when (phase) {
                        UpdatePhase.PERMISSION -> t("update_permission")
                        UpdatePhase.INSTALL_ERROR -> t("update_install_failed")
                        UpdatePhase.READY -> t("update_ready")
                        UpdatePhase.DOWNLOAD -> if (progress == 1f) t("update_verify")
                            else t("update_downloading") + (progress?.let { " ${(it * 100).toInt()}%" } ?: "")
                        else -> t("update_verify")
                    }
                    Text(status, color = VpnColors.TextPrimary)
                    if (phase == UpdatePhase.DOWNLOAD) {
                        fun size(n: Long) = android.text.format.Formatter.formatShortFileSize(context, n)
                        Text(size(received) + if (expected > 0) " / " + size(expected) else "")
                    }
                }
                if (phase == UpdatePhase.ERROR) Text(t("update_download_failed"))
                if (!busy && !ready && update.changelog.isNotBlank()) {
                    Text(update.changelog.take(500), modifier = Modifier.verticalScroll(rememberScrollState()))
                }
            }
        },
        containerColor = VpnColors.Background,
        titleContentColor = VpnColors.TextPrimary,
        textContentColor = VpnColors.TextSecondary,
        confirmButton = {
            if (!busy) TextButton(onClick = {
                if (ready && !UpdateChecker.canInstall(app)) {
                    requestPermission()
                } else {
                    val reuseOnly = ready
                    received = 0
                    expected = update.sizeBytes
                    phase = if (reuseOnly) UpdatePhase.CHECK else UpdatePhase.DOWNLOAD
                    scope.launch {
                        val apk = if (reuseOnly) UpdateChecker.cachedApk(app, update)
                        else UpdateChecker.downloadApk(app, update.apkUrl, update.sha256) { copied, total ->
                            scope.launch {
                                received = copied
                                expected = total.takeIf { it > 0 } ?: update.sizeBytes
                            }
                        }
                        when {
                            apk == null -> phase = if (reuseOnly) UpdatePhase.OFFER else UpdatePhase.ERROR
                            !UpdateChecker.canInstall(app) -> requestPermission()
                            else -> showInstaller(apk)
                        }
                    }
                }
            }) {
                Text(t(when {
                    ready && !UpdateChecker.canInstall(app) -> "update_permission_button"
                    ready -> "update_install"
                    else -> "update_now"
                }), color = VpnColors.Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = { RedShiftState.clearUpdateDialog() }) {
                Text(text = t("cancel"), color = VpnColors.TextSecondary)
            }
        }
    )
}

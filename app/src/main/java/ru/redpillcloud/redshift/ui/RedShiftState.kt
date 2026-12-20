package ru.redpillcloud.redshift.ui

import ru.redpillcloud.redshift.model.Server
import ru.redpillcloud.redshift.model.Subscription
import ru.redpillcloud.redshift.model.ConnectionState
import ru.redpillcloud.redshift.model.ConnectivityStatus
import ru.redpillcloud.redshift.model.RoutingMode
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import ru.redpillcloud.redshift.BuildConfig
import ru.redpillcloud.redshift.service.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine

object RedShiftState {
    const val VPN_CONSENT_REQUEST = 7332
    var currentActivity: android.app.Activity? = null

    var connectionState by mutableStateOf(ConnectionState.DISCONNECTED)
    var selectedServerId by mutableStateOf("nl_reality")
    var routingMode by mutableStateOf(RoutingMode.RULE)

    var downloadSpeed by mutableStateOf(0.0)
    var uploadSpeed by mutableStateOf(0.0)
    var sessionDurationSeconds by mutableStateOf(0L)
    var totalDataUsedMb by mutableStateOf(0.0)

    var vpnNotification by mutableStateOf(true)
    var autoReconnect by mutableStateOf(true)

    var bypassChina by mutableStateOf(false)
    var bypassRussia by mutableStateOf(true)
    var blockAds by mutableStateOf(false)

    var splitTunnelEnabled by mutableStateOf(false)
    var splitTunnelByApps by mutableStateOf(false)
    var splitTunnelOnly by mutableStateOf(true)
    var splitDomains by mutableStateOf<List<String>>(emptyList())
    var splitApps by mutableStateOf<List<String>>(emptyList())

    var availableUpdate by mutableStateOf<ru.redpillcloud.redshift.service.UpdateChecker.UpdateInfo?>(null)
    var isCheckingUpdate by mutableStateOf(false)
    var updateCheckError by mutableStateOf<String?>(null)

    var isOnboarded by mutableStateOf(false)

    var telegramToken by mutableStateOf("")
    var isLoggedIn by mutableStateOf(false)
    var subscriptionPlan by mutableStateOf("")
    var subscriptionExpiry by mutableStateOf("")
    var subscriptionUrl by mutableStateOf("")
    var subscriptionUrls by mutableStateOf<List<String>>(emptyList())
    var connectivityStatus by mutableStateOf(ConnectivityStatus.NOT_CHECKED)
    @Volatile var lastConnectivityDetails: String = "none"
    private val connectivityHistoryLock = Any()
    fun connectivityHistorySnapshot(): List<String> = synchronized(connectivityHistoryLock) {
        appContext?.getSharedPreferences("redshift_diag_state", Context.MODE_PRIVATE)
            ?.getString("probe_history", "")?.lines()?.filter { it.isNotBlank() }.orEmpty().takeLast(12)
    }
    private fun recordConnectivity(details: String) = synchronized(connectivityHistoryLock) {
        val prefs = appContext?.getSharedPreferences("redshift_diag_state", Context.MODE_PRIVATE) ?: return@synchronized
        val previous = prefs.getString("probe_history", "").orEmpty().lines().filter { it.isNotBlank() }
        prefs.edit().putString("probe_history", (previous + "${System.currentTimeMillis()} $details").takeLast(12).joinToString("\n")).apply()
    }

    var isImporting by mutableStateOf(false)
    var importError by mutableStateOf<String?>(null)
    var importNotice by mutableStateOf<String?>(null)
    var isRefreshingSubscriptions by mutableStateOf(false)
    var subscriptionRefreshMessage by mutableStateOf<String?>(null)
    var loginError by mutableStateOf<String?>(null)
    var isLoadingUser by mutableStateOf(false)

    /**
     * Why the last connect attempt failed, as reported by the service (e.g. the olcRTC
     * room never came up). Without it a failed connect silently reverted to DISCONNECTED.
     */
    var vpnError by mutableStateOf<String?>(null)

    var userInfo by mutableStateOf<UserInfo?>(null)

    var apiBaseUrl by mutableStateOf("https://api.redpillcloud.ru")
    var apiAdminToken by mutableStateOf("")

    var autoRefresh by mutableStateOf(false)
    var autoRefreshInterval by mutableStateOf(6)
    var lastRefreshTime by mutableStateOf(0L)

    val servers = mutableStateListOf<Server>()
    val recentServers = mutableStateListOf<Server>()
    val subscriptions = mutableStateListOf<Subscription>()

    /**
     * Identity keys of servers the user deleted. Loaded from [ru.redpillcloud.redshift.service.SettingsStore]
     * and consulted wherever the list is rebuilt (cache loader and subscription importer) so a
     * deleted server stays gone even though its subscription keeps re-sending it.
     */
    var hiddenServers by mutableStateOf<Set<String>>(emptySet())

    private var scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var timerJob: Job? = null
    private var connectivityJob: Job? = null
    private var autoFailoverJob: Job? = null

    /** Server automatic selection currently routes through (null when not in automatic mode). */
    var autoActiveServerId by mutableStateOf<String?>(null)
        private set
    private val underlyingNetworkChanges = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val recoveryPolicy = ru.redpillcloud.redshift.service.TunnelRecoveryPolicy()
    @Volatile private var recoveringTunnel = false
    @Volatile private var coreRecoveryFailed = false
    var recoveryAttempts by mutableStateOf(0)
        private set
    private var telemetryJob: Job? = null
    private var trafficMonitor: ru.redpillcloud.redshift.service.TrafficMonitor? = null
    private var lastConfig = ""

    /**
     * Monotonic generation counter for VPN connect/disconnect sessions. Every
     * toggle bumps it; the in-flight connect coroutine checks it at each
     * suspension point and aborts if it no longer matches. This prevents the
     * race where disconnect's stop() runs while the connect coroutine is still
     * polling for a TUN fd and then calls startWithTunFd() on a dead session
     * (native start/stop on different threads -> SEGV, app dies without trace).
     */
    @Volatile private var vpnGeneration = 0L
    private var connectJob: Job? = null

    /** Native teardown of the previous session; a server switch waits for it. */
    private var teardownJob: Job? = null

    /** True while [restartConnection] is between "stop the old" and "start the new". */
    private var isSwitchingServer = false
    private var switchToken = 0L
    var sortByPing by mutableStateOf(false)
    var autoSelectBestServer by mutableStateOf(false)

    /**
     * Balancer region ("nl", "eu1") → selection score, lower wins. Filled from
     * GET /api/v1/load by the pings and left empty when the API is unreachable, in
     * which case the auto-select ranks purely by ping.
     */
    var serverLoad by mutableStateOf<Map<String, Int>>(emptyMap())

    private var settingsStore: SettingsStore? = null
    private var appContext: Context? = null
    private var singBoxManager: SingBoxManager? = null

    private val apiClient: RedPillApiClient
        get() = RedPillApiClient(
            baseUrl = apiBaseUrl,
            adminToken = apiAdminToken,
            subToken = RedPillApiClient.subTokenFromUrl(subscriptionUrl)
        )

    fun init(context: Context) {
        // Activity recreation must not erase the servers or replace the manager of a
        // running tunnel. The existing collectors already keep the state up to date.
        if (appContext != null) return
        appContext = context.applicationContext
        settingsStore = SettingsStore(context.applicationContext)
        singBoxManager = SingBoxManager(context.applicationContext)

        resetDefaultData()
        loadFromSettings()
        loadCachedServers()
        // Older versions hid individual subscription rows. Restore those rows by
        // clearing the old exclusions and refreshing each saved subscription once.
        scope.launch {
            val store = settingsStore ?: return@launch
            if (store.hiddenServers.first().isNotEmpty()) {
                store.setHiddenServers(emptySet())
                hiddenServers = emptySet()
                val urls = store.subscriptionUrls.first()
                withContext(Dispatchers.IO) {
                    for (url in urls) ru.redpillcloud.redshift.service.SubscriptionRefresher.refreshOne(store, url)
                }
            }
        }
        ru.redpillcloud.redshift.service.ExpiryReminderScheduler.schedule(context.applicationContext)
        // Shade controls: one observer keeps the QS tile and the "Disconnected · Connect"
        // notification in sync with every state change, whatever triggered it.
        scope.launch {
            snapshotFlow { connectionState }.collect { state ->
                val ctx = appContext ?: return@collect
                ru.redpillcloud.redshift.service.ShadeControls.onConnectionStateChanged(
                    ctx,
                    state,
                    serverLabel = getSelectedServer()?.name.orEmpty(),
                    notificationsEnabled = vpnNotification,
                    canConnectInBackground = canConnectInBackground(ctx)
                )
            }
        }
        scope.launch {
            kotlinx.coroutines.delay(2500)
            pingAllServers(background = true)
        }
        scope.launch {
            kotlinx.coroutines.delay(1500)
            val store = settingsStore ?: return@launch
            val savedUrl = runCatching { store.subscriptionUrl.first() }.getOrDefault("")
            if (savedUrl.startsWith("http") && (!isLoggedIn || subscriptionPlan.isBlank())) {
                debugLog("auto-resync subscription on launch")
                importSubscription(savedUrl, restoreDeleted = false)
            }
        }
        scope.launch {
            kotlinx.coroutines.delay(3500)
            checkForUpdates()
        }
    }

    /**
     * State of "Send report to support": null = idle, "sending", "sent:<id>", "too_many",
     * "failed". Sharing is a separate explicit choice.
     */
    var reportStatus by mutableStateOf<String?>(null)
        private set

    fun sendDiagnosticReport(report: ru.redpillcloud.redshift.service.DiagnosticExporter.Preview) {
        if (reportStatus == "sending") return
        reportStatus = "sending"
        scope.launch {
            val exporter = ru.redpillcloud.redshift.service.DiagnosticExporter
            // First through the running tunnel (it is the path that works on this network),
            // then directly to NL, the Russian bridge and EU1.
            val routes = buildList<ru.redpillcloud.redshift.service.DiagnosticExporter.Route> {
                if (connectionState == ConnectionState.CONNECTED &&
                    ru.redpillcloud.redshift.service.RedShiftVpnService.tunReady
                ) add(ru.redpillcloud.redshift.service.DiagnosticExporter.Route(apiBaseUrl, ru.redpillcloud.redshift.service.SingBoxManager.MIXED_PORT))
                (listOf(apiBaseUrl) + exporter.FALLBACK_URLS).distinct().forEach { add(ru.redpillcloud.redshift.service.DiagnosticExporter.Route(it)) }
            }
            val result = exporter.upload(report, routes)
            reportStatus = when (result) {
                is ru.redpillcloud.redshift.service.DiagnosticExporter.UploadResult.Sent -> "sent:${result.id}"
                ru.redpillcloud.redshift.service.DiagnosticExporter.UploadResult.TooMany -> "too_many"
                ru.redpillcloud.redshift.service.DiagnosticExporter.UploadResult.Failed -> {
                    "failed"
                }
            }
        }
    }

    /**
     * Checks GitHub Releases for a newer app version and exposes the result via
     * [availableUpdate]. The UI surfaces a dialog whenever it is non-null.
     */
    fun checkForUpdates() {
        val ctx = appContext ?: return
        if (isCheckingUpdate || availableUpdate != null) return
        isCheckingUpdate = true
        updateCheckError = null
        scope.launch {
            val info = withContext(Dispatchers.IO) {
                ru.redpillcloud.redshift.service.UpdateChecker.takePendingUpdate(ctx)
                    ?: ru.redpillcloud.redshift.service.UpdateChecker.checkLatest()
            }
            isCheckingUpdate = false
            if (info != null &&
                ru.redpillcloud.redshift.service.UpdateChecker.isNewerVersion(info.versionName, BuildConfig.VERSION_NAME)
            ) {
                availableUpdate = info
            } else {
                updateCheckError = if (info == null) "update_check_failed" else "up_to_date"
                delay(4000)
                if (updateCheckError == "up_to_date" || updateCheckError == "update_check_failed") updateCheckError = null
            }
        }
    }

    fun clearUpdateDialog() {
        availableUpdate = null
    }

    private fun debugLog(msg: String) {
        DiagLog.d("RedShift", msg)
    }

    fun readDebugLog(): String {
        return try {
            val f = java.io.File(appContext?.filesDir, "redshift_debug.log")
            if (f.exists()) f.readText().takeLast(4000) else "empty"
        } catch (e: Exception) { "err: ${e.message}" }
    }

private fun loadCachedServers() {
        val store = settingsStore ?: return
        scope.launch {
            if (connectionState == ConnectionState.DISCONNECTED && !isImporting) {
                val json = store.cachedServersJson.first()
                val hidden = store.hiddenServers.first()
                if (connectionState == ConnectionState.DISCONNECTED && !isImporting) reconcileCachedServers(json, hidden)
            }
        }
    }

    private suspend fun reconcileCachedServers(json: String, hidden: Set<String>) {
        if (json.isBlank()) return
        try {
            val arr = dedupeServerArray(org.json.JSONArray(json))
            val savedSelection = settingsStore?.selectedServerId?.first().orEmpty()
            if (connectionState != ConnectionState.DISCONNECTED || isImporting) return
            val previousSelected = getSelectedServer()
            val updated = mutableListOf<Server>()
            for (i in 0 until arr.length()) {
                val candidate = serverFromCacheObject(arr.getJSONObject(i))
                if (hideKeysFor(candidate).any { it in hidden }) continue
                if (updated.any { it.id == candidate.id || (it.subscriptionUrl == candidate.subscriptionUrl && (it.sameEndpointAs(candidate) || it.sameNamedAs(candidate))) }) continue
                updated.add(candidate)
            }
            servers.clear()
            servers.addAll(updated)
            val pinned = when {
                selectedServerId.isAutoChoice() -> selectedServerId
                previousSelected == null && savedSelection.isAutoChoice() -> savedSelection
                else -> null
            }
            if (pinned != null) {
                selectedServerId = pinned
            } else if (previousSelected != null && updated.none { it.id == selectedServerId }) {
                val replacement = updated.firstOrNull { it.subscriptionUrl == previousSelected.subscriptionUrl && (it.sameEndpointAs(previousSelected) || it.sameNamedAs(previousSelected)) }
                selectedServerId = (replacement ?: updated.firstOrNull())?.id.orEmpty()
                settingsStore?.setSelectedServerId(selectedServerId)
            } else if (previousSelected == null && updated.isNotEmpty() && updated.none { it.id == selectedServerId }) {
                selectedServerId = (updated.firstOrNull { it.id == savedSelection } ?: updated.first()).id
                settingsStore?.setSelectedServerId(selectedServerId)
            }
        } catch (e: org.json.JSONException) {
            debugLog("cache load failed: ${e.javaClass.simpleName}")
        }
    }

    /**
     * Shows a refreshed cache while a session is live. The active server keeps its own row
     * (id, endpoint, credentials), so the tunnel and the selection stay untouched; it picks
     * up the new data on the regular reconcile after disconnecting.
     */
    internal fun applyCacheWhileConnected(json: String, hidden: Set<String>): Boolean {
        if (json.isBlank() || connectionState != ConnectionState.CONNECTED || isImporting) return false
        return try {
            val arr = dedupeServerArray(org.json.JSONArray(json))
            val active = getSelectedServer()
            val old = servers.toList()
            val updated = mutableListOf<Server>()
            for (i in 0 until arr.length()) {
                val candidate = serverFromCacheObject(arr.getJSONObject(i))
                if (hideKeysFor(candidate).any { it in hidden }) continue
                if (updated.any { it.id == candidate.id || (it.subscriptionUrl == candidate.subscriptionUrl && (it.sameEndpointAs(candidate) || it.sameNamedAs(candidate))) }) continue
                val known = old.firstOrNull { it.id == candidate.id }
                updated.add(if (known != null) candidate.copy(latency = known.latency) else candidate)
            }
            if (updated.isEmpty()) return false
            if (active != null && active.id != AUTO_SERVER_ID) {
                val same = updated.filter { it.subscriptionUrl == active.subscriptionUrl }
                val match = updated.firstOrNull { it.id == active.id }
                    ?: same.firstOrNull { it.sameEndpointAs(active) }
                    ?: same.firstOrNull { it.sameNamedAs(active) }
                if (match != null) updated[updated.indexOf(match)] = active else updated.add(active)
            }
            servers.clear()
            servers.addAll(updated)
            true
        } catch (e: org.json.JSONException) {
            debugLog("live cache apply failed: ${e.javaClass.simpleName}")
            false
        }
    }

    /** True when the server matches any identity key stored in [hiddenServers]. */
    private fun isHiddenParts(
        id: String, name: String, protocol: String, address: String, port: Int, sni: String, network: String
    ): Boolean {
        if (hiddenServers.isEmpty()) return false
        return hideKeysForParts(id, name, protocol, address, port, sni, network).any { it in hiddenServers }
    }

    private fun isHiddenServer(candidate: Server): Boolean =
        isHiddenParts(candidate.id, candidate.name, candidate.protocol, candidate.address, candidate.port, candidate.subSni, candidate.subNetwork)

    private fun loadFromSettings() {
        val store = settingsStore ?: return
        scope.launch {
            combine(store.cachedServersJson, snapshotFlow { connectionState to isImporting }) { json, state -> json to state }
                .collect { (json, state) ->
                    if (state.first == ConnectionState.DISCONNECTED && !state.second) {
                        val hidden = store.hiddenServers.first()
                        if (connectionState == ConnectionState.DISCONNECTED && !isImporting) reconcileCachedServers(json, hidden)
                    }
                }
        }
        scope.launch {
            store.selectedServerId.collect { id ->
                if (id.isNotEmpty()) selectedServerId = id
            }
        }
        scope.launch {
            store.subscriptionUrl.collect { url ->
                subscriptionUrl = url
            }
        }
        scope.launch {
            store.subscriptionUrls.collect { urls -> subscriptionUrls = urls.sorted() }
        }
        scope.launch {
            store.autoReconnect.collect { autoReconnect = it }
        }
        scope.launch {
            store.notifications.collect { vpnNotification = it }
        }
        scope.launch {
            store.autoRefresh.collect { autoRefresh = it }
        }
        scope.launch {
            store.refreshIntervalHours.collect { autoRefreshInterval = it }
        }
        scope.launch {
            store.lastRefreshTime.collect { lastRefreshTime = it }
        }
        scope.launch {
            store.tariffName.collect { if (it.isNotBlank()) subscriptionPlan = it }
        }
        scope.launch {
            store.subscriptionExpiry.collect { if (it.isNotBlank()) subscriptionExpiry = it }
        }
        scope.launch {
            val savedLang = runCatching { store.language.first() }.getOrDefault("")
            val resolved = when {
                savedLang == "RU" -> ru.redpillcloud.redshift.ui.AppLanguage.RU
                savedLang == "EN" -> ru.redpillcloud.redshift.ui.AppLanguage.EN
                else -> if (java.util.Locale.getDefault().language == "ru") ru.redpillcloud.redshift.ui.AppLanguage.RU
                        else ru.redpillcloud.redshift.ui.AppLanguage.EN
            }
            LocalizationState.currentLanguage = resolved
            if (savedLang.isBlank()) {
                runCatching { store.setLanguage(resolved.code) }
            }
        }
        val startupAccount = accountGeneration
        scope.launch {
            // Later emissions from a previously committed save must not undo logout.
            val uid = store.userId.first()
            if (startupAccount != accountGeneration || startupAccount != 0L) return@launch
            val id = uid.toLongOrNull()
            if (id != null && id > 0) {
                telegramToken = uid
                isLoggedIn = true
                if (userInfo == null) refreshUserData(id)
            } else if (uid.isNotBlank()) {
                store.setUserId("")
            }
        }
        scope.launch {
            store.splitTunnelEnabled.collect { splitTunnelEnabled = it }
        }
        scope.launch {
            store.splitTunnelByApps.collect { splitTunnelByApps = it }
        }
        scope.launch {
            store.splitTunnelOnly.collect { splitTunnelOnly = it }
        }
        scope.launch {
            store.splitDomains.collect { raw ->
                splitDomains = raw.split('\n').map { it.trim() }.filter { it.isNotBlank() }
            }
        }
        scope.launch {
            store.splitApps.collect { raw ->
                splitApps = raw.split('\n').map { it.trim() }.filter { it.isNotBlank() }
            }
        }
        scope.launch {
            store.routingMode.collect { raw ->
                routingMode = when (raw.lowercase()) {
                    "global" -> RoutingMode.GLOBAL
                    else -> RoutingMode.RULE // "direct" was removed in 0.3.34
                }
            }
        }
        scope.launch {
            store.blockAds.collect { blockAds = it }
        }
        scope.launch {
            store.autoSelectBest.collect { autoSelectBestServer = it }
        }
        scope.launch {
            store.sortByPing.collect { sortByPing = it }
        }
        scope.launch {
            store.hiddenServers.collect { hiddenServers = it }
        }
    }

    fun resetDefaultData() {
        servers.clear()
        recentServers.clear()
        subscriptions.clear()
        importError = null
    }

    fun clearSavedServersAndSubscriptions() {
        val store = settingsStore ?: return
        if (isImporting || isRefreshingSubscriptions) return
        importGeneration++
        if (connectionState != ConnectionState.DISCONNECTED) disconnectVpnInternal()
        scope.launch {
            store.clearSavedServersAndSubscriptions()
            appContext?.let { AutoRefreshScheduler.cancel(it); ExpiryReminderScheduler.cancel(it) }
            resetDefaultData()
            subscriptionUrl = ""
            selectedServerId = ""
            subscriptionPlan = ""
            subscriptionExpiry = ""
        }
    }

    var isPingingServers by mutableStateOf(false)
        private set

    fun pingAllServers(background: Boolean = false) {
        if (isPingingServers) return
        val choice = selectedServerId
        val snapshot = if (background && choice.isAutoChoice()) {
            scopedAutoOrder(choice, servers.toList())
        } else servers.toList()
        if (snapshot.isEmpty()) return
        isPingingServers = true
        scope.launch(Dispatchers.IO) {
          try {
            // Load estimates are also used by Ghostlane's existing failover ordering.
            val loadDeferred = async { apiClient.getLoad() }
            for (server in snapshot) {
                if (background && selectedServerId != choice) break
                // This runs off the main thread while an import may rebuild the list. Iterating the
                // live SnapshotStateList would throw ConcurrentModificationException and kill the
                // app, so look at an immutable copy.
                if (servers.toList().none { it.id == server.id && it.subscriptionUrl == server.subscriptionUrl && it.sameEndpointAs(server) }) continue
                // UDP-only protocols (Hysteria, AmneziaWG) have no TCP listener, so a
                // SOCKS CONNECT through the tunnel would fail. While connected the app's
                // sockets bypass the TUN (own package is disallowed), so ICMP still
                // reaches the host directly and reports a real RTT.
                val udpProto = ru.redpillcloud.redshift.service.ServerPinger.isUdpBased(server.protocol)
                val viaTunnel = connectionState == ConnectionState.CONNECTED &&
                    ru.redpillcloud.redshift.service.RedShiftVpnService.tunReady && !udpProto
                val ms = if (viaTunnel) {
                    ru.redpillcloud.redshift.service.ServerPinger.pingViaProxy(
                        server.address, server.port, server.protocol,
                        ru.redpillcloud.redshift.service.SingBoxManager.MIXED_PORT
                    )
                } else {
                    ru.redpillcloud.redshift.service.ServerPinger.ping(server.address, server.port, server.protocol)
                }
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    val i = servers.indexOfFirst { it.id == server.id && it.subscriptionUrl == server.subscriptionUrl && it.sameEndpointAs(server) }
                    if (i >= 0) servers[i] = servers[i].copy(latency = ms)
                }
            }
            val score = scoreRegions(loadDeferred.await())
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                serverLoad = score
            }
            debugLog("load scores=$score")
          } finally {
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable + Dispatchers.Main) { isPingingServers = false }
          }
        }
    }

    fun isOlcrtcServer(s: Server?): Boolean = isOlcrtcProtocol(s)

    /** olcRTC connect failover order — see [olcrtcFailoverOrder]. */
    fun olcrtcFailoverCandidates(selected: Server): List<Server> =
        olcrtcFailoverOrder(selected, servers, serverLoad)

    fun setSortByPingEnabled(enabled: Boolean) {
        sortByPing = enabled
        scope.launch { settingsStore?.setSortByPing(enabled) }
    }

    fun setAutoSelectBest(enabled: Boolean) {
        autoSelectBestServer = enabled
        scope.launch { settingsStore?.setAutoSelectBest(enabled) }
    }

    fun addSplitDomain(domain: String) {
        val d = domain.trim().lowercase().removePrefix("*.").removePrefix("http://").removePrefix("https://")
        if (d.isBlank() || splitDomains.contains(d)) return
        splitDomains = splitDomains + d
        scope.launch { settingsStore?.setSplitDomains(splitDomains.joinToString("\n")) }
    }

    fun removeSplitDomain(domain: String) {
        splitDomains = splitDomains - domain
        scope.launch { settingsStore?.setSplitDomains(splitDomains.joinToString("\n")) }
    }

    fun toggleSplitApp(packageName: String) {
        splitApps = if (splitApps.contains(packageName)) {
            splitApps - packageName
        } else {
            splitApps + packageName
        }
        scope.launch { settingsStore?.setSplitApps(splitApps.joinToString("\n")) }
    }

    fun setSplitEnabled(enabled: Boolean) {
        splitTunnelEnabled = enabled
        scope.launch { settingsStore?.setSplitTunnelEnabled(enabled) }
    }

    fun setSplitByApps(byApps: Boolean) {
        splitTunnelByApps = byApps
        scope.launch { settingsStore?.setSplitTunnelByApps(byApps) }
    }

    fun setSplitOnly(only: Boolean) {
        splitTunnelOnly = only
        scope.launch { settingsStore?.setSplitTunnelOnly(only) }
    }

    fun applyRoutingMode(mode: RoutingMode) {
        routingMode = mode
        scope.launch { settingsStore?.setRoutingMode(mode.name.lowercase()) }
    }

    fun applyBlockAds(enabled: Boolean) {
        blockAds = enabled
        scope.launch { settingsStore?.setBlockAds(enabled) }
    }

    fun addServersFromSubResult(subServers: List<SubServer>, subUrl: String = "") {
        servers.removeAll { it.subscriptionUrl == subUrl }
        val nameCount = HashMap<String, Int>()
        for (sub in subServers) {
            var name = sub.name
            val count = nameCount.getOrDefault(name, 0)
            nameCount[name] = count + 1
            if (count > 0) {
                val region = deriveRegionFromAddress(sub.address)
                name = "$name ($region)"
            }
            val flag = if (sub.flag == "🌐" || sub.flag == "🌍" || sub.flag.isEmpty()) {
                val regionFlag = flagFromRegion(deriveRegionFromAddress(sub.address))
                regionFlag.ifEmpty { sub.flag }
            } else sub.flag
            val id = if (count > 0) "${sub.id}_$count" else sub.id
            val candidate = Server(
                id = id,
                flag = flag,
                name = name,
                protocol = sub.protocol,
                address = sub.address,
                port = sub.port,
                subUuid = sub.uuid,
                subPassword = sub.password,
                subFlow = sub.flow,
                subEncryption = sub.encryption,
                subNetwork = sub.network,
                subTls = sub.tls,
                subSni = sub.sni,
                subPublicKey = sub.publicKey,
                subShortId = sub.shortId,
                subFingerprint = sub.fingerprint,
                subscriptionUrl = subUrl,
                subPrivateKey = sub.privateKey,
                subPresharedKey = sub.presharedKey,
                subServerPublicKey = sub.serverPublicKey,
                subLocalAddress = sub.localAddress,
                subMtu = sub.mtu,
                subAwgParams = sub.awgParams,
                subDns = sub.dns,
                subPath = sub.path,
                subHost = sub.host,
                subExtra = sub.extra,
                subAlpn = sub.alpn,
                subObfs = sub.obfs,
                subObfsPassword = sub.obfsPassword
            )
            // Skip servers the user deleted earlier, so a subscription refresh does not
            // resurrect them (they are keyed by id / endpoint / logical name).
            if (isHiddenServer(candidate)) {
                debugLog("hidden-skip name='${candidate.name}' addr=${candidate.address}:${candidate.port} keys=${hideKeysFor(candidate)}")
                continue
            }
            // Dedupe by id, endpoint and logical name: the whitelist subscription
            // refreshes with new ids/IPs, which used to double entire servers.
            if (servers.none { it.id == id || (it.subscriptionUrl == candidate.subscriptionUrl && (it.sameEndpointAs(candidate) || it.sameNamedAs(candidate))) }) {
                servers.add(candidate)
            } else {
                debugLog("dupe-skip name='${candidate.name}' addr=${candidate.address}:${candidate.port}")
            }
        }
        debugLog("addFromSub parsed=${subServers.size} kept=${servers.size}")
    }

    private fun expiresAtToMillis(expiresAt: String?): Long {
        if (expiresAt.isNullOrBlank() || expiresAt == "N/A") return 0L
        val s = expiresAt.trim().take(10)
        return try {
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(s)?.time ?: 0L
        } catch (_: Exception) {
            0L
        }
    }

    fun serverFlag(server: Server?): String = serverFlagFor(server)

    fun getSelectedServer(): Server? {
        if (selectedServerId.isAutoChoice() && scopedAutoOrder(selectedServerId, servers.toList()).isNotEmpty()) {
            // While connected, show where automatic selection actually routes (name, flag and
            // map position of that server), keeping the AUTO id so selection logic is unchanged.
            val active = autoActiveServerId?.let { id -> servers.find { it.id == id && autoIncludes(selectedServerId, it) } }
            if (active != null && connectionState == ConnectionState.CONNECTED) {
                return active.copy(id = AUTO_SERVER_ID, name = "${t("smart_auto_name")} · ${active.name}")
            }
            return Server(id = AUTO_SERVER_ID, flag = "", name = t("smart_auto_name"), protocol = "AUTO", address = "", port = 0)
        }
        if (selectedServerId.isAutoChoice()) return null
        return servers.find { it.id == selectedServerId }
    }

    fun removeServer(serverId: String) {
        val wasActive = selectedServerId == serverId ||
            (selectedServerId.isAutoChoice() && scopedAutoOrder(selectedServerId, servers.toList()).any { it.id == serverId })
        val victim = servers.find { it.id == serverId }
        if (victim != null && isSubscriptionServer(victim)) return
        debugLog("remove id=$serverId name='${victim?.name ?: "-"}' wasActive=$wasActive state=$connectionState")
        victim?.let { server ->
            scope.launch { settingsStore?.removeCachedServer(server.id, server.subExtra) }
        }
        servers.removeAll { it.id == serverId }
        recentServers.removeAll { it.id == serverId }
        if (wasActive) {
            // The tunnel is (or is still starting) on the server the user just deleted, so
            // tear it down — otherwise the session keeps running on a server that is gone.
            if (connectionState == ConnectionState.CONNECTED ||
                connectionState == ConnectionState.CONNECTING
            ) {
                debugLog("remove: active server deleted, disconnecting")
                disconnectVpnInternal()
            }
            selectedServerId = if (selectedServerId.isAutoChoice()) selectedServerId else servers.firstOrNull()?.id.orEmpty()
            debugLog("remove: selection updated")
            scope.launch { settingsStore?.setSelectedServerId(selectedServerId) }
        }
    }

    fun isSubscriptionServer(server: Server): Boolean =
        server.subscriptionUrl.startsWith("http://", ignoreCase = true) ||
            server.subscriptionUrl.startsWith("https://", ignoreCase = true)

    fun markServerUsed(serverId: String) {
        val server = servers.find { it.id == serverId } ?: return
        recentServers.removeAll { it.id == serverId }
        recentServers.add(0, server)
        if (recentServers.size > 5) {
            recentServers.removeAt(recentServers.lastIndex)
        }
    }

    /** Selects a server and persists the choice so the Home card survives restarts. */
    fun selectServer(serverId: String) {
        debugLog("select auto=${serverId.isAutoChoice()} state=$connectionState")
        selectedServerId = serverId
        scope.launch { settingsStore?.setSelectedServerId(serverId) }
    }

    fun toggleVpn() {
        debugLog("toggle state=$connectionState")
        val ctx = appContext
        if (ctx == null) {
            debugLog("toggle aborted: appContext is null")
            return
        }
        when (connectionState) {
            ConnectionState.DISCONNECTED -> startVpnInternal()
            ConnectionState.CONNECTED, ConnectionState.CONNECTING -> disconnectVpnInternal()
        }
    }

    /**
     * Switches the selected server (or retries the current one) from any state.
     *
     * A plain [toggleVpn] cannot express this: while CONNECTING it would just disconnect,
     * and while CONNECTED it would do nothing at all. Tapping a server row has to mean
     * "give me a tunnel on this server", so the old attempt is torn down first and the new
     * one starts only after that teardown finished — otherwise the service still holds the
     * olcRTC room / SOCKS port and the fresh attempt fails on top of the dying one.
     */
    fun restartConnection() {
        debugLog("restart state=$connectionState")
        when (connectionState) {
            ConnectionState.DISCONNECTED -> startVpnInternal()
            ConnectionState.CONNECTED, ConnectionState.CONNECTING -> {
                isSwitchingServer = true
                val token = ++switchToken
                debugLog("restart: stop then start, token=$token")
                stopVpnInternal(restartAfterStop = true, restartToken = token)
            }
        }
    }

    /** Tears the current session down (generation bump + native stop off the UI thread). */
    fun disconnectFromSystem() {
        disconnectVpnInternal()
    }

    /** True once [init] ran in this process (app state, servers and sing-box manager exist). */
    val isInitialized: Boolean
        get() = appContext != null

    /**
     * Whether a connect can start without any UI: state initialised, VPN consent already
     * granted, a server selected and nothing running. Used by the QS tile and shade buttons.
     */
    fun canConnectInBackground(context: Context): Boolean {
        if (appContext == null) return false
        if (connectionState != ConnectionState.DISCONNECTED) return false
        if (getSelectedServer() == null) return false
        return runCatching { VpnService.prepare(context) == null }.getOrDefault(false)
    }

    /** Connects to the currently selected server (no-op unless disconnected). */
    fun connectFromSystem() {
        debugLog("connect from system state=$connectionState")
        if (connectionState == ConnectionState.DISCONNECTED) startVpnInternal()
    }

    // At cold start the DataStore collectors can return after the server list.
    // Do not establish a default full tunnel while the per-app policy is still loading.
    internal suspend fun routingSettingsReady(): Boolean {
        val store = settingsStore ?: return false
        val selected = store.selectedServerId.first()
        fun entries(raw: String) = raw.lines().map { it.trim() }.filter { it.isNotBlank() }
        return (selected.isEmpty() || selectedServerId == selected) &&
            autoReconnect == store.autoReconnect.first() &&
            splitTunnelEnabled == store.splitTunnelEnabled.first() &&
            splitTunnelByApps == store.splitTunnelByApps.first() &&
            splitTunnelOnly == store.splitTunnelOnly.first() &&
            splitApps == entries(store.splitApps.first()) &&
            splitDomains == entries(store.splitDomains.first()) &&
            blockAds == store.blockAds.first() &&
            (routingMode == RoutingMode.GLOBAL) == store.routingMode.first().equals("global", true)
    }

    fun onSystemVpnRevoked() {
        connectivityJob?.cancel()
        autoFailoverJob?.cancel(); autoActiveServerId = null
        connectivityStatus = ConnectivityStatus.NOT_CHECKED
        isSwitchingServer = false
        switchToken++
        vpnGeneration++
        connectJob?.cancel()
        connectJob = null
        connectionState = ConnectionState.DISCONNECTED
        lastConfig = ""
        stopTelemetrySimulation()
        teardownJob = scope.launch(Dispatchers.IO) { singBoxManager?.stop() }
    }

    fun updateAutoReconnect(enabled: Boolean) {
        autoReconnect = enabled
        appContext?.let { StickyResume.set(it, enabled && connectionState == ConnectionState.CONNECTED) }
        scope.launch { settingsStore?.setAutoReconnect(enabled) }
    }

    fun onUnderlyingNetworkChanged() {
        underlyingNetworkChanges.tryEmit(Unit)
    }

    private fun disconnectVpnInternal() {
        connectivityJob?.cancel()
        autoFailoverJob?.cancel(); autoActiveServerId = null
        connectivityStatus = ConnectivityStatus.NOT_CHECKED
        debugLog("disconnect state=$connectionState")
        isSwitchingServer = false
        switchToken++
        stopVpnInternal(restartAfterStop = false, restartToken = 0L)
    }

    private fun stopVpnInternal(restartAfterStop: Boolean, restartToken: Long) {
        appContext?.let { StickyResume.set(it, false) }
        connectivityJob?.cancel()
        autoFailoverJob?.cancel(); autoActiveServerId = null
        connectivityJob = null
        connectivityStatus = ConnectivityStatus.NOT_CHECKED
        debugLog("stop gen=${vpnGeneration + 1} restart=$restartAfterStop token=$restartToken")
        // Bump generation first: any in-flight connect coroutine sees the
        // new value at its next suspension point and aborts, so native
        // start()/stop() can never run concurrently.
        vpnGeneration++
        connectJob?.cancel()
        connectJob = null
        connectionState = ConnectionState.DISCONNECTED
        lastConfig = ""
        val ctx = appContext
        if (ctx != null) {
            val intent = Intent(ctx, RedShiftVpnService::class.java).apply {
                action = RedShiftVpnService.ACTION_DISCONNECT
            }
            try {
                ctx.startService(intent)
            } catch (e: Exception) {
                debugLog("disconnect service start failed: ${e.message}")
            }
        }
        // stop() joins the native run loop and can block for a while on some devices;
        // never run it on the main thread (would ANR the UI). The previous teardown is
        // cancelled first so two native stop() calls can never overlap.
        teardownJob?.cancel()
        teardownJob = scope.launch(Dispatchers.IO) {
            singBoxManager?.stop()
            if (restartAfterStop) {
                // The service handles ACTION_DISCONNECT on its own thread; a short grace
                // period lets it release the olcRTC runtime (and 127.0.0.1:8788) before
                // we ask for a brand new tunnel.
                delay(600)
                withContext(Dispatchers.Main) {
                    if (isSwitchingServer && switchToken == restartToken &&
                        connectionState == ConnectionState.DISCONNECTED
                    ) {
                        debugLog("restart: grace over, starting (token=$restartToken)")
                        isSwitchingServer = false
                        startVpnInternal()
                    } else {
                        debugLog("restart cancelled: switching=$isSwitchingServer token=$switchToken/$restartToken state=$connectionState")
                    }
                }
            }
        }
        RedShiftVpnService.resetTunState()
        stopTelemetrySimulation()
    }

    /**
     * Starts a tunnel on the currently selected server. VpnService consent is requested
     * first (without VpnService.prepare() Builder.establish() returns null on most OEMs),
     * then the service brings the TUN up and sing-box is attached to its fd.
     */
    private fun startVpnInternal() {
        val ctx = appContext
        if (ctx == null) {
            Log.e("RedShiftVPN", "appContext is null")
            return
        }
            // First time the user triggers a connection the system must be asked
            // to consent to this app using VpnService; without VpnService.prepare()
            // Builder.establish() instantly returns null on most OEM builds.
            val consent = VpnService.prepare(ctx)
            if (consent != null) {
                try {
                    val act = currentActivity
                    if (act != null) {
                        act.startActivityForResult(consent, VPN_CONSENT_REQUEST)
                    } else {
                        consent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        ctx.startActivity(consent)
                    }
                    Log.e("RedShiftVPN", "VPN consent requested")
                } catch (e: Exception) {
                    Log.e("RedShiftVPN", "VPN consent activity failed: ${e.message}")
                }
                return
            }
            connectionState = ConnectionState.CONNECTING
            vpnError = null
            Log.e("RedShiftVPN", "Starting VPN connect sequence")

            // Mark this connect attempt with the current generation. Any later
            // toggle (disconnect) bumps vpnGeneration, and every suspension
            // point below re-checks it so a stale connect coroutine bails out
            // instead of racing the native stop().
            val gen = vpnGeneration
            connectJob?.cancel()
            connectJob = scope.launch {
                try {
                    teardownJob?.join()
                    debugLog("coroutine started, state=$connectionState")
                    if (gen != vpnGeneration) return@launch
                    val first = getSelectedServer()
                    debugLog("server=${first?.name}, proto=${first?.protocol}")

                    if (first == null) {
                        if (selectedServerId.isAutoChoice()) vpnError = "auto-source"
                        debugLog("server is null, abort")
                        connectionState = ConnectionState.DISCONNECTED
                        return@launch
                    }

                    val ok = singBoxManager?.ensureBinary() == true
                    debugLog("binary ok=$ok")
                    if (!ok) {
                        vpnError = "engine-error"
                        connectionState = ConnectionState.DISCONNECTED
                        return@launch
                    }

                    val candidates = if (autoSelectBestServer) olcrtcFailoverCandidates(first) else listOf(first)
                    for ((index, candidate) in candidates.withIndex()) {
                        if (gen != vpnGeneration) return@launch
                        if (index > 0) {
                            debugLog(
                                "olcrtc failover ${index}/${candidates.size - 1}: " +
                                    "${candidate.name} after ${candidates[index - 1].name}"
                            )
                            // The previous attempt's olcRTC runtime must release
                            // 127.0.0.1:8788 before the next one can bind it.
                            delay(800)
                            if (gen != vpnGeneration) return@launch
                        }
                        val choice = preserveAutoChoice(selectedServerId, candidate.id)
                        markServerUsed(choice)
                        settingsStore?.setSelectedServerId(choice)
                        val connected = connectAttempt(candidate, gen) { gen != vpnGeneration || !isActive }
                        if (connected) {
                            selectedServerId = choice
                            debugLog("connected via ${candidate.name} (attempt ${index + 1}/${candidates.size})")
                            return@launch
                        }
                        debugLog("attempt failed: ${candidate.name}")
                    }
                    debugLog("all ${candidates.size} attempt(s) failed")
                    connectionState = ConnectionState.DISCONNECTED
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    debugLog("connect exception: ${e.javaClass.simpleName}")
                    if (gen == vpnGeneration) {
                        vpnError = if (e is IllegalArgumentException) "invalid-profile" else "engine-error"
                        disconnectVpnInternal()
                    }
                }
            }
    }

    /**
     * One full connect attempt on [server]: generate the config, hand the TUN fd to the
     * VPN service, attach sing-box. Returns true once CONNECTED.
     *
     * A failed attempt tears everything down but deliberately leaves connectionState
     * untouched, so the olcRTC failover loop can try the next room before giving up.
     */
    private suspend fun connectAttempt(
        server: Server,
        gen: Long,
        isCancelled: () -> Boolean,
    ): Boolean {
        val sub = server.toSubServer()
        val automatic = server.id == AUTO_SERVER_ID
        val autoOrdered = if (automatic) scopedAutoOrder(selectedServerId, servers.toList()) else emptyList()
        val autoCandidates = autoOrdered.map { it.toSubServer() }
        if (automatic) recordAuto("config", autoCandidates.size)
        if (automatic && autoCandidates.isEmpty()) {
            vpnError = "invalid-profile"
            return false
        }
        val ctx = appContext
        val filesDir = ctx?.filesDir?.absolutePath ?: ""
        if (ctx != null && filesDir.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                for (assetName in arrayOf("geoip-ru.srs", "geoip-cn.srs")) {
                    syncBundledFile(java.io.File(filesDir, assetName)) { ctx.assets.open(assetName) }
                }
            }
        }
        debugLog("generating config for ${server.name}...")
        // Domain split only makes sense when the user selected the
        // "Domains" mode and the toggle is on. In "Apps" mode the TUN
        // allow/deny (EXTRA_SPLIT_APPS) handles it, and a stale domain
        // list from a previous session must not leak into routing.
        val domainSplitEnabled = splitTunnelEnabled && !splitTunnelByApps
        val controller = ControllerSession()
        val config = withContext(Dispatchers.IO) {
            if (automatic) SingBoxConfigGenerator(controller).generateAutoConfig(
                autoCandidates,
                filesDir,
                if (domainSplitEnabled) splitDomains else emptyList(),
                domainSplitEnabled && splitTunnelOnly,
                routingMode.name.lowercase(),
                bypassRussia = true,
                bypassChina = false,
                blockAds = blockAds
            ) else SingBoxConfigGenerator(controller).generateConfig(
                sub,
                SingBoxManager.SOCKS_PORT,
                filesDir,
                if (domainSplitEnabled) splitDomains else emptyList(),
                domainSplitEnabled && splitTunnelOnly,
                routingMode.name.lowercase(),
                // RU-direct is an always-on behaviour (original app), CN is off.
                bypassRussia = true,
                bypassChina = false,
                blockAds
            )
        }
        debugLog("config length=${config.length}")
        if (isCancelled()) {
            debugLog("connect aborted after config gen (generation changed)")
            return false
        }

        lastConfig = config
        debugLog("TUN fd passing for all protocols")
        val intent1 = Intent(appContext, RedShiftVpnService::class.java).apply {
            action = RedShiftVpnService.ACTION_CONNECT_AWG
            // App-based split only when the user actually picked the
            // "Apps" mode: otherwise a stale app list from a previous
            // session would filter the TUN behind the user's back.
            if (splitTunnelEnabled && splitTunnelByApps && splitApps.isNotEmpty()) {
                putExtra(RedShiftVpnService.EXTRA_SPLIT_APPS, splitApps.toTypedArray())
                putExtra(RedShiftVpnService.EXTRA_SPLIT_APPS_ONLY, splitTunnelOnly)
            }
            if (isOlcrtcServer(server)) {
                putExtra(RedShiftVpnService.EXTRA_OLCRTC_URI, server.subExtra.ifBlank { server.address })
            }
            val srvName = server.name
            if (srvName.isNotBlank()) {
                putExtra(RedShiftVpnService.EXTRA_SERVER_LABEL, srvName)
            }
            putExtra(RedShiftVpnService.EXTRA_NOTIFICATIONS, vpnNotification)
        }
        if (automatic) recordAuto("tun-request")
        RedShiftVpnService.clearStartError()
        appContext?.startService(intent1)
        // Race fix: on some OEMs (vivo) VpnService.Builder.establish() takes
        // ~10s, so poll up to 40s (was 10s) before giving up on the fd.
        // Must run off the main thread — Thread.sleep here would ANR the UI.
        val tunFd = withContext(Dispatchers.IO) {
            var fd = -1L
            for (i in 1..240) {
                if (isCancelled() || gen != vpnGeneration || RedShiftVpnService.lastStartError != null) break
                Thread.sleep(250)
                fd = RedShiftVpnService.tunSession()
                if (fd > 0) break
            }
            fd
        }
        debugLog("TUN ready=${tunFd > 0} after wait")
        if (isCancelled() || gen != vpnGeneration) {
            debugLog("connect aborted after TUN wait (generation changed)")
            return false
        }
        if (tunFd <= 0) {
            if (automatic) recordAuto("tun-failed")
            // TUN fd never arrived — fail-close instead of leaking via mixed SOCKS.
            debugLog("TUN fd not available, fail-close (no mixed fallback)")
            vpnError = when (RedShiftVpnService.lastFailureCode) {
                "timeout" -> "timeout"
                "invalid-profile" -> "invalid-profile"
                "network-permission" -> "network-permission"
                "tun-error" -> "tun-error"
                else -> "engine-error"
            }
            teardownFailedAttempt()
            return false
        }
        if (automatic) recordAuto("core-start")
        val started = withContext(Dispatchers.IO) {
            singBoxManager?.restartIfCurrent(config, tunFd) {
                gen == vpnGeneration && RedShiftVpnService.tunReady && RedShiftVpnService.tunSession() == tunFd
            } == true
        }
        if (isCancelled() || gen != vpnGeneration) return false
        debugLog("sing-box started with tun fd=$started")
        if (!started) {
            if (automatic) recordAuto("core-failed")
            // Fail-close: never fall back to mixed SOCKS (would leak UDP/DNS).
            debugLog("sing-box TUN failed, fail-close (no mixed fallback)")
            vpnError = "tun-error"
            teardownFailedAttempt()
            return false
        }

        connectionState = ConnectionState.CONNECTED
        appContext?.let { StickyResume.set(it, autoReconnect) }
        coreRecoveryFailed = false
        recoveryPolicy.observe(true, false, false, android.os.SystemClock.elapsedRealtime())
        connectivityStatus = ConnectivityStatus.CHECKING
        lastConnectivityDetails = "pending"
        recordConnectivity("tunnel_started probe_pending")
        connectivityJob?.cancel()
        autoFailoverJob?.cancel(); autoActiveServerId = null
        connectivityJob = scope.launch {
            while (isActive && gen == vpnGeneration && connectionState == ConnectionState.CONNECTED) {
                val firstProbe = TunnelConnectivity.checkDetailed()
                var reachable = firstProbe.reachable
                var secondDetails = "not_run"
                if (!reachable && gen == vpnGeneration && connectionState == ConnectionState.CONNECTED) {
                    val secondProbe = TunnelConnectivity.checkDetailed(url = "https://connectivitycheck.gstatic.com/generate_204")
                    reachable = secondProbe.reachable
                    secondDetails = "${secondProbe.outcome}:${secondProbe.elapsedMs}ms:${secondProbe.stage}"
                }
                if (gen != vpnGeneration || connectionState != ConnectionState.CONNECTED) break
                lastConnectivityDetails = "cloudflare=${firstProbe.outcome}:${firstProbe.elapsedMs}ms:${firstProbe.stage} gstatic=$secondDetails"
                recordConnectivity(lastConnectivityDetails)
                connectivityStatus = if (reachable) ConnectivityStatus.REACHABLE else ConnectivityStatus.UNCONFIRMED
                val isOlcrtc = isOlcrtcServer(server)
                val shouldRecover = recoveryPolicy.observe(
                    reachable, hasUnderlyingNetwork(), autoReconnect,
                    android.os.SystemClock.elapsedRealtime()
                )
                if (shouldRecover && !recoveringTunnel) {
                    val fd = RedShiftVpnService.tunSession()
                    val cfg = lastConfig
                    if (fd > 0 && cfg.isNotBlank()) {
                        recoveryAttempts++
                        recoveringTunnel = true
                        try {
                            if (automatic) pauseAutoChecks()
                            val recovered = try {
                                withContext(Dispatchers.IO) {
                                    if (isOlcrtc) {
                                        RedShiftVpnService.recoverOlcrtc()
                                    } else {
                                        singBoxManager?.restartIfCurrent(cfg, fd) {
                                            gen == vpnGeneration && RedShiftVpnService.tunReady &&
                                                RedShiftVpnService.tunSession() == fd
                                        } == true
                                    }
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                false
                            }
                            if (gen == vpnGeneration && !isOlcrtc) {
                                coreRecoveryFailed = !recovered
                                if (recovered && automatic) startAutoFailover(autoOrdered, gen, controller)
                            }
                        } finally {
                            recoveringTunnel = false
                        }
                    }
                }
                val changed = withTimeoutOrNull(60_000) { underlyingNetworkChanges.first(); true } ?: false
                if (changed) delay(5_000)
            }
        }
        if (automatic) {
            recordAuto("selector-start")
            startAutoFailover(autoOrdered, gen, controller)
        }
        debugLog("setting CONNECTED")
        totalDataUsedMb = 0.0
        startSessionTimer(autoOrdered, gen, controller)
        return true
    }

    // A restarted selector starts at index zero. Discard its predecessor's
    // pending decisions and cached winner before reusing the local controller.
    private suspend fun pauseAutoChecks() {
        autoActiveServerId = null
        autoFailoverJob?.cancelAndJoin()
    }

    /** Drives the core's selector group: sticky, priority-ordered failover (see AutoFailover). */
    private fun recordAuto(stage: String, candidates: Int? = null) {
        val edit = appContext?.getSharedPreferences("redshift_diag_state", Context.MODE_PRIVATE)?.edit() ?: return
        if (candidates != null) edit.putInt("auto_candidates", candidates)
        edit.putString("auto_stage", stage).putLong("auto_time", System.currentTimeMillis()).apply()
    }

    private fun startAutoFailover(ordered: List<Server>, gen: Long, controller: ControllerSession) {
        if (gen != vpnGeneration || connectionState != ConnectionState.CONNECTED || ordered.isEmpty()) return
        autoFailoverJob?.cancel()
        val tags = ordered.indices.map { "redshift-auto-$it" }
        val byTag = tags.zip(ordered).toMap()
        val reserve = byTag.filterValues { ru.redpillcloud.redshift.service.isReserveServer(it) }.keys
        autoActiveServerId = null
        autoFailoverJob = scope.launch {
            val failover = ru.redpillcloud.redshift.service.AutoFailover(SingBoxConfigGenerator.AUTO_OUTBOUND_TAG, tags, reserve, ClashApi(controller))
            delay(1_500)
            var tick = 0
            while (isActive && gen == vpnGeneration && connectionState == ConnectionState.CONNECTED) {
                val before = failover.current
                if (before == null) failover.pickBest() else failover.tick(tryLeaveReserve = tick % 10 == 0)
                if (!isActive || gen != vpnGeneration || connectionState != ConnectionState.CONNECTED) break
                if (before == null || before != failover.current) {
                    recordAuto(if (failover.current == null) "no-route" else if (before == null) "selected" else "switched")
                }
                failover.current?.let { tag ->
                    autoActiveServerId = byTag[tag]?.id
                    if (tag != before) debugLog("auto: route -> ${byTag[tag]?.name ?: tag}")
                }
                tick++
                delay(failover.nextCheckMs)
            }
        }
    }

    private fun teardownFailedAttempt() {
        singBoxManager?.stop()
        RedShiftVpnService.resetTunState()
        appContext?.startService(Intent(appContext, RedShiftVpnService::class.java).apply {
            action = RedShiftVpnService.ACTION_DISCONNECT
        })
    }

    private fun hasUnderlyingNetwork(): Boolean {
        val context = appContext ?: return false
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        return cm.allNetworks.any { network ->
            val caps = cm.getNetworkCapabilities(network)
            caps != null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        }
    }

    private fun startSessionTimer(ordered: List<Server>, gen: Long, controller: ControllerSession) {
        stopTelemetrySimulation()
        val monitor = TrafficMonitor(controller).also { trafficMonitor = it }
        var streamUp = 0.0
        var streamDown = 0.0
        monitor.start(object : ru.redpillcloud.redshift.service.TrafficMonitor.Listener {
            override fun onTrafficUpdate(upBps: Long, downBps: Long) {
                uploadSpeed = upBps / 1024.0
                downloadSpeed = downBps / 1024.0
                streamUp += upBps
                streamDown += downBps
                totalDataUsedMb = (streamUp + streamDown) / (1024.0 * 1024.0)
            }
        })
        timerJob = scope.launch {
            while (gen == vpnGeneration && connectionState == ConnectionState.CONNECTED) {
                delay(1000)
                sessionDurationSeconds++

                val cfg = lastConfig
                if (!recoveringTunnel && !coreRecoveryFailed && cfg.isNotBlank() && singBoxManager?.isRunning() != true) {
                    if (!autoReconnect) {
                        disconnectVpnInternal()
                        break
                    }
                    debugLog("watchdog: sing-box died, restarting")
                    val fd = ru.redpillcloud.redshift.service.RedShiftVpnService.tunSession()
                    recoveringTunnel = true
                    val ok = try {
                        if (ordered.isNotEmpty()) pauseAutoChecks()
                        fd > 0 && withContext(Dispatchers.IO) {
                            singBoxManager?.restartIfCurrent(cfg, fd) {
                                gen == vpnGeneration && RedShiftVpnService.tunReady &&
                                    RedShiftVpnService.tunSession() == fd
                            } == true
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    } finally {
                        recoveringTunnel = false
                    }
                    if (gen != vpnGeneration || connectionState != ConnectionState.CONNECTED) break
                    if (ok && ordered.isNotEmpty()) startAutoFailover(ordered, gen, controller)
                    debugLog("watchdog: restart ok=$ok")
                    if (!ok) {
                        // Keep the VPN interface up to avoid exposing traffic on failure.
                        coreRecoveryFailed = true
                        connectivityStatus = ConnectivityStatus.UNCONFIRMED
                    }
                }
            }
            monitor.stop()
        }
    }

    private fun stopTelemetrySimulation() {
        timerJob?.cancel()
        telemetryJob?.cancel()
        trafficMonitor?.stop()
        trafficMonitor = null
        sessionDurationSeconds = 0L
    }

    private var importGeneration = 0L
    private var accountGeneration = 0L

    private fun keepActiveServerDuringImport(previous: Server?, url: String) {
        if (connectionState == ConnectionState.DISCONNECTED || previous == null || previous.subscriptionUrl != url) return
        val index = servers.indexOfFirst {
            it.subscriptionUrl == url && (it.id == previous.id || it.sameEndpointAs(previous) || it.sameNamedAs(previous))
        }
        if (index >= 0) servers[index] = previous else servers.add(previous)
    }

    fun selectSubscription(url: String) {
        if (url !in subscriptionUrls || url == subscriptionUrl || isImporting || isRefreshingSubscriptions) return
        subscriptionRefreshMessage = null
        importGeneration++
        subscriptionPlan = ""
        subscriptionExpiry = ""
        scope.launch {
            settingsStore?.setTariffName("")
            settingsStore?.setSubscriptionExpiry("")
            settingsStore?.setSubscriptionExpiryTs(0L)
            settingsStore?.setSubscriptionUrl(url)
        }
    }

    fun clearImportMessages() {
        importError = null
        importNotice = null
    }

    /** Refresh only the requested source, or all sources from the servers screen. */
    private fun supportSuffix(code: String?): String =
        if (code == null) "" else " · " + t("subscription_support_code") + " " + code

    fun refreshSubscriptions(url: String? = null) {
        val store = settingsStore ?: return
        if (isImporting || isRefreshingSubscriptions) return
        val urls = if (url == null) subscriptionUrls.toList() else listOf(url).filter { it in subscriptionUrls }
        if (urls.isEmpty()) return
        isRefreshingSubscriptions = true
        subscriptionRefreshMessage = null
        scope.launch {
            try {
                var successes = 0
                var firstCode: String? = null
                for (item in urls) {
                    if (withContext(Dispatchers.IO) {
                            ru.redpillcloud.redshift.service.SubscriptionRefresher.refreshOne(store, item,
                                onSupportCode = { if (firstCode == null) firstCode = it })
                        }) successes++
                }
                if (successes > 0 && connectionState == ConnectionState.DISCONNECTED) {
                    reconcileCachedServers(store.cachedServersJson.first(), store.hiddenServers.first())
                }
                val shownLive = successes > 0 && connectionState == ConnectionState.CONNECTED &&
                    applyCacheWhileConnected(store.cachedServersJson.first(), store.hiddenServers.first())
                subscriptionRefreshMessage = when {
                    successes == 0 -> t("subscription_refresh_failed") + supportSuffix(firstCode)
                    successes < urls.size -> t("subscription_refresh_partial") + supportSuffix(firstCode)
                    connectionState != ConnectionState.DISCONNECTED && !shownLive -> t("subscription_refresh_connected")
                    else -> t("subscription_refresh_success")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                subscriptionRefreshMessage = t("subscription_refresh_failed")
            } finally {
                isRefreshingSubscriptions = false
            }
        }
    }

    fun removeCurrentSubscription() = removeSubscription(subscriptionUrl)

    fun removeSubscription(url: String) {
        val store = settingsStore ?: return
        if (url.isBlank() || isImporting || isRefreshingSubscriptions) return
        scope.launch {
            try {
                val removedCurrent = subscriptionUrl == url
                if (!store.removeSubscription(url)) return@launch
                importGeneration++
                val remainingUrls = store.subscriptionUrls.first()
                appContext?.let {
                    if (remainingUrls.isEmpty()) AutoRefreshScheduler.cancel(it)
                    if (removedCurrent) ExpiryReminderScheduler.cancel(it)
                }
                val removedSelected = servers.any { it.subscriptionUrl == url && (it.id == selectedServerId || autoIncludes(selectedServerId, it)) }
                if (removedSelected && connectionState != ConnectionState.DISCONNECTED) disconnectVpnInternal()
                servers.removeAll { it.subscriptionUrl == url }
                recentServers.removeAll { it.subscriptionUrl == url }
                subscriptions.removeAll { it.url == url }
                subscriptionUrl = store.subscriptionUrl.first()
                if (removedCurrent) {
                    subscriptionPlan = ""
                    subscriptionExpiry = ""
                }
                if (removedSelected) {
                    selectedServerId = if (selectedServerId.isAutoChoice()) selectedServerId else servers.firstOrNull()?.id.orEmpty()
                    store.setSelectedServerId(selectedServerId)
                }
            } catch (e: Exception) {
                debugLog("subscription removal failed: ${e.javaClass.simpleName}")
            }
        }
    }

    fun hiddenKeysForImported(imported: List<SubServer>): Set<String> {
        val counts = HashMap<String, Int>()
        return imported.flatMap { server ->
            val count = counts.getOrDefault(server.name, 0)
            counts[server.name] = count + 1
            val displayName = if (count > 0) "${server.name} (${deriveRegionFromAddress(server.address)})" else server.name
            val displayId = if (count > 0) "${server.id}_$count" else server.id
            hideKeysForParts(server.id, server.name, server.protocol, server.address, server.port, server.sni, server.network) +
                hideKeysForParts(displayId, displayName, server.protocol, server.address, server.port, server.sni, server.network)
        }.toSet()
    }

    private suspend fun restoreDeletedForImportedServers(imported: List<SubServer>) {
        val restored = hiddenServers - hiddenKeysForImported(imported)
        if (restored != hiddenServers) {
            settingsStore?.setHiddenServers(restored)
            hiddenServers = restored
        }
    }

    fun importSubscription(url: String, restoreDeleted: Boolean = true) {
        if (url.isBlank() || isImporting || isRefreshingSubscriptions) return
        val generation = ++importGeneration
        val account = accountGeneration
        isImporting = true
        importError = null
        importNotice = null

        scope.launch {
          try {
            val throughVpn = connectionState == ConnectionState.CONNECTED && RedShiftVpnService.tunReady
            val client = SubscriptionClient(useVpnProxy = throughVpn)
            val result = client.fetchSubscription(url)
            if (generation != importGeneration) return@launch
            appContext?.getSharedPreferences("redshift_diag_state", Context.MODE_PRIVATE)?.edit()
                ?.putString("import_result", if (result.error.isEmpty() && result.servers.isEmpty()) "empty" else result.failureCode)
                ?.putString("import_route", if (throughVpn) "vpn" else "direct")
                ?.apply()

            if (result.error.isNotEmpty()) {
                val validHttpUrl = runCatching { java.net.URI(url) }.getOrNull()?.let {
                    (it.scheme.equals("http", true) || it.scheme.equals("https", true)) && !it.host.isNullOrBlank() && it.userInfo == null
                } == true
                val canSavePending = validHttpUrl &&
                    ru.redpillcloud.redshift.service.SubscriptionRecovery.temporaryFailure(result.failureCode)
                if (canSavePending) {
                    val store = settingsStore ?: error("Settings unavailable")
                    store.setSubscriptionUrl(url, restoreOnRefresh = restoreDeleted, pendingOnly = true)
                    subscriptionUrl = store.subscriptionUrl.first()
                    importNotice = t("subscription_saved_pending") + supportSuffix(result.supportCode)
                    if (autoRefresh) appContext?.let { AutoRefreshScheduler.schedule(it, autoRefreshInterval.toLong()) }
                    return@launch
                }
                importError = when (result.failureCode) {
                    "timeout" -> t("import_timeout")
                    "dns" -> t("import_dns_error")
                    "tls" -> t("import_tls_error")
                    "connection" -> t("import_connection_error")
                    "network" -> t("import_network_error")
                    else -> result.error
                } + supportSuffix(result.supportCode)
                debugLog("import failed")
            } else if (result.servers.isNotEmpty()) {
                val isSingleCustomLink = SubscriptionClient.isDirectProfile(url)
                val previousSelected = getSelectedServer()
                debugLog("import OK n=${result.servers.size}")
                if (restoreDeleted || settingsStore?.hasPendingRestore(url) == true) restoreDeletedForImportedServers(result.servers)

                // A single custom node (Amnezia vpn:// deeplink et al.) is NOT a
                // subscription: adding it must never touch the profile/user id or the
                // cached server list of an already imported subscription.
if (isSingleCustomLink) {
                addServersFromSubResult(result.servers, url)
                keepActiveServerDuringImport(previousSelected, url)
                cacheServersToStore(result.servers, url)
                val first = result.servers.first()
                if (connectionState == ConnectionState.DISCONNECTED && !selectedServerId.isAutoChoice() && servers.any { it.id == first.id }) {
                    selectedServerId = first.id
                    settingsStore?.let { it.setSelectedServerId(first.id) }
                }
                markServerUsed(first.id)
                isImporting = false
                return@launch
            }

                subscriptions.removeAll { it.url == url }
                addServersFromSubResult(result.servers, url)
                keepActiveServerDuringImport(previousSelected, url)

                val first = result.servers.first()
                if (connectionState == ConnectionState.DISCONNECTED && !selectedServerId.isAutoChoice() && servers.any { it.id == first.id }) {
                    selectedServerId = first.id
                    settingsStore?.let { store ->
                        store.setSelectedServerId(first.id)
                    }
                }

                cacheServersToStore(result.servers, url)

                val profile = result.profileInfo
                if (profile != null) {
                    if (profile.expiry > 0) {
                        val locale = if (LocalizationState.currentLanguage == AppLanguage.RU) java.util.Locale.forLanguageTag("ru-RU") else java.util.Locale.US
                        val sdf = java.text.SimpleDateFormat("dd MMM yyyy", locale)
                        subscriptionExpiry = sdf.format(java.util.Date(profile.expiry * 1000))
                    }
                    if (profile.total > 0) {
                        val usedMb = (profile.download + profile.upload) / (1024.0 * 1024.0)
                        val totalMb = profile.total / (1024.0 * 1024.0)
                        totalDataUsedMb = usedMb
                        if (subscriptionPlan.isBlank()) {
                            subscriptionPlan = "Data: %.1f / %.1f GB".format(usedMb / 1024.0, totalMb / 1024.0)
                        }
                    }
                    if (subscriptionPlan.isBlank() && profile.plan.isNotBlank()) {
                        subscriptionPlan = profile.plan
                    }
                    if ((subscriptionExpiry.isBlank() || subscriptionExpiry == "N/A") && profile.expiresAt.isNotBlank()) {
                        val exp = profile.expiresAt.take(10)
                        if (exp != "N/A") subscriptionExpiry = exp
                    }
                }

                // An opaque subscription token is not a Telegram ID. Only a numeric
                // ID supplied by the URL or profile can be used for account lookups.
                val resolvedUserId = ru.redpillcloud.redshift.service.SubscriptionRecovery
                    .accountHint(url, apiBaseUrl, profile?.username)

                settingsStore?.setTariffName(subscriptionPlan)
                settingsStore?.setSubscriptionExpiry(subscriptionExpiry)
                val finalTs = profile?.expiry?.takeIf { it > 0 }?.times(1000L)
                    ?: expiresAtToMillis(subscriptionExpiry)
                if (finalTs > 0) {
                    settingsStore?.setSubscriptionExpiryTs(finalTs)
                    ru.redpillcloud.redshift.service.ExpiryReminderScheduler.schedule(appContext!!)
                }

                val now = java.text.SimpleDateFormat("dd MMM HH:mm", java.util.Locale.US).format(java.util.Date())
                subscriptions.add(
                    Subscription(
                        id = "sub_${System.currentTimeMillis()}",
                        name = result.servers.first().name.take(20).ifEmpty { "Imported" },
                        url = url,
                        serverCount = result.servers.size,
                        status = "OK",
                        lastUpdated = now,
                        expiryDays = 0,
                        expiryTimestamp = profile?.expiry ?: 0,
                        usedTraffic = (profile?.download ?: 0) + (profile?.upload ?: 0),
                        totalTraffic = profile?.total ?: 0
                    )
                )

                settingsStore?.let { store ->
                    store.setSubscriptionUrl(url)
                    if (autoRefresh) {
                        AutoRefreshScheduler.schedule(appContext!!, autoRefreshInterval.toLong())
                    }
                }

                subscriptionUrl = url
                // The list and cache are already ready. Account enrichment is optional
                // and must not keep the import sheet open while the API is slow.
                if (resolvedUserId != null && account == accountGeneration)
                    refreshImportedAccount(resolvedUserId, url, generation, account)
                pingAllServers(background = true)
            } else {
                importError = "No servers found in subscription"
            }

          } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
          } catch (e: Exception) {
            importError = "Import failed"
            debugLog("import failed: ${e.javaClass.simpleName}")
          } finally {
            isImporting = false
          }
        }
    }

    private fun refreshImportedAccount(id: Long, url: String, generation: Long, account: Long) {
        scope.launch {
            if (account != accountGeneration || generation != importGeneration || subscriptionUrl != url) return@launch
            val api = apiClient
            val (user, sub) = coroutineScope {
                val userRequest = async { api.getUser(id) }
                val subscriptionRequest = async { api.getSubscription(id) }
                userRequest.await() to subscriptionRequest.await()
            }
            if (user == null || user.userId != id) return@launch
            val details = user.subscription ?: sub
            acceptAccount(user, url, generation, account,
                details?.tariff ?: subscriptionPlan, details?.expiresAt ?: subscriptionExpiry)
        }
    }

    private suspend fun cacheServersToStore(serverList: List<SubServer>, subUrl: String) {
        val store = settingsStore ?: return
        // Merge: keep servers of other subscriptions, replace only this one's.
        // Deduplicate within each source, while preserving independently imported
        // subscriptions that happen to contain the same endpoint or display name.
        repeat(5) {
            val originalCache = store.cachedServersJson.first()
            val serversJson = org.json.JSONArray()
            val seen = HashSet<String>()
            val hidden = store.hiddenServers.first()
            run {
                val existing = org.json.JSONArray(originalCache.ifBlank { "[]" })
                for (i in 0 until existing.length()) {
                    val obj = existing.getJSONObject(i)
                    if (obj.optString("url") == subUrl) continue
                    if (hideKeysForParts(
                            obj.optString("id", ""), obj.optString("name", ""), obj.optString("protocol", ""),
                            obj.optString("address", ""), obj.optInt("port", 0),
                            obj.optString("sni", ""), obj.optString("network", "")
                        ).any { it in hidden }
                    ) {
                        continue
                    }
                    val key = endpointKey(
                        obj.optString("protocol", ""),
                        obj.optString("address", ""),
                        obj.optInt("port", 0),
                        obj.optString("sni", ""),
                        obj.optString("network", "")
                    )
                    if (key != null && !seen.add(obj.optString("url", "") + "|" + key)) {
                        continue
                    }
                    serversJson.put(obj)
                }
            }
            for (s in serverList) {
                if (hideKeysForParts(s.id, s.name, s.protocol, s.address, s.port, s.sni, s.network).any { it in hidden }) continue
                val key = endpointKey(s.protocol, s.address, s.port, s.sni, s.network)
                if (key != null && !seen.add(subUrl + "|" + key)) continue
                serversJson.put(s.toCacheJson(subUrl))
            }
            val finalJson = dedupeServerArray(serversJson)
            if (store.saveCacheIfUnchanged(originalCache, finalJson.toString(), finalJson.length(), subUrl)) return
        }
        throw IllegalStateException("Server cache changed repeatedly during import")
    }

    private suspend fun acceptAccount(
        user: UserInfo, source: String, generation: Long, account: Long,
        plan: String = user.subscription?.tariff ?: "No subscription",
        expiry: String = user.subscription?.expiresAt ?: ""
    ) {
        fun current() = generation == importGeneration && account == accountGeneration && subscriptionUrl == source
        if (!current() || user.userId <= 0) return
        val ts = expiresAtToMillis(expiry)
        if (settingsStore?.saveAccountIfSelected(source, user.userId, plan, expiry, ts) != true || !current()) return
        userInfo = user
        telegramToken = user.userId.toString()
        isLoggedIn = true
        subscriptionPlan = plan
        subscriptionExpiry = expiry
        if (ts > 0) appContext?.let { ExpiryReminderScheduler.schedule(it) }
    }

    fun login(tgId: Long) {
        if (tgId <= 0) return
        val account = ++accountGeneration
        val generation = importGeneration
        val source = subscriptionUrl
        val api = apiClient
        loginError = null
        isLoadingUser = true
        scope.launch {
            try {
                val user = api.getUser(tgId)
                if (account != accountGeneration || generation != importGeneration || source != subscriptionUrl) return@launch
                if (user != null && user.userId == tgId) {
                    acceptAccount(user, source, generation, account)
                } else {
                    loginError = "User not found or API error"
                }
            } finally {
                if (account == accountGeneration) isLoadingUser = false
            }
        }
    }

    fun refreshUserData(tgId: Long) {
        if (!isLoggedIn || tgId <= 0 || telegramToken != tgId.toString()) return
        val account = accountGeneration
        val generation = importGeneration
        val source = subscriptionUrl
        val api = apiClient
        scope.launch {
            val user = api.getUser(tgId)
            if (user != null && user.userId == tgId && isLoggedIn && telegramToken == tgId.toString())
                acceptAccount(user, source, generation, account)
        }
    }

    fun setLanguage(lang: ru.redpillcloud.redshift.ui.AppLanguage) {
        LocalizationState.currentLanguage = lang
        scope.launch {
            settingsStore?.setLanguage(lang.code)
        }
    }

    fun logout() {
        accountGeneration++
        isLoadingUser = false
        telegramToken = ""
        isLoggedIn = false
        userInfo = null
        subscriptionPlan = ""
        subscriptionExpiry = ""
        loginError = null
        scope.launch {
            settingsStore?.clearAccount()
        }
        servers.removeAll { it.id == "telegram_custom" }
    }

    fun setAutoRefreshEnabled(enabled: Boolean, intervalHours: Int = 6) {
        autoRefresh = enabled
        autoRefreshInterval = intervalHours
        val ctx = appContext ?: return
        scope.launch {
            settingsStore?.setAutoRefresh(enabled)
            settingsStore?.setRefreshIntervalHours(intervalHours)
            if (enabled && subscriptionUrl.isNotBlank()) {
                AutoRefreshScheduler.schedule(ctx, intervalHours.toLong())
            } else if (!enabled) {
                AutoRefreshScheduler.cancel(ctx)
            }
        }
    }
}

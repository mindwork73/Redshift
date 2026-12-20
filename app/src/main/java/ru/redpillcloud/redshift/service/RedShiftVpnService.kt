package ru.redpillcloud.redshift.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.util.Log
import ru.redpillcloud.redshift.BuildConfig
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentHashMap

// Kept at file level (not as a private field) so the companion object can hand the value
// to DiagnosticExporter without an instance of the service.
@Volatile
private var lastOlcrtcError: String? = null

class RedShiftVpnService : VpnService() {

    private var wakeLock: PowerManager.WakeLock? = null
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var resumeJob: Job? = null


    private var splitApps: List<String> = emptyList()
    private var splitAppsOnly = false

    private var olcrtcRuntime: mobile.Runtime? = null
    @Volatile private var recoveryOlcrtcUri: String? = null
    private val olcrtcRecoveryLock = Any()

    // gomobile requires Go calls to run off the Android main thread (a locked Go
    // OS thread + a main-thread call into the runtime deadlocks with
    // "startlockedm: m has p") AND, more importantly, every call into Go — object
    // construction included — has to happen on the SAME OS thread for the whole
    // process lifetime. This used to be a per-service executor that onDestroy() shut
    // down, so the next connect created a *new* thread and called into a Go runtime
    // that was still alive: a native SIGSEGV (uncatchable from Java) that only shows
    // up after an attempt which did not end in a clean stop. One process-wide thread,
    // never shut down, removes that failure mode and also keeps every queued stop
    // reachable (no RejectedExecutionException). See OLCRTC_EXEC.

    // Every connect attempt (and every disconnect) bumps connectGen. The olcRTC
    // start runs for seconds, so it re-checks this before touching the TUN and
    // before publishing the runtime — otherwise a disconnect that lands mid-start
    // is silently undone and the next connect finds port 8788 still held.
    private val connectGen = java.util.concurrent.atomic.AtomicLong(0)

    // Same idea for the Go runtime itself: bumped on every start and every stop so
    // a late-finishing start cannot resurrect a runtime the user already switched away from.
    private val olcrtcGen = java.util.concurrent.atomic.AtomicLong(0)

    // Every runtime we ever created, including the ones a superseded start never
    // published. A runtime holds 127.0.0.1:8788 from the moment the room handshake
    // finishes, so anything that is not in here can leak the SOCKS port and make the
    // *next* connect look like it hangs.
    private val olcrtcRuntimes = java.util.concurrent.ConcurrentHashMap<mobile.Runtime, Boolean>()

    private fun olcrtcExec(): java.util.concurrent.ExecutorService = OLCRTC_EXEC


    companion object {
        @Volatile private var activeService: RedShiftVpnService? = null

        /** Restarts only the Ghostlane runtime; the Android VPN interface stays established. */
        fun recoverOlcrtc(): Boolean = activeService?.recoverCurrentOlcrtc() == true
        const val ACTION_CONNECT_AWG = "ru.redpillcloud.redshift.action.CONNECT_AWG"
        const val ACTION_DISCONNECT = "ru.redpillcloud.redshift.action.DISCONNECT"
        const val EXTRA_PROTOCOL = "extra_protocol"
        const val EXTRA_SPLIT_APPS = "extra_split_apps"
        const val EXTRA_SPLIT_APPS_ONLY = "extra_split_apps_only"
        const val EXTRA_SERVER_LABEL = "extra_server_label"
        const val EXTRA_NOTIFICATIONS = "extra_notifications"
        const val EXTRA_OLCRTC_URI = "extra_olcrtc_uri"

        /** Local SOCKS5 port the olcRTC runtime binds; sing-box routes through it. */
        const val OLCRTC_SOCKS_PORT = 8788

        /**
         * The one and only thread that is ever allowed to talk to the olcRTC Go runtime.
         *
         * gomobile's bind layer is thread-sensitive: a Go call from a different OS thread
         * than the one that created the runtime crashes the process with SIGSEGV (and the
         * crash is native, so nothing in the app can catch or report it). Because it is
         * process-wide and never shut down, a service restart or a retry after a failed
         * attempt reuses the same thread instead of spawning a second one.
         */
        private val OLCRTC_EXEC: java.util.concurrent.ExecutorService =
            java.util.concurrent.Executors.newSingleThreadExecutor { r ->
                Thread(r, "olcrtc-go").apply { isDaemon = true }
            }

        /**
         * How long we give the WebRTC room to come up.
         *
         * The runtime reports "ready" only after the whole chain completed: the media
         * link connected, the control stream handshake finished and a peer answered.
         * The library itself allows 60 s for that and on mobile networks the room join
         * alone regularly takes 10-20 s (the app is the WebRTC *client* here — the
         * server also has to raise its peer session). A 9 s cap made a healthy join look
         * like a dead room: the app tore the runtime down mid-handshake, which made the
         * server side see a peer that keeps vanishing, and every retry started from a
         * worse state.
         */
        private const val OLCRTC_WAIT_MS = 45000L
        private const val OLCRTC_STOP_MS = 5000L

        /**
         * Hard ceiling for one whole olcRTC start (hang guard): slightly above the
         * readiness window so a wedged Go call can never block the worker thread forever.
         */
        private const val OLCRTC_START_HARD_MS = OLCRTC_WAIT_MS + 5000L

        /**
         * Control-stream liveness for the olcRTC tunnel, handed to the Go runtime via
         * setLivenessOptions (milliseconds). Kept identical to the server
         * (srv_telemost.yaml: interval 10 s / timeout 90 s / failures 4) so a silent path
         * no longer tears the session down at ~75-90 s.
         *
         * The library default is timeout 15 s, and olcrtc's tunedConfig() replaces any
         * control-plane timeout <= 15 s with 45 s — so the timeout here MUST stay well
         * above 15 s or it is silently overridden. With 90 s + 3 further 10 s ticks the
         * control stream only dies at ~120 s, by which point the 120 s data-plane smux
         * is already the limiter.
         */
        private const val OLCRTC_LIVENESS_INTERVAL_MS = 10_000L
        private const val OLCRTC_LIVENESS_TIMEOUT_MS = 90_000L
        private const val OLCRTC_LIVENESS_FAILURES = 4L

        /**
         * Set when a connect attempt failed inside the service (e.g. the olcRTC room
         * never became ready) so the UI can fail fast instead of polling for a TUN fd
         * that will never arrive. Cleared at the start of every connect.
         */
        @Volatile
        var lastStartError: String? = null
            private set

        @Volatile var lastFailureCode: String = "none"
            private set

        fun clearStartError() { lastStartError = null; lastFailureCode = "none" }

        private const val VPN_MTU = 1280

        /** How long an always-on start waits for the cached server list to load. */
        private const val ALWAYS_ON_WAIT_MS = 15_000L

        /** How often the VPN notification refreshes its traffic line. */
        private const val TRAFFIC_NOTIFICATION_INTERVAL_MS = 2_000L

        private val SPLIT_ALWAYS_ALLOWED = listOf(
            "com.google.android.gms",
            "com.android.vending",
            "com.google.android.googlequicksearchbox",
            "com.google.android.apps.googlemobileui",
            "com.google.android.webview",
            "com.android.webview",
            "com.android.chrome",
            "com.google.android.providers.media.module",
            "com.android.providers.media.module",
        )

        private val slot = TunSlot<ParcelFileDescriptor> { it.dup() }
        val tunReady: Boolean get() = slot.ready() > 0
        fun resetTunState() { slot.release() }
        internal fun tunSession(): Long = slot.ready()
        internal fun borrowTun(ticket: Long): ParcelFileDescriptor? = slot.borrow(ticket)

        /** Read-only view of the last olcRTC failure for [DiagnosticExporter]. */
        fun lastOlcrtcErrorForDiag(): String? = lastOlcrtcError
    }

    override fun onCreate() {
        super.onCreate()
        VpnLifecycle.record(this, VpnLifecycle.Event.CREATE)
        activeService = this
    }

    private fun recoverCurrentOlcrtc(): Boolean = synchronized(olcrtcRecoveryLock) {
        val uri = recoveryOlcrtcUri ?: return@synchronized false
        val generation = connectGen.get()
        if (!tunReady || activeService !== this) return@synchronized false
        stopOlcrtcRuntime()
        if (connectGen.get() != generation || !tunReady || activeService !== this) return@synchronized false
        startOlcrtcRuntime(uri, generation)
    }

    private fun recordConnectionStage(stage: String) {
        when (stage) {
            "service-started" -> VpnLifecycle.record(this, VpnLifecycle.Event.CONNECT)
            "always-on-start" -> VpnLifecycle.record(this, VpnLifecycle.Event.ALWAYS_ON)
            "connection-failed" -> VpnLifecycle.record(this, VpnLifecycle.Event.START_FAILED)
            "tun-ready" -> VpnLifecycle.record(this, VpnLifecycle.Event.TUN_READY)
        }
        getSharedPreferences("redshift_diag_state", Context.MODE_PRIVATE).edit().putString("stage", stage).apply()
    }

    private fun debugLogVPN(msg: String) {
        DiagLog.d("RedShiftVPN", msg)
    }

    /**
     * Foreground notification shown while the VPN is active — small and concise.
     * When the user disabled notifications in settings we still must post one for
     * the foreground service to survive, so it just switches to a silent channel.
     */
    private fun buildVpnNotification(label: String, show: Boolean, traffic: String? = null): Notification {
        val silent = !show
        val channelId = "redshift_vpn"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                channelId,
                "RedShift VPN",
                if (silent) NotificationManager.IMPORTANCE_MIN else NotificationManager.IMPORTANCE_LOW
            )
            channel.setShowBadge(false)
            channel.description = "Active VPN connection indicator"
            nm.createNotificationChannel(channel)
        }
        val title = if (label.isBlank()) "RedShift VPN" else "RedShift VPN · $label"
        val text = traffic ?: if (label.isBlank()) "VPN active" else "VPN · $label"
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle(if (traffic != null) title else "RedShift VPN")
            .setContentText(text)
            .setWhen(notificationSince)
            .setShowWhen(true)
            .setSmallIcon(ru.redpillcloud.redshift.R.drawable.ic_redshift_tile)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(ShadeControls.openAppIntent(this))
            .addAction(ShadeControls.disconnectAction(this))
            .build()
    }

    private var notificationSince = System.currentTimeMillis()
    private var trafficNotificationJob: Job? = null

    /**
     * Live traffic in the VPN notification: "↓ 1,2 MB/s · ↑ 85 KB/s · 350 MB", every
     * [TRAFFIC_NOTIFICATION_INTERVAL_MS] while connected. The numbers are the ones the home
     * screen shows (sing-box Clash API). Skipped while the screen is off (nobody sees the
     * shade, no wake-ups for nothing) and when the text did not change.
     */
    private fun startTrafficNotification(label: String, show: Boolean) {
        stopTrafficNotification()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val power = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        trafficNotificationJob = scope.launch {
            var lastText: String? = null
            while (true) {
                delay(TRAFFIC_NOTIFICATION_INTERVAL_MS)
                val state = ru.redpillcloud.redshift.ui.RedShiftState
                if (state.connectionState != ru.redpillcloud.redshift.model.ConnectionState.CONNECTED) continue
                if (!power.isInteractive) continue
                val text = "↓ " + ru.redpillcloud.redshift.ui.formatSpeedLabel(state.downloadSpeed) +
                    " · ↑ " + ru.redpillcloud.redshift.ui.formatSpeedLabel(state.uploadSpeed) +
                    " · " + ru.redpillcloud.redshift.ui.formatTraffic(state.totalDataUsedMb)
                if (text == lastText) continue
                lastText = text
                try {
                    nm.notify(1, buildVpnNotification(label, show, text))
                } catch (_: Exception) {}
            }
        }
    }

    private fun stopTrafficNotification() {
        trafficNotificationJob?.cancel()
        trafficNotificationJob = null
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent != null) resumeJob?.cancel()

        Log.e("RedShiftVPN", "onStartCommand: action=${intent?.action}")
        when (intent?.action) {
            ACTION_CONNECT_AWG -> {
                recordConnectionStage("service-started")
                getSharedPreferences("redshift_diag_state", Context.MODE_PRIVATE).edit().putString("failure", "none").remove("provider").remove("transport").apply()
                val label = intent.getStringExtra(EXTRA_SERVER_LABEL) ?: ""
                val showNotifications = intent.getBooleanExtra(EXTRA_NOTIFICATIONS, true)
                val pendingSplitApps = intent.getStringArrayExtra(EXTRA_SPLIT_APPS)?.toList() ?: emptyList()
                val pendingSplitAppsOnly = intent.getBooleanExtra(EXTRA_SPLIT_APPS_ONLY, false)
                val olcrtcUri = intent.getStringExtra(EXTRA_OLCRTC_URI)
                    ?.takeIf { OlcrtcUri.isOlcrtcUri(it) }
                recoveryOlcrtcUri = olcrtcUri

                lastStartError = null
                lastOlcrtcError = null

                // Post the notification first and return from onStartCommand immediately.
                // Everything below (WebRTC room join + Builder.establish(), which alone can
                // take ~10s on some OEM builds) runs off the main thread — blocking here
                // froze the whole UI and got the process ANR-killed on protocol switches.
                notificationSince = System.currentTimeMillis()
                startForeground(1, buildVpnNotification(label, showNotifications))
                startTrafficNotification(label, showNotifications)
                acquireVpnWakeLock()
                registerNetworkCallback()

                val myGen = connectGen.incrementAndGet()
                val ticket = slot.begin(this)
                scope.launch(Dispatchers.IO) {
                    // Throwable, not Exception: a failed attempt must never kill the app.
                    // Errors that can realistically surface here are UnsatisfiedLinkError
                    // from the olcRTC native lib and OutOfMemoryError while the room joins;
                    // both used to escape this handler and crash the process.
                    try {
                        if (olcrtcUri != null) {
                            recordConnectionStage("engine-starting")
                            Log.e("RedShiftVPN", "olcRTC: starting runtime")
                            if (!startOlcrtcRuntime(olcrtcUri, myGen)) {
                                failConnect(myGen, lastOlcrtcError ?: "olcRTC не подключился")
                                return@launch
                            }
                            recordConnectionStage("engine-ready")
                            debugLogVPN("Ghostlane mobile runtime ready")
                        }
                        if (connectGen.get() != myGen) {
                            debugLogVPN("connect superseded before TUN, aborting")
                            return@launch
                        }
                        splitApps = pendingSplitApps
                        splitAppsOnly = pendingSplitAppsOnly
                        connectTunOnly(myGen, ticket)
                    } catch (t: Throwable) {
                        failConnect(myGen, "${t::class.simpleName}: ${t.message}")
                    }
                }
            }
            // Started by the system for Always-on VPN (and re-delivered as a null intent
            // when the system restarts a sticky always-on service).
            SERVICE_INTERFACE -> startAlwaysOn()
            null -> {
                if (intent == null) VpnLifecycle.record(this, VpnLifecycle.Event.STICKY_RESTART)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && isAlwaysOn) {
                    startAlwaysOn()
                } else if (intent == null && !tunReady) {
                    if (StickyResume.consume(this)) startAlwaysOn(resume = true, startId = startId)
                    else stopSelfResult(startId)
                }
            }
            ACTION_DISCONNECT -> {
                StickyResume.set(this, false)
                VpnLifecycle.record(this, VpnLifecycle.Event.DISCONNECT_COMMAND)
                stopTrafficNotification()
                recoveryOlcrtcUri = null
                connectGen.incrementAndGet()
                stopOlcrtcRuntime()
                disconnectVpn()
                unregisterNetworkCallback()
                releaseVpnWakeLock()
                stopForeground(true)
                stopSelf()
            }
        }
        return START_STICKY
    }

    /**
     * Always-on VPN start: the process may be cold (no activity ran), so bring up the app
     * state, wait for the cached servers to load and connect to the last selected server
     * through the normal path. Without a server or VPN consent nothing is started; with
     * lockdown enabled Android keeps traffic blocked, which is the expected kill switch.
     */
    private fun startAlwaysOn(resume: Boolean = false, startId: Int = 0) {
        if (!resume) recordConnectionStage("always-on-start")
        if (tunReady) return
        val state = ru.redpillcloud.redshift.ui.RedShiftState
        resumeJob?.cancel()
        if (resume) {
            try {
                startForeground(1, buildVpnNotification("", true, "Восстановление VPN…"))
            } catch (_: RuntimeException) {
                VpnLifecycle.record(this, VpnLifecycle.Event.RESUME_SKIPPED)
                stopSelfResult(startId)
                return
            }
        }
        resumeJob = scope.launch(Dispatchers.Main) {
            state.init(applicationContext)
            val ready = withTimeoutOrNull(ALWAYS_ON_WAIT_MS) {
                while (state.getSelectedServer() == null || !state.routingSettingsReady()) delay(250)
                !resume || state.autoReconnect
            } ?: false
            if (ready && activeService === this@RedShiftVpnService && state.canConnectInBackground(this@RedShiftVpnService)) {
                if (resume) VpnLifecycle.record(this@RedShiftVpnService, VpnLifecycle.Event.RESUME_ATTEMPT)
                debugLogVPN("always-on: connecting to the selected server")
                state.connectFromSystem()
                if (resume) {
                    // ACTION_CONNECT_AWG cancels this waiter and owns the foreground notification.
                    // If setup instead failed before dispatch, clean up only our own start.
                    while (state.connectionState == ru.redpillcloud.redshift.model.ConnectionState.CONNECTING && !tunReady) delay(250)
                    if (!tunReady && state.connectionState == ru.redpillcloud.redshift.model.ConnectionState.DISCONNECTED) {
                        VpnLifecycle.record(this@RedShiftVpnService, VpnLifecycle.Event.RESUME_SKIPPED)
                        stopSelfResult(startId)
                    }
                }
            } else {
                if (resume) {
                    VpnLifecycle.record(this@RedShiftVpnService, VpnLifecycle.Event.RESUME_SKIPPED)
                    if (!tunReady) stopSelfResult(startId)
                }
                debugLogVPN("always-on: not connecting (server loaded=$ready, state=${state.connectionState})")
            }
        }
    }

    private var wakeLockRenewalJob: Job? = null
    private val wakeLockGuard = Any()

    private fun acquireVpnWakeLock() {
        try {
            synchronized(wakeLockGuard) {
                val current = wakeLock
                if (current == null || !current.isHeld) {
                    val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RedShift:VPN").apply {
                        acquire(4 * 60 * 60 * 1000L)
                    }
                }
            }
            startWakeLockRenewal()
        } catch (e: Exception) {
            debugLogVPN("wake lock unavailable: ${e.javaClass.simpleName}")
        }
    }

    private fun releaseVpnWakeLock() {
        wakeLockRenewalJob?.cancel()
        wakeLockRenewalJob = null
        synchronized(wakeLockGuard) {
            try { wakeLock?.let { if (it.isHeld) it.release() } } catch (_: Exception) {}
            wakeLock = null
        }
    }

    private fun startWakeLockRenewal() {
        wakeLockRenewalJob?.cancel()
        wakeLockRenewalJob = scope.launch {
            while (isActive) {
                delay(3 * 60 * 60 * 1000L)
                if (!tunReady) break
                try {
                    synchronized(wakeLockGuard) {
                        if (isActive) {
                            wakeLock?.let { if (it.isHeld) it.release() }
                            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "RedShift:VPN").apply {
                                acquire(4 * 60 * 60 * 1000L)
                            }
                        }
                    }
                    debugLogVPN("wake lock renewed")
                } catch (_: Exception) {}
            }
        }
    }

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private fun registerNetworkCallback() {
        if (networkCallback != null) return
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    debugLogVPN("network available: $network")
                    ru.redpillcloud.redshift.ui.RedShiftState.onUnderlyingNetworkChanged()
                }
                override fun onLost(network: Network) {
                    ru.redpillcloud.redshift.ui.RedShiftState.onUnderlyingNetworkChanged()
                }
            }
            val request = android.net.NetworkRequest.Builder()
                .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            cm.registerNetworkCallback(request, callback)
            networkCallback = callback
        } catch (e: Exception) {
            debugLogVPN("registerNetworkCallback failed: ${e.message}")
        }
    }

    private fun unregisterNetworkCallback() {
        try {
            networkCallback?.let {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                cm.unregisterNetworkCallback(it)
            }
        } catch (_: Exception) {}
        networkCallback = null
    }

    override fun onRevoke() {
        resumeJob?.cancel()
        StickyResume.set(this, false)
        VpnLifecycle.record(this, VpnLifecycle.Event.REVOKED)
        recoveryOlcrtcUri = null
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            ru.redpillcloud.redshift.ui.RedShiftState.onSystemVpnRevoked()
        }
        connectGen.incrementAndGet()
        stopOlcrtcRuntime()
        disconnectVpn()
        stopSelf()
        super.onRevoke()
    }

    override fun onDestroy() {
        resumeJob?.cancel()
        VpnLifecycle.record(this, VpnLifecycle.Event.DESTROY)
        stopTrafficNotification()
        recoveryOlcrtcUri = null
        if (activeService === this) activeService = null
        releaseVpnWakeLock()
        connectGen.incrementAndGet()
        unregisterNetworkCallback()
        stopOlcrtcRuntime()
        disconnectVpn()
        // The Go worker thread is process-wide and deliberately NOT shut down here: the
        // queued stop above still has to reach Go (it frees 127.0.0.1:8788 for the next
        // session), and the next connect must enter Go on that very same thread anyway
        // (see OLCRTC_EXEC).
        stopSelf()
        super.onDestroy()
    }

    /**
     * Spins up the gomobile olcRTC (WebRTC-over-Telemost) client runtime and waits
     * until it is ready. Its local SOCKS5 proxy on 127.0.0.1:8788 is what the
     * sing-box config routes through via an outbound of type "socks".
     *
     * Blocking by design, so it MUST be called off the main thread. Every call into
     * Go goes through the single-thread executor, so start/stop are strictly ordered:
     * a stop submitted while a start is still waiting for the room runs right after it
     * and therefore always finds the port free again.
     *
     * @param gen the connect generation this start belongs to; if a disconnect or a new
     *            connect bumped it meanwhile, the fresh runtime is torn down instead of
     *            being published (that resurrection used to leak a runtime holding 8788).
     */
    private fun startOlcrtcRuntime(uri: String, gen: Long): Boolean {
        val spec = OlcrtcUri.parse(uri)
        if (spec == null) {
            lastOlcrtcError = "не удалось разобрать olcrtc:// ссылку"
            return false
        }
        getSharedPreferences("redshift_diag_state", Context.MODE_PRIVATE).edit()
            .putString("provider", spec.provider.takeIf { it in setOf("jitsi", "salutejazz", "jazz", "telemost") } ?: "other")
            .putString("transport", spec.transport.takeIf { it in setOf("datachannel", "vp8channel") } ?: "other")
            .apply()
        val myOlcGen = olcrtcGen.incrementAndGet()
        var startedRt: mobile.Runtime? = null
        var published = false
        try {
            val ready = olcrtcExec().submit(java.util.concurrent.Callable<Boolean> {
                // gomobile bind requires every call into Go from the SAME single
                // thread (including object construction) — mixing main-thread
                // new_() with worker threads crashes with SIGSEGV.
                val rt = mobile.Mobile.new_()
                startedRt = rt
                olcrtcRuntimes[rt] = true
                rt.setDebug(BuildConfig.DEBUG)
                // Stable identity per install: the server keys its peer sessions on the
                // device id, so a fresh UUID per attempt reads as a brand-new device on
                // every retry (and the server then reaps the previous peer as liveness).
                if (spec.deviceId.isNotBlank()) rt.setDeviceID(spec.deviceId)
                else rt.setDeviceIDPath(java.io.File(filesDir, "olcrtc_device_id").absolutePath)
                rt.setProvider(if (spec.provider == "jazz") "salutejazz" else spec.provider)
                rt.setTransport(spec.transport)
                rt.setRoom(spec.room)
                rt.setKey(spec.key)
                rt.setSocksPort(OLCRTC_SOCKS_PORT.toLong())
                if (spec.transport == "vp8channel") {
                    rt.setVP8Options(spec.vp8Fps.toLong(), spec.vp8Batch.toLong())
                }
                // Match the server's liveness so idle/silent paths do not kill the
                // control stream early (see OLCRTC_LIVENESS_* above).
                rt.setLivenessOptions(
                    OLCRTC_LIVENESS_INTERVAL_MS,
                    OLCRTC_LIVENESS_TIMEOUT_MS,
                    OLCRTC_LIVENESS_FAILURES,
                )
                rt.setProtector(object : mobile.SocketProtector {
                    override fun protect(fd: Long): Boolean =
                        this@RedShiftVpnService.protect(fd.toInt())
                })
                recordConnectionStage("engine-start-call")
                rt.start()
                recordConnectionStage("engine-waiting-room")
                // Throws (ErrReadyTimeout) when the room never comes up.
                rt.waitReady(OLCRTC_WAIT_MS)
                if (olcrtcGen.get() != myOlcGen || connectGen.get() != gen) {
                    // Switched away while we were joining the room: never publish, the
                    // finally below tears this runtime down.
                    debugLogVPN("olcRTC start superseded, runtime discarded")
                    false
                } else {
                    olcrtcRuntime = rt
                    published = true
                    debugLogVPN("olcRTC runtime ready (${spec.provider}/${spec.transport})")
                    true
                }
            }).get(OLCRTC_START_HARD_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
            return ready
        } catch (e: java.util.concurrent.ExecutionException) {
            val cause = e.cause ?: e
            lastOlcrtcError = when (cause) {
                is java.util.concurrent.TimeoutException ->
                    "комната не ответила за ${OLCRTC_WAIT_MS / 1000} с (сеть)"
                is OutOfMemoryError -> "не хватило памяти"
                else -> cause.message ?: cause::class.java.simpleName
            }
            debugLogVPN("olcRTC runtime error: ${cause::class.java.simpleName}")
            return false
        } catch (t: Throwable) {
            if (t is java.util.concurrent.TimeoutException) olcrtcGen.compareAndSet(myOlcGen, myOlcGen + 1)
            // Anything the Go binding throws outside the task itself (permission denied on
            // the loopback socket, a link error on the native lib, OOM while the room joins)
            // becomes a normal failed attempt instead of a process crash.
            lastOlcrtcError = "${t::class.simpleName}: ${t.message}"
            debugLogVPN("olcRTC runtime error: $lastOlcrtcError")
            return false
        } finally {
            // Every path that does not keep the runtime must tear it down *here*: a
            // runtime that finished the room handshake already holds 127.0.0.1:8788,
            // and a leaked one makes the next connect block behind the single-thread
            // executor until its own start times out (that was the "won't connect
            // again" symptom). This also covers the hang-guard timeout above: the Go
            // task stays queued and may publish its runtime afterwards, so re-check
            // the generation instead of trusting the boolean.
            val rt = startedRt
            if (rt != null) {
                val stillCurrent = published && olcrtcGen.get() == myOlcGen
                if (!stillCurrent) {
                    debugLogVPN("olcRTC abandoning unpublished runtime")
                    olcrtcRuntimes.remove(rt)
                    if (olcrtcRuntime === rt) olcrtcRuntime = null
                    if (published) {
                        // It managed to publish itself behind the timeout: stop it for real.
                        stopOlcrtcRuntimeObject(rt)
                    } else {
                        // May run after the timeout fired — queue the stop so it lands
                        // as soon as the still-running start returns.
                        queueOlcrtcStop(rt)
                    }
                }
            }
        }
    }

    private fun olcrtcState(): String? =
        try { olcrtcExec().submit(java.util.concurrent.Callable<String?> { olcrtcRuntime?.state() }).get(2, java.util.concurrent.TimeUnit.SECONDS) }
        catch (_: Exception) { null }

    /**
     * Aborts a connect attempt that failed inside the service. Publishes the reason so
     * the UI can stop waiting for a TUN fd, and only tears the service down if this
     * attempt is still the current one.
     */
    private fun failConnect(gen: Long, reason: String) {
        // Even when a newer attempt already superseded us, our own runtime must go:
        // otherwise it keeps the room and the SOCKS port while the new attempt starts.
        stopOlcrtcRuntime()
        if (connectGen.get() != gen) return
        lastStartError = reason
        val lower = reason.lowercase()
        lastFailureCode = when {
            "timeout" in lower || "не ответил" in lower || "timed out" in lower -> "timeout"
            "permission" in lower || "denied" in lower || "protect" in lower -> "network-permission"
            "unsupported" in lower || "invalid" in lower -> "invalid-profile"
            else -> "engine-error"
        }
        recordConnectionStage("connection-failed")
        getSharedPreferences("redshift_diag_state", Context.MODE_PRIVATE).edit().putString("failure", lastFailureCode).apply()
        debugLogVPN("connect failed: $lastFailureCode")
        disconnectVpn()
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            try { stopForeground(true) } catch (_: Exception) {}
            stopSelf()
        }
    }

    /** Queues a stop for one specific runtime and forgets it. */
    private fun stopOlcrtcRuntimeObject(rt: mobile.Runtime) {
        olcrtcRuntimes.remove(rt)
        queueOlcrtcStop(rt)
    }

    /**
     * Queues a stop on the Go worker thread; used even for not-yet-published runtimes.
     *
     * The old fallback for a refused submit started a *fresh* thread to call into Go, which
     * is exactly the cross-thread situation gomobile crashes on — and dropping the stop
     * leaks 127.0.0.1:8788. OLCRTC_EXEC is process-wide and never shut down, so submit
     * cannot be refused any more and no other thread ever touches the runtime.
     */
    private fun queueOlcrtcStop(rt: mobile.Runtime) {
        try {
            olcrtcExec().submit(Runnable {
                try {
                    if (rt.isRunning()) rt.stop(OLCRTC_STOP_MS)
                    debugLogVPN("olcRTC runtime stopped")
                } catch (e: Exception) {
                    debugLogVPN("olcRTC runtime stop error: ${e.message}")
                }
            })
        } catch (e: Exception) {
            debugLogVPN("olcRTC stop not queued: $e")
        }
    }

    private fun stopOlcrtcRuntime() {
        // Invalidate any start still in flight *before* looking at the field: a start
        // that is waiting for the room must not publish its runtime after we tore down.
        olcrtcGen.incrementAndGet()
        // A plain olcrtcRuntime is normally also in the registry, but keep both in sync
        // so a runtime published by an older code path is still stopped.
        olcrtcRuntime?.let { rt ->
            olcrtcRuntime = null
            if (!olcrtcRuntimes.containsKey(rt)) stopOlcrtcRuntimeObject(rt)
        }
        for (rt in olcrtcRuntimes.keys.toList()) {
            stopOlcrtcRuntimeObject(rt)
        }
        olcrtcRuntime = null
    }

    private fun applySplitTunnel(builder: Builder) {
        if (splitApps.isEmpty()) return
        try {
            if (splitAppsOnly) {
                // "Only these apps go through the VPN": the rest bypass the tunnel.
                splitApps.forEach { pkg ->
                    try {
                        builder.addAllowedApplication(pkg)
                    } catch (e: Exception) {
                        Log.e("RedShiftVPN", "addAllowedApplication($pkg) failed: ${e.message}")
                    }
                }
                // System network packages that selected apps depend on for content
                // delivery (GMS, WebView, media provider). Without them, parts of the
                // app keep bypassing the tunnel and media stops loading.
                SPLIT_ALWAYS_ALLOWED.forEach { pkg ->
                    try {
                        builder.addAllowedApplication(pkg)
                    } catch (_: Exception) {
                    }
                }
                Log.e("RedShiftVPN", "Split tunnel (only): ${splitApps.size} apps allowed")
            } else {
                // "Everything except these apps": the rest bypass the tunnel.
                splitApps.forEach { pkg ->
                    try {
                        builder.addDisallowedApplication(pkg)
                    } catch (e: Exception) {
                        Log.e("RedShiftVPN", "addDisallowedApplication($pkg) failed: ${e.message}")
                    }
                }
                Log.e("RedShiftVPN", "Split tunnel (exclude): ${splitApps.size} apps bypass VPN")
            }
        } catch (e: Exception) {
            Log.e("RedShiftVPN", "split tunnel failed: ${e.message}")
        }
        splitApps = emptyList()
    }

    private fun connectTunOnly(generation: Long, ticket: Long) {

        val builder = Builder()
        builder.setSession("RedShift AWG")
        builder.setMtu(VPN_MTU)

        builder.addAddress("10.8.0.2", 32)
        builder.addRoute("0.0.0.0", 0)

        builder.addDnsServer("8.8.8.8")
        builder.addDnsServer("1.1.1.1")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            builder.setMetered(false)
        }

        // "Only" mode uses addAllowedApplication — Android forbids mixing it with
        // addDisallowedApplication (establish() throws IllegalArgumentException).
        // When only a whitelist is set, our own package is naturally not on it and
        // its sockets stay on the real network, so no explicit exclusion is needed.
        if (!splitAppsOnly) {
            try {
                builder.addDisallowedApplication(packageName)
            } catch (e: Exception) {
                Log.e("RedShiftVPN", "addDisallowedApplication failed: ${e.message}")
            }
        }

        applySplitTunnel(builder)

        val tunFd = builder.establish()
        if (generation != connectGen.get() || activeService !== this) {
            tunFd?.close()
            return
        }
        if (tunFd == null) {
            debugLogVPN("TUN establish failed for AWG mode")
            lastStartError = "TUN establish failed"
            lastFailureCode = "tun-error"
            recordConnectionStage("connection-failed")
            getSharedPreferences("redshift_diag_state", Context.MODE_PRIVATE).edit().putString("failure", lastFailureCode).apply()
            stopSelf()
            return
        }

        if (!slot.publish(this, ticket, tunFd)) return
        recordConnectionStage("tun-ready")
        debugLogVPN("TUN ready")
    }

    private fun disconnectVpn() {
        slot.release(this)
    }
}

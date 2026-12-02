# Changelog

## [Unreleased]

### 0.3.31 (2026-12-03)
- Hysteria2: Salamander obfuscation (`obfs`, `obfs-password`) from the link now reaches the core;
  "Нидерланды · Турбо Обход" could not connect without it.
- Bundled GeoIP databases are refreshed after an app update (they were copied only once).
- The core's panic log (`native_stderr.log`) is excluded from Android backup and device transfer.

### 0.3.30 (2026-12-02)
- Revert the 0.3.28 XHTTP change (Host in the transport "host" option, explicit mode): a user's app
  crashed when connecting to "Нидерланды · Основной" (XHTTP). XHTTP config is back to 0.3.26, where it worked.
- Diagnostics include why the process last exited (Android 11+), the newest Kotlin crash and the
  Go core's panic output (fd 2 now goes to a file); keys and UUIDs are masked.
- Fix speed formatting on Russian-locale phones ("0 0 КБ/с" instead of "0,0").

### 0.3.29 (2026-12-02)
- VPN notification shows live traffic: "↓ download speed · ↑ upload speed · total", refreshed every
  2 s while connected and the screen is on (no updates with the screen off or when unchanged).

### 0.3.28 (2026-12-02)
- Fix: XHTTP servers ("🇺🇸 США · XHTTP") did not connect: the Host was put into the header map,
  which Go's HTTP client ignores, so the bridge IP was sent as Host. It now goes into the XHTTP
  `host` option (= SNI unless the link sets `host`), as xray/Happ do. An explicit `mode=` from the
  link (packet-up / stream-up / stream-one) is passed on; `auto` keeps the core default.
- Includes 0.3.27 (never published separately).

### 0.3.27 (2026-12-01)
- Fix: servers that share a bridge address (same address:port, different SNI — e.g. NL REALITY,
  US XHTTP) were merged into one on import, so new subscription servers never appeared.
  Server identity now includes SNI and transport.
- Servers tab: sections "Subscription" (in the subscription's own order, "⚡ Auto" first as in Happ),
  "Amnezia", "Whitelists", "Other". Sort by ping keeps "⚡ Auto" on top.

### 0.3.26 (2026-11-30)
- Fix: 0.3.25 crashed on start (WorkManager database was stripped by R8). Room 2.7 is pinned again
  and its database constructor is kept explicitly.

### 0.3.25 (2026-11-30)
- Kill switch: the app now supports the system Always-on VPN. With "Block connections without VPN"
  Android drops all traffic while the tunnel is down; when the system starts the VPN the app connects
  to the last selected server. New "Kill switch" row in Settings opens the system VPN screen.
- Smaller APK (~35 MB instead of ~69 MB): removed an unused second copy of the sing-box binary and
  unused libraries (Room, Retrofit, Moshi, Navigation, Material Icons), enabled R8 code and resource shrinking.
- Settings: removed options that did nothing (start on boot, allow LAN, bypass local/LAN stubs);
  "Local port" now shows the real local proxy port (10808).
- Code: package renamed to ru.redpillcloud.redshift (applicationId unchanged, updates install as usual);
  removed the unreachable userspace TCP/IP fallback; single string dictionary; data model split out.

### 0.3.24 (2026-11-26)
- Quick Settings tile: long-pressing the RedPill tile now opens the app's main screen
  instead of the system "App info" page (added a QS_TILE_PREFERENCES handler to MainActivity).

### 0.3.23 (2026-11-21)
- Notification shade controls: the VPN notification has a "Disconnect" button and opens the app on tap.
  After disconnecting from the shade a dismissible "Disconnected · <server>" notification offers
  "Connect" to the same server (in the background when the app state is alive and VPN consent is
  granted, otherwise it opens the app). New `ShadeControls` / `ShadeActionReceiver`.
- Quick Settings tile: connects to the current server in the background without opening the app,
  shows CONNECTING, refreshes on every state change; on Android 14+ the app is opened via
  `startActivityAndCollapse(PendingIntent)` (plain startActivity no longer works there).
- Tests: `ShadeControlsTest`.

### 0.3.22 (2026-11-18)
- Settings: the selected option in segmented controls (routing mode, split tunnelling,
  auto-refresh interval) is now dark text on the mint segment instead of white — it was unreadable.
- One-tap subscription import: `redshift://import/<https subscription url>` (also `?url=`).
  Only https links on redpillcloud.ru are accepted. Used by the "Add to app" page of the bot and cabinet.

### Added
- REST API server (FastAPI) on NL server at `/opt/redpill-bot/api.py`
  - Endpoints: user info, subscription, devices, admin (grant/extend/revoke/reissue)
  - systemd service `redpill-api.service`, port 8000
- `RedPillApiClient.kt` — OkHttp client for the REST API
- `RedShiftState.login(tgId: Int)` — real API auth via Telegram user ID
- `RedShiftState.refreshUserData()` — pull latest subscription data
- Admin dashboard UI (hidden tab, appears when API token is configured in Settings)
  - Stats cards, Grant Access form, user list
- Login screen by Telegram ID in Settings (instead of placeholder token)
- `apiBaseUrl` and `apiAdminToken` state variables for API configuration

### Changed
- `Models.kt` — added `apiClient`, `userInfo`, `loginError`, `isLoadingUser` state
- `Screens.kt`:
  - Updated login form to accept numeric Telegram ID
  - Logged-in section shows username, plan, expiry, device count
  - Bottom bar shows ADMIN tab when `apiAdminToken` is set
- `RedPillApiClient.kt` default base URL changed to HTTP (no HTTPS yet)

### Added
- SOCKS5 proxy config endpoint `GET /api/v1/proxy` in REST API
  - Reads `PROXY_HOST`/`PROXY_PORT` from `.env`, defaults to `216.57.106.89:995`
- `RedPillApiClient.getProxy()` — fetch remote proxy config from API
- `Models.kt` — dynamic proxy host/port resolution on connect with API fallback

### Changed
- API base URL: `http://216.57.106.89:8000` → `https://api.redpillcloud.ru` (HTTPS via Cloudflare)
- nginx `api.redpillcloud.ru` — added `location /api/` proxy to localhost:8000
- `redpill-api.service` — binds to `127.0.0.1:8000` instead of `0.0.0.0:8000`

### Added
- Subscription auto-refresh with WorkManager
  - `SubscriptionRefreshWorker.kt` — фоновый Worker, парсит подписку, кеширует серверы
  - `AutoRefreshScheduler.kt` — планирование периодических обновлений
  - SettingsStore: `auto_refresh`, `refresh_interval_hours`, `cached_servers_json`, etc
  - RedShiftState: загрузка кеша при старте, toggle auto-refresh
  - UI в Settings: switch + выбор интервала (1/3/6/12/24ч) + статус последнего обновления
- `work-runtime-ktx 2.9.1` в зависимости

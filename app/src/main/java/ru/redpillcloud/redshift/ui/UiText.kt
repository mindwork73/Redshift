package ru.redpillcloud.redshift.ui

import java.util.Locale

/**
 * The single string dictionary of the app plus text/formatting helpers.
 *
 * Rules: one string = one key, `snake_case`, `en` + `ru` are mandatory,
 * other languages fall back to `en`.
 */
object UiText {

    private val strings = mapOf(
        "background_power" to mapOf("ru" to "Работа в фоне", "en" to "Background activity"),
        "background_power_hint" to mapOf("ru" to "Если VPN отключается при блокировке экрана", "en" to "If VPN disconnects when the screen locks"),
        "background_power_allowed" to mapOf("ru" to "Экономия заряда не ограничивает RedShift", "en" to "Battery optimization is off for RedShift"),
        "background_power_error" to mapOf("ru" to "Проверьте настройки батареи в Android", "en" to "Check battery settings in Android"),
        "whitelist_servers" to mapOf("en" to "Whitelists", "ru" to "Белые списки"),
        "servers_section_subscription" to mapOf("en" to "Subscription", "ru" to "Подписка"),
        "servers_section_amnezia" to mapOf("en" to "Amnezia", "ru" to "Amnezia"),
        "servers_section_other" to mapOf("en" to "Other", "ru" to "Другие"),
        // ── Navigation (§6) ──
        "nav_home" to mapOf("en" to "Home", "ru" to "Главная"),
        "nav_servers" to mapOf("en" to "Servers", "ru" to "Серверы"),
        "nav_settings" to mapOf("en" to "Settings", "ru" to "Настройки"),
        "nav_profile" to mapOf("en" to "Profile", "ru" to "Профиль"),
        "speed_test" to mapOf("en" to "Speed test", "ru" to "Спидтест"),
        "speed_test_desc" to mapOf("en" to "Measure speed through your VPN", "ru" to "Измерить скорость через VPN"),
        "speed_test_note" to mapOf("en" to "About 10 s per direction, up to 190 MB of data on fast connections. Measured through the VPN via Cloudflare.", "ru" to "Около 10 секунд на каждое направление, на быстром канале до 190 МБ трафика. Замер идёт через VPN до серверов Cloudflare."),
        "unit_mbit" to mapOf("en" to "Mbps", "ru" to "Мбит/с"),
        "speed_test_jitter" to mapOf("en" to "Jitter", "ru" to "Джиттер"),
        "home_quick_pick" to mapOf("en" to "Quick pick", "ru" to "Быстрый выбор"),
        "home_tap_to_connect" to mapOf("en" to "Tap to connect", "ru" to "Нажмите, чтобы подключиться"),
        "home_all_servers" to mapOf("en" to "All servers", "ru" to "Все серверы"),
        "speed_test_connect" to mapOf("en" to "Connect to VPN to run the test", "ru" to "Для проверки подключите VPN"),
        "speed_test_start" to mapOf("en" to "Start test", "ru" to "Начать проверку"),
        "speed_test_stop" to mapOf("en" to "Stop test", "ru" to "Остановить"),
        "speed_test_latency" to mapOf("en" to "Latency", "ru" to "Задержка"),
        "speed_test_download" to mapOf("en" to "Download", "ru" to "Загрузка"),
        "speed_test_upload" to mapOf("en" to "Upload", "ru" to "Отдача"),
        "speed_test_ready" to mapOf("en" to "Ready to test", "ru" to "Готово к проверке"),
        "speed_test_done" to mapOf("en" to "Test complete", "ru" to "Проверка завершена"),
        "speed_test_failed" to mapOf("en" to "Test failed. Check the VPN connection and try again.", "ru" to "Не удалось выполнить тест. Проверьте VPN и повторите попытку."),
        "speed_test_rejected" to mapOf("en" to "The test server rejected the request. Try another server later.", "ru" to "Тестовый сервер отклонил запрос. Попробуйте позже или выберите другой VPN-сервер."),
        "speed_test_stopped" to mapOf("en" to "Test stopped", "ru" to "Тест остановлен"),
        "offers_title" to mapOf("en" to "RedPill Cloud plans", "ru" to "Тарифы RedPill Cloud"),
        "offers_subtitle" to mapOf("en" to "Protection and access on your devices", "ru" to "Защита и доступ на ваших устройствах"),
        "offers_secure" to mapOf("en" to "Encrypted connection", "ru" to "Защищённое соединение"),
        "offers_traffic" to mapOf("en" to "Unlimited traffic", "ru" to "Безлимитный трафик"),
        "offers_device_1" to mapOf("en" to "1 device", "ru" to "1 устройство"),
        "offers_device_3" to mapOf("en" to "Up to 3 devices", "ru" to "До 3 устройств"),
        "offers_device_6" to mapOf("en" to "Up to 6 devices", "ru" to "До 6 устройств"),
        "offers_unavailable" to mapOf("en" to "Prices are unavailable. Open the bot to check current plans.", "ru" to "Не удалось загрузить цены. Посмотрите актуальные тарифы в боте."),
        "offers_anon" to mapOf("en" to "Private", "ru" to "Анонимно"),
        "offers_anon_desc" to mapOf("en" to "Hides your IP from sites and the network", "ru" to "Скрывает ваш IP от сайтов и сети"),
        "offers_fast" to mapOf("en" to "Fast", "ru" to "Быстро"),
        "offers_fast_desc" to mapOf("en" to "Fast Hysteria and REALITY routes", "ru" to "Быстрые маршруты Hysteria и REALITY"),
        "offers_unblock" to mapOf("en" to "Works where others fail", "ru" to "Обход блокировок"),
        "offers_unblock_desc" to mapOf("en" to "Several protocols and bridges, Auto picks a working one", "ru" to "Несколько протоколов и мостов, «Авто» найдёт рабочий"),
        "offers_safe" to mapOf("en" to "Secure", "ru" to "Защищённо"),
        "offers_safe_desc" to mapOf("en" to "Traffic goes through an encrypted tunnel", "ru" to "Трафик идёт по зашифрованному туннелю"),
        "offers_total" to mapOf("en" to "Total", "ru" to "Всего"),
        "offers_per_month" to mapOf("en" to "₽/month", "ru" to "₽/мес"),
        "offers_1m" to mapOf("en" to "1 month", "ru" to "1 месяц"),
        "offers_3m" to mapOf("en" to "3 months", "ru" to "3 месяца"),
        "offers_6m" to mapOf("en" to "6 months", "ru" to "6 месяцев"),
        "offers_12m" to mapOf("en" to "12 months", "ru" to "12 месяцев"),
        "offers_bot" to mapOf("en" to "Get it in the bot", "ru" to "Оформить в боте"),
        "offers_prices" to mapOf("en" to "Current prices · select period", "ru" to "Актуальные цены · выберите срок"),
        "offers_month_short" to mapOf("en" to "mo", "ru" to "мес"),
        "offers_other_periods" to mapOf("en" to "Other periods are available in the bot.", "ru" to "Другие сроки доступны в боте."),

        // ── Brand / common ──
        "app_title" to mapOf("en" to "RedShift", "ru" to "RedShift"),
        "cancel" to mapOf("en" to "Cancel", "ru" to "Отмена"),
        "unit_kbps" to mapOf("en" to "KB/s", "ru" to "КБ/с"),
        "unit_mbps" to mapOf("en" to "MB/s", "ru" to "МБ/с"),
        "unit_mb" to mapOf("en" to "MB", "ru" to "МБ"),
        "unit_gb" to mapOf("en" to "GB", "ru" to "ГБ"),
        "unit_ms" to mapOf("en" to "ms", "ru" to "мс"),
        "cd_back" to mapOf("en" to "Back", "ru" to "Назад"),
        "cd_refresh" to mapOf("en" to "Refresh", "ru" to "Обновить"),
        "cd_ping_all" to mapOf("en" to "Measure latency", "ru" to "Измерить пинг"),
        "servers_search" to mapOf("en" to "Search servers", "ru" to "Поиск серверов"),
        "servers_no_matches" to mapOf("en" to "No servers found", "ru" to "Серверы не найдены"),
        "servers_auto_subtitle" to mapOf("en" to "Keeps a working server, switches only on failure", "ru" to "Держит рабочий сервер, меняет только при сбое"),
        "servers_auto_title" to mapOf("en" to "Auto", "ru" to "Авто"),
        "auto_source" to mapOf("en" to "Choose a source for Auto", "ru" to "Откуда брать серверы для «Авто»"),
        "auto_source_help" to mapOf("en" to "Auto switches within the selected source. The number in brackets is the number of eligible routes.", "ru" to "«Авто» переключается внутри выбранного источника. В скобках указано число подходящих маршрутов."),
        "auto_key" to mapOf("en" to "Imported key", "ru" to "Отдельный ключ"),
        "auto_all" to mapOf("en" to "Allow all subscriptions and keys", "ru" to "Разрешить все подписки и ключи"),
        "auto_global" to mapOf("en" to "All subscriptions and keys", "ru" to "Все подписки и ключи"),
        "vpn_error_auto-source" to mapOf("en" to "Select a new source for Auto in Servers", "ru" to "Выберите источник для «Авто» в разделе «Серверы»"),
        "servers_auto_info" to mapOf("en" to "How Auto works", "ru" to "Как работает «Авто»"),
        "servers_auto_explain" to mapOf(
            "en" to "RedShift Auto checks supported servers in order and keeps the selected route while it works. It switches after repeated failures; reserve servers are used last. Ghostlane is selected separately. Your IP and country may change on a switch.\n\n⚡ Auto in the RedPill subscription is one TCP entry: RedPill chooses a primary or backup exit behind it. If that entry is blocked, it cannot itself switch to Hysteria. RedShift Auto can also use this entry.",
            "ru" to "«Авто» RedShift проверяет совместимые серверы по порядку и сохраняет выбранный маршрут, пока он работает. При повторных сбоях приложение переключается; резервные серверы используются последними. Ghostlane выбирается отдельно. При переключении IP и страна могут измениться.\n\n«⚡ Авто» в подписке RedPill — один вход по TCP: сервер RedPill выбирает за ним основной или запасной выход. Если этот вход заблокирован, сам он не перейдёт на Hysteria. «Авто» RedShift тоже может выбрать этот пункт."
        ),
        "servers_pinging" to mapOf("en" to "Measuring…", "ru" to "Измеряем…"),

        // ── Onboarding (§8.0) ──
        "onboarding_1_title" to mapOf("en" to "Secure internet, always", "ru" to "Безопасный интернет всегда"),
        "onboarding_1_desc" to mapOf(
            "en" to "RedShift encrypts your traffic and hides your real address from the network around you.",
            "ru" to "RedShift шифрует трафик и скрывает ваш настоящий адрес от окружающих сетей."
        ),
        "onboarding_2_title" to mapOf("en" to "Subscription from the Telegram bot", "ru" to "Подписка из Telegram-бота"),
        "onboarding_2_desc" to mapOf(
            "en" to "The bot @redpillcloudbot issues a link. Paste it into RedShift — servers appear automatically.",
            "ru" to "Бот @redpillcloudbot выдаёт ссылку. Вставьте её в RedShift — серверы появятся автоматически."
        ),
        "onboarding_3_title" to mapOf("en" to "Ready to connect", "ru" to "Готово к подключению"),
        "onboarding_3_desc" to mapOf(
            "en" to "Pick a server and press the button. Everything else RedShift does on its own.",
            "ru" to "Выберите сервер и нажмите кнопку. Всё остальное RedShift сделает сам."
        ),
        "onboarding_next" to mapOf("en" to "Next", "ru" to "Далее"),
        "onboarding_start" to mapOf("en" to "Start", "ru" to "Начать"),

        // ── Home (§8.1) ──
        "home_not_protected" to mapOf("en" to "Traffic is not protected", "ru" to "Трафик не защищён"),
        "vpn_connect_failed" to mapOf("en" to "Connection failed", "ru" to "Не удалось подключиться"),
        "subscription_support_code" to mapOf("en" to "Support code", "ru" to "Код для поддержки"),
        "import_timeout" to mapOf("en" to "Subscription server timed out. Check your internet connection and try again.", "ru" to "Сервер подписки не ответил вовремя. Проверьте интернет и попробуйте снова."),
        "import_dns_error" to mapOf("en" to "Could not find the subscription server. Check the address and internet connection.", "ru" to "Не удалось найти сервер подписки. Проверьте адрес и подключение к интернету."),
        "import_tls_error" to mapOf("en" to "Could not securely connect to the subscription server.", "ru" to "Не удалось установить защищённое соединение с сервером подписки."),
        "import_connection_error" to mapOf("en" to "Could not connect to the subscription server. Check your internet connection.", "ru" to "Не удалось подключиться к серверу подписки. Проверьте интернет."),
        "import_network_error" to mapOf("en" to "Could not load the subscription. Check your internet connection and try again.", "ru" to "Не удалось загрузить подписку. Проверьте интернет и попробуйте снова."),
        "vpn_error_invalid-profile" to mapOf("en" to "Check the server profile", "ru" to "Проверьте ссылку сервера"),
        "vpn_error_network-permission" to mapOf("en" to "Network access was denied", "ru" to "Нет доступа к сети"),
        "vpn_error_engine-error" to mapOf("en" to "The VPN engine could not start", "ru" to "Не удалось запустить VPN"),
        "vpn_error_tun-error" to mapOf("en" to "Could not establish the tunnel", "ru" to "Не удалось создать туннель"),
        "no_server_selected" to mapOf("en" to "No server selected", "ru" to "Сервер не выбран"),

        // ── Servers (§8.2) ──
        "server_active" to mapOf("en" to "Active", "ru" to "Активный"),
        "server_selected" to mapOf("en" to "Selected", "ru" to "Выбран"),
        "smart_auto_name" to mapOf("en" to "Auto", "ru" to "Авто"),
        "smart_auto_selected" to mapOf("en" to "RedShift automatic · selected", "ru" to "Автовыбор RedShift · выбран"),
        "smart_auto_desc" to mapOf("en" to "Tests available servers through the tunnel. Ghostlane is selected separately.", "ru" to "Проверяет доступные серверы через туннель. Ghostlane выбирается отдельно."),
        "delete_server" to mapOf("en" to "Delete server", "ru" to "Удалить сервер"),
        "delete_server_confirm" to mapOf(
            "en" to "Remove this server from the list?",
            "ru" to "Удалить этот сервер из списка?"
        ),
        "delete" to mapOf("en" to "Delete", "ru" to "Удалить"),
        "delete_server_hint" to mapOf(
            "en" to "Remove a subscription as a whole, or delete an individual key",
            "ru" to "Подписка удаляется целиком, отдельный ключ — по одному"
        ),
        "delete_subscription" to mapOf("en" to "Remove subscription", "ru" to "Удалить подписку"),
        "delete_subscription_confirm" to mapOf(
            "en" to "This server comes from a subscription. Servers of a subscription are removed together. Remove the whole subscription?",
            "ru" to "Этот сервер из подписки. Серверы подписки удаляются только вместе. Удалить всю подписку?"
        ),
        "restore_hidden_servers" to mapOf(
            "en" to "Restore deleted servers",
            "ru" to "Восстановить удалённые серверы"
        ),
        "empty_servers_desc" to mapOf(
            "en" to "No subscriptions yet. Add a link in Settings.",
            "ru" to "Подписок нет — добавьте ссылку в настройках."
        ),
        "add_subscription" to mapOf("en" to "Add subscription", "ru" to "Добавить подписку"),
        "import_title" to mapOf("en" to "Import subscription", "ru" to "Импорт подписки"),
        "import_hint" to mapOf("en" to "vpn:// link or subscription URL", "ru" to "Ссылка vpn:// или URL подписки"),
        "paste" to mapOf("en" to "Paste", "ru" to "Вставить"),
        "import_action" to mapOf("en" to "Import", "ru" to "Импортировать"),
        "importing" to mapOf("en" to "Importing…", "ru" to "Импорт…"),

        // ── Settings (§8.3) ──
        "subscription_plan" to mapOf("en" to "Plan", "ru" to "Тариф"),
        "subscription_expiry" to mapOf("en" to "Valid until", "ru" to "Действует до"),
        "subscription_url" to mapOf("en" to "Link", "ru" to "Ссылка"),
        "subscription_refresh" to mapOf("en" to "Refresh", "ru" to "Обновить"),
        "refresh_all_subscriptions" to mapOf("en" to "Refresh subscriptions", "ru" to "Обновить подписки"),
        "subscription_refreshing" to mapOf("en" to "Refreshing subscriptions…", "ru" to "Обновляем подписки…"),
        "legacy_link_label" to mapOf("en" to "Old link", "ru" to "Старая ссылка"),
        "legacy_link_help" to mapOf(
            "ru" to "Старая ссылка содержит номер Telegram. В боте откройте «Моя подписка» и добавьте новую ссылку. Проверьте обновление на всех устройствах, затем отключите старую ссылку в боте.",
            "en" to "The old link contains your Telegram ID. Add the new link from My subscription in the bot. Check that every device can refresh before disabling the old link in the bot."
        ),
        "subscription_refresh_success" to mapOf("en" to "Subscription updated.", "ru" to "Подписка обновлена."),
        "subscription_refresh_partial" to mapOf("en" to "Some subscriptions could not be updated. Existing servers were kept.", "ru" to "Не все подписки удалось обновить. Сохранённые серверы остались на месте."),
        "subscription_refresh_failed" to mapOf("en" to "Could not update the subscription. Existing servers were kept; check your internet and try again.", "ru" to "Не удалось обновить подписку. Сохранённые серверы остались на месте; проверьте интернет и попробуйте снова."),
        "subscription_refresh_connected" to mapOf("en" to "Subscription updated. The server list will refresh after disconnecting.", "ru" to "Подписка обновлена. Список серверов обновится после отключения VPN."),
        "subscription_saved_pending" to mapOf("en" to "Link saved. The server list has not loaded yet; check your internet and tap Refresh subscriptions.", "ru" to "Ссылка сохранена. Список серверов пока не загружен: проверьте интернет и нажмите «Обновить подписки»."),
        "done" to mapOf("en" to "Done", "ru" to "Готово"),
        "subscription_remove" to mapOf("en" to "Remove subscription", "ru" to "Удалить подписку"),
        "subscription_remove_confirm" to mapOf(
            "en" to "Remove this subscription and its saved servers? Other subscriptions and their servers will stay.",
            "ru" to "Удалить эту подписку и её сохранённые серверы? Остальные подписки и серверы останутся."
        ),
        "update_download_failed" to mapOf(
            "en" to "Download failed. Check your connection and try again.",
            "ru" to "Не удалось скачать обновление. Проверьте соединение и попробуйте ещё раз."
        ),
        "tunnel_pending" to mapOf("en" to "Checking VPN", "ru" to "Проверка VPN"),
        "tunnel_no_confirmation" to mapOf("en" to "Tunnel up · check failed", "ru" to "Туннель есть · проверка не прошла"),
        "tunnel_checking" to mapOf("en" to "Checking internet through VPN…", "ru" to "Проверяем интернет через VPN…"),
        "tunnel_reachable" to mapOf("en" to "Connection check passed", "ru" to "Проверка подключения пройдена"),
        "tunnel_unconfirmed" to mapOf("en" to "Internet access could not be verified", "ru" to "Не удалось подтвердить доступ в интернет"),
        "no_subscription" to mapOf("en" to "No subscription", "ru" to "Нет подписки"),
        "section_connection" to mapOf("en" to "Connection", "ru" to "Подключение"),
        "auto_reconnect" to mapOf("en" to "Auto reconnect", "ru" to "Автопереподключение"),
        "kill_switch" to mapOf("en" to "Block traffic without VPN", "ru" to "Блокировка без VPN"),
        "kill_switch_hint" to mapOf(
            "en" to "Configure in Android VPN settings",
            "ru" to "Настраивается в Android"
        ),
        "kill_switch_explain" to mapOf("en" to "Android can block internet when the VPN is disconnected. In system VPN settings, open RedShift and enable Always-on VPN and Block connections without VPN. While VPN is unavailable, internet will be blocked.", "ru" to "Android может блокировать интернет, когда VPN отключён. В системных настройках VPN откройте RedShift и включите «Постоянная VPN» и «Блокировать соединения без VPN». Пока VPN недоступен, интернет будет заблокирован."),
        "open_android_settings" to mapOf("en" to "Open Android settings", "ru" to "Открыть настройки Android"),
        "notifications" to mapOf("en" to "Notifications", "ru" to "Уведомления"),
        "section_routing" to mapOf("en" to "Routing", "ru" to "Маршрутизация"),
        "routing_mode" to mapOf("en" to "Mode", "ru" to "Режим"),
        "routing_global" to mapOf("en" to "Global", "ru" to "Глобально"),
        "routing_rule" to mapOf("en" to "Rules", "ru" to "Правила"),
        "routing_direct" to mapOf("en" to "Direct", "ru" to "Напрямую"),
        "bypass_china" to mapOf("en" to "China — direct", "ru" to "Китай — напрямую"),
        "bypass_russia" to mapOf("en" to "Russia — direct", "ru" to "Россия — напрямую"),
        "block_ads" to mapOf("en" to "Block ads", "ru" to "Блокировать рекламу"),
        "routing_hint" to mapOf(
            "en" to "Local networks always go direct so the router and LAN stay reachable. The rule below applies in \"Rules\" mode.",
            "ru" to "Локальная сеть всегда идёт напрямую — роутер и LAN остаются доступны. Правило ниже работает только в режиме «Правила»."
        ),
        "routing_global_desc" to mapOf(
            "en" to "All traffic goes through the VPN.",
            "ru" to "Весь трафик идёт через VPN."
        ),
        "routing_rule_desc" to mapOf(
            "en" to "Traffic is processed by the rules below, then everything else goes through the VPN.",
            "ru" to "Трафик обрабатывается по правилам ниже, всё остальное идёт через VPN."
        ),
        "routing_direct_desc" to mapOf(
            "en" to "Everything goes direct, without the VPN.",
            "ru" to "Весь трафик идёт напрямую, без VPN."
        ),
        "block_ads_desc" to mapOf(
            "en" to "Blocks known ad and tracker domains.",
            "ru" to "Блокирует известные рекламные и трекерные домены."
        ),
        "section_split_tunnel" to mapOf("en" to "Split tunneling", "ru" to "Раздельное туннелирование"),
        "split_tunnel" to mapOf("en" to "Split tunneling", "ru" to "Раздельное туннелирование"),
        "split_tunnel_desc" to mapOf(
            "en" to "Route only selected apps or sites through the VPN",
            "ru" to "Пропускать через VPN только выбранные приложения или сайты"
        ),
        "split_by_apps" to mapOf("en" to "Apps", "ru" to "Приложения"),
        "split_by_domains" to mapOf("en" to "Sites", "ru" to "Сайты"),
        "split_only_selected" to mapOf("en" to "Selected go via VPN", "ru" to "Выбранные — через VPN"),
        "split_exclude_selected" to mapOf("en" to "Everything else via VPN", "ru" to "Всё остальное — через VPN"),
        "split_only_selected_desc" to mapOf(
            "en" to "The selected apps/sites use the VPN, everything else connects directly.",
            "ru" to "Выбранные приложения и сайты идут через VPN, всё остальное — напрямую."
        ),
        "split_exclude_selected_desc" to mapOf(
            "en" to "The selected apps/sites connect directly, everything else uses the VPN.",
            "ru" to "Выбранные приложения и сайты идут напрямую, всё остальное — через VPN."
        ),
        "split_selected_count" to mapOf("en" to "Selected: %1\$d", "ru" to "Выбрано: %1\$d"),
        "split_apps_title" to mapOf("en" to "Select apps", "ru" to "Выберите приложения"),
        "split_domains_title" to mapOf("en" to "Selected sites", "ru" to "Выбранные сайты"),
        "split_empty" to mapOf("en" to "Nothing selected", "ru" to "Ничего не выбрано"),
        "split_add_domain" to mapOf("en" to "Add site", "ru" to "Добавить сайт"),
        "split_domain_hint" to mapOf("en" to "example.com or *.com", "ru" to "example.com или *.com"),
        "search_apps" to mapOf("en" to "Search apps", "ru" to "Поиск приложений"),
        "split_apps_select_all" to mapOf("en" to "Select all", "ru" to "Выбрать все"),
        "split_apps_clear" to mapOf("en" to "Clear", "ru" to "Сбросить"),
        "section_auto_refresh" to mapOf("en" to "Auto refresh", "ru" to "Автообновление"),
        "auto_refresh" to mapOf("en" to "Auto refresh subscriptions", "ru" to "Автообновление подписок"),
        "refresh_interval" to mapOf("en" to "Interval", "ru" to "Интервал"),
        "every_n_hours" to mapOf("en" to "Every %1\$d h", "ru" to "Каждые %1\$d ч"),
        "section_data" to mapOf("en" to "Data", "ru" to "Данные"),
        "reset_cache" to mapOf("en" to "Reset cache", "ru" to "Сбросить кэш"),
        "reset_cache_confirm" to mapOf(
            "en" to "Clear the cached servers and subscriptions?",
            "ru" to "Очистить кэш серверов и подписок?"
        ),
        "cached_servers" to mapOf("en" to "Cached servers", "ru" to "Серверов в кэше"),
        "last_refresh" to mapOf("en" to "Last refresh", "ru" to "Последнее обновление"),
        "never" to mapOf("en" to "Never", "ru" to "Никогда"),
        "section_about" to mapOf("en" to "About", "ru" to "О приложении"),
        "version" to mapOf("en" to "Version", "ru" to "Версия"),
        "share_log_hint" to mapOf(
            "en" to "Tap to share the log",
            "ru" to "Нажмите, чтобы отправить лог"
        ),
        "send_report" to mapOf("en" to "Review support report", "ru" to "Посмотреть отчёт для поддержки"),
        "send_report_hint" to mapOf(
            "en" to "Review the device and connection summary before sending",
            "ru" to "Проверьте сводку об устройстве и соединении перед отправкой"
        ),
        "report_preview" to mapOf("en" to "Report preview", "ru" to "Содержание отчёта"),
        "report_send" to mapOf("en" to "Send to support", "ru" to "Отправить в поддержку"),
        "report_share" to mapOf("en" to "Share file", "ru" to "Поделиться файлом"),
        "report_wait" to mapOf("en" to "Preparing…", "ru" to "Готовим отчёт…"),
        "report_error" to mapOf("en" to "Could not prepare report", "ru" to "Не удалось подготовить отчёт"),
        "report_privacy" to mapOf(
            "en" to "Only the text below will be sent to RedShift support. The server sees your network address. No subscription token is attached.",
            "ru" to "В поддержку RedShift уйдёт текст ниже. Сервер увидит сетевой адрес подключения. Токен подписки не передаётся."
        ),
        "send_report_sending" to mapOf("en" to "Sending…", "ru" to "Отправляем…"),
        "send_report_sent" to mapOf(
            "en" to "Report #{id} received. Tell support this number",
            "ru" to "Отчёт №{id} принят сервером. Сообщите номер поддержке"
        ),
        "send_report_too_many" to mapOf(
            "en" to "Too many reports, try again in an hour",
            "ru" to "Слишком много отчётов, попробуйте через час"
        ),
        "send_report_failed" to mapOf(
            "en" to "Delivery unconfirmed. Tap to review again",
            "ru" to "Доставка не подтверждена. Нажмите для повторного просмотра"
        ),
        "share_log" to mapOf(
            "en" to "Send logs",
            "ru" to "Отправить логи"
        ),
        "local_port" to mapOf("en" to "Local port", "ru" to "Локальный порт"),
        "support" to mapOf("en" to "Support", "ru" to "Поддержка"),

        // ── Profile (§8.4) ──
        "profile_title" to mapOf("en" to "Profile", "ru" to "Профиль"),
        "telegram_id" to mapOf("en" to "Telegram ID", "ru" to "Telegram ID"),
        "username" to mapOf("en" to "Username", "ru" to "Имя пользователя"),
        "not_signed_in" to mapOf("en" to "Not signed in", "ru" to "Не авторизован"),
        "signed_in" to mapOf("en" to "Signed in", "ru" to "Авторизован"),
        "logout" to mapOf("en" to "Log out", "ru" to "Выйти"),
        "logout_confirm" to mapOf("en" to "Log out of RedShift?", "ru" to "Выйти из RedShift?"),
        "support_bot" to mapOf("en" to "Support bot", "ru" to "Бот поддержки"),
        "device_count" to mapOf("en" to "%1\$d of %2\$d", "ru" to "%1\$d из %2\$d"),
        "auto_select_best" to mapOf("en" to "Preselect by latency", "ru" to "Предварительный выбор по пингу"),
        "auto_select_best_desc" to mapOf(
            "en" to "Select after measuring latency. For traffic-based switching, use RedShift auto-select in Servers.",
            "ru" to "Выбирать после замера пинга. Для переключения по проверке трафика используйте автовыбор RedShift в списке серверов."
        ),
        "cd_sort_by_ping" to mapOf("en" to "Sort by ping", "ru" to "По пингу"),

        // ── Migrated from the legacy Trans table (full translations kept) ──
        "add_server_btn" to mapOf(
            "en" to "Add Server", "ru" to "Добавить сервер", "zh-CN" to "添加服务器", "zh-TW" to "新增伺服器", "fa" to "افزودن سرور",
            "es" to "Añadir servidor", "fr" to "Ajouter serveur", "de" to "Server hinzufügen", "ja" to "サーバーを追加", "ko" to "서버 추가",
            "ar" to "إضافة خادم", "tr" to "Sunucu Ekle", "vi" to "Thêm máy chủ", "id" to "Tambah Server", "hi" to "सर्वर जोड़ें",
            "pt-BR" to "Adicionar Servidor", "it" to "Aggiungi server", "uk" to "Додати сервер", "kk" to "Серверді қосу", "he" to "הוסף שרת"
        ),
        "all_servers" to mapOf(
            "en" to "Available servers",
            "ru" to "Доступные серверы",
            "zh-CN" to "可用服务器",
            "zh-TW" to "可用伺服器",
            "fa" to "سرورهای در دسترس",
            "es" to "Servidores disponibles",
            "fr" to "Serveurs disponibles",
            "de" to "Verfügbare Server",
            "ja" to "利用可能なサーバー",
            "ko" to "사용 가능한 서버",
            "ar" to "الخوادم المتاحة",
            "tr" to "Mevcut Sunucular",
            "vi" to "Máy chủ khả dụng",
            "id" to "Server Tersedia",
            "hi" to "उपलब्ध सर्वर",
            "pt-BR" to "Servidores disponíveis",
            "it" to "Server disponibili",
            "uk" to "Доступні сервери",
            "kk" to "Қолжетімді серверлер",
            "he" to "שרתים זמינים"
        ),
        "check_updates" to mapOf(
            "en" to "Check for Updates", "ru" to "Проверить обновления", "zh-CN" to "检查更新", "zh-TW" to "檢查更新", "fa" to "بررسی برای بروزرسانی",
            "es" to "Buscar actualizaciones", "fr" to "Vérifier les mises à jour", "de" to "Nach Updates suchen", "ja" to "アップデートを確認", "ko" to "업데이트 확인",
            "ar" to "التحقق من التحديثات", "tr" to "Güncellemeleri Denetle", "vi" to "Kiểm tra cập nhật", "id" to "Periksa Pembaruan", "hi" to "अपडेट की जाँच करें",
            "pt-BR" to "Verificar Atualizações", "it" to "Controlla aggiornamenti", "uk" to "Перевірити оновлення", "kk" to "Жаңартуларды тексеру", "he" to "בדוק עדכונים"
        ),
        "checking_updates" to mapOf(
            "en" to "Checking…", "ru" to "Проверка…", "zh-CN" to "检查中…", "zh-TW" to "檢查中…", "fa" to "در حال بررسی…",
            "es" to "Comprobando…", "fr" to "Vérification…", "de" to "Prüfe…", "ja" to "確認中…", "ko" to "확인 중…",
            "ar" to "جارٍ التحقق…", "tr" to "Denetleniyor…", "vi" to "Đang kiểm tra…", "id" to "Memeriksa…", "hi" to "जाँच हो रही है…",
            "pt-BR" to "Verificando…", "it" to "Controllo…", "uk" to "Перевірка…", "kk" to "Тексеру…", "he" to "בודק…"
        ),
        "connect" to mapOf(
            "en" to "Connect",
            "ru" to "Подключиться",
            "zh-CN" to "连接",
            "zh-TW" to "連線",
            "fa" to "اتصال",
            "es" to "Conectar",
            "fr" to "Connecter",
            "de" to "Verbinden",
            "ja" to "接続",
            "ko" to "연결",
            "ar" to "اتصال",
            "tr" to "Bağlan",
            "vi" to "Kết nối",
            "id" to "Hubungkan",
            "hi" to "कनेक्ट करें",
            "pt-BR" to "Conectar",
            "it" to "Connetti",
            "uk" to "Підключитися",
            "kk" to "Қосылу",
            "he" to "התחבר"
        ),
        "connected" to mapOf(
            "en" to "Connected",
            "ru" to "Подключено",
            "zh-CN" to "已连接",
            "zh-TW" to "已連線",
            "fa" to "متصل شد",
            "es" to "Conectado",
            "fr" to "Connecté",
            "de" to "Verbunden",
            "ja" to "接続済み",
            "ko" to "연결됨",
            "ar" to "متصل",
            "tr" to "Bağlandı",
            "vi" to "Đã kết nối",
            "id" to "Terhubung",
            "hi" to "कनेक्टेड",
            "pt-BR" to "Conectado",
            "it" to "Connesso",
            "uk" to "Підключено",
            "kk" to "Қосылды",
            "he" to "מחובר"
        ),
        "connecting" to mapOf(
            "en" to "Connecting...",
            "ru" to "Подключение...",
            "zh-CN" to "正在连接...",
            "zh-TW" to "正在連線...",
            "fa" to "در حال اتصال...",
            "es" to "Conectando...",
            "fr" to "Connexion...",
            "de" to "Verbinden...",
            "ja" to "接続中...",
            "ko" to "연결 중...",
            "ar" to "جاري الاتصال...",
            "tr" to "Bağlanıyor...",
            "vi" to "Đang kết nối...",
            "id" to "Menghubungkan...",
            "hi" to "कनेक्ट किया जा रहा है...",
            "pt-BR" to "Conectando...",
            "it" to "Connessione...",
            "uk" to "Підключення...",
            "kk" to "Қосылуда...",
            "he" to "מתחבר..."
        ),
        "devices" to mapOf(
            "en" to "Devices", "ru" to "Устройства", "zh-CN" to "设备", "zh-TW" to "設備", "fa" to "دستگاه‌ها",
            "es" to "Dispositivos", "fr" to "Appareils", "de" to "Geräte", "ja" to "デバイス", "ko" to "기기",
            "ar" to "الأجهزة", "tr" to "Cihazlar", "vi" to "Thiết bị", "id" to "Perangkat", "hi" to "डिवाइस",
            "pt-BR" to "Dispositivos", "it" to "Dispositivi", "uk" to "Пристрої", "kk" to "Құрылғылар", "he" to "מכשירים"
        ),
        "disconnect" to mapOf(
            "en" to "Disconnect",
            "ru" to "Отключиться",
            "zh-CN" to "断开",
            "zh-TW" to "斷開",
            "fa" to "قطع اتصال",
            "es" to "Desconectar",
            "fr" to "Déconnecter",
            "de" to "Trennen",
            "ja" to "切断",
            "ko" to "연결 끊기",
            "ar" to "قطع الاتصال",
            "tr" to "Bağlantıyı Kes",
            "vi" to "Ngắt kết nối",
            "id" to "Putuskan",
            "hi" to "डिस्कनेक्ट करें",
            "pt-BR" to "Desconectar",
            "it" to "Disconnetti",
            "uk" to "Відключитися",
            "kk" to "Ажырату",
            "he" to "התנתק"
        ),
        "disconnected" to mapOf(
            "en" to "Disconnected",
            "ru" to "Отключено",
            "zh-CN" to "已断开",
            "zh-TW" to "已斷開",
            "fa" to "قطع شده",
            "es" to "Desconectado",
            "fr" to "Déconnecté",
            "de" to "Getrennt",
            "ja" to "未接続",
            "ko" to "연결 끊김",
            "ar" to "غير متصل",
            "tr" to "Bağlantı Kesildi",
            "vi" to "Đã ngắt kết nối",
            "id" to "Terputus",
            "hi" to "डिस्कनेक्ट किया गया",
            "pt-BR" to "Desconectado",
            "it" to "Disconnesso",
            "uk" to "Відключено",
            "kk" to "Ажыратылған",
            "he" to "מנותק"
        ),
        "download" to mapOf(
            "en" to "Download", "ru" to "Загрузка", "zh-CN" to "下载", "zh-TW" to "下載", "fa" to "دانلود",
            "es" to "Descarga", "fr" to "Téléchargement", "de" to "Download", "ja" to "ダウンロード", "ko" to "다운로드",
            "ar" to "تنزيل", "tr" to "İndirme", "vi" to "Tải xuống", "id" to "Unduh", "hi" to "डाउनलोड",
            "pt-BR" to "Download", "it" to "Download", "uk" to "Завантаження", "kk" to "Жүктеу", "he" to "הורדה"
        ),
        "empty_servers" to mapOf(
            "en" to "Add your first server to awaken",
            "ru" to "Добавьте первый сервер для пробуждения",
            "zh-CN" to "添加您的第一个服务器以觉醒",
            "zh-TW" to "新增您的第一個伺服器以覺醒",
            "fa" to "برای بیدار شدن اولین سرور خود را اضافه کنید",
            "es" to "Añade tu primer servidor para despertar",
            "fr" to "Ajoutez votre premier serveur pour vous réveiller",
            "de" to "Füge deinen ersten Server hinzu, um aufzuwachen",
            "ja" to "目覚めるために最初のサーバーを追加してください",
            "ko" to "깨어나기 위해 첫 번째 서버를 추가하세요",
            "ar" to "أضف خادمك الأول للاستيقاظ",
            "tr" to "Uyanmak için ilk sunucunu ekle",
            "vi" to "Thêm máy chủ đầu tiên để thức tỉnh",
            "id" to "Tambahkan server pertama untuk bangkit",
            "hi" to "जागने के लिए अपना पहला सर्वर जोड़ें",
            "pt-BR" to "Adicione seu primeiro servidor para acordar",
            "it" to "Aggiungi il tuo primo server per svegliarti",
            "uk" to "Додайте перший сервер для пробудження",
            "kk" to "Ояну үшін бірінші серверді қосыңыз",
            "he" to "הוסף את השרת הראשון שלך כדי להתעורר"
        ),
        "language" to mapOf(
            "en" to "App Language", "ru" to "Язык приложения", "zh-CN" to "应用语言", "zh-TW" to "應用語言", "fa" to "زبان برنامه",
            "es" to "Idioma de la app", "fr" to "Langue de l'application", "de" to "App-Sprache", "ja" to "アプリの言語", "ko" to "앱 언어",
            "ar" to "لغة التطبيق", "tr" to "Uygulama Dili", "vi" to "Ngôn ngữ ứng dụng", "id" to "Bahasa Aplikasi", "hi" to "ऐप की भाषा",
            "pt-BR" to "Idioma do App", "it" to "Lingua dell'app", "uk" to "Мова програми", "kk" to "Қосымша тілі", "he" to "שפת האפליקציה"
        ),
        "ping" to mapOf(
            "en" to "Ping",
            "ru" to "Пинг",
            "zh-CN" to "延迟",
            "zh-TW" to "延遲",
            "fa" to "پینگ",
            "es" to "Ping",
            "fr" to "Ping",
            "de" to "Ping",
            "ja" to "Ping",
            "ko" to "핑",
            "ar" to "بينغ",
            "tr" to "Ping",
            "vi" to "Ping",
            "id" to "Ping",
            "hi" to "पिंग",
            "pt-BR" to "Ping",
            "it" to "Ping",
            "uk" to "Пінг",
            "kk" to "Пинг",
            "he" to "פינג"
        ),
        "powered_by" to mapOf(
            "en" to "Powered by RedPill Cloud",
            "ru" to "Работает на RedPill Cloud",
            "zh-CN" to "由 RedPill Cloud 提供支持",
            "zh-TW" to "由 RedPill Cloud 提供支持",
            "fa" to "قدرت گرفته از RedPill Cloud",
            "es" to "Desarrollado por RedPill Cloud",
            "fr" to "Propulsé par RedPill Cloud",
            "de" to "Powered by RedPill Cloud",
            "ja" to "Powered by RedPill Cloud",
            "ko" to "Powered by RedPill Cloud",
            "ar" to "بدعم من RedPill Cloud",
            "tr" to "RedPill Cloud Tarafından Desteklenmektedir",
            "vi" to "Được cung cấp bởi RedPill Cloud",
            "id" to "Didukung oleh RedPill Cloud",
            "hi" to "RedPill Cloud द्वारा संचालित",
            "pt-BR" to "Distribuído por RedPill Cloud",
            "it" to "Sviluppato da RedPill Cloud",
            "uk" to "Працює на RedPill Cloud",
            "kk" to "RedPill Cloud негізінде жасалған",
            "he" to "מופעל על ידי RedPill Cloud"
        ),
        "subscription" to mapOf(
            "en" to "Subscription", "ru" to "Подписка", "zh-CN" to "订阅", "zh-TW" to "訂閱", "fa" to "اشتراک",
            "es" to "Suscripción", "fr" to "Abonnement", "de" to "Abonnement", "ja" to "サブスクリプション", "ko" to "구독",
            "ar" to "اشتراك", "tr" to "Abonelik", "vi" to "Đăng ký", "id" to "Langganan", "hi" to "सदस्यता",
            "pt-BR" to "Assinatura", "it" to "Abbonamento", "uk" to "Підписка", "kk" to "Жазылым", "he" to "מנוי"
        ),
        "up_to_date" to mapOf(
            "en" to "You're up to date", "ru" to "У вас последняя версия", "zh-CN" to "已是最新版本", "zh-TW" to "已是最新版本", "fa" to "نسخهی شما بهروز است",
            "es" to "Estás al día", "fr" to "Vous êtes à jour", "de" to "Du bist auf dem neuesten Stand", "ja" to "最新版です", "ko" to "최신 버전입니다",
            "ar" to "أنت على أحدث إصدار", "tr" to "Sürümün güncel", "vi" to "Bạn đang dùng bản mới nhất", "id" to "Versi Anda sudah terbaru", "hi" to "आप नवीनतम संस्करण पर हैं",
            "pt-BR" to "Você está atualizado", "it" to "Sei aggiornato", "uk" to "У вас остання версія", "kk" to "Сізде соңғы нұсқа", "he" to "הגרסה שלך מעודכנת"
        ),
        "update_available" to mapOf(
            "en" to "Update Available", "ru" to "Доступно обновление", "zh-CN" to "有可用更新", "zh-TW" to "有可用更新", "fa" to "بهروزرسانی موجود است",
            "es" to "Actualización disponible", "fr" to "Mise à jour disponible", "de" to "Update verfügbar", "ja" to "更新があります", "ko" to "업데이트 사용 가능",
            "ar" to "يتوفر تحديث", "tr" to "Güncelleme Mevcut", "vi" to "Có bản cập nhật", "id" to "Pembaruan Tersedia", "hi" to "अपडेट उपलब्ध है",
            "pt-BR" to "Atualização Disponível", "it" to "Aggiornamento disponibile", "uk" to "Доступне оновлення", "kk" to "Жаңарту бар", "he" to "עדכון זמין"
        ),
        "update_check_failed" to mapOf(
            "en" to "Couldn't check for updates", "ru" to "Не удалось проверить обновления"
        ),
        "update_verify" to mapOf("ru" to "Проверяем файл…", "en" to "Verifying file…"),
        "update_install" to mapOf("ru" to "Установить", "en" to "Install"),
        "update_ready" to mapOf("ru" to "Обновление скачано и проверено", "en" to "Update downloaded and verified"),
        "update_permission" to mapOf("ru" to "Разрешите RedShift устанавливать приложения и вернитесь сюда. Файл уже скачан.", "en" to "Allow RedShift to install apps, then return here. Your download is ready."),
        "update_permission_button" to mapOf("ru" to "Дать разрешение", "en" to "Allow installation"),
        "update_install_failed" to mapOf("ru" to "Не удалось открыть установщик. Файл сохранён.", "en" to "Could not open the installer. Your download is saved."),
        "update_downloading" to mapOf(
            "en" to "Downloading…", "ru" to "Загрузка…", "zh-CN" to "下载中…", "zh-TW" to "下載中…", "fa" to "در حال دانلود…",
            "es" to "Descargando…", "fr" to "Téléchargement…", "de" to "Lädt…", "ja" to "ダウンロード中…", "ko" to "다운로드 중…",
            "ar" to "جارٍ التنزيل…", "tr" to "İndiriliyor…", "vi" to "Đang tải…", "id" to "Mengunduh…", "hi" to "डाउनलोड हो रहा है…",
            "pt-BR" to "Baixando…", "it" to "Download…", "uk" to "Завантаження…", "kk" to "Жүктелуде…", "he" to "מוריד…"
        ),
        "update_now" to mapOf(
            "en" to "Update", "ru" to "Обновить", "zh-CN" to "更新", "zh-TW" to "更新", "fa" to "بهروزرسانی",
            "es" to "Actualizar", "fr" to "Mettre à jour", "de" to "Aktualisieren", "ja" to "更新", "ko" to "업데이트",
            "ar" to "تحديث", "tr" to "Güncelle", "vi" to "Cập nhật", "id" to "Perbarui", "hi" to "अपडेट करें",
            "pt-BR" to "Atualizar", "it" to "Aggiorna", "uk" to "Оновити", "kk" to "Жаңарту", "he" to "עדכן"
        ),
        "upload" to mapOf(
            "en" to "Upload", "ru" to "Отдача", "zh-CN" to "上传", "zh-TW" to "上傳", "fa" to "آپلود",
            "es" to "Subida", "fr" to "Téléversement", "de" to "Upload", "ja" to "アップロード", "ko" to "업로드",
            "ar" to "رفع", "tr" to "Yükleme", "vi" to "Tải lên", "id" to "Unggah", "hi" to "अपलोड",
            "pt-BR" to "Upload", "it" to "Upload", "uk" to "Віддача", "kk" to "Жіберу", "he" to "העלאה"
        )
    )

    /** Keys known to this dictionary — used by the debug self-check. */
    val keys: Set<String> get() = strings.keys

    /**
     * Resolves [key] for the current language, falling back to English, then to the key itself.
     * Reads [LocalizationState.currentLanguage], so composables recompose on language change.
     */
    fun get(key: String): String {
        val entry = strings[key] ?: return key
        return entry[LocalizationState.currentLanguage.code] ?: entry["en"] ?: key
    }

    /** [get] with `String.format` arguments. */
    fun format(key: String, vararg args: Any?): String {
        return String.format(Locale.US, get(key), *args)
    }
}

/** Convenience alias — every visible string in the new UI goes through this. */
fun t(key: String): String = UiText.get(key)

/** Neutral placeholder for "no value" (REDESIGN.md §4: never a fake number). */
const val DASH = "—"

/** `HH:MM:SS` above one hour, otherwise `MM:SS` (REDESIGN.md §8.1). */
fun formatDuration(totalSeconds: Long): String {
    val safe = if (totalSeconds < 0) 0L else totalSeconds
    val hours = safe / 3600
    val minutes = (safe % 3600) / 60
    val seconds = safe % 60
    return if (hours > 0) {
        String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

/**
 * `downloadSpeed` / `uploadSpeed` are kilobytes per second (§3.1).
 * [LocalizationState.formatSpeed] provides the locale-aware number; the unit is localised too.
 */
fun formatSpeedLabel(kiloBytesPerSecond: Double): String {
    val value = if (kiloBytesPerSecond < 0.0) 0.0 else kiloBytesPerSecond
    return if (value >= 1024.0) {
        "${LocalizationState.formatSpeed(value / 1024.0)} ${t("unit_mbps")}"
    } else {
        "${LocalizationState.formatSpeed(value)} ${t("unit_kbps")}"
    }
}

/** `totalDataUsedMb` → whole MB, whole GB above 1024 MB (§8.1). */
fun formatTraffic(megaBytes: Double): String {
    val value = if (megaBytes < 0.0) 0.0 else megaBytes
    return if (value >= 1024.0) {
        "${formatTrafficInt(value / 1024.0)} ${t("unit_gb")}"
    } else {
        "${formatTrafficInt(value)} ${t("unit_mb")}"
    }
}

/** Locale-aware whole number (no decimal places) — used for traffic figures. */
fun formatTrafficInt(value: Double): String {
    return try {
        java.text.DecimalFormat("#,##0").format(value)
    } catch (_: Exception) {
        value.toLong().toString()
    }
}

/** Latency: 0 means "not measured yet" → dash, never a fake number (§4). */
fun formatPing(latencyMs: Int): String {
    if (latencyMs <= 0) return DASH
    return "$latencyMs ${t("unit_ms")}"
}

/**
 * A tariff counts as premium only when the real subscription says so (§4).
 * There is deliberately no "premium by server order" heuristic.
 */
fun isPremiumPlan(plan: String?): Boolean {
    val value = plan?.trim().orEmpty()
    if (value.isEmpty()) return false
    val lowered = value.lowercase(Locale.US)
    return lowered.contains("premium") || lowered.contains("redpill premium")
}

/** Non-empty value or a dash — for ids, names, dates we may not have yet (§4). */
fun valueOrDash(value: String?): String {
    val trimmed = value?.trim().orEmpty()
    return if (trimmed.isEmpty()) DASH else trimmed
}

/** Only show the origin host. Even a short path may be a reusable account link. */
fun shortenUrl(url: String, maxLength: Int = 42): String {
    val trimmed = url.trim()
    if (trimmed.isEmpty() || maxLength < 2) return DASH
    val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return "…"
    if (uri.scheme?.lowercase() !in setOf("https", "http")) return "…"
    val host = uri.host ?: return "…"
    val display = host + (if (uri.port > 0) ":${uri.port}" else "") + "/…"
    return if (display.length <= maxLength) display else display.take(maxLength - 1) + "…"
}

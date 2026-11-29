package ru.redpillcloud.redshift.model

/** Lifecycle of the VPN tunnel as the UI sees it. */
enum class ConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED
}

/** Result of the post-connect reachability probe. */
enum class ConnectivityStatus { NOT_CHECKED, CHECKING, REACHABLE, UNCONFIRMED }

/** How traffic is routed through the tunnel. */
enum class RoutingMode {
    GLOBAL,
    RULE,
    DIRECT
}

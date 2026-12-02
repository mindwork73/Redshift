package ru.redpillcloud.redshift.model

/**
 * One VPN endpoint as imported from a subscription or added by hand.
 * The `sub*` fields carry protocol-specific parameters (VLESS/Reality, AmneziaWG, olcRTC …).
 */
data class Server(
    val id: String,
    val flag: String,
    val name: String,
    val protocol: String,
    val address: String,
    val port: Int,
    val latency: Int = 0,
    val usedTraffic: Double = 0.0,
    val totalTraffic: Double = 0.0,
    val isCustom: Boolean = false,
    val subUuid: String = "",
    val subPassword: String = "",
    val subFlow: String = "",
    val subEncryption: String = "none",
    val subNetwork: String = "tcp",
    val subTls: Boolean = false,
    val subSni: String = "",
    val subPublicKey: String = "",
    val subShortId: String = "",
    val subFingerprint: String = "chrome",
    val subscriptionUrl: String = "",
    val subPrivateKey: String = "",
    val subPresharedKey: String = "",
    val subServerPublicKey: String = "",
    val subLocalAddress: String = "",
    val subMtu: Int = 1420,
    val subAwgParams: String = "",
    val subDns: String = "",
    val subPath: String = "",
    val subHost: String = "",
    val subExtra: String = "",
    val subAlpn: String = "",
    val subObfs: String = "",
    val subObfsPassword: String = ""
)

package net.samnet.core

/**
 * A parsed proxy endpoint. One Node is built from one share link (or imported file).
 * Fields that a protocol does not use stay empty.
 */
data class Node(
    val protocol: Proto,
    val name: String,
    val server: String,
    val port: Int,
    // identity
    val uuid: String = "",          // vless / vmess / tuic uuid
    val password: String = "",      // trojan / ss / hysteria2 / tuic / anytls / ssh / socks / http
    val username: String = "",      // socks / http / ssh
    val method: String = "",        // shadowsocks cipher
    val alterId: Int = 0,
    val vmessSecurity: String = "auto",
    val flow: String = "",
    val encryption: String = "none", // vless encryption
    // transport
    val network: String = "tcp",    // tcp, ws, grpc, xhttp, httpupgrade, h2, kcp, quic
    val headerType: String = "",    // tcp http obfs
    val host: String = "",
    val path: String = "",
    val serviceName: String = "",
    val grpcMode: String = "",
    val xhttpMode: String = "",
    val extra: String = "",         // xhttp extra json
    // security
    val security: String = "none",  // none, tls, reality
    val sni: String = "",
    val alpn: String = "",
    val fingerprint: String = "",
    val allowInsecure: Boolean = false,
    val publicKey: String = "",     // reality pbk / wireguard peer key
    val shortId: String = "",
    val spiderX: String = "",
    val pqv: String = "",           // reality mldsa65 verify
    val echConfig: String = "",
    // hysteria2 / tuic
    val obfs: String = "",
    val obfsPassword: String = "",
    val ports: String = "",         // port hopping range, e.g. 20000-30000
    val upMbps: Int = 0,
    val downMbps: Int = 0,
    val congestion: String = "",
    val udpRelayMode: String = "",
    // shadowsocks plugin
    val plugin: String = "",
    val pluginOpts: String = "",
    // wireguard
    val privateKey: String = "",
    val preSharedKey: String = "",
    val localAddress: List<String> = emptyList(),
    val reserved: List<Int> = emptyList(),
    val mtu: Int = 1280,
    // shadowtls (over shadowsocks)
    val shadowTlsVersion: Int = 0,
    val shadowTlsPassword: String = "",
    // raw payloads for file based engines
    val rawConfig: String = "",     // openvpn profile text / full xray json
) {
    /** Which core is able to run this node. */
    val engine: CoreEngine get() = protocol.engine

    /** A stable key used for de-duplication. */
    val key: String
        get() = listOf(protocol.name, server.lowercase(), port, uuid.ifEmpty { password }, network, path, host, sni, publicKey)
            .joinToString("|")
}

enum class CoreEngine { XRAY, SINGBOX, SIDECAR }

enum class Proto(val scheme: String, val label: String, val engine: CoreEngine) {
    VLESS("vless", "VLESS", CoreEngine.XRAY),
    VMESS("vmess", "VMess", CoreEngine.XRAY),
    TROJAN("trojan", "Trojan", CoreEngine.XRAY),
    SHADOWSOCKS("ss", "Shadowsocks", CoreEngine.XRAY),
    HYSTERIA2("hysteria2", "Hysteria2", CoreEngine.XRAY),
    WIREGUARD("wireguard", "WireGuard", CoreEngine.XRAY),
    SOCKS("socks", "SOCKS", CoreEngine.XRAY),
    HTTP("http", "HTTP", CoreEngine.XRAY),
    TUIC("tuic", "TUIC", CoreEngine.SINGBOX),
    ANYTLS("anytls", "AnyTLS", CoreEngine.SINGBOX),
    HYSTERIA("hysteria", "Hysteria", CoreEngine.SINGBOX),
    SSH("ssh", "SSH", CoreEngine.SINGBOX),
    OPENVPN("openvpn", "OpenVPN", CoreEngine.SINGBOX),
    XRAY_JSON("xrayjson", "Xray JSON", CoreEngine.XRAY),
    NAIVE("naive", "NaiveProxy", CoreEngine.SINGBOX),
    SINGBOX_JSON("singbox", "sing-box JSON", CoreEngine.SINGBOX),
    AMNEZIAWG("awg", "AmneziaWG", CoreEngine.SIDECAR),
    DNSTT("dnstt", "DNSTT", CoreEngine.SIDECAR),
    MASTERDNS("masterdns", "MasterDNS", CoreEngine.SIDECAR),
    STORMDNS("stormdns", "StormDNS", CoreEngine.SIDECAR),
    COTTENDNS("cottendns", "CottenDNS", CoreEngine.SIDECAR),
    SOAR("soar", "Soar", CoreEngine.SIDECAR);

    companion object {
        fun ofScheme(s: String): Proto? = when (s.lowercase()) {
            "vless" -> VLESS
            "vmess" -> VMESS
            "trojan" -> TROJAN
            "ss" -> SHADOWSOCKS
            "hysteria2", "hy2" -> HYSTERIA2
            "hysteria" -> HYSTERIA
            "wireguard", "wg" -> WIREGUARD
            "socks", "socks5" -> SOCKS
            "tuic" -> TUIC
            "anytls" -> ANYTLS
            "ssh" -> SSH
            "naive+https", "naive+quic", "naive" -> NAIVE
            else -> null
        }
    }
}

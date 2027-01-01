package net.samnet.core

import kotlinx.serialization.json.*

/** Builds configs for the sing-box sidecar, which runs as a local SOCKS server that Xray chains to. */
object SingBoxConfig {

    private fun JsonObjectBuilder.putIf(key: String, value: String) { if (value.isNotEmpty()) put(key, value) }
    private fun arr(s: String) = buildJsonArray { s.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(it) } }

    private fun tls(n: Node, defaultAlpn: String = ""): JsonObject = buildJsonObject {
        put("enabled", true)
        put("server_name", n.sni.ifEmpty { n.host.substringBefore(',').ifEmpty { n.server } })
        if (n.allowInsecure) put("insecure", true)
        val alpn = n.alpn.ifEmpty { defaultAlpn }
        if (alpn.isNotEmpty()) put("alpn", arr(alpn))
        if (n.fingerprint.isNotEmpty() || n.security == "reality") putJsonObject("utls") {
            put("enabled", true); put("fingerprint", XrayConfig.fp(n.fingerprint))
        }
        if (n.security == "reality") putJsonObject("reality") {
            put("enabled", true); put("public_key", n.publicKey); putIf("short_id", n.shortId)
        }
    }

    private fun transport(n: Node): JsonObject? = when (n.network) {
        "ws" -> buildJsonObject {
            put("type", "ws")
            val p = n.path.ifEmpty { "/" }
            val ed = Regex("[?&]ed=(\\d+)").find(p)?.groupValues?.get(1)?.toIntOrNull()
            put("path", if (ed != null) p.replace(Regex("[?&]ed=\\d+"), "") .ifEmpty { "/" } else p)
            if (ed != null) { put("max_early_data", ed); put("early_data_header_name", "Sec-WebSocket-Protocol") }
            if (n.host.isNotEmpty()) putJsonObject("headers") { put("Host", n.host) }
        }
        "grpc" -> buildJsonObject { put("type", "grpc"); put("service_name", n.serviceName) }
        "httpupgrade" -> buildJsonObject { put("type", "httpupgrade"); put("path", n.path.ifEmpty { "/" }); putIf("host", n.host) }
        "h2", "http" -> buildJsonObject {
            put("type", "http"); put("path", n.path.ifEmpty { "/" })
            if (n.host.isNotEmpty()) put("host", arr(n.host))
        }
        "quic", "h3" -> buildJsonObject { put("type", "quic") }
        "tcp", "raw", "" -> if (n.headerType == "http") buildJsonObject {
            put("type", "http"); put("method", "GET"); put("path", n.path.ifEmpty { "/" })
            if (n.host.isNotEmpty()) put("host", arr(n.host))
        } else null
        else -> throw UnsupportedNode("sing-box transport ${n.network}")
    }

    fun outbound(n: Node, tag: String): JsonObject = when (n.protocol) {
        Proto.VLESS -> buildJsonObject {
            put("type", "vless"); put("tag", tag); put("server", n.server); put("server_port", n.port); put("uuid", n.uuid)
            putIf("flow", n.flow)
            if (n.security == "tls" || n.security == "reality") put("tls", tls(n))
            transport(n)?.let { put("transport", it) }
            put("packet_encoding", "xudp")
        }
        Proto.VMESS -> buildJsonObject {
            put("type", "vmess"); put("tag", tag); put("server", n.server); put("server_port", n.port); put("uuid", n.uuid)
            put("security", n.vmessSecurity.ifEmpty { "auto" }); put("alter_id", n.alterId)
            if (n.security == "tls") put("tls", tls(n))
            transport(n)?.let { put("transport", it) }
        }
        Proto.TROJAN -> buildJsonObject {
            put("type", "trojan"); put("tag", tag); put("server", n.server); put("server_port", n.port); put("password", n.password)
            put("tls", tls(n))
            transport(n)?.let { put("transport", it) }
        }
        Proto.SHADOWSOCKS -> buildJsonObject {
            put("type", "shadowsocks"); put("tag", tag); put("server", n.server); put("server_port", n.port)
            put("method", if (n.method == "plain") "none" else n.method); put("password", n.password)
            if (n.plugin.isNotEmpty()) {
                val plugin = when (n.plugin) { "simple-obfs", "obfs" -> "obfs-local"; else -> n.plugin }
                if (plugin !in setOf("obfs-local", "v2ray-plugin")) throw UnsupportedNode("ss plugin ${n.plugin}")
                put("plugin", plugin); put("plugin_opts", n.pluginOpts)
            }
        }
        Proto.HYSTERIA2 -> buildJsonObject {
            put("type", "hysteria2"); put("tag", tag); put("server", n.server); put("server_port", n.port); put("password", n.password)
            if (n.ports.isNotEmpty()) put("server_ports", buildJsonArray { n.ports.split(',').forEach { add(it.trim().replace('-', ':')) } })
            if (n.obfs == "salamander") putJsonObject("obfs") { put("type", "salamander"); put("password", n.obfsPassword) }
            if (n.upMbps > 0) put("up_mbps", n.upMbps)
            if (n.downMbps > 0) put("down_mbps", n.downMbps)
            put("tls", tls(n, "h3"))
        }
        Proto.HYSTERIA -> buildJsonObject {
            put("type", "hysteria"); put("tag", tag); put("server", n.server); put("server_port", n.port)
            put("auth_str", n.password); put("up_mbps", n.upMbps.coerceAtLeast(1)); put("down_mbps", n.downMbps.coerceAtLeast(1))
            putIf("obfs", n.obfs)
            put("tls", tls(n))
        }
        Proto.TUIC -> buildJsonObject {
            put("type", "tuic"); put("tag", tag); put("server", n.server); put("server_port", n.port)
            put("uuid", n.uuid); put("password", n.password)
            put("congestion_control", n.congestion.ifEmpty { "bbr" })
            putIf("udp_relay_mode", n.udpRelayMode)
            put("tls", tls(n, "h3"))
        }
        Proto.ANYTLS -> buildJsonObject {
            put("type", "anytls"); put("tag", tag); put("server", n.server); put("server_port", n.port); put("password", n.password)
            put("tls", tls(n))
        }
        Proto.SSH -> buildJsonObject {
            put("type", "ssh"); put("tag", tag); put("server", n.server); put("server_port", n.port)
            put("user", n.username.ifEmpty { "root" }); putIf("password", n.password)
        }
        Proto.SOCKS -> buildJsonObject {
            put("type", "socks"); put("tag", tag); put("server", n.server); put("server_port", n.port)
            putIf("username", n.username); putIf("password", n.password)
        }
        Proto.OPENVPN -> OpenVpnProfile.toSingBox(n, tag)
        Proto.NAIVE -> buildJsonObject {
            put("type", "naive"); put("tag", tag); put("server", n.server); put("server_port", n.port)
            putIf("username", n.username); putIf("password", n.password)
            if (n.network == "quic") put("quic", true)
            put("tls", buildJsonObject { put("enabled", true); put("server_name", n.sni.ifEmpty { n.server }) })
        }
        Proto.SINGBOX_JSON -> {
            val o = Json.parseToJsonElement(n.rawConfig).jsonObject
            val ob = (o["outbounds"] as? JsonArray)?.firstOrNull()?.jsonObject ?: o
            JsonObject(ob + ("tag" to JsonPrimitive(tag)))
        }
        else -> throw UnsupportedNode("sing-box ${n.protocol}")
    }

    /**
     * A sidecar config: a local mixed inbound per node (port = basePort + index) or one inbound
     * routed through a url-test group, plus the clash API used for delay tests.
     */
    fun sidecar(nodes: List<Node>, listenPort: Int, apiPort: Int, perNodeInbounds: Boolean, testUrl: String): String {
        val endpointTypes = setOf("openvpn-client", "wireguard")
        val objs = nodes.mapIndexed { i, n -> outbound(n, "n$i") }
        return buildJsonObject {
            putJsonObject("log") { put("level", "warn"); put("timestamp", false) }
            putJsonObject("dns") {
                putJsonArray("servers") { addJsonObject { put("type", "udp"); put("tag", "bootstrap"); put("server", "1.1.1.1") } }
            }
            putJsonArray("inbounds") {
                if (perNodeInbounds) nodes.indices.forEach { i ->
                    addJsonObject { put("type", "mixed"); put("tag", "in$i"); put("listen", "127.0.0.1"); put("listen_port", listenPort + i) }
                } else addJsonObject { put("type", "mixed"); put("tag", "in"); put("listen", "127.0.0.1"); put("listen_port", listenPort) }
            }
            putJsonArray("outbounds") {
                objs.filter { it["type"]?.jsonPrimitive?.content !in endpointTypes }.forEach { add(it) }
                if (!perNodeInbounds && nodes.size > 1) addJsonObject {
                    put("type", "urltest"); put("tag", "best")
                    putJsonArray("outbounds") { nodes.indices.forEach { add("n$it") } }
                    put("url", testUrl); put("interval", "3m")
                }
                addJsonObject { put("type", "direct"); put("tag", "direct") }
            }
            val eps = objs.filter { it["type"]?.jsonPrimitive?.content in endpointTypes }
            if (eps.isNotEmpty()) put("endpoints", JsonArray(eps))
            putJsonObject("route") {
                put("default_domain_resolver", "bootstrap")
                putJsonArray("rules") {
                    if (perNodeInbounds) nodes.indices.forEach { i ->
                        addJsonObject { put("inbound", "in$i"); put("action", "route"); put("outbound", "n$i") }
                    }
                }
                put("final", if (perNodeInbounds || nodes.size == 1) "n0" else "best")
            }
            putJsonObject("experimental") {
                putJsonObject("clash_api") { put("external_controller", "127.0.0.1:$apiPort") }
            }
        }.toString()
    }
}

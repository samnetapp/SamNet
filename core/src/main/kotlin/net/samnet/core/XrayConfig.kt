package net.samnet.core

import kotlinx.serialization.json.*

/** Settings that shape a full tunnel config. */
data class TunnelOptions(
    val socksPort: Int = 10808,
    val remoteDns: List<String> = listOf("1.1.1.1", "8.8.8.8"),
    val directDns: List<String> = listOf("8.8.8.8"),
    val bypassIran: Boolean = false,
    val bypassLan: Boolean = true,
    val blockAds: Boolean = false,
    val fragment: Boolean = false,
    val fragmentLength: String = "100-200",
    val fragmentInterval: String = "10-20",
    val mux: Boolean = false,
    val sniffing: Boolean = true,
    val ipv6: Boolean = true,
    val mtu: Int = 1500,
    val logLevel: String = "warning",
    val testUrl: String = "https://www.gstatic.com/generate_204",
    val dnsOnly: Boolean = false,
)

/** Decides which core runs a node. Xray is preferred; sing-box takes what Xray no longer supports. */
object EngineRouter {
    private val xraySsCiphers = setOf(
        "aes-128-gcm", "aes-256-gcm", "chacha20-poly1305", "chacha20-ietf-poly1305",
        "xchacha20-poly1305", "xchacha20-ietf-poly1305", "none", "plain",
        "2022-blake3-aes-128-gcm", "2022-blake3-aes-256-gcm", "2022-blake3-chacha20-poly1305",
    )

    fun engineFor(n: Node): CoreEngine {
        if (n.protocol.engine != CoreEngine.XRAY) return n.protocol.engine
        if (n.protocol == Proto.XRAY_JSON) return CoreEngine.XRAY
        if (n.network in setOf("h2", "http", "quic", "h3")) return CoreEngine.SINGBOX
        if (n.protocol == Proto.SHADOWSOCKS && (n.plugin.isNotEmpty() || n.method !in xraySsCiphers)) return CoreEngine.SINGBOX
        if (n.protocol == Proto.VMESS && n.alterId > 0) return CoreEngine.SINGBOX
        if (n.protocol == Proto.HYSTERIA2 && (n.ports.isNotEmpty() || n.allowInsecure)) return CoreEngine.SINGBOX
        if (n.allowInsecure && n.security == "tls" && n.network != "xhttp" && n.network != "splithttp") return CoreEngine.SINGBOX
        return CoreEngine.XRAY
    }

    /** True when at least one bundled core can run it. */
    fun supported(n: Node): Boolean = when (engineFor(n)) {
        CoreEngine.XRAY -> runCatching { XrayConfig.outbound(n, "t") }.isSuccess
        CoreEngine.SINGBOX -> runCatching { SingBoxConfig.outbound(n, "t") }.isSuccess
        CoreEngine.SIDECAR -> runCatching { Sidecars.forNode(n, 1080) }.isSuccess
    }
}

class UnsupportedNode(msg: String) : Exception(msg)

object XrayConfig {

    private fun JsonObjectBuilder.putIf(key: String, value: String) { if (value.isNotEmpty()) put(key, value) }
    private fun strList(s: String) = buildJsonArray { s.split(',').map { it.trim() }.filter { it.isNotEmpty() }.forEach { add(it) } }

    private val fps = setOf("chrome", "firefox", "safari", "ios", "android", "edge", "360", "qq", "random", "randomized", "randomizednoalpn")
    fun fp(v: String) = v.lowercase().takeIf { it in fps } ?: "chrome"
    private val uuidRe = Regex("^[0-9a-fA-F]{8}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{4}-?[0-9a-fA-F]{12}$")
    private fun checkId(id: String) { if (!uuidRe.matches(id) && (id.length !in 1..30)) throw UnsupportedNode("bad id") }

    /** One Xray outbound for the node. Throws [UnsupportedNode] when Xray cannot run it. */
    fun outbound(n: Node, tag: String): JsonObject {
        if (EngineRouter.engineFor(n) != CoreEngine.XRAY) throw UnsupportedNode("needs sing-box")
        if (n.protocol == Proto.VLESS || n.protocol == Proto.VMESS) checkId(n.uuid)
        if (n.security == "reality" && n.publicKey.isEmpty()) throw UnsupportedNode("reality without key")
        return when (n.protocol) {
            Proto.VLESS -> buildJsonObject {
                put("tag", tag); put("protocol", "vless")
                putJsonObject("settings") {
                    put("address", n.server); put("port", n.port); put("id", n.uuid)
                    put("encryption", n.encryption.ifEmpty { "none" })
                    putIf("flow", n.flow.takeIf { n.network == "tcp" || n.network == "raw" } ?: "")
                }
                put("streamSettings", stream(n))
            }
            Proto.VMESS -> buildJsonObject {
                put("tag", tag); put("protocol", "vmess")
                putJsonObject("settings") {
                    put("address", n.server); put("port", n.port); put("id", n.uuid)
                    put("security", n.vmessSecurity.ifEmpty { "auto" })
                }
                put("streamSettings", stream(n))
            }
            Proto.TROJAN -> buildJsonObject {
                put("tag", tag); put("protocol", "trojan")
                putJsonObject("settings") { put("address", n.server); put("port", n.port); put("password", n.password) }
                put("streamSettings", stream(n))
            }
            Proto.SHADOWSOCKS -> buildJsonObject {
                put("tag", tag); put("protocol", "shadowsocks")
                putJsonObject("settings") {
                    put("address", n.server); put("port", n.port)
                    put("method", if (n.method == "plain") "none" else n.method); put("password", n.password)
                }
                putJsonObject("streamSettings") { put("network", "raw") }
            }
            Proto.SOCKS -> buildJsonObject {
                put("tag", tag); put("protocol", "socks")
                putJsonObject("settings") {
                    put("address", n.server); put("port", n.port)
                    if (n.username.isNotEmpty()) { put("user", n.username); put("pass", n.password) }
                }
            }
            Proto.HTTP -> buildJsonObject {
                put("tag", tag); put("protocol", "http")
                putJsonObject("settings") {
                    put("address", n.server); put("port", n.port)
                    if (n.username.isNotEmpty()) { put("user", n.username); put("pass", n.password) }
                }
            }
            Proto.HYSTERIA2 -> buildJsonObject {
                put("tag", tag); put("protocol", "hysteria")
                putJsonObject("settings") { put("version", 2); put("address", n.server); put("port", n.port) }
                putJsonObject("streamSettings") {
                    put("network", "hysteria")
                    putJsonObject("hysteriaSettings") { put("version", 2); put("auth", n.password) }
                    put("security", "tls")
                    putJsonObject("tlsSettings") {
                        put("serverName", n.sni.ifEmpty { n.server })
                        put("alpn", strList(n.alpn.ifEmpty { "h3" }))
                    }
                    if (n.obfs == "salamander" && n.obfsPassword.isNotEmpty()) {
                        putJsonObject("finalmask") {
                            putJsonArray("udp") {
                                addJsonObject { put("type", "salamander"); putJsonObject("settings") { put("password", n.obfsPassword) } }
                            }
                        }
                    }
                }
            }
            Proto.WIREGUARD -> buildJsonObject {
                put("tag", tag); put("protocol", "wireguard")
                putJsonObject("settings") {
                    put("secretKey", n.privateKey)
                    putJsonArray("address") { n.localAddress.ifEmpty { listOf("172.16.0.2/32") }.forEach { add(it) } }
                    putJsonArray("peers") {
                        addJsonObject {
                            put("publicKey", n.publicKey)
                            if (n.preSharedKey.isNotEmpty()) put("preSharedKey", n.preSharedKey)
                            put("endpoint", if (n.server.contains(':')) "[${n.server}]:${n.port}" else "${n.server}:${n.port}")
                            putJsonArray("allowedIPs") { add("0.0.0.0/0"); add("::/0") }
                            put("keepAlive", 25)
                        }
                    }
                    if (n.reserved.size == 3) putJsonArray("reserved") { n.reserved.forEach { add(it) } }
                    put("mtu", n.mtu)
                    put("domainStrategy", "ForceIP")
                }
            }
            Proto.XRAY_JSON -> {
                val o = Json.parseToJsonElement(n.rawConfig).jsonObject
                val first = o["outbounds"]!!.jsonArray.first().jsonObject
                JsonObject(first + ("tag" to JsonPrimitive(tag)))
            }
            else -> throw UnsupportedNode(n.protocol.name)
        }
    }

    private fun stream(n: Node): JsonObject = buildJsonObject {
        val net = when (n.network) { "splithttp" -> "xhttp"; "tcp", "" -> "raw"; else -> n.network }
        put("network", net)
        when (net) {
            "raw" -> if (n.headerType == "http") putJsonObject("rawSettings") {
                putJsonObject("header") {
                    put("type", "http")
                    putJsonObject("request") {
                        putJsonArray("path") { add(n.path.ifEmpty { "/" }) }
                        if (n.host.isNotEmpty()) putJsonObject("headers") { put("Host", strList(n.host)) }
                    }
                }
            }
            "ws" -> putJsonObject("wsSettings") { put("path", n.path.ifEmpty { "/" }); putIf("host", n.host) }
            "httpupgrade" -> putJsonObject("httpupgradeSettings") { put("path", n.path.ifEmpty { "/" }); putIf("host", n.host) }
            "grpc" -> putJsonObject("grpcSettings") {
                put("serviceName", n.serviceName)
                put("multiMode", n.grpcMode == "multi")
                putIf("authority", n.host)
            }
            "xhttp" -> putJsonObject("xhttpSettings") {
                put("path", n.path.ifEmpty { "/" }); putIf("host", n.host)
                put("mode", n.xhttpMode.ifEmpty { "auto" })
                if (n.extra.isNotEmpty()) runCatching { put("extra", Json.parseToJsonElement(n.extra)) }
            }
            "kcp", "mkcp" -> putJsonObject("kcpSettings") { }
            else -> throw UnsupportedNode("transport ${n.network}")
        }
        when (n.security) {
            "tls" -> {
                put("security", "tls")
                putJsonObject("tlsSettings") {
                    put("serverName", n.sni.ifEmpty { n.host.substringBefore(',').ifEmpty { n.server } })
                    if (n.alpn.isNotEmpty()) put("alpn", strList(n.alpn))
                    put("fingerprint", fp(n.fingerprint))
                    putIf("echConfigList", n.echConfig)
                }
            }
            "reality" -> {
                put("security", "reality")
                putJsonObject("realitySettings") {
                    put("serverName", n.sni)
                    put("fingerprint", fp(n.fingerprint))
                    put("password", n.publicKey)
                    putIf("shortId", n.shortId)
                    putIf("spiderX", n.spiderX)
                    putIf("mldsa65Verify", n.pqv)
                }
            }
            else -> put("security", "none")
        }
    }

    /** Outbound used when a node runs inside the sing-box sidecar. */
    fun socksOutbound(tag: String, port: Int): JsonObject = buildJsonObject {
        put("tag", tag); put("protocol", "socks")
        putJsonObject("settings") { put("address", "127.0.0.1"); put("port", port) }
    }

    private fun fragmentOutbound(o: TunnelOptions) = fragmentFreedom("fragment", o.fragmentLength, o.fragmentInterval)

    /** A direct outbound that splits the TLS ClientHello, so SNI filters do not see the name in one packet. */
    fun fragmentFreedom(tag: String, length: String = "100-200", interval: String = "10-20") = buildJsonObject {
        put("tag", tag); put("protocol", "freedom")
        putJsonObject("settings") {
            put("domainStrategy", "UseIP")
            putJsonObject("fragment") { put("packets", "tlshello"); put("length", length); put("interval", interval) }
        }
    }

    /**
     * Full runtime config. [proxies] are the outbounds that carry traffic; with more than one a
     * least-ping balancer with an observatory picks and switches between them.
     */
    fun tunnel(proxies: List<JsonObject>, o: TunnelOptions, withTun: Boolean = true, extras: List<JsonObject> = emptyList(), preRules: List<JsonObject> = emptyList()): String {
        val tags = proxies.map { it["tag"]!!.jsonPrimitive.content }
        val root = buildJsonObject {
            putJsonObject("log") { put("loglevel", o.logLevel) }
            putJsonObject("stats") {}
            putJsonObject("policy") {
                putJsonObject("system") { put("statsOutboundUplink", true); put("statsOutboundDownlink", true) }
            }
            putJsonArray("inbounds") {
                if (withTun) addJsonObject {
                    put("tag", "tun"); put("protocol", "tun")
                    putJsonObject("settings") { put("name", "samnet0"); put("mtu", o.mtu) }
                    if (o.sniffing) putJsonObject("sniffing") {
                        put("enabled", true)
                        putJsonArray("destOverride") { add("http"); add("tls"); add("quic") }
                        put("routeOnly", true)
                    }
                }
                addJsonObject {
                    put("tag", "socks-in"); put("protocol", "mixed"); put("listen", "127.0.0.1"); put("port", o.socksPort)
                    putJsonObject("settings") { put("udp", true) }
                    if (o.sniffing) putJsonObject("sniffing") {
                        put("enabled", true); putJsonArray("destOverride") { add("http"); add("tls") }; put("routeOnly", true)
                    }
                }
            }
            putJsonArray("outbounds") {
                proxies.forEach { p ->
                    if (o.fragment && p["protocol"]?.jsonPrimitive?.content !in setOf("wireguard", "hysteria", "socks")) {
                        val ss = (p["streamSettings"] as? JsonObject) ?: JsonObject(emptyMap())
                        val sock = ((ss["sockopt"] as? JsonObject) ?: JsonObject(emptyMap())) + ("dialerProxy" to JsonPrimitive("fragment"))
                        add(JsonObject(p + ("streamSettings" to JsonObject(ss + ("sockopt" to JsonObject(sock))))))
                    } else add(p)
                }
                extras.forEach { add(it) }
                addJsonObject { put("tag", "direct"); put("protocol", "freedom"); putJsonObject("settings") { put("domainStrategy", "UseIP") } }
                addJsonObject { put("tag", "block"); put("protocol", "blackhole") }
                addJsonObject { put("tag", "dns-out"); put("protocol", "dns") }
                if (o.fragment) add(fragmentOutbound(o))
            }
            putJsonObject("dns") {
                putJsonArray("servers") {
                    o.remoteDns.forEach { add(it) }
                    if (o.bypassIran) addJsonObject {
                        put("address", o.directDns.first())
                        putJsonArray("domains") { add("geosite:category-ir"); add("domain:ir") }
                        put("skipFallback", true)
                    }
                }
                put("queryStrategy", if (o.ipv6) "UseIP" else "UseIPv4")
                put("tag", "dns-query")
            }
            putJsonObject("routing") {
                put("domainStrategy", "AsIs")
                if (tags.size > 1) putJsonArray("balancers") {
                    addJsonObject {
                        put("tag", "auto"); putJsonArray("selector") { tags.forEach { add(it) } }
                        putJsonObject("strategy") { put("type", "leastPing") }
                        put("fallbackTag", tags.first())
                    }
                }
                putJsonArray("rules") {
                    if (withTun) addJsonObject { put("inboundTag", buildJsonArray { add("tun") }); put("port", "53"); put("outboundTag", "dns-out") }
                    // DNS queries made by the core itself leave through the proxy
                    addJsonObject {
                        put("inboundTag", buildJsonArray { add("dns-query") })
                        if (tags.size > 1) put("balancerTag", "auto") else put("outboundTag", tags.first())
                    }
                    if (o.blockAds) addJsonObject { put("domain", buildJsonArray { add("geosite:category-ads-all") }); put("outboundTag", "block") }
                    if (o.bypassLan) addJsonObject { put("ip", buildJsonArray { add("geoip:private") }); put("outboundTag", "direct") }
                    if (o.bypassIran) {
                        addJsonObject { put("domain", buildJsonArray { add("geosite:category-ir"); add("domain:ir") }); put("outboundTag", "direct") }
                        addJsonObject { put("ip", buildJsonArray { add("geoip:ir") }); put("outboundTag", "direct") }
                    }
                    preRules.forEach { add(it) }
                    addJsonObject {
                        put("network", "tcp,udp")
                        if (tags.size > 1) put("balancerTag", "auto") else put("outboundTag", tags.first())
                    }
                }
            }
            if (tags.size > 1) putJsonObject("burstObservatory") {
                putJsonArray("subjectSelector") { tags.forEach { add(it) } }
                putJsonObject("pingConfig") {
                    put("destination", o.testUrl); put("interval", "1m"); put("connectivity", "")
                    put("timeout", "8s"); put("sampling", 3)
                }
            }
        }
        return root.toString()
    }

    /**
     * DNS-only mode: the TUN only receives DNS packets, which Xray answers from the chosen servers
     * over the direct link. No proxy is involved.
     */
    fun dnsOnly(servers: List<String>, o: TunnelOptions): String = buildJsonObject {
        putJsonObject("log") { put("loglevel", o.logLevel) }
        putJsonArray("inbounds") {
            addJsonObject { put("tag", "tun"); put("protocol", "tun"); putJsonObject("settings") { put("name", "samnet0"); put("mtu", o.mtu) } }
        }
        putJsonArray("outbounds") {
            addJsonObject { put("tag", "direct"); put("protocol", "freedom") }
            addJsonObject { put("tag", "dns-out"); put("protocol", "dns"); putJsonObject("settings") { put("nonIPQuery", "skip") } }
        }
        putJsonObject("dns") { putJsonArray("servers") { servers.forEach { add(it) } }; put("tag", "dns-query") }
        putJsonObject("routing") {
            putJsonArray("rules") {
                addJsonObject { put("inboundTag", buildJsonArray { add("tun") }); put("port", "53"); put("outboundTag", "dns-out") }
                addJsonObject { put("inboundTag", buildJsonArray { add("dns-query") }); put("outboundTag", "direct") }
                addJsonObject { put("network", "tcp,udp"); put("outboundTag", "direct") }
            }
        }
    }.toString()

    /** A config with the node as its first outbound, as libv2ray's MeasureOutboundDelay expects. */
    fun probe(outbound: JsonObject): String = buildJsonObject {
        putJsonObject("log") { put("loglevel", "none") }
        putJsonArray("outbounds") { add(outbound); addJsonObject { put("tag", "direct"); put("protocol", "freedom") } }
    }.toString()
}

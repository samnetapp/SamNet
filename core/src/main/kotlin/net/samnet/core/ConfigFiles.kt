package net.samnet.core

import kotlinx.serialization.json.*
import java.net.URLEncoder
import java.util.Base64

/** WireGuard .conf files (Proton, Windscribe, WARP exports, your own server). */
object WireGuardConf {
    fun parse(text: String, name: String = "WireGuard"): Node? {
        var section = ""
        val iface = HashMap<String, String>()
        val peer = HashMap<String, String>()
        for (raw in text.lines()) {
            val line = raw.substringBefore('#').trim()
            if (line.isEmpty()) continue
            if (line.startsWith("[")) { section = line.trim('[', ']').lowercase(); continue }
            val k = line.substringBefore('=').trim().lowercase()
            val v = line.substringAfter('=', "").trim()
            when (section) {
                "interface" -> iface[k] = v
                "peer" -> if (!peer.containsKey(k)) peer[k] = v
            }
        }
        val endpoint = peer["endpoint"] ?: return null
        val host: String
        val port: Int
        if (endpoint.startsWith("[")) {
            host = endpoint.substring(1, endpoint.indexOf(']')); port = endpoint.substringAfterLast(':').toIntOrNull() ?: 51820
        } else {
            host = endpoint.substringBeforeLast(':'); port = endpoint.substringAfterLast(':').toIntOrNull() ?: 51820
        }
        val priv = iface["privatekey"] ?: return null
        val pub = peer["publickey"] ?: return null
        if (iface.keys.any { it in setOf("jc", "jmin", "jmax", "s1", "s2", "h1", "h2", "h3", "h4") }) {
            // AmneziaWG obfuscation parameters: run by the wireproxy-awg sidecar
            return Node(protocol = Proto.AMNEZIAWG, name = name, server = host, port = port, privateKey = priv, publicKey = pub, rawConfig = text.trim(), network = "udp")
        }
        return Node(
            protocol = Proto.WIREGUARD, name = name, server = host, port = port,
            privateKey = priv, publicKey = pub, preSharedKey = peer["presharedkey"] ?: "",
            localAddress = (iface["address"] ?: "").split(',').map { it.trim() }.filter { it.isNotEmpty() }
                .map { if (it.contains('/')) it else if (it.contains(':')) "$it/128" else "$it/32" },
            mtu = iface["mtu"]?.toIntOrNull() ?: 1280,
            reserved = (iface["reserved"] ?: peer["reserved"] ?: "").split(',').mapNotNull { it.trim().toIntOrNull() },
            network = "udp",
        )
    }

    private fun e(s: String) = URLEncoder.encode(s, "UTF-8")

    /** The wireguard:// link form used for storage and sharing. */
    fun toLink(n: Node): String {
        val q = buildList {
            add("publickey=" + e(n.publicKey))
            if (n.localAddress.isNotEmpty()) add("address=" + e(n.localAddress.joinToString(",")))
            if (n.reserved.size == 3) add("reserved=" + n.reserved.joinToString(","))
            if (n.preSharedKey.isNotEmpty()) add("presharedkey=" + e(n.preSharedKey))
            add("mtu=${n.mtu}")
        }.joinToString("&")
        val host = if (n.server.contains(':')) "[${n.server}]" else n.server
        return "wireguard://${e(n.privateKey)}@$host:${n.port}?$q#${e(n.name)}"
    }
}

/** OpenVPN .ovpn profiles (VPN Gate, Proton free, Riseup, Calyx, your own). Run by sing-box's OpenVPN client. */
object OpenVpnProfile {
    private fun block(text: String, tag: String): String? {
        val m = Regex("<$tag>([\\s\\S]*?)</$tag>").find(text) ?: return null
        return m.groupValues[1].trim()
    }

    fun parse(text: String, name: String, username: String = "", password: String = ""): Node? {
        val remotes = Regex("(?m)^[ \\t]*remote[ \\t]+(\\S+)(?:[ \\t]+(\\d+))?(?:[ \\t]+(\\S+))?").findAll(text).toList()
        if (remotes.isEmpty()) return null
        val first = remotes.first()
        return Node(
            protocol = Proto.OPENVPN, name = name,
            server = first.groupValues[1], port = first.groupValues[2].toIntOrNull() ?: 1194,
            username = username, password = password, rawConfig = text,
        )
    }

    fun toLink(n: Node): String {
        val b = Base64.getUrlEncoder().withoutPadding().encodeToString(n.rawConfig.toByteArray())
        val cred = if (n.username.isNotEmpty()) "?user=${URLEncoder.encode(n.username, "UTF-8")}&pass=${URLEncoder.encode(n.password, "UTF-8")}" else ""
        return "openvpn://$b@${n.server}:${n.port}$cred#${URLEncoder.encode(n.name, "UTF-8")}"
    }

    fun fromLink(link: String): Node? {
        val u = LinkParser.splitUrl(link)
        val text = String(Base64.getUrlDecoder().decode(link.substring(10).substringBefore('@')))
        return parse(text, u.fragment.ifBlank { "OpenVPN" }, u.q("user"), u.q("pass"))
    }

    private fun directive(text: String, key: String): String? =
        Regex("(?m)^\\s*$key(?:\\s+(.*))?$").find(text)?.let { (it.groupValues.getOrNull(1) ?: "").trim() }

    fun toSingBox(n: Node, tag: String): JsonObject {
        val t = n.rawConfig
        val proto = (directive(t, "proto") ?: "udp").lowercase().let { if (it.startsWith("tcp")) "tcp" else "udp" }
        val remotes = Regex("(?m)^[ \\t]*remote[ \\t]+(\\S+)(?:[ \\t]+(\\d+))?(?:[ \\t]+(\\S+))?").findAll(t).toList()
        val ca = block(t, "ca")
        val cert = block(t, "cert")
        val key = block(t, "key")
        val tlsAuth = block(t, "tls-auth")
        val tlsCrypt = block(t, "tls-crypt")
        val tlsCryptV2 = block(t, "tls-crypt-v2")
        val keyDir = directive(t, "key-direction")
        return buildJsonObject {
            put("type", "openvpn-client"); put("tag", tag)
            put("network", proto)
            putJsonArray("servers") {
                remotes.forEach { r ->
                    addJsonObject {
                        put("server", r.groupValues[1]); put("server_port", r.groupValues[2].toIntOrNull() ?: 1194)
                        val p = r.groupValues[3].lowercase()
                        if (p.isNotEmpty()) put("network", if (p.startsWith("tcp")) "tcp" else "udp")
                    }
                }
            }
            if (n.username.isNotEmpty()) { put("username", n.username); put("password", n.password) }
            // sing-box takes `cipher` only in static-key mode; in TLS mode the old cipher is the fallback
            val dc = directive(t, "data-ciphers")?.takeIf { it.isNotEmpty() }
            val legacy = directive(t, "cipher")?.takeIf { it.isNotEmpty() }
            if (dc != null) put("data_ciphers", JsonArray(dc.split(':').map { c -> JsonPrimitive(c) }))
            else put("data_ciphers", JsonArray((listOf("AES-256-GCM", "AES-128-GCM", "CHACHA20-POLY1305") + listOfNotNull(legacy)).distinct().map { JsonPrimitive(it) }))
            legacy?.let { put("data_ciphers_fallback", it) }
            directive(t, "auth")?.takeIf { it.isNotEmpty() && !it.startsWith("-") }?.let { put("auth", it) }
            if (directive(t, "comp-lzo") != null) put("compression_lzo", "adaptive")
            putJsonObject("tls") {
                ca?.let { put("certificate", it) }
                cert?.let { put("client_certificate", it) }
                key?.let { put("client_key", it) }
                if (directive(t, "remote-cert-tls") != null) put("remote_certificate_tls", "server")
                when {
                    tlsCryptV2 != null -> putJsonObject("control_wrap") { put("type", "tls_crypt_v2"); put("key", tlsCryptV2) }
                    tlsCrypt != null -> putJsonObject("control_wrap") { put("type", "tls_crypt"); put("key", tlsCrypt) }
                    tlsAuth != null -> putJsonObject("control_wrap") {
                        put("type", "tls_auth"); put("key", tlsAuth)
                        if (keyDir == "1") put("direction", "client") else if (keyDir == "0") put("direction", "server")
                    }
                }
            }
        }
    }
}

/** Turns a Node back into a share link. */
object LinkExporter {
    fun link(n: Node, original: String?): String = when (n.protocol) {
        Proto.WIREGUARD -> WireGuardConf.toLink(n)
        Proto.OPENVPN -> OpenVpnProfile.toLink(n)
        else -> ExtraLinks.toLink(n) ?: original ?: ""
    }

    private fun e(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** Builds a standard share link from a node. */
    fun build(n: Node): String {
        val host = if (n.server.contains(':')) "[${n.server}]" else n.server
        fun common(): List<String> = buildList {
            add("type=" + (if (n.network == "raw") "tcp" else n.network))
            add("security=" + n.security)
            if (n.host.isNotEmpty()) add("host=" + e(n.host))
            if (n.path.isNotEmpty()) add("path=" + e(n.path))
            if (n.serviceName.isNotEmpty()) add("serviceName=" + e(n.serviceName))
            if (n.grpcMode.isNotEmpty()) add("mode=" + n.grpcMode)
            if (n.xhttpMode.isNotEmpty()) add("mode=" + n.xhttpMode)
            if (n.headerType.isNotEmpty()) add("headerType=" + n.headerType)
            if (n.sni.isNotEmpty()) add("sni=" + e(n.sni))
            if (n.alpn.isNotEmpty()) add("alpn=" + e(n.alpn))
            if (n.fingerprint.isNotEmpty()) add("fp=" + n.fingerprint)
            if (n.publicKey.isNotEmpty()) add("pbk=" + e(n.publicKey))
            if (n.shortId.isNotEmpty()) add("sid=" + n.shortId)
            if (n.spiderX.isNotEmpty()) add("spx=" + e(n.spiderX))
            if (n.flow.isNotEmpty()) add("flow=" + n.flow)
            if (n.allowInsecure) add("allowInsecure=1")
            if (n.extra.isNotEmpty()) add("extra=" + e(n.extra))
        }
        val frag = "#" + e(n.name)
        return when (n.protocol) {
            Proto.VLESS -> "vless://${n.uuid}@$host:${n.port}?encryption=${e(n.encryption)}&" + common().joinToString("&") + frag
            Proto.TROJAN -> "trojan://${e(n.password)}@$host:${n.port}?" + common().joinToString("&") + frag
            Proto.VMESS -> {
                val o = buildJsonObject {
                    put("v", "2"); put("ps", n.name); put("add", n.server); put("port", n.port.toString()); put("id", n.uuid)
                    put("aid", n.alterId.toString()); put("scy", n.vmessSecurity); put("net", if (n.network == "raw") "tcp" else n.network)
                    put("type", if (n.network == "grpc") n.grpcMode.ifEmpty { "gun" } else n.headerType.ifEmpty { "none" })
                    put("host", n.host); put("path", if (n.network == "grpc") n.serviceName else n.path)
                    put("tls", if (n.security == "tls") "tls" else ""); put("sni", n.sni); put("alpn", n.alpn); put("fp", n.fingerprint)
                }
                "vmess://" + Base64.getEncoder().encodeToString(o.toString().toByteArray())
            }
            Proto.SHADOWSOCKS -> {
                val u = Base64.getUrlEncoder().withoutPadding().encodeToString("${n.method}:${n.password}".toByteArray())
                val plugin = if (n.plugin.isNotEmpty()) "?plugin=" + e(n.plugin + if (n.pluginOpts.isNotEmpty()) ";" + n.pluginOpts else "") else ""
                "ss://$u@$host:${n.port}$plugin$frag"
            }
            Proto.HYSTERIA2 -> "hysteria2://${e(n.password)}@$host:${n.port}?" + buildList {
                if (n.sni.isNotEmpty()) add("sni=" + e(n.sni))
                if (n.obfs.isNotEmpty()) { add("obfs=" + n.obfs); add("obfs-password=" + e(n.obfsPassword)) }
                if (n.allowInsecure) add("insecure=1")
                if (n.ports.isNotEmpty()) add("mport=" + n.ports)
            }.joinToString("&") + frag
            Proto.TUIC -> "tuic://${n.uuid}:${e(n.password)}@$host:${n.port}?congestion_control=${n.congestion}&alpn=${e(n.alpn)}" +
                (if (n.sni.isNotEmpty()) "&sni=" + e(n.sni) else "") + (if (n.allowInsecure) "&allow_insecure=1" else "") + frag
            Proto.ANYTLS -> "anytls://${e(n.password)}@$host:${n.port}?" + (if (n.sni.isNotEmpty()) "sni=" + e(n.sni) else "") + (if (n.allowInsecure) "&insecure=1" else "") + frag
            Proto.WIREGUARD -> WireGuardConf.toLink(n)
            Proto.OPENVPN -> OpenVpnProfile.toLink(n)
            Proto.SOCKS -> "socks://" + (if (n.username.isNotEmpty()) Base64.getEncoder().encodeToString("${n.username}:${n.password}".toByteArray()) + "@" else "") + "$host:${n.port}$frag"
            Proto.SSH -> "ssh://${e(n.username)}:${e(n.password)}@$host:${n.port}$frag"
            else -> ""
        }
    }

    /** Replaces the #name part of a link. */
    fun rename(link: String, name: String): String {
        if (link.startsWith("vmess://") && !link.contains('@')) {
            return runCatching {
                val o = Json.parseToJsonElement(LinkParser.b64(link.substring(8).substringBefore('#'))).jsonObject
                val n = JsonObject(o + ("ps" to JsonPrimitive(name)))
                "vmess://" + Base64.getEncoder().encodeToString(n.toString().toByteArray())
            }.getOrDefault(link)
        }
        return link.substringBefore('#') + "#" + URLEncoder.encode(name, "UTF-8").replace("+", "%20")
    }
}

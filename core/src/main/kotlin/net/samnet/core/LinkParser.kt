package net.samnet.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.net.URLDecoder
import java.util.Base64

/** Turns share links into [Node]s. Written to be tolerant of the messy links found in public lists. */
object LinkParser {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parse(link: String): Node? = try {
        parseOrThrow(link.trim())
    } catch (_: Exception) {
        null
    }

    fun parseOrThrow(link: String): Node? {
        val idx = link.indexOf("://")
        if (idx <= 0) return null
        val scheme = link.substring(0, idx).lowercase()
        return when (scheme) {
            "vmess" -> parseVmess(link)
            "ss" -> parseShadowsocks(link)
            "socks", "socks5" -> parseSocks(link)
            "openvpn" -> OpenVpnProfile.fromLink(link)
            "dnstt", "masterdns", "stormdns", "cottendns", "soar", "awg", "naive+https", "naive+quic", "singbox" -> ExtraLinks.parse(scheme, link)
            "vpn" -> AmneziaKey.parse(link)
            else -> {
                val proto = Proto.ofScheme(scheme) ?: return null
                parseGeneric(proto, link)
            }
        }?.takeIf { it.server.isNotBlank() && it.port in 1..65535 }
    }

    // ---------------------------------------------------------------- URL pieces

    class Url(
        val scheme: String,
        val user: String,
        val host: String,
        val port: Int,
        val path: String,
        val query: Map<String, String>,
        val fragment: String,
    ) {
        fun q(vararg keys: String): String {
            for (k in keys) query[k]?.let { if (it.isNotEmpty()) return it }
            return ""
        }
    }

    fun decode(s: String): String = try {
        URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    } catch (_: Exception) {
        s
    }

    fun splitUrl(link: String): Url {
        val schemeEnd = link.indexOf("://")
        val scheme = link.substring(0, schemeEnd).lowercase()
        var rest = link.substring(schemeEnd + 3)
        var fragment = ""
        rest.indexOf('#').takeIf { it >= 0 }?.let { fragment = decode(rest.substring(it + 1)); rest = rest.substring(0, it) }
        var queryStr = ""
        rest.indexOf('?').takeIf { it >= 0 }?.let { queryStr = rest.substring(it + 1); rest = rest.substring(0, it) }
        var path = ""
        val at = rest.lastIndexOf('@')
        val user = if (at >= 0) rest.substring(0, at) else ""
        var hostPort = if (at >= 0) rest.substring(at + 1) else rest
        hostPort.indexOf('/').takeIf { it >= 0 }?.let { path = hostPort.substring(it); hostPort = hostPort.substring(0, it) }
        val host: String
        val port: Int
        if (hostPort.startsWith("[")) {
            val close = hostPort.indexOf(']')
            host = hostPort.substring(1, close)
            port = hostPort.substring(close + 1).removePrefix(":").toIntOrNull() ?: 0
        } else {
            val c = hostPort.lastIndexOf(':')
            if (c >= 0) {
                host = hostPort.substring(0, c)
                port = hostPort.substring(c + 1).trim().toIntOrNull() ?: 0
            } else {
                host = hostPort
                port = 0
            }
        }
        val query = LinkedHashMap<String, String>()
        if (queryStr.isNotEmpty()) {
            for (part in queryStr.split('&')) {
                if (part.isEmpty()) continue
                val eq = part.indexOf('=')
                if (eq < 0) query[part.lowercase()] = "" else query[part.substring(0, eq).lowercase()] = decode(part.substring(eq + 1))
            }
        }
        return Url(scheme, decode(user), host.trim(), port, path, query, fragment)
    }

    fun b64(s: String): String {
        val clean = s.trim().replace("\n", "").replace("\r", "").replace(" ", "")
        val padded = clean + "=".repeat((4 - clean.length % 4) % 4)
        return try {
            String(Base64.getDecoder().decode(padded))
        } catch (_: Exception) {
            String(Base64.getUrlDecoder().decode(padded))
        }
    }

    private fun bool(v: String) = v == "1" || v.equals("true", true) || v.equals("yes", true)

    // ---------------------------------------------------------------- generic url style

    private fun parseGeneric(proto: Proto, link: String): Node? {
        val u = splitUrl(link)
        val name = u.fragment.ifBlank { "${proto.label} ${u.host}" }
        val security = u.q("security").lowercase().let {
            when {
                it.isNotEmpty() -> it
                proto == Proto.TROJAN -> "tls"
                else -> "none"
            }
        }
        val network = u.q("type", "net").lowercase().ifEmpty { "tcp" }.let { if (it == "http" && u.q("headertype").isEmpty()) "h2" else it }
        val base = Node(
            protocol = proto,
            name = name,
            server = u.host,
            port = u.port,
            network = network,
            headerType = u.q("headertype"),
            host = u.q("host"),
            path = u.q("path").ifEmpty { if (network == "grpc") "" else "" },
            serviceName = u.q("servicename", "path").takeIf { network == "grpc" } ?: "",
            grpcMode = u.q("mode").takeIf { network == "grpc" } ?: "",
            xhttpMode = u.q("mode").takeIf { network == "xhttp" || network == "splithttp" } ?: "",
            extra = u.q("extra"),
            security = security,
            sni = u.q("sni", "peer", "servername"),
            alpn = u.q("alpn"),
            fingerprint = u.q("fp"),
            allowInsecure = bool(u.q("allowinsecure", "insecure", "allow_insecure", "skip-cert-verify")),
            publicKey = u.q("pbk", "publickey", "public-key"),
            shortId = u.q("sid"),
            spiderX = u.q("spx"),
            pqv = u.q("pqv"),
            echConfig = u.q("ech"),
            flow = u.q("flow"),
            encryption = u.q("encryption").ifEmpty { "none" },
        )
        return when (proto) {
            Proto.VLESS -> base.copy(uuid = u.user)
            Proto.TROJAN -> base.copy(password = u.user)
            Proto.HYSTERIA2 -> base.copy(
                password = u.user,
                security = "tls",
                network = "udp",
                obfs = u.q("obfs"),
                obfsPassword = u.q("obfs-password", "obfs_password"),
                ports = u.q("mport", "ports"),
                upMbps = u.q("upmbps", "up").filter { it.isDigit() }.toIntOrNull() ?: 0,
                downMbps = u.q("downmbps", "down").filter { it.isDigit() }.toIntOrNull() ?: 0,
                fingerprint = "",
            )
            Proto.HYSTERIA -> base.copy(
                password = u.q("auth", "auth_str"),
                security = "tls",
                network = "udp",
                obfs = u.q("obfsparam", "obfs"),
                upMbps = u.q("upmbps").toIntOrNull() ?: 10,
                downMbps = u.q("downmbps").toIntOrNull() ?: 50,
            )
            Proto.TUIC -> {
                val parts = u.user.split(':', limit = 2)
                base.copy(
                    uuid = parts[0], password = parts.getOrElse(1) { "" },
                    security = "tls", network = "udp",
                    congestion = u.q("congestion_control", "congestion").ifEmpty { "bbr" },
                    udpRelayMode = u.q("udp_relay_mode"),
                    alpn = u.q("alpn").ifEmpty { "h3" },
                )
            }
            Proto.ANYTLS -> base.copy(password = u.user, security = "tls")
            Proto.WIREGUARD -> base.copy(
                privateKey = u.user.ifEmpty { u.q("privatekey", "secretkey") },
                publicKey = u.q("publickey", "peerpublickey", "pbk"),
                preSharedKey = u.q("presharedkey", "psk"),
                localAddress = u.q("address", "ip").split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    .map { if (it.contains('/')) it else if (it.contains(':')) "$it/128" else "$it/32" },
                reserved = u.q("reserved").split(',').mapNotNull { it.trim().toIntOrNull() },
                mtu = u.q("mtu").toIntOrNull() ?: 1280,
                network = "udp",
                security = "none",
            )
            Proto.SSH -> {
                val parts = u.user.split(':', limit = 2)
                base.copy(username = parts[0].ifEmpty { "root" }, password = parts.getOrElse(1) { "" }, security = "none", network = "tcp")
            }
            Proto.VMESS -> base.copy(uuid = u.user) // url-style vmess
            else -> null
        }
    }

    // ---------------------------------------------------------------- vmess (base64 json)

    private fun parseVmess(link: String): Node? {
        val body = link.substring(8).substringBefore('#')
        if (body.contains('@')) return parseGeneric(Proto.VMESS, link)
        val text = b64(body)
        val o = json.parseToJsonElement(text).jsonObject
        fun s(k: String) = (o[k] as? JsonPrimitive)?.content?.trim() ?: ""
        val net = s("net").lowercase().ifEmpty { "tcp" }
        val tls = s("tls").lowercase()
        return Node(
            protocol = Proto.VMESS,
            name = s("ps").ifBlank { "VMess ${s("add")}" },
            server = s("add"),
            port = s("port").toIntOrNull() ?: 0,
            uuid = s("id"),
            alterId = s("aid").toIntOrNull() ?: 0,
            vmessSecurity = s("scy").ifEmpty { "auto" },
            network = if (net == "http" && s("type") != "http") "h2" else net,
            headerType = s("type").takeIf { it != "none" } ?: "",
            host = s("host"),
            path = if (net == "grpc") "" else s("path"),
            serviceName = if (net == "grpc") s("path") else "",
            grpcMode = if (net == "grpc") s("type").takeIf { it == "multi" } ?: "" else "",
            security = if (tls == "tls" || tls == "reality") tls else "none",
            sni = s("sni"),
            alpn = s("alpn"),
            fingerprint = s("fp"),
            allowInsecure = s("allowInsecure").let { bool(it) },
        )
    }

    // ---------------------------------------------------------------- shadowsocks

    private fun parseShadowsocks(link: String): Node? {
        var rest = link.substring(5)
        var name = ""
        rest.indexOf('#').takeIf { it >= 0 }?.let { name = decode(rest.substring(it + 1)); rest = rest.substring(0, it) }
        var query = ""
        rest.indexOf('?').takeIf { it >= 0 }?.let { query = rest.substring(it + 1); rest = rest.substring(0, it) }
        rest = rest.trimEnd('/')
        val full: String = if (rest.contains('@')) {
            val at = rest.lastIndexOf('@')
            val user = rest.substring(0, at)
            val userDecoded = if (user.contains(':')) decode(user) else runCatching { b64(decode(user)) }.getOrDefault(user)
            userDecoded + "@" + rest.substring(at + 1)
        } else {
            b64(rest)
        }
        val at = full.lastIndexOf('@')
        if (at < 0) return null
        val cred = full.substring(0, at)
        val method = cred.substringBefore(':')
        val password = cred.substringAfter(':', "")
        val u = splitUrl("ss://x@" + full.substring(at + 1) + if (query.isNotEmpty()) "?$query" else "")
        val pluginRaw = u.q("plugin")
        if (method.isBlank() || method.lowercase() in setOf("ssr", "none") && password.isEmpty()) return null
        return Node(
            protocol = Proto.SHADOWSOCKS,
            name = name.ifBlank { "SS ${u.host}" },
            server = u.host,
            port = u.port,
            method = method.lowercase(),
            password = password,
            plugin = pluginRaw.substringBefore(';'),
            pluginOpts = pluginRaw.substringAfter(';', ""),
            network = "tcp",
        )
    }

    private fun parseSocks(link: String): Node? {
        val u = splitUrl(link)
        val cred = if (u.user.isNotEmpty() && !u.user.contains(':')) runCatching { b64(u.user) }.getOrDefault(u.user) else u.user
        return Node(
            protocol = Proto.SOCKS,
            name = u.fragment.ifBlank { "SOCKS ${u.host}" },
            server = u.host, port = u.port,
            username = cred.substringBefore(':', ""),
            password = cred.substringAfter(':', ""),
        )
    }

    // ---------------------------------------------------------------- misc

    /** Reads a full Xray JSON config (one outbound is enough). */
    fun fromXrayJson(text: String, name: String = "Xray JSON"): Node? {
        val o = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        if (o["outbounds"] == null) return null
        return Node(protocol = Proto.XRAY_JSON, name = name, server = "json", port = 1, rawConfig = text)
    }
}

package net.samnet.core

import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.zip.Inflater

/**
 * Share-link forms for the tunnels that run in a sidecar (Sam net's own link formats):
 *  dnstt://PUBKEYHEX@t.example.com?mode=udp|doh|dot&resolver=8.8.8.8:53#name
 *  masterdns://KEY@v.example.com?method=1&resolvers=8.8.8.8,1.1.1.1#name   (also stormdns://, cottendns://)
 *  soar://PUBKEY_B64URL@t.example.com?resolvers=8.8.8.8,1.1.1.1#name
 *  awg://BASE64URL(conf)#name    AmneziaWG .conf
 *  naive+https://user:pass@host:443#name
 *  singbox://BASE64URL(outbound json)#name
 */
object ExtraLinks {
    private fun e(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun b64u(s: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray())
    private fun unb64(s: String) = String(Base64.getUrlDecoder().decode(s.trim().replace('+', '-').replace('/', '_').trimEnd('=')))

    fun parse(scheme: String, link: String): Node? {
        val frag = LinkParser.decode(link.substringAfter('#', ""))
        when (scheme) {
            "awg" -> {
                val text = unb64(link.substring(6).substringBefore('#'))
                return WireGuardConf.parse(text, frag.ifBlank { "AmneziaWG" })
            }
            "singbox" -> {
                val text = unb64(link.substring(10).substringBefore('#'))
                val o = Json.parseToJsonElement(text).jsonObject
                val ob = (o["outbounds"] as? JsonArray)?.firstOrNull()?.jsonObject ?: o
                val server = ob["server"]?.jsonPrimitive?.content ?: "sing-box"
                val port = ob["server_port"]?.jsonPrimitive?.intOrNull ?: 443
                return Node(Proto.SINGBOX_JSON, frag.ifBlank { ob["type"]?.jsonPrimitive?.content ?: "sing-box" }, server, port, rawConfig = ob.toString(),
                    password = ob.toString().hashCode().toString())
            }
        }
        val u = LinkParser.splitUrl(link)
        val name = u.fragment.ifBlank { scheme }
        return when (scheme) {
            "dnstt" -> Node(Proto.DNSTT, name, u.host, 53, publicKey = LinkParser.decode(u.user), network = u.q("mode").ifEmpty { "udp" },
                host = u.q("resolver").ifEmpty { "8.8.8.8:53" }).takeIf { it.publicKey.matches(Regex("[0-9a-fA-F]{64}")) }
            "masterdns", "stormdns", "cottendns" -> Node(
                when (scheme) { "masterdns" -> Proto.MASTERDNS; "stormdns" -> Proto.STORMDNS; else -> Proto.COTTENDNS },
                name, u.host, 53, password = LinkParser.decode(u.user), method = u.q("method").ifEmpty { "1" },
                host = u.q("resolvers").ifEmpty { "8.8.8.8,1.1.1.1,9.9.9.9" })
            "soar" -> Node(Proto.SOAR, name, u.host, 53, publicKey = LinkParser.decode(u.user), host = u.q("resolvers").ifEmpty { "8.8.8.8,1.1.1.1" })
            "naive+https", "naive+quic" -> {
                val user = LinkParser.decode(u.user.substringBefore(':'))
                val pass = LinkParser.decode(u.user.substringAfter(':', ""))
                Node(Proto.NAIVE, name, u.host, if (u.port > 0) u.port else 443, username = user, password = pass,
                    network = if (scheme == "naive+quic") "quic" else "tcp", sni = u.q("sni"))
            }
            else -> null
        }
    }

    fun toLink(n: Node): String? = when (n.protocol) {
        Proto.DNSTT -> "dnstt://${n.publicKey}@${n.server}?mode=${n.network}&resolver=${e(n.host)}#${e(n.name)}"
        Proto.MASTERDNS, Proto.STORMDNS, Proto.COTTENDNS -> "${n.protocol.scheme}://${e(n.password)}@${n.server}?method=${n.method}&resolvers=${e(n.host)}#${e(n.name)}"
        Proto.SOAR -> "soar://${e(n.publicKey)}@${n.server}?resolvers=${e(n.host)}#${e(n.name)}"
        Proto.AMNEZIAWG -> "awg://${b64u(n.rawConfig)}#${e(n.name)}"
        Proto.SINGBOX_JSON -> "singbox://${b64u(n.rawConfig)}#${e(n.name)}"
        Proto.NAIVE -> "naive+${if (n.network == "quic") "quic" else "https"}://${e(n.username)}:${e(n.password)}@${n.server}:${n.port}#${e(n.name)}"
        else -> null
    }
}

/**
 * Amnezia VPN share keys (vpn://...): base64url of a Qt qCompress blob (4-byte length + zlib)
 * holding JSON. We take the AmneziaWG or WireGuard container's config, or an Xray one.
 */
object AmneziaKey {
    fun decode(link: String): String {
        val raw = Base64.getUrlDecoder().decode(link.removePrefix("vpn://").trim().trimEnd('='))
        val inf = Inflater().apply { setInput(raw, 4, raw.size - 4) }
        val out = ByteArrayOutputStream(); val buf = ByteArray(8192)
        while (!inf.finished()) { val r = inf.inflate(buf); if (r == 0 && (inf.needsInput() || inf.needsDictionary())) break; out.write(buf, 0, r) }
        return out.toString("UTF-8")
    }

    fun parse(link: String): Node? {
        val o = Json.parseToJsonElement(decode(link)).jsonObject
        val desc = o["description"]?.jsonPrimitive?.contentOrNull ?: "Amnezia"
        val containers = o["containers"] as? JsonArray ?: return null
        for (c in containers) {
            val co = c.jsonObject
            for (k in listOf("awg", "wireguard", "xray")) {
                val sect = co[k] as? JsonObject ?: continue
                val last = sect["last_config"]?.jsonPrimitive?.contentOrNull ?: continue
                val inner = runCatching { Json.parseToJsonElement(last).jsonObject }.getOrNull()
                val conf = inner?.get("config")?.jsonPrimitive?.contentOrNull ?: last
                if (k == "xray") { LinkParser.fromXrayJson(conf, desc)?.let { return it }; continue }
                WireGuardConf.parse(conf.replace("\$PRIMARY_DNS", "1.1.1.1").replace("\$SECONDARY_DNS", "1.0.0.1"), desc)?.let { return it }
            }
        }
        return null
    }
}

/** A helper program that serves SOCKS5 on 127.0.0.1:[socksPort]. "{dir}" in args is its work dir. */
data class SidecarSpec(
    val bin: String,
    val args: List<String>,
    val socksPort: Int,
    val files: Map<String, String> = emptyMap(),
    val env: Map<String, String> = emptyMap(),
    val readyMs: Int = 20000,
)

object Sidecars {
    private fun toml(m: Map<String, Any>) = m.entries.joinToString("\n") { (k, v) ->
        "$k = " + when (v) { is String -> "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\""; is List<*> -> v.joinToString(", ", "[", "]") { "\"$it\"" }; else -> v.toString() }
    }
    private fun resolvers(s: String) = s.split(',', ' ', '\n').map { it.trim() }.filter { it.isNotEmpty() }

    fun forNode(n: Node, port: Int): SidecarSpec = when (n.protocol) {
        Proto.DNSTT -> {
            val r = n.host
            val modeArgs = when (n.network) {
                "doh" -> listOf("-doh", if (r.startsWith("https://")) r else "https://$r/dns-query")
                "dot" -> listOf("-dot", if (r.contains(':')) r else "$r:853")
                else -> listOf("-udp", if (r.contains(':')) r else "$r:53")
            }
            SidecarSpec("dnstt", modeArgs + listOf("-pubkey", n.publicKey, n.server, "127.0.0.1:$port"), port)
        }
        Proto.MASTERDNS, Proto.STORMDNS, Proto.COTTENDNS -> {
            require(n.password.isNotEmpty() && n.server.isNotEmpty())
            val cfg = toml(linkedMapOf("DOMAINS" to listOf(n.server), "DATA_ENCRYPTION_METHOD" to (n.method.toIntOrNull() ?: 1),
                "ENCRYPTION_KEY" to n.password, "PROTOCOL_TYPE" to "SOCKS5", "LISTEN_IP" to "127.0.0.1", "LISTEN_PORT" to port,
                "SOCKS5_AUTH" to false, "LOCAL_DNS_ENABLED" to false, "LOCAL_DNS_CACHE_PERSIST_TO_FILE" to false, "SAVE_MTU_SERVERS_TO_FILE" to false))
            val bin = when (n.protocol) { Proto.MASTERDNS -> "masterdns"; Proto.STORMDNS -> "stormdns"; else -> "cottendns" }
            SidecarSpec(bin, listOf("-config", "{dir}/client.toml", "-resolvers", "{dir}/resolvers.txt"), port,
                mapOf("client.toml" to cfg, "resolvers.txt" to resolvers(n.host).joinToString("\n")), readyMs = 60000)
        }
        Proto.SOAR -> SidecarSpec("soar", listOf("-zone", n.server, "-pubkey", n.publicKey, "-resolvers", resolvers(n.host).joinToString(","), "-listen", "127.0.0.1:$port"), port)
        Proto.AMNEZIAWG -> SidecarSpec("wireproxy", listOf("-c", "{dir}/wg.conf"), port,
            mapOf("wg.conf" to n.rawConfig.lines().filterNot { it.trim().lowercase().let { l -> l.startsWith("dns") } }.joinToString("\n") +
                "\n\n[Socks5]\nBindAddress = 127.0.0.1:$port\n"))
        else -> throw UnsupportedNode("sidecar ${n.protocol}")
    }

    /** WARP over MASQUE with usque: registers once (config kept in [stateDir]) then serves SOCKS. */
    fun usque(port: Int, stateDir: String, sni: String = "", http2: Boolean = false): SidecarSpec = SidecarSpec(
        "usque", listOf("-c", "$stateDir/usque.json", "socks", "-b", "127.0.0.1", "-p", port.toString()) +
            (if (sni.isNotEmpty()) listOf("-s", sni) else emptyList()) + (if (http2) listOf("--http2") else emptyList()), port, readyMs = 30000)
    fun usqueRegister(stateDir: String) = listOf("-c", "$stateDir/usque.json", "register", "-a")

    /** The Rust WARP engine (MASQUE / WireGuard / gool / masque-in-masque, optional exit country). */
    fun warpEngine(port: Int, stateDir: String, protocol: String = "masque", exitCountry: String = "", noize: String = "", extra: List<String> = emptyList()): SidecarSpec =
        SidecarSpec("aether", buildList {
            addAll(listOf("--bind", "127.0.0.1:$port", "--protocol", protocol, "--config", "$stateDir/warp-engine.toml", "--quick-reconnect", "--turbo", "-4"))
            if (exitCountry.isNotEmpty()) { add("--exit-loc"); add(exitCountry) }
            if (noize.isNotEmpty()) { add("--noize"); add(noize) }
            addAll(extra)
        }, port, env = mapOf("HOME" to stateDir, "NO_COLOR" to "1"), readyMs = 90000)

    /** Psiphon with the public sample client identifiers from the open-source psiphon-tunnel-core. */
    fun psiphon(port: Int, stateDir: String, region: String = ""): SidecarSpec {
        val cfg = buildJsonObject {
            put("LocalSocksProxyPort", port); put("LocalHttpProxyPort", 0)
            put("PropagationChannelId", "FFFFFFFFFFFFFFFF"); put("SponsorId", "FFFFFFFFFFFFFFFF")
            put("RemoteServerListDownloadFilename", "remote_server_list")
            put("RemoteServerListSignaturePublicKey", PSIPHON_RSL_KEY)
            put("RemoteServerListUrl", "https://s3.amazonaws.com//psiphon/web/mjr4-p23r-puwl/server_list_compressed")
            put("DataRootDirectory", stateDir); put("EstablishTunnelTimeoutSeconds", 0)
            put("ClientPlatform", "Android_Samnet"); put("NetworkID", "samnet")
            if (region.isNotEmpty()) put("EgressRegion", region)
        }
        return SidecarSpec("psiphon", listOf("-config", "{dir}/psiphon.json"), port, mapOf("psiphon.json" to cfg.toString()), readyMs = 90000)
    }

    const val PSIPHON_RSL_KEY = "MIICIDANBgkqhkiG9w0BAQEFAAOCAg0AMIICCAKCAgEAt7Ls+/39r+T6zNW7GiVpJfzq/xvL9SBH5rIFnk0RXYEYavax3WS6HOD35eTAqn8AniOwiH+DOkvgSKF2caqk/y1dfq47Pdymtwzp9ikpB1C5OfAysXzBiwVJlCdajBKvBZDerV1cMvRzCKvKwRmvDmHgphQQ7WfXIGbRbmmk6opMBh3roE42KcotLFtqp0RRwLtcBRNtCdsrVsjiI1Lqz/lH+T61sGjSjQ3CHMuZYSQJZo/KrvzgQXpkaCTdbObxHqb6/+i1qaVOfEsvjoiyzTxJADvSytVtcTjijhPEV6XskJVHE1Zgl+7rATr/pDQkw6DPCNBS1+Y6fy7GstZALQXwEDN/qhQI9kWkHijT8ns+i1vGg00Mk/6J75arLhqcodWsdeG/M/moWgqQAnlZAGVtJI1OgeF5fsPpXu4kctOfuZlGjVZXQNW34aOzm8r8S0eVZitPlbhcPiR4gT/aSMz/wd8lZlzZYsje/Jr8u/YtlwjjreZrGRmG8KMOzukV3lLmMppXFMvl4bxv6YFEmIuTsOhbLTwFgh7KYNjodLj/LsqRVfwz31PgWQFTEPICV7GCvgVlPRxnofqKSjgTWI4mxDhBpVcATvaoBl1L/6WLbFvBsoAUBItWwctO2xalKxF5szhGm8lccoc5MZr8kfE0uxMgsxz4er68iCID+rsCAQM="
}

/** Tor configuration shared by the Android TorService and the Linux check. */
object TorConf {
    const val SNOWFLAKE = "snowflake 192.0.2.3:80 2B280B23E1107BB62ABFC40DDCC8824814F80A72 fingerprint=2B280B23E1107BB62ABFC40DDCC8824814F80A72 url=https://1098762253.rsc.cdn77.org/ fronts=www.cdn77.com,www.phpmyadmin.net ice=stun:stun.antisip.com:3478,stun:stun.epygi.com:3478,stun:stun.uls.co.za:3478,stun:stun.voipgate.com:3478,stun:stun.mixvoip.com:3478,stun:stun.nextcloud.com:3478,stun:stun.bethesda.net:3478,stun:stun.nextcloud.com:443 utls-imitate=hellorandomizedalpn"

    /** Built-in bridges as published by Tor's circumvention settings API; falls back to snowflake. */
    fun builtinBridges(kind: String): List<String> = runCatching {
        val o = Json.parseToJsonElement(Net.get("https://bridges.torproject.org/moat/circumvention/builtin", 15000)).jsonObject
        (o[kind] as? JsonArray)?.map { it.jsonPrimitive.content } ?: emptyList()
    }.getOrDefault(emptyList()).ifEmpty { if (kind == "snowflake") listOf(SNOWFLAKE) else emptyList() }

    fun torrc(socksPort: Int, dataDir: String, bridges: List<String>, lyrebird: String, snowflake: String): String = buildString {
        appendLine("SocksPort 127.0.0.1:$socksPort")
        if (dataDir.isNotEmpty()) appendLine("DataDirectory $dataDir")
        appendLine("AvoidDiskWrites 1")
        if (bridges.isNotEmpty()) {
            appendLine("UseBridges 1")
            appendLine("ClientTransportPlugin obfs4,meek_lite,webtunnel exec $lyrebird")
            appendLine("ClientTransportPlugin snowflake exec $snowflake")
            bridges.forEach { appendLine("Bridge $it") }
        }
    }
}

/** Starts sidecars as child processes. [binPath] maps a logical name to the executable. */
class SidecarHost(private val binPath: (String) -> String, private val workDir: File, private val dns: List<String> = emptyList()) {
    class Running(val process: Process, val spec: SidecarSpec, val log: File) {
        val alive get() = process.isAlive
        fun stop() { process.destroy(); if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly() }
        fun tail(n: Int = 400) = runCatching { log.readText().takeLast(n) }.getOrDefault("")
    }

    fun run(bin: String, args: List<String>, dir: File, timeoutSec: Long = 60): String {
        dir.mkdirs()
        val p = ProcessBuilder(listOf(binPath(bin)) + args).directory(dir).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor(timeoutSec, TimeUnit.SECONDS)
        return out
    }

    fun start(spec: SidecarSpec): Running {
        val dir = File(workDir, "${spec.bin}-${spec.socksPort}").apply { mkdirs() }
        spec.files.forEach { (k, v) -> File(dir, k).writeText(v) }
        val args = spec.args.map { it.replace("{dir}", dir.absolutePath) }
        val log = File(dir, "log.txt")
        val pb = ProcessBuilder(listOf(binPath(spec.bin)) + args).directory(dir).redirectErrorStream(true).redirectOutput(log)
        if (dns.isNotEmpty()) pb.environment()["SAMNET_DNS"] = dns.joinToString(",")
        pb.environment().putAll(spec.env)
        val p = pb.start()
        val r = Running(p, spec, log)
        val until = System.currentTimeMillis() + spec.readyMs
        while (System.currentTimeMillis() < until) {
            if (!p.isAlive) throw IllegalStateException("${spec.bin} exited: " + r.tail(300))
            if (portOpen(spec.socksPort)) return r
            Thread.sleep(200)
        }
        r.stop(); throw IllegalStateException("${spec.bin} did not open its port: " + r.tail(300))
    }

    companion object {
        fun portOpen(port: Int) = runCatching { Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 300) }; true }.getOrDefault(false)
    }
}

/** A real URL request through a local SOCKS5 port; the time of a good answer in ms, or null. */
object SocksProbe {
    fun delay(port: Int, url: String = "https://www.gstatic.com/generate_204", timeoutMs: Int = 10000, tries: Int = 2): Int? {
        repeat(tries) {
            val t0 = System.nanoTime()
            val ok = runCatching {
                val c = java.net.URL(url).openConnection(Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved("127.0.0.1", port))) as java.net.HttpURLConnection
                c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs; c.instanceFollowRedirects = false
                c.setRequestProperty("User-Agent", Net.UA)
                val code = c.responseCode; c.disconnect(); code in 200..399
            }.getOrDefault(false)
            if (ok) return ((System.nanoTime() - t0) / 1_000_000).toInt().coerceAtLeast(1)
        }
        return null
    }

    /** Body of a GET through the port (used for exit checks of sidecar methods). */
    fun get(port: Int, url: String, timeoutMs: Int = 10000): String? = runCatching {
        val c = java.net.URL(url).openConnection(Proxy(Proxy.Type.SOCKS, InetSocketAddress.createUnresolved("127.0.0.1", port))) as java.net.HttpURLConnection
        c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs
        c.inputStream.bufferedReader().readText().also { c.disconnect() }
    }.getOrNull()
}

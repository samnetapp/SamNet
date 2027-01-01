package net.samnet.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Real end-to-end checks of every sidecar on Linux with the same source builds as the APK.
 * Set SAMNET_BIN to a folder of linux binaries (dnstt, masterdns, ..., plus *-server), and
 * SAMNET_SIDECARS to a comma list of what to run (dnstt,masterdns,stormdns,cottendns,soar,awg,usque,warpengine,psiphon,tor,naive).
 * Every check makes a real HTTPS request through the tunnel.
 */
class SidecarLiveTest {
    private val binDir = System.getenv("SAMNET_BIN") ?: ""
    private val which = (System.getenv("SAMNET_SIDECARS") ?: "").split(',').map { it.trim() }.toSet()
    private val work = File("/tmp/samnet-sc").apply { mkdirs() }
    private val host = SidecarHost({ "$binDir/$it" }, work)
    private fun want(k: String) = binDir.isNotEmpty() && k in which

    private fun server(vararg cmd: String, dir: File = work): Process =
        ProcessBuilder(*cmd).directory(dir).redirectErrorStream(true).redirectOutput(File(dir, "srv-${File(cmd[0]).name}.log")).start()

    private fun check(label: String, n: Node?, port: Int): Int? {
        requireNotNull(n) { "$label: link did not parse" }
        val r = host.start(Sidecars.forNode(n, port))
        try {
            val d = SocksProbe.delay(port, timeoutMs = 20000, tries = 3)
            println("RESULT $label: ${d ?: "FAIL"} ms  (link ${ExtraLinks.toLink(n)?.take(60)})")
            if (d == null) println(r.tail(800))
            return d
        } finally { r.stop() }
    }

    /** A plain SOCKS5 exit for servers that forward to one (dnstt). */
    private fun socksExit(port: Int): Process {
        val cfg = File(work, "exit.json").apply { writeText("""{"log":{"level":"warn"},"inbounds":[{"type":"socks","listen":"127.0.0.1","listen_port":$port}],"outbounds":[{"type":"direct"}]}""") }
        return server("$binDir/sing-box", "run", "-c", cfg.absolutePath).also { Thread.sleep(800) }
    }

    @Test fun dnstt() {
        assumeTrue(want("dnstt"))
        val d = File(work, "dnstt").apply { mkdirs() }
        ProcessBuilder("$binDir/dnstt-server", "-gen-key", "-privkey-file", "k", "-pubkey-file", "p").directory(d).start().waitFor()
        val exit = socksExit(17090)
        val s = server("$binDir/dnstt-server", "-udp", "127.0.0.1:15300", "-privkey-file", "k", "t.test", "127.0.0.1:17090", dir = d)
        Thread.sleep(500)
        try {
            val pub = File(d, "p").readText().trim()
            val n = LinkParser.parse("dnstt://$pub@t.test?mode=udp&resolver=127.0.0.1:15300#lab")
            assert(check("DNSTT", n, 17101) != null)
        } finally { s.destroy(); exit.destroy() }
    }

    private fun masterFamily(bin: String, scheme: String, udp: Int, port: Int) {
        val d = File(work, bin).apply { deleteRecursively(); mkdirs() }
        File(d, "server_config.toml").writeText("DOMAIN = [\"t.test\"]\nPROTOCOL_TYPE = \"SOCKS5\"\nUDP_HOST = \"127.0.0.1\"\nUDP_PORT = $udp\nDATA_ENCRYPTION_METHOD = 1\nENCRYPTION_KEY_FILE = \"encrypt_key.txt\"\n")
        val s = server("$binDir/$bin-server", "-config", File(d, "server_config.toml").absolutePath, dir = d)
        try {
            var key = ""
            repeat(50) { if (key.isEmpty()) { Thread.sleep(200); key = File(d, "encrypt_key.txt").takeIf { it.exists() }?.readText()?.trim() ?: "" } }
            require(key.isNotEmpty()) { "$bin server wrote no key: " + File(d, "srv-$bin-server.log").readText().takeLast(500) }
            val n = LinkParser.parse("$scheme://$key@t.test?method=1&resolvers=127.0.0.1:$udp#lab")
            assert(check(bin, n, port) != null)
        } finally { s.destroy() }
    }

    @Test fun masterdns() { assumeTrue(want("masterdns")); masterFamily("masterdns", "masterdns", 15301, 17102) }
    @Test fun stormdns() { assumeTrue(want("stormdns")); masterFamily("stormdns", "stormdns", 15302, 17103) }
    @Test fun cottendns() { assumeTrue(want("cottendns")); masterFamily("cottendns", "cottendns", 15303, 17104) }

    @Test fun soar() {
        assumeTrue(want("soar"))
        val d = File(work, "soar").apply { mkdirs() }
        val out = ProcessBuilder("$binDir/soar-server", "keygen").directory(d).redirectErrorStream(true).start().inputStream.bufferedReader().readText()
        println(out)
        val lines = out.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val priv = lines.first { it.startsWith("priv", true) }.split(Regex("[\\s:]+")).last()
        val pub = lines.first { it.startsWith("pub", true) }.split(Regex("[\\s:]+")).last()
        File(d, "key").writeText(priv)
        val s = server("$binDir/soar-server", "-zone", "t.test", "-key-file", "key", "-listen", "127.0.0.1:15304", "-allow-ports", "any", dir = d)
        Thread.sleep(500)
        try {
            val n = Node(Proto.SOAR, "lab", "t.test", 53, publicKey = pub, host = "127.0.0.1:15304")
            val back = LinkParser.parse(ExtraLinks.toLink(n)!!)
            assert(check("Soar", back, 17105) != null)
        } finally { s.destroy() }
    }

    @Test fun amneziawgOverWarp() {
        assumeTrue(want("awg"))
        val a = WarpApi.register()
        val conf = """
            [Interface]
            PrivateKey = ${a.privateKey}
            Address = ${a.v4}/32
            Jc = 4
            Jmin = 40
            Jmax = 70
            MTU = 1280
            [Peer]
            PublicKey = ${a.peerPublicKey}
            AllowedIPs = 0.0.0.0/0
            Endpoint = 162.159.192.1:2408
        """.trimIndent()
        val n = WireGuardConf.parse(conf, "awg-warp")
        assert(n?.protocol == Proto.AMNEZIAWG)
        val back = LinkParser.parse(ExtraLinks.toLink(n!!)!!)
        assert(check("AmneziaWG(WARP)", back, 17106) != null)
    }

    @Test fun usqueMasque() {
        assumeTrue(want("usque"))
        val d = File(work, "usque").apply { mkdirs() }
        if (!File(d, "usque.json").exists()) println(host.run("usque", Sidecars.usqueRegister(d.absolutePath), d))
        val r = host.start(Sidecars.usque(17107, d.absolutePath))
        try { val x = SocksProbe.delay(17107, timeoutMs = 20000, tries = 4); println("RESULT MASQUE(usque): ${x ?: "FAIL"}"); if (x == null) println(r.tail(800)); assert(x != null) } finally { r.stop() }
    }

    @Test fun warpEngine() {
        assumeTrue(want("warpengine"))
        val d = File(work, "we").apply { mkdirs() }
        for (proto in listOf("masque", "wg", "gool")) {
            val r = runCatching { host.start(Sidecars.warpEngine(17108, d.absolutePath, proto)) }.onFailure { println("RESULT warp-engine $proto: start failed ${it.message}") }.getOrNull() ?: continue
            try {
                val x = SocksProbe.delay(17108, timeoutMs = 20000, tries = 4)
                val trace = SocksProbe.get(17108, "https://www.cloudflare.com/cdn-cgi/trace")?.lines()?.filter { it.startsWith("warp=") || it.startsWith("loc=") }
                println("RESULT warp-engine $proto: ${x ?: "FAIL"} ms $trace"); if (x == null) println(r.tail(800))
            } finally { r.stop(); Thread.sleep(500) }
        }
    }

    @Test fun psiphon() {
        assumeTrue(want("psiphon"))
        val d = File(work, "psiphon").apply { mkdirs() }
        val spec = Sidecars.psiphon(17109, d.absolutePath)
        val r = host.start(spec.copy(readyMs = 100000))
        try {
            var x: Int? = null
            val until = System.currentTimeMillis() + 90000
            while (x == null && System.currentTimeMillis() < until) { x = SocksProbe.delay(17109, timeoutMs = 15000, tries = 1); if (x == null) Thread.sleep(3000) }
            println("RESULT Psiphon: ${x ?: "FAIL"}"); if (x == null) println(r.tail(1500)); assert(x != null)
        } finally { r.stop() }
    }

    @Test fun openvpnVpnGate() {
        assumeTrue(want("openvpn"))
        val nodes = VpnGate.parse(Net.get(VpnGate.URL, 30000), 60).map { it.second }
        println("VPN Gate profiles: ${nodes.size}")
        var ok = 0
        SingBoxBatchProber("$binDir/sing-box", File(work, "sbovpn"), timeoutMs = 15000).test(nodes) { i, d -> if (d != null) ok++; println("RESULT OpenVPN ${nodes[i].name} ${nodes[i].rawConfig.lines().firstOrNull { it.startsWith("proto") }}: ${d ?: "FAIL"}") }
        println("RESULT OpenVPN working: $ok/${nodes.size}")
    }

    /** The Direct (fragment) and SNI modes as the app builds them, run by the Linux Xray binary. */
    @Test fun xrayModes() {
        assumeTrue(want("xraymodes"))
        val xray = System.getenv("SAMNET_XRAY") ?: return
        val rule = kotlinx.serialization.json.buildJsonObject { put("domain", kotlinx.serialization.json.buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("domain:gstatic.com")) }); put("outboundTag", kotlinx.serialization.json.JsonPrimitive("sni-frag")) }
        val plans = mapOf(
            "direct" to XrayConfig.tunnel(listOf(XrayConfig.fragmentFreedom("proxy")), TunnelOptions(socksPort = 17120), false),
            "sni" to XrayConfig.tunnel(listOf(kotlinx.serialization.json.buildJsonObject { put("tag", kotlinx.serialization.json.JsonPrimitive("proxy")); put("protocol", kotlinx.serialization.json.JsonPrimitive("freedom")) }),
                TunnelOptions(socksPort = 17120), false, listOf(XrayConfig.fragmentFreedom("sni-frag")), listOf(rule)),
        )
        for ((k, cfg) in plans) {
            val f = File(work, "xm-$k.json").apply { writeText(cfg) }
            val p = server(xray, "run", "-c", f.absolutePath)
            Thread.sleep(1200)
            try { val d = SocksProbe.delay(17120, timeoutMs = 10000); println("RESULT Xray mode $k: ${d ?: "FAIL"}"); if (d == null) println(File(work, "srv-xray.log").readText().takeLast(500)) } finally { p.destroy(); p.waitFor(2, TimeUnit.SECONDS) }
        }
    }

    @Test fun torBridges() {
        assumeTrue(want("tor"))
        for (kind in listOf("none", "snowflake", "obfs4")) {
            val d = File(work, "tor-$kind").apply { deleteRecursively(); mkdirs() }
            val bridges = if (kind == "none") emptyList() else TorConf.builtinBridges(kind).take(6)
            File(d, "torrc").writeText(TorConf.torrc(17110, d.absolutePath, bridges, "$binDir/lyrebird", "$binDir/snowflake"))
            val p = server("/usr/sbin/tor", "-f", File(d, "torrc").absolutePath, dir = d)
            try {
                var x: Int? = null
                val until = System.currentTimeMillis() + 100000
                while (x == null && System.currentTimeMillis() < until) { Thread.sleep(4000); if (SidecarHost.portOpen(17110)) x = SocksProbe.delay(17110, timeoutMs = 15000, tries = 1) }
                println("RESULT Tor $kind (${bridges.size} bridges): ${x ?: "FAIL"}")
                if (x == null) println(File(d, "srv-tor.log").readText().takeLast(800))
            } finally { p.destroy(); p.waitFor(3, TimeUnit.SECONDS) }
        }
    }
}

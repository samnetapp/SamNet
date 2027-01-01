package net.samnet.core

import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.json.*

/**
 * Pre-release check on real networks: collects free configs with the app's own code, then runs
 * them through the real Linux Xray and sing-box cores. Enabled with SAMNET_LIVE=<cores dir>.
 */
class LiveTest {
    private val cores = System.getenv("SAMNET_LIVE")?.takeIf { it.isNotEmpty() }

    /** Xray binary with one SOCKS inbound per node; a node works when generate_204 comes back through it. */
    private fun xrayBatch(nodes: List<Node>, onResult: (Int, Int?) -> Unit) {
        val base = freePort().coerceAtMost(40000)
        val outs = nodes.mapIndexed { i, n -> XrayConfig.outbound(n, "p$i") }
        val cfg = buildJsonObject {
            putJsonObject("log") { put("loglevel", "none") }
            putJsonArray("inbounds") { nodes.indices.forEach { i -> addJsonObject { put("tag", "in$i"); put("protocol", "socks"); put("listen", "127.0.0.1"); put("port", base + i) } } }
            putJsonArray("outbounds") { outs.forEach { add(it) } }
            putJsonObject("routing") { putJsonArray("rules") { nodes.indices.forEach { i -> addJsonObject { put("inboundTag", buildJsonArray { add("in$i") }); put("outboundTag", "p$i") } } } }
        }
        val f = File.createTempFile("xray", ".json").apply { writeText(cfg.toString()) }
        val p = ProcessBuilder("$cores/xray-linux/xray", "run", "-c", f.path).redirectErrorStream(true).redirectOutput(File("/tmp/xlive.log")).start()
        Thread.sleep(1500)
        if (!p.isAlive) {
            f.delete()
            if (nodes.size == 1) { onResult(0, null); return }
            val h = nodes.size / 2
            xrayBatch(nodes.take(h), onResult)
            xrayBatch(nodes.drop(h)) { i, d -> onResult(i + h, d) }
            return
        }
        ParallelTester.run(nodes, { n ->
            val i = nodes.indexOf(n)
            var best: Int? = null
            repeat(2) {
                runCatching {
                    val c = java.net.URL("https://www.gstatic.com/generate_204").openConnection(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", base + i))) as java.net.HttpURLConnection
                    c.connectTimeout = 6000; c.readTimeout = 6000 // same 6 s the app uses
                    val t = System.nanoTime(); val code = c.responseCode; c.disconnect()
                    if (code == 204 || code == 200) { val d = ((System.nanoTime() - t) / 1e6).toInt(); best = minOf(best ?: d, d) }
                }
                if (best == null) return@repeat
            }
            best
        }, 24, AtomicBoolean(false), onResult)
        p.destroy(); f.delete()
    }

    @Test fun collectAndTest() {
        assumeTrue(cores != null)
        val sources = DefaultSources.all.filter { it.enabled }
        val t0 = System.currentTimeMillis()
        val r = Collector.collect(sources, limitPerSource = 30)
        println("collect took ${System.currentTimeMillis() - t0} ms")
        val t1 = System.currentTimeMillis()
        println("collected ${r.links.size} unique; per source ${r.perSource}; errors ${r.errors}")
        val nodes = r.links.map { it.second }.take(120) // the app's default cap per round
        val x = nodes.filter { EngineRouter.engineFor(it) == CoreEngine.XRAY && it.protocol != Proto.XRAY_JSON }
        val s = nodes.filter { EngineRouter.engineFor(it) == CoreEngine.SINGBOX }
        val ok = java.util.concurrent.ConcurrentHashMap<String, Int>()
        x.chunked(100).forEach { ch -> xrayBatch(ch) { i, d -> println("XRES ${ch[i].protocol} ${ch[i].network} ${ch[i].security} -> $d"); if (d != null) ok["X " + ch[i].protocol + " " + ch[i].network + " " + ch[i].security] = (ok["X " + ch[i].protocol + " " + ch[i].network + " " + ch[i].security] ?: 0) + 1 } }
        var sOk = 0
        SingBoxBatchProber("$cores/sing-box-1.14.13-linux-arm64/sing-box", File("/tmp/sbprobe"), timeoutMs = 6000, parallel = 16).test(s) { i, d -> println("SRES ${s[i].protocol} ${s[i].network} -> $d"); if (d != null) { synchronized(this) { sOk++ }; ok.merge("S " + s[i].protocol, 1, Int::plus) } }
        println("xray tested ${x.size}, sing-box tested ${s.size}, sing-box working $sOk")
        println("WORKING by kind: " + ok.toSortedMap())
        println("RESULT free configs: tested ${x.size + s.size} of ${r.links.size} collected, working ${ok.values.sum()}, test took ${System.currentTimeMillis() - t1} ms, sources ok ${r.perSource.size}, failed ${r.errors.keys}")
    }

    @Test fun warp() {
        assumeTrue(cores != null)
        val a = WarpApi.register()
        println("warp registered ${a.id.take(6)} type=${a.accountType} reserved=${a.reserved}")
        val b = WarpApi.register()
        val single = XrayConfig.outbound(WarpApi.node(a), "proxy")
        val ww = WarpApi.warpInWarp(a, b)
        for ((label, outs) in listOf("WARP" to listOf(single), "WARP-in-WARP" to ww)) {
            val cfg = buildJsonObject {
                putJsonArray("inbounds") { addJsonObject { put("tag", "in"); put("protocol", "socks"); put("listen", "127.0.0.1"); put("port", 18111) } }
                putJsonArray("outbounds") { outs.forEach { add(it) } }
            }
            val f = File.createTempFile("warp", ".json").apply { writeText(cfg.toString()) }
            val p = ProcessBuilder("$cores/xray-linux/xray", "run", "-c", f.path).redirectErrorStream(true).redirectOutput(File("/tmp/wlive.log")).start()
            Thread.sleep(2000)
            val t = runCatching {
                val c = java.net.URL("https://www.cloudflare.com/cdn-cgi/trace").openConnection(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", 18111))) as java.net.HttpURLConnection
                c.connectTimeout = 10000; c.readTimeout = 10000; c.inputStream.readBytes().decodeToString()
            }.getOrElse { "ERR $it" }
            println("$label -> " + t.lines().filter { it.startsWith("warp=") || it.startsWith("loc=") || it.startsWith("ERR") }.joinToString(" "))
            p.destroy(); f.delete()
        }
    }
}

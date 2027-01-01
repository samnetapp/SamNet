package net.samnet.core

import kotlinx.serialization.json.*
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Measures a real HTTP round trip through one node. Null means it did not work. */
fun interface Prober {
    fun delay(node: Node): Int?
}

fun freePort(): Int = ServerSocket(0).use { it.localPort }

/**
 * Runs the sing-box binary with many outbounds and asks its clash API for a real URL test on each.
 * Works the same on Android (the bundled binary) and on Linux (for the pre-release check).
 */
class SingBoxBatchProber(
    private val binary: String,
    private val workDir: File,
    private val url: String = "https://www.gstatic.com/generate_204",
    private val timeoutMs: Int = 8000,
    private val parallel: Int = 12,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun test(nodes: List<Node>, cancelled: AtomicBoolean = AtomicBoolean(false), onResult: (Int, Int?) -> Unit) {
        val idx = nodes.indices.toList()
        idx.chunked(40).forEach { chunk -> if (!cancelled.get()) runChunk(nodes, chunk, cancelled, onResult) }
    }

    private fun runChunk(all: List<Node>, chunk: List<Int>, cancelled: AtomicBoolean, onResult: (Int, Int?) -> Unit) {
        // drop nodes sing-box would refuse before starting it
        val buildable = chunk.filter { runCatching { SingBoxConfig.outbound(all[it], "x") }.isSuccess }
        (chunk - buildable.toSet()).forEach { onResult(it, null) }
        if (buildable.isEmpty()) return
        val api = freePort()
        val cfg = SingBoxConfig.sidecar(buildable.map { all[it] }, freePort(), api, false, url)
        workDir.mkdirs()
        val f = File(workDir, "probe-$api.json").apply { writeText(cfg) }
        val p = ProcessBuilder(binary, "run", "-c", f.absolutePath, "-D", workDir.absolutePath)
            .redirectErrorStream(true).redirectOutput(File(workDir, "probe-$api.log")).start()
        try {
            var up = false
            repeat(50) { if (!up) { Thread.sleep(100); up = runCatching { Net.request("http://127.0.0.1:$api/", timeoutMs = 500, viaProxy = false).code in 200..499 }.getOrDefault(false) } }
            if (!up) {
                // a node the config check did not catch: split and retry
                p.destroy()
                if (buildable.size == 1) { onResult(buildable[0], null); return }
                val half = buildable.size / 2
                runChunk(all, buildable.take(half), cancelled, onResult)
                runChunk(all, buildable.drop(half), cancelled, onResult)
                return
            }
            // OpenVPN (an endpoint, not an outbound) needs its session up before the first request
            if (buildable.any { all[it].protocol == Proto.OPENVPN }) Thread.sleep(7000)
            val pool = Executors.newFixedThreadPool(parallel)
            buildable.mapIndexed { i, n ->
                pool.submit(Callable {
                    if (cancelled.get()) return@Callable
                    onResult(n, delayOf("n$i", api))
                })
            }.forEach { runCatching { it.get() } }
            pool.shutdown()
        } finally {
            p.destroy()
            if (!p.waitFor(2, TimeUnit.SECONDS)) p.destroyForcibly()
            f.delete()
        }
    }

    private fun delayOf(tag: String, api: Int): Int? {
        repeat(2) { attempt ->
            if (attempt > 0) Thread.sleep(1500)
            val r = runCatching {
                Net.request("http://127.0.0.1:$api/proxies/$tag/delay?timeout=$timeoutMs&url=" + java.net.URLEncoder.encode(url, "UTF-8"), timeoutMs = timeoutMs + 3000, viaProxy = false)
            }.getOrNull()
            if (r != null && r.code == 200) {
                val d = runCatching { json.parseToJsonElement(r.text).jsonObject["delay"]?.jsonPrimitive?.int }.getOrNull()
                if (d != null && d > 0) return d
            }
        }
        return null
    }
}

/** Tests many nodes with a per-node prober in parallel. */
object ParallelTester {
    fun run(nodes: List<Node>, prober: Prober, parallel: Int, cancelled: AtomicBoolean, onResult: (Int, Int?) -> Unit) {
        val pool = Executors.newFixedThreadPool(parallel)
        nodes.indices.map { i ->
            pool.submit(Callable {
                if (cancelled.get()) return@Callable
                val d = runCatching { prober.delay(nodes[i]) }.getOrNull()
                onResult(i, d?.takeIf { it > 0 })
            })
        }.forEach { runCatching { it.get() } }
        pool.shutdown()
    }
}

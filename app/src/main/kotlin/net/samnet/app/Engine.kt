package net.samnet.app

import android.content.Context
import android.net.ConnectivityManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import libv2ray.Libv2ray
import net.samnet.core.*
import java.io.File
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Core setup, real config tests, free-config refresh, subscriptions and the admin manifest. */
object Engine {
    const val TEST_URL = "https://www.gstatic.com/generate_204"
    lateinit var app: Context
    fun bin(name: String) = app.applicationInfo.nativeLibraryDir + "/lib$name.so"
    val singBox: String get() = bin("singbox")

    val progress = MutableStateFlow<Pair<Int, Int>?>(null)
    val status = MutableStateFlow("")
    val log = MutableStateFlow<List<String>>(emptyList())
    private val busy = AtomicBoolean(false)
    @Volatile private var geo: GeoIp? = null
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun note(s: String) { log.value = (log.value + "${java.time.LocalTime.now().withNano(0)}  $s").takeLast(200) }

    fun init(ctx: Context) {
        app = ctx.applicationContext
        val dir = File(app.filesDir, "geo").apply { mkdirs() }
        for (f in listOf("geoip.dat", "geosite.dat")) {
            val out = File(dir, f)
            if (!out.exists() || out.length() == 0L) runCatching { app.assets.open(f).use { i -> out.outputStream().use { i.copyTo(it) } } }
        }
        Libv2ray.initCoreEnv(dir.absolutePath, "")
        Collector.fallback = { url -> val s = Store.settings.value; if (s.useRelay && s.relayId.isNotBlank()) AppsScriptRelay.fetch(s.relayId, url, s.relayFront) else throw java.io.IOException("no relay") }
    }

    /** The phone's own DNS servers, handed to Go sidecars (Android has no /etc/resolv.conf). */
    fun systemDns(): List<String> = runCatching {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        cm.getLinkProperties(cm.activeNetwork)?.dnsServers?.mapNotNull { it.hostAddress }?.filter { !it.startsWith("172.19.") }?.map { if (it.contains(':')) "[$it]:53" else "$it:53" }
    }.getOrNull().orEmpty() + listOf("8.8.8.8:53", "1.1.1.1:53")

    fun sidecarHost() = SidecarHost(::bin, File(app.filesDir, "sc"), systemDns())

    private fun country(n: Node, fallback: String): String {
        if (geo == null) synchronized(this) { if (geo == null) geo = runCatching { File(app.filesDir, "geo/geoip.dat").inputStream().let { GeoIp.load(it) } }.getOrNull() }
        val ip = runCatching { InetAddress.getByName(n.server).hostAddress }.getOrNull() ?: return fallback
        return geo?.country(ip) ?: fallback
    }

    /** Real URL test through the core: Xray probe, sing-box batch, or the sidecar itself. */
    fun testNodes(nodes: List<Node>, cancel: AtomicBoolean, onResult: (Int, Int?) -> Unit) {
        val x = nodes.indices.filter { EngineRouter.engineFor(nodes[it]) == CoreEngine.XRAY }
        val s = nodes.indices.filter { EngineRouter.engineFor(nodes[it]) == CoreEngine.SINGBOX }
        val c = nodes.indices.filter { EngineRouter.engineFor(nodes[it]) == CoreEngine.SIDECAR }
        val t1 = Thread {
            ParallelTester.run(x.map { nodes[it] }, { n ->
                val cfg = XrayConfig.probe(XrayConfig.outbound(n, "proxy"))
                Libv2ray.measureOutboundDelay(cfg, TEST_URL, 6).toInt().takeIf { it > 0 }
                    ?: Libv2ray.measureOutboundDelay(cfg, TEST_URL, 6).toInt() // one retry: a first handshake can time out
            }, 24, cancel) { i, d -> onResult(x[i], d) }
        }
        val t2 = Thread {
            runCatching {
                SingBoxBatchProber(singBox, File(app.cacheDir, "sb"), TEST_URL, timeoutMs = 6000, parallel = 16).test(s.map { nodes[it] }, cancel) { i, d -> onResult(s[i], d) }
            }.onFailure { s.forEach { onResult(it, null) } }
        }
        val t3 = Thread {
            val host = sidecarHost(); val port = AtomicInteger(22000)
            ParallelTester.run(c.map { nodes[it] }, { n ->
                val p = port.getAndIncrement()
                val r = host.start(Sidecars.forNode(n, p))
                try { SocksProbe.delay(p, TEST_URL, 12000, 2) } finally { r.stop() }
            }, 3, cancel) { i, d -> onResult(c[i], d) }
        }
        t1.start(); t2.start(); t3.start(); t1.join(); t2.join(); t3.join()
    }

    /** Tests saved profiles, writes ping/country back, and drops dead free or admin configs. */
    fun testProfiles(ids: Set<String>?, cancel: AtomicBoolean = AtomicBoolean(false)) {
        if (!busy.compareAndSet(false, true)) return
        try {
            val list = Store.profiles.value.filter { ids == null || it.id in ids }
            val nodes = list.map { it.node() }
            val valid = list.indices.filter { nodes[it] != null }
            val done = AtomicInteger(0)
            progress.value = 0 to valid.size
            val res = ConcurrentHashMap<String, Int>()
            val countries = ConcurrentHashMap<String, String>()
            testNodes(valid.map { nodes[it]!! }, cancel) { i, d ->
                val p = list[valid[i]]
                res[p.id] = d ?: -2
                if (d != null) countries[p.id] = country(nodes[valid[i]]!!, p.country)
                progress.value = done.incrementAndGet() to valid.size
            }
            val now = System.currentTimeMillis()
            Store.updateProfiles { cur ->
                cur.mapNotNull { p ->
                    val r = res[p.id] ?: return@mapNotNull p
                    if (r < 0 && p.group == "free") null
                    else p.copy(ping = r, fails = if (r < 0) p.fails + 1 else 0, testedAt = now, country = countries[p.id] ?: p.country)
                }
            }
        } finally { progress.value = null; busy.set(false) }
    }

    /** Collects from every open source, keeps a capped newest batch, really tests it and keeps only working ones. */
    fun refreshFree(): Int {
        status.value = "collect"
        val extra = Store.manifest.value.items.filter { it.kind == "source" }.map {
            FreeSource("admin-${it.id}", it.name, it.value, if (it.value.contains("t.me/s/")) "tg" else "sub", builtIn = false)
        }
        val r = Collector.collect(DefaultSources.all + extra, limitPerSource = 30)
        note("collected ${r.links.size} from ${r.perSource.size} sources, ${r.errors.size} failed")
        val cap = Store.settings.value.maxFreeToTest.coerceIn(20, 400)
        // drop the old untested or dead free set, keep working ones, add a fresh batch
        Store.updateProfiles { l -> l.filter { it.group != "free" || it.ping > 0 } }
        val oldKeys = Store.profiles.value.filter { it.group == "free" }.mapNotNull { it.node()?.key }.toHashSet()
        val fresh = r.links.filter { it.second.key !in oldKeys }.take(cap)
        fresh.groupBy { r.sourceOf[it.second.key] ?: "" }.forEach { (src, l) -> Store.addLinks(l, "free", src) }
        status.value = "test"
        testProfiles(Store.profiles.value.filter { it.group == "free" }.map { it.id }.toSet())
        status.value = ""
        val n = Store.profiles.value.count { it.group == "free" && it.ping > 0 }
        note("free configs working: $n")
        return n
    }

    private fun fetch(url: String): String = runCatching { Net.get(url, 20000) }.getOrElse { e -> Collector.fallback?.invoke(url) ?: throw e }

    fun updateSub(s: Subscription): Int {
        val body = fetch(s.url)
        val nodes = Extractor.nodes(body)
        Store.updateProfiles { cur -> cur.filter { it.group != "sub:${s.id}" } }
        val n = Store.addLinks(nodes, "sub:${s.id}")
        Store.updateSubs { l -> l.map { if (it.id == s.id) it.copy(updatedAt = System.currentTimeMillis(), count = n) else it } }
        return n
    }

    /** Outline dynamic access keys (ssconf://) point at a JSON or an ss:// link over HTTPS. */
    fun resolveOutline(key: String): String {
        val url = key.trim().replaceFirst("ssconf://", "https://")
        val body = fetch(url).trim()
        if (body.startsWith("ss://")) return body
        val o = json.parseToJsonElement(body) as kotlinx.serialization.json.JsonObject
        fun f(k: String) = (o[k] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: ""
        val user = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString("${f("method")}:${f("password")}".toByteArray())
        return "ss://$user@${f("server")}:${f("server_port")}#Outline"
    }

    /** Reads the admin manifest and puts its items in place. */
    fun refreshManifest(): Int {
        val url = Store.settings.value.manifestUrl.trim().ifEmpty { DEFAULT_MANIFEST }
        val m = json.decodeFromString(Manifest.serializer(), fetch(url))
        Store.updateManifest(m)
        // configs
        Store.updateProfiles { l -> l.filter { !it.group.startsWith("admin:") } }
        m.items.filter { it.kind == "config" }.groupBy { it.section.ifEmpty { "dedicated" } }.forEach { (sec, items) ->
            val pairs = items.flatMap { Extractor.nodes(it.value).map { (l, n) -> l to n.copy(name = it.name.ifEmpty { n.name }) } }
            Store.addLinks(pairs, "admin:$sec", sec)
        }
        // subscriptions
        val adminSubs = m.items.filter { it.kind == "sub" }.map { Subscription(id = "admin-" + it.id.ifEmpty { it.value.hashCode().toString() }, name = it.name.ifEmpty { "Sam net" }, url = it.value, admin = true) }
        Store.updateSubs { l -> l.filter { !it.admin } + adminSubs }
        adminSubs.forEach { runCatching { updateSub(it) } }
        note("manifest v${m.version}: ${m.items.size} items")
        return m.items.size
    }

    fun bestCandidates(limit: Int = 6, filter: (Profile) -> Boolean = { true }): List<Profile> =
        Store.profiles.value.filter { it.ping > 0 && filter(it) }.sortedBy { it.ping }.take(limit)

    fun ensureWarp(inner: Boolean): WarpState {
        var w = Store.warp.value
        if (w.primary == null) { w = w.copy(primary = WarpApi.register()); Store.updateWarp { w } }
        if (inner && w.inner == null) { w = w.copy(inner = WarpApi.register()); Store.updateWarp { w } }
        return w
    }

    /** MTProto proxies collected from public lists and channels, reachable ones first. */
    fun telegramProxies(): List<Pair<TgProxy, Int?>> {
        val texts = (DefaultSources.telegramProxySources + Store.manifest.value.items.filter { it.kind == "tgsource" }.map { it.value })
            .mapNotNull { runCatching { fetch(it) }.getOrNull() }
        val admin = Store.manifest.value.items.filter { it.kind == "tgproxy" }.joinToString("\n") { it.value }
        val all = (TgProxies.parse(admin) + texts.flatMap { TgProxies.parse(it) }).distinctBy { "${it.server}:${it.port}" }.take(150)
        val out = ConcurrentHashMap<Int, Int?>()
        val pool = java.util.concurrent.Executors.newFixedThreadPool(24)
        all.mapIndexed { i, p -> pool.submit { out[i] = TgProxyCheck.rtt(p) ?: -1 } }.forEach { runCatching { it.get() } }
        pool.shutdown()
        return all.indices.map { all[it] to out[it]?.takeIf { v -> v > 0 } }.sortedBy { it.second ?: Int.MAX_VALUE }
    }
}

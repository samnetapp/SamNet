package net.samnet.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.IBinder
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.*
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import net.samnet.core.*
import org.torproject.jni.TorService
import java.io.File

data class VpnState(
    val phase: Phase = Phase.IDLE,
    val label: String = "",
    val ip: String = "",
    val country: String = "",
    val ping: Int = 0,
    val down: Long = 0,
    val up: Long = 0,
    val downHistory: List<Long> = emptyList(),
    val upHistory: List<Long> = emptyList(),
    val error: String = "",
    val step: String = "",
) { enum class Phase { IDLE, CONNECTING, CONNECTED, ERROR } }

/** Connect methods. Each is one place in the app; the connect card shows the last one used. */
object Modes {
    val all = listOf("auto", "pulse", "profile", "game", "warp", "warp2", "masque", "engine", "psiphon", "tor", "direct", "sni", "dns")
    fun label(m: String): String = when (m) {
        "auto" -> I18n.t("quick"); "pulse" -> I18n.t("s_pulse"); "profile" -> I18n.t("selected"); "game" -> I18n.t("s_game")
        "warp" -> "WARP"; "warp2" -> I18n.t("warp2"); "masque" -> "MASQUE"; "engine" -> I18n.t("s_engine")
        "psiphon" -> I18n.t("s_psiphon"); "tor" -> I18n.t("s_tor"); "direct" -> I18n.t("s_direct"); "sni" -> I18n.t("s_sni"); "dns" -> I18n.t("s_dns")
        else -> m
    }
    val udpFriendly = setOf("WireGuard", "Hysteria2", "Hysteria", "TUIC", "AmneziaWG")
}

/** Runs Tor in-process through Guardian Project's tor-android (TorService, JNI). */
object TorRunner {
    private var conn: ServiceConnection? = null
    fun start(ctx: Context, port: Int) {
        val s = Store.settings.value
        val bridges = when (s.torBridge) {
            "none" -> emptyList()
            "custom" -> s.torCustom.lines().map { it.trim().removePrefix("Bridge ").trim() }.filter { it.isNotEmpty() }
            else -> TorConf.builtinBridges(s.torBridge).take(8)
        }
        TorService.getTorrc(ctx).writeText(TorConf.torrc(port, "", bridges, Engine.bin("lyrebird"), Engine.bin("snowflake")))
        val c = object : ServiceConnection {
            override fun onServiceConnected(n: ComponentName?, b: IBinder?) {}
            override fun onServiceDisconnected(n: ComponentName?) {}
        }
        conn = c
        ctx.bindService(Intent(ctx, TorService::class.java), c, Context.BIND_AUTO_CREATE)
    }
    fun stop(ctx: Context) {
        conn?.let { runCatching { ctx.unbindService(it) } }; conn = null
        runCatching { ctx.stopService(Intent(ctx, TorService::class.java)) }
    }
}

class TunService : VpnService() {
    companion object {
        val state = MutableStateFlow(VpnState())
        const val ACTION_START = "net.samnet.START"
        const val ACTION_STOP = "net.samnet.STOP"
        private const val SOCKS = 10808
        private const val SB_BASE = 20880
        private const val SC_BASE = 21880
        private const val TOR_PORT = 21990

        fun start(ctx: Context) {
            val i = Intent(ctx, TunService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
        }
        fun stop(ctx: Context) { ctx.startService(Intent(ctx, TunService::class.java).setAction(ACTION_STOP)) }
        val active get() = state.value.phase == VpnState.Phase.CONNECTED || state.value.phase == VpnState.Phase.CONNECTING
    }

    private var tun: ParcelFileDescriptor? = null
    private var controller: CoreController? = null
    private var sbProcess: Process? = null
    private val sidecars = ArrayList<SidecarHost.Running>()
    private var torOn = false
    private var worker: Thread? = null
    @Volatile private var running = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> { shutdown(); stopSelf() }
            else -> {
                foreground(getString(R.string.app_name))
                if (!running) { running = true; worker = Thread { runTunnel(0) }.also { it.start() } }
            }
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() { shutdown(); stopSelf() }
    override fun onDestroy() { shutdown(); super.onDestroy() }

    private fun foreground(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("vpn", "VPN", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, TunService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "vpn") else @Suppress("DEPRECATION") Notification.Builder(this)
        val n = b.setSmallIcon(R.drawable.ic_stat).setContentTitle("Sam net").setContentText(text).setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, I18n.t("disconnect"), stop).build()).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(1, n)
    }

    // ------------------------------------------------------------------ plans

    /** What to run: Xray outbounds, helper outbounds, sing-box nodes, sidecar specs, and extra routing rules. */
    private class Plan(
        val label: String,
        val proxies: List<JsonObject> = emptyList(),
        val extras: List<JsonObject> = emptyList(),
        val sbNodes: List<Node> = emptyList(),
        val sidecars: List<SidecarSpec> = emptyList(),
        val tor: Boolean = false,
        val preRules: List<JsonObject> = emptyList(),
        val dnsOnly: List<String>? = null,
        val fragment: Boolean? = null,
        val timeoutMs: Int = 15000,
        val onlyApps: List<String> = emptyList(),
    )

    private fun fromNodes(nodes: List<Node>, label: String): Plan {
        val px = ArrayList<JsonObject>(); val sb = ArrayList<Node>(); val sc = ArrayList<SidecarSpec>()
        nodes.forEachIndexed { i, n ->
            when (EngineRouter.engineFor(n)) {
                CoreEngine.XRAY -> px.add(XrayConfig.outbound(n, "p$i"))
                CoreEngine.SINGBOX -> { px.add(XrayConfig.socksOutbound("p$i", SB_BASE + sb.size)); sb.add(n) }
                CoreEngine.SIDECAR -> { val port = SC_BASE + sc.size; px.add(XrayConfig.socksOutbound("p$i", port)); sc.add(Sidecars.forNode(n, port)) }
            }
        }
        return Plan(label, px, sbNodes = sb, sidecars = sc, timeoutMs = if (sc.isNotEmpty()) 40000 else 15000)
    }

    private val state0 get() = File(filesDir, "state").apply { mkdirs() }.absolutePath

    private fun warpPlan(label: String = "WARP"): Plan {
        val w = Engine.ensureWarp(false)
        return Plan(label, listOf(XrayConfig.outbound(WarpApi.node(w.primary!!, w.endpoint), "proxy")))
    }

    private fun sidecarPlan(label: String, spec: SidecarSpec, timeout: Int = 60000) =
        Plan(label, listOf(XrayConfig.socksOutbound("proxy", spec.socksPort)), sidecars = listOf(spec), timeoutMs = timeout)

    private fun enginePlan(): Plan {
        val s = Store.settings.value
        val exit = if (s.warpEngine in setOf("gool", "mim")) s.warpExit else ""
        return sidecarPlan(I18n.t("s_engine") + " · " + s.warpEngine.uppercase() + (if (exit.isNotEmpty()) " $exit" else ""),
            Sidecars.warpEngine(SC_BASE + 50, state0, s.warpEngine, exit, extra = listOf("--native-lib-dir", applicationInfo.nativeLibraryDir)), 100000)
    }

    private fun masquePlan(): Plan {
        val s = Store.settings.value
        if (s.masqueImpl == "usque") {
            val cfg = File(state0, "usque.json")
            if (!cfg.exists()) Engine.sidecarHost().run("usque", Sidecars.usqueRegister(state0), File(state0))
            return sidecarPlan("MASQUE", Sidecars.usque(SC_BASE + 51, state0, http2 = s.masqueH2))
        }
        return sidecarPlan("MASQUE", Sidecars.warpEngine(SC_BASE + 51, state0, "masque", extra = if (s.masqueH2) listOf("--h2") else emptyList()), 100000)
    }

    private fun autoPlan(label: String = I18n.t("quick")): Plan? {
        val best = Engine.bestCandidates(6).mapNotNull { it.node() }
        return if (best.isEmpty()) null else fromNodes(best, label)
    }

    private fun planFor(mode: String): Plan {
        val s = Store.settings.value
        return when (mode) {
            "warp" -> warpPlan()
            "warp2" -> {
                val w = Engine.ensureWarp(true)
                val o = WarpApi.warpInWarp(w.primary!!, w.inner!!, w.endpoint)
                Plan(I18n.t("warp2"), listOf(o[0]), o.drop(1))
            }
            "engine" -> enginePlan()
            "masque" -> masquePlan()
            "psiphon" -> sidecarPlan(I18n.t("s_psiphon") + (if (s.psiphonRegion.isNotEmpty()) " · ${s.psiphonRegion}" else ""),
                Sidecars.psiphon(SC_BASE + 52, File(state0, "psiphon").apply { mkdirs() }.absolutePath, s.psiphonRegion), 120000)
            "tor" -> Plan(I18n.t("s_tor"), listOf(XrayConfig.socksOutbound("proxy", TOR_PORT)), tor = true, timeoutMs = 150000)
            "direct" -> Plan(I18n.t("s_direct"), listOf(XrayConfig.fragmentFreedom("proxy", s.fragmentLength, s.fragmentInterval)), fragment = false)
            "sni" -> {
                val domains = s.sniDomains.lines().map { it.trim() }.filter { it.isNotEmpty() }
                Plan(I18n.t("s_sni"), listOf(buildJsonObject { put("tag", "proxy"); put("protocol", "freedom"); putJsonObject("settings") { put("domainStrategy", "UseIP") } }),
                    extras = listOf(XrayConfig.fragmentFreedom("sni-frag", s.fragmentLength, s.fragmentInterval)),
                    preRules = listOf(buildJsonObject { put("domain", JsonArray(domains.map { JsonPrimitive("domain:$it") })); put("outboundTag", "sni-frag") }), fragment = false)
            }
            "dns" -> {
                val d = DnsCatalog.all.firstOrNull { it.id == s.dnsId }
                val list = if (s.dnsId == "custom") s.customDns.split(',', ' ', '\n').filter { it.isNotBlank() } else listOfNotNull(d?.primary, d?.secondary?.takeIf { it.isNotEmpty() })
                Plan(I18n.t("s_dns") + " · " + (d?.name ?: s.customDns), dnsOnly = list.ifEmpty { listOf("1.1.1.1") })
            }
            "game" -> {
                val udp = Engine.bestCandidates(4) { it.protocol in Modes.udpFriendly }.mapNotNull { it.node() }
                val nodes = udp.ifEmpty { Engine.bestCandidates(4).mapNotNull { it.node() } }
                if (nodes.isEmpty()) warpPlan(I18n.t("s_game") + " · WARP").let { Plan(it.label, it.proxies, onlyApps = s.gameApps) }
                else fromNodes(nodes, I18n.t("s_game")).let { Plan(it.label, it.proxies, it.extras, it.sbNodes, it.sidecars, onlyApps = s.gameApps, timeoutMs = it.timeoutMs) }
            }
            "profile" -> {
                val p = Store.profiles.value.firstOrNull { it.id == s.selectedId } ?: error(I18n.t("no_config"))
                fromNodes(listOf(p.node() ?: error("bad config")), p.name)
            }
            else -> autoPlan() ?: warpPlan(I18n.t("quick") + " · WARP")
        }
    }

    /** Pulse: the adaptive chain. Tries each method in order with a real check and keeps the first that answers. */
    private fun pulseSteps(): List<String> = Store.settings.value.pulseOrder.ifEmpty { listOf("auto", "engine", "warp", "psiphon", "tor") }

    // ------------------------------------------------------------------ core

    private fun startCore(p: Plan) {
        val s = Store.settings.value
        if (p.sbNodes.isNotEmpty()) {
            val dir = File(cacheDir, "sidecar").apply { mkdirs() }
            val f = File(dir, "run.json").apply { writeText(SingBoxConfig.sidecar(p.sbNodes, SB_BASE, freePort(), true, Engine.TEST_URL)) }
            sbProcess = ProcessBuilder(Engine.singBox, "run", "-c", f.absolutePath, "-D", dir.absolutePath).redirectErrorStream(true).redirectOutput(File(dir, "run.log")).start()
            Thread.sleep(800)
            if (sbProcess?.isAlive != true) error("sing-box: " + File(dir, "run.log").readText().takeLast(200))
        }
        if (p.sidecars.isNotEmpty()) {
            val host = Engine.sidecarHost()
            p.sidecars.forEach { sp -> state.value = state.value.copy(step = sp.bin); sidecars.add(host.start(sp)); Engine.note("started ${sp.bin} on ${sp.socksPort}") }
        }
        if (p.tor) { state.value = state.value.copy(step = "tor"); TorRunner.start(this, TOR_PORT); torOn = true }
        val opts = TunnelOptions(socksPort = SOCKS, bypassIran = s.bypassIran, fragment = p.fragment ?: s.fragment, fragmentLength = s.fragmentLength,
            fragmentInterval = s.fragmentInterval, testUrl = Engine.TEST_URL, remoteDns = listOf(s.remoteDns.ifBlank { "https://1.1.1.1/dns-query" }))
        val cfg = if (p.dnsOnly != null) XrayConfig.dnsOnly(p.dnsOnly, opts) else XrayConfig.tunnel(p.proxies, opts, true, p.extras, p.preRules)
        val b = Builder().setSession("Sam net").setMtu(1500).addAddress("172.19.0.1", 30).addDnsServer("172.19.0.2")
        if (p.dnsOnly != null) b.addRoute("172.19.0.2", 32)
        else b.addRoute("0.0.0.0", 0).addAddress("fdfe:dcba:9876::1", 126).addRoute("::", 0)
        val only = p.onlyApps.ifEmpty { if (s.appMode == "only") s.apps else emptyList() }
        if (only.isNotEmpty()) only.forEach { runCatching { b.addAllowedApplication(it) } }
        else {
            runCatching { b.addDisallowedApplication(packageName) }
            if (s.appMode == "bypass") s.apps.forEach { runCatching { b.addDisallowedApplication(it) } }
        }
        if (Build.VERSION.SDK_INT >= 29) b.setMetered(false)
        val fd = b.establish() ?: error("VPN permission missing")
        tun = fd
        val c = Libv2ray.newCoreController(object : CoreCallbackHandler {
            override fun onEmitStatus(p0: Long, p1: String?): Long { p1?.let { Engine.note(it.take(160)) }; return 0 }
            override fun shutdown(): Long = 0
            override fun startup(): Long = 0
        })
        c.startLoop(cfg, fd.fd)
        controller = c
        Net.socksPort = SOCKS
    }

    private fun stopCore() {
        runCatching { controller?.stopLoop() }; controller = null
        sbProcess?.destroy(); sbProcess = null
        sidecars.forEach { runCatching { it.stop() } }; sidecars.clear()
        if (torOn) { TorRunner.stop(this); torOn = false }
        runCatching { tun?.close() }; tun = null
        Net.socksPort = 0
    }

    private fun measure(): Int? = runCatching { controller?.measureDelay(Engine.TEST_URL, 10)?.toInt() }.getOrNull()?.takeIf { it > 0 }

    /** Keeps trying until the plan's own time limit: sidecars and Tor need a while to build their path. */
    private fun measureUntil(timeoutMs: Int, dnsOnly: Boolean): Int? {
        if (dnsOnly) return DnsCatalog.probe(Store.settings.value.let { s -> DnsCatalog.all.firstOrNull { it.id == s.dnsId }?.primary ?: "1.1.1.1" }) ?: 1
        val until = System.currentTimeMillis() + timeoutMs
        while (running && System.currentTimeMillis() < until) {
            measure()?.let { return it }
            Thread.sleep(1500)
        }
        return null
    }

    private fun runTunnel(startStep: Int) {
        state.value = VpnState(VpnState.Phase.CONNECTING)
        val mode = Store.settings.value.mode
        val steps = if (mode == "pulse") pulseSteps() else listOf(mode)
        var lastErr = ""
        for (k in steps.indices) {
            val i = (startStep + k) % steps.size
            if (!running) return
            try {
                val p = planFor(steps[i])
                state.value = VpnState(VpnState.Phase.CONNECTING, p.label, step = steps[i])
                Engine.note("trying ${steps[i]}: ${p.label}")
                startCore(p)
                val ping = measureUntil(p.timeoutMs, p.dnsOnly != null)
                if (ping == null) { lastErr = I18n.t("no_answer") + " (" + p.label + ")"; stopCore(); continue }
                if (mode == "auto" && steps[i] == "auto" && p.label.contains("WARP")) Engine.note("no tested config, used WARP")
                val exit = if (p.dnsOnly == null) ExitCheck.fetch() else null
                val label = if (mode == "pulse") I18n.t("s_pulse") + " · " + p.label else p.label
                state.value = VpnState(VpnState.Phase.CONNECTED, label, exit?.ip ?: "", exit?.country ?: "", ping)
                Store.updateSettings { it.copy(lastLabel = label) }
                foreground("$label  ${exit?.country ?: ""}  $ping ms")
                WidgetUpdater.update(this)
                loop(mode, steps, i, p.dnsOnly != null)
                return
            } catch (e: Throwable) {
                lastErr = e.message ?: e.toString(); Engine.note("failed ${steps[i]}: $lastErr"); stopCore()
            }
        }
        if (running) state.value = VpnState(VpnState.Phase.ERROR, error = lastErr)
        running = false
        stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); WidgetUpdater.update(this)
    }

    /** Live speed and usage every second; a health check every 30 s moves auto/pulse on when the path dies. */
    private fun loop(mode: String, steps: List<String>, step: Int, dnsOnly: Boolean) {
        var tick = 0; var failures = 0
        val downH = ArrayDeque<Long>(); val upH = ArrayDeque<Long>()
        while (running) {
            Thread.sleep(1000); tick++
            val stats = runCatching { controller?.queryAllOutboundTrafficStats() ?: "" }.getOrDefault("")
            var up = 0L; var down = 0L
            stats.split(';').filter { it.isNotBlank() }.forEach { e ->
                val parts = e.split(',')
                if (parts.size == 3 && parts[0] !in setOf("direct", "dns-out", "block")) {
                    val v = parts[2].toLongOrNull() ?: 0
                    if (parts[1] == "uplink") up += v else down += v
                }
            }
            downH.addLast(down); upH.addLast(up); if (downH.size > 40) { downH.removeFirst(); upH.removeFirst() }
            Store.addUsage(up + down)
            state.value = state.value.copy(down = down, up = up, downHistory = downH.toList(), upHistory = upH.toList())
            if (tick % 60 == 0) Store.save()
            if (!dnsOnly && tick % 30 == 0) {
                val d = measure()
                if (d != null) { failures = 0; state.value = state.value.copy(ping = d) } else failures++
                if (failures >= 2 && running && (mode == "auto" || mode == "pulse" || mode == "game")) {
                    Engine.note("path stopped answering, switching")
                    if (steps[step] == "auto" || mode == "game") {
                        val bad = Engine.bestCandidates(6).map { it.id }.toSet()
                        Store.updateProfiles { l -> l.map { if (it.id in bad) it.copy(ping = -2, fails = it.fails + 1) else it } }
                    }
                    stopCore()
                    runTunnel(if (mode == "pulse") step + 1 else 0); return
                }
            }
        }
    }

    private fun shutdown() {
        running = false
        stopCore()
        Store.save()
        state.value = VpnState()
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        WidgetUpdater.update(this)
    }
}

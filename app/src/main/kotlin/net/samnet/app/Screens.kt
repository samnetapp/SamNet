package net.samnet.app

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.samnet.core.*
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun Screen(id: String, open: (String) -> Unit, back: () -> Unit) {
    val isAdmin: (Profile, String) -> Boolean = { p, sec -> p.group == "admin:$sec" }
    when {
        id.startsWith("proto:") -> {
            val place = ProtoPlaces.all.firstOrNull { it.id == id.removePrefix("proto:") } ?: return
            ConfigList(place.label, { _, n -> n != null && place.match(n) }, onBack = back) { item { Card(Modifier.fillMaxWidth()) { Para(t("proto_hint") + "  " + place.hint) } } }
        }
        id == "protocols" -> ProtocolsScreen(open, back)
        id == "configs" -> ConfigList(t("configs"), { _, _ -> true }, onBack = back)
        id == "subs" -> SubsScreen(back)
        id == "settings" -> SettingsScreen(open, back)
        id == "licences" -> LicencesScreen(back)
        id == "telegram" || id == "tgproxy" -> TelegramScreen(back)
        id == "free" -> FreeScreen(back)
        id == "github" -> ConfigList(Sections.title(id), { p, _ -> p.group == "free" && DefaultSources.all.any { it.id == p.source && it.url.contains("githubusercontent") } || isAdmin(p, id) }, "free", back, false) {
            item { Card(Modifier.fillMaxWidth()) { Para(t("d_github")) } }
        }
        id == "iran" -> ConfigList(Sections.title(id), { p, _ -> p.source == "iran" || p.country == "IR" || isAdmin(p, id) }, onBack = back) { item { Card(Modifier.fillMaxWidth()) { Para(t("d_iran")) } } }
        id == "cloudedge" -> ConfigList(Sections.title(id), { p, n -> n != null && listOf(n.host, n.sni, n.server).any { h -> h.endsWith("workers.dev") || h.endsWith("pages.dev") || h.endsWith("trycloudflare.com") } || isAdmin(p, id) }, onBack = back) {
            item { Card(Modifier.fillMaxWidth()) { Para(t("d_cloudedge")) } }
        }
        id == "outline" -> ConfigList("Outline", { p, n -> n?.protocol == Proto.SHADOWSOCKS && (p.group == "mine" || p.group == "outline") || isAdmin(p, id) }, "outline", back) { item { Card(Modifier.fillMaxWidth()) { Para(t("d_outline")) } } }
        id == "windscribe" || id == "proton" -> ConfigList(Sections.title(id), { p, _ -> p.group == id || isAdmin(p, id) }, id, back) { item { Card(Modifier.fillMaxWidth()) { Para(t("d_$id")) } } }
        id == "amnezia" -> ConfigList(Sections.title(id), { p, n -> n?.protocol == Proto.AMNEZIAWG || isAdmin(p, id) }, onBack = back) { item { Card(Modifier.fillMaxWidth()) { Para(t("d_amnezia")) } } }
        id == "wireguard" -> ConfigList("WireGuard", { p, n -> n?.protocol == Proto.WIREGUARD || isAdmin(p, id) }, onBack = back) { item { Card(Modifier.fillMaxWidth()) { Para(t("d_wireguard")) } } }
        id == "openvpn" -> OpenVpnScreen(back)
        id == "dedicated" -> ConfigList(Sections.title(id), { p, _ -> p.group.startsWith("admin:dedicated") }, onBack = back, showImport = false) { item { Card(Modifier.fillMaxWidth()) { Para(t("d_dedicated")) } } }
        id == "masterdns" -> ConfigList(Sections.title(id), { p, n -> n?.protocol == Proto.MASTERDNS || n?.protocol == Proto.STORMDNS || isAdmin(p, id) }, onBack = back) { item { Card(Modifier.fillMaxWidth()) { Para(t("d_dnstunnel")) } } }
        id == "cottendns" -> ConfigList("CottenDNS", { p, n -> n?.protocol == Proto.COTTENDNS || isAdmin(p, id) }, onBack = back) { item { Card(Modifier.fillMaxWidth()) { Para(t("d_dnstunnel")) } } }
        id == "dnstt" -> ConfigList(Sections.title(id), { p, n -> n?.protocol == Proto.DNSTT || isAdmin(p, id) }, onBack = back) { item { Card(Modifier.fillMaxWidth()) { Para(t("d_dnstt")) } } }
        id == "soar" -> ConfigList(Sections.title(id), { p, n -> n?.protocol == Proto.SOAR || isAdmin(p, id) }, onBack = back) { item { Card(Modifier.fillMaxWidth()) { Para(t("d_soar")) } } }
        id == "approute" -> AppRouteScreen(back)
        id == "pathfinder" -> PathfinderScreen(back)
        id == "store" -> StoreScreen(back)
        id == "widget" -> WidgetStudio(back)
        id == "studio" -> ConfigStudio(back)
        id == "tools" -> ToolsScreen(open, back)
        id == "fronting" -> FrontingScreen(back)
        id == "relay" -> RelayScreen(back)
        id == "dns" -> DnsScreen(back)
        id.startsWith("tool:") -> ToolScreen(id.removePrefix("tool:"), back)
        else -> {
            val sec = Sections.byId(id)
            if (sec?.mode != null) MethodScreen(sec, back) else Title(id, back)
        }
    }
}

// ------------------------------------------------------------------ method places

@Composable
fun MethodScreen(sec: Section, back: () -> Unit) {
    val s by Store.settings.collectAsStateWithLifecycle()
    val st by TunService.state.collectAsStateWithLifecycle()
    val w by Store.warp.collectAsStateWithLifecycle()
    val profiles by Store.profiles.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val connect = rememberConnector()
    val mode = sec.mode!!
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Title(Sections.title(sec.id), back)
        Row(verticalAlignment = Alignment.CenterVertically) { AppIcon(sec.glyph, Color(sec.c1), Color(sec.c2), 64); Spacer(Modifier.width(12.dp)); Column { Para(t("d_${sec.id}")) } }
        when (mode) {
            "pulse" -> Card(Modifier.fillMaxWidth()) {
                Text(t("pulse_order"), color = cs.onSurface, fontWeight = FontWeight.Bold)
                s.pulseOrder.forEachIndexed { i, m -> Text("${I18n.num(i + 1)}. " + Modes.label(m), color = cs.onSurface.copy(alpha = .8f), fontSize = 13.sp) }
                Text(t("pulse_note"), fontSize = 11.sp, color = cs.onSurface.copy(alpha = .55f))
            }
            "auto" -> Card(Modifier.fillMaxWidth()) { Text("${t("working")}: ${I18n.num(profiles.count { it.ping > 0 })}", color = cs.onSurface) }
            "game" -> Card(Modifier.fillMaxWidth()) {
                Text(t("game_note"), fontSize = 12.sp, color = cs.onSurface.copy(alpha = .7f))
                Text("${t("apps")}: ${I18n.num(s.gameApps.size)}", color = cs.onSurface)
                AppPicker(s.gameApps) { l -> Store.updateSettings { it.copy(gameApps = l) } }
            }
            "warp", "warp2" -> Card(Modifier.fillMaxWidth()) {
                Text(t("warp_acc") + ": " + (w.primary?.let { it.accountType + " · " + it.id.take(8) } ?: "—"), color = cs.onSurface)
                Text(t("endpoint") + ": " + w.endpoint, fontSize = 12.sp, color = cs.onSurface.copy(alpha = .7f))
                var key by remember { mutableStateOf(w.primary?.license ?: "") }
                OutlinedTextField(key, { key = it }, label = { Text(t("license_key")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallBtn(t("apply")) { scope.bg(ctx) { val a = WarpApi.applyLicense(Engine.ensureWarp(false).primary!!, key.trim()); Store.updateWarp { it.copy(primary = a) } } }
                    SmallBtn(t("scan_endpoint")) { scope.bg(ctx) { scanWarpEndpoint()?.let { e -> Store.updateWarp { it.copy(endpoint = e) }; scope.launch { toast(ctx, e) } } ?: scope.launch { toast(ctx, t("nothing")) } } }
                    SmallBtn(t("new_account")) { Store.updateWarp { WarpState() } }
                }
            }
            "engine" -> Card(Modifier.fillMaxWidth()) {
                Text(t("engine_proto"), color = cs.onSurface)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("masque", "wg", "gool", "mim").forEach { p -> Chip(p.uppercase(), s.warpEngine == p) { Store.updateSettings { it.copy(warpEngine = p) } } } }
                Text(t("exit_country"), color = cs.onSurface, modifier = Modifier.padding(top = 8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("", "DE", "NL", "GB", "FI", "US", "FR", "SE").forEach { c -> Chip(if (c.isEmpty()) t("auto") else c, s.warpExit == c) { Store.updateSettings { it.copy(warpExit = c) } } }
                }
                Text(t("engine_note"), fontSize = 11.sp, color = cs.onSurface.copy(alpha = .55f))
            }
            "masque" -> Card(Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chip(t("s_engine"), s.masqueImpl == "engine") { Store.updateSettings { it.copy(masqueImpl = "engine") } }
                    Chip("usque", s.masqueImpl == "usque") { Store.updateSettings { it.copy(masqueImpl = "usque") } }
                }
                Toggle(t("masque_h2"), s.masqueH2) { v -> Store.updateSettings { it.copy(masqueH2 = v) } }
            }
            "psiphon" -> Card(Modifier.fillMaxWidth()) {
                Text(t("exit_country"), color = cs.onSurface)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("", "DE", "NL", "GB", "US", "CA", "FR", "JP", "SG", "AT").forEach { c -> Chip(if (c.isEmpty()) t("auto") else c, s.psiphonRegion == c) { Store.updateSettings { it.copy(psiphonRegion = c) } } }
                }
            }
            "tor" -> Card(Modifier.fillMaxWidth()) {
                Text(t("bridges"), color = cs.onSurface)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("none", "snowflake", "obfs4", "meek", "custom").forEach { b -> Chip(if (b == "none") t("no_bridge") else b, s.torBridge == b) { Store.updateSettings { it.copy(torBridge = b) } } }
                }
                if (s.torBridge == "custom") OutlinedTextField(s.torCustom, { v -> Store.updateSettings { it.copy(torCustom = v) } }, label = { Text(t("bridge_lines")) }, modifier = Modifier.fillMaxWidth().height(120.dp))
                Text(t("tor_note"), fontSize = 11.sp, color = cs.onSurface.copy(alpha = .55f))
            }
            "direct", "sni" -> Card(Modifier.fillMaxWidth()) {
                OutlinedTextField(s.fragmentLength, { v -> Store.updateSettings { it.copy(fragmentLength = v) } }, label = { Text(t("frag_len")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(s.fragmentInterval, { v -> Store.updateSettings { it.copy(fragmentInterval = v) } }, label = { Text(t("frag_int")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (mode == "sni") OutlinedTextField(s.sniDomains, { v -> Store.updateSettings { it.copy(sniDomains = v) } }, label = { Text(t("sni_domains")) }, modifier = Modifier.fillMaxWidth().height(160.dp))
            }
        }
        val selected = s.mode == mode
        val on = st.phase == VpnState.Phase.CONNECTED || st.phase == VpnState.Phase.CONNECTING
        BigBtn(if (selected && on) t("disconnect") else t("connect_with") + " " + Sections.title(sec.id), color = if (selected && on) Bad else cs.primary) {
            if (selected && on) connect() else {
                useMode(mode, sec.id)
                if (on) { TunService.stop(ctx); scope.launch { kotlinx.coroutines.delay(900); connect() } } else connect()
            }
        }
        if (selected && st.phase != VpnState.Phase.IDLE) Text(st.label + "  " + st.error, fontSize = 12.sp, color = cs.onBackground.copy(alpha = .7f))
        Spacer(Modifier.height(20.dp))
    }
}

/** Finds a WARP endpoint that answers a WireGuard handshake-sized probe quickly (UDP reachability). */
fun scanWarpEndpoint(): String? {
    val cands = WarpApi.endpointPrefixes.flatMap { p -> (1..10).map { "$p$it" } }.shuffled().take(30).flatMap { ip -> WarpApi.endpointPorts.shuffled().take(3).map { "$ip:$it" } }
    val w = Engine.ensureWarp(false)
    var best: Pair<String, Int>? = null
    val pool = java.util.concurrent.Executors.newFixedThreadPool(12)
    cands.take(60).map { e ->
        pool.submit {
            val cfg = XrayConfig.probe(XrayConfig.outbound(WarpApi.node(w.primary!!, e), "proxy"))
            val d = runCatching { libv2ray.Libv2ray.measureOutboundDelay(cfg, Engine.TEST_URL, 4).toInt() }.getOrDefault(-1)
            if (d > 0) synchronized(pool) { if (best == null || d < best!!.second) best = e to d }
        }
    }.forEach { runCatching { it.get() } }
    pool.shutdown()
    return best?.first
}

// ------------------------------------------------------------------ protocols, subs, free

@Composable
fun ProtocolsScreen(open: (String) -> Unit, back: () -> Unit) {
    val profiles by Store.profiles.collectAsStateWithLifecycle()
    val counts = remember(profiles) { val nodes = profiles.mapNotNull { it.node() }; ProtoPlaces.all.associate { p -> p.id to nodes.count(p.match) } }
    Column(Modifier.fillMaxSize()) {
        Title(t("protocols"), back)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(ProtoPlaces.all.chunked(4)) { row ->
                Row(Modifier.fillMaxWidth()) {
                    row.forEach { p ->
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { open("proto:${p.id}") }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            AppIcon(p.glyph, Color(p.c1), Color(p.c2), 54)
                            Text(p.label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
                            Text(I18n.num(counts[p.id] ?: 0), fontSize = 10.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = .5f))
                        }
                    }
                    repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            item { Card(Modifier.fillMaxWidth()) { Para(t("proto_missing")) } }
        }
    }
}

@Composable
fun SubsScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val subs by Store.subs.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf<Subscription?>(null) }
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        Title(t("subs"), back) { SmallBtn(t("add_sub")) { edit = Subscription(name = "", url = "") } }
        SmallBtn(t("update_all")) { scope.bg(ctx) { subs.forEach { runCatching { Engine.updateSub(it) } }; Engine.testProfiles(Store.profiles.value.filter { it.group.startsWith("sub:") }.map { it.id }.toSet()) } }
        TestProgress()
        LazyColumn(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (subs.isEmpty()) item { Text(t("no_subs"), color = cs.onBackground.copy(alpha = .6f), modifier = Modifier.padding(16.dp)) }
            items(subs, key = { it.id }) { sub ->
                Card(Modifier.fillMaxWidth()) {
                    Text(sub.name + if (sub.admin) " · Sam net" else "", fontWeight = FontWeight.Bold, color = cs.onSurface)
                    Text(sub.url, fontSize = 11.sp, color = cs.onSurface.copy(alpha = .6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${I18n.num(sub.count)} · " + (if (sub.updatedAt > 0) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(sub.updatedAt)) else "—"), fontSize = 11.sp, color = cs.onSurface.copy(alpha = .6f))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        SmallBtn(t("update")) { scope.bg(ctx) { val n = Engine.updateSub(sub); scope.launch { report(ctx, n) }; Engine.testProfiles(Store.profiles.value.filter { it.group == "sub:${sub.id}" }.map { it.id }.toSet()) } }
                        SmallBtn(t("edit")) { edit = sub }
                        SmallBtn(t("delete")) { Store.updateSubs { l -> l.filter { it.id != sub.id } }; Store.updateProfiles { l -> l.filter { it.group != "sub:${sub.id}" } } }
                        Spacer(Modifier.weight(1f))
                        Switch(sub.autoUpdate, { v -> Store.updateSubs { l -> l.map { if (it.id == sub.id) it.copy(autoUpdate = v) else it } } })
                    }
                }
            }
        }
    }
    edit?.let { sub ->
        var name by remember { mutableStateOf(sub.name) }; var url by remember { mutableStateOf(sub.url) }
        AlertDialog(onDismissRequest = { edit = null }, title = { Text(t("subs")) }, text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text(t("name")) }, singleLine = true)
                OutlinedTextField(url, { url = it }, label = { Text(t("link")) }, singleLine = true)
            }
        }, confirmButton = {
            TextButton({
                val fresh = sub.copy(name = name.ifBlank { Uri.parse(url).host ?: "sub" }, url = url.trim())
                Store.updateSubs { l -> if (l.any { it.id == sub.id }) l.map { if (it.id == sub.id) fresh else it } else l + fresh }
                edit = null
                scope.bg(ctx) { val n = Engine.updateSub(fresh); scope.launch { report(ctx, n) } }
            }) { Text(t("save")) }
        }, dismissButton = { TextButton({ edit = null }) { Text(t("cancel")) } })
    }
}

@Composable
fun FreeScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by Store.settings.collectAsStateWithLifecycle()
    val progress by Engine.progress.collectAsStateWithLifecycle()
    ConfigList(t("s_free"), { p, _ -> p.group == "free" }, "free", back, false) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Para(t("d_free").replace("%d", I18n.num(DefaultSources.all.count { it.enabled })))
                BigBtn(t("refresh_free"), enabled = progress == null) { scope.bg(ctx) { val n = Engine.refreshFree(); scope.launch { toast(ctx, "${I18n.num(n)} ${t("working")}") } } }
                Text(t("test_cap") + ": " + I18n.num(s.maxFreeToTest), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .7f))
                Slider(s.maxFreeToTest.toFloat(), { v -> Store.updateSettings { it.copy(maxFreeToTest = v.toInt()) } }, valueRange = 30f..300f, steps = 8)
            }
        }
    }
}

@Composable
fun OpenVpnScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    ConfigList("OpenVPN", { p, n -> n?.protocol == Proto.OPENVPN || p.group == "admin:openvpn" }, onBack = back) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Para(t("d_openvpn"))
                SmallBtn(t("vpngate")) {
                    scope.bg(ctx) {
                        val l = VpnGate.parse(Net.get(VpnGate.URL, 30000), 40)
                        Store.updateProfiles { p -> p.filter { it.source != "vpngate" || it.ping > 0 } }
                        Store.addLinks(l, "free", "vpngate")
                        Engine.testProfiles(Store.profiles.value.filter { it.source == "vpngate" }.map { it.id }.toSet())
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ telegram

@Composable
fun TelegramScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    var tab by remember { mutableIntStateOf(0) }
    var proxies by remember { mutableStateOf<List<Pair<TgProxy, Int?>>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var channel by remember { mutableStateOf("") }
    var page by remember { mutableStateOf<TgChannel.Page?>(null) }
    val known = remember { DefaultSources.all.filter { it.kind == "tg" }.map { it.url.substringAfterLast('/') } + Store.manifest.value.items.filter { it.kind == "channel" }.map { it.value } }
    fun openTg(link: String) = runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    Column(Modifier.fillMaxSize()) {
        Title(t("s_tgproxy"), back)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Chip(t("mtproto"), tab == 0) { tab = 0 }; Chip(t("channels"), tab == 1) { tab = 1 } }
        Spacer(Modifier.height(8.dp))
        if (tab == 0) {
            BigBtn(if (loading) t("testing") else t("find_proxies"), enabled = !loading) { loading = true; scope.launch { val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { Engine.telegramProxies() }.getOrDefault(emptyList()) }; proxies = r; loading = false } }
            Text(t("tg_note"), fontSize = 11.sp, color = cs.onBackground.copy(alpha = .6f))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(proxies) { (p, ms) ->
                    Card(Modifier.fillMaxWidth(), onClick = { openTg(p.tgLink) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${p.server}:${p.port}", color = cs.onSurface, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (ms != null) Text("${I18n.num(ms)} ms", color = Ok, fontSize = 12.sp) else Text(t("dead"), color = Bad, fontSize = 12.sp)
                        }
                    }
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(channel, { channel = it }, placeholder = { Text("@channel / t.me/…") }, singleLine = true, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                SmallBtn(t("open")) { val c = channel; scope.bg(ctx) { val pg = TgChannel.fetch(c); scope.launch { page = pg } } }
            }
            val pg = page
            if (pg == null) {
                val q = TgChannel.normalize(channel)
                LazyColumn { items(known.filter { q.isBlank() || it.contains(q, true) }) { ch -> Text("@$ch", color = cs.primary, modifier = Modifier.fillMaxWidth().clickable { channel = ch; scope.bg(ctx) { val p = TgChannel.fetch(ch); scope.launch { page = p } } }.padding(10.dp)) } }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(pg.title, fontWeight = FontWeight.Bold, color = cs.onBackground, modifier = Modifier.weight(1f))
                    SmallBtn(t("import_all")) { scope.bg(ctx) { val n = Store.addLinks(pg.posts.flatMap { Extractor.nodes(it.text + "\n" + it.links.joinToString("\n")) }, "mine"); scope.launch { report(ctx, n) } } }
                    SmallBtn("✕") { page = null }
                }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(pg.posts, key = { it.id }) { post ->
                        Card(Modifier.fillMaxWidth()) {
                            Text(post.text.take(1200), fontSize = 12.sp, color = cs.onSurface)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(post.date.take(16).replace('T', ' ') + "  👁 " + post.views, fontSize = 10.sp, color = cs.onSurface.copy(alpha = .5f), modifier = Modifier.weight(1f))
                                val links = Extractor.nodes(post.text + "\n" + post.links.joinToString("\n"))
                                if (links.isNotEmpty()) SmallBtn(t("import") + " " + I18n.num(links.size)) { val n = Store.addLinks(links, "mine"); report(ctx, n) }
                                post.proxies.firstOrNull()?.let { pr -> SmallBtn("MTProto") { openTg(pr.tgLink) } }
                            }
                        }
                    }
                    item { SmallBtn(t("older")) { val before = pg.posts.lastOrNull()?.id ?: return@SmallBtn; scope.bg(ctx) { val more = TgChannel.fetch(pg.channel, before); scope.launch { page = pg.copy(posts = pg.posts + more.posts) } } } }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ app routing, pathfinder

@Composable
fun AppPicker(selected: List<String>, onChange: (List<String>) -> Unit) {
    val ctx = LocalContext.current
    var show by remember { mutableStateOf(false) }
    SmallBtn(t("pick_apps")) { show = true }
    if (show) {
        val apps = remember {
            val pm = ctx.packageManager
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }.filter { it.packageName != ctx.packageName }
                .map { it.packageName to pm.getApplicationLabel(it).toString() }.sortedBy { it.second.lowercase() }
        }
        var sel by remember { mutableStateOf(selected.toSet()) }
        var q by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { show = false }, confirmButton = { TextButton({ onChange(sel.toList()); show = false }) { Text(t("save")) } }, text = {
            Column {
                OutlinedTextField(q, { q = it }, placeholder = { Text(t("search")) }, singleLine = true)
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(apps.filter { q.isBlank() || it.second.contains(q, true) }) { (pkg, label) ->
                        Row(Modifier.fillMaxWidth().clickable { sel = if (pkg in sel) sel - pkg else sel + pkg }, verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(pkg in sel, { sel = if (pkg in sel) sel - pkg else sel + pkg }); Text(label, maxLines = 1)
                        }
                    }
                }
            }
        })
    }
}

@Composable
fun AppRouteScreen(back: () -> Unit) {
    val s by Store.settings.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Title(t("s_approute"), back)
        Para(t("d_approute"))
        Card(Modifier.fillMaxWidth()) {
            listOf("all", "bypass", "only").forEach { m ->
                Row(Modifier.fillMaxWidth().clickable { Store.updateSettings { it.copy(appMode = m) } }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(s.appMode == m, { Store.updateSettings { it.copy(appMode = m) } }); Text(t("app_$m"), color = cs.onSurface)
                }
            }
            Text("${t("apps")}: ${I18n.num(s.apps.size)}", color = cs.onSurface)
            AppPicker(s.apps) { l -> Store.updateSettings { it.copy(apps = l) } }
        }
        Card(Modifier.fillMaxWidth()) { Toggle(t("bypass_ir"), s.bypassIran) { v -> Store.updateSettings { it.copy(bypassIran = v) } } }
        Para(t("approute_note"))
    }
}

/** Pathfinder: checks which ways out work on this network right now, with a real request through each. */
@Composable
fun PathfinderScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val results = remember { mutableStateMapOf<String, String>() }
    var running by remember { mutableStateOf(false) }
    val steps = listOf("configs", "warp", "masque", "psiphon", "dns")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Title(t("s_pathfinder"), back)
        Para(t("d_pathfinder"))
        BigBtn(if (running) t("testing") else t("start_scan"), enabled = !running && !TunService.active) {
            running = true; results.clear()
            scope.bg(ctx) {
                val host = Engine.sidecarHost()
                for (st in steps) {
                    scope.launch { results[st] = "…" }
                    val r: String = runCatching {
                        when (st) {
                            "configs" -> { Engine.testProfiles(Engine.bestCandidates(30).map { it.id }.toSet().ifEmpty { Store.profiles.value.take(60).map { it.id }.toSet() }); "${Store.profiles.value.count { it.ping > 0 }} " + t("working") }
                            "warp" -> { val w = Engine.ensureWarp(false); val d = libv2ray.Libv2ray.measureOutboundDelay(XrayConfig.probe(XrayConfig.outbound(WarpApi.node(w.primary!!, w.endpoint), "proxy")), Engine.TEST_URL, 8).toInt(); if (d > 0) "$d ms" else t("dead") }
                            "masque" -> { val dir = ctx.filesDir.resolve("state").apply { mkdirs() }.absolutePath; val p = host.start(Sidecars.warpEngine(22950, dir, "masque")); try { SocksProbe.delay(22950, timeoutMs = 15000, tries = 3)?.let { "$it ms" } ?: t("dead") } finally { p.stop() } }
                            "psiphon" -> { val dir = ctx.filesDir.resolve("state/psiphon").apply { mkdirs() }.absolutePath; val p = host.start(Sidecars.psiphon(22951, dir)); try { var d: Int? = null; val until = System.currentTimeMillis() + 60000; while (d == null && System.currentTimeMillis() < until) { d = SocksProbe.delay(22951, timeoutMs = 10000, tries = 1); if (d == null) Thread.sleep(2000) }; d?.let { "$it ms" } ?: t("dead") } finally { p.stop() } }
                            else -> DnsCatalog.all.filter { it.group == DnsCatalog.SANCTION }.mapNotNull { d -> DnsCatalog.probe(d.primary)?.let { d.name + " " + it } }.joinToString(", ").ifEmpty { t("dead") }
                        }
                    }.getOrElse { it.message?.take(60) ?: "error" }
                    scope.launch { results[st] = r }
                }
                scope.launch { running = false }
            }
        }
        steps.forEach { st -> Card(Modifier.fillMaxWidth()) { Row { Text(t("pf_$st"), color = cs.onSurface, modifier = Modifier.weight(1f)); Text(results[st] ?: "—", color = if ((results[st] ?: "").contains("ms") || (results[st] ?: "").contains(t("working"))) Ok else cs.onSurface.copy(alpha = .6f), fontSize = 12.sp) } } }
        Para(t("pf_note"))
    }
}

// ------------------------------------------------------------------ store, studios

@Composable
fun StoreScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val man by Store.manifest.collectAsStateWithLifecycle()
    val s by Store.settings.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val items = man.items.filter { it.kind == "store" || it.kind == "sub" }
    Column(Modifier.fillMaxSize()) {
        Title(t("s_store"), back) { SmallBtn(t("update")) { scope.bg(ctx) { val n = Engine.refreshManifest(); scope.launch { toast(ctx, "${I18n.num(n)}") } } } }
        if (s.manifestUrl.isBlank()) Para(t("store_empty"))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(items) { it ->
                Card(Modifier.fillMaxWidth()) {
                    Text(it.name, fontWeight = FontWeight.Bold, color = cs.onSurface)
                    if (it.note.isNotEmpty()) Text(it.note, fontSize = 12.sp, color = cs.onSurface.copy(alpha = .7f))
                    SmallBtn(t("add")) { val v = it.value; scope.bg(ctx) { val n = importText(v); scope.launch { report(ctx, n) } } }
                }
            }
        }
    }
}

@Composable
fun WidgetStudio(back: () -> Unit) {
    val ctx = LocalContext.current
    val s by Store.settings.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Title(t("s_widget"), back)
        Para(t("d_widget"))
        WidgetUpdater.styles.forEachIndexed { i, (bg, fg) ->
            Card(Modifier.fillMaxWidth(), selected = s.widgetStyle == i, onClick = { Store.updateSettings { it.copy(widgetStyle = i) }; WidgetUpdater.update(ctx) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(width = 150.dp, height = 56.dp).clip(RoundedCornerShape(18.dp)).background(Color(bg)), contentAlignment = Alignment.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Glyph("power", Color(fg), 22); Spacer(Modifier.width(6.dp)); Text("Sam net", color = Color(fg), fontWeight = FontWeight.Bold) }
                    }
                    Spacer(Modifier.width(12.dp)); Text(t("style") + " " + I18n.num(i + 1), color = cs.onSurface)
                }
            }
        }
        BigBtn(t("add_widget")) {
            val mgr = ctx.getSystemService(AppWidgetManager::class.java)
            if (Build.VERSION.SDK_INT >= 26 && mgr.isRequestPinAppWidgetSupported) mgr.requestPinAppWidget(ComponentName(ctx, SamWidget::class.java), null, null)
            else toast(ctx, t("widget_manual"))
        }
        Para(t("tile_note"))
    }
}

@Composable
fun ConfigStudio(back: () -> Unit) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val start = remember { pendingStudio.also { pendingStudio = null }?.let { LinkParser.parse(it) } }
    var proto by remember { mutableStateOf(start?.protocol ?: Proto.VLESS) }
    val f = remember { mutableStateMapOf<String, String>().apply {
        val n = start
        put("name", n?.name ?: "Sam net"); put("server", n?.server ?: ""); put("port", (n?.port ?: 443).toString()); put("id", n?.uuid?.ifEmpty { n.password } ?: "")
        put("network", n?.network ?: "ws"); put("security", n?.security ?: "tls"); put("sni", n?.sni ?: ""); put("host", n?.host ?: ""); put("path", n?.path ?: "/")
        put("service", n?.serviceName ?: ""); put("pbk", n?.publicKey ?: ""); put("sid", n?.shortId ?: ""); put("fp", n?.fingerprint ?: "chrome"); put("flow", n?.flow ?: ""); put("method", n?.method ?: "chacha20-ietf-poly1305")
    } }
    val protos = listOf(Proto.VLESS, Proto.VMESS, Proto.TROJAN, Proto.SHADOWSOCKS, Proto.HYSTERIA2, Proto.TUIC, Proto.ANYTLS, Proto.SOCKS, Proto.SSH)
    fun node(): Node = Node(proto, f["name"]!!, f["server"]!!.trim(), f["port"]!!.toIntOrNull() ?: 443,
        uuid = if (proto in setOf(Proto.VLESS, Proto.VMESS, Proto.TUIC)) f["id"]!! else "", password = if (proto !in setOf(Proto.VLESS, Proto.VMESS)) f["id"]!! else "",
        network = f["network"]!!, security = f["security"]!!, sni = f["sni"]!!, host = f["host"]!!, path = f["path"]!!, serviceName = f["service"]!!,
        publicKey = f["pbk"]!!, shortId = f["sid"]!!, fingerprint = f["fp"]!!, flow = f["flow"]!!, method = f["method"]!!)
    val link = runCatching { LinkExporter.build(node()) }.getOrDefault("")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Title(t("s_studio"), back)
        Para(t("d_studio"))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { protos.forEach { p -> Chip(p.label, proto == p) { proto = p } } }
        listOf("name", "server", "port", "id").forEach { k -> OutlinedTextField(f[k]!!, { f[k] = it }, label = { Text(t("f_$k")) }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
        if (proto == Proto.SHADOWSOCKS) OutlinedTextField(f["method"]!!, { f["method"] = it }, label = { Text("method") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        if (proto in setOf(Proto.VLESS, Proto.VMESS, Proto.TROJAN)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("tcp", "ws", "grpc", "xhttp", "httpupgrade").forEach { n -> Chip(n, f["network"] == n) { f["network"] = n } } }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("none", "tls", "reality").forEach { n -> Chip(n, f["security"] == n) { f["security"] = n } } }
            listOf("sni", "host", "path", "service", "fp", "flow").forEach { k -> OutlinedTextField(f[k]!!, { f[k] = it }, label = { Text(k) }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
            if (f["security"] == "reality") listOf("pbk", "sid").forEach { k -> OutlinedTextField(f[k]!!, { f[k] = it }, label = { Text(k) }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
        } else if (proto in setOf(Proto.HYSTERIA2, Proto.TUIC, Proto.ANYTLS)) OutlinedTextField(f["sni"]!!, { f["sni"] = it }, label = { Text("sni") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Text(link, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = cs.onBackground.copy(alpha = .8f))
        BigBtn(t("save"), enabled = link.isNotEmpty() && LinkParser.parse(link) != null) { val n = Store.addLinks(listOf(link to node()), "mine"); report(ctx, n) }
    }
}

@Composable
fun FrontingScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val profiles by Store.profiles.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val cdnable = profiles.filter { p -> p.node()?.let { it.network in setOf("ws", "grpc", "xhttp", "httpupgrade", "splithttp") && it.security == "tls" } == true }.take(200)
    var pick by remember { mutableStateOf<Profile?>(null) }
    var front by remember { mutableStateOf("www.speedtest.net") }
    var addr by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Title(t("s_fronting"), back)
        Para(t("d_fronting"))
        OutlinedTextField(front, { front = it }, label = { Text(t("front_sni")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(addr, { addr = it }, label = { Text(t("front_addr")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        BigBtn(t("make_fronted"), enabled = pick != null) {
            val p = pick ?: return@BigBtn
            val n = p.node() ?: return@BigBtn
            val realHost = n.host.ifEmpty { n.sni.ifEmpty { n.server } }
            val f = n.copy(name = n.name + " · front", server = addr.ifBlank { front }, sni = front, host = realHost)
            val l = LinkExporter.build(f)
            scope.bg(ctx) { Store.addLinks(listOf(l to f), "mine"); Engine.testProfiles(Store.profiles.value.filter { it.link == l }.map { it.id }.toSet()); scope.launch { toast(ctx, t("saved_tested")) } }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(cdnable, key = { it.id }) { p -> Card(Modifier.fillMaxWidth(), selected = pick?.id == p.id, onClick = { pick = p }) { Row { Text(p.name, color = cs.onSurface, modifier = Modifier.weight(1f), maxLines = 1); PingText(p.ping) } } }
        }
    }
}

@Composable
fun RelayScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val clip = LocalClipboardManager.current
    val s by Store.settings.collectAsStateWithLifecycle()
    var testUrl by remember { mutableStateOf("https://www.gstatic.com/generate_204") }
    var out by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Title(t("s_relay"), back)
        Para(t("d_relay"))
        Card(Modifier.fillMaxWidth()) {
            Text(AppsScriptRelay.SCRIPT, fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .85f))
            SmallBtn(t("copy_script")) { clip.setText(AnnotatedString(AppsScriptRelay.SCRIPT)); toast(ctx, t("copied")) }
        }
        OutlinedTextField(s.relayId, { v -> Store.updateSettings { it.copy(relayId = v.trim()) } }, label = { Text(t("deploy_id")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(s.relayFront, { v -> Store.updateSettings { it.copy(relayFront = v.trim()) } }, label = { Text(t("front_sni")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Card(Modifier.fillMaxWidth()) { Toggle(t("use_relay"), s.useRelay, t("use_relay_sub")) { v -> Store.updateSettings { it.copy(useRelay = v) } } }
        OutlinedTextField(testUrl, { testUrl = it }, label = { Text(t("link")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        BigBtn(t("test")) { scope.bg(ctx) { val r = runCatching { AppsScriptRelay.fetch(s.relayId, testUrl, s.relayFront).take(300).ifEmpty { "OK (empty body)" } }.getOrElse { "✗ " + it.message }; scope.launch { out = r } } }
        if (out.isNotEmpty()) Text(out, fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onBackground)
    }
}

@Composable
fun DnsScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by Store.settings.collectAsStateWithLifecycle()
    val connect = rememberConnector()
    val cs = MaterialTheme.colorScheme
    val pings = remember { mutableStateMapOf<String, Int?>() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Title(t("s_dns"), back) { SmallBtn(t("test")) { scope.bg(ctx) { DnsCatalog.all.forEach { d -> val r = DnsCatalog.probe(d.primary); scope.launch { pings[d.id] = r ?: -1 } } } } }
        Para(t("d_dns"))
        listOf(DnsCatalog.SANCTION, DnsCatalog.GAMING, DnsCatalog.SECURE).forEach { g ->
            Text(t("dns_$g"), fontWeight = FontWeight.Bold, color = cs.onBackground)
            DnsCatalog.all.filter { it.group == g }.forEach { d ->
                Card(Modifier.fillMaxWidth(), selected = s.dnsId == d.id, onClick = { Store.updateSettings { it.copy(dnsId = d.id) } }) {
                    Row { Text(d.name, color = cs.onSurface, modifier = Modifier.weight(1f)); Text(d.primary, fontSize = 11.sp, color = cs.onSurface.copy(alpha = .6f)); Spacer(Modifier.width(8.dp)); pings[d.id]?.let { PingText(it) } }
                }
            }
        }
        Card(Modifier.fillMaxWidth(), selected = s.dnsId == "custom", onClick = { Store.updateSettings { it.copy(dnsId = "custom") } }) {
            OutlinedTextField(s.customDns, { v -> Store.updateSettings { it.copy(customDns = v, dnsId = "custom") } }, label = { Text(t("custom_dns")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        BigBtn(t("connect_with") + " " + t("s_dns")) { useMode("dns", "dns"); if (TunService.active) TunService.stop(ctx); scope.launch { kotlinx.coroutines.delay(700); connect() } }
        Spacer(Modifier.height(20.dp))
    }
}

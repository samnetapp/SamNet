package net.samnet.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.samnet.core.*

private val toolList = listOf(
    Triple("ip", "info", 0xFF0EA5E9), Triple("speed", "speed", 0xFF22C55E), Triple("cleanip", "scan", 0xFFF59E0B),
    Triple("dnstest", "shield", 0xFF10B981), Triple("warpscan", "bolt", 0xFFFB923C), Triple("backup", "box", 0xFF8B5CF6),
    Triple("logs", "list", 0xFF64748B), Triple("telegram", "plane", 0xFF5AB6F0),
)

@Composable
fun ToolsScreen(open: (String) -> Unit, back: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Title(t("s_tools"), back)
        toolList.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                row.forEach { (id, g, c) ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { open(if (id == "telegram") "telegram" else "tool:$id") }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        AppIcon(g, Color(c), Color(c).copy(alpha = .55f), 56)
                        Text(t("tool_$id"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun ToolScreen(id: String, back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    var out by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    fun run(block: () -> String) { busy = true; out = "…"; scope.bg(ctx) { val r = runCatching(block).getOrElse { "✗ " + (it.message ?: "error") }; scope.launch { out = r; busy = false } } }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) scope.bg(ctx) { ctx.contentResolver.openOutputStream(uri)!!.use { it.write(Store.exportJson().toByteArray()) }; scope.launch { toast(ctx, t("saved")) } } }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) scope.bg(ctx) { Store.importJson(ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }); scope.launch { toast(ctx, t("restored")) } } }
    val logs by Engine.log.collectAsStateWithLifecycle()
    var sni by remember { mutableStateOf("speed.cloudflare.com") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Title(t("tool_$id"), back)
        Para(t("td_$id"))
        when (id) {
            "ip" -> BigBtn(t("check"), enabled = !busy) { run { ExitCheck.fetch()?.let { "IP: ${it.ip}\n${t("by_country")}: ${it.country}\nColo: ${it.colo}" } ?: t("no_answer") } }
            "speed" -> BigBtn(t("start"), enabled = !busy) {
                run {
                    val t0 = System.nanoTime()
                    val r = Net.request("https://speed.cloudflare.com/__down?bytes=10000000", timeoutMs = 30000, maxBytes = 11 shl 20)
                    val sec = (System.nanoTime() - t0) / 1e9
                    String.format("%.1f Mbit/s  (%.1f MB in %.1f s)", r.body.size * 8 / sec / 1e6, r.body.size / 1e6, sec)
                }
            }
            "cleanip" -> {
                OutlinedTextField(sni, { sni = it }, label = { Text("SNI") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                BigBtn(t("start_scan"), enabled = !busy) {
                    run {
                        val ips = CleanIpScanner.randomIps(CleanIpScanner.cloudflareRanges, 200)
                        val pool = java.util.concurrent.Executors.newFixedThreadPool(32)
                        val hits = java.util.concurrent.ConcurrentLinkedQueue<CleanIpScanner.Hit>()
                        ips.map { ip -> pool.submit { CleanIpScanner.test(ip, sni)?.let { hits.add(it) } } }.forEach { runCatching { it.get() } }
                        pool.shutdown()
                        hits.sortedBy { it.tcpMs + it.tlsMs }.take(15).joinToString("\n") { "${it.ip}  ${it.tcpMs + it.tlsMs} ms  ${it.colo}" }.ifEmpty { t("nothing") }
                    }
                }
            }
            "dnstest" -> BigBtn(t("test"), enabled = !busy) { run { DnsCatalog.all.joinToString("\n") { d -> d.name + ": " + (DnsCatalog.probe(d.primary)?.let { "$it ms" } ?: "✗") } } }
            "warpscan" -> BigBtn(t("start_scan"), enabled = !busy) { run { scanWarpEndpoint()?.also { e -> Store.updateWarp { it.copy(endpoint = e) } } ?: t("nothing") } }
            "backup" -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallBtn(t("export"), Modifier.weight(1f)) { save.launch("samnet-backup.json") }
                SmallBtn(t("restore"), Modifier.weight(1f)) { load.launch(arrayOf("application/json", "*/*")) }
            }
            "logs" -> Card(Modifier.fillMaxWidth()) { Text(logs.takeLast(120).joinToString("\n"), fontSize = 10.sp, fontFamily = FontFamily.Monospace, color = cs.onSurface) }
        }
        if (out.isNotEmpty()) Card(Modifier.fillMaxWidth()) { Text(out, fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = cs.onSurface) }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
fun SettingsScreen(open: (String) -> Unit, back: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by Store.settings.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Title(t("settings"), back)
        Card(Modifier.fillMaxWidth()) {
            Text(t("language"), color = cs.onSurface)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                I18n.languages.forEach { (code, name) -> Chip(name, s.lang == code) { Store.updateSettings { it.copy(lang = code) }; WidgetUpdater.update(ctx) } }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Text(t("theme"), color = cs.onSurface)
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                themes.forEach { (k, th) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(34.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(th.accent, th.bgTop)))
                            .border(if (s.accent == k) 3.dp else 1.dp, if (s.accent == k) cs.onSurface else th.accent, CircleShape).clickable { Store.updateSettings { it.copy(accent = k) } })
                        Text(t("c_$k"), fontSize = 10.sp, color = cs.onSurface.copy(alpha = .7f))
                    }
                }
            }
            Toggle(t("dark"), s.dark) { v -> Store.updateSettings { it.copy(dark = v) } }
        }
        Card(Modifier.fillMaxWidth()) {
            Toggle(t("bypass_ir"), s.bypassIran) { v -> Store.updateSettings { it.copy(bypassIran = v) } }
            Toggle(t("fragment"), s.fragment) { v -> Store.updateSettings { it.copy(fragment = v) } }
            OutlinedTextField(s.remoteDns, { v -> Store.updateSettings { it.copy(remoteDns = v) } }, label = { Text(t("remote_dns")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text(t("refresh_every") + ": " + I18n.num(s.autoRefreshHours) + "h", color = cs.onSurface, fontSize = 13.sp)
            Slider(s.autoRefreshHours.toFloat(), { v -> Store.updateSettings { it.copy(autoRefreshHours = v.toInt()) } }, onValueChangeFinished = { RefreshWorker.schedule(ctx, true) }, valueRange = 1f..24f, steps = 22)
        }
        Card(Modifier.fillMaxWidth()) {
            Text(t("manifest"), color = cs.onSurface, fontWeight = FontWeight.Bold)
            Text(t("manifest_note"), fontSize = 11.sp, color = cs.onSurface.copy(alpha = .6f))
            OutlinedTextField(s.manifestUrl, { v -> Store.updateSettings { it.copy(manifestUrl = v.trim()) } }, label = { Text("https://…/manifest.json") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            SmallBtn(t("update")) { scope.bg(ctx) { val n = Engine.refreshManifest(); scope.launch { toast(ctx, "${I18n.num(n)}") } } }
        }
        Card(Modifier.fillMaxWidth()) {
            Text(t("hide_sections"), color = cs.onSurface)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Sections.all.forEach { sec -> Chip(Sections.title(sec.id), sec.id in s.hiddenSections) { Store.updateSettings { st -> st.copy(hiddenSections = if (sec.id in st.hiddenSections) st.hiddenSections - sec.id else st.hiddenSections + sec.id) } } }
            }
        }
        Card(Modifier.fillMaxWidth(), onClick = { open("licences") }) { Text(t("licences"), color = cs.onSurface) }
        Card(Modifier.fillMaxWidth(), onClick = { runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("$REPO_URL/releases/latest")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }) { Text(t("update") + " · GitHub: samnetapp/SamNet", color = cs.onSurface) }
        Text(t("about") + "  ·  " + BuildConfig.VERSION_NAME, fontSize = 12.sp, color = cs.onBackground.copy(alpha = .5f))
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
fun LicencesScreen(back: () -> Unit) {
    val ctx = LocalContext.current
    val text = remember { ctx.assets.open("licenses.txt").use { it.readBytes().decodeToString() } }
    Column(Modifier.fillMaxSize()) {
        Title(t("licences"), back)
        Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.verticalScroll(rememberScrollState()))
    }
}

package net.samnet.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.samnet.core.*

/** Each protocol or transport gets its own place. The predicate decides which saved configs belong there. */
data class ProtoPlace(val id: String, val label: String, val glyph: String, val c1: Long, val c2: Long, val match: (Node) -> Boolean, val hint: String)

object ProtoPlaces {
    private fun p(id: String, label: String, glyph: String, c1: Long, c2: Long, hint: String, m: (Node) -> Boolean) = ProtoPlace(id, label, glyph, c1, c2, m, hint)
    val all = listOf(
        p("vless", "VLESS", "layers", 0xFF6366F1, 0xFF3730A3, "vless://") { it.protocol == Proto.VLESS },
        p("vmess", "VMess / V2Ray", "layers", 0xFF3B82F6, 0xFF1E3A8A, "vmess://") { it.protocol == Proto.VMESS },
        p("trojan", "Trojan", "shield", 0xFFEF4444, 0xFF7F1D1D, "trojan://") { it.protocol == Proto.TROJAN },
        p("ss", "Shadowsocks", "key", 0xFF64748B, 0xFF1E293B, "ss://") { it.protocol == Proto.SHADOWSOCKS },
        p("hysteria", "Hysteria", "speed", 0xFFF59E0B, 0xFF92400E, "hysteria://") { it.protocol == Proto.HYSTERIA },
        p("hysteria2", "Hysteria2", "speed", 0xFFFB7185, 0xFF9F1239, "hysteria2:// hy2://") { it.protocol == Proto.HYSTERIA2 },
        p("tuic", "TUIC", "bolt", 0xFF14B8A6, 0xFF115E59, "tuic://") { it.protocol == Proto.TUIC },
        p("wireguard", "WireGuard", "chain", 0xFFB91C1C, 0xFF5B0E0E, "wireguard:// .conf") { it.protocol == Proto.WIREGUARD },
        p("awg", "AmneziaWG", "mask", 0xFFF2C94C, 0xFF7A4B00, ".conf (Jc/Jmin/Jmax) vpn://") { it.protocol == Proto.AMNEZIAWG },
        p("openvpn", "OpenVPN", "keyhole", 0xFFF97316, 0xFF9A3412, ".ovpn") { it.protocol == Proto.OPENVPN },
        p("naive", "NaiveProxy", "globe", 0xFF84CC16, 0xFF3F6212, "naive+https://") { it.protocol == Proto.NAIVE },
        p("anytls", "AnyTLS", "lock", 0xFF0EA5E9, 0xFF0C4A6E, "anytls://") { it.protocol == Proto.ANYTLS },
        p("shadowtls", "ShadowTLS", "lock", 0xFF8B5CF6, 0xFF4C1D95, "singbox:// (type shadowtls)") { it.protocol == Proto.SINGBOX_JSON && it.rawConfig.contains("shadowtls") },
        p("reality", "Reality", "mask", 0xFF22D3EE, 0xFF155E75, "vless://…security=reality") { it.security == "reality" },
        p("xhttp", "XHTTP", "wave", 0xFFA3E635, 0xFF4D7C0F, "type=xhttp") { it.network == "xhttp" || it.network == "splithttp" },
        p("grpc", "gRPC", "bars", 0xFF38BDF8, 0xFF075985, "type=grpc") { it.network == "grpc" },
        p("ws", "WebSocket", "swap", 0xFFFACC15, 0xFF854D0E, "type=ws") { it.network == "ws" },
        p("httpupgrade", "HTTPUpgrade", "up", 0xFFFB923C, 0xFF9A3412, "type=httpupgrade") { it.network == "httpupgrade" },
        p("ssh", "SSH", "keyhole", 0xFF94A3B8, 0xFF334155, "ssh://user:pass@host:22") { it.protocol == Proto.SSH },
        p("socks", "SOCKS5", "route", 0xFF10B981, 0xFF064E3B, "socks://") { it.protocol == Proto.SOCKS },
        p("http", "HTTP proxy", "globe", 0xFF06B6D4, 0xFF164E63, "http://") { it.protocol == Proto.HTTP },
        p("dnstt", "DNSTT", "arch", 0xFFF1F5F9, 0xFF94A3B8, "dnstt://") { it.protocol == Proto.DNSTT },
        p("masterdns", "MasterDNS", "bars", 0xFF67E8F9, 0xFF0891B2, "masterdns://") { it.protocol == Proto.MASTERDNS },
        p("stormdns", "StormDNS", "bars", 0xFF818CF8, 0xFF3730A3, "stormdns://") { it.protocol == Proto.STORMDNS },
        p("cottendns", "CottenDNS", "wave", 0xFFE879F9, 0xFF86198F, "cottendns://") { it.protocol == Proto.COTTENDNS },
        p("soar", "Soar", "wing", 0xFF22D3EE, 0xFF0E7490, "soar://") { it.protocol == Proto.SOAR },
        p("singbox", "sing-box JSON", "braces", 0xFF475569, 0xFF0F172A, "singbox://") { it.protocol == Proto.SINGBOX_JSON },
        p("xrayjson", "Xray JSON", "braces", 0xFF525252, 0xFF171717, "{ … }") { it.protocol == Proto.XRAY_JSON },
    )
}

fun toast(ctx: Context, m: String) = Toast.makeText(ctx, m, Toast.LENGTH_SHORT).show()

fun CoroutineScope.bg(ctx: Context, block: () -> Unit) = launch {
    withContext(Dispatchers.IO) { runCatching(block).onFailure { e -> withContext(Dispatchers.Main) { toast(ctx, e.message ?: "error") } } }
}

/** Imports pasted text, a file or a QR: links, subscriptions, .conf/.ovpn/.json, Amnezia vpn:// and Outline ssconf:// keys. */
fun importText(text: String, fileName: String = "", group: String = "mine"): Int {
    val name = fileName.substringBeforeLast('.').ifEmpty { "Imported" }
    var t = text.trim()
    if (t.startsWith("ssconf://")) t = Engine.resolveOutline(t)
    if (t.startsWith("vpn://")) { val n = AmneziaKey.parse(t) ?: return 0; return Store.addLinks(listOf((LinkExporter.link(n, null).ifEmpty { LinkExporter.build(n) }) to n), group) }
    val single: Node? = when {
        t.contains("[Interface]", true) -> runCatching { WireGuardConf.parse(t, name) }.getOrNull()
        t.contains(Regex("(?m)^\\s*remote\\s")) && t.contains("client") -> OpenVpnProfile.parse(t, name)
        t.startsWith("{") && t.contains("\"outbounds\"") && (t.contains("\"type\"")) && !t.contains("\"protocol\"") -> LinkParser.parse("singbox://" + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(t.toByteArray()) + "#" + name)
        t.startsWith("{") -> LinkParser.fromXrayJson(t, name)
        else -> null
    }
    if (single != null) {
        val link = if (single.protocol == Proto.XRAY_JSON) "" else LinkExporter.link(single, null).ifEmpty { LinkExporter.build(single) }
        if (link.isNotEmpty()) return Store.addLinks(listOf(link to single), group)
    }
    if ((t.startsWith("http://") || t.startsWith("https://")) && !t.contains('\n')) {
        val sub = Subscription(name = Uri.parse(t).host ?: "sub", url = t)
        Store.updateSubs { it + sub }
        runCatching { Engine.updateSub(sub) }
        return -1
    }
    return Store.addLinks(Extractor.nodes(t), group)
}

fun report(ctx: Context, n: Int) = toast(ctx, if (n > 0) "${I18n.num(n)} ${t("imported")}" else if (n == -1) t("sub_added") else t("nothing"))

@Composable
fun ImportBar(group: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    val scan = rememberLauncherForActivityResult(ScanContract()) { r -> r.contents?.let { c -> scope.bg(ctx) { val n = importText(c, group = group); scope.launch { report(ctx, n) } } } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.bg(ctx) {
            val text = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
            val n = importText(text, uri.lastPathSegment?.substringAfterLast('/') ?: "", group); scope.launch { report(ctx, n) }
        }
    }
    Box {
        SmallBtn(t("import")) { menu = true }
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text(t("paste")) }, {
                menu = false
                val clip = (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() ?: ""
                scope.bg(ctx) { val n = importText(clip, group = group); scope.launch { report(ctx, n) } }
            })
            DropdownMenuItem({ Text(t("scan_qr")) }, { menu = false; scan.launch(ScanOptions().setOrientationLocked(false).setBeepEnabled(false).setPrompt("")) })
            DropdownMenuItem({ Text(t("file")) }, { menu = false; pick.launch(arrayOf("*/*")) })
        }
    }
}

@Composable
fun TestProgress() {
    val progress by Engine.progress.collectAsStateWithLifecycle()
    val status by Engine.status.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val pr = progress
    if (pr != null) {
        val (d, total) = pr
        Text((if (status == "collect") t("collecting") else t("testing")) + "  ${I18n.num(d)}/${I18n.num(total)}", fontSize = 12.sp, color = cs.onBackground.copy(alpha = .7f))
        LinearProgressIndicator(progress = { if (total == 0) 0f else d / total.toFloat() }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
    } else if (status == "collect") { Text(t("collecting"), fontSize = 12.sp, color = cs.onBackground.copy(alpha = .7f)); LinearProgressIndicator(Modifier.fillMaxWidth()) }
}

/**
 * A list of saved configs for one place. [filter] picks which profiles show; imports land in [group].
 * [header] adds the place's own controls above the list.
 */
@Composable
fun ConfigList(title: String, filter: (Profile, Node?) -> Boolean, group: String = "mine", onBack: () -> Unit, showImport: Boolean = true, header: LazyListScope.() -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val profiles by Store.profiles.collectAsStateWithLifecycle()
    val s by Store.settings.collectAsStateWithLifecycle()
    val subs by Store.subs.collectAsStateWithLifecycle()
    val progress by Engine.progress.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    var query by rememberSaveable { mutableStateOf("") }
    var share by remember { mutableStateOf<Profile?>(null) }
    val mine = remember(profiles) { profiles.filter { p -> filter(p, p.node()) } }
    val shown = mine.filter { (!s.onlyWorking || it.ping != -2 || it.group == "mine") && (query.isBlank() || it.name.contains(query, true) || it.country.equals(query, true) || it.protocol.contains(query, true)) }
        .sortedBy { if (it.ping > 0) it.ping else if (it.ping == -1) 1_000_000 else 2_000_000 }
    Column(Modifier.fillMaxSize()) {
        Title(title, onBack) { if (showImport) ImportBar(group) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallBtn(t("test_all") + " (${I18n.num(mine.size)})", enabled = progress == null && mine.isNotEmpty()) { scope.bg(ctx) { Engine.testProfiles(mine.map { it.id }.toSet()) } }
            SmallBtn(t("best")) { Engine.bestCandidates(1) { p -> mine.any { it.id == p.id } }.firstOrNull()?.let { b -> Store.updateSettings { it.copy(mode = "profile", selectedId = b.id) } } }
            Spacer(Modifier.weight(1f))
            Chip(t("only_working"), s.onlyWorking) { Store.updateSettings { it.copy(onlyWorking = !it.onlyWorking) } }
        }
        TestProgress()
        OutlinedTextField(query, { query = it }, placeholder = { Text(t("search")) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), shape = RoundedCornerShape(14.dp))
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            header()
            if (shown.isEmpty()) item { Text(t("empty"), color = cs.onBackground.copy(alpha = .6f), modifier = Modifier.padding(20.dp)) }
            items(shown, key = { it.id }) { p -> ProfileRow(p, s, subs) { share = p } }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
    share?.let { p -> ShareDialog(p) { share = null } }
}

@Composable
fun ProfileRow(p: Profile, s: Settings, subs: List<Subscription>, onMore: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val sel = s.mode == "profile" && s.selectedId == p.id
    Card(Modifier.fillMaxWidth(), selected = sel, onClick = { Store.updateSettings { it.copy(mode = "profile", selectedId = p.id, lastMethod = "configs") } }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (p.country.isNotEmpty()) { CountryBadge(p.country); Spacer(Modifier.width(8.dp)) }
            Column(Modifier.weight(1f)) {
                Text(p.name, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                Text(p.protocol + "  ·  " + groupLabel(p, subs), fontSize = 11.sp, color = cs.onSurface.copy(alpha = .55f), maxLines = 1)
            }
            PingText(p.ping)
            Spacer(Modifier.width(6.dp))
            Text("···", color = cs.onSurface.copy(alpha = .7f), modifier = Modifier.clip(CircleShape).clickable { onMore() }.padding(6.dp))
        }
    }
}

fun groupLabel(p: Profile, subs: List<Subscription>) = when {
    p.group == "free" -> t("free") + if (p.source.isNotEmpty()) " · " + p.source else ""
    p.group == "mine" -> t("mine")
    p.group.startsWith("admin:") -> "Sam net"
    p.group.startsWith("sub:") -> subs.firstOrNull { "sub:${it.id}" == p.group }?.name ?: t("subs")
    else -> p.group
}

fun qrBitmap(text: String) = runCatching {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 600, 600)
    Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888).apply { for (x in 0 until 600) for (y in 0 until 600) setPixel(x, y, if (m[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE) }.asImageBitmap()
}.getOrNull()

@Composable
fun ShareDialog(p: Profile, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val link = remember(p) { LinkExporter.rename(p.link, p.name) }
    val qr = remember(link) { qrBitmap(link) }
    var rename by remember { mutableStateOf(p.name) }
    AlertDialog(onDismissRequest = onClose, title = { Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }, text = {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            qr?.let { Image(it, null, Modifier.size(220.dp).clip(RoundedCornerShape(12.dp))) }
            OutlinedTextField(rename, { rename = it }, label = { Text(t("name")) }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                SmallBtn(t("save")) { Store.updateProfiles { l -> l.map { if (it.id == p.id) it.copy(name = rename, link = LinkExporter.rename(it.link, rename)) else it } }; onClose() }
                SmallBtn(t("studio_edit")) { pendingStudio = p.link; onClose() }
            }
        }
    }, confirmButton = {
        TextButton({
            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("config", link))
            toast(ctx, t("copied")); onClose()
        }) { Text(t("copy")) }
    }, dismissButton = {
        TextButton({ Store.updateProfiles { l -> l.filter { it.id != p.id } }; onClose() }) { Text(t("delete"), color = Bad) }
    })
}

/** A link handed from a config row to Config Studio. */
var pendingStudio: String? = null

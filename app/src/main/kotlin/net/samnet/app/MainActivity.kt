package net.samnet.app

import android.app.Activity
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

/** One place on the home pages. [c1]/[c2] are the icon gradient, [glyph] its line drawing. */
data class Section(val id: String, val page: Int, val glyph: String, val c1: Long, val c2: Long, val mode: String? = null)

object Sections {
    val all = listOf(
        // page 1
        Section("pulse", 0, "pulse", 0xFFFF6A3D, 0xFFB5179E, "pulse"),
        Section("approute", 0, "route", 0xFF00C6FF, 0xFF0061FF),
        Section("quick", 0, "rocket", 0xFF3EA6FF, 0xFF1565FF, "auto"),
        Section("outline", 0, "ring", 0xFF1E7B5A, 0xFF0E3D2C),
        Section("windscribe", 0, "wind", 0xFF2B3A55, 0xFF0F1626),
        Section("proton", 0, "triangle", 0xFF6D4AFF, 0xFF2A1A6B),
        Section("amnezia", 0, "mask", 0xFFF2C94C, 0xFF7A4B00),
        Section("github", 0, "branch", 0xFF4A4F5A, 0xFF1E2127),
        Section("cloudedge", 0, "cloud", 0xFF1FD1A1, 0xFF0A6E55),
        Section("game", 0, "pad", 0xFF4ADE80, 0xFF15803D, "game"),
        Section("tgproxy", 0, "plane", 0xFF5AB6F0, 0xFF2A7FC4),
        Section("free", 0, "cloudDown", 0xFF7DD3FC, 0xFF0EA5E9),
        Section("store", 0, "bag", 0xFF38BDF8, 0xFF1D4ED8),
        Section("widget", 0, "tiles", 0xFFFF5A6E, 0xFFC81E3A),
        Section("studio", 0, "sliders", 0xFF7C6CF2, 0xFF4338CA),
        Section("openvpn", 0, "keyhole", 0xFFF97316, 0xFF9A3412),
        Section("tools", 0, "folder", 0xFF3A3F4B, 0xFF1C1F26),
        Section("fronting", 0, "swap", 0xFFFACC15, 0xFFCA8A04),
        Section("iran", 0, "pin", 0xFF22C55E, 0xFFB91C1C),
        Section("dns", 0, "shield", 0xFF34D399, 0xFF059669, "dns"),
        // page 2
        Section("wireguard", 1, "chain", 0xFFB91C1C, 0xFF5B0E0E),
        Section("masque", 1, "mask", 0xFF60A5FA, 0xFF1E40AF, "masque"),
        Section("pathfinder", 1, "compass", 0xFF2563EB, 0xFF0B1E5B),
        Section("tor", 1, "rings", 0xFF9B7BD8, 0xFF4C2A85, "tor"),
        Section("psiphon", 1, "zigzag", 0xFFEF4444, 0xFF991B1B, "psiphon"),
        Section("warp", 1, "bolt", 0xFFFB923C, 0xFFEA580C, "warp"),
        Section("warp2", 1, "bolt2", 0xFFFDBA74, 0xFFC2410C, "warp2"),
        Section("engine", 1, "atom", 0xFFA78BFA, 0xFF6D28D9, "engine"),
        Section("dedicated", 1, "crown", 0xFFF59E0B, 0xFFB45309),
        Section("masterdns", 1, "bars", 0xFF67E8F9, 0xFF0891B2),
        Section("cottendns", 1, "wave", 0xFFE879F9, 0xFF86198F),
        Section("dnstt", 1, "arch", 0xFFF1F5F9, 0xFF94A3B8),
        Section("direct", 1, "arrow", 0xFF22C55E, 0xFF15803D, "direct"),
        Section("soar", 1, "wing", 0xFF22D3EE, 0xFF0E7490),
        // page 3
        Section("relay", 2, "braces", 0xFF4285F4, 0xFF1A3D8F),
        Section("sni", 2, "globe", 0xFFEF4444, 0xFFB91C1C, "sni"),
    )
    fun byId(id: String) = all.firstOrNull { it.id == id }
    fun title(id: String) = I18n.t("s_$id")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        val start = intent?.getStringExtra("open")
        setContent { Root(start) }
    }
}

@Composable
private fun Root(start: String?) {
    val s by Store.settings.collectAsStateWithLifecycle()
    I18n.lang = s.lang
    val th = themes[s.accent] ?: themes.values.first()
    val scheme = if (s.dark) darkColorScheme(
        primary = th.accent, background = th.bgBottom, surface = Color(0xFF17151E), surfaceVariant = Color(0xFF1E1B27),
        onBackground = Color(0xFFF2EFF8), onSurface = Color(0xFFF2EFF8), outline = Color(0xFF2E2A3A), onPrimary = Color.White,
    ) else lightColorScheme(primary = th.accent, background = Color(0xFFF3F1F8), surface = Color.White, surfaceVariant = Color(0xFFECE8F4), outline = Color(0xFFD9D3E6), onPrimary = Color.White)
    val typo = Typography().let { ty ->
        fun f(x: TextStyle) = x.copy(fontFamily = Vazir)
        Typography(f(ty.displayLarge), f(ty.displayMedium), f(ty.displaySmall), f(ty.headlineLarge), f(ty.headlineMedium), f(ty.headlineSmall),
            f(ty.titleLarge), f(ty.titleMedium), f(ty.titleSmall), f(ty.bodyLarge), f(ty.bodyMedium), f(ty.bodySmall), f(ty.labelLarge), f(ty.labelMedium), f(ty.labelSmall))
    }
    MaterialTheme(colorScheme = scheme, typography = typo) {
        CompositionLocalProvider(LocalLayoutDirection provides if (I18n.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            val nav = remember { mutableStateListOf<String>().apply { if (start != null) add(start) } }
            val bg = if (s.dark) Brush.verticalGradient(listOf(th.bgTop, th.bgBottom)) else Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xFFEDE9F6)))
            Box(Modifier.fillMaxSize().background(bg).systemBarsPadding()) {
                val open: (String) -> Unit = { nav.add(it) }
                val back: () -> Unit = { if (nav.isNotEmpty()) nav.removeAt(nav.lastIndex) }
                BackHandler(nav.isNotEmpty()) { back() }
                if (nav.isEmpty()) Home(open) else Box(Modifier.fillMaxSize().padding(horizontal = 14.dp)) { Screen(nav.last(), open, back) }
            }
        }
    }
}

// ------------------------------------------------------------------ home

@Composable
fun rememberConnector(): () -> Unit {
    val ctx = LocalContext.current
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { if (it.resultCode == Activity.RESULT_OK) TunService.start(ctx) }
    return {
        if (TunService.active) TunService.stop(ctx)
        else { val i = VpnService.prepare(ctx); if (i != null) perm.launch(i) else TunService.start(ctx) }
    }
}

/** Picks a method (and remembers it for the connect card), then connects. */
fun useMode(mode: String, section: String) {
    Store.updateSettings { it.copy(mode = mode, lastMethod = section) }
}

@Composable
private fun Home(open: (String) -> Unit) {
    val st by TunService.state.collectAsStateWithLifecycle()
    val s by Store.settings.collectAsStateWithLifecycle()
    val man by Store.manifest.collectAsStateWithLifecycle()
    val cs = MaterialTheme.colorScheme
    val pages = 3
    val pager = rememberPagerState { pages }
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        // top bar: live speed, status
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph("up", cs.onBackground.copy(alpha = .7f), 14); Text(" " + speed(st.up), fontSize = 11.sp, color = cs.onBackground.copy(alpha = .7f))
            Spacer(Modifier.width(10.dp))
            Glyph("down", cs.onBackground.copy(alpha = .7f), 14); Text(" " + speed(st.down), fontSize = 11.sp, color = cs.onBackground.copy(alpha = .7f))
            Spacer(Modifier.weight(1f))
            Logo(22); Spacer(Modifier.width(6.dp)); Text("Sam net", fontWeight = FontWeight.Bold, color = cs.onBackground, fontSize = 15.sp)
            Spacer(Modifier.width(8.dp))
            Box(Modifier.size(10.dp).clip(CircleShape).background(when (st.phase) { VpnState.Phase.CONNECTED -> Ok; VpnState.Phase.CONNECTING -> Warn; VpnState.Phase.ERROR -> Bad; else -> cs.onBackground.copy(alpha = .3f) }))
        }
        ConnectCard(st, s)
        man.notices.firstOrNull()?.let { n ->
            Card(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) {
                Text(n.name, fontWeight = FontWeight.Bold, color = cs.onSurface, fontSize = 13.sp); if (n.value.isNotEmpty()) Text(n.value, fontSize = 12.sp, color = cs.onSurface.copy(alpha = .7f))
            }
        }
        HorizontalPager(pager, Modifier.weight(1f)) { page ->
            val list = Sections.all.filter { it.page == page && it.id !in s.hiddenSections }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 8.dp)) {
                list.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        row.forEach { sec -> Tile(sec, Modifier.weight(1f)) { open(sec.id) } }
                        repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        // page dots + search
        Row(Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(50)).background(cs.surface.copy(alpha = .7f)).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(pages) { i -> Box(Modifier.padding(horizontal = 3.dp).size(if (pager.currentPage == i) 9.dp else 7.dp).clip(CircleShape).background(if (pager.currentPage == i) cs.onSurface else cs.onSurface.copy(alpha = .35f)).clickable { scope.launch { pager.animateScrollToPage(i) } }) }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.clip(CircleShape).clickable { search = true }.padding(2.dp)) { Glyph("search", cs.onSurface, 16) }
        }
        Dock(open)
    }
    if (search) SearchDialog({ search = false }) { search = false; open(it) }
}

@Composable
private fun Tile(sec: Section, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).clickable { onClick() }.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AppIcon(sec.glyph, Color(sec.c1), Color(sec.c2), 58)
        Spacer(Modifier.height(6.dp))
        Text(Sections.title(sec.id), fontSize = 11.sp, color = MaterialTheme.colorScheme.onBackground, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 2.dp))
    }
}

@Composable
private fun ConnectCard(st: VpnState, s: Settings) {
    val cs = MaterialTheme.colorScheme
    val toggle = rememberConnector()
    val sec = Sections.byId(s.lastMethod)
    Card(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (sec != null) AppIcon(sec.glyph, Color(sec.c1), Color(sec.c2), 40) else AppIcon("rocket", Color(0xFF3EA6FF), Color(0xFF1565FF), 40)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(if (st.phase == VpnState.Phase.IDLE || st.phase == VpnState.Phase.ERROR) (sec?.let { Sections.title(it.id) } ?: Modes.label(s.mode)) else st.label,
                    fontWeight = FontWeight.Bold, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(when (st.phase) {
                    VpnState.Phase.CONNECTED -> listOf(st.country, st.ip.take(20), "${I18n.num(st.ping)} ms").filter { it.isNotBlank() }.joinToString(" · ")
                    VpnState.Phase.CONNECTING -> t("connecting") + (if (st.step.isNotEmpty()) " · " + st.step else "")
                    VpnState.Phase.ERROR -> st.error.take(90)
                    else -> t("last_ready")
                }, fontSize = 12.sp, color = if (st.phase == VpnState.Phase.ERROR) Bad else cs.onSurface.copy(alpha = .65f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            val on = st.phase == VpnState.Phase.CONNECTED
            val busy = st.phase == VpnState.Phase.CONNECTING
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(62.dp).clip(CircleShape).background(if (on) Ok else if (busy) Warn else cs.primary).clickable { toggle() }, contentAlignment = Alignment.Center) { Glyph("power", Color.White, 30) }
                Text(if (on || busy) t("disconnect") else t("connect"), fontSize = 11.sp, color = cs.onSurface.copy(alpha = .8f))
            }
        }
    }
}

@Composable
private fun Dock(open: (String) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val items = listOf(Triple("protocols", "layers", listOf(0xFF6366F1, 0xFF312E81)), Triple("configs", "list", listOf(0xFF0EA5E9, 0xFF075985)),
        Triple("subs", "cloudDown", listOf(0xFF10B981, 0xFF065F46)), Triple("settings", "gear", listOf(0xFF6B7280, 0xFF374151)))
    Row(Modifier.fillMaxWidth().padding(12.dp).clip(RoundedCornerShape(26.dp)).background(cs.surface.copy(alpha = .75f)).border(1.dp, cs.outline.copy(alpha = .6f), RoundedCornerShape(26.dp)).padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceEvenly) {
        items.forEach { (id, g, c) ->
            Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable { open(id) }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                AppIcon(g, Color(c[0]), Color(c[1]), 48); Text(t(id), fontSize = 10.sp, color = cs.onSurface.copy(alpha = .8f))
            }
        }
    }
}

@Composable
private fun SearchDialog(onClose: () -> Unit, onOpen: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    val hits = Sections.all.filter { q.isBlank() || Sections.title(it.id).contains(q, true) || it.id.contains(q, true) } +
        listOf("protocols", "configs", "subs", "settings", "telegram", "licences").map { Section(it, 9, "list", 0xFF555555, 0xFF333333) }.filter { q.isNotBlank() && t(it.id).contains(q, true) }
    AlertDialog(onDismissRequest = onClose, confirmButton = { TextButton(onClose) { Text(t("cancel")) } }, text = {
        Column {
            OutlinedTextField(q, { q = it }, placeholder = { Text(t("search")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                hits.forEach { h ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onOpen(h.id) }.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(h.glyph, Color(h.c1), Color(h.c2), 32); Spacer(Modifier.width(10.dp)); Text(if (h.page == 9) t(h.id) else Sections.title(h.id))
                    }
                }
            }
        }
    })
}

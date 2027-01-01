package net.samnet.app

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

val Vazir = FontFamily(Font(R.font.vazirmatn_regular, FontWeight.Normal), Font(R.font.vazirmatn_bold, FontWeight.Bold))

fun t(k: String) = I18n.t(k)

/** User-picked themes: accent plus the two colours of the dark background gradient. */
data class ThemeSpec(val accent: Color, val bgTop: Color, val bgBottom: Color)

val themes = linkedMapOf(
    "black" to ThemeSpec(Color(0xFF9D6BFF), Color(0xFF101014), Color(0xFF000000)),
    "purple" to ThemeSpec(Color(0xFFB26BFF), Color(0xFF231338), Color(0xFF0B0714)),
    "blue" to ThemeSpec(Color(0xFF4F8DFF), Color(0xFF0E2344), Color(0xFF060B16)),
    "ocean" to ThemeSpec(Color(0xFF26C6DA), Color(0xFF0B3340), Color(0xFF041116)),
    "red" to ThemeSpec(Color(0xFFFF5470), Color(0xFF3A0F18), Color(0xFF120407)),
    "green" to ThemeSpec(Color(0xFF2FD27A), Color(0xFF0D3222), Color(0xFF04110B)),
    "orange" to ThemeSpec(Color(0xFFFF9A3C), Color(0xFF3A220C), Color(0xFF120A03)),
    "pink" to ThemeSpec(Color(0xFFFF6FB5), Color(0xFF3A1030), Color(0xFF12050E)),
    "gold" to ThemeSpec(Color(0xFFE8C15A), Color(0xFF332A10), Color(0xFF100D04)),
    "mint" to ThemeSpec(Color(0xFF5EEAD4), Color(0xFF0F2E2B), Color(0xFF050F0E)),
)

val Ok = Color(0xFF2FD27A); val Warn = Color(0xFFFFC14D); val Bad = Color(0xFFFF5470)

@Composable
fun Card(modifier: Modifier = Modifier, selected: Boolean = false, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(if (selected) cs.primary.copy(alpha = .16f) else cs.surface.copy(alpha = .82f))
            .border(1.dp, if (selected) cs.primary.copy(alpha = .8f) else cs.outline.copy(alpha = .6f), RoundedCornerShape(18.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier).padding(12.dp),
        content = content,
    )
}

@Composable
fun SmallBtn(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Text(label, fontSize = 13.sp, color = if (enabled) cs.primary else cs.onSurface.copy(alpha = .4f), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        modifier = modifier.clip(RoundedCornerShape(12.dp)).background(cs.primary.copy(alpha = .14f)).clickable(enabled) { onClick() }.padding(horizontal = 12.dp, vertical = 8.dp))
}

@Composable
fun BigBtn(label: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, enabled: Boolean = true, onClick: () -> Unit) {
    Text(label, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White, textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (enabled) color else color.copy(alpha = .35f)).clickable(enabled) { onClick() }.padding(vertical = 13.dp))
}

@Composable
fun Chip(label: String, on: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Text(label, fontSize = 12.sp, color = if (on) cs.onPrimary else cs.onSurface.copy(alpha = .8f), maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) cs.primary else cs.surface).border(1.dp, if (on) cs.primary else cs.outline, RoundedCornerShape(50))
            .clickable { onClick() }.padding(horizontal = 12.dp, vertical = 6.dp))
}

@Composable
fun Toggle(label: String, value: Boolean, sub: String = "", onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
            if (sub.isNotEmpty()) Text(sub, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .55f), fontSize = 11.sp)
        }
        Switch(value, onChange)
    }
}

@Composable
fun Title(text: String, onBack: (() -> Unit)? = null, action: @Composable RowScope.() -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) Box(Modifier.size(36.dp).clip(CircleShape).clickable { onBack() }, contentAlignment = Alignment.Center) { Glyph("back", cs.onBackground, 20) }
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = cs.onBackground, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        action()
    }
}

@Composable
fun Para(text: String) = Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = .75f), lineHeight = 20.sp)

@Composable
fun CountryBadge(cc: String) {
    Text(cc, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = .15f)).padding(horizontal = 6.dp, vertical = 2.dp))
}

fun speed(b: Long): String = when {
    b >= 1_000_000 -> String.format("%.1f MB/s", b / 1e6)
    b >= 1000 -> String.format("%.0f KB/s", b / 1e3)
    else -> "$b B/s"
}

@Composable
fun PingText(ping: Int) = when {
    ping > 0 -> Text("${I18n.num(ping)} ms", fontSize = 13.sp, color = if (ping < 400) Ok else if (ping < 1200) Warn else Color(0xFFFF8A5C))
    ping == -2 -> Text(t("dead"), fontSize = 12.sp, color = Bad)
    else -> Text(t("untested"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .45f))
}

/** Sam net's own app-tile icon: a rounded square with a two-colour gradient and a white line glyph. */
@Composable
fun AppIcon(glyph: String, c1: Color, c2: Color, size: Int = 60) {
    Box(Modifier.size(size.dp).shadow(6.dp, RoundedCornerShape((size * .28f).dp)).clip(RoundedCornerShape((size * .28f).dp))
        .background(Brush.linearGradient(listOf(c1, c2), Offset(0f, 0f), Offset(size * 3f, size * 3f))), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.White.copy(alpha = .22f), Color.Transparent), endY = size * 1.2f)))
        Glyph(glyph, Color.White, (size * .52f).toInt())
    }
}

private fun DrawScope.line(c: Color, w: Float, x1: Float, y1: Float, x2: Float, y2: Float, sw: Float) =
    drawLine(c, Offset(w * x1, w * y1), Offset(w * x2, w * y2), sw, StrokeCap.Round)

private fun DrawScope.poly(c: Color, w: Float, st: Stroke, vararg p: Float, close: Boolean = false) {
    val path = Path().apply { moveTo(w * p[0], w * p[1]); var i = 2; while (i < p.size) { lineTo(w * p[i], w * p[i + 1]); i += 2 }; if (close) close() }
    drawPath(path, c, style = st)
}

/** Line glyphs drawn in code (no third-party artwork). */
@Composable
fun Glyph(kind: String, tint: Color, size: Int = 22) {
    Canvas(Modifier.size(size.dp)) {
        val w = this.size.width; val sw = w * .09f; val st = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val c = Offset(w / 2, w / 2)
        when (kind) {
            "home" -> poly(tint, w, st, .15f, .45f, .5f, .15f, .85f, .45f, .85f, .85f, .15f, .85f, close = true)
            "list" -> for (i in 0..2) { val y = .27f + i * .23f; drawCircle(tint, w * .05f, Offset(w * .18f, w * y)); line(tint, w, .34f, y, .86f, y, sw) }
            "gear" -> { drawCircle(tint, w * .3f, style = st); drawCircle(tint, w * .1f, style = st); for (i in 0 until 8) { val a = Math.toRadians(i * 45.0); line(tint, w, .5f + .3f * cos(a).toFloat(), .5f + .3f * sin(a).toFloat(), .5f + .43f * cos(a).toFloat(), .5f + .43f * sin(a).toFloat(), sw) } }
            "power" -> { drawArc(tint, -60f, 300f, false, topLeft = Offset(w * .18f, w * .2f), size = Size(w * .64f, w * .64f), style = st); line(tint, w, .5f, .1f, .5f, .48f, sw) }
            "back" -> poly(tint, w, st, .62f, .2f, .32f, .5f, .62f, .8f)
            "search" -> { drawCircle(tint, w * .25f, Offset(w * .43f, w * .43f), style = st); line(tint, w, .62f, .62f, .85f, .85f, sw) }
            "down" -> { line(tint, w, .5f, .15f, .5f, .85f, sw); poly(tint, w, st, .25f, .6f, .5f, .85f, .75f, .6f) }
            "up" -> { line(tint, w, .5f, .15f, .5f, .85f, sw); poly(tint, w, st, .25f, .4f, .5f, .15f, .75f, .4f) }
            "bolt" -> poly(tint, w, st, .58f, .08f, .22f, .56f, .48f, .56f, .4f, .92f, .78f, .42f, .52f, .42f, close = true)
            "bolt2" -> { poly(tint, w, st, .42f, .08f, .14f, .5f, .34f, .5f, .28f, .85f, .56f, .42f, .38f, .42f, close = true); poly(tint, w, st, .75f, .2f, .55f, .55f, .72f, .55f, .66f, .9f, .9f, .5f, .74f, .5f, close = true) }
            "pulse" -> poly(tint, w, st, .08f, .55f, .3f, .55f, .4f, .25f, .55f, .8f, .65f, .45f, .92f, .45f)
            "route" -> { drawCircle(tint, w * .08f, Offset(w * .2f, w * .8f)); line(tint, w, .2f, .8f, .2f, .5f, sw); poly(tint, w, st, .2f, .5f, .5f, .3f, .8f, .3f); poly(tint, w, st, .2f, .5f, .5f, .6f, .8f, .6f); drawCircle(tint, w * .07f, Offset(w * .82f, w * .3f)); drawCircle(tint, w * .07f, Offset(w * .82f, w * .6f)) }
            "rocket" -> { poly(tint, w, st, .5f, .1f, .68f, .35f, .68f, .68f, .32f, .68f, .32f, .35f, close = true); poly(tint, w, st, .32f, .5f, .18f, .7f, .32f, .7f); poly(tint, w, st, .68f, .5f, .82f, .7f, .68f, .7f); line(tint, w, .5f, .76f, .5f, .92f, sw); drawCircle(tint, w * .06f, Offset(w * .5f, w * .42f)) }
            "ring" -> { drawArc(tint, 110f, 300f, false, topLeft = Offset(w * .15f, w * .15f), size = Size(w * .7f, w * .7f), style = st); drawCircle(tint, w * .1f, c) }
            "wind" -> { for (i in 0..2) { val y = .3f + i * .2f; drawArc(tint, 180f, 180f, false, topLeft = Offset(w * (.55f - i * .05f), w * (y - .1f)), size = Size(w * .25f, w * .2f), style = st); line(tint, w, .12f, y, .6f + (-.05f * i), y, sw) } }
            "triangle" -> poly(tint, w, st, .5f, .14f, .88f, .82f, .12f, .82f, close = true)
            "mask" -> { drawOval(tint, Offset(w * .1f, w * .3f), Size(w * .8f, w * .42f), style = st); drawCircle(tint, w * .08f, Offset(w * .33f, w * .5f)); drawCircle(tint, w * .08f, Offset(w * .67f, w * .5f)) }
            "branch" -> { drawCircle(tint, w * .09f, Offset(w * .3f, w * .2f), style = st); drawCircle(tint, w * .09f, Offset(w * .3f, w * .8f), style = st); drawCircle(tint, w * .09f, Offset(w * .72f, w * .35f), style = st); line(tint, w, .3f, .3f, .3f, .7f, sw); drawArc(tint, 0f, 90f, false, topLeft = Offset(w * .3f - w * .42f + w * .42f, w * .44f - w * .2f), size = Size(w * .42f, w * .4f), style = st) }
            "cloud" -> { drawCircle(tint, w * .17f, Offset(w * .36f, w * .52f), style = st); drawCircle(tint, w * .2f, Offset(w * .58f, w * .45f), style = st); line(tint, w, .2f, .7f, .8f, .7f, sw) }
            "cloudDown" -> { drawCircle(tint, w * .16f, Offset(w * .34f, w * .45f), style = st); drawCircle(tint, w * .19f, Offset(w * .58f, w * .38f), style = st); line(tint, w, .5f, .5f, .5f, .9f, sw); poly(tint, w, st, .36f, .76f, .5f, .9f, .64f, .76f) }
            "pad" -> { drawRoundRect(tint, Offset(w * .08f, w * .3f), Size(w * .84f, w * .44f), androidx.compose.ui.geometry.CornerRadius(w * .2f), style = st); line(tint, w, .25f, .52f, .4f, .52f, sw); line(tint, w, .325f, .44f, .325f, .6f, sw); drawCircle(tint, w * .05f, Offset(w * .65f, w * .47f)); drawCircle(tint, w * .05f, Offset(w * .75f, w * .57f)) }
            "plane" -> poly(tint, w, st, .1f, .48f, .9f, .15f, .7f, .85f, .48f, .62f, .1f, .48f, close = true)
            "bag" -> { drawRoundRect(tint, Offset(w * .18f, w * .35f), Size(w * .64f, w * .52f), androidx.compose.ui.geometry.CornerRadius(w * .08f), style = st); drawArc(tint, 180f, 180f, false, topLeft = Offset(w * .35f, w * .15f), size = Size(w * .3f, w * .4f), style = st) }
            "tiles" -> for (i in 0..1) for (j in 0..1) drawRoundRect(tint, Offset(w * (.14f + i * .38f), w * (.14f + j * .38f)), Size(w * .3f, w * .3f), androidx.compose.ui.geometry.CornerRadius(w * .07f), style = st)
            "sliders" -> for (i in 0..2) { val y = .25f + i * .25f; line(tint, w, .15f, y, .85f, y, sw); drawCircle(tint, w * .08f, Offset(w * (.3f + i * .2f), w * y)) }
            "keyhole" -> { drawCircle(tint, w * .36f, c, style = st); drawCircle(tint, w * .1f, Offset(w * .5f, w * .43f)); line(tint, w, .5f, .45f, .5f, .68f, sw * 1.4f) }
            "folder" -> { val cs2 = listOf(.2f to .2f, .55f to .2f, .2f to .55f, .55f to .55f); cs2.forEach { (x, y) -> drawRoundRect(tint.copy(alpha = .9f), Offset(w * x, w * y), Size(w * .25f, w * .25f), androidx.compose.ui.geometry.CornerRadius(w * .06f)) } }
            "swap" -> { line(tint, w, .15f, .35f, .85f, .35f, sw); poly(tint, w, st, .7f, .2f, .85f, .35f, .7f, .5f); line(tint, w, .85f, .65f, .15f, .65f, sw); poly(tint, w, st, .3f, .5f, .15f, .65f, .3f, .8f) }
            "pin" -> { drawCircle(tint, w * .16f, Offset(w * .5f, w * .38f), style = st); poly(tint, w, st, .27f, .5f, .5f, .9f, .73f, .5f) }
            "shield" -> { poly(tint, w, st, .5f, .1f, .84f, .24f, .8f, .58f, .5f, .9f, .2f, .58f, .16f, .24f, close = true); poly(tint, w, st, .35f, .5f, .47f, .62f, .67f, .4f) }
            "chain" -> { drawRoundRect(tint, Offset(w * .08f, w * .36f), Size(w * .46f, w * .28f), androidx.compose.ui.geometry.CornerRadius(w * .14f), style = st); drawRoundRect(tint, Offset(w * .46f, w * .36f), Size(w * .46f, w * .28f), androidx.compose.ui.geometry.CornerRadius(w * .14f), style = st) }
            "compass" -> { drawCircle(tint, w * .38f, c, style = st); poly(tint, w, st, .62f, .3f, .55f, .55f, .38f, .7f, .45f, .45f, close = true) }
            "rings" -> { drawCircle(tint, w * .38f, c, style = st); drawCircle(tint, w * .24f, c, style = st); drawCircle(tint, w * .09f, c) }
            "zigzag" -> poly(tint, w, st, .12f, .7f, .3f, .3f, .5f, .7f, .7f, .3f, .88f, .7f)
            "atom" -> { drawOval(tint, Offset(w * .1f, w * .35f), Size(w * .8f, w * .3f), style = st); withTransform({ rotate(60f, c) }) { drawOval(tint, Offset(w * .1f, w * .35f), Size(w * .8f, w * .3f), style = st) }; withTransform({ rotate(-60f, c) }) { drawOval(tint, Offset(w * .1f, w * .35f), Size(w * .8f, w * .3f), style = st) }; drawCircle(tint, w * .07f, c) }
            "crown" -> poly(tint, w, st, .15f, .75f, .15f, .3f, .35f, .5f, .5f, .22f, .65f, .5f, .85f, .3f, .85f, .75f, close = true)
            "bars" -> for (i in 0..2) drawRoundRect(tint, Offset(w * .15f, w * (.15f + i * .26f)), Size(w * .7f, w * .18f), androidx.compose.ui.geometry.CornerRadius(w * .05f), style = st)
            "wave" -> for (i in 0..2) { val y = .3f + i * .2f; val p = Path().apply { moveTo(w * .1f, w * y); cubicTo(w * .3f, w * (y - .12f), w * .5f, w * (y + .12f), w * .9f, w * y) }; drawPath(p, tint, style = st) }
            "arch" -> { drawArc(tint, 180f, 180f, false, topLeft = Offset(w * .15f, w * .2f), size = Size(w * .7f, w * .7f), style = st); line(tint, w, .15f, .55f, .15f, .85f, sw); line(tint, w, .85f, .55f, .85f, .85f, sw); line(tint, w, .38f, .6f, .62f, .6f, sw) }
            "arrow" -> { line(tint, w, .12f, .5f, .85f, .5f, sw); poly(tint, w, st, .6f, .25f, .85f, .5f, .6f, .75f); line(tint, w, .12f, .25f, .12f, .75f, sw) }
            "wing" -> { poly(tint, w, st, .1f, .65f, .45f, .35f, .9f, .2f, .6f, .55f, .1f, .65f, close = true) }
            "braces" -> { poly(tint, w, st, .35f, .15f, .22f, .25f, .22f, .42f, .12f, .5f, .22f, .58f, .22f, .75f, .35f, .85f); poly(tint, w, st, .65f, .15f, .78f, .25f, .78f, .42f, .88f, .5f, .78f, .58f, .78f, .75f, .65f, .85f) }
            "globe" -> { drawCircle(tint, w * .37f, c, style = st); drawOval(tint, Offset(w * .32f, w * .13f), Size(w * .36f, w * .74f), style = st); line(tint, w, .13f, .5f, .87f, .5f, sw) }
            "scan" -> { poly(tint, w, st, .12f, .3f, .12f, .12f, .3f, .12f); poly(tint, w, st, .7f, .12f, .88f, .12f, .88f, .3f); poly(tint, w, st, .88f, .7f, .88f, .88f, .7f, .88f); poly(tint, w, st, .3f, .88f, .12f, .88f, .12f, .7f); line(tint, w, .25f, .5f, .75f, .5f, sw) }
            "info" -> { drawCircle(tint, w * .38f, c, style = st); line(tint, w, .5f, .45f, .5f, .7f, sw); drawCircle(tint, w * .05f, Offset(w * .5f, w * .3f)) }
            "box" -> { drawRoundRect(tint, Offset(w * .15f, w * .3f), Size(w * .7f, w * .55f), androidx.compose.ui.geometry.CornerRadius(w * .06f), style = st); line(tint, w, .1f, .3f, .9f, .3f, sw); line(tint, w, .5f, .3f, .5f, .85f, sw) }
            "layers" -> for (i in 0..1) { val o = i * .2f; poly(tint, w, st, .5f, .15f + o, .88f, .35f + o, .5f, .55f + o, .12f, .35f + o, close = true) }
            "speed" -> { drawArc(tint, 150f, 240f, false, topLeft = Offset(w * .12f, w * .15f), size = Size(w * .76f, w * .76f), style = st); line(tint, w, .5f, .53f, .68f, .33f, sw) }
            "key" -> { drawCircle(tint, w * .16f, Offset(w * .3f, w * .5f), style = st); line(tint, w, .46f, .5f, .88f, .5f, sw); line(tint, w, .75f, .5f, .75f, .65f, sw) }
            "lock" -> { drawRoundRect(tint, Offset(w * .2f, w * .45f), Size(w * .6f, w * .42f), androidx.compose.ui.geometry.CornerRadius(w * .08f), style = st); drawArc(tint, 180f, 180f, false, topLeft = Offset(w * .3f, w * .15f), size = Size(w * .4f, w * .55f), style = st) }
            else -> drawCircle(tint, w * .3f, c, style = st)
        }
    }
}

@Composable
fun Logo(size: Int = 30) {
    val c1 = Color(0xFFC084FC); val c2 = Color(0xFF7C3AED)
    Canvas(Modifier.size(size.dp)) {
        val k = this.size.width / 108f
        val p = Path().apply {
            moveTo(66 * k, 36 * k); cubicTo(62 * k, 31 * k, 57 * k, 29 * k, 51 * k, 29 * k); cubicTo(42 * k, 29 * k, 36 * k, 34 * k, 36 * k, 41 * k)
            cubicTo(36 * k, 48 * k, 42 * k, 51 * k, 51 * k, 53 * k); cubicTo(61 * k, 55 * k, 68 * k, 58 * k, 68 * k, 66 * k)
            cubicTo(68 * k, 73 * k, 61 * k, 79 * k, 52 * k, 79 * k); cubicTo(45 * k, 79 * k, 40 * k, 76 * k, 36 * k, 71 * k)
        }
        val scale = 1.35f; val off = -(54 * k) * (scale - 1)
        withTransform({ translate(off, off); scale(scale, scale, Offset.Zero) }) {
            drawPath(p, Brush.linearGradient(listOf(c1, c2), Offset(36 * k, 29 * k), Offset(68 * k, 79 * k)), style = Stroke(9 * k, cap = StrokeCap.Round))
            drawCircle(Color(0xFFE9D5FF), 7 * k, Offset(66 * k, 36 * k)); drawCircle(c2, 7 * k, Offset(36 * k, 71 * k))
        }
    }
}

@Composable
fun Sparkline(values: List<Long>, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val max = (values.maxOrNull() ?: 1L).coerceAtLeast(1L).toFloat()
        val p = Path()
        values.forEachIndexed { i, v -> val x = size.width * i / (values.size - 1); val y = size.height * (1 - v / max); if (i == 0) p.moveTo(x, y) else p.lineTo(x, y) }
        drawPath(p, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
    }
}

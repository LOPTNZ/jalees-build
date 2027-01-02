package jalees.notes

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.data.Library
import jalees.library.Label
import jalees.ui.*

/** «شكل الدفتر»: each choice drawn as it will be, and made at once behind the sheet. */
object NotebookLook { val styles = listOf("list" to "قوائم", "cover" to "على الغلاف", "index" to "فهرس", "tabs" to "فواصل")
    fun open() = Over.sheet(tall = true) { c -> SheetPage("شكل الدفتر", c, action = "تم" to c) { Choices() } }
    fun style(s: String) { if (s == Real.style) return; Opened.clear(); Desk.go(null); if (s == "list") Real.turn(false) else Real.style = s }
    /** the settings' switch */
    fun turn(want: Boolean) { if (want == Real.on) return; Opened.clear(); Desk.go(null); Real.turn(want) }
    @Composable fun ColumnScope.Choices() { val s = Library.state.settings; val now = Real.style; key(s.raw.obj("nb")) { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { for ((k, n) in styles) Option(n, now == k, Modifier.weight(1f)) { style(k) }.let { } } }
        if (now == "list") { jalees.library.Hint("الدفتر الحقيقي: دفتر قدامك، تختار منه شي فينفتح وتتقلب صفحاته لين توصل له."); return }
        Label("الغلاف"); Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for ((k, n, b) in listOf(Triple("app", "لون جليس", Binding.of("app"))) + Binding.all.map { Triple(it.key, it.name, it) }) { val on = Real.cover == k; Column(Modifier.press(label = n) { host.tick(); Real.cover = k }.semantics { selected = on }.width(62.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) { Box(Modifier.size(44.dp), Alignment.Center) { Box(Modifier.size(36.dp).clip(CircleShape).background(Brush.linearGradient(listOf(b.a, b.b)))); if (on) Box(Modifier.size(44.dp).border(2.dp, L.ink, CircleShape)) }; T(n, body(12, if (on) Semi else Regular, if (on) L.ink else L.ink2), lines = 1) } } }
        Label("النقش"); Seg(listOf("star" to "نجوم", "frame" to "إطار", "plain" to "سادة"), Real.ornament) { Real.ornament = it }; Group { ToggleRow("شريط مطاطي", Real.band, last = true) { Real.band = it } }
        Label("الورق"); Seg(listOf("plain" to "سادة", "lines" to "مسطّر", "dots" to "منقّط"), Real.paper) { Real.paper = it }; Label("لون الورق"); Seg(listOf("auto" to "حسب الوضع", "cream" to "كريمي", "white" to "أبيض", "night" to "ليلي"), Real.tone) { Real.tone = it }
        Label("سرعة التقليب"); Seg(listOf("calm" to "هادئة", "normal" to "عادية", "quick" to "سريعة"), Real.pace) { Real.pace = it } }
    /** a small drawing of a shape of the notebook, as he has it now */
    @Composable private fun Option(name: String, on: Boolean, m: Modifier, run: () -> Unit) { val l = L; val b = Binding.of(Real.cover); val p = paperLook(); val k = styles.first { it.second == name }.first; val rtl = !Lang.english
        Column(m.press(label = name) { host.tick(); run() }.semantics { selected = on }, Arrangement.spacedBy(7.dp), Alignment.CenterHorizontally) { Box(Modifier.fillMaxWidth().height(118.dp).clip(Corner.button).background(l.surface).border(if (on) 2.dp else 1.dp, if (on) l.primary else l.line, Corner.button), Alignment.Center) { Canvas(Modifier.fillMaxSize()) { small(k, b, p, l, rtl) } }; T(name, body(13, if (on) Semi else Regular, if (on) l.primary else l.ink), lines = 1, min = androidx.compose.ui.unit.TextUnit(9f, androidx.compose.ui.unit.TextUnitType.Sp)) } }
    private fun DrawScope.small(k: String, b: Binding, p: Look, l: Look, rtl: Boolean) { val w = 52 * density; val h = 78 * density; val x = (size.width - w) / 2; val y = (size.height - h) / 2 - 2 * density; val u = density * 0.26f; fun bar(at: Float, top: Float, wide: Float, c: Color, hh: Float = 2.4f) { val s = Size(wide * density, hh * density); drawRoundRect(c, Offset(if (rtl) x + w - at * density - s.width else x + at * density, y + top * density), s, CornerRadius(s.height / 2)) }
        if (k == "list") { for (i in 0..4) { drawRoundRect(l.surface2, Offset(x - 4 * density, y + i * 16 * density), Size(w + 8 * density, 13 * density), CornerRadius(3.5f * density)); bar(1f, i * 16f + 5.2f, 26f - i % 2 * 6, l.ink2.copy(alpha = 0.7f)) }; return }
        if (k == "cover") { block(b, p, rtl, u, Rect(x, y, x + w, y + h), true); translate(x, y) { inset(0f, 0f, size.width - w, size.height - h) { cover(b, Real.ornament, rtl, u) } }; bar(17f, 13f, 20f, b.foil, 3.4f); for (i in 0..5) bar(11f, 24f + i * 8, 24f, b.ink.copy(alpha = 0.72f), 1.8f); return }
        block(b, p, rtl, u, Rect(x, y, x + w, y + h), true); drawRoundRect(p.bg, Offset(x, y), Size(w, h), CornerRadius(2.5f * density)); if (k == "index") { bar(17f, 9f, 18f, p.ink, 3f); for (i in 0..5) { bar(7f, 20f + i * 9, 17f - i % 3 * 3, p.ink2, 2f); bar(41f, 20f + i * 9, 4f, p.primary, 2f) } }
        else { bar(7f, 9f, 20f, p.ink, 3f); for (i in 0..4) bar(7f, 20f + i * 10, 34f - i % 2 * 8, p.ink2.copy(alpha = 0.7f), 2f); for ((i, c) in listOf(Hue.Amber, Hue.Teal, Hue.Coral, Hue.Violet, Hue.Blue, Hue.Green).withIndex()) { val tw = (if (i == 1) 9 else 7) * density; drawRoundRect(c.color(true), Offset(if (rtl) x - tw + 1 else x + w - 1, y + (6 + i * 11) * density), Size(tw, 9 * density), CornerRadius(2.5f * density)) } } }
}

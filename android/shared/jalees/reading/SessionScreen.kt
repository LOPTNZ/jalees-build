package jalees.reading

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jalees.base.*
import jalees.data.*
import jalees.library.*
import jalees.notes.*
import jalees.ui.*

/** The session over everything: the book, the clock, quick notes, sounds, a countdown, pause and end. */
@Composable fun SessionHost() {
    // what it showed stays while it goes down
    val b = Reading.book; val t = Reading.timer; var last by remember { mutableStateOf<Pair<Book, JObj>?>(null) }; if (b != null && t != null) SideEffect { last = b to t }
    host.Back(Reading.screen) { Reading.hide() }
    AnimatedVisibility(Reading.screen && t != null, enter = slideInVertically(spring(0.95f, 380f)) { it }, exit = slideOutVertically(tween(240)) { it }) { val (bk, tm) = (if (b != null && t != null) b to t else last) ?: return@AnimatedVisibility; Stage(bk, tm) }
}

private val panel = Color.White.copy(alpha = 0.07f)
@Composable private fun Stage(b: Book, t: JObj) {
    val l = L; val ink = l.stageInk; val dim = ink.copy(alpha = 0.78f); val cover = if (Library.state.settings.raw.bool("sessCover")) picture(b.cover?.let { "soft:$it" }) else null; val ms = Reading.elapsed(t); val on = t.optNum("startedAt") != null
    Box(Modifier.fillMaxSize().background(l.stage).press(dim = 1f) {}) {
        cover?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop); Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.62f))) }
        // (pause and end stay in sight on a short phone; what is above them scrolls)
        Column(Modifier.align(Alignment.TopCenter).widthIn(max = 560.dp).fillMaxHeight().padding(top = LocalInsets.current.top, bottom = LocalInsets.current.bottom + 10.dp).padding(horizontal = 16.dp)) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
                Box(Modifier.fillMaxWidth().height(50.dp)) { Box(Modifier.align(Alignment.CenterStart).press(label = "تصغير") { Reading.hide() }.size(44.dp), Alignment.Center) { Icon(Ic.ChevronDown, 24, ink) }; T(b.verbs.sess, display(18, color = ink), Modifier.align(Alignment.Center), 1) }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(panel).padding(16.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) { T(b.verbs.now, body(13, color = dim)); T(b.posLabel, body(13.5, color = dim), lines = 1, align = TextAlign.Center); Plain(b.title, display(24, Bold, ink), lines = 2, align = TextAlign.Center, line = 1.3f); if (b.author.isNotEmpty()) Plain("بقلم ".tr + b.author, body(14, color = dim), lines = 1, align = TextAlign.Center) }
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
                    Plain(Reading.clock(ms, true), body(60f / l.scale, Medium, ink).copy(fontFeatureSettings = "tnum"), lines = 1, align = TextAlign.Center)
                    T(if (on) "جارية" else "متوقفة مؤقتًا", body(14, Medium, if (on) l.accent else dim)); Reading.left?.let { T(if (it > 0) "متبقي " + Reading.clock(it + 999) else "انتهى العد التنازلي", body(13, color = dim)) }
                }
                for (r in listOf(NoteKind.Quote to NoteKind.Thought, NoteKind.Char to NoteKind.Word)) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { for (k in listOf(r.first, r.second)) Wide(k.icon, k.label, Color.White.copy(alpha = 0.08f), ink, Modifier.weight(1f)) { NoteForms.add(b, k) } }
                Column(Modifier.fillMaxWidth().clip(Corner.card).background(panel).padding(14.dp), Arrangement.spacedBy(10.dp)) {
                    Row { T("أصوات خلفية", body(13, color = dim), Modifier.weight(1f)); T(Reading.sounds.firstOrNull { it.first == Reading.sound }?.second ?: "", body(13, color = ink)) }
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Dot(Ic.Previous, "السابق", ink) { Reading.nextSound(-1) }; Dot(if (Reading.soundOn) Ic.Pause else Ic.Play, if (Reading.soundOn) "إيقاف الصوت" else "تشغيل الصوت", ink) { Reading.toggleSound() }; Dot(Ic.Next, "التالي", ink) { Reading.nextSound(1) }; Slider(Reading.volume, 0.0..1.0, "الصوت", Modifier.weight(1f), l.accent, Color.White.copy(alpha = 0.2f)) { Reading.loud(it) } } }
                    Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) { T("عدّ تنازلي", body(13, color = dim), Modifier.weight(1f)); if (t.optObj("cd") != null) T("إلغاء", body(13, Semi, l.accent), Modifier.press { Reading.countdownOff() }.padding(horizontal = 6.dp, vertical = 4.dp)) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for (m in listOf(15, 25, 45, 60)) { val now = t.optObj("cd")?.int("min") == m; Box(Modifier.weight(1f).press { host.tick(); Reading.countdown(m) }.clip(Corner.pill).background(if (now) l.accent else Color.Transparent).border(1.dp, if (now) l.accent else Color.White.copy(alpha = 0.4f), Corner.pill).height(36.dp).semantics { selected = now }, Alignment.Center) { T("$m د", body(14, if (now) Semi else Regular, if (now) Color(0xFF1B1204) else ink), lines = 1) } } }
                }
            }
            Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(10.dp)) { Wide(if (on) Ic.Pause else Ic.Play, if (on) "إيقاف مؤقت" else "استئناف", Color.White.copy(alpha = 0.12f), ink, Modifier.weight(1f)) { if (on) Reading.pause() else Reading.resume() }; Wide(Ic.Stop, "إنهاء", hex("d4493c"), Color.White, Modifier.weight(1f)) { if (on) Reading.pause(); Over.sheet { EndSheet(it) } } }
        }
    }
}
@Composable private fun Wide(i: ImageVector, s: String, ground: Color, ink: Color, m: Modifier, run: () -> kotlin.Unit) = Row(m.press(run = run).clip(Corner.card).background(ground).height(56.dp), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Icon(i, 19, ink); T(s, body(15.5, Medium, ink), lines = 1) }
@Composable private fun Dot(i: ImageVector, s: String, ink: Color, run: () -> kotlin.Unit) = Box(Modifier.press(label = s, run = run).size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.1f)), Alignment.Center) { Icon(i, 18, ink) }

/** «إنهاء الجلسة»: where he reached, what that comes to, kept or not. */
@Composable fun EndSheet(close: () -> kotlin.Unit) {
    val b = remember { Reading.book }; val t = remember { Reading.timer }; if (b == null || t == null) { LaunchedEffect(Unit) { close() }; return }
    val ms = remember { Reading.elapsed() }; val from = remember { Reading.suggested() }; var vi by remember { mutableIntStateOf(from.first) }; var pos by remember { mutableDoubleStateOf(from.second) }; var min by remember { mutableStateOf<Double?>(null) }; var err by remember { mutableStateOf("") }; val read = min ?: (ms / 60_000); val l = L
    fun name(i: Int) = "المجلد ${i + 1}".tr + b.volumes.getOrNull(i)?.title.orEmpty().let { if (it.isEmpty()) "" else " · $it" }
    SheetPage("إنهاء الجلسة", close, b.title + " · " + Words.fmtMin(read)) {
        if (b.series) MenuRow("المجلد", name(vi)) { b.volumes.indices.map { i -> Pick(name(i), i == vi, plain = true) { vi = i } } }
        Label(if (b.unit.time) "وين وصلت (الوقت)" else "وين وصلت (${b.unit.label})"); PlaceBox(b.unit.time, pos, b.volumes.getOrNull(vi)?.total) { pos = it; err = "" }
        if (b.unit.time) Hint("اقترحت لك الموضع من مدة الجلسة وسرعة الاستماع (×${Json.num(b.speed)}). عدّله إذا يختلف.")
        val n = Reading.between(b, t.int("vi"), t.num("pos"), vi, pos); val sp = if (read >= 1 && n > 0) n / (read / 60) else null
        Hint(if (b.unit.time) "استمعت إلى " + Words.fmtMin(n) + " من الكتاب" else (if (b.isAudio) "استمعت إلى " else "قرأت ") + Words.cnt(n, b.unit.forms) + (sp?.let { " · " + Words.n0(it) + " " + b.unit.pl + " في الساعة" } ?: ""))
        if (min != null) { Label("المدة"); TimeBoxes(min!!) { min = it; err = "" } } else { val long = read > Reading.LONG; Row(Modifier.press { min = Math.round(ms / 60_000).toDouble() }.heightIn(min = 36.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(Ic.Clock, 16, if (long) l.accentInk else l.primary); T(if (long) "المدة طويلة. لو نسيتها شغّالة، عدّلها" else "تعديل المدة", body(14, Medium, if (long) l.accentInk else l.primary)) } }
        if (err.isNotEmpty()) T(err, body(14, color = l.danger))
        JButton("حفظ الجلسة", Modifier.fillMaxWidth(), primary = true) { err = Reading.save(vi, pos, min) ?: ""; if (err.isEmpty()) close() }
        Box(Modifier.fillMaxWidth().press { if (ms > 180_000) Over.ask("تترك جلسة {} بدون حفظ؟".put(Words.fmtMin(ms / 60_000)), null, "لا تحفظها") { Reading.drop(); close() } else { Reading.drop(); close() } }.heightIn(min = 44.dp), Alignment.Center) { T("لا تحفظ الجلسة", body(15, color = l.ink2)) }
    }
}

/** The session put aside: a small pill with its time, in a page's head; pressed, it comes back. */
@Composable fun SessionChip(m: Modifier = Modifier) { if (Reading.timer == null || Reading.screen) return; val l = L; val beat by rememberInfiniteTransition().animateFloat(1f, 0.35f, infiniteRepeatable(tween(700), RepeatMode.Reverse))
    Row(m.press(label = "العودة للجلسة") { Reading.open() }.clip(Corner.pill).background(l.accentSoft).height(32.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.size(8.dp).alpha(if (Reading.running) beat else 1f).clip(CircleShape).background(l.accent)); Plain(Reading.clock(Reading.elapsed()), body(13.5, Semi, l.accentInk).copy(fontFeatureSettings = "tnum"), lines = 1) } }

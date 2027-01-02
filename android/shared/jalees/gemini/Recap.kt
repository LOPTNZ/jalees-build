package jalees.gemini

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.data.*
import jalees.library.Face
import jalees.library.Hint
import jalees.notes.Characters
import jalees.novels.*
import jalees.ui.*
import kotlinx.coroutines.*

/** «وين وصلنا؟» (Recap.swift): back to a novel after days away, what happened up to the chapter he is at, and nothing of what comes after. Written on his server from the chapters themselves (server/recap.js); kept on the phone once it came. */
object Recap {
    /** whole days since he last read this novel; null when he never did */
    fun daysAway(n: Int, now: Double = secs()): Int? = Db.one("SELECT MAX(at) AS a FROM history WHERE novel=?", n)?.num("a")?.takeIf { it > 0 }?.let { maxOf(0, ((now - it) / 86_400).toInt()) }
    /** long enough away, and enough read, for the page to offer it by itself */
    fun offers(days: Int?, read: Int) = (days ?: 0) >= 5 && read >= 5
    private class Kept(val to: String, val chapter: String, val recap: JObj)
    private fun kept(n: Int) = Db.get("recap.$n")?.let(Json::obj)?.let { Kept(it.str("to"), it.str("chapter"), it.obj("recap")) }?.takeIf { it.recap.isNotEmpty() }
    private fun name(c: Chapter) = if (c.numbered) c.num else c.label.tr

    fun open(n: Novel, c: Chapter, resume: (() -> kotlin.Unit)? = null) = Over.sheet(tall = true) { Page(n, c, resume, it) }
    @Composable private fun Page(n: Novel, c: Chapter, resume: (() -> kotlin.Unit)?, close: () -> kotlin.Unit) { var r by remember { mutableStateOf<JObj?>(null) }; var upTo by remember { mutableStateOf("") }; var st by remember { mutableStateOf<JObj?>(null) }; var run by remember { mutableIntStateOf(0) }; var again by remember { mutableStateOf(false) }; val l = L
        LaunchedEffect(run) { val k = kept(n.id); if (!again && k?.to == c.url) { r = k.recap; upTo = k.chapter; return@LaunchedEffect }; var fresh = again; again = false
            while (true) { val o = if (!Server.usable) null else try { Json.obj(Server.ask("/recap", jobj("url" to n.url, "to" to c.url, "days" to (daysAway(n.id) ?: 0), "again" to fresh), 30_000)) } catch (_: Server.Failed) { null }; fresh = false; st = o ?: jobj("state" to "failed")
                if (o?.str("state") == "ready") { Db.set("recap.${n.id}", Json.write(jobj("to" to c.url, "chapter" to name(c), "at" to secs(), "recap" to o.obj("recap")))); upTo = name(c); r = o.obj("recap"); host.tick("ok"); return@LaunchedEffect }; if (o?.str("state") !in listOf("work", "rest")) return@LaunchedEffect; delay(3000) } }
        SheetPage("وين وصلنا؟", close, n.title) { val x = r; if (x != null) Telling(n, x, upTo, if (resume == null) null else ({ close(); resume() })) { r = null; st = null; again = true; run++ }
            else Column(Modifier.card(), Arrangement.spacedBy(14.dp)) { val s = st; when (s?.str("state")) { null -> Box(Modifier.fillMaxWidth().padding(vertical = 30.dp), Alignment.Center) { Spinner(26) }
                "work", "rest" -> { val d = s.int("done"); val t = s.int("total"); T(if (s.str("state") == "rest" && s.num("until") / 1000 > secs() + 90) "حصة Gemini خلصت مؤقتًا، ويكمل وحده بعدها." else if (d >= t) "أكتب لك الملخص…" else "أراجع الفصول اللي قرأتها…", body(16, Medium)); Box(Modifier.fillMaxWidth().height(6.dp).clip(Corner.pill).background(l.line)) { Box(Modifier.fillMaxWidth(if (t > 0) (d / t.toFloat()).coerceIn(0f, 1f) else 0f).fillMaxHeight().background(l.primary)) }; T("$d من $t", body(13, color = l.ink2)); Hint("تقدر تقفل الصفحة، يكمل على سيرفرك وتلقاه جاهز لما ترجع.") }
                "keys" -> T("يحتاج مفتاح Gemini على سيرفرك. ترسله من: ترجمة جليس ← السيرفر.", body(15), line = 1.6f); "none" -> T("هذي الرواية مو محفوظة على سيرفرك، والملخص ينكتب من فصولها هناك.", body(15), line = 1.6f)
                else -> { T(if (Server.on) "ما قدرت أوصل للسيرفر أو ما كمل الملخص." else "«وين وصلنا؟» ينكتب على سيرفرك، وما فيه سيرفر مربوط.", body(15), line = 1.6f); if (Server.on) JButton("حاول مرة ثانية") { st = null; run++ } else JButton("اربط سيرفرك") { ServerDoor.open() } } } } } }
    @Composable private fun Head(s: String) = T(s, display(18), Modifier.semantics { heading() }, 1)
    /** (Arabic words from the right, in an English Jalees too) */
    @Composable private fun Told(s: String, size: Number = 16.5, m: Modifier = Modifier) = CompositionLocalProvider(LocalLayoutDirection provides if (s.any { it in '\u0600'..'\u06FF' }) LayoutDirection.Rtl else LayoutDirection.Ltr) { Plain(s, body(size), m.fillMaxWidth(), line = 1.75f) }
    @Composable private fun Telling(n: Novel, r: JObj, upTo: String, resume: (() -> kotlin.Unit)?, anew: () -> kotlin.Unit) { val l = L; Hint("لين الفصل {}، وما فيه شي من بعده.".put(upTo))
        r.str("short").takeIf { it.isNotEmpty() }?.let { Told(it, 17, Modifier.clip(Corner.card).background(l.primary.copy(alpha = 0.13f)).border(1.dp, l.primary.copy(alpha = 0.35f), Corner.card).padding(16.dp)) }; r.str("recent").takeIf { it.isNotEmpty() }?.let { Head("وقفت عند"); Told(it) }
        val arcs = r.objs("arcs"); if (arcs.isNotEmpty()) { Head("القصة من البداية"); Column { arcs.forEachIndexed { i, a -> Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(14.dp)) { Column(Modifier.padding(top = 8.dp).width(13.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) { Box(Modifier.size(13.dp).border(2.5.dp, l.primary, CircleShape)); if (i < arcs.size - 1) Box(Modifier.width(2.dp).weight(1f).background(l.line)) }
            Column(Modifier.weight(1f).padding(bottom = if (i == arcs.size - 1) 0.dp else 20.dp), Arrangement.spacedBy(5.dp)) { Plain(a.str("title"), body(16.5, Semi)); val f = a.str("from"); val t = a.str("to"); Plain(if (f == t) "الفصل {}".put(f) else "الفصول {}".put(f + " إلى ".tr + t), body(12.5, Medium, l.primary)); Told(a.str("text"), 15.5) } } } } }
        val people = r.objs("people"); if (people.isNotEmpty()) { Head("تذكّرهم"); val chars = Library.state.book(n.book)?.chars ?: emptyList(); Group { people.forEachIndexed { i, p -> val who = p.str("n"); val w = Words.norm(who); val c = chars.firstOrNull { Words.norm(it.name) == w || it.alias.isNotEmpty() && Words.norm(it.alias) == w }
            // one he has a page for in his notebook opens it
            Cell(last = i == people.size - 1, m = if (c == null) Modifier else Modifier.pressRow { Characters.open(n.book, c.id) }) { Face(c ?: Person(jobj("name" to who)), 38, false); Column(Modifier.weight(1f).padding(vertical = 4.dp), Arrangement.spacedBy(2.dp)) { Plain(who, body(15.5, Semi)); Plain(p.str("w"), body(14, color = l.ink2), line = 1.55f) }; if (c != null) Icon(onward, 14, l.ink2) } } } }
        val open = r.strs("open"); if (open.isNotEmpty()) { Head("للحين معلّق"); for (t in open) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Box(Modifier.padding(top = 10.dp).size(7.dp).clip(CircleShape).background(l.accent)); Told(t, 15.5) } }
        if (resume != null) JButton("تابع القراءة", Modifier.fillMaxWidth(), primary = true, icon = Ic.Book) { resume() }; JButton("اكتبه من جديد", Modifier.fillMaxWidth()) { anew() } }
}

package jalees.notes

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.data.*
import jalees.library.langs
import jalees.ui.*

/** «مراجعة بالتكرار المتباعد» / «اختبار الكلمات»: flash cards, four meanings to choose from, or the word typed (WordReview.swift). */
@Stable class Review(book: String?) {
    enum class Mode(val title: String, val say: String, val icon: ImageVector) { Cards("بطاقات", "اقلب البطاقة وقيّم نفسك", Ic.Stack), Choice("اختيار من متعدد", "اختر المعنى الصحيح من أربعة", Ic.List), Typed("اكتبها", "شاهد المعنى واكتب الكلمة", Ic.Pencil) }
    data class Q(val book: String, val id: String) { val b get() = Library.state.book(book); val w get() = b?.items(NoteKind.Word)?.firstOrNull { it.id == id } }
    val srs = Stage.srs; var sel by mutableStateOf(book); var mode by mutableStateOf(Mode.Cards); var reverse by mutableStateOf(false)
    var queue by mutableStateOf(emptyList<Q>()); var i by mutableIntStateOf(0); var started by mutableStateOf(false); var flipped by mutableStateOf(false); var done by mutableIntStateOf(0); var known by mutableIntStateOf(0); var missed by mutableStateOf(emptyList<Q>()); var options by mutableStateOf(emptyList<String>()); var picked by mutableStateOf<String?>(null); var typed by mutableStateOf(""); var result by mutableStateOf<Boolean?>(null)
    val now get() = queue.getOrNull(i)

    fun load(all: Boolean) { var p = pool(sel); if (mode != Mode.Cards) p = p.filter { answer(it.w!!).isNotEmpty() }; begin(if (srs && !all) p.filter { due(it.w!!) }.sortedBy { it.w!!.raw.optObj("srs")?.num("due") ?: 0.0 } else p.shuffled()) }
    fun begin(l: List<Q>) { queue = l; i = 0; done = 0; known = 0; started = true; missed = emptyList(); prepare() }
    /** the question at [i]: the four choices, or an empty answer */
    private fun prepare() { flipped = false; picked = null; result = null; typed = ""; val w = now?.w; options = if (mode != Mode.Choice || w == null) emptyList() else answer(w).let { a -> (pool(null).map { answer(it.w!!) }.filter { it.isNotEmpty() && it != a }.distinct().shuffled().take(3) + a).shuffled() } }
    private fun keep(q: Q, g: String) = Library.changeBook(q.book) { b -> b.edit("words" to b.raw.objs("words").map { if (it.str("id") == q.id) it.with("srs" to next(it.optObj("srs"), g)) else it }) }
    private fun count(ok: Boolean) { done++; val q = now; if (ok) known++ else if (q != null && q !in missed) missed = missed + q; host.tick(if (ok) "ok" else "no") }
    fun grade(g: String) { val q = now ?: return; keep(q, g); if (g == "again") queue = queue + q; count(g != "again"); go() }
    fun knew(yes: Boolean) { count(yes); go() }
    /** an answer chosen or typed: scheduled like «جيدة» or «مرة أخرى», and it waits for «التالي» */
    fun finish(ok: Boolean) { if (result != null) return; val q = now ?: return; result = ok; if (srs) { keep(q, if (ok) "good" else "again"); if (!ok) queue = queue + q }; count(ok) }
    fun check() { if (typed.isNotBlank()) finish(norm(typed) == norm(now?.w?.word ?: "")) }
    fun go() { i++; prepare() }

    companion object {
        fun pool(book: String?) = Library.state.books.filter { book == null || it.id == book }.flatMap { b -> b.items(NoteKind.Word).map { Q(b.id, it.id) } }
        fun due(w: Note, t: Double = now()) = (w.raw.optObj("srs")?.num("due") ?: 0.0) <= t
        /** the meaning to test: the translation, else what he wrote */
        fun answer(w: Note) = w.raw.str("tr").ifEmpty { w.meaning }
        /** loosely: no diacritics, one form of alef, yaa and taa marbuta */
        fun norm(s: String): String { var t = s.replace(Regex("[\u064B-\u065F\u0670\u0640]"), ""); for ((a, b) in listOf("أ" to "ا", "إ" to "ا", "آ" to "ا", "ى" to "ي", "ة" to "ه")) t = t.replace(a, b); return t.lowercase().trim() }
        /** The next review of a word: again in 10 minutes; hard, good, easy further each time. */
        fun next(s: JObj?, g: String, t: Double = now()): JObj { var ease = (s?.num("ease", 2.5) ?: 2.5).let { if (it == 0.0) 2.5 else it }; var ivl = s?.num("ivl") ?: 0.0; var reps = s?.num("reps") ?: 0.0; fun r(d: Double): Double { return Math.round(d).toDouble() }
            when (g) { "again" -> return jobj("ease" to maxOf(1.3, ease - 0.2), "ivl" to 0, "reps" to 0, "due" to t + 600_000); "hard" -> { ivl = maxOf(1.0, r((if (ivl > 0) ivl else 1.0) * 1.2)); ease = maxOf(1.3, ease - 0.15) }; "good" -> { ivl = if (reps == 0.0) 1.0 else if (reps == 1.0) 3.0 else r(ivl * ease); reps++ }; else -> { ivl = if (reps == 0.0) 3.0 else r(maxOf(1.0, ivl) * ease * 1.3); ease += 0.15; reps++ } }
            return jobj("ease" to ease, "ivl" to ivl, "reps" to reps, "due" to t + ivl * 86_400_000) }
        private val voices = mapOf("en" to "en-US", "ar" to "ar-SA", "fr" to "fr-FR", "es" to "es-ES", "de" to "de-DE", "tr" to "tr-TR", "it" to "it-IT", "ru" to "ru-RU", "ja" to "ja-JP", "ko" to "ko-KR", "zh" to "zh-CN", "pt" to "pt-BR")
        fun say(w: Note) { val c = w.raw.str("lang").ifEmpty { if (w.word.any { it in '\u0600'..'\u06FF' }) "ar" else "en" }; host.say(w.word, voices[c.lowercase()] ?: c) }
    }
}

object WordReview {
    fun open(book: String?) = Over.sheet(tall = true) { Sheet(book, it) }
    @Composable private fun Sheet(book: String?, close: () -> kotlin.Unit) { val r = remember { Review(book) }; val l = L
        SheetPage(if (r.srs) "مراجعة بالتكرار المتباعد" else "اختبار الكلمات", close) { val q = r.now; val w = q?.w; val b = q?.b
            if (Review.pool(book).isEmpty()) T("ما فيه كلمات للمراجعة.", body(15, color = l.ink2)) else if (!r.started) Start(r, book) else if (r.queue.isEmpty()) Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) { T("ما فيه كلمات تناسب هذه الطريقة", display(19)); T("الكلمات هنا بلا معنى مسجّل.", body(14, color = l.ink2)); JButton("رجوع", primary = true) { r.started = false } }
            else if (q == null) End(r, close) else if (w == null || b == null) LaunchedEffect(r.i) { r.go() } else Ask(r, b, w) } }
    @Composable private fun RowScope.Stat(n: Int, s: String, c: Color) = Column(Modifier.weight(1f).clip(Corner.button).background(L.surface2).heightIn(min = 72.dp).padding(8.dp), Arrangement.Center, Alignment.CenterHorizontally) { Plain("$n", display(26, Bold, c)); T(s, body(12, color = L.ink2), lines = 1) }
    @Composable private fun Start(r: Review, book: String?) { val l = L; val p = Review.pool(r.sel); val due = p.count { Review.due(it.w!!) }
        if (book == null) MenuOf({ listOf<Item>(Pick("كل الكتب", r.sel == null) { r.sel = null }) + Library.state.books.filter { it.items(NoteKind.Word).isNotEmpty() }.map { x -> Pick(x.title, r.sel == x.id, plain = true) { r.sel = x.id } } }, Modifier.fillMaxWidth()) { open -> Row(Modifier.fillMaxWidth().press(run = open).clip(Corner.control).background(l.surface2).heightIn(min = 46.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) { Plain(Library.state.book(r.sel)?.title ?: "كل الكتب".tr, body(15), Modifier.weight(1f), 1); Icon(Ic.ChevronDown, 15, l.ink2) } }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Stat(due, "مستحقة", l.primary); Stat(p.size, "كل الكلمات", l.ink) }; T("طريقة المراجعة", display(17))
        for (m in Review.Mode.entries) if (m != Review.Mode.Choice || Review.pool(null).map { Review.answer(it.w!!) }.filter { it.isNotEmpty() }.distinct().size >= 4) { val on = r.mode == m; Row(Modifier.fillMaxWidth().press { r.mode = m; host.tick() }.clip(Corner.button).background(l.surface).border(if (on) 1.5.dp else 1.dp, if (on) l.primary else l.line, Corner.button).heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Icon(m.icon, 20, if (on) l.primary else l.ink2); Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { T(m.title, body(15, Semi)); T(m.say, body(12, color = l.ink2)) }; if (on) Icon(Ic.CheckCircle, 20, l.primary) } }
        if (r.mode == Review.Mode.Cards) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { JButton("الكلمة ← المعنى", Modifier.weight(1f), primary = !r.reverse, small = true) { r.reverse = false }; JButton("المعنى ← الكلمة", Modifier.weight(1f), primary = r.reverse, small = true) { r.reverse = true } }
        if (r.srs && due > 0) { JButton("ابدأ المستحقة".tr + " ($due)", Modifier.fillMaxWidth(), primary = true) { r.load(false) }; JButton("راجع الكل".tr + " (${p.size})", Modifier.fillMaxWidth()) { r.load(true) } } else JButton((if (r.srs) "راجع الكل" else "ابدأ").tr + " (${p.size})", Modifier.fillMaxWidth(), primary = true, on = p.isNotEmpty()) { r.load(true) } }

    @Composable private fun Meaning(w: Note) { if (w.raw.str("tr").isNotEmpty()) Plain(w.raw.str("tr"), display(26, color = L.primary), align = TextAlign.Center); if (w.meaning.isNotEmpty()) Plain(w.meaning, body(16), align = TextAlign.Center, line = 1.5f) }
    @Composable private fun Word1(w: Note, sub: String? = null) { Plain(w.word, display(30, Bold), align = TextAlign.Center); if (sub != null) Plain(sub, body(13, color = L.ink2), lines = 1); RoundButton(Ic.Speaker, "انطق الكلمة", size = 40) { Review.say(w) } }
    @Composable private fun Ground(h: Int, m: Modifier = Modifier, what: @Composable ColumnScope.() -> kotlin.Unit) = Column(m.fillMaxWidth().clip(Corner.card).background(L.surface2).heightIn(min = h.dp).padding(20.dp), Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally, what)
    @Composable private fun Ask(r: Review, b: Book, w: Note) { val l = L; val ok = r.result
        Plain("${r.i + 1} من ${r.queue.size}".tr, body(13, color = l.ink2), Modifier.fillMaxWidth(), 1, TextAlign.Center); Box(Modifier.fillMaxWidth().height(4.dp).clip(Corner.pill).background(l.line)) { Box(Modifier.fillMaxWidth(r.i / maxOf(1f, r.queue.size.toFloat())).fillMaxHeight().background(l.primary)) }
        when (r.mode) {
            Review.Mode.Cards -> { val turn by key(r.i) { animateFloatAsState(if (r.flipped) 180f else 0f, tween(420)) }; val back = turn > 90f
                Ground(230, Modifier.graphicsLayer { rotationY = turn; cameraDistance = 14 * density }.press(dim = 1f) { r.flipped = !r.flipped }) { Column(Modifier.graphicsLayer { if (back) rotationY = 180f }, Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { if (back != r.reverse) Meaning(w) else Word1(w, if (back) null else listOfNotNull(langs.firstOrNull { it.first == w.raw.str("lang") }?.second?.label, b.title).joinToString(" · ")); if (!back) T("اضغط لتقلب", body(12, color = l.ink2)) } }
                if (!r.flipped) JButton(if (r.reverse) "أظهر الكلمة" else "أظهر المعنى", Modifier.fillMaxWidth(), primary = true) { r.flipped = true } else if (r.srs) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((g, t) in listOf("again" to "مرة أخرى", "hard" to "صعبة", "good" to "جيدة", "easy" to "سهلة")) Column(Modifier.weight(1f).press { r.grade(g) }.clip(Corner.control).background(l.surface).border(1.dp, l.line, Corner.control).heightIn(min = 54.dp).padding(4.dp), Arrangement.Center, Alignment.CenterHorizontally) { T(t, body(14, Semi), lines = 1); Plain(if (g == "again") Words.fmtMin(10.0) else Words.cnt(Review.next(w.raw.optObj("srs"), g).num("ivl"), Words.days), body(11, color = l.ink2), lines = 1) } }
                else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { JButton("ما عرفتها", Modifier.weight(1f)) { r.knew(false) }; JButton("عرفتها", Modifier.weight(1f), primary = true) { r.knew(true) } } }
            Review.Mode.Choice -> { Ground(150) { Word1(w) }; val right = Review.answer(w); for (o in r.options) { val c = if (ok == null) l.line else if (o == right) l.primary else if (o == r.picked) l.danger else l.line; Row(Modifier.fillMaxWidth().press(ok == null) { r.picked = o; r.finish(o == right) }.clip(Corner.control).background(l.surface).border(if (ok == null) 1.dp else 1.5.dp, c, Corner.control).heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) { Plain(o, body(16), Modifier.weight(1f)); if (ok != null && o == right) Icon(Ic.CheckCircle, 20, l.primary) else if (ok != null && o == r.picked) Icon(Ic.CloseCircle, 20, l.danger) } }; if (ok != null) JButton("التالي", Modifier.fillMaxWidth(), primary = true) { r.go() } }
            Review.Mode.Typed -> { Ground(150) { Meaning(w) }; if (ok != null) { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Icon(if (ok) Ic.CheckCircle else Ic.CloseCircle, 22, if (ok) l.primary else l.danger); Plain(w.word, display(24, Bold, if (ok) l.primary else l.danger)); RoundButton(Ic.Speaker, "انطق الكلمة", size = 38) { Review.say(w) } }; if (!ok && r.typed.isNotEmpty()) Plain(r.typed, body(14, color = l.ink2).copy(textDecoration = TextDecoration.LineThrough), Modifier.fillMaxWidth(), align = TextAlign.Center); JButton("التالي", Modifier.fillMaxWidth(), primary = true) { r.go() } }
                else { Field(r.typed, { r.typed = it }, "اكتب الكلمة", keys = KeyboardOptions(imeAction = ImeAction.Done, autoCorrectEnabled = false), actions = KeyboardActions { r.check() }); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { JButton("ما أعرفها", Modifier.weight(1f)) { r.finish(false) }; JButton("تحقق", Modifier.weight(1f), primary = true, on = r.typed.isNotBlank()) { r.check() } } } }
        }
        // the sentence and where the word came from, once the answer is known
        if (if (r.mode == Review.Mode.Cards) r.flipped else ok != null) Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) { w.raw.str("ex").takeIf { it.isNotEmpty() }?.let { Plain("«$it»", quote(16, color = l.ink2), align = TextAlign.Center) }; Plain(listOf(b.title, NoteIndex.place(b, w.raw)).filter { it.isNotEmpty() }.joinToString(" · "), body(12, color = l.ink2), align = TextAlign.Center) } }
    @Composable private fun End(r: Review, close: () -> kotlin.Unit) { val l = L; T("انتهت المراجعة", display(19), Modifier.fillMaxWidth(), align = TextAlign.Center); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Stat(r.known, "صح", l.primary); Stat(maxOf(0, r.done - r.known), "غلط", l.danger) }
        if (r.missed.isNotEmpty()) { T("الكلمات التي أخطأت فيها", display(16)); Group { r.missed.forEachIndexed { i, q -> q.w?.let { w -> Cell(last = i == r.missed.size - 1) { Plain(w.word, body(15, Semi), Modifier.weight(1f)); Plain(Review.answer(w), body(14, color = l.ink2), align = TextAlign.End) } } } }; JButton("راجع الغلطات", Modifier.fillMaxWidth(), primary = true) { r.begin(r.missed) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { JButton("مرة ثانية", Modifier.weight(1f)) { r.load(true) }; JButton("تم", Modifier.weight(1f), primary = r.missed.isEmpty(), run = close) } }
}

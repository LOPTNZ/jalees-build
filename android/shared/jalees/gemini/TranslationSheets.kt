package jalees.gemini

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.data.*
import jalees.library.Hint
import jalees.library.Label
import jalees.notes.NoteForms
import jalees.notes.NoteRef
import jalees.novels.*
import jalees.ui.*
import kotlinx.coroutines.*

/** The translation's pages (TranslationViews.swift): a novel's, its glossary, a term's form, a passage translated. */
object TranslationSheets {
    /** «ترجمة جليس» of a novel («تدقيق جليس» when it is Arabic already); [c]: the chapter open in the reader */
    fun open(n: Novel, c: Chapter? = null) = Over.sheet(tall = true) { Page(n, c, it) }
    @Composable private fun ChoiceLine(title: String, l: List<Pair<String, String>>, now: String, last: Boolean = false, pick: (String) -> kotlin.Unit) = MenuOf({ l.map { (k, t) -> Pick(t, k == now) { pick(k) } } }, Modifier.fillMaxWidth()) { open -> Cell(last = last, m = Modifier.pressRow(run = open)) { T(title, body(16), Modifier.weight(1f), 1); T(l.firstOrNull { it.first == now }?.second ?: "", body(14.5, color = L.ink2), lines = 1); Icon(Ic.ChevronDown, 14, L.ink2) } }
    @Composable private fun Page(n: Novel, c: Chapter?, close: () -> kotlin.Unit) { Translation.turn; Gemini.turn.intValue; val l = L; var ar by remember { mutableStateOf(Translation.isArabic(n)) }; val on = Translation.on(n.id); val follows = Translation.follows(n.id); val count = Translation.count(n.id); val have = c?.let { Translation.has(it.id) } ?: false; val key = Gemini.has; var st by remember { mutableStateOf<TranslationStatus?>(null) }; var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf("") }
        // by the open chapter's own words when there is one (a site can hold a novel in two languages)
        LaunchedEffect(Unit) { c?.let { Novels.stored(it.id) }?.let { ar = Translation.isArabic(it.paras) } }
        // the server's progress while the page is open; what it finished comes to the phone
        LaunchedEffect(Unit) { if (n.fromSite && Server.on) while (true) { st = try { Server.translations() } catch (_: Server.Failed) { st }; Server.pull(n); delay(8000) } }
        fun ask(f: suspend () -> TranslationStatus) { busy = true; err = ""; ui.launch { try { st = f(); host.tick("ok") } catch (e: Server.Failed) { err = e.message ?: "" } finally { busy = false } } }
        fun make(ch: Chapter, slow: Boolean) { err = ""; ui.launch { try { Translation.chapter(ch, n, true, slow); Translation.setOn(n.id, true); host.tick("ok") } catch (e: CancellationException) { } catch (e: NovelError) { err = e.say } } }
        SheetPage(if (ar) "تدقيق جليس" else "ترجمة جليس", close, n.title) {
            if (!key) FormSection(note = "مفتاح مجاني من Google AI Studio، نفس مفتاح القراءة الصوتية. يبقى في جوالك.") { ActionRow("أضف مفتاح Gemini", "الترجمة تحتاجه", Ic.Key, Hue.Coral, chevron = true, last = true) { Voice.settings() } }
            FormSection(note = if (on && count == 0 && !have) "ما فيه فصول جاهزة للحين، فتشوف الأصل لين تجهز." else null) { val two = c != null || on; ToggleRow(if (ar) "اقرأ النص المدقّق" else "اقرأ بترجمة جليس", on, if (count > 0) "جاهز على جوالك: {}".put(Words.cnt(count, Measure.Chapter.forms)) else null, last = !two) { Translation.setOn(n.id, it) }
                if (two) ToggleRow(if (ar) "دقّق وأنا أقرأ" else "ترجم وأنا أقرأ", follows, "الفصل اللي تفتحه واللي بعده، من جوالك", last = true) { Translation.setFollows(n.id, it); if (it && !on) Translation.setOn(n.id, true) } }
            // the chapter being read: done on the phone, in a minute
            if (c != null) FormSection(c.label, m = Modifier.alpha(if (key) 1f else 0.5f)) { val p = Translation.working[c.id]; if (p != null) Cell(last = true) { Spinner(18); T(if (ar) "يدقّق الفصل" else "يترجم الفصل", body(15.5), Modifier.weight(1f), 1); Plain(Words.pct(p), body(14, color = l.ink2)); T("وقّف", body(14.5, Medium, l.primary), Modifier.press { Translation.stop(c.id) }.padding(6.dp)) }
                else { ActionRow(if (have) (if (ar) "أعد تدقيقه" else "أعد ترجمته") else if (ar) "دقّقه الحين" else "ترجمه الحين", "خطوة وحدة، خلال دقيقة تقريبًا", Ic.Bolt, last = ar) { if (key) make(c, false) }; if (!ar) ActionRow("ترجمه على مهل", "ترجمة، ثم مقارنة بالأصل، ثم تدقيق لغوي", Ic.CheckCircle, Hue.Violet, last = true) { if (key) make(c, true) } } }
            // the whole novel, on his server
            if (n.fromSite) { val s = st; if (!Server.on) FormSection("الرواية كاملة", "ترجمة رواية كاملة تأخذ أيام، فتحتاج سيرفرك يشتغل عليها وأنت بعيد.") { ActionRow("اربط سيرفرك", icon = Ic.Server, hue = Hue.Slate, chevron = true, last = true) { ServerDoor.open() } }
                else if (s == null) Row(Modifier.padding(4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Spinner(18); T("أسأل سيرفرك…", body(14, color = l.ink2)) }
                else FormSection("الرواية كاملة", "ثلاث خطوات لكل فصل: ترجمة، ومقارنة بالأصل، وتدقيق لغوي. يشتغل على سيرفرك فصل ورا فصل لين يخلص حد اليوم المجاني، ويكمل بكرة لحاله.") { val j = s.jobs.firstOrNull { it.url == n.url }; val cur = c ?: n.curChapter.takeIf { it != 0 }?.let(Novels::chapter)
                    @Composable fun start(x: Chapter?, t: String, last: Boolean) { ActionRow(t.put(x?.label?.tr ?: ""), icon = Ic.Text, hue = Hue.Blue, last = last) { if (!busy) ask { Server.translate(n, x, ar) } } }
                    if (s.keys.isEmpty() || s.keys.all { it == "refused" }) ActionRow("أرسل مفاتيحي لسيرفري", "يترجم بها وجوالك مقفل. ما تطلع من سيرفرك إلا إلى Google", Ic.Key, Hue.Coral, last = true) { if (key && !busy) ask { Server.sendKeys() } }
                    else if (j != null) { Cell { Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) { Row { T(say(j), body(15, Medium), Modifier.weight(1f)); T("${j.done} من ${j.total}", body(13.5, color = l.ink2), lines = 1) }; Box(Modifier.fillMaxWidth().height(6.dp).clip(Corner.pill).background(l.line)) { Box(Modifier.fillMaxWidth(if (j.total > 0) (j.done / j.total.toFloat()).coerceIn(0f, 1f) else 0f).fillMaxHeight().background(l.primary)) } } }
                        ActionRow(if (j.on) "وقّف مؤقتًا" else "كمّل", icon = if (j.on) Ic.Pause else Ic.Play, last = c == null) { if (!busy) ask { Server.translating(n, !j.on) } }; if (c != null) start(c, "ابدأ من {} بدلها", true) }
                    else { if (cur != null) start(cur, "من {} إلى آخر الرواية", false); start(null, "من أول الرواية", true) } } }
            FormSection("الأسلوب", "يمشي على اللي يجي من الحين. اللي قبله يتغير لو أعدته.") { ChoiceLine("اللغة", Translation.styles, Translation.style) { Translation.style = it }; ChoiceLine("علامات الحوار", Translation.signs, Translation.marks, true) { Translation.marks = it } }
            Group { ActionRow("القاموس", "الأسماء والمصطلحات، تعدّلها مرة وتتغير في كل الفصول", Ic.Word, Hue.Amber, Translation.terms(n.id).size.takeIf { it > 0 }?.toString(), chevron = true, last = true) { glossary(n) } }
            if (err.isNotEmpty()) T(err, body(14, color = l.danger)) } }
    private fun say(j: TranslationJob): String = if (!j.on) "متوقف" else if (j.total > 0 && j.done >= j.total) "خلصت، وأي فصل جديد يلحقها" else when (j.state) { "keys" -> "المفاتيح ما اشتغلت"; "rest" -> if (j.until - secs() > 600) "خلص حد اليوم، يكمل {}".put(clockOf(j.until)) else "يرتاح ثواني ويكمل"; "work" -> "الفصل {} الحين".put(j.chapter) + if (j.part > 0) " · " + Words.pctOf(j.part) else ""; else -> "في الدور" }

    /** every name and term, by kind; one pressed changes here and in every chapter translated so far */
    fun glossary(n: Novel) = Over.sheet(tall = true) { Glossary(n, it) }
    @Composable private fun Glossary(n: Novel, close: () -> kotlin.Unit) { val list = remember(Translation.turn) { Translation.terms(n.id) }; var q by remember { mutableStateOf("") }; val w = Words.norm(q); val shown = list.filter { w.isEmpty() || w in Words.norm(it.s + " " + it.t) }
        SheetPage("القاموس", close, n.title, "إضافة" to { term(n, Term("", "", novel = n.id)) }) { if (list.size > 6) Field(q, { q = it }, "ابحث في القاموس", icon = Ic.Search, clear = true)
            if (list.isEmpty()) T("الأسماء والمصطلحات تنضاف هنا لحالها مع كل فصل يترجم، وتقدر تضيف اسم من عندك قبل ما يبدأ عشان يكتبه مثل ما تبي.", body(14.5, color = L.ink2), line = 1.6f)
            for ((k, t) in Term.kinds) { val of = shown.filter { it.k == k || k == "other" && Term.kinds.none { x -> x.first == it.k } }; if (of.isNotEmpty()) FormSection(t) { of.forEachIndexed { i, x -> key(x.novel, x.s) { Cell(last = i == of.size - 1, m = Modifier.pressRow { term(n, x) }) { Plain(x.t, body(16, Medium), Modifier.weight(1f), 1); Plain(x.s, body(14, color = L.ink2), lines = 1) } } } } } } }

    /** one term: where it comes from, its Arabic, its kind; changing its words changes them everywhere */
    fun term(n: Novel, x: Term) = Over.sheet(tall = true) { TermForm(n, x, it) }
    @Composable private fun TermForm(n: Novel, x: Term, close: () -> kotlin.Unit) { val new = x.s.isEmpty(); val l = L; var s by remember { mutableStateOf(x.s) }; var t by remember { mutableStateOf(x.t) }; var k by remember { mutableStateOf(x.k) }; var g by remember { mutableStateOf(x.g) }; var all by remember { mutableStateOf(!new && x.novel == 0) }; val ready = s.isNotBlank() && t.isNotBlank()
        fun save() { if (!ready) return; val y = Term(s.trim(), t.trim(), k, if (k == "person") g else "", true, if (all) 0 else n.id); close(); ui.launch { // moved between «this novel» and «every novel»: not in both
            if (!new && y.novel != x.novel) Translation.remove(x); val c = Translation.set(y, if (new) null else x.t); Toasts.shared.say(if (c > 0) "تغيّر في {}".put(Words.cnt(c, Measure.Chapter.forms)) else "تم الحفظ"); if (Server.on && n.fromSite) try { Server.glossary(n, listOf(y)) } catch (_: Server.Failed) {} } }
        SheetPage(if (new) "مصطلح جديد" else x.kind, close, action = if (ready) "حفظ" to ::save else null) { Label("الأصل"); if (new) Field(s, { s = it }, "مثل Fang Yuan") else Plain(s, body(18, Medium)); Label("بالعربي"); Field(t, { t = it }, "كيف تبيه ينكتب"); if (!new && t != x.t && ready) Hint("يتغير من «{}» في كل الفصول المترجمة.".put(x.t))
            Label("نوعه"); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for ((i, name) in Term.kinds) Chip(name, k == i) { k = i; host.tick() } }; if (k == "person") Seg(listOf("m" to "ذكر", "f" to "أنثى", "" to "غير محدد"), g) { g = it }
            Group { ToggleRow("لكل الروايات", all, "مو بس لهذي", last = true) { all = it } }
            val b = Library.state.book(n.book); if (!new && k == "person" && b != null && b.chars.none { it.name == x.t || it.alias == x.t }) JButton("أضفه لشخصيات الرواية", Modifier.fillMaxWidth(), icon = Ic.PersonAdd) { NoteForms.open(NoteRef(b.id, NoteKind.Char, fill = jobj("name" to t, "gender" to g), inReader = true)) }
            if (!new) JButton("احذفه من القاموس", Modifier.fillMaxWidth(), danger = true, icon = Ic.Trash) { Translation.remove(x); close(); ui.launch { if (Server.on && n.fromSite) try { Server.glossary(n, remove = listOf(x.s)) } catch (_: Server.Failed) {} } } } }

    /** A sentence or a few paragraphs he selected: the original, and it in Arabic with the novel's own names. */
    fun passage(t: String, n: Novel) = Over.sheet { close -> var out by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }; val l = L; LaunchedEffect(Unit) { try { out = Translation.passage(t, n.id) } catch (e: NovelError) { err = e.say } }
        SheetPage("ترجمة", close) { Plain(t, quote(16, color = l.ink2), lines = 6, line = 1.6f); Box(Modifier.fillMaxWidth().height(1.dp).background(l.line)); @Composable fun other(m: Modifier) { JButton(if (err.isEmpty()) "مترجم الجوال" else "جرّب مترجم الجوال", m, icon = Ic.Translate) { close(); host.translate(t) } }
            if (out.isNotEmpty()) { Plain(out, quote(20), line = 1.7f); Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { JButton("نسخ", Modifier.weight(1f), icon = Ic.Copy) { host.copy(out); Toasts.shared.say("تم النسخ") }; other(Modifier.weight(1f)) } } else if (err.isNotEmpty()) { T(err, body(15, color = l.danger)); other(Modifier.fillMaxWidth()) } else Row(Modifier.heightIn(min = 60.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Spinner(18); T("يترجم…", body(15, color = l.ink2)) } } }
}
/** the settings' page of his server (step 6 gives it) */
object ServerDoor { var go: (() -> kotlin.Unit)? = null; fun open() { go?.invoke() } }

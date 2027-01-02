package jalees.notes

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import jalees.app.Nav
import jalees.app.Page
import jalees.app.Tab
import jalees.base.*
import jalees.data.*
import jalees.library.*
import jalees.reading.SessionChip
import jalees.ui.*
import kotlinx.coroutines.flow.drop

// دفتري (Notebook.swift): what it holds, passages of the day, the words' review, the books' notebooks, the newest kept; then one list for each kind across every book, with its filters, its search, and picking several.

/** Where he is in دفتري, kept while the app is open. */
@Stable object Desk { var kind by mutableStateOf<Kept?>(null); var book by mutableStateOf(""); var q by mutableStateOf(""); var searching by mutableStateOf(false); var fav by mutableStateOf(false)
    /** a colour; «note»: the ones with his words */
    var color by mutableStateOf(""); var tag by mutableStateOf(""); var info by mutableStateOf(""); /** new, old, book */ var sort by mutableStateOf("new"); var picked by mutableStateOf<Set<String>?>(null); var shuffle by mutableIntStateOf(0); /** of the words: -1 all, 0 new, 1 learning, 2 known */ var stage by mutableIntStateOf(-1)
    fun go(k: Kept?) { kind = k; stage = -1; q = ""; searching = false; fav = false; color = ""; tag = ""; info = ""; picked = null; if ((k == Kept.Word || k == Kept.Char) && sort == "book") sort = "new" }
    fun clear() { go(null); book = ""; sort = "new"; shuffle = 0 }
    fun pick(e: Entry) { val p = picked ?: emptySet(); picked = if (e.id in p) p - e.id else p + e.id; host.tick() }
    fun shown(ix: NoteIndex): List<Entry> { val k = kind ?: return emptyList(); val w = Words.norm(q).split(' ').filter { it.isNotEmpty() }
        return ix.all.filter { e -> e.kind == k && (book.isEmpty() || e.book == book) && (!fav || e.fav) && (tag.isEmpty() || tag in e.tags) && (info.isEmpty() || e.kind != Kept.Info || e.alt == InfoType.of(info).label) && (color.isEmpty() || e.kind != Kept.Mark || if (color == "note") e.note.isNotEmpty() else e.color == color) && w.all { it in e.hay } }.let { if (sort == "old") it.reversed() else it } } }
/** A book's notebook, from anywhere: a page of دفتري. [part]: «char», «word», «time», «bmark», or a kind of passage. */
object Notebooks { val part = mutableStateMapOf<String, String>()
    fun open(book: String, part: String = "") { this.part[book] = part; if (BookLayer.id != null) BookLayer.close(); if (Nav.tab != Tab.Notebook) Nav.go(Tab.Notebook); val key = "notebook/$book"; if (Nav.pages(Tab.Notebook).none { it.key == key && !it.leaving }) Nav.push(Page(key) { BookNotebook(book) }, Tab.Notebook) } }

/** the width words are read in, in a wide window too */
@Composable fun Lane(what: @Composable ColumnScope.() -> kotlin.Unit) = Column(Modifier.widthIn(max = 852.dp).fillMaxWidth().padding(horizontal = 16.dp), content = what)
@Composable fun Chips(what: @Composable RowScope.() -> kotlin.Unit) = Row(Modifier.widthIn(max = 852.dp).fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp), content = what)
@Composable fun Titled1(title: String, n: Int? = null, sub: String? = null, end: @Composable () -> kotlin.Unit = {}) = Row(Modifier.fillMaxWidth()) { Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) { T(title, display(20), Modifier.semantics { heading() }, 1); if (n != null && n > 0) Plain("$n", body(14, Medium, L.ink2)) }; if (sub != null) T(sub, body(13, color = L.ink2), lines = 2) }; end() }
@Composable fun Square(i: ImageVector, say: String, run: () -> kotlin.Unit) = Box(Modifier.press(label = say, run = run).size(42.dp).clip(Corner.control).background(L.surface).border(1.dp, L.line, Corner.control), Alignment.Center) { Icon(i, 18, L.ink) }
@Composable fun Dot1(c: MarkColor, m: Modifier = Modifier) = Box(m.size(9.dp).clip(Corner.pill).background(hex(c.hex)))
@Composable fun ColorChip(c: MarkColor, n: Int, on: Boolean, run: () -> kotlin.Unit) = Box { Chip(Notebook.color(c.key).let { "    $it" }, on, count = n, run = run); Dot1(c, Modifier.align(Alignment.CenterStart).padding(start = 0.dp).offset(x = 13.dp)) }
@Composable fun Empty1(title: String, say: String, add: Pair<String, () -> kotlin.Unit>? = null) = Column(Modifier.card(), Arrangement.spacedBy(8.dp)) { T(title, body(15.5, Semi)); T(say, body(13.5, color = L.ink2), line = 1.6f); add?.let { (t, run) -> JButton(t, small = true, icon = Ic.Plus, run = run) } }

/** the tab, in the shape he chose for it: lists, or a real notebook */
@Composable fun NotebookTab() = if (Real.style == "list") Lists() else RealNotebook()
@Composable private fun Lists() { val ix = Notebook.index(); val d = Desk; val l = L; val st = rememberLazyListState(); val steps = remember { Steps() }; val k = d.kind; val last = remember { intArrayOf(Nav.again) }; val shown = remember(ix, k, d.book, d.q, d.fav, d.color, d.tag, d.info, d.sort) { d.shown(ix) }
    val act = remember(k) { NoteActs(picking = if (k != null) d::pick else null) }
    LaunchedEffect(Nav.again) { if (Nav.again != last[0]) { last[0] = Nav.again; if (d.kind != null && st.firstVisibleItemIndex == 0) d.go(null) else st.animateScrollToItem(0) } }; LaunchedEffect(k) { st.scrollToItem(0); steps.dim = false }
    // another filter, book, order or search: what was picked and is no longer shown is let go
    LaunchedEffect(Unit) { snapshotFlow { listOf(d.book, d.q, d.fav, d.color, d.tag, d.info, d.sort) }.drop(1).collect { if (d.picked != null) d.picked = emptySet() } }
    host.Back(k != null && d.picked == null) { d.go(null) }; host.Back(k == null && (d.searching || d.q.isNotEmpty())) { d.searching = false; d.q = "" }
    Box(Modifier.fillMaxSize().background(l.bg)) { Column { Spacer(Modifier.height(LocalInsets.current.top)); LazyColumn(Modifier.fillMaxSize().nestedScroll(steps), st, PaddingValues(top = 8.dp, bottom = 150.dp + LocalInsets.current.bottom), horizontalAlignment = Alignment.CenterHorizontally) {
        part("top") { Lane { Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            if (k == null) T("دفتري", display(28, Bold), lines = 1) else Row(Modifier.press(label = "رجوع إلى دفتري") { d.go(null) }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(backward, 22); T(k.plural, display(26, Bold), lines = 1) }; SessionChip(); Spacer(Modifier.weight(1f))
            if (k == null && ix.all.isNotEmpty()) RoundButton(Ic.Search, "ابحث في دفترك", on = d.searching || d.q.isNotEmpty()) { d.searching = !d.searching; if (!d.searching) d.q = "" }; if (k != null && d.picked == null && ix.n(k) > 0) T("تحديد", body(15, Medium, l.primary), Modifier.press { d.picked = emptySet() }.padding(vertical = 8.dp), 1) } } }
        if (k != null) part("kinds") { val row = rememberLazyListState(maxOf(0, kinds.indexOf(k) - 1)); LaunchedEffect(k) { row.animateScrollToItem(maxOf(0, kinds.indexOf(k) - 1)) }; LazyRow(Modifier.widthIn(max = 852.dp).fillMaxWidth(), row, PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(kinds) { x -> Chip(x.plural, x == k, count = ix.n(x).takeIf { it > 0 }) { d.go(x) } } } }
        if (k != null || d.searching || d.q.isNotEmpty()) part("search") { Lane { Field(d.q, { d.q = it }, if (k == null) "ابحث في دفترك" else "ابحث في " + the(k), icon = Ic.Search, clear = true, ground = l.surface) } }
        if (k != null) list(ix, k, shown, act) else if (d.q.isNotBlank()) found(ix, act) else home(ix, act) } }
        val p = d.picked; if (p == null) Plus(steps.dim, k?.note ?: NoteKind.Quote) { n, photo -> NoteForms.open(NoteRef(d.book, n, pick = true, photo = photo, fromNotebook = true)) }
        else SelectBar(shown.filter { it.id in p }, "جليس - دفتري".tr, Modifier.align(Alignment.BottomCenter), { d.picked = shown.map { it.id }.toSet() }) { d.picked = null } } }
val kinds = Kept.entries.filter { it != Kept.Bmark }
fun the(k: Kept) = when (k) { Kept.Quote -> "الاقتباسات"; Kept.Mark -> "التظليلات"; Kept.Thought -> "الأفكار"; Kept.Info -> "المعلومات"; Kept.Word -> "الكلمات"; else -> "الشخصيات" }

private fun LazyListScope.home(ix: NoteIndex, act: NoteActs) {
    if (ix.all.isEmpty()) { part("welcome") { Lane { Column(Modifier.card(18.dp), Arrangement.spacedBy(14.dp)) { Icon(Ic.Notebook, 34, L.primary); T("دفترك يبدأ من أول سطر يعجبك", display(22)); for ((i, t) in listOf(Ic.Highlight to "وأنت تقرأ رواية أو كتاب: حدد النص واختر «تظليل» أو «ملاحظة» أو «للدفتر».", Ic.Plus to "من زر + هنا: اقتباس، فكرة، كلمة، شخصية، أو صوّر صفحة وأنا أكتب نصها.", Ic.Sparkle to "اللي تحفظه يرجع لك هنا كل يوم، ويفتح لك مكانه في القارئ.")) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Icon(i, 18, L.primary, Modifier.padding(top = 3.dp)); T(t, body(14.5, color = L.ink2), line = 1.6f) } } } }; return }
    part("rows") { Lane { Group { kinds.forEachIndexed { i, x -> val n = ix.n(x); Cell(last = i == kinds.size - 1, m = Modifier.pressRow { Desk.go(x) }) { IconTile(x.icon, size = 34); T(x.plural, body(16, Medium), Modifier.weight(1f), 1); Plain("$n", body(15, color = if (n > 0) L.ink2 else L.line)); Icon(onward, 15, L.ink2) } } } } }
    part("today") { val t = remember(ix, Desk.shuffle) { ix.today(6, Desk.shuffle) }; if (t.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) { Lane { Titled1("من دفترك اليوم", sub = "مقاطع ترجع لك كل يوم، والمفضّلة أكثر") { if (t.size > 1) RoundButton(Ic.Refresh, "مقاطع أخرى", size = 38) { Desk.shuffle++ } } }; Today(t, act) } }
    if (ix.n(Kept.Word) > 0) part("review") { Lane { ReviewRow(ix.words()) } }
    part("shelf") { Column(Modifier.widthIn(max = 852.dp), Arrangement.spacedBy(10.dp)) { Lane { Titled1("دفاتر كتبك", ix.books.size, "كل كتاب بدفتره: مقاطعه حسب الفصول، شخصياته وكلماته") }; LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) { items(ix.books, { it.id }) { x -> Library.state.book(x.id)?.let { BookCard(it, x) } } } } }
    part("recent") { Lane { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Titled1("آخر ما حفظت"); for (e in ix.all.take(6)) key(e.id) { One(e, act) } } } }
}
/** one thing among others of every kind */
@Composable fun One(e: Entry, act: NoteActs) { if (e.kind.passage) PassageCard(e, act, showBook = true, compact = true) else EntryRow(e, act, showBook = true, boxed = true) }
@Composable fun BookCard(b: Book, x: BookNotes) { val l = L; @Composable fun n(i: ImageVector, c: Int) { if (c > 0) Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) { Icon(i, 11, l.ink2); Plain("$c", body(11.5, Medium, l.ink2)) } }
    Column(Modifier.width(100.dp).press { Notebooks.open(b.id) }, Arrangement.spacedBy(7.dp)) { Box(Modifier.size(100.dp, 150.dp), Alignment.BottomCenter) { Cover(b, minOf(150.dp, 100.dp / b.coverAspect.toFloat()), radius = 6.dp, marks = false) }; Plain(b.title, body(13.5, Semi), lines = 2, line = 1.35f); Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) { n(Ic.Quote, x.n(Kept.Quote) + x.n(Kept.Mark) + x.n(Kept.Thought) + x.n(Kept.Info)); n(Ic.Person, x.n(Kept.Char)); n(Ic.Word, x.n(Kept.Word)) } } }
fun LazyListScope.found(ix: NoteIndex, act: NoteActs) { val w = Words.norm(Desk.q).split(' ').filter { it.isNotEmpty() }; val hits = ix.all.filter { e -> w.all { it in e.hay } }
    part("count") { Lane { if (hits.isEmpty()) T("ما لقيت شيئًا يطابق بحثك.", body(15, color = L.ink2)) else Plain(Words.cnt(hits.size, listOf("نتيجة واحدة", "نتيجتان", "نتائج", "نتيجة")), body(13, Medium, L.ink2)) } }; parts(hits.take(200)) { e -> Lane { One(e, act) } } }

@OptIn(ExperimentalFoundationApi::class)
fun LazyListScope.list(ix: NoteIndex, k: Kept, shown: List<Entry>, act: NoteActs) { val d = Desk; val base = ix.all.filter { it.kind == k }; val here = base.filter { d.book.isEmpty() || it.book == d.book }; val wide = d.book.isEmpty(); val p = d.picked; fun on(e: Entry): Boolean? { return p?.let { e.id in it } }
    part("filters") { val books = ix.books.filter { it.n(k) > 0 }; val tags = base.flatMap { it.tags }.distinct().sortedWith(Notebook.names); Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Lane { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { MenuOf({ listOf<Item>(Pick("كل الكتب", d.book.isEmpty()) { d.book = "" }) + books.mapNotNull { x -> Library.state.book(x.id)?.let { Pick(it.title, d.book == x.id, plain = true) { d.book = x.id } } } }, Modifier.weight(1f)) { open -> Row(Modifier.fillMaxWidth().press(run = open).clip(Corner.control).background(L.surface).border(1.dp, L.line, Corner.control).height(42.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) { Plain(Library.state.book(d.book)?.title ?: "كل الكتب".tr, body(14.5), Modifier.weight(1f), 1); Icon(Ic.ChevronDown, 15) } }
            if (d.book.isNotEmpty()) Square(Ic.Notebook, "دفتر الكتاب") { Notebooks.open(d.book, k.key) }; MenuOf({ listOfNotNull(Pick("الأحدث أولًا", d.sort == "new", Ic.Clock) { d.sort = "new" }, Pick("الأقدم أولًا", d.sort == "old", Ic.History) { d.sort = "old" }, if (k != Kept.Word && k != Kept.Char) Pick("حسب الكتاب", d.sort == "book", Ic.Shelf) { d.sort = "book" } else null, Rule, Pick("تحديد", icon = Ic.CheckCircle) { d.picked = emptySet() }) }) { open -> Square(Ic.Sort, "الترتيب", open) } } }
        if (k == Kept.Quote && base.any { it.fav }) Lane { Chip("★ المفضّلة فقط", d.fav) { d.fav = !d.fav } }
        if (k == Kept.Mark && base.isNotEmpty()) Chips { Chip("الكل", d.color.isEmpty()) { d.color = "" }; val n = here.count { it.note.isNotEmpty() }; if (n > 0 || d.color == "note") Chip("ملاحظات", d.color == "note", count = n, icon = Ic.Note) { d.color = "note" }; for (c in MarkColor.entries) { val m = here.count { it.color == c.key }; if (m > 0) ColorChip(c, m, d.color == c.key) { d.color = c.key } } }
        if (k == Kept.Info && base.isNotEmpty()) Chips { Chip("الكل", d.info.isEmpty(), count = here.size) { d.info = "" }; for (t in InfoType.entries) { val n = here.count { it.alt == t.label }; if (n > 0 || d.info == t.key) Chip(t.label, d.info == t.key, count = n) { d.info = t.key } } }
        if (tags.isNotEmpty()) Chips { for (t in tags) Chip("#$t", d.tag == t) { d.tag = if (d.tag == t) "" else t } } } }
    if (shown.isEmpty()) { part("none") { Lane { if (base.isNotEmpty()) T(when (k) { Kept.Quote -> "ما فيه اقتباسات."; Kept.Mark -> "ما فيه تظليلات هنا."; Kept.Thought -> "ما فيه أفكار."; Kept.Info -> "ما فيه معلومات."; Kept.Word -> "ما فيه كلمات."; else -> "ما فيه شخصيات." }, body(15, Medium)) else { val (t, s) = when (k) { Kept.Quote -> "ما فيه اقتباسات بعد." to "أثناء الجلسة اضغط «اقتباس»، أو صوّر الصفحة وحدد السطر اللي يعجبك وأنا أكتبه لك."; Kept.Mark -> "ما فيه تظليلات بعد." to "حدد نص وأنت تقرأ رواية أو كتاب واختر «تظليل» أو «ملاحظة». لكل لون اسم تختاره (معلومة، مضحك، تلميح…)، وكلها تتجمّع هنا."; Kept.Thought -> "ما فيه أفكار بعد." to "سجّل اللي يخطر في بالك وأنت تقرأ، مع النص اللي ألهمك."; Kept.Info -> "ما فيه معلومات بعد." to "معلومة عن العالم، نظام القوة، منظمة، حدث، أو تلميح ما فهمته: حدد النص واختر «للدفتر ← معلومة»."; Kept.Word -> "ما فيه كلمات بعد." to "أضف الكلمات الجديدة بمعناها وترجمتها، وراجعها بالبطاقات أو صدّرها لـ Anki."; else -> "ما فيه شخصيات بعد." to "أضف شخصيات الكتاب بأوصافها وعلاقاتها عشان ما تضيع بينها." }; Empty1(t, s) } } }; return }
    when (k) {
        Kept.Word -> words(shown, ix.words(d.book.ifEmpty { null }), d.book.ifEmpty { null }, act, wide, p)
        Kept.Char -> itemsIndexed(shown, { _, e -> e.id }) { i, e -> Lane { CharRow(e, act, i == 0, i == shown.size - 1, wide, on(e)) } }
        Kept.Info -> parts(shown) { e -> Lane { EntryRow(e, act, wide, true, on(e)) } }
        else -> if (d.sort != "book") parts(shown) { e -> Lane { PassageCard(e, act, wide, picked = on(e)) } } else for ((id, l) in shown.groupBy { it.book }) { stickyHeader("h$id") { Box(Modifier.fillMaxWidth().background(L.bg), Alignment.Center) { Lane { Row(Modifier.press { Notebooks.open(id, k.key) }.padding(vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Library.state.book(id)?.let { BookLine(it) } }; Plain("${l.size}", body(12.5, Medium, L.ink2)); Icon(onward, 15, L.primary) } } } }; parts(l) { e -> Lane { PassageCard(e, act, picked = on(e)) } } }
    }
}
/** the words with their review, and one stage of them alone when he asks */
fun LazyListScope.words(l: List<Entry>, w: WordStats, book: String?, act: NoteActs, showBook: Boolean, picked: Set<String>?) { val d = Desk; part("words", 14) { Column(verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) { Lane { ReviewPanel(w, book) }; if (picked == null) Stages(l, d.stage) { d.stage = it } } }
    // (while several are picked every word shows: a hidden one is never deleted with the rest)
    val list = l.filter { picked != null || d.stage < 0 || it.stage == d.stage }; itemsIndexed(list, { _, e -> e.id }) { i, e -> Lane { WordRow(e, act, i == 0, i == list.size - 1, showBook, picked?.let { e.id in it }) } } }
@Composable fun Stages(l: List<Entry>, now: Int, pick: (Int) -> kotlin.Unit) = Chips { Chip("الكل", now < 0, count = l.size) { pick(-1) }; for (s in 0..2) { val n = l.count { it.stage == s }; if (n > 0 || now == s) Chip(Stage.name(s), now == s, count = n) { pick(s) } } }
/** one part of a page, with the room under it */
fun LazyListScope.part(key: String, gap: Int = 18, what: @Composable () -> kotlin.Unit) = item(key) { Box(Modifier.padding(bottom = gap.dp)) { what() } }
fun LazyListScope.parts(l: List<Entry>, what: @Composable (Entry) -> kotlin.Unit) = items(l, { it.id }) { e -> Box(Modifier.padding(bottom = 12.dp)) { what(e) } }

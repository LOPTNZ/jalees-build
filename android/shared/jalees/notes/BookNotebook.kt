package jalees.notes

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import jalees.app.Nav
import jalees.app.Tab
import jalees.base.*
import jalees.data.*
import jalees.library.*
import jalees.novels.Novels
import jalees.reader.*
import jalees.reading.SessionChip
import jalees.ui.*
import kotlinx.coroutines.flow.drop

// A book's own notebook (BookNotebook.swift): its passages by chapter in reading order, its characters and the map of their relations, its words with their review, everything by its day, its bookmarks. The same in دفتري and in the reader.

private enum class Part(val title: String, val icon: ImageVector) { Passages("المقاطع", Ic.Quote), Chars("الشخصيات", Ic.People), Words("الكلمات", Ic.Word), Time("الخط الزمني", Ic.Clock), Bmarks("وقفات", Ic.Bookmark) }

/** its page in دفتري */
@Composable fun BookNotebook(id: String) { Box(Modifier.fillMaxSize().background(L.bg)) { Whole(id, null) {} } }
/** the reader's «دفتر الرواية», over its page; [inPanel]: beside it */
@Composable fun ReaderNotebook(r: Reader, inPanel: Boolean = false, close: () -> kotlin.Unit) { val b = Library.state.book(r.book) ?: return; val kept = Notebook.index().of(r.book).count { it.kind != Kept.Bmark }; val l = L; var open by remember { mutableStateOf(0) }
    Column(Modifier.fillMaxSize().background(l.bg)) { Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        MenuOf({ listOf<Item>(Pick(if (r.marked) "شيل الوقفة" else "وقفة هنا", icon = Ic.Bookmark) { r.bookmark() }, Rule) + NoteKind.entries.map { k -> Pick(k.label, icon = k.icon) { add(r, k) } } }) { m -> RoundButton(Ic.Plus, "إضافة إلى الدفتر", size = 36, on = true, run = m) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) { Plain(r.novel.title, display(17), lines = 1); T(if (kept > 0) "{} في الدفتر".put("$kept") else "الدفتر فاضي", body(12, color = l.ink2), lines = 1) }
        MenuOf({ listOf(Pick("افتح في دفتري", icon = Ic.Notebook) { close(); Readers.close(); Notebooks.open(b.id) }, Pick("تصدير Markdown", icon = Ic.Export) { Notebook.shareMarkdown(NoteIndex.build(Library.state).of(b.id).filter { it.kind != Kept.Bmark }, b.title) }) }) { m -> RoundButton(Ic.More, "خيارات أكثر", size = 36, run = m) }; RoundButton(Ic.Close, "إغلاق", size = 36, run = close) }
        Box(Modifier.weight(1f)) { Whole(b.id, r, if (inPanel) ({}) else close) } } }
/** a new entry at the place being read */
private fun add(r: Reader, k: NoteKind) { val c = r.now; NoteForms.open(NoteRef(r.book, k, fill = if (c == null) null else jobj("loc" to (c.num.toIntOrNull() ?: (c.idx + 1)), "nv" to jobj("ch" to c.id, "p" to r.last.int("p"), "s" to 0, "label" to c.line)).let { if (k == NoteKind.Char) jobj("first" to it["loc"]) else it }, inReader = true)) }

private class Row1(val key: String, val head: JournalPart? = null, val gap: Int = 14, val what: @Composable () -> kotlin.Unit)
@Composable private fun Whole(id: String, r: Reader?, done: () -> kotlin.Unit) { val b = Library.state.book(id); val all = Notebook.index().of(id); val l = L; if (b == null) { T("ما لقيت هذا الكتاب في مكتبتك.", body(15, color = l.ink2), Modifier.padding(24.dp).padding(top = LocalInsets.current.top)); return }
    val map = remember(id, r) { ChapterMap(r?.chapters ?: b.novel?.let { Novels.chapters(it.novelID) } ?: emptyList()) }; var part by remember { mutableStateOf(Part.Passages) }; var filter by remember { mutableStateOf("") }; var color by remember { mutableStateOf("") }; var tag by remember { mutableStateOf("") }; var byPlace by remember { mutableStateOf(true) }; var picked by remember { mutableStateOf<Set<String>?>(null) }; val steps = remember { Steps() }; val st = rememberLazyListState()
    val asked = Notebooks.part[id]; LaunchedEffect(asked) { if (r == null && !asked.isNullOrEmpty()) { when (asked) { "char" -> part = Part.Chars; "word" -> part = Part.Words; "time" -> part = Part.Time; "bmark" -> part = Part.Bmarks; else -> { part = Part.Passages; filter = asked } }; Notebooks.part[id] = "" } }
    LaunchedEffect(Unit) { snapshotFlow { listOf(part, filter, color, tag, byPlace) }.drop(1).collect { if (picked != null) picked = emptySet() } }; var stage by remember { mutableIntStateOf(-1) }; var order by remember { mutableStateOf("first") }
    val act = NoteActs(r, true, map, if (part == Part.Passages && r == null) { e -> val p = picked ?: emptySet(); picked = if (e.id in p) p - e.id else p + e.id; host.tick() } else null, done)
    val passages = all.filter { it.kind.passage }; fun fits(e: Entry): Boolean { return (when (filter) { "" -> true; "note" -> e.note.isNotEmpty() && e.kind != Kept.Thought; "fav" -> e.fav; else -> e.kind.key == filter }) && (color.isEmpty() || e.color == color) && (tag.isEmpty() || tag in e.tags) }; val shown = passages.filter(::fits)
    fun new(k: NoteKind, photo: Boolean = false) { if (r != null) add(r, k) else NoteForms.open(NoteRef(id, k, photo = photo)) }

    val rows = ArrayList<Row1>(); if (r == null) rows.add(Row1("hero") { Hero(b, all, ::new) })
    fun n(x: Part): Int { return when (x) { Part.Passages -> passages.size; Part.Chars -> all.count { it.kind == Kept.Char }; Part.Words -> all.count { it.kind == Kept.Word }; Part.Time -> all.count { it.kind != Kept.Bmark }; Part.Bmarks -> all.count { it.kind == Kept.Bmark } } }; val tabs = Part.entries.filter { it == Part.Passages || it == part || n(it) > 0 }
    rows.add(Row1("parts") { val row = rememberLazyListState(maxOf(0, tabs.indexOf(part) - 1)); LaunchedEffect(part) { row.animateScrollToItem(maxOf(0, tabs.indexOf(part) - 1)) }; LazyRow(Modifier.widthIn(max = 852.dp).fillMaxWidth(), row, PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(tabs) { x -> Chip(x.title, x == part, count = if (x == Part.Time) null else n(x), icon = x.icon) { part = x; picked = null } } } })
    fun head(g: JournalPart) { if (g.title.isNotEmpty()) rows.add(Row1("h" + g.id, g, 4) { Head3(g, act, id, r?.now?.id) }) }
    when (part) {
        Part.Passages -> if (passages.isEmpty()) rows.add(Row1("none") { Lane { Empty1("ما فيه مقاطع بعد", if (b.isNovel) "حدد نص وأنت تقرأ واختر «تظليل» أو «ملاحظة» أو «للدفتر». يتجمّع هنا حسب الفصول، ومن هنا ترجع لمكانه." else "أضف اقتباس أو فكرة من زر +، أو صوّر الصفحة وأنا أكتب نصها.") } }) else {
            rows.add(Row1("filters") { Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) { Row(Modifier.widthIn(max = 852.dp).padding(end = 16.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Box(Modifier.weight(1f)) { Chips { @Composable fun F(k: String, t: String, n: Int, i: ImageVector? = null) { if (n > 0 || filter == k) Chip(t, filter == k, count = n, icon = i) { filter = k } }; fun n(k: Kept): Int { return passages.count { it.kind == k } }
                    F("", "الكل", passages.size); F("quote", "اقتباسات", n(Kept.Quote)); F("mark", "تظليلات", n(Kept.Mark)); F("note", "ملاحظات", passages.count { it.note.isNotEmpty() && it.kind != Kept.Thought }); F("thought", "أفكار", n(Kept.Thought)); F("info", "معلومات", n(Kept.Info)); F("fav", "المفضّلة", passages.count { it.fav }, Ic.Star) } }
                    MenuOf({ listOfNotNull(Pick("حسب المكان", byPlace, Ic.List) { byPlace = true }, Pick("الأحدث أولًا", !byPlace, Ic.Clock) { byPlace = false }, if (r == null) Rule else null, if (r == null) Pick("تحديد", icon = Ic.CheckCircle) { picked = emptySet() } else null) }) { open -> Square(if (byPlace) Ic.List else Ic.Clock, "الترتيب", open) } }
                val cs = MarkColor.entries.filter { c -> passages.any { it.color == c.key } }; if (cs.size > 1 || color.isNotEmpty()) Chips { Chip("كل الألوان", color.isEmpty()) { color = "" }; for (c in cs) ColorChip(c, passages.count { it.color == c.key }, color == c.key) { color = if (color == c.key) "" else c.key } }
                val tags = passages.flatMap { it.tags }.distinct().sortedWith(Notebook.names); if (tags.isNotEmpty()) Chips { for (t in tags) Chip("#$t", tag == t) { tag = if (tag == t) "" else t } } } })
            if (shown.isEmpty()) rows.add(Row1("nothing") { Lane { T("ما فيه شي هنا.", body(14, color = l.ink2)) } }); for (g in NoteIndex.journal(shown, map, b.unit == Measure.Page && !b.isNovel, !byPlace)) { head(g); for (e in g.rows) rows.add(Row1(e.id) { Lane { PassageCard(e, act, picked = picked?.let { e.id in it }) } }) } }
        Part.Chars -> { val l1 = all.filter { it.kind == Kept.Char }; val list = when (order) { "name" -> l1.sortedWith { a, c -> Notebook.names.compare(a.text, c.text) }; "role" -> l1.sortedWith(compareBy({ when (it.role) { "main" -> 0; "secondary" -> 1; else -> 2 } }, { it.num ?: 1e9 })); else -> l1.sortedWith(compareBy({ it.num ?: 1e9 }, { it.at })) }
            if (list.isEmpty()) rows.add(Row1("none") { Lane { Empty1("ما فيه شخصيات بعد.", if (b.isNovel) "حدد اسم الشخصية وأنت تقرأ واختر «للدفتر ← شخصية»: اسمها يتعلّم في النص، وأول ظهور لها ينلقى لحاله." else "أضف شخصيات الكتاب بأوصافها وعلاقاتها عشان ما تضيع بينها.", "شخصية" to { new(NoteKind.Char) }) } }) else { 
                rows.add(Row1("order") { Lane { Titled1("الشخصيات", list.size) { MenuOf({ listOf("first" to "حسب الظهور", "role" to "الرئيسية أولًا", "name" to "حسب الاسم").map { (k, t) -> Pick(t, order == k) { order = k } } }) { open -> Row(Modifier.press(run = open).heightIn(min = 34.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Icon(Ic.Sort, 15, L.primary); T("الترتيب", body(13.5, Medium, L.primary)) } } } } }); list.forEachIndexed { i, e -> rows.add(Row1(e.id, gap = if (i == list.size - 1) 16 else 0) { Lane { CharRow(e, act, i == 0, i == list.size - 1) } }) }; if (list.size > 1) rows.add(Row1("map") { Lane { MapRow(b) } }) } }
        Part.Words -> { val w = all.filter { it.kind == Kept.Word }; if (w.isEmpty()) rows.add(Row1("none") { Lane { Empty1("ما فيه كلمات بعد.", "حدد كلمة وأنت تقرأ واختر «للدفتر ← كلمة»: معناها وترجمتها يتعبّون لحالهم، وجملتها من الكتاب معها.", "كلمة" to { new(NoteKind.Word) }) } }) else { rows.add(Row1("review") { Lane { ReviewPanel(Notebook.index().words(id), id) } }); rows.add(Row1("stages") { Stages(w, stage) { stage = it } }); val list = w.filter { stage < 0 || it.stage == stage }; list.forEachIndexed { i, e -> rows.add(Row1(e.id, gap = 0) { Lane { WordRow(e, act, i == 0, i == list.size - 1) } }) } } }
        Part.Time -> { val t = all.filter { it.kind != Kept.Bmark }; if (t.isEmpty()) rows.add(Row1("none") { Lane { Empty1("ما فيه شي بعد", "كل اللي تحفظه من هذا الكتاب يتجمّع هنا بتاريخه، يوم بيوم.") } }); for (g in NoteIndex.journal(t, map, false, true)) { head(g); for (e in g.rows) rows.add(Row1(e.id, gap = 0) { Lane { EntryRow(e, act) } }) } }
        Part.Bmarks -> { val m = all.filter { it.kind == Kept.Bmark }.sortedWith(compareBy({ map.order[it.ch] ?: Int.MAX_VALUE }, { it.p })); rows.add(Row1("marks") { Lane { if (m.isEmpty()) Empty1("ما فيه وقفات", "افتح القائمة وأنت تقرأ واضغط زر الوقفة، وترجع لها من هنا.") else for (e in m) key(e.id) { EntryRow(e, act) } } }) }
    }
    // the reader's opens at the chapter being read
    if (r != null) LaunchedEffect(Unit) { rows.indexOfFirst { it.head?.ch == r.now?.id && it.head != null }.takeIf { it > 2 }?.let { st.scrollToItem(it) } }
    LazyColumn(Modifier.fillMaxSize().nestedScroll(steps), st, PaddingValues(top = if (r == null) 0.dp else 4.dp, bottom = 150.dp + LocalInsets.current.bottom), horizontalAlignment = Alignment.CenterHorizontally) { items(rows, { it.key }) { x -> Box(Modifier.padding(bottom = x.gap.dp)) { x.what() } } }
    // the chapter of what is at the top stays there while its passages go by
    val top = if (r == null) LocalInsets.current.top else 0.dp; val at by remember { derivedStateOf { st.firstVisibleItemIndex } }; val past by remember { derivedStateOf { st.firstVisibleItemIndex > 0 } }; if (r == null) jalees.app.ClockInk.Over { st.firstVisibleItemIndex == 0 }
    Column(Modifier.fillMaxWidth()) { if (past && top > 0.dp) Box(Modifier.fillMaxWidth().height(top).background(l.bg)); rows.subList(0, minOf(at + 1, rows.size)).lastOrNull { it.head != null }?.takeIf { at > rows.indexOf(it) || at == rows.indexOf(it) && st.firstVisibleItemScrollOffset > 0 }?.let { h -> Box(Modifier.fillMaxWidth().background(l.bg), Alignment.Center) { h.what() } } }
    if (r == null) Box(Modifier.fillMaxSize()) { val p = picked; if (p == null) Plus(steps.dim, when (part) { Part.Chars -> NoteKind.Char; Part.Words -> NoteKind.Word; else -> when (filter) { "thought" -> NoteKind.Thought; "info" -> NoteKind.Info; else -> NoteKind.Quote } }) { k, photo -> new(k, photo) } else SelectBar(shown.filter { it.id in p }, b.title, Modifier.align(Alignment.BottomCenter), { picked = shown.map { it.id }.toSet() }) { picked = null } } }

@Composable private fun Head3(g: JournalPart, act: NoteActs, book: String, here: Int?) = Lane { val l = L; Row(Modifier.fillMaxWidth().then(if (act.hasChapter(g.ch, book)) Modifier.press { act.go(book, g.ch, 0) } else Modifier).padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Plain(g.title.tr, display(16), Modifier.weight(1f, false).semantics { heading() }, 1); if (g.ch != 0 && g.ch == here) T("أنت هنا", body(11.5, Semi, l.onPrimary), Modifier.clip(Corner.pill).background(l.primary).padding(horizontal = 8.dp, vertical = 2.dp), 1); Spacer(Modifier.weight(0.01f)); Plain("${g.rows.size}", body(12.5, Medium, l.ink2)); if (act.hasChapter(g.ch, book)) Icon(Ic.Book, 16, l.primary) } }
@Composable private fun MapRow(b: Book) = Group { Cell(last = true, m = Modifier.pressRow { Characters.map(b.id) }) { IconTile(Ic.Tree, size = 34); RowTitle("خريطة العلاقات", if (b.chars.any { Relations.own(it).isNotEmpty() }) "كل العائلات والعلاقات، مرتبة" else "تطلع هنا لما تربط الشخصيات من صفحاتها", Modifier.weight(1f)); Icon(onward, 15, L.ink2) } }

/** the page's top: the book's colours and cover, what was kept from it, and the way back to reading it */
@Composable private fun Hero(b: Book, all: List<Entry>, add: (NoteKind, Boolean) -> kotlin.Unit) { val w = Color.White; val soft = picture(b.cover, soft = true); val kept = all.filter { it.kind != Kept.Bmark }
    Box(Modifier.fillMaxWidth().background(b.tint), Alignment.Center) { if (soft != null) Image(soft, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop, alpha = 0.75f); Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.25f), Color.Black.copy(alpha = 0.55f)))))
        Column(Modifier.widthIn(max = 852.dp).fillMaxWidth().padding(horizontal = 16.dp).padding(top = LocalInsets.current.top + 6.dp, bottom = 22.dp), Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Row(Modifier.press { Nav.pop(Tab.Notebook) }.heightIn(min = 36.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Icon(backward, 18, w); T("دفتري", body(15, Medium, w), lines = 1) }; Spacer(Modifier.weight(1f)); SessionChip()
                MenuOf({ listOf(Pick("مشاركة الدفتر كنص", icon = Ic.Text) { host.share(Notebook.text(kept)) }, Pick("تصدير Markdown", icon = Ic.Export) { Notebook.shareMarkdown(kept, b.title) }, Pick(if (b.isNovel) "ملخص الرواية" else "ملخص الكتاب", icon = Ic.File) { Summary.ask(b.id) }, Pick("صفحة الكتاب", icon = Ic.Info) { BookLayer.open(b.id) }) }) { open -> Box(Modifier.press(label = "خيارات أكثر", run = open).size(36.dp).clip(Corner.pill).background(w.copy(alpha = 0.18f)), Alignment.Center) { Icon(Ic.More, 18, w) } } }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) { T(if (b.isNovel && b.novel?.isEpub != true) "دفتر الرواية" else "دفتر الكتاب", body(13, Medium, w.copy(alpha = 0.75f))); Plain(b.title, display(26, Bold, w)); if (b.author.isNotEmpty()) Plain(b.author, body(14.5, color = w.copy(alpha = 0.85f)))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (k in Kept.entries) { val n = all.count { it.kind == k }; if (n > 0 && k != Kept.Bmark) Plain(k.count(n), body(12.5, color = w), Modifier.clip(Corner.pill).background(w.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 3.dp), 1) } } }
                Box(Modifier.press(label = "صفحة الكتاب") { BookLayer.open(b.id) }) { Cover(b, (100 / b.coverAspect).dp, radius = 6.dp, marks = false) } }
            @Composable fun Pill(t: String, i: ImageVector, lit: Boolean, m: Modifier, run: () -> kotlin.Unit) { Row(m.press(run = run).fillMaxWidth().clip(Corner.pill).background(if (lit) L.primary else w.copy(alpha = 0.18f)).heightIn(min = 46.dp).padding(horizontal = 16.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { val c = if (lit) L.onPrimary else w; Icon(i, 17, c); T(t, body(15, Semi, c), lines = 1) } }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { b.novel?.let { n -> Pill("تابع القراءة", Ic.Book, true, Modifier.weight(1f)) { Readers.open(n.novelID, b.id) } }; MenuOf({ listOf(Pick("اقتباس", icon = Ic.Quote) { add(NoteKind.Quote, false) }, Pick("صوّر اقتباس", icon = Ic.Camera) { add(NoteKind.Quote, true) }) + listOf(NoteKind.Thought, NoteKind.Info, NoteKind.Word, NoteKind.Char).map { k -> Pick(k.label, icon = k.icon) { add(k, false) } } }, Modifier.weight(1f)) { open -> Pill("أضف", Ic.Plus, false, Modifier, open) } } } } }

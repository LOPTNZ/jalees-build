package jalees.novels

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jalees.app.Nav
import jalees.base.*
import jalees.browse.Browsing
import jalees.data.*
import jalees.library.*
import jalees.reading.SessionChip
import jalees.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// The novels' other tabs: what is on the phone, what came, and what was read (NovelTabs.swift, UpdatesTab.swift, HistoryTab.swift).

private fun dayOf(s: Double): LocalDate = Instant.ofEpochMilli((s * 1000).toLong()).atZone(ZoneId.systemDefault()).toLocalDate()
private fun LocalDate.start() = atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() / 1000.0
private val week = listOf("الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة", "السبت", "الأحد")
/** «اليوم», «أمس», its name within the week, else its date */
fun dayName(d: LocalDate, today: LocalDate = LocalDate.now()): String { val ago = today.toEpochDay() - d.toEpochDay(); return if (ago == 0L) "اليوم".tr else if (ago == 1L) "أمس".tr else if (ago in 2..5) week[d.dayOfWeek.value - 1].tr else Words.date(d.start() * 1000 + 43_200_000) }
/** «11:24 م» */
fun clockOf(s: Double): String { val t = Instant.ofEpochMilli((s * 1000).toLong()).atZone(ZoneId.systemDefault()); val h = (t.hour + 11) % 12 + 1; return "$h:${"%02d".format(java.util.Locale.US, t.minute)} " + if (Lang.english) (if (t.hour < 12) "AM" else "PM") else if (t.hour < 12) "ص" else "م" }
private fun chapterName(num: String, title: String) = if (num.isEmpty() || num == "0") title.ifEmpty { "فصل إضافي".tr } else "الفصل $num".tr + if (title.isEmpty()) "" else ": $title"

/** One of these tabs: its name and the session, one action, and its list. */
@Composable private fun TabPage(title: String, end: @Composable () -> Unit = {}, pull: (() -> Unit)? = null, busy: Boolean = false, list: LazyListScope.() -> Unit) { val st = rememberLazyListState(); val last = remember { intArrayOf(Nav.again) }
    LaunchedEffect(Nav.again) { if (Nav.again != last[0]) { last[0] = Nav.again; st.animateScrollToItem(0) } }
    Pull(pull, busy) { LazyColumn(Modifier.fillMaxSize().background(L.bg), st, PaddingValues(top = LocalInsets.current.top + 8.dp, bottom = 120.dp + LocalInsets.current.bottom), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        item("title") { In { Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { T(title, display(28, Bold), lines = 1); SessionChip(); Spacer(Modifier.weight(1f)); end() } } }; list() } } }
@Composable private fun In(what: @Composable ColumnScope.() -> Unit) = Column(Modifier.widthIn(max = 752.dp).fillMaxWidth().padding(horizontal = 16.dp), content = what)
@Composable private fun Nothing1(i: ImageVector, title: String, say: String?) = Column(Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 20.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) { Icon(i, 36, L.primary); T(title, body(16, Semi), align = TextAlign.Center); say?.let { T(it, body(13.5, color = L.ink2), align = TextAlign.Center, line = 1.6f) } }
@Composable private fun Face1(book: String, title: String, cover: String, h: Int, m: Modifier = Modifier) { val b = Library.state.book(book); if (b != null) Cover(b, h.dp, m, 6.dp, false) else WebPicture(cover, m.size((h * 2 / 3).dp, h.dp).clip(Corner.small)) { Cover(Book(jobj("id" to title, "title" to title)), h.dp, radius = 6.dp, marks = false) } }
@Composable private fun DayHead(name: String, end: String) = Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) { Plain(name, display(19), Modifier.weight(1f), 1); if (end.isNotEmpty()) Plain(end, body(13, color = L.ink2), lines = 1) }
@Composable private fun Box1(what: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxWidth().clip(Corner.card).background(L.surface).border(1.dp, L.line, Corner.card), content = what)
@Composable private fun Line1() = Box(Modifier.fillMaxWidth().height(1.dp).background(L.line))
@Composable private fun RowScope.Foot(s: String, i: ImageVector, turned: Boolean = false, run: () -> Unit) = Row(Modifier.weight(1f).press(run = run).heightIn(min = 42.dp).padding(horizontal = 6.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) { Icon(i, 15, L.primary, Modifier.rotate(if (turned) 180f else 0f)); T(s, body(13.5, Medium, L.primary), lines = 1, min = 10.5.sp) }
/** a press opens it, a long one its menu */
@Composable private fun Held(items: () -> List<Item>, run: () -> Unit, what: @Composable RowScope.() -> Unit) = MenuOf(items, Modifier.fillMaxWidth()) { open -> Row(Modifier.fillMaxWidth().combinedClickable(remember { MutableInteractionSource() }, null, onLongClick = { host.tick(); open() }, onClick = run).padding(12.dp), Arrangement.spacedBy(14.dp), content = what) }

// «التحميلات»

private class Kept(val id: Int, val title: String, val book: String, val cover: String, val total: Int, val saved: Int, val bytes: Long, val waiting: Int)
private fun kept(): List<Kept> { val w = Downloads.waiting; val q = HashMap<Int, Int>(); for (p in w.chunked(500)) for (r in Db.query("SELECT novel, COUNT(*) AS n FROM chapters WHERE id IN (${p.joinToString(",")}) GROUP BY novel")) q.merge(r.int("novel"), r.int("n"), Int::plus)
    return Db.query("SELECT n.id, n.title, n.book, n.cover, n.total, COUNT(t.chapter) AS saved, COALESCE(SUM(LENGTH(t.paras)), 0) AS bytes FROM novels n JOIN chapters c ON c.novel=n.id JOIN texts t ON t.chapter=c.id WHERE n.source!='epub' GROUP BY n.id").map { r -> Kept(r.int("id"), r.str("title"), r.str("book"), r.str("cover"), maxOf(r.int("total"), r.int("saved")), r.int("saved"), r.num("bytes").toLong(), q[r.int("id")] ?: 0) }.sortedWith(compareByDescending<Kept> { it.waiting > 0 }.thenByDescending { it.saved }) }

@Composable fun DownloadsTab() { val q = Downloads; val l = L; val step = if (q.waiting.isEmpty()) 0 else 1 + q.waiting.size / 10; var turn by remember { mutableIntStateOf(0) }
    val rows by produceState<List<Kept>?>(null, step, turn) { value = withContext(Dispatchers.IO) { kept() } }; val all = rows ?: emptyList()
    fun drop(k: Kept, read: Boolean) { val ids = Novels.chapters(k.id).filter { it.saved && (!read || it.read) }.map { it.id }; if (ids.isEmpty()) return
        Over.ask(if (read) "احذف تحميل المقروء؟" else "احذف المحفوظ؟", "${k.title.iso} · " + Words.cnt(ids.size, Measure.Chapter.forms) + ". " + "الفصول تبقى في القائمة، وترجع من الموقع لما تفتحها.".tr, "احذف") { Novels.undownload(ids); NovelShelf.sync(k.id); turn++ } }
    TabPage("التحميلات") {
        item("sum") { In { Column(Modifier.card(), Arrangement.spacedBy(14.dp)) { val n = all.sumOf { it.saved }
            Row(Modifier.height(IntrinsicSize.Min)) { Stat(Offline.size(all.sumOf { it.bytes }), "على جوالك"); Box(Modifier.width(1.dp).fillMaxHeight().background(l.line)); Stat("${all.size}", (if (Lang.english && all.size != 1) "روايات" else Words.riwaya(all.size)).label); Box(Modifier.width(1.dp).fillMaxHeight().background(l.line)); Stat("$n", Words.kept(n).label) }
            DownloadLine(bar = true) } } }
        if (rows != null && all.isEmpty()) item("none") { In { Box1 { Nothing1(Ic.DownCircle, "ما فيه روايات محمّلة بعد", "من صفحة أي رواية في مكتبتك: «على جوالك ← حمّل الكل» أو «حمّل الجديد»، وتقرأها بعدها بدون نت.") } } }
        if (all.isNotEmpty()) item("head") { In { T("الروايات", display(19), Modifier.padding(top = 8.dp)) } }
        items(all, { it.id }) { k -> In { Box1 { val b = Library.state.book(k.book); val items = { listOf(Pick("اقرأ", icon = Ic.Book) { ReaderDoor.go(k.id, b?.id ?: "") }, Pick("صفحة الرواية", icon = Ic.Info) { Novels.novel(k.id)?.let(Browsing::show) }, Rule, Pick("احذف تحميل المقروء", icon = Ic.CheckCircle, danger = true) { drop(k, true) }, Pick("احذف المحفوظ", icon = Ic.Trash, danger = true) { drop(k, false) }) }
            Held(items, { Novels.novel(k.id)?.let(Browsing::show) }) { Face1(k.book, k.title, k.cover, 84)
                Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) { Plain(b?.title ?: k.title, body(16, Semi), lines = 2); Bar(k.saved.toDouble() / maxOf(1, k.total))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { if (k.saved >= k.total) { Icon(Ic.CheckCircle, 15, l.primary); T("كلها على جوالك", body(12.5, color = l.primary), lines = 1) } else T("محفوظ ${k.saved} من ${k.total}", body(12.5, color = l.ink2), lines = 1); T("· " + Offline.size(k.bytes).tr, body(12.5, color = l.ink2), lines = 1) }
                    if (k.waiting > 0) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Icon(if (q.paused) Ic.PauseCircle else Ic.DownCircle, 15, l.primary); T(q.line(k.waiting), body(12.5, color = l.primary), lines = 1) }
                    if (b == null) Meta("مو في مكتبتك") }
                MenuOf(items) { open -> RoundButton(Ic.More, "خيارات", size = 34, run = open) } } } } }
    } }
@Composable private fun RowScope.Stat(v: String, label: String) = Column(Modifier.weight(1f).padding(horizontal = 4.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) { T(v, display(20, Bold), lines = 1); T(label, body(12, color = L.ink2), lines = 2, align = TextAlign.Center) }

// «التحديثات»

/** What came of one novel in one day. */
class Fresh(val day: LocalDate, val novel: Int, val book: String, val title: String, val cover: String, /** how far he is: the last read to its end or the one he is in, by its place; -1: not begun */ val at: Int, val atName: String, /** in reading order */ val chapters: List<One>) {
    class One(val id: Int, val num: String, val name: String, val idx: Int, val read: Boolean, val saved: Boolean)
    val id get() = "$day-$novel"; val left = chapters.filter { !it.read }
    /** he has read up to these: the first not read is what a press opens; behind them, a press goes on from his place (the newest would tell him what he has not reached) */
    val next get() = if (chapters.firstOrNull()?.let { it.idx <= at + 1 } == true) left.firstOrNull() else null
    /** «الفصل 690», «12 فصلًا جديدًا · من 690 إلى 701» */
    val what: String get() { if (chapters.size == 1) return chapters[0].name; val n = Words.cnt(chapters.size, listOf("فصل جديد", "فصلان جديدان", "فصول جديدة", "فصلًا جديدًا")); val a = chapters.first().num; val b = chapters.last().num; return if (a.isEmpty() || b.isEmpty()) n else n + " · " + "من $a إلى $b".tr }
    val facts: String get() { val s = chapters.count { it.saved }; return listOfNotNull(if (left.isEmpty()) "مقروءة".tr else if (left.size < chapters.size) "باقي {}".put(Words.cnt(left.size, Measure.Chapter.forms)) else null, if (s == chapters.size) "محمّلة".tr else if (s > 0) "{} محمّلة".put("$s") else null).joinToString(" · ") }
    fun only(saved: Boolean) = if (!saved) this else Fresh(day, novel, book, title, cover, at, atName, chapters.filter { it.saved })
    companion object { fun read(most: Int): List<Fresh> = Db.query("SELECT c.id, c.novel, c.idx, c.num, c.title AS ct, c.read, c.found, n.title, n.book, n.cover, n.cur_chapter AS cur, (SELECT 1 FROM texts t WHERE t.chapter=c.id) AS saved FROM chapters c JOIN novels n ON n.id=c.novel WHERE c.found IS NOT NULL AND n.book IS NOT NULL AND n.book!='' ORDER BY c.found DESC, c.idx DESC LIMIT ?", most)
        .groupBy { dayOf(it.num("found")) to it.int("novel") }.map { (k, l) -> val r = l[0]; val cur = Db.one("SELECT num, title FROM chapters WHERE id=?", r.int("cur"))
            Fresh(k.first, k.second, r.str("book"), r.str("title"), r.str("cover"), Db.one("SELECT MAX(idx) AS i FROM chapters WHERE novel=? AND (read=1 OR id=?)", k.second, r.int("cur"))?.optNum("i")?.toInt() ?: -1, cur?.let { it.str("num").ifEmpty { it.str("title") } } ?: "", l.reversed().map { c -> One(c.int("id"), c.str("num").takeIf { it != "0" } ?: "", chapterName(c.str("num"), c.str("ct")), c.int("idx"), c.int("read") != 0, c.int("saved") != 0) }) } }
}
fun ago(t: Double, at: Double = secs()): String { val d = maxOf(0.0, at - t); return if (d < 60) "قبل لحظات".tr else "قبل {}".put(if (d < 3600) Words.cnt((d / 60).toInt(), listOf("دقيقة", "دقيقتين", "دقائق", "دقيقة")) else if (d < 86_400) Words.cnt((d / 3600).toInt(), listOf("ساعة", "ساعتين", "ساعات", "ساعة")) else Words.cnt((d / 86_400).toInt(), listOf("يوم", "يومين", "أيام", "يومًا"))) }

@Composable fun UpdatesTab() { val c = NewChapters; val l = L; var saved by rememberSaveable { mutableStateOf(false) }; var most by remember { mutableIntStateOf(400) }; var opened by remember { mutableStateOf(emptySet<String>()) }
    val rows by produceState<List<Fresh>?>(null, Novels.turn, most) { value = withContext(Dispatchers.IO) { Fresh.read(most) } }; val all = rows ?: emptyList(); val any = all.any { f -> f.chapters.any { it.saved } }; val days = all.map { it.only(saved && any) }.filter { it.chapters.isNotEmpty() }.groupBy { it.day }.toList()
    fun check() { ui.launch { if (c.check() > 0) host.tick("ok"); c.seen() } }
    LaunchedEffect(Unit) { c.seen(); if (secs() - c.last > 3600) check() }
    fun go(f: Fresh) = ReaderDoor.go(f.novel, f.book, null, f.next?.id)
    fun set(f: Fresh, ids: List<Int>, on: Boolean) { Novels.read(ids, on); NovelShelf.sync(f.novel); host.tick() }
    TabPage("التحديثات", pull = ::check, busy = c.checking) {
        item("when") { In { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { if (c.checking) Spinner(18); c.turn; T(if (c.checking) c.line else if (c.last <= 0) "ما فحصت بعد" else "آخر فحص: ".tr + ago(c.last), body(14, color = l.ink2), Modifier.weight(1f), 1)
            Row(Modifier.press(!c.checking) { check() }.heightIn(min = 44.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { val k = if (c.checking) l.ink2 else l.primary; Icon(Ic.Refresh, 16, k); T("افحص الحين", body(14, Medium, k), lines = 1) } } } }
        if (any) item("seg") { In { Seg(listOf("" to "الكل", "1" to "المحمّلة"), if (saved) "1" else "") { saved = it.isNotEmpty() } } }
        if (rows != null && days.isEmpty() && !c.checking) item("none") { In { Nothing1(Ic.Bell, "ما فيه جديد بعد", "لما ينزل فصل جديد في أي رواية في مكتبتك يطلع هنا. اسحب الصفحة لتحت عشان تفحص.") } }
        days.forEachIndexed { i, (d, fs) -> item("d:$d") { if (i == days.size - 1 && all.sumOf { it.chapters.size } >= most) LaunchedEffect(most) { most += 400 }; In { DayHead(dayName(d), Words.cnt(fs.sumOf { it.chapters.size }, Measure.Chapter.forms)) } }
            items(fs, { it.id }) { f -> val done = f.left.isEmpty(); val open = f.id in opened; In { Box1 {
                Held({ listOf(Pick("صفحة الرواية", icon = Ic.Info) { Novels.novel(f.novel)?.let(Browsing::show) }, Pick(if (done) "علّمها غير مقروءة" else "علّمها مقروءة", icon = if (done) Ic.Circle else Ic.CheckCircle) { set(f, f.chapters.map { it.id }, !done) }) }, { go(f) }) { Face1(f.book, f.title, f.cover, 72, Modifier.alpha(if (done) 0.6f else 1f))
                    Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) { val k = if (done) l.ink2 else l.ink; Plain(Library.state.book(f.book)?.title ?: f.title, body(16, Semi, k), lines = 2); Plain(f.what, body(14, color = k), lines = 2); if (f.facts.isNotEmpty()) Plain(f.facts, body(12.5, color = l.ink2), lines = 1) }
                    if (!done) Box(Modifier.padding(top = 7.dp).size(8.dp).clip(Corner.pill).background(l.primary)) }
                val lack = f.chapters.filter { !it.saved }.map { it.id }
                if (!done || lack.isNotEmpty() || f.chapters.size > 1) { Line1(); Row { if (!done) Foot(f.next?.let { "اقرأ الفصل {}".put(it.num).trim() } ?: if (f.at < 0) "ابدأ القراءة" else "كمّل من {}".put(f.atName.iso), Ic.Book) { go(f) }; if (lack.isNotEmpty()) Foot("حمّلها", Ic.DownCircle) { Downloads.add(lack); host.tick("ok"); Toasts.shared.say("تنزل الحين") }; if (f.chapters.size > 1) Foot("الفصول", Ic.ChevronDown, open) { host.tick(); opened = if (open) opened - f.id else opened + f.id } } }
                AnimatedVisibility(open) { Column { for (x in f.chapters) { Line1(); MenuOf({ listOfNotNull(Pick(if (x.read) "غير مقروء" else "مقروء", icon = if (x.read) Ic.Circle else Ic.CheckCircle) { set(f, listOf(x.id), !x.read) }, if (x.saved) null else Pick("حمّل", icon = Ic.DownCircle) { Downloads.add(listOf(x.id)) }) }, Modifier.fillMaxWidth()) { menu -> Row(Modifier.fillMaxWidth().combinedClickable(remember { MutableInteractionSource() }, null, onLongClick = menu) { ReaderDoor.go(f.novel, f.book, null, x.id) }.heightIn(min = 44.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Box(Modifier.size(6.dp).clip(Corner.pill).background(if (x.read) l.surface else l.primary)); Plain(x.name, body(14.5, color = if (x.read) l.ink2 else l.ink), Modifier.weight(1f), 1); if (x.saved) Icon(Ic.DownCircle, 15, l.ink2) } } } } }
            } } } }
    } }

// «السجل»

/** A book or novel in one day of reading. [novel] 0: read outside Jalees's reader. */
class Past(val day: LocalDate, val novel: Int, val book: String, val title: String, val cover: String, val last: Double, val minutes: Double, val chapters: List<One>, /** a book's own words («24 صفحة») */ val words: String = "") {
    class One(val id: Int, val num: String, val name: String, val at: Double, val secs: Double, val idx: Int)
    val id get() = "$day-$novel-$book"
    /** «الفصول 747 إلى 760», «الفصل 747: المزاد» */
    val what: String get() { val a = chapters.firstOrNull() ?: return words; val b = chapters.last(); return if (chapters.size == 1) a.name else if (a.num.isNotEmpty() && b.num.isNotEmpty()) "الفصول {} إلى {}".tr.replaceFirst("{}", a.num).replaceFirst("{}", b.num) else "${a.name} … ${b.name}" }
    /** «14 فصلًا · 1 س 20 د · 11:24 م» */
    val facts get() = listOfNotNull(if (chapters.size > 1) Words.cnt(chapters.size, Measure.Chapter.forms) else null, if (minutes >= 1) Words.fmtMin(minutes) else null, clockOf(last)).joinToString(" · ")
    fun has(q: String, kind: String) = (kind != "n" || novel != 0) && (kind != "b" || novel == 0) && (q.isEmpty() || q in Words.norm(title) || chapters.any { it.num == q || q in Words.norm(it.name) })
    companion object {
        const val PAGE = 600
        /** The last [n] lines of the history, and the sessions of the books read elsewhere in the same days, newest first; whether there is more. */
        fun read(n: Int): Pair<List<Past>, Boolean> { val st = Library.state; val out = ArrayList<Past>()
            val rows = Db.query("SELECT h.novel, h.chapter, h.at, COALESCE(h.secs,0) AS secs, n.title, n.book, n.cover, c.num, c.title AS ct, c.idx FROM history h JOIN novels n ON n.id=h.novel JOIN chapters c ON c.id=h.chapter ORDER BY h.at DESC LIMIT ?", n); val more = rows.size == n
            for ((k, l) in rows.groupBy { dayOf(it.num("at")) to it.int("novel") }) { val r = l[0]; val b = st.book(r.str("book")); out.add(Past(k.first, k.second, b?.id ?: "", b?.title ?: r.str("title"), r.str("cover"), r.num("at"), l.sumOf { it.num("secs") } / 60, l.groupBy { it.int("chapter") }.map { (c, x) -> val a = x[0]; One(c, a.str("num").takeIf { it != "0" } ?: "", chapterName(a.str("num"), a.str("ct")), a.num("at"), x.sumOf { it.num("secs") }, a.int("idx")) }.sortedBy { it.idx })) }
            val since = if (more) rows.last().num("at") * 1000 else 0.0; val cleared = (Db.get("history.cleared")?.toDoubleOrNull() ?: 0.0) * 1000; val from = (Db.get("history.clearedFrom")?.toDoubleOrNull() ?: 0.0) * 1000
            for ((k, l) in st.sessions.filter { it.start >= since && !(it.start < cleared && it.start >= from) }.groupBy { dayOf(it.start / 1000) to it.bookId }) { val b = st.book(k.second) ?: continue; if (b.novel != null) continue; val u = l.sumOf { it.units }; out.add(Past(k.first, 0, b.id, b.title, "", l.maxOf { it.start / 1000 + it.minutes * 60 }, l.sumOf { it.minutes }, emptyList(), if (u > 0) (if (b.unit.time) "استمعت إلى {}".put(Words.fmtMin(u.toDouble())) else "قرأت {}".put(Words.cnt(u.toDouble(), b.unit.forms))) else b.posLabel.tr)) }
            return out.sortedWith(compareByDescending<Past> { it.day }.thenByDescending { it.last }) to more }
        fun clear(from: Double) { Db.run("DELETE FROM history WHERE at>=?", from); Db.set("history.cleared", "${secs()}"); Db.set("history.clearedFrom", "$from"); Novels.touched() }
        fun forget(p: Past) { Db.run("DELETE FROM history WHERE novel=? AND at>=? AND at<?", p.novel, p.day.start(), p.day.plusDays(1).start()); Novels.touched() }
    }
}

@Composable fun HistoryTab() { val l = L; var q by rememberSaveable { mutableStateOf("") }; var kind by rememberSaveable { mutableStateOf("") }; var n by remember { mutableIntStateOf(Past.PAGE) }; var opened by remember { mutableStateOf(emptySet<String>()) }; val st = Library.state
    val got by produceState<Pair<List<Past>, Boolean>?>(null, Novels.turn, st.sessions, n) { value = withContext(Dispatchers.IO) { Past.read(n) } }; val all = got?.first ?: emptyList(); val w = Words.norm(q); val days = all.filter { it.has(w, kind) }.groupBy { it.day }.toList(); val both = all.any { it.novel != 0 } && all.any { it.novel == 0 }
    fun page(p: Past) { if (p.novel != 0) Novels.novel(p.novel)?.let(Browsing::show) else BookLayer.open(p.book) }
    fun back(p: Past) = if (p.novel != 0) ReaderDoor.go(p.novel, p.book) else page(p)
    TabPage("السجل", end = { if (all.isNotEmpty()) T("مسح", body(15, Medium, l.primary), Modifier.press { Over.sheet { c -> SheetPage("وش أمسح من السجل؟", c) { Hint("ينمسح من السجل بس. مكانك في كل رواية وجلساتك وإحصائياتك تبقى."); for ((s, f) in listOf<Pair<String, () -> Double>>("سجل اليوم" to { LocalDate.now().start() }, "آخر أسبوع" to { secs() - 7 * 86_400 }, "السجل كله" to { 0.0 })) JButton(s, Modifier.fillMaxWidth(), danger = true) { c(); Past.clear(f()); host.tick("ok") } } } }.padding(vertical = 10.dp)) }) {
        if (all.isNotEmpty()) item("find") { In { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Field(q, { q = it }, "ابحث عن رواية أو كتاب أو فصل", icon = Ic.Search, clear = true, ground = l.surface); if (both) Seg(listOf("" to "الكل", "n" to "روايات".label, "b" to "كتب".label), kind) { kind = it } } } }
        if (got != null && days.isEmpty()) item("none") { In { if (all.isEmpty()) Nothing1(Ic.History, "ما فيه شي في السجل بعد", "كل رواية وكتاب تقرأه يطلع هنا بيومه: وين وصلت، وكم فصل، وكم جلست. وترجع له بضغطة.") else Nothing1(Ic.Search, "ما لقيت شي", null) } }
        days.forEachIndexed { i, (d, ps) -> item("d:$d") { if (i == days.size - 1 && got?.second == true) LaunchedEffect(n) { n += Past.PAGE }; In { DayHead(dayName(d), ps.sumOf { it.minutes }.takeIf { it >= 1 }?.let(Words::fmtMin) ?: "") } }
            items(ps, { it.id }) { p -> val open = p.id in opened; In { Box1 {
                Held({ listOfNotNull(Pick("كمّل القراءة", icon = Ic.Book) { back(p) }, Pick(if (p.novel != 0) "صفحة الرواية" else "صفحة الكتاب", icon = Ic.Info) { page(p) }, if (p.novel != 0) Pick("احذفها من سجل هذا اليوم", icon = Ic.Trash, danger = true) { Past.forget(p) } else null) }, { back(p) }) { Face1(p.book, p.title, p.cover, 72); Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) { Plain(p.title, body(16, Semi), lines = 2); Plain(p.what, body(14), lines = 2); Plain(p.facts, body(12.5, color = l.ink2), lines = 1) } }
                if (p.chapters.size > 1) { Line1(); Row { Foot(if (open) "أخفِ الفصول" else "فصول هذا اليوم", Ic.ChevronDown, open) { host.tick(); opened = if (open) opened - p.id else opened + p.id } }
                    AnimatedVisibility(open) { Column { for (c in p.chapters) { Line1(); Row(Modifier.fillMaxWidth().press { ReaderDoor.go(p.novel, p.book, null, c.id) }.heightIn(min = 44.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Plain(c.name, body(14.5), Modifier.weight(1f), 1); Plain((if (c.secs >= 60) Words.fmtMin(c.secs / 60) + " · " else "") + clockOf(c.at), body(12.5, color = l.ink2), lines = 1) } } } } }
            } } } }
    } }

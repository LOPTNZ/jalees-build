package jalees.notes

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import jalees.app.Cards
import jalees.base.*
import jalees.data.*
import jalees.library.*
import jalees.novels.Novels
import jalees.reader.Reader
import jalees.reader.ReaderSheets
import jalees.reader.Readers
import jalees.ui.*

// The notebook's pieces (NotebookParts.swift): the same cards, chips and actions in دفتري, in a book's notebook and in the reader's.

/** What a tap or a held entry does. [r]: the reader, when this is its own notebook (there the place opens in the open page, and [done] closes the sheet). */
class NoteActs(val r: Reader? = null, val inBook: Boolean = false, val chapters: ChapterMap? = null, val picking: ((Entry) -> kotlin.Unit)? = null, val done: () -> kotlin.Unit = {}) {
    fun hasPlace(e: Entry) = hasChapter(e.ch, e.book)
    fun hasChapter(ch: Int, book: String) = ch != 0 && (if (r != null) r.chapters.any { it.id == ch } else Library.state.book(book)?.novel != null)
    fun first(e: Entry) = if (e.kind == Kept.Char) chapters?.of(e.num) else null
    fun go(book: String, ch: Int, p: Int) { if (r != null) { done(); r.jump(ch, p) } else Library.state.book(book)?.novel?.let { Readers.open(it.novelID, book, chapter = ch, p = p) } }
    fun open(e: Entry) { when (e.kind) { Kept.Char -> Characters.open(e.book, e.raw); Kept.Bmark -> go(e.book, e.ch, e.p); Kept.Word -> edit(e); else -> if (hasPlace(e)) go(e.book, e.ch, e.p) else edit(e) } }
    fun edit(e: Entry) { when (e.kind) { Kept.Bmark -> {}; Kept.Mark -> Library.state.book(e.book)?.marks?.firstOrNull { it.str("id") == e.raw }?.let { m -> if (r != null) ReaderSheets.note(r, m) else Over.sheet { MarkNote(e.book, m, it) } }; else -> NoteForms.open(NoteRef(e.book, e.kind.note!!, e.raw, inReader = r != null)) } }
    fun menu(e: Entry): List<Item> = listOfNotNull(if (hasPlace(e)) Pick("افتح مكانه في القارئ", icon = Ic.Book) { go(e.book, e.ch, e.p) } else null,
        if (e.kind == Kept.Char) Pick("البطاقة", icon = Ic.Person) { open(e) } else null, first(e)?.let { c -> Pick("أول ظهور في القارئ", icon = Ic.Book) { go(e.book, c, 0) } },
        if (e.kind == Kept.Mark) Pick(if (e.note.isEmpty()) "إضافة ملاحظة" else "تعديل الملاحظة", icon = Ic.Note) { edit(e) } else if (e.kind != Kept.Bmark) Pick("تعديل", icon = Ic.Pencil) { edit(e) } else null,
        if (e.kind == Kept.Mark) More("للدفتر", Ic.Notebook) { listOf(NoteKind.Quote, NoteKind.Thought, NoteKind.Info).map { k -> Pick(k.label, icon = k.icon) { Notebook.promote(e, k, r != null) } } } else null,
        if (e.kind == Kept.Quote) Pick(if (e.fav) "إزالة من المفضّلة" else "للمفضّلة", icon = Ic.Star) { Notebook.fav(e) } else null,
        if (e.kind != Kept.Bmark) Pick("نسخ", icon = Ic.Copy) { host.copy(Notebook.plain(e)); Toasts.shared.say("تم النسخ") } else null,
        if ((e.kind == Kept.Quote || e.kind == Kept.Mark) && e.text.isNotEmpty()) Pick("مشاركة كبطاقة", icon = Ic.Photo) { Library.state.book(e.book)?.items(NoteKind.Quote)?.firstOrNull { e.kind == Kept.Quote && it.id == e.raw }?.let { Cards.quote(e.book, it) } ?: Cards.text(e.book, e.text) } else null,
        friends?.takeIf { (e.kind == Kept.Quote || e.kind == Kept.Mark) && e.text.isNotEmpty() && !e.spoiler }?.let { f -> Pick("شاركه مع أصدقائك", icon = Ic.People) { f(e) } },
        if (e.kind != Kept.Bmark) Pick(if (e.tags.isEmpty()) "وسوم" else "تعديل الوسوم", icon = Ic.Hash) { Over.sheet { TagSheet(e, it) } } else null, picking?.let { p -> Pick("تحديد", icon = Ic.CheckCircle) { p(e) } },
        if (r == null && !inBook) Pick("دفتر الكتاب", icon = Ic.Notebook) { Notebooks.open(e.book) } else null, if (r == null) Pick("صفحة الكتاب", icon = Ic.Info) { BookLayer.open(e.book) } else null, Rule, Pick("حذف", icon = Ic.Trash, danger = true) { Notebook.delete(listOf(e)) })
    /** the community gives it, when he shares his reading */
    companion object { var friends: ((Entry) -> kotlin.Unit)? = null }
}

/** pressed it opens (or is picked); held, its menu */
@Composable fun Held(e: Entry, act: NoteActs, picked: Boolean?, m: Modifier = Modifier, what: @Composable BoxScope.() -> kotlin.Unit) = MenuOf({ act.menu(e) }, Modifier.fillMaxWidth()) { open -> val src = remember { MutableInteractionSource() }; val down by src.collectIsPressedAsState()
    Box(Modifier.fillMaxWidth().alpha(if (down) 0.8f else 1f).combinedClickable(src, null, role = Role.Button, onLongClickLabel = "خيارات أكثر".tr, onLongClick = { host.tick(); open() }) { if (picked != null) act.picking?.invoke(e) else act.open(e) }.then(if (picked != null) Modifier.semantics { selected = picked } else Modifier).then(m)) { what() } }
@Composable fun Tick(on: Boolean, m: Modifier = Modifier) = Box(m.size(24.dp).clip(CircleShape).background(if (on) L.primary else L.surface).border(1.5.dp, if (on) L.primary else L.ink2, CircleShape), Alignment.Center) { if (on) Icon(Ic.Check, 14, L.onPrimary) }

private fun tintOf(e: Entry, l: Look): Color = MarkColor.entries.firstOrNull { it.key == e.color }?.let { hex(it.hex) } ?: when (e.kind) { Kept.Thought -> l.accent; Kept.Bmark -> l.danger; else -> l.primary }
/** «الفصل 37» (without its title) */
private fun short(s: String) = s.substringBefore(':').trim().take(24).tr
private fun parts(vararg s: String?) = s.filter { !it.isNullOrEmpty() }.joinToString(" · ")
@Composable fun TagsOf(l: List<String>) = FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (t in l) Plain("#$t", body(12, Medium, L.accentInk), Modifier.clip(Corner.pill).background(L.accentSoft).padding(horizontal = 8.dp, vertical = 3.dp), 1) }
@Composable fun BookLine(b: Book) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Cover(b, 27.dp, radius = 3.dp, marks = false); Plain(b.title, body(12.5, Semi, L.ink2), lines = 1) }
/** his own words or a passage said under something, with a line at its side */
@Composable private fun Beside(s: String, size: Number, lines: Int) { val c = L.line; val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == LayoutDirection.Rtl; Plain(s, quote(size, color = L.ink2), Modifier.fillMaxWidth().drawBehind { drawRect(c, Offset(if (rtl) size1(this) else 0f, 0f), androidx.compose.ui.geometry.Size(3.dp.toPx(), this.size.height)) }.padding(start = 12.dp), lines, line = 1.6f) }
private fun size1(d: androidx.compose.ui.graphics.drawscope.DrawScope) = d.size.width - 3 * d.density

/** A quote, a highlight, a thought or a piece of information: its words in the books' type, his note under them, its colour, its tags and its place. */
@Composable fun PassageCard(e: Entry, act: NoteActs, showBook: Boolean = false, compact: Boolean = false, picked: Boolean? = null) { val l = L; val tint = tintOf(e, l); val all = Int.MAX_VALUE; val own = e.kind == Kept.Thought || e.kind == Kept.Info
    Held(e, act, picked, Modifier.clip(Corner.card).background(l.surface).border(if (picked == true) 2.dp else 1.dp, if (picked == true) l.primary else l.line, Corner.card).height(IntrinsicSize.Min)) {
        Box(Modifier.padding(start = 8.dp, top = 14.dp, bottom = 14.dp).width(4.dp).fillMaxHeight().clip(Corner.pill).background(tint))
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 14.dp, bottom = 12.dp), Arrangement.spacedBy(9.dp)) {
            if (showBook) Library.state.book(e.book)?.let { Box(Modifier.padding(end = if (picked != null) 30.dp else 0.dp)) { BookLine(it) } }
            picture(e.img)?.let { Image(it, null, Modifier.heightIn(max = if (compact) 180.dp else 320.dp).clip(Corner.small), contentScale = ContentScale.Fit) }
            if (e.text.isNotEmpty()) Spoiler(e.spoiler) { Plain(if (e.kind == Kept.Quote && e.img == null) "«${e.text}»" else e.text, if (own) body(16) else quote(if (compact) 17.5 else 19), Modifier.fillMaxWidth().padding(end = if (picked != null && !showBook) 30.dp else 0.dp), if (compact) 5 else all, line = if (own) 1.55f else 1.7f) }
            if (own && e.sub.isNotEmpty()) Beside(e.sub, 15.5, if (compact) 3 else all); if (e.kind == Kept.Quote && e.sub.isNotEmpty()) Plain("— ${e.sub}", body(13.5, Medium, l.ink2), lines = 1)
            if (e.note.isNotEmpty() && !own) Row(Modifier.fillMaxWidth().clip(Corner.small).background(l.surface2.copy(alpha = 0.7f)).padding(10.dp), Arrangement.spacedBy(8.dp)) { Icon(Ic.Note, 13, tint, Modifier.padding(top = 4.dp)); Plain(e.note, body(14.5), lines = if (compact) 3 else all, line = 1.5f) }
            if (e.tags.isNotEmpty()) TagsOf(e.tags)
            val open = act.hasPlace(e); Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(e.kind.icon, 13, tint)
                Plain(parts(if (e.kind == Kept.Mark) Notebook.color(e.color ?: "yellow") else e.kind.label.label, if (e.kind == Kept.Info) e.alt.label else if (e.kind != Kept.Mark) e.color?.let(Notebook::color) else null, if (open) null else e.place.tr, Words.date(e.at)), body(12, color = l.ink2), Modifier.weight(1f), 1)
                if (e.fav) Plain("★", body(13, color = l.star)); if (open) Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) { Plain(short(e.place), body(12, Medium, l.primary), lines = 1); Icon(onward, 11, l.primary) } } }
        if (picked != null) Tick(picked, Modifier.align(Alignment.TopEnd).padding(10.dp)) } }

/** One entry on a line of its own, or ([boxed]) as a small card. */
@Composable fun EntryRow(e: Entry, act: NoteActs, showBook: Boolean = false, boxed: Boolean = false, picked: Boolean? = null) { val l = L; val tint = tintOf(e, l)
    Held(e, act, picked, if (boxed) Modifier.clip(Corner.card).background(l.surface).border(if (picked == true) 2.dp else 1.dp, if (picked == true) l.primary else l.line, Corner.card) else Modifier) {
        Row(Modifier.fillMaxWidth().padding(vertical = if (boxed) 12.dp else 11.dp, horizontal = if (boxed) 14.dp else 0.dp), Arrangement.spacedBy(12.dp)) {
            if (e.kind == Kept.Char) Face(faceOf(e), 36, false) else Box(Modifier.size(36.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)), Alignment.Center) { Icon(e.kind.icon, 16, tint) }
            Column(Modifier.weight(1f).padding(end = if (picked != null) 28.dp else 0.dp), Arrangement.spacedBy(3.dp)) {
                Spoiler(e.spoiler) { Plain(when (e.kind) { Kept.Quote -> "«${e.text}»"; Kept.Bmark -> parts("وقفة".label, e.place.tr); else -> e.text }, when (e.kind) { Kept.Quote, Kept.Mark -> quote(17); Kept.Word, Kept.Char -> body(15.5, Semi); else -> body(15) }, Modifier.fillMaxWidth(), 3, line = 1.5f) }
                when (e.kind) { Kept.Word -> parts(e.alt, e.sub); Kept.Char -> e.sub.ifEmpty { e.note }; Kept.Mark, Kept.Quote -> e.note; Kept.Thought, Kept.Info -> e.sub; else -> "" }.takeIf { it.isNotEmpty() }?.let { Plain(it, body(13, color = l.ink2), lines = 2) }
                Plain(parts(if (e.kind == Kept.Mark) Notebook.color(e.color ?: "yellow") else (if (e.kind == Kept.Info) e.alt else e.kind.label).label, if (e.kind == Kept.Bmark) null else e.place.tr, if (showBook) Library.state.book(e.book)?.title else null, Words.date(e.at)), body(11.5, color = l.ink2), lines = 1) } }
        if (picked != null) Tick(picked, Modifier.align(Alignment.TopEnd).padding(10.dp)); if (!boxed) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(1.dp).background(l.line)) } }
fun faceOf(e: Entry) = Library.state.book(e.book)?.chars?.firstOrNull { it.id == e.raw } ?: Person(jobj("id" to e.raw, "name" to e.text, "photo" to e.img, "role" to e.role))

/** One row of a list that reads as one card, though each row stands alone (a long list draws only what is seen): the first and the last round it off. */
@Composable fun ListRow(first: Boolean, last: Boolean, on: Boolean = false, inset: Dp = 14.dp, what: @Composable BoxScope.() -> kotlin.Unit) { val l = L; val r = 16.dp; val s = RoundedCornerShape(if (first) r else 0.dp, if (first) r else 0.dp, if (last) r else 0.dp, if (last) r else 0.dp)
    Box(Modifier.fillMaxWidth().clip(s).background(l.surface).background(if (on) l.primary.copy(alpha = 0.1f) else Color.Transparent).drawWithContent { drawContent(); val w = 1.dp.toPx(); val k = r.toPx(); val up = if (first) 0f else 2 * k; val down = if (last) 0f else 2 * k; drawRoundRect(l.line, Offset(w / 2, w / 2 - up), androidx.compose.ui.geometry.Size(size.width - w, size.height - w + up + down), androidx.compose.ui.geometry.CornerRadius(k - w / 2), Stroke(w)) }) { what(); if (!last) Box(Modifier.align(Alignment.BottomCenter).padding(start = inset).fillMaxWidth().height(1.dp).background(l.line)) } }
@Composable fun CharRow(e: Entry, act: NoteActs, first: Boolean, last: Boolean, showBook: Boolean = false, picked: Boolean? = null) = ListRow(first, last, picked == true, 72.dp) { val l = L; Held(e, act, picked) { Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 14.dp, vertical = 9.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { if (picked != null) Tick(picked); Face(faceOf(e), 46, e.role == "main")
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Plain(e.text, body(16, Semi), lines = 1); parts(e.sub, if (showBook) Library.state.book(e.book)?.title else null).takeIf { it.isNotEmpty() }?.let { Plain(it, body(13, color = l.ink2), lines = 1) } }; if (e.place.isNotEmpty()) Plain(e.place.tr, body(12.5, Medium, l.primary), lines = 1); Icon(onward, 15, l.ink2) } } }
@Composable fun WordRow(e: Entry, act: NoteActs, first: Boolean, last: Boolean, showBook: Boolean = false, picked: Boolean? = null) = ListRow(first, last, picked == true) { val l = L; Held(e, act, picked) { Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp)) { if (picked != null) Tick(picked)
    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Plain(e.text, display(19), Modifier.weight(1f, false), 1); if (e.alt.isNotEmpty()) Plain(e.alt, body(14.5, Medium, l.primary), lines = 1) }; if (e.sub.isNotEmpty()) Plain(e.sub, body(14), lines = 2); if (e.note.isNotEmpty()) Plain("«${e.note}»", quote(14, color = l.ink2), lines = 1); Plain(parts(Stage.name(e.stage).label, e.place.tr, if (showBook) Library.state.book(e.book)?.title else null), body(11.5, color = l.ink2), lines = 1) }; Stage.Dot(e.stage, e.due) } } }

/** A word's review: new, learning, known. */
object Stage { fun name(s: Int) = listOf("جديدة", "أتعلّمها", "حفظتها")[s.coerceIn(0, 2)]; fun color(s: Int, l: Look) = if (s <= 0) l.ink2 else if (s == 1) l.accent else l.primary; val srs get() = Library.state.settings.raw.str("review", "srs") == "srs"
    @Composable fun Dot(s: Int, due: Boolean) { val l = L; Box(Modifier.padding(top = 6.dp).size(18.dp), Alignment.Center) { Canvas(Modifier.size(16.dp)) { val w = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round); drawCircle(l.line, style = w); drawArc(color(s, l), -90f, listOf(29f, 180f, 360f)[s.coerceIn(0, 2)], false, style = w) }; if (due && srs) Box(Modifier.size(6.dp).clip(CircleShape).background(l.accent)) } }
    @Composable fun Bar(w: WordStats) { val l = L; Row(Modifier.fillMaxWidth().height(8.dp).clip(Corner.pill).background(l.line)) { if (w.known > 0) Box(Modifier.weight(w.known.toFloat()).fillMaxHeight().background(color(2, l))); if (w.learning > 0) Box(Modifier.weight(w.learning.toFloat()).fillMaxHeight().background(color(1, l))); if (w.fresh > 0) Spacer(Modifier.weight(w.fresh.toFloat())) } } }
@Composable fun ReviewPanel(w: WordStats, book: String?) { val l = L; val due = Stage.srs && w.due > 0
    Column(Modifier.card(), Arrangement.spacedBy(12.dp)) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Ic.Stack, 18, l.primary); T("مراجعة الكلمات", body(15.5, Semi), Modifier.weight(1f), 1); if (Stage.srs) T(if (due) "{} مستحقة".put("${w.due}") else "ما فيه مستحق اليوم", body(13, Medium, if (due) l.accentInk else l.ink2), lines = 1) }
        if (w.learning + w.known > 0) Stage.Bar(w); Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { for ((i, n) in listOf(w.fresh, w.learning, w.known).withIndex()) Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(8.dp).clip(CircleShape).background(if (i == 0) l.line else Stage.color(i, l))); T(Stage.name(i), body(12.5, color = l.ink2)); Plain("$n", body(12.5, Semi)) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { JButton(if (due) "مراجعة المستحقة" else "مراجعة", Modifier.weight(1f), primary = true) { WordReview.open(book) }; JButton("تصدير لـ Anki") { Notebook.anki(book) } } } }
@Composable fun ReviewRow(w: WordStats) { val l = L; val due = Stage.srs && w.due > 0; Column(Modifier.card(14.dp), Arrangement.spacedBy(12.dp)) { Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.size(40.dp).clip(CircleShape).background(l.primary.copy(alpha = 0.14f)), Alignment.Center) { Icon(Ic.Stack, 18, l.primary) }
    Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { T("مراجعة الكلمات", body(15.5, Semi), lines = 1); Plain(if (due) "{} مستحقة اليوم".put("${w.due}") else Kept.Word.count(w.total) + " · " + "{} حفظتها".put("${w.known}"), body(13, color = if (due) l.accentInk else l.ink2), lines = 1) }; JButton("راجع", primary = true, small = true) { WordReview.open(null) } }; if (w.learning + w.known > 0) Stage.Bar(w) } }

/** «من دفترك اليوم»: one passage at a time, in its book's colours, swiped like pages. */
@Composable fun Today(l: List<Entry>, act: NoteActs) { val st = rememberPagerState { l.size }; val look = L; LaunchedEffect(l.map { it.id }) { st.scrollToPage(0) }
    Column(Modifier.widthIn(max = 852.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) { HorizontalPager(st, Modifier.fillMaxWidth(), PaddingValues(horizontal = 16.dp), pageSpacing = 12.dp, key = { l.getOrNull(it)?.id ?: it }) { i -> l.getOrNull(i)?.let { TodayCard(it, act) } }
        if (l.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { for (i in l.indices) Box(Modifier.size(if (i == st.currentPage) 18.dp else 7.dp, 7.dp).clip(Corner.pill).background(if (i == st.currentPage) look.primary else look.line)) } } }
@Composable private fun TodayCard(e: Entry, act: NoteActs) { val b = Library.state.book(e.book); val (h, s, v) = b?.let(Summary::hsl) ?: listOf(160.0, 38.0, 32.0); fun tone(a: Double, c: Double): Color { return Color.hsl(((h % 360 + 360) % 360).toFloat(), (a / 100).coerceIn(0.0, 1.0).toFloat(), (c / 100).toFloat()) }; val soft = Color.White.copy(alpha = 0.78f); val shape = RoundedCornerShape(22.dp)
    Held(e, act, null, Modifier.height((260 * L.scale).dp).clip(shape).background(Brush.linearGradient(listOf(tone(s, minOf(40.0, v + 6)), tone(s * 0.6, 10.0)))).border(1.dp, Color.White.copy(alpha = 0.08f), shape)) { Column(Modifier.fillMaxSize().padding(18.dp), Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Icon(e.kind.icon, 13, soft); Plain(if (e.kind == Kept.Mark) Notebook.color(e.color ?: "yellow") else e.kind.label.label, body(12, Semi, soft), lines = 1); MarkColor.entries.firstOrNull { it.key == e.color }?.let { Box(Modifier.size(8.dp).clip(CircleShape).background(hex(it.hex))) }; Spacer(Modifier.weight(1f)); if (e.fav) Plain("★", body(14, color = Color(0xFFFFD36B))) }
        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.CenterStart) { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { val im = picture(e.img); if (e.text.isEmpty() && im != null) Image(im, null, Modifier.heightIn(max = 150.dp).clip(Corner.small), contentScale = ContentScale.Fit)
            if (e.text.isNotEmpty()) Plain(if (e.kind == Kept.Quote) "«${e.text}»" else e.text, if (e.kind == Kept.Thought) body(17, Medium, Color.White) else quote(if (e.text.length > 150) 17 else 21, color = Color.White), lines = if (e.note.isEmpty()) 5 else 4, line = 1.6f); if (e.note.isNotEmpty() && e.kind != Kept.Thought) Plain(e.note, body(13.5, color = Color.White.copy(alpha = 0.8f)), lines = 2) } }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { b?.let { Cover(it, 36.dp, radius = 3.dp, marks = false) }; Column(Modifier.weight(1f)) { Plain(b?.title ?: "", body(13, Semi, Color.White), lines = 1); if (e.place.isNotEmpty()) Plain(e.place.tr, body(11.5, color = Color.White.copy(alpha = 0.72f)), lines = 1) }; if (act.hasPlace(e)) Box(Modifier.size(34.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)), Alignment.Center) { Icon(Ic.Book, 16, Color.White) } } } } }

/** A highlight's note, from the notebook. */
@Composable fun MarkNote(book: String, m: JObj, close: () -> kotlin.Unit) { var v by remember { mutableStateOf(m.str("note")) }; LeaveGuard({ v != m.str("note") }) { Over.ask("تترك التعديلات؟", yes = "اطلع بدون حفظ", no = "أكمل") { close() } }
    SheetPage("ملاحظة", close) { Beside(m.str("text"), 16, 5); Field(v, { v = it }, "اكتب ملاحظتك على هذا المقطع", lines = 20, min = 120.dp); JButton("حفظ", Modifier.fillMaxWidth(), primary = true) { Library.changeBook(book) { b -> b.edit("marks" to b.marks.map { if (it.str("id") == m.str("id")) it.with("note" to v.trim()) else it }) }; close() } } }
@Composable fun TagSheet(e: Entry, close: () -> kotlin.Unit) { var l by remember { mutableStateOf(e.tags) }; var typed by remember { mutableStateOf("") }
    SheetPage("الوسوم", close, e.text.take(60).ifEmpty { null }) { Hint("الوسوم تجمع ما تحفظه على طريقتك: «حبكة»، «فلسفة»، «للمراجعة»… وتصفّي بها في دفتري."); TagField(l, typed, { typed = it }) { l = it }; JButton("حفظ", Modifier.fillMaxWidth(), primary = true) { Notebook.tags(e, Notes.tags(typed, l)); close() } } }

/** While several are picked: all of them, copied, shared as text or Markdown, deleted. */
@Composable fun SelectBar(l: List<Entry>, name: String, m: Modifier, all: () -> kotlin.Unit, done: () -> kotlin.Unit) { val look = L; host.Back(true, done)
    Row(m.padding(bottom = 86.dp + LocalInsets.current.bottom, start = 16.dp, end = 16.dp).widthIn(max = 520.dp).dropShadow(Corner.pill, Shadow(14.dp, Color.Black.copy(alpha = 0.3f), offset = DpOffset(0.dp, 8.dp))).clip(Corner.pill).background(look.surface).border(1.dp, look.line, Corner.pill).height(56.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(2.dp), Alignment.CenterVertically) {
        @Composable fun B(i: ImageVector, s: String, c: Color = look.ink, run: () -> kotlin.Unit) { Box(Modifier.press(l.isNotEmpty() || i == Ic.List, s, run = run).size(40.dp, 44.dp).alpha(if (l.isNotEmpty() || i == Ic.List) 1f else 0.35f), Alignment.Center) { Icon(i, 19, c) } }
        T("إلغاء", body(15, Medium, look.primary), Modifier.press(run = done).padding(horizontal = 6.dp, vertical = 12.dp), 1); T("{} محدد".put("${l.size}"), body(14, Semi), Modifier.weight(1f), 1); B(Ic.List, "تحديد الكل", run = all); B(Ic.Copy, "نسخ") { host.copy(Notebook.text(l)); Toasts.shared.say("تم النسخ"); done() }
        MenuOf({ listOf(Pick("نص", icon = Ic.Text) { host.share(Notebook.text(l)) }, Pick("Markdown", icon = Ic.Hash) { Notebook.shareMarkdown(l, name) }) }) { open -> B(Ic.Export, "مشاركة", run = { if (l.isNotEmpty()) open() }) }
        B(Ic.Trash, "حذف", look.danger) { Over.ask("حذف المحدد؟", "تنحذف {} من دفترك، وتقدر تتراجع خلال ثواني.".put("${l.size}"), "حذف") { done(); Notebook.delete(l) } } } }

/** The notebook's floating +: a tap fans out the kinds; held, the form of the list he is on. It steps back while the list goes down. */
@Composable fun BoxScope.Plus(dim: Boolean, current: NoteKind, pick: (NoteKind, photo: Boolean) -> kotlin.Unit) { var open by remember { mutableStateOf(false) }; val l = L; val bottom = 86.dp + LocalInsets.current.bottom; val turn by animateFloatAsState(if (open) 135f else 0f); val away by animateFloatAsState(if (dim && !open) 1f else 0f); val veil by animateFloatAsState(if (open) 1f else 0f); val now by rememberUpdatedState(pick); val cur by rememberUpdatedState(current)
    host.Back(open) { open = false }; if (veil > 0f) Box(Modifier.matchParentSize().alpha(veil).background(l.bg.copy(alpha = 0.86f)).pointerInput(Unit) { awaitEachGesture { awaitFirstDown(); if (waitForUpOrCancellation() != null) open = false } })
    Column(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = bottom), Arrangement.spacedBy(12.dp)) {
        if (veil > 0f) for ((i, x) in listOf(Triple(NoteKind.Char, "شخصية", Ic.Person), Triple(NoteKind.Word, "كلمة", Ic.Word), Triple(NoteKind.Info, "معلومة", Ic.Info), Triple(NoteKind.Thought, "فكرة", Ic.Bulb), Triple(NoteKind.Quote, "صوّر اقتباس", Ic.Camera), Triple(NoteKind.Quote, "اقتباس", Ic.Quote)).withIndex()) { val lit = x.first == current && i != 4
            Row(Modifier.padding(start = 6.dp).graphicsLayer { alpha = veil; translationY = (1 - veil) * (20 + 8 * (5 - i)).dp.toPx() }.press(label = x.second) { open = false; now(x.first, i == 4) }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Box(Modifier.size(46.dp).dropShadow(CircleShape, Shadow(8.dp, Color.Black.copy(alpha = 0.25f), offset = DpOffset(0.dp, 4.dp))).clip(CircleShape).background(if (lit) l.primary else l.surface), Alignment.Center) { Icon(x.third, 20, if (lit) l.onPrimary else l.primary) }; T(x.second, body(14, Semi), Modifier.clip(Corner.control).background(l.surface).padding(horizontal = 12.dp, vertical = 5.dp), 1) } }
        Box(Modifier.graphicsLayer { alpha = 1 - 0.62f * away; scaleX = 1 - 0.12f * away; scaleY = scaleX }.size(58.dp).dropShadow(CircleShape, Shadow(14.dp, Color.Black.copy(alpha = 0.35f), offset = DpOffset(0.dp, 8.dp))).clip(CircleShape).background(l.primary).semantics { contentDescription = "إضافة إلى الدفتر".tr; role = Role.Button; onClick { open = !open; true } }
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown().consume(); try { val up = withTimeout(350) { waitForUpOrCancellation() }; if (up != null) { host.tick(); open = !open } } catch (_: PointerEventTimeoutCancellationException) { host.tick("ok"); open = false; now(cur, false); waitForUpOrCancellation() } } }, Alignment.Center) { Icon(Ic.Plus, 26, l.onPrimary, Modifier.graphicsLayer { rotationZ = turn }) } } }
/** down the list the + steps back, up it comes again */
class Steps : NestedScrollConnection { var dim by mutableStateOf(false); override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset { if (consumed.y < -4) dim = true else if (consumed.y > 4 || available.y > 0) dim = false; return Offset.Zero } }

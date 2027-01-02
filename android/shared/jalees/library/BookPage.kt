package jalees.library

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import jalees.base.*
import jalees.data.*
import jalees.ui.*

/** What a book's page asks for. */
class BookActs(val back: String, val close: () -> kotlin.Unit, val read: (Book) -> kotlin.Unit, val edit: (Book) -> kotlin.Unit, val note: (Book, NoteKind?) -> kotlin.Unit, val open: (Book, NoteKind, Note) -> kotlin.Unit,
               val summary: (Book) -> kotlin.Unit, val notebook: (Book) -> kotlin.Unit, val session: (Session) -> kotlin.Unit)

val langs = listOf("ar" to "العربية", "en" to "الإنجليزية", "fr" to "الفرنسية", "ja" to "اليابانية", "zh" to "الصينية", "ko" to "الكورية", "es" to "الإسبانية", "de" to "الألمانية", "ru" to "الروسية", "tr" to "التركية", "fa" to "الفارسية", "other" to "لغة أخرى")
fun langName(k: String) = langs.firstOrNull { it.first == k }?.second ?: ""

/** A book's page: its cover and colour, his state with it, all it can do, then its notebook, its sessions and its details, one at a time. */
@Composable fun BookPage(id: String, act: BookActs, scroll: ScrollState = rememberScrollState(), coverSeen: Float = 1f) {
    val b = Library.state.book(id) ?: return; val l = L; val end = 118.dp + LocalInsets.current.bottom
    BoxWithConstraints(Modifier.fillMaxSize().background(l.bg)) {
        val wide = maxWidth
        if (wide >= 760.dp) Row {
            // a tablet: the book itself on one side, its parts on the wider one, each scrolling on its own
            Column(Modifier.width((wide * 0.4f).coerceIn(330.dp, 460.dp)).fillMaxHeight().verticalScroll(scroll).padding(bottom = end)) { Hero(b, act, coverSeen); Column(Modifier.padding(horizontal = 18.dp, vertical = 22.dp), Arrangement.spacedBy(22.dp)) { Upper(b, act); Delete(b, act) } }
            Box(Modifier.width(1.dp).fillMaxHeight().background(l.line))
            Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = 22.dp + LocalInsets.current.top, bottom = end, start = 28.dp, end = 28.dp).wrapContentWidth().widthIn(max = 760.dp), Arrangement.spacedBy(22.dp)) { Lower(b, act) }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = end)) { Hero(b, act, coverSeen); Column(Modifier.padding(horizontal = 16.dp, vertical = 22.dp), Arrangement.spacedBy(22.dp)) { Upper(b, act); Delete(b, act); Lower(b, act) } }
            // the strip under the clock once the page has gone up under it
            val up = with(androidx.compose.ui.platform.LocalDensity.current) { 160.dp.roundToPx() }; jalees.app.ClockInk.Over { scroll.value <= up }
            if (scroll.value > up) Box(Modifier.fillMaxWidth().height(LocalInsets.current.top).background(l.bg))
        }
    }
}

@Composable fun Hero(b: Book, act: BookActs, seen: Float, more: List<String> = emptyList(), widest: androidx.compose.ui.unit.Dp = 1200.dp) {
    val white = Color.White; val soft = picture(b.cover, soft = true)
    Box(Modifier.fillMaxWidth().clipToBounds().background(b.tint)) {
        if (soft != null) Image(soft, null, Modifier.matchParentSize().alpha(0.75f), contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.25f), Color.Black.copy(alpha = 0.5f)))))
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp + LocalInsets.current.top, bottom = 22.dp), Arrangement.spacedBy(14.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Row(Modifier.press(label = "رجوع", run = act.close).heightIn(min = 32.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Icon(backward, 18, white); T(act.back, body(15, Medium, white), lines = 1) }; jalees.reading.SessionChip() }
            Row(Modifier.align(Alignment.CenterHorizontally).widthIn(max = widest).fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                    Plain(b.title, display(26, Bold, white), line = 1.3f)
                    val by = listOfNotNull(b.author.takeIf { it.isNotEmpty() }?.let { "بقلم ".tr + it }, b.translator.takeIf { b.translated && it.isNotEmpty() }?.let { "ترجمة ".tr + it }, b.narrator.takeIf { b.isAudio && it.isNotEmpty() }?.let { "بصوت ".tr + it }).joinToString(" · ")
                    if (by.isNotEmpty()) Plain(by, body(14.5, color = white.copy(alpha = 0.85f)), line = 1.5f)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        HeroChip(b.format.label, when (b.format) { Format.Physical -> Ic.Book; Format.Ebook -> Ic.Tablet; Format.Audio -> Ic.Headphones; Format.Web -> Ic.Globe })
                        if (b.series) HeroChip(Words.cnt(b.volumes.size, Words.vols)); HeroChip(langName(b.lang).tr + if (b.translated) " · " + "مترجم من ${langName(b.origLang)}".tr else ""); if (more.isEmpty()) b.genres.firstOrNull()?.let { HeroChip(it) } else for (x in more) HeroChip(x)
                    }
                }
                val h = 116.dp / b.coverAspect.toFloat()
                Box(Modifier.alpha(seen).heroSpot(b.id).press(label = "تعديل الكتاب") { act.edit(b) }.dropShadow(RoundedCornerShape(6.dp), Shadow(18.dp, Color.Black.copy(alpha = 0.5f), offset = DpOffset(0.dp, 12.dp)))) { Cover(b, h, radius = 6.dp, marks = false) }
            }
        }
    }
}
@Composable private fun HeroChip(s: String, i: ImageVector? = null) = Row(Modifier.clip(Corner.pill).background(Color.White.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 2.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { i?.let { Icon(it, 13, Color.White) }; T(s, body(12.5, color = Color.White), lines = 1) }

@Composable private fun Upper(b: Book, act: BookActs) {
    val st = Library.state; val l = L
    Column(Modifier.card().animateContentSize(), Arrangement.spacedBy(14.dp)) {
        Seg(listOf("want" to "أريد", "reading" to if (b.isAudio) "أستمع له" else "أقرأه", "paused" to "وقفت", "done" to "أنهيته", "dnf" to "تركته"), b.status.key) { host.tick(); Progress.status(b.id, Status.of(it)) }
        if (b.status == Status.Done || b.status == Status.Dnf) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { T("تقييمك", body(14.5, color = l.ink2), Modifier.weight(1f)); Stars(b.rating) { r -> Library.changeBook(b.id) { it.edit("rating" to r) } } }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row { T(b.posLabel, body(14, Medium, l.ink2), Modifier.weight(1f), 1); b.pct?.let { Plain(Words.pct(it), body(14, Medium, l.ink2), lines = 1) } }
            b.pct?.let { Bar(it) }
            val m = st.estRemain(b); if (b.status == Status.Reading && !b.isNovel && m != null && m >= 5 && st.speed(st.sessionsOf(b.id), b.unit) != null) T("باقي {} بسرعتك".put(Words.fmtMin(m)), body(13, color = l.ink2))
        }
        if (b.series) Volumes(b)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { JButton(st.readLabel(b), Modifier.weight(1f), primary = true, icon = if (b.status == Status.Done) Ic.Refresh else null) { act.read(b) }; if (b.status != Status.Done && !b.isNovel) JButton("تحديث التقدم", Modifier.weight(0.8f)) { Over.sheet { ProgressSheet(b.id, it) } } }
        if (b.status == Status.Reading) Goal(b, st)
    }
    Row(Modifier.fillMaxWidth()) { Tile(Ic.Pencil, "تعديل الكتاب") { act.edit(b) }; Tile(Ic.PencilLine, "أضف للدفتر") { act.note(b, null) }; Tile(Ic.File, "ملخص الكتاب") { act.summary(b) }; if (jalees.social.canRecommend(b)) Tile(Ic.Send, "رشّحه لصديق") { jalees.social.recommend(b) } else Spacer(Modifier.weight(1f)) }
    ListsRow(b); if (b.status == Status.Done || b.review.isNotEmpty() || b.moods.isNotEmpty()) Review(b)
}
@Composable fun RowScope.Tile(i: ImageVector, title: String, danger: Boolean = false, on: Boolean = false, run: () -> kotlin.Unit) = Column(Modifier.weight(1f).press(label = title, run = run).padding(horizontal = 2.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
    val l = L; val c = if (danger) l.danger else l.primary
    Box(Modifier.size(48.dp).clip(CircleShape).background(if (on) l.primary else if (danger) l.danger.copy(alpha = 0.1f) else l.surface).border(1.dp, if (danger) l.danger.copy(alpha = 0.45f) else if (on) l.primary else l.line, CircleShape), Alignment.Center) { Icon(i, 21, if (on) l.onPrimary else c) }
    T(title, body(12, Medium, if (danger) l.danger else l.ink), lines = 2, align = TextAlign.Center, line = 1.35f)
}
@Composable fun Bar(p: Double, m: Modifier = Modifier) { val l = L; Box(m.fillMaxWidth().height(6.dp).clip(Corner.pill).background(l.surface2)) { Box(Modifier.fillMaxWidth(p.toFloat().coerceIn(0f, 1f)).fillMaxHeight().clip(Corner.pill).background(l.primary)) } }
/** Five stars, by halves: a press gives that many, the same star again half of it, once more none. */
@Composable fun Stars(r: Double, size: Int = 26, set: ((Double) -> kotlin.Unit)?) = Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) { val l = L; for (i in 1..5) { val full = r >= i; val half = !full && r >= i - 0.5; val st = body(size, color = if (full) l.star else l.ink2.copy(alpha = 0.5f))
    Box(if (set == null) Modifier else Modifier.press(label = "$i") { host.tick(); set(if (r == i.toDouble()) i - 0.5 else if (r == i - 0.5) 0.0 else i.toDouble()) }) { Plain(if (full) "★" else "☆", st, lines = 1)
        // the near half of it filled (the right one in Arabic)
        if (half) Plain("★", st.copy(color = l.star), Modifier.drawWithContent { val rtl = layoutDirection == androidx.compose.ui.unit.LayoutDirection.Rtl; clipRect(if (rtl) this.size.width / 2 else 0f, 0f, if (rtl) this.size.width else this.size.width / 2) { this@drawWithContent.drawContent() } }, 1) } } }

@Composable private fun Volumes(b: Book) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { b.volumes.forEachIndexed { i, v ->
    val l = L; val past = i < b.vi || b.status == Status.Done; val now = i == b.vi && b.status != Status.Done; val rev = b.raw.obj("volReviews").optObj(v.id)
    Column(Modifier.press(past) { Finish.open(b.id, v.id, false) }.fillMaxWidth().clip(Corner.control).background(l.surface).border(1.dp, if (now) l.primary else l.line, Corner.control).padding(12.dp), Arrangement.spacedBy(6.dp)) {
        Row { Plain("المجلد ${i + 1}".tr + if (v.title.isEmpty()) "" else " · " + v.title, body(14.5, if (now) Semi else Regular, if (now) l.primary else l.ink), Modifier.weight(1f), 1)
            T(if (past) (rev?.num("rating") ?: 0.0).let { if (it > 0) Words.stars(it) else "أنهيته" } else if (now) b.uv(b.pos) + " / " + (v.total?.let(b::uv) ?: "؟") else v.total?.let { if (b.unit.time) Words.fmtMin(it) else Words.cnt(it, b.unit.forms) } ?: "؟", body(13, color = l.ink2), lines = 1) }
        if (now) v.total?.let { Bar(b.pos / it) }; rev?.str("review")?.takeIf { it.isNotEmpty() }?.let { Plain(it, quote(15, color = l.ink2), lines = 2) } ?: if (past) Hint("اضغط لتكتب مراجعة المجلد") else kotlin.Unit
    } } }

@Composable fun Goal(b: Book, st: AppState) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    st.estFinish(b)?.let { Pill(Ic.Flag, if (b.format == Format.Web) "بهذا المعدل تنهيها تقريبًا" else "بهذا المعدل تنهيه تقريبًا", Words.date(it)) }
    val t = Words.fromIso(b.target)
    if (t != null) { val days = Math.ceil((t - now()) / DAY); val r = st.remainUnits(b)
        Box(Modifier.press { Over.sheet { TargetSheet(b.id, it) } }) { Pill(Ic.Flag, "هدفك تنهيه قبل ".tr + Words.date(t), if (days <= 0) "انتهى الموعد" else if (b.unit.time && r != null) "تحتاج " + Words.fmtMin(r / days / (if (b.speed > 0) b.speed else 1.0)) + " استماع يوميًا" else if (r != null) "تحتاج " + Words.cnt(Math.ceil(r / days), b.unit.forms) + " يوميًا" else Words.cnt(days, Words.days) + " باقية") } }
    else Row(Modifier.press { Over.sheet { TargetSheet(b.id, it) } }.padding(vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Icon(Ic.Flag, 17); T(if (b.format == Format.Web) "حدد موعد تبي تنهيها قبله" else "حدد موعد تبي تنهيه قبله", body(14.5)) }
}
@Composable private fun Pill(i: ImageVector, a: String, v: String) { val l = L; Row(Modifier.fillMaxWidth().clip(Corner.control).border(1.dp, l.line, Corner.control).heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Icon(i, 17, l.primary); T(a, body(13.5), Modifier.weight(1f), 2); T(v, body(13.5, Semi), lines = 1) } }

@Composable private fun Delete(b: Book, act: BookActs) = Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { jalees.social.SocialRow(b); JButton("حذف الكتاب", Modifier.fillMaxWidth(), danger = true, icon = Ic.Trash) { Over.ask("حذف الكتاب؟", "ينحذف مع جلساته وكل ما في دفتره. تقدر تتراجع خلال ثواني.", "حذف") { act.close(); Progress.remove(b) } } }

@Composable fun Head2(s: String, count: Int = 0, add: (() -> kotlin.Unit)? = null) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { T(s, display(20)); if (count > 0) Plain("$count", body(14, color = L.ink2)); Spacer(Modifier.weight(1f)); add?.let { RoundButton(Ic.Plus, "أضف", size = 34, icon = 18, run = it) } }

@Composable private fun Lower(b: Book, act: BookActs) {
    var part by remember(b.id) { mutableStateOf(if (b.isAudio) "sessions" else "notes") }
    val parts = listOf("notes" to "دفتري", "sessions" to "الجلسات", "details" to "التفاصيل").let { if (b.isAudio) listOf(it[1], it[0], it[2]) else it }
    Seg(parts, part) { part = it }
    when (part) { "sessions" -> Sessions(b, act); "details" -> Details(b); else -> Notes(b, act) }
}

@Composable private fun Notes(b: Book, act: BookActs) {
    val l = L
    NotebookRow(b) { act.notebook(b) }
    for ((k, t, n, none) in listOf(Four(NoteKind.Quote, "الاقتباسات", 2, "ما فيه اقتباسات بعد."), Four(NoteKind.Thought, "الأفكار", 2, "سجّل الأفكار اللي يلهمك فيها النص."), Four(NoteKind.Info, "المعلومات", 2, "معلومة تبي ترجع لها: عن عالمه، نظامه، تاريخه."),
        Four(NoteKind.Char, "الشخصيات", 4, "أضف الشخصيات عشان تتذكر الكتاب أكثر."), Four(NoteKind.Word, "الكلمات", 2, "أضف الكلمات الجديدة اللي تمر عليك."))) {
        val items = b.items(k).sortedByDescending { it.at }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Head2(t, items.size) { act.note(b, k) }
            if (items.isEmpty()) T(none, body(14, color = l.ink2))
            for (x in items.take(n)) NoteLine(b, k, x) { act.open(b, k, x) }
            if (items.size > n) T("عرض الكل", body(14.5, Medium, l.primary), Modifier.press { act.notebook(b) }.padding(vertical = 4.dp))
        }
    }
}
/** the way to the book's own notebook */
@Composable fun NotebookRow(b: Book, run: () -> kotlin.Unit) { val l = L
    Row(Modifier.press { run() }.card(14.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { Icon(Ic.Notebook, 22, l.primary); Column(Modifier.weight(1f)) { T(if (b.isNovel && b.novel?.isEpub != true) "دفتر الرواية" else "دفتر الكتاب", body(15.5, Semi)); T("مقاطعه حسب الفصول، شخصياته وخريطة علاقاتها، كلماته ومراجعتها", body(12.5, color = l.ink2), line = 1.45f) }; Icon(onward, 17, l.ink2) } }
private data class Four(val k: NoteKind, val t: String, val n: Int, val none: String)

/** Where a note is from: «ص 40», «الفصل 3», and its day. */
fun noteFoot(b: Book, x: Note) = listOfNotNull(x.nv?.str("label")?.takeIf { it.isNotEmpty() }, x.loc?.takeIf { it > 0 && x.nv == null }?.let { (if (b.series) "م${x.vol + 1} · " else "") + b.unit.abbr + " " + b.uv(it) }, Words.date(x.at).takeIf { it.isNotEmpty() }).joinToString(" · ")

@Composable fun NoteLine(b: Book, k: NoteKind, x: Note, run: () -> kotlin.Unit) {
    val l = L
    Column(Modifier.fillMaxWidth().press(run = run), Arrangement.spacedBy(3.dp)) {
        when (k) {
            NoteKind.Quote -> Plain("«${x.text}»", quote(18), lines = 4); NoteKind.Word -> { Plain(x.word, body(16, Semi)); if (x.meaning.isNotEmpty()) Plain(x.meaning, body(14.5, color = l.ink2), lines = 2) }
            NoteKind.Char -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { val p = Person(x.raw); Face(p, 40); Column { Plain(p.name, body(15.5, Semi), lines = 1); if (p.alias.isNotEmpty()) Plain(p.alias, body(13, color = l.ink2), lines = 1) } }
            else -> Plain(x.text, quote(17), lines = 4)
        }
        if (k != NoteKind.Char) noteFoot(b, x).takeIf { it.isNotEmpty() }?.let { Plain(it, body(12.5, color = l.ink2), lines = 1) }
        Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(1.dp).background(l.line))
    }
}
/** A character's face: their picture, or the first letter of the name on their own colour. */
@Composable fun Face(p: Person, size: Int, ring: Boolean = p.role == "main") {
    val img = picture(p.photo); val h = p.name.codePoints().toArray().fold(0) { a, c -> (a * 31 + c) and 0x7fffffff } % 360
    Box(Modifier.size(size.dp).then(if (ring) Modifier.border(2.dp, L.primary, CircleShape).padding(3.dp) else Modifier).clip(CircleShape).background(Brush.verticalGradient(listOf(Color.hsv(h.toFloat(), 0.42f, 0.55f), Color.hsv(h.toFloat(), 0.5f, 0.38f)))), Alignment.Center) {
        if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Plain(p.name.trim().take(1).ifEmpty { "؟" }, display(size * 0.42f / L.scale, Bold, Color.White), lines = 1)
    }
}

@Composable private fun Sessions(b: Book, act: BookActs) {
    val l = L; val ss = Library.state.sessionsOf(b.id).sortedByDescending { it.start }; var all by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Head2("الجلسات", ss.size); if (ss.isEmpty()) T("ما فيه جلسات بعد.", body(14, color = l.ink2))
        if (ss.isNotEmpty()) Group { val shown = if (all) ss else ss.take(3); shown.forEachIndexed { i, s -> Cell(last = i == shown.size - 1, m = Modifier.pressRow { act.session(s) }) { RowTitle(Words.date(s.start), Words.cnt(s.units, (Measure.entries.firstOrNull { it.key == s.unit } ?: Measure.Page).forms), Modifier.weight(1f)); Plain(Words.fmtMin(s.minutes), body(15, Semi, l.primary)) } } }
        if (ss.size > 3) T(if (all) "أقل" else "عرض الكل", body(14.5, Medium, l.primary), Modifier.press { all = !all }.padding(vertical = 4.dp))
    }
    if (b.history.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Head2("سجل القراءات"); T("قرأته " + Words.cnt(b.history.size + if (b.status == Status.Done) 1 else 0, Words.times), body(13.5, color = l.ink2))
        for (h in b.history) { val n = h.int("n"); var open by remember(b.id, n) { mutableStateOf(false) }
            Column(Modifier.press { open = !open }.card(12.dp), Arrangement.spacedBy(6.dp)) {
                Row { T("القراءة $n", body(15, Semi), Modifier.weight(1f)); if (h.num("rating") > 0) Plain(Words.stars(h.num("rating")), body(14, color = l.star)) }
                Plain(span(h.optNum("start"), h.optNum("finish")), body(13, color = l.ink2)); Moods(h.strs("moods"), ""); h.str("review").takeIf { it.isNotEmpty() }?.let { Plain(it, quote(16), lines = if (open) Int.MAX_VALUE else 2) }
                if (open) Drop("حذف هذه القراءة") { Over.sheet { ReadDelSheet(b.id, n, it) } } } }
        Column(Modifier.card(12.dp), Arrangement.spacedBy(6.dp)) { T("القراءة ${b.readNo}".tr + if (b.status != Status.Done) " (الحالية)".tr else "", body(15, Semi)); Plain(span(b.start, b.finish), body(13, color = l.ink2))
            Drop(if (b.status == Status.Done) "حذف هذه القراءة" else "إلغاء هذه القراءة والرجوع للقراءة ${Words.ord(maxOf(1, b.readNo - 1))}") { Over.sheet { ReadDelSheet(b.id, b.readNo, it) } } }
    }
}
@Composable private fun Drop(s: String, run: () -> kotlin.Unit) = Row(Modifier.press(run = run).heightIn(min = 32.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(Ic.Trash, 15, L.danger); T(s, body(13.5, color = L.danger)) }
@Composable private fun Moods(l: List<String>, pace: String) { val p = mapOf("slow" to "بطيء", "mid" to "متوسط", "fast" to "سريع")[pace]; if (l.isNotEmpty() || p != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (m in l) Meta(m); if (p != null) Meta("الإيقاع: ".tr + p.tr) } }
@Composable fun Meta(s: String) = T(s, body(13, color = L.ink2), Modifier.clip(Corner.pill).background(L.surface2).padding(horizontal = 12.dp, vertical = 4.dp), 1)
/** «مراجعتك»: his stars, its moods and pace, his words. */
@Composable fun Review(b: Book) = Column(Modifier.card(), Arrangement.spacedBy(10.dp)) { val l = L
    Row(verticalAlignment = Alignment.CenterVertically) { T("مراجعتك".tr + if (b.readNo > 1) " · " + "القراءة ${b.readNo}".tr else "", display(18), Modifier.weight(1f)); Row(Modifier.press { Finish.open(b.id, null, false) }.heightIn(min = 32.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Icon(Ic.Pencil, 14, l.primary); T(if (b.review.isEmpty()) "اكتبها" else "تعديل", body(14, color = l.primary)) } }
    if (b.rating > 0) Plain(Words.stars(b.rating), body(16, color = l.star)); Moods(b.moods, b.pace)
    if (b.review.isEmpty()) T("ما كتبت مراجعة لهذا الكتاب بعد.", body(14, color = l.ink2)) else Spoiler(b.raw.bool("reviewSpoiler")) { Plain(b.review, quote(18)) }
}
/** the lists it is in, and the button that changes them */
@Composable fun ListsRow(b: Book) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { val l = L
    for (c in b.cols) Plain(Lists.label(c), body(13.5), Modifier.clip(Corner.pill).background(l.surface2).padding(horizontal = 12.dp, vertical = 6.dp), 1)
    Row(Modifier.press { Over.sheet { ListsSheet(b.id, it) } }.clip(Corner.pill).border(1.dp, l.line, Corner.pill).padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(if (b.cols.isEmpty()) Ic.Plus else Ic.Stack, 15); T(if (b.cols.isEmpty()) "أضف لقائمة" else "القوائم", body(13.5, Medium), lines = 1) } }
private fun span(s: Double?, f: Double?): String { var t = s?.let { "بدأتها ".tr + Words.date(it) } ?: ""; if (f != null) { t += (if (t.isEmpty()) "" else " ← ") + Words.date(f); if (s != null) t += " · " + Words.cnt(maxOf(1.0, (f - s) / DAY), Words.days) }; return t }

@Composable private fun Details(b: Book) {
    val l = L; val st = Library.state; val ss = st.sessionsOf(b.id, b.readNo); val min = ss.sumOf { it.minutes }
    Row(Modifier.card(0.dp).height(IntrinsicSize.Min)) {
        for ((i, x) in listOf((if (min > 0) Words.fmtMin(min) else "—") to b.verbs.time, "${ss.size}" to if (Words.few(ss.size)) "جلسات" else "جلسة", if (b.unit.time) "×" + Json.num(b.speed) to "السرعة" else (st.speedFor(b)?.let(Words::n0) ?: "—") to b.unit.pl + " في الساعة", (if (b.status == Status.Done) "—" else st.estRemain(b)?.let(Words::fmtMin) ?: "—") to if (b.unit.time) "المتبقي من المدة" else "المتبقي بسرعتك").withIndex()) {
            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(l.line))
            Column(Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 12.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) { T(x.first, display(18), lines = 1, align = TextAlign.Center, min = 10.sp); T(x.second, body(11.5, color = l.ink2), lines = 2, align = TextAlign.Center, line = 1.3f) }
        }
    }
    val rows = buildList {
        if (b.unit.time) add("مدة الكتاب" to Words.fmtMin(b.sumTotal)); b.start?.let { add("بدأت" to Words.date(it, true)) }; b.finish?.let { add("أنهيت" to Words.date(it, true)) }
        val s = b.start; val f = b.finish; if (s != null && f != null) add("المدة" to Words.cnt(maxOf(1.0, (f - s) / DAY), Words.days))
        add("اللغة" to langName(b.lang).tr + if (b.translated) " (مترجم من ${langName(b.origLang)})".tr else " (لغته الأصلية)".tr)
        val p = b.purchase
        if (b.format == Format.Physical) { if (p.bool("gift")) add("هدية" to p.str("giftFrom").let { if (it.isEmpty()) "نعم".tr else "من ".tr + it }) else { if (p.str("where").isNotEmpty()) add("اشتريته من" to p.str("where")); if (p.str("price").isNotEmpty()) add("السعر" to p.str("price") + " ر.س"); if (p.str("date").isNotEmpty()) add("تاريخ الشراء" to (Words.fromIso(p.str("date"))?.let { Words.date(it, true) } ?: p.str("date"))) } }
        else if (b.platform.isNotEmpty()) add("المنصة" to b.platform)
        if (b.isbn.isNotEmpty()) add("ISBN" to b.isbn); add("أضفته" to Words.date(b.added, true)); add("يُحسب بـ" to (when (b.structure) { "chapters" -> "فصول"; "sections" -> "أقسام"; else -> "مجلد" }).tr + " · " + b.unit.plu)
    }
    Group { rows.forEachIndexed { i, (k, v) -> Cell(last = i == rows.size - 1) { T(k, body(14.5, color = l.ink2)); Spacer(Modifier.weight(1f)); Plain(v, body(14.5, Medium)) } } }
    if (b.genres.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (g in b.genres) Meta(g) }
    if (b.format == Format.Physical) Loan(b)
}
/** whom it is with, or whose it is */
@Composable private fun Loan(b: Book) = Column(Modifier.card(), Arrangement.spacedBy(8.dp)) { val o = b.loan; fun put(k: String, v: Any?) = Library.changeBook(b.id) { it.edit("loan" to it.loan.with(k to v)) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Ic.Hand, 19); T("الإعارة", display(17)) }
    SwitchRow("أعرته لأحد", o.bool("lent")) { put("lent", it) }; if (o.bool("lent")) { Box1("لمن", o.str("lentTo")) { put("lentTo", it) }; DayRow("متى أعرته", Words.fromIso(o.str("lentDate")), none = true, max = now()) { put("lentDate", it?.let(Words::dkey) ?: "") } }
    SwitchRow("استعرته من أحد", o.bool("borrowed")) { put("borrowed", it) }; if (o.bool("borrowed")) { Box1("من", o.str("borrowedFrom")) { put("borrowedFrom", it) }; DayRow("متى استعرته", Words.fromIso(o.str("borrowedDate")), none = true, max = now()) { put("borrowedDate", it?.let(Words::dkey) ?: "") } }
}

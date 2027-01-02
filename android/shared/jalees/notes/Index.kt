package jalees.notes

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.vector.ImageVector
import jalees.base.*
import jalees.data.*
import jalees.novels.Chapter
import jalees.ui.*
import kotlinx.coroutines.*
import java.io.File
import java.text.Collator
import java.util.Locale
import kotlin.math.pow

// دفتري: everything kept from every book in one index, built once per change of the library and away from the screen (NotebookModel.swift). Every notebook page reads it.

enum class Kept(val key: String, val icon: ImageVector, val plural: String, private val ar: List<String>, private val en: List<String>) {
    Quote("quote", Ic.Quote, "اقتباسات", listOf("اقتباس واحد", "اقتباسان", "اقتباسات", "اقتباسًا"), listOf("quote", "quotes")), Mark("mark", Ic.Highlight, "تظليلات", listOf("تظليل واحد", "تظليلان", "تظليلات", "تظليلًا"), listOf("highlight", "highlights")),
    Thought("thought", Ic.Bulb, "أفكار", listOf("فكرة واحدة", "فكرتان", "أفكار", "فكرة"), listOf("thought", "thoughts")), Info("info", Ic.Info, "معلومات", listOf("معلومة واحدة", "معلومتان", "معلومات", "معلومة"), listOf("piece of information", "pieces of information")),
    Word("word", Ic.Word, "كلمات", listOf("كلمة واحدة", "كلمتان", "كلمات", "كلمة"), listOf("word", "words")), Char("char", Ic.People, "شخصيات", listOf("شخصية واحدة", "شخصيتان", "شخصيات", "شخصية"), listOf("character", "characters")), Bmark("bmark", Ic.Bookmark, "وقفات", listOf("وقفة واحدة", "وقفتان", "وقفات", "وقفة"), listOf("bookmark", "bookmarks"));
    val note get() = NoteKind.entries.firstOrNull { it.key == key }
    val label get() = when (this) { Mark -> "تظليل"; Bmark -> "وقفة"; else -> note!!.label }
    val listKey get() = when (this) { Mark -> "marks"; Bmark -> "bmarks"; else -> note!!.listKey }
    fun count(n: Int) = if (Lang.english) "$n ${en[if (n == 1) 0 else 1]}" else Words.cnt(n, ar)
    /** what reading keeps from the text */
    val passage get() = this == Quote || this == Mark || this == Thought || this == Info
    companion object { fun of(k: String) = entries.firstOrNull { it.key == k } }
}

/** One thing kept from a book, the same wherever it is shown. [sub]: a quote's speaker, a thought's passage, a word's meaning, a character's alias; [alt]: a word's translation, a piece of information's kind; [note]: his words on it, a word's sentence, a character's description. */
data class Entry(val kind: Kept, val book: String, val raw: String, val text: String = "", val sub: String = "", val alt: String = "", val note: String = "", val color: String? = null, val underline: Boolean = false, val fav: Boolean = false, val spoiler: Boolean = false, val img: String? = null, val at: Double = 0.0,
    /** in a novel or an EPUB: the chapter's id (0: no place in the text), the paragraph, the letter; [place] in words; [num]: the chapter's (page's) number */
    val ch: Int = 0, val p: Int = 0, val s: Int = 0, val place: String = "", val num: Double? = null, val tags: List<String> = emptyList(), val mark: String? = null, val role: String = "",
    /** a word's review: 0 new, 1 learning, 2 known */
    val stage: Int = 0, val due: Boolean = false, /** everything searchable about it */ val hay: String = "", /** a second entry of the book with the same id (an old import) */ val dup: Int = 0) {
    val id get() = "$book/${kind.key}/$raw" + if (dup > 0) "#$dup" else ""
}
class BookNotes(val id: String, val counts: Map<Kept, Int>, /** bookmarks aside */ val total: Int, val last: Double) { fun n(k: Kept) = counts[k] ?: 0 }
class WordStats(val fresh: Int, val learning: Int, val known: Int, val due: Int) { val total get() = fresh + learning + known }
/** a chapter (or a day) of a book's journal; [ch]: the chapter's id, to open it */
class JournalPart(val id: String, val title: String, val ch: Int) { val rows = ArrayList<Entry>() }
/** a novel's chapters as the journal needs them: id → place, id → its line, number → id */
class ChapterMap(l: List<Chapter> = emptyList()) { val order = HashMap<Int, Int>(); val lines = HashMap<Int, String>(); private val num = HashMap<String, Int>()
    init { l.forEachIndexed { i, c -> order[c.id] = i; lines[c.id] = c.line; if (c.numbered) num.putIfAbsent(c.num, c.id) } }
    fun of(v: Double?) = if (v == null || !(v >= 1 && v < 1e7)) null else num["${v.toInt()}"] }

/** [all]: bookmarks aside (a place, not a note), newest first; [byBook]: each book's with its bookmarks; [books]: the one kept from last first */
class NoteIndex(val all: List<Entry>, val byBook: Map<String, List<Entry>>, val books: List<BookNotes>, val counts: Map<Kept, Int>, tagCounts: Map<String, Int>) {
    val tags = tagCounts.entries.sortedWith(compareBy({ -it.value }, { it.key })).map { it.key }
    fun n(k: Kept) = counts[k] ?: 0
    fun of(book: String) = byBook[book] ?: emptyList()
    fun words(book: String? = null): WordStats { val l = (if (book == null) all else of(book)).filter { it.kind == Kept.Word }; return WordStats(l.count { it.stage == 0 }, l.count { it.stage == 1 }, l.count { it.stage == 2 }, l.count { it.due }) }

    /** a few passages to read again today: the same all day, others tomorrow; favourites, ones with his words, and older ones more often */
    fun today(n: Int = 6, shuffle: Int = 0, now: Double = now()): List<Entry> { val day = Words.dkey(now) + "|$shuffle"
        return all.filter { it.kind.passage && !it.spoiler && (it.text.isNotEmpty() || it.img != null) }.map { e -> val w = 1.0 + (if (e.fav) 3 else 0) + (if (e.note.isNotEmpty()) 1 else 0) + if (now - e.at > 30 * 86_400_000.0) 1 else 0; unit(e.id + "|" + day).pow(1 / w) to e }.sortedByDescending { it.first }.take(n).map { it.second } }

    companion object {
        /** a number in (0, 1) that a text always gives (FNV-1a) */
        fun unit(s: String): Double { var h = 0xcbf29ce484222325uL; for (c in s.toByteArray()) h = (h xor (c.toInt() and 0xff).toULong()) * 0x100000001b3uL; return ((h % 1_000_003uL).toDouble() + 1) / 1_000_004 }
        private val digits = Regex("[0-9]+")
        /** «الفصل 37: …» → 37 */
        fun number(s: String) = digits.find(s)?.value?.toDoubleOrNull()
        fun place(b: Book, x: JObj): String { val loc = x.optNum("loc")?.takeIf { it > 0 } ?: return ""; return (if (b.series) "م${x.int("vol") + 1}".tr + " · " else "") + if (b.unit.time) Words.hm(loc) else b.unit.abbr + " " + Words.n0(loc) }

        fun build(st: AppState, now: Double = now()): NoteIndex { val all = ArrayList<Entry>(); val by = HashMap<String, List<Entry>>(); val books = ArrayList<BookNotes>(); val counts = HashMap<Kept, Int>(); val tags = HashMap<String, Int>()
            for (b in st.books) { val l = entries(b, now); if (l.isEmpty()) continue; by[b.id] = l; val own = l.filter { it.kind != Kept.Bmark }; if (own.isNotEmpty()) books.add(BookNotes(b.id, l.groupingBy { it.kind }.eachCount(), own.size, own.maxOf { it.at })); for (e in own) { counts.merge(e.kind, 1, Int::plus); for (t in e.tags) tags.merge(t, 1, Int::plus); all.add(e) } }
            return NoteIndex(all.sortedByDescending { it.at }, by, books.sortedByDescending { it.last }, counts, tags) }

        /** One book's notebook: its plain highlights, quotes, thoughts, information and words (each with its highlight's colour and place), characters, bookmarks. */
        fun entries(b: Book, now: Double): List<Entry> { val out = ArrayList<Entry>(); val marks = b.marks; val lists = NoteKind.entries.filter { it != NoteKind.Char }.map { it to b.raw.objs(it.listKey) }; val ids = lists.flatMapTo(HashSet()) { (_, l) -> l.map { it.str("id") } }; val markOf = marks.filter { it.str("item").isNotEmpty() }.associateBy { it.str("item") }; val chars = b.raw.objs("chars"); val names = chars.associate { it.str("id") to it.str("name") }; val novel = b.novel != null
            fun hay(e: Entry): Entry { return e.copy(hay = Words.norm(listOf(e.text, e.sub, e.alt, e.note, e.place, e.tags.joinToString(" "), b.title).joinToString(" "))) }
            // a highlight that is an entry's place is shown as that entry
            for (m in marks) { val item = m.str("item"); if (item.isNotEmpty() && item in ids) continue; val place = m.str("chLabel"); out.add(hay(Entry(Kept.Mark, b.id, m.str("id"), m.str("text"), note = m.str("note"), color = m.str("color", "yellow"), underline = m.str("style") == "ul", at = m.num("at"), ch = m.int("ch"), p = m.int("p"), s = m.int("s"), place = place, num = number(place), tags = m.strs("tags"), mark = m.str("id")))) }
            for ((k, l) in lists) for (r in l) { val id = r.str("id"); val lm = markOf[id]; var e = Entry(Kept.of(k.key)!!, b.id, id, spoiler = r.bool("spoiler"), at = r.num("at"), tags = r.strs("tags"))
                e = when (k) {
                    NoteKind.Quote -> e.copy(text = r.str("text"), sub = r.str("speakerId").let { if (it == "__o") r.str("speakerName") else names[it] ?: "" }, fav = r.bool("fav"), img = r.optStr("img")?.takeIf { it.isNotEmpty() }, note = r.str("note").ifEmpty { lm?.str("note") ?: "" })
                    NoteKind.Thought -> e.copy(text = r.str("text"), sub = r.str("passage"), note = lm?.str("note") ?: "")
                    NoteKind.Info -> InfoType.of(r.str("type")).let { e.copy(text = r.str("text"), sub = r.str("passage"), alt = it.label, color = it.chosen().key) }
                    else -> r.optObj("srs").let { srs -> e.copy(text = r.str("word"), sub = r.str("meaning"), alt = r.str("tr"), note = r.str("ex"), due = srs == null || srs.num("due") <= now, stage = if (srs == null) 0 else if (srs.num("ivl") >= 21) 2 else 1) }
                }
                if (lm != null) e = e.copy(color = lm.str("color", "yellow"), underline = lm.str("style") == "ul", mark = lm.str("id"), ch = lm.int("ch"), p = lm.int("p"), s = lm.int("s"), place = lm.str("chLabel"))
                if (e.ch == 0) r.optObj("nv")?.takeIf { it.int("ch") != 0 }?.let { nv -> e = e.copy(ch = nv.int("ch"), p = nv.int("p"), s = nv.int("s"), place = nv.str("label")) }
                if (e.place.isEmpty()) e = e.copy(place = place(b, r)); out.add(hay(e.copy(num = (if (novel) number(e.place) else null) ?: r.optNum("loc")?.takeIf { it > 0 }))) }
            for (c in chars) { val f = c.optNum("first")?.takeIf { it > 0 }; out.add(hay(Entry(Kept.Char, b.id, c.str("id"), c.str("name"), c.str("alias"), note = c.str("desc"), img = c.optStr("photo")?.takeIf { it.isNotEmpty() }, role = c.str("role"), at = c.num("at"), tags = c.strs("tags"), num = f, place = if (f == null) "" else if (b.unit.time) Words.hm(f) else if (b.unit == Measure.Chapter) "الفصل " + Words.n0(f) else b.unit.abbr + " " + Words.n0(f)))) }
            for (m in b.bmarks) { val place = m.str("chLabel"); out.add(Entry(Kept.Bmark, b.id, m.str("id"), at = m.num("at"), ch = m.int("ch"), p = m.int("p"), place = place, num = number(place))) }
            // one without an id can't be opened or deleted safely: left out; one whose id is taken gets its own
            val seen = HashMap<String, Int>(); return out.filter { it.raw.isNotEmpty() }.map { e -> val k = e.kind.key + "/" + e.raw; val n = seen[k] ?: 0; seen[k] = n + 1; if (n > 0) e.copy(dup = n) else e }.sortedByDescending { it.at } }

        /** A book's entries by chapter in its order and inside a chapter by place; or by day, newest first. */
        fun journal(l: List<Entry>, c: ChapterMap, pages: Boolean, byDay: Boolean): List<JournalPart> { val out = LinkedHashMap<String, JournalPart>(); fun put(e: Entry, key: String, title: String, ch: Int) { out.getOrPut(key) { JournalPart(key, title, ch) }.rows.add(e) }
            if (byDay) { for (e in l.sortedByDescending { it.at }) put(e, if (e.at > 0) "d" + Words.dkey(e.at) else "d-", if (e.at > 0) Words.date(e.at) else "", 0); return out.values.toList() }
            class At(val e: Entry, val key: String, val rank: Double, val title: String, val ch: Int)
            val at = l.map { e -> val id = if (e.ch in c.order) e.ch else if (e.ch == 0) c.of(e.num) else null; val n = e.num
                if (id != null) At(e, "c$id", c.order.getValue(id).toDouble(), c.lines[id] ?: e.place, id) else if (e.ch != 0) At(e, "c${e.ch}", 1e7 + (n ?: 0.0), e.place, e.ch) else if (n != null && n > 0 && n < 1e7) (if (pages) At(e, "pages", 0.0, "", 0) else At(e, "n${n.toInt()}", n, "الفصل " + Words.n0(n), 0)) else At(e, "none", 1e9, "بدون مكان في النص", 0) }
            for (x in at.sortedWith(compareBy({ it.rank }, { it.key }, { it.e.num ?: 0.0 }, { it.e.p }, { it.e.s }, { it.e.at }))) put(x.e, x.key, x.title, x.ch); return out.values.toList() }
    }
}

/** What every notebook page watches. */
object Notebook {
    private var of: AppState? = null; private var ix by mutableStateOf(NoteIndex(emptyList(), emptyMap(), emptyList(), emptyMap(), emptyMap())); private val made = mutableIntStateOf(0)
    /** the first at once, so the first frame has the notebook; after that a moment after each change, away from the screen */
    @Composable fun index(): NoteIndex { val st = Library.state; if (of == null || Images.eager && of !== st) { of = st; ix = NoteIndex.build(st) }
        LaunchedEffect(st) { if (of !== st) { delay(60); val n = withContext(Dispatchers.Default) { NoteIndex.build(st) }; of = st; ix = n } }; return ix }

    /** highlights waiting for the entry made from them to be saved, by the entry's id: then the two are one thing, and the highlight's words went into the entry */
    private class Wait(val book: String, val mark: String, val kind: NoteKind, val moved: Boolean); private val waiting = HashMap<String, Wait>()
    fun saved(book: String, id: String) { val w = waiting.remove(id) ?: return; if (w.book == book) Library.changeBook(book) { b -> b.edit("marks" to b.marks.map { m -> if (m.str("id") != w.mark) m else m.with("kind" to w.kind.key, "item" to id).let { if (w.moved) it.with("note" to "") else it } }) } }
    /** a highlight made a quote, a thought or a piece of information: its form, filled from it */
    fun promote(e: Entry, k: NoteKind, inReader: Boolean = false) { if (e.kind != Kept.Mark) return; val id = uid(); val note = e.note.trim(); var f = jobj("id" to id, "mark" to e.raw); if (e.ch != 0) f = f.with("nv" to jobj("ch" to e.ch, "p" to e.p, "s" to e.s, "label" to e.place)); e.num?.let { f = f.with("loc" to it) }
        f = if (k == NoteKind.Quote) f.with("text" to e.text).let { if (note.isEmpty()) it else it.with("note" to note) } else f.with("passage" to e.text).let { if (note.isEmpty()) it else it.with("text" to note) }; if (e.tags.isNotEmpty()) f = f.with("tags" to e.tags)
        waiting[id] = Wait(e.book, e.raw, k, note.isNotEmpty()); NoteForms.open(NoteRef(e.book, k, fill = f, inReader = inReader)) }

    fun fav(e: Entry) { Library.changeBook(e.book) { b -> b.edit("quotes" to b.raw.objs("quotes").map { if (it.str("id") == e.raw) it.with("fav" to !it.bool("fav")) else it }) }; host.tick() }
    fun tags(e: Entry, l: List<String>) { if (e.kind == Kept.Bmark) return; val key = e.kind.listKey; val clean = l.map { it.trim() }.filter { it.isNotEmpty() }.distinct(); Library.changeBook(e.book) { b -> b.edit(key to b.raw.objs(key).map { if (it.str("id") == e.raw) it.with("tags" to clean) else it }) } }
    /** several at once, with one undo for all of them */
    fun delete(l: List<Entry>) { if (l.isEmpty()) return; val gone = l.groupBy { it.book }.map { (b, es) -> Notes.Taken(b).also { r -> Library.changeBook(b) { x -> es.fold(x) { y, e -> Notes.take(y, e.kind.listKey, e.raw, r) } } } }; host.tick("no")
        Toasts.shared.say(if (l.size == 1) "تم حذف {}".put(l[0].kind.note?.dis?.tr ?: (if (l[0].kind == Kept.Mark) "التظليل" else "الوقفة").tr) else "تم حذف {}".put(Words.cnt(l.size, things))) { Notes.restore(gone) } }
    val things = listOf("عنصر واحد", "عنصران", "عناصر", "عنصرًا")

    /** a highlight colour's name: his, else its own */
    fun color(c: String) = Library.state.settings.raw.obj("markLabels").str(c).trim().ifEmpty { MarkColor.entries.firstOrNull { it.key == c }?.plain?.tr ?: c }
    fun plain(e: Entry): String { val b = Library.state.book(e.book); val from = b?.let { it.title + if (it.author.isEmpty()) "" else "، " + it.author } ?: ""; fun l(vararg a: String, by: String): String { return a.filter { it.isNotEmpty() }.joinToString(by) }
        return when (e.kind) { Kept.Quote, Kept.Mark -> "«${e.text}»" + (if (e.kind == Kept.Quote && e.sub.isNotEmpty()) "\n— ${e.sub}" else "") + l(from, e.place.tr, by = " · ").let { if (it.isEmpty()) "" else "\n$it" } + if (e.note.isEmpty()) "" else "\n\n${e.note}"
            Kept.Thought, Kept.Info -> l(e.text, if (e.sub.isEmpty()) "" else "«${e.sub}»", from, by = "\n\n"); Kept.Word -> l(e.text, e.alt, e.sub, by = " — "); Kept.Char -> l(e.text, e.note, by = ": "); Kept.Bmark -> l(from, e.place.tr, by = " · ") } }
    fun text(l: List<Entry>) = l.joinToString("\n\n———\n\n", transform = ::plain)
    /** each book, its passages by chapter (quotes as quotes, his notes under them), its words and its characters */
    fun markdown(l: List<Entry>): String { val o = ArrayList<String>(); for ((id, items) in l.groupBy { it.book }) { val b = Library.state.book(id); o.add("## " + (b?.title ?: "")); b?.author?.takeIf { it.isNotEmpty() }?.let { o.add("_${it}_") }; o.add(""); var last: String? = null; fun q(s: String): String { return "> " + s.replace("\n", "\n> ") }
            for (e in items.filter { it.kind.passage }.sortedWith(compareBy({ it.num ?: 1e9 }, { it.p }, { it.at }))) { val head = if (e.ch != 0) e.place.tr else ""; if (head != last) { last = head; if (head.isNotEmpty()) { o.add("### $head"); o.add("") } }
                if (e.kind == Kept.Thought || e.kind == Kept.Info) { o.add("**${(if (e.kind == Kept.Info) e.alt else e.kind.label).label}:** ${e.text}"); if (e.sub.isNotEmpty()) { o.add(""); o.add(q(e.sub)) } } else { o.add(q(e.text)); if (e.kind == Kept.Quote && e.sub.isNotEmpty()) o.add(">\n> — ${e.sub}"); if (e.note.isNotEmpty()) { o.add(""); o.add(e.note) } }
                o.add(""); o.add("_" + listOf(e.kind.label.label, if (e.kind == Kept.Mark) color(e.color ?: "yellow") else "", if (e.ch == 0) e.place.tr else "", Words.date(e.at), e.tags.joinToString(" ") { "#$it" }).filter { it.isNotEmpty() }.joinToString(" · ") + "_"); o.add("") }
            fun part(k: Kept, title: String, line: (Entry) -> String) { val w = items.filter { it.kind == k }; if (w.isNotEmpty()) { o.add("### ${title.label}"); w.forEach { o.add("- " + line(it)) }; o.add("") } }
            part(Kept.Word, "الكلمات") { w -> "**${w.text}**" + listOf(w.alt, w.sub).filter { it.isNotEmpty() }.joinToString("، ").let { if (it.isEmpty()) "" else " — $it" } }; part(Kept.Char, "الشخصيات") { c -> "**${c.text}**" + (if (c.sub.isEmpty()) "" else " (${c.sub})") + if (c.note.isEmpty()) "" else ": ${c.note}" } }
        return o.joinToString("\n") }
    private fun out(name: String, text: String, type: String) { val f = File(host.cache, "share/$name"); try { f.parentFile?.mkdirs(); f.writeText(text); host.shareFile(f, type) } catch (_: java.io.IOException) { Toasts.shared.say("تعذّر التصدير") } }
    fun shareMarkdown(l: List<Entry>, name: String) = out(jalees.novels.EpubExport.safe(name).take(80) + ".md", markdown(l), "text/markdown")
    /** the words as a CSV Anki imports: the word; its translation, meaning and sentence; the book */
    fun csv(book: String?): String { fun q(s: String): String { return "\"" + s.replace("\"", "\"\"") + "\"" }; return "\uFEFF" + Library.state.books.filter { book == null || it.id == book }.flatMap { b -> b.items(NoteKind.Word).map { w -> listOf(w.word, listOf(w.raw.str("tr"), w.meaning, w.raw.str("ex").let { if (it.isEmpty()) "" else "«$it»" }).filter { it.isNotEmpty() }.joinToString("<br>"), b.title).joinToString(",", transform = ::q) } }.joinToString("\n") }
    fun anki(book: String?) = out("jalees-words.csv", csv(book), "text/csv")
    /** names in the order of his language */
    val names: Comparator<String> get() = Collator.getInstance(Locale(if (Lang.english) "en" else "ar")).let { c -> Comparator { a, b -> c.compare(a, b) } }
}

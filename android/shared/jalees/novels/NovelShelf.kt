package jalees.novels

import jalees.base.*
import jalees.data.*
import jalees.library.Pictures
import jalees.ui.*
import kotlinx.coroutines.launch

/** Novels as books of the library (NovelLibrary.swift, NovelShelf.swift): each keeps what its reader says of it, and what of it is on the phone. */
object NovelShelf {
    /** What a novel's book is told: its counts, where the reader is, what is on the phone. */
    fun facts(id: Int): JObj {
        val n = Novels.novel(id) ?: return emptyMap(); val total = Db.count("SELECT COUNT(*) FROM chapters WHERE novel=?", id); val read = Db.count("SELECT COUNT(*) FROM chapters WHERE novel=? AND read=1", id)
        var o = jobj("total" to total, "read" to read, "unread" to maxOf(0, total - read), "ongoing" to !n.complete)
        Db.one("SELECT c.*, (SELECT COUNT(*) FROM chapters x WHERE x.novel=c.novel AND x.idx<c.idx) AS before FROM chapters c WHERE c.id=? AND c.novel=?", n.curChapter, id)?.let { r -> val c = Chapter(r)
            val tail = Db.query("SELECT num FROM chapters WHERE novel=? AND num IS NOT NULL AND num!='' AND num!='0' ORDER BY idx DESC LIMIT 4", id).map { it.str("num") }.reversed()
            val p = Place.make(c, r.int("before"), total, Place.own(Place.lastNumber(tail), total) { top -> Db.one("SELECT MAX(CAST(num AS REAL)) AS n FROM chapters WHERE novel=? AND CAST(num AS REAL) <= ?", id, top)?.optNum("n") })
            // what he has not read is still ahead of him: the chapters he skipped are behind
            o = o.with("cur" to c.idx, "curLabel" to p.label, "curNum" to p.num, "lastNum" to p.last, "place" to p.index + 1, "loc" to p.loc, "unread" to Db.count("SELECT COUNT(*) FROM chapters WHERE novel=? AND idx>=? AND read=0", id, c.idx)) }
        val s = if (n.source == "epub") null else Db.one("SELECT COUNT(*) AS n, SUM(CASE WHEN c.read=0 THEN 1 ELSE 0 END) AS u FROM chapters c JOIN texts t ON t.chapter=c.id WHERE c.novel=?", id)
        return o.with("saved" to (s?.int("n") ?: 0), "savedUnread" to (s?.int("u") ?: 0))
    }
    /** onto its book: where he is counts as the reader's pill does; before the first chapter is opened, the ones marked read */
    fun apply(b: Book, f: JObj): Book { val l = b.raw.optObj("novel") ?: return b; val n = l + f; val total = n.int("total"); val v = b.raw.objs("volumes"); return b.edit("novel" to n, "ongoing" to n.bool("ongoing"), "pos" to if (n.int("place") > 0) n.int("place") else n.int("read"), "volumes" to v.mapIndexed { i, x -> if (i == 0) x.with("total" to if (total > 0) total else null) else x }) }

    fun sync(id: Int, opened: Boolean = false) { val bid = Novels.novel(id)?.book ?: return; val b = Library.state.book(bid) ?: return; if (!b.isNovel) return; var x = apply(b, facts(id))
        if (opened) x = x.edit("status" to if (x.status == Status.Want) "reading" else x.status.key, "opened" to now()).let { if (it.status == Status.Reading && it.start == null) it.edit("start" to now()) else it }
        if (opened || x.raw != b.raw) Library.change { st -> st.editBook(bid) { x }.let { if (opened) it.editRest("lastBook" to bid) else it } } }
    private val last = HashMap<Int, Int>()
    /** another chapter: the library's «تابع · الفصل …» follows the reader at once */
    fun moved(n: Int, chapter: Int) { if (last[n] == chapter) return; last[n] = chapter; sync(n) }
    /** every novel's book again, in one change (the app opened, a backup restored) */
    fun all() { val fresh = HashMap<String, Book>(); for (b in Library.state.books) { val id = b.novel?.novelID ?: continue; if (Novels.novel(id)?.book != b.id) continue; val x = apply(b, facts(id)); if (x.raw != b.raw) fresh[b.id] = x }; if (fresh.isNotEmpty()) Library.change { st -> st.copy(books = st.books.map { fresh[it.id] ?: it }) } }

    /** Its book in the library, made once and found after that. */
    fun adopt(n: Novel): String {
        Library.state.books.firstOrNull { it.novel?.novelID == n.id }?.let { Novels.link(n.id, it.id); sync(n.id); return it.id }
        val ep = n.source == "epub"; val b = Library.fixBook(Library.blankBook().with("title" to n.title.ifEmpty { if (ep) "كتاب" else "رواية" }, "author" to n.author, "translator" to n.translator, "format" to if (ep) "ebook" else "web", "structure" to "chapters", "ongoing" to !n.complete, "status" to "want", "platform" to if (ep) "ملف EPUB" else "موقع روايات ويب", "link" to if (ep) "" else n.url, "genres" to n.genres.take(8),
            "novel" to jobj("id" to n.id, "site" to n.source, "total" to n.total, "read" to 0, "unread" to n.total, "cur" to -1, "curLabel" to "", "ongoing" to !n.complete), "volumes" to listOf(Volume.blank().raw.with("total" to n.total.takeIf { it > 0 })), "marks" to emptyList<JObj>(), "bmarks" to emptyList<JObj>()))
        Library.change { it.copy(books = it.books + Book(b)) }; val id = b.str("id"); Novels.link(n.id, id); sync(n.id); if (n.cover.isNotEmpty()) cover(id, n.cover); return id
    }
    /** its cover from the site, when its book has none ([over]: even when it has) */
    fun cover(book: String, url: String, over: Boolean = false) { ui.launch { if (!over && Library.state.book(book)?.cover != null) return@launch; val p = BookLookup.cover(url) ?: return@launch; val (w, h) = host.size(p) ?: return@launch; Library.changeBook(book) { it.edit("cover" to Library.putImage(p), "coverRatio" to w.toDouble() / h, "color" to Pictures.average(p)) } } }

    /** what of a novel is on the phone: how many, and their size */
    fun storage(n: Int): Pair<Int, Long> = Db.one("SELECT COUNT(*) AS n, COALESCE(SUM(LENGTH(t.paras)),0) AS b FROM chapters c JOIN texts t ON t.chapter=c.id WHERE c.novel=?", n).let { (it?.int("n") ?: 0) to (it?.num("b")?.toLong() ?: 0) }
    fun undownload(n: Int, ids: List<Int>) { Novels.undownload(ids); sync(n) }

    /** What goes with a web novel when its book leaves the library. [drop]: its chapters too (else they stay under «التحميلات»); [stop]: his server stops following it. */
    fun remove(book: String, drop: Boolean = false, stop: Boolean = false) {
        val st = Library.state; val at = st.books.indexOfFirst { it.id == book }; if (at < 0) return; val b = st.books[at]; val ss = st.sessions.filter { it.bookId == book }; val n = b.novel?.let { Novels.novel(it.novelID) }
        // where it stood on the shelf: only that goes back with «تراجع»
        val spot = jalees.library.Shelf.rows(st).withIndex().firstNotNullOfOrNull { (r, l) -> l.indexOfFirst { it.id == book }.takeIf { it >= 0 }?.let { Triple(r, it, l[it]) } }
        if (st.timer?.str("bookId") == book) jalees.reading.Reading.stop()
        Library.change { s -> s.copy(books = s.books.filter { it.id != book }, sessions = s.sessions.filter { it.bookId != book }).let { if (it.timer?.str("bookId") == book) it.editRest("timer" to null) else it } }; if (n != null) { Db.run("UPDATE novels SET book='' WHERE id=? AND book=?", n.id, book); Novels.reload() }
        Toasts.shared.offerUndo("تم حذف «${b.title}»", {
            Library.change { s -> if (s.book(book) != null) s else s.copy(books = s.books.toMutableList().apply { add(at.coerceAtMost(size), b) }, sessions = s.sessions + ss) }
            spot?.let { (r, i, x) -> val rows = jalees.library.Shelf.rows().map { l -> l.filter { it.id != book }.toMutableList() }.toMutableList(); if (rows.isEmpty()) rows.add(mutableListOf()); rows[r.coerceAtMost(rows.size - 1)].let { it.add(i.coerceAtMost(it.size), x) }; jalees.library.Shelf.save(rows) }
            if (n != null) Novels.link(n.id, book)
        }, { Backup.pictures(b).forEach(Library::deleteImage); if (n != null) { if (drop || n.source == "epub") forget(n.id); if (stop && n.fromSite && Server.on) ui.launch { Server.pause(n.url) } } })
    }
    /** everything of a novel goes, unless it came back to the library meanwhile */
    fun forget(id: Int) { val n = Novels.novel(id) ?: return; if (n.book.isNotEmpty()) return; Db.run("DELETE FROM comments WHERE chapter IN (SELECT id FROM chapters WHERE novel=?)", id); for (t in listOf("history", "commenters", "mirrors", "terms", "says")) Db.run("DELETE FROM $t WHERE novel=?", id); Db.run("DELETE FROM novels WHERE id=?", id); last.remove(id); Novels.reload() }
}

package jalees.library

import jalees.base.*
import jalees.data.*
import jalees.ui.*

/** The rules of a book's place and state (Progress.swift, Flows.setStatus). */
object Progress {
    /** The status that follows from the place: done at the end (unless still being published), reading once started. */
    fun sync(b: Book): Book {
        val last = maxOf(0, b.volumes.size - 1); var x = b.edit("vi" to b.vi.coerceIn(0, last)); val t = x.volumes.getOrNull(last)?.total; val end = x.vi == last && t != null && x.pos >= t
        if (end && !x.ongoing) { if (x.status != Status.Done) x = x.edit("status" to "done", "finish" to now()) }
        else if (x.status == Status.Done) x = x.edit("status" to "reading", "finish" to null)
        else if ((x.pos > 0 || x.vi > 0) && x.status == Status.Want) x = x.edit("status" to "reading", "start" to (x.start ?: now()))
        return x
    }
    /** After a change of place: the next volume when one ends, the state, and the finishing sheet when it is done. */
    fun after(id: String, prevVi: Int, prev: Status) {
        var volume: String? = null; var done = false
        Library.changeBook(id) { b -> var x = b
            if (b.series) { val v = b.volumes; val t = v.getOrNull(b.vi)?.total
                if (t != null && b.pos >= t && b.vi < v.size - 1) { volume = v[b.vi].id; x = b.edit("vi" to b.vi + 1, "pos" to 0) } else if (b.vi > prevVi) volume = v.getOrNull(b.vi - 1)?.id }
            x = sync(x); done = x.status == Status.Done && prev != Status.Done; x }
        val b = Library.state.book(id) ?: return
        if (done) Finish.open(id, null, true) else volume?.let { if (b.raw.obj("volReviews")[it] == null) Finish.open(id, it, true) }
    }
    /** A new place by his own hand: null when it is kept, or why it is not. */
    fun set(b: Book, vi: Int, pos: Double): String? {
        val v = vi.coerceIn(0, maxOf(0, b.volumes.size - 1)); val t = b.volumes.getOrNull(v)?.total; val p = maxOf(0.0, Math.round(pos).toDouble())
        if (t != null && p > t) return if (b.unit.time) "الوقت أكبر من مدة الكتاب (${Words.hm(t)})." else "الرقم أكبر من العدد الكلي (${Json.num(t)})."
        Library.changeBook(b.id) { it.edit("vi" to v, "pos" to p, "opened" to now()) }; after(b.id, b.vi, b.status)
        if (Library.state.book(b.id)?.status != Status.Done) Toasts.shared.say("تم حفظ تقدمك"); return null
    }
    /** His state for it, with its dates. What is lost by it (his place, his rating) can be taken back. */
    fun status(id: String, s: Status) {
        val b = Library.state.book(id) ?: return; if (b.status == s) return; val novel = b.novel != null
        Library.changeBook(id) { o -> var x = o.edit("status" to s.key)
            if (s == Status.Done) { if (!novel) x = x.edit("vi" to maxOf(0, x.volumes.size - 1), "pos" to (x.volumes.lastOrNull()?.total ?: x.pos)); x = x.edit("finish" to now(), "start" to (x.start ?: now())) } else x = x.edit("finish" to null)
            if (s in listOf(Status.Reading, Status.Paused, Status.Dnf)) x = x.edit("start" to (x.start ?: now()))
            if (s == Status.Want && !novel) x = x.edit("pos" to 0, "vi" to 0); if (s != Status.Done && s != Status.Dnf) x = x.edit("rating" to 0); x }
        if (s == Status.Done) { Finish.open(id, null, true); return }
        val place = !novel && s == Status.Want && (b.pos > 0 || b.vi > 0)
        if (place || b.rating > 0 && s != Status.Dnf) Toasts.shared.say(if (place) "رجع «أريد قراءته» وانمسح مكانك" else "انمسح تقييمك مع تغيير الحالة") { Library.changeBook(id) { x -> x.edit(*listOf("status", "start", "finish", "rating", "vi", "pos").map { it to b.raw[it] }.toTypedArray()) } }
    }
    /** Gone from the library with its sessions, and back again for eight seconds; its pictures go only after that. */
    fun remove(b: Book) {
        if (b.isNovel && jalees.novels.Db.open) { jalees.novels.NovelShelf.remove(b.id); return }
        val was = Library.state; val at = was.books.indexOfFirst { it.id == b.id }; if (at < 0) return; val ss = was.sessionsOf(b.id)
        Library.change { it.copy(books = it.books.filter { x -> x.id != b.id }, sessions = it.sessions.filter { x -> x.bookId != b.id }) }
        Toasts.shared.offerUndo("تم حذف «${b.title}»", { Library.change { it.copy(books = it.books.toMutableList().apply { add(at.coerceAtMost(size), b) }, sessions = it.sessions + ss) } }, { Backup.pictures(b).forEach(Library::deleteImage) })
    }
}

/** A book read more than once (Reads.swift): each read keeps its dates, its rating, its review and its sessions. */
object Reads {
    private val kinds = listOf("quotes", "thoughts", "infos", "words")
    private val ofRead = listOf("status", "start", "finish", "rating", "review", "moods", "pace", "volReviews", "pos", "vi")

    /** The finished read goes to the log, a new one starts from nothing. */
    fun again(id: String) { val st = Library.state; val b = st.book(id) ?: return; val ss = st.sessionsOf(id, b.readNo)
        Library.changeBook(id) { x -> val h = jobj("n" to x.readNo, "start" to x.start, "finish" to x.finish, "rating" to x.rating, "review" to x.review, "moods" to x.moods, "pace" to x.pace, "volReviews" to x.raw.obj("volReviews"), "minutes" to ss.sumOf { it.minutes }, "sessions" to ss.size, "status" to x.status.key, "pos" to x.pos, "vi" to x.vi)
            x.edit("history" to x.history + h, "readNo" to x.readNo + 1, "status" to "reading", "start" to now(), "finish" to null, "rating" to 0, "review" to "", "moods" to emptyList<String>(), "pace" to "", "volReviews" to emptyMap<String, Any?>(), "vi" to 0, "pos" to 0) } }

    class Snap(val book: Book, val sessions: List<Session>)
    fun snapshot(id: String) = Library.state.let { st -> st.book(id)?.let { Snap(it, st.sessions.filter { s -> s.bookId == id }) } }
    /** Puts back what a removal changed, on the book as it is now: notes, places and sessions added since stay. */
    fun restore(s: Snap) = Library.change { st -> val ids = s.sessions.map { it.id }.toSet()
        st.editBook(s.book.id) { x -> var r = x.raw.with(*(ofRead + "history" + "readNo").map { it to s.book.raw[it] }.toTypedArray())
            for (k in kinds) { val was = s.book.raw.objs(k).associate { it.str("id") to it.int("read", 1) }; r = r.with(k to r.objs(k).map { o -> was[o.str("id")]?.let { o.with("read" to it) } ?: o }) }; Book(r) }
            .copy(sessions = (st.sessions.filter { it.id !in ids } + s.sessions).sortedBy { it.start }) }

    /** The read he is in goes back to how the one before it ended; a past one leaves the log, the ones after it numbered again. What to say, or null. */
    fun remove(id: String, n: Int): String? {
        val b = Library.state.book(id) ?: return null; val h = b.history; val map: Map<Int, Int>; val x: Book; val say: String
        if (n == b.readNo) { val last = h.lastOrNull() ?: return null; val s = last.str("status")
            map = mapOf(n to last.int("n", 1)); say = "ألغيت القراءة ${Words.ord(n)}"
            x = b.edit("history" to h.dropLast(1), "readNo" to last.int("n", 1), "status" to if (s.isNotEmpty() && s != "reading") s else "done", "start" to last.optNum("start"), "finish" to last.optNum("finish"), "rating" to last.num("rating"), "review" to last.str("review"), "moods" to last.strs("moods"), "pace" to last.str("pace"), "volReviews" to last.obj("volReviews")).let { y -> last.optNum("pos")?.let { y.edit("pos" to it, "vi" to last.int("vi")) } ?: y }
        } else { val at = h.indexOfFirst { it.int("n") == n }; if (at < 0) return null; val left = h.filterIndexed { i, _ -> i != at }
            map = left.withIndex().associate { (i, r) -> r.int("n") to i + 1 } + mapOf(b.readNo to left.size + 1, n to minOf(at + 1, left.size + 1)); say = "حذفت القراءة ${Words.ord(n)}"
            x = b.edit("history" to left.mapIndexed { i, r -> r.with("n" to i + 1) }, "readNo" to left.size + 1) }
        val y = x.edit(*kinds.map { k -> k to x.raw.objs(k).map { o -> map[o.int("read", 1)]?.let { o.with("read" to it) } ?: o } }.toTypedArray())
        Library.change { st -> st.copy(sessions = st.sessions.filter { !(it.bookId == id && it.read == n) }.map { s -> if (s.bookId == id) map[s.read]?.let { Session(s.raw.with("read" to it)) } ?: s else s }).editBook(id) { y } }
        return say
    }
}

/** His own lists (the collections), each with an emoji. */
object Lists {
    val emojis = listOf("⭐️", "❤️", "🔥", "📚", "⏳", "🌙", "🏆", "🧠", "😂", "😢", "⚔️", "🐉", "🕵️", "💞", "👑", "🌱")
    fun emoji(c: String, st: AppState = Library.state) = st.settings.raw.obj("colEmoji").str(c)
    fun label(c: String, st: AppState = Library.state) = emoji(c, st).let { if (it.isEmpty()) c else "$it $c" }
    fun set(c: String, e: String) { val o = Library.state.settings.raw.obj("colEmoji"); Library.set("colEmoji" to if (e.isEmpty()) o.without(c) else o.with(c to e)) }
    fun toggle(id: String, c: String) = Library.changeBook(id) { it.edit("cols" to if (c in it.cols) it.cols - c else it.cols + c) }
    /** the list goes, the books stay */
    fun remove(c: String) { Library.change { st -> st.copy(books = st.books.map { if (c in it.cols) it.edit("cols" to it.cols - c) else it }) }; set(c, "") }
}

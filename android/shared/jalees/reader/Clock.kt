package jalees.reader

import jalees.base.*
import jalees.data.*
import jalees.novels.Db
import jalees.novels.secs

/** The time really read in a reader, as a session of the library's. Three still minutes stop it and only the first of them is kept; a locked phone stops it at once; after half an hour away the next page begins a new one. It is written down as it goes, so nothing is lost when the phone closes Jalees (ReadingClock.swift). Times in seconds. */
class ReadingClock(book: String?, private val novel: Int, at: Double = secs(), /** where he is now: chapters read, or a PDF's page */ private val place: () -> Int) {
    private data class Draft(val book: String, val start: Double, val seconds: Double, val from: Int, val novel: Int) { val json get() = jobj("book" to book, "start" to start, "seconds" to seconds, "from" to from, "novel" to novel) }
    private var d = Draft(book ?: "", at, 0.0, place(), novel); var running = true; private set
    private var last = at; private var touched = at; private var kept = at; private var chapter = 0; private var inChapter = 0.0
    val seconds get() = d.seconds
    fun belongs(b: String) { d = d.copy(book = b) }
    /** a touch, a page turned, words moving under the finger */
    fun touch(at: Double = secs()) { if (!running) { if (at - touched > BREAK) { write(); save(d, place()); d = Draft(d.book, at, 0.0, place(), novel) }; running = true; last = at }; touched = at }
    /** every few seconds */
    fun tick(at: Double = secs()) { if (running) { count(at - last); if (at - touched > STILL) { running = false; count(-(STILL - 60)); keep(at) } }; last = at; if (at - kept >= 30) keep(at) }
    /** the screen stays on while there is reading; ten still minutes, and the phone sleeps when it usually does */
    fun awake(moving: Boolean, at: Double = secs()) = moving || at - touched < 600
    fun away(at: Double = secs()) { tick(at); running = false; touched = at; keep(at) }
    private fun count(s: Double) { d = d.copy(seconds = maxOf(0.0, d.seconds + s)); inChapter += s }
    /** another chapter is on the screen: what was read of the one before goes to its line in the history */
    fun reading(id: Int, at: Double = secs()) { if (id == chapter) return; tick(at); write(); chapter = id }
    private fun write() { if (chapter != 0 && inChapter != 0.0) Db.run("UPDATE history SET secs=MAX(0, COALESCE(secs,0)+?) WHERE id=(SELECT MAX(id) FROM history WHERE chapter=?)", inChapter, chapter); inChapter = 0.0 }
    private fun keep(at: Double) { kept = at; write(); if (d.book.isNotEmpty() && d.seconds >= 30) Db.set(KEY, Json.write(d.json)) }
    /** the book is closed: the session's minutes and how far it went, when it was long enough to keep */
    fun finish(at: Double = secs()): Pair<Double, Int>? { tick(at); running = false; write(); return save(d, place()) }

    companion object { const val STILL = 180.0; const val BREAK = 1800.0; private const val KEY = "reading.draft"
        private fun save(d: Draft, end: Int): Pair<Double, Int>? { Db.set(KEY, null); val m = d.seconds / 60; val u = maxOf(0, end - d.from); val b = Library.state.book(d.book); if (m < 0.5 || b == null) return null; val pdf = d.novel == 0
            val o = jobj("id" to uid(), "bookId" to b.id, "start" to d.start * 1000, "minutes" to Math.round(m * 10) / 10.0, "units" to u, "unit" to if (pdf) "page" else "chapter", "vi" to 0, "from" to d.from, "to" to end, "read" to b.readNo); Library.change { it.copy(sessions = it.sessions + Session(if (pdf) o else o.with("novel" to 1))) }; return m to u }
        /** one Jalees was closed in the middle of, saved now */
        fun recover() { val o = Db.get(KEY)?.let(Json::obj) ?: return; val n = o.int("novel"); save(Draft(o.str("book"), o.num("start"), o.num("seconds"), o.int("from"), n), if (n == 0) Library.state.book(o.str("book"))?.pos?.toInt() ?: 0 else Db.count("SELECT COUNT(*) FROM chapters WHERE novel=? AND read=1", n)) }
        /** «جلسة قراءة: 24 د · 3 فصول» */
        fun line(r: Pair<Double, Int>, pages: Boolean = false) = "جلسة قراءة: ".tr + Words.fmtMin(Math.round(r.first).let { if (it < 1) 0.5 else it.toDouble() }) + if (r.second == 0) "" else " · " + Words.cnt(r.second, (if (pages) Measure.Page else Measure.Chapter).forms) }
}

package jalees.novels

import jalees.base.*
import java.net.URI

data class Novel(val row: JObj) {
    val id get() = row.int("id"); val source get() = row.str("source"); val url get() = row.str("url"); val title get() = row.str("title"); val author get() = row.str("author"); val cover get() = row.str("cover"); val summary get() = row.str("summary")
    val status get() = row.str("status"); val total get() = row.int("total"); val curChapter get() = row.int("cur_chapter"); val curP get() = row.int("cur_p"); val curO get() = row.num("cur_o"); val book get() = row.str("book"); val translator get() = row.str("translator")
    val genres get() = row.str("genres").split("|").filter { it.isNotEmpty() }
    /** «مكتملة» on the site: no new chapters will come */
    val complete get() = "مكتمل" in status
    val siteName: String get() = sites[source] ?: if (source == "generic") hostOf(url).removePrefix("www.").ifEmpty { "موقع آخر" } else source
    /** a novel from a site (not a file, the built-in sample or an imported archive) */
    val fromSite get() = source !in listOf("epub", "sample", "archive", "")
    companion object { val sites = mapOf("kolnovel" to "ملوك الروايات", "cenele" to "فضاء الروايات", "rewayat" to "نادي الروايات", "realmnovel" to "realmnovel", "layl" to "Layl", "wetriedtls" to "We Tried TLs", "wtrlab" to "WTR-LAB", "ranobes" to "Ranobes", "archive" to "أرشيف أداتك", "epub" to "ملف EPUB", "sample" to "جليس") }
}
fun hostOf(u: String): String = try { URI(u.substringBefore('?').substringBefore('#').replace(" ", "%20")).host?.lowercase() ?: "" } catch (_: Exception) { Regex("^https?://([^/:?#]+)").find(u)?.groupValues?.get(1)?.lowercase() ?: "" }

data class Chapter(val id: Int, val novel: Int, val idx: Int, val num: String, val title: String, val url: String, val volume: String, val date: String, val read: Boolean, val saved: Boolean, /** kept by the site for subscribers */ val locked: Boolean) {
    constructor(r: JObj, whole: Boolean = false) : this(r.int("id"), r.int("novel"), r.int("idx"), r.str("num"), r.str("title"), r.str("url"), r.str("volume"), r.str("date"), r.int("read") != 0, whole || r.int("saved") != 0, r.int("locked") != 0)
    /** side stories and prefaces come with no number (or 0): shown by their title alone */
    val numbered get() = num.isNotEmpty() && num != "0"
    val label get() = if (numbered) "الفصل $num" else title.ifEmpty { "فصل إضافي" }
    val line get() = if (numbered && title.isNotEmpty()) label.tr + ": " + title else label.tr
    /** by its number, or a word of its title; [q] is Words.norm of what he typed */
    fun matches(q: String) = q.isEmpty() || num.startsWith(q) || q in Words.norm(title)
}

data class Text(val title: String, val paras: List<String>, val removed: Int = 0, /** the paragraphs the site draws a line before; null: a copy that does not know */ val breaks: List<Int>? = null) {
    /** without an EPUB's notes, a chapter's pictures (carried as its last paragraph) and footnote marks */
    val readable get() = readable(paras)
    val words get() = readable.sumOf { p -> p.split(' ', '\n').count { it.isNotEmpty() } }
    companion object { const val PICS = "\uFFFCpics:"; const val NOTES = "\uFFFCnotes:"; const val MARK = "\uE000"
        fun readable(p: List<String>) = (if (p.lastOrNull()?.let { it.startsWith(PICS) || it.startsWith(NOTES) } == true) p.dropLast(1) else p).map { it.replace(MARK, "") } }
}

/** Why a page could not be read, in his words. */
open class NovelError(say: String, val code: Int = 0, val blocked: Boolean = false) : Exception(say) {
    val say get() = message ?: ""; val notFound get() = code == 404
    companion object {
        fun unknown() = NovelError("هذا الموقع مو مضاف في جليس للحين"); fun empty() = NovelError("الصفحة وصلت بدون نص الفصل"); fun parse(m: String) = NovelError("ما قدرت أقرأ الصفحة ($m)"); fun network(m: String) = NovelError("تعذّر الاتصال بالموقع: $m")
        fun blocked() = NovelError("الموقع طلب تحقق أو حجب الطلب" + if (Fetcher.note.isEmpty()) "" else " (${Fetcher.note})", blocked = true)
        fun http(c: Int) = NovelError(if (c == 404) "الصفحة مو موجودة في الموقع (404)" else "تعذّر الاتصال بالموقع: الموقع ردّ بالرمز $c", c)
    }
}

/** Where a novel's reader is, as the reader itself says it: «الفصل 690» and «690 من 2334». One rule for the reader and every place outside it (NovelShelf.swift). */
data class Place(val index: Int, val label: String, val num: String, val last: String, val loc: Int) {
    val pill get() = "$num من $last"
    companion object {
        fun make(c: Chapter, index: Int, count: Int, lastNumbered: String?): Place { val loc = c.num.toIntOrNull() ?: (c.idx + 1); return if (c.numbered && !lastNumbered.isNullOrEmpty()) Place(index, c.label, c.num, lastNumbered, loc) else Place(index, c.label, "${index + 1}", "$count", loc) }
        fun of(l: List<Chapter>, at: Int): Place? { val c = l.getOrNull(at) ?: return null; return make(c, at, l.size, own(lastNumber(l.filter { it.numbered }.takeLast(4).map { it.num }), l.size) { top -> l.mapNotNull { it.num.toDoubleOrNull() }.filter { it <= top }.maxOrNull() }) }
        /** a few extras numbered far past the novel's own run: the run's own last number */
        fun own(last: String?, count: Int, best: (Double) -> Double?): String? { val l = last?.toDoubleOrNull(); if (count < 100 || l == null || l <= count * 1.5) return last; val b = best(count * 1.1) ?: return last; return if (b >= count * 0.95) Json.num(b) else last }
        /** the last number in the list, a placeholder («الفصل 99999») left out */
        fun lastNumber(tail: List<String>): String? { val t = tail.filter { it.isNotEmpty() }.toMutableList()
            fun fake(a: Double, b: Double): Boolean { if (!a.isFinite() || a >= 1e12) return true; val s = a.toLong().toString(); return s.length >= 4 && s.all { it == '9' } || b > 0 && a > b * 10 && a - b > 5000 }
            while (t.size >= 2) { val a = t[t.size - 1].toDoubleOrNull() ?: break; val b = t[t.size - 2].toDoubleOrNull() ?: break; if (fake(a, b)) t.removeAt(t.size - 1) else break }; return t.lastOrNull() }
    }
}

/** The chapters of a novel as downloading sees them. */
object Offline {
    /** «حمّل الكل»: every one not on the phone (one the site keeps for subscribers can't come) */
    fun missing(l: List<Chapter>) = l.filter { !it.saved && !it.locked }.map { it.id }
    /** «حمّل الجديد»: after the one he is in, unread and not on the phone */
    fun ahead(l: List<Chapter>, current: Int?) = l.drop((current ?: -1) + 1).filter { !it.read && !it.saved && !it.locked }.map { it.id }
    fun readSaved(l: List<Chapter>) = l.filter { it.read && it.saved }.map { it.id }
    fun size(b: Long) = if (b <= 0) "0 ك.ب" else if (b > 1_000_000_000) "%.1f ج.ب".format(java.util.Locale.US, b / 1e9) else if (b > 1_000_000) "%.1f م.ب".format(java.util.Locale.US, b / 1e6) else "${maxOf(1, b / 1000)} ك.ب"
}

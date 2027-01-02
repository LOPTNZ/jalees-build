package jalees.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import jalees.base.*
import jalees.data.*
import jalees.ui.host

object Vocab {
    val genres = listOf("رواية", "غموض", "جريمة", "رعب", "فانتازيا", "خيال علمي", "دراما", "رومانسي", "كوميدي", "تاريخي", "مغامرة", "ستيم بانك", "فلسفة", "ديني", "تطوير ذات", "سيرة", "شعر", "علوم", "روايات ويب", "مانجا وكوميكس")
    val platforms = listOf("Apple Books", "Kindle", "أبجد", "كتبي", "Google Play Books", "Storytel", "Audible", "الرف", "موقع روايات ويب")
    val shops = listOf("مكتبة جرير", "مكتبة العبيكان", "معرض الكتاب", "أمازون", "نيل وفرات")
    val speeds = listOf(1.0, 1.25, 1.5, 1.75, 2.0)
}

/** A book being added or edited (BookFormModel): nothing reaches the library until it is saved. */
class BookDraft(id: String?) {
    private val found = Library.state.book(id)
    val editing = found != null
    /** the book as the form opened with it: what the form changed is found by comparing with this */
    private val base = Library.fixBook(found?.raw ?: Library.blankBook())
    var b by mutableStateOf(Book(base))
    var openBuy by mutableStateOf(base.obj("purchase").let { p -> listOf("where", "price", "date").any { p.str(it).isNotEmpty() } || p.bool("gift") })
    var openDims by mutableStateOf(base.optObj("dims") != null)
    /** the size sheet's locks, kept while the form is open */
    var lockC: Boolean? = null; var lockS: Boolean? = null
    /** his own choice of kind is never changed by what the web says */
    var formatSet = false
    /** the cover is a photo of his own */
    var ownCover by mutableStateOf(false)
    private val made = ArrayList<String>()
    private var saved = false
    val dirty get() = !saved && (b.raw != base || made.isNotEmpty())

    fun set(vararg p: Pair<String, Any?>) { b = b.edit(*p) }
    fun put(o: String, k: String, v: Any?) = set(o to b.raw.obj(o).with(k to v))
    fun toggle(k: String, v: String) { val l = b.raw.strs(k); set(k to if (v in l) l - v else l + v) }

    /** left without saving: the pictures made while it was open go */
    fun discard() { if (!saved) { made.forEach(Library::deleteImage); made.clear() } }

    // pictures

    fun picture(bytes: ByteArray, spine: Boolean) {
        val most = if (spine) 1300 else 1100; val (w, h) = host.size(bytes) ?: return
        val d = if (maxOf(w, h) > most) host.cut(bytes, 0.0, 0.0, w.toDouble(), h.toDouble(), most) ?: return else bytes
        val id = Library.putImage(d); made.add(id); val ratio = w.toDouble() / h
        if (spine) set("spine" to id, "spineRatio" to ratio) else set("cover" to id, "coverRatio" to ratio, "color" to Pictures.average(d))
    }
    fun clear(spine: Boolean) = if (spine) set("spine" to null, "spineRatio" to null) else set("cover" to null, "coverRatio" to null, "color" to null)

    // volumes

    private fun volumes(f: (MutableList<JObj>) -> Unit) = set("volumes" to b.raw.objs("volumes").toMutableList().also(f))
    fun total(i: Int, v: Double?) = volumes { if (i in it.indices) it[i] = it[i].with("total" to v?.takeIf { x -> x > 0 }) }
    fun volumeTitle(i: Int, t: String) = volumes { if (i in it.indices) it[i] = it[i].with("title" to t) }
    fun addVolume() = volumes { it.add(Volume.blank().raw) }
    fun dropVolume(i: Int) { val n = b.volumes.size; if (n > 1 && i in 0 until n) { volumes { it.removeAt(i) }; set("vi" to minOf(if (i < b.vi) b.vi - 1 else b.vi, n - 2)) } }

    /** An edition he chose: its title, author, language, number and length (the cover is brought by the form). */
    fun take(e: Found) {
        if (e.title.isNotEmpty()) set("title" to e.title)
        if (e.author.isNotEmpty() && (b.author.isEmpty() || e.src != "ol")) set("author" to e.author)
        if (langs.any { it.first == e.lang }) set("lang" to e.lang)
        if (e.isbn.isNotEmpty()) set("isbn" to e.isbn)
        if (!b.series && e.pages > 0 && !e.approx && b.unit == Measure.Page) total(0, Math.round(e.pages).toDouble())
        if (!b.series && e.minutes > 0 && b.unit.time) total(0, e.minutes)
        if (!formatSet) { val f = e.raw.str("format").lowercase(); if (("kindle" in f || "ebook" in f) && b.format == Format.Physical) set("format" to "ebook"); if ("audio" in f) set("format" to "audio", "audioBy" to "time") }
    }

    /** What is wrong, and the part of the form it is in. */
    class Refused(val say: String, val at: String = "details")

    /** The book as it will be kept, or why not (saveBookDraft). */
    fun ready(): Any {
        var x = b.edit("title" to b.title.trim(), "author" to b.author.trim())
        if (x.title.isEmpty()) return Refused("اكتب عنوان الكتاب.")
        var v = x.raw.objs("volumes"); if (!x.series) v = v.take(1); if (v.isEmpty()) v = listOf(Volume.blank().raw)
        x = x.edit("volumes" to v.map { o -> o.with("total" to o.optNum("total")?.takeIf { it > 0 }?.let { if (x.unit.time) it else Math.round(it).toDouble() }) })
        if (!x.series && x.unit == Measure.Page && x.volumes[0].total == null) return Refused("اكتب عدد الصفحات.")
        if (x.unit == Measure.Page) x = x.edit("ongoing" to false)
        x = x.edit("link" to if (x.isNovel) x.link else "", "vi" to x.vi.coerceIn(0, x.volumes.size - 1), "pos" to maxOf(0.0, Math.round(x.pos).toDouble()))
        val t = x.volumes[x.vi].total
        if (x.status != Status.Done && x.status != Status.Want && t != null && x.pos > t) return Refused(if (x.unit.time) "الوقت اللي وصلت له أكبر من مدة الكتاب (${Words.hm(t)})." else "رقم ${x.unit.label} أكبر من العدد الكلي (${Json.num(t)}).", "status")
        if (!x.isAudio) x = x.edit("audioBy" to "time")
        if (x.speed !in Vocab.speeds) x = x.edit("speed" to 1)
        x = x.edit("finish" to if (x.status == Status.Done) x.finish ?: now() else null)
        if (x.status == Status.Done) { val s = x.start; if (s != null && x.finish!! < s) return Refused("تاريخ الانتهاء قبل تاريخ البدء.", "status"); x = x.edit("vi" to x.volumes.size - 1, "pos" to (x.volumes.last().total ?: x.pos)) }
        if (x.status == Status.Want) x = x.edit("vi" to 0, "pos" to 0)
        if (x.status != Status.Done && x.status != Status.Dnf) x = x.edit("rating" to 0)
        if (x.status in listOf(Status.Reading, Status.Dnf, Status.Paused) && x.start == null) x = x.edit("start" to now())
        val blank = Library.blankBook()
        if (x.format != Format.Physical) x = x.edit("purchase" to blank.obj("purchase"), "loan" to x.loan.with("lent" to false, "borrowed" to false)) else { if (!openBuy) x = x.edit("purchase" to blank.obj("purchase")); x = x.edit("platform" to "") }
        if (!x.isAudio) x = x.edit("narrator" to "")
        if (!x.translated) x = x.edit("translator" to "")
        if (!openDims) x = x.edit("dims" to null)
        return Book(Library.fixBook(x.raw))
    }

    /** Kept in the library: null, or why it was refused. */
    fun save(): Refused? {
        val x = ready() as? Book ?: return ready() as Refused
        val keep = setOf(x.cover, x.spine)
        (made + listOfNotNull(base.optStr("cover"), base.optStr("spine"))).filter { it !in keep }.forEach(Library::deleteImage)
        // only what the form changed goes onto the book as it is now: notes, marks and sessions that changed while it was open stay
        if (editing) Library.changeBook(x.id) { now -> Book(Library.fixBook(now.raw.with(*(x.raw.keys + base.keys).filter { x.raw[it] != base[it] }.map { it to x.raw[it] }.toTypedArray()))) }
        else Library.change { it.copy(books = it.books + x) }
        saved = true
        return null
    }
}

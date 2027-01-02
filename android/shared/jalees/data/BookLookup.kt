package jalees.data

import jalees.base.*
import jalees.ui.host
import jalees.web.Net
import jalees.web.engine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A book found on the web: {src, title, author, pages, approx, lang, year, publisher, isbn, format, minutes, cover, thumb, url, exact, mark} (lookup.js). */
data class Found(val raw: JObj) {
    val src get() = raw.str("src"); val title get() = raw.str("title"); val author get() = raw.str("author"); val lang get() = raw.str("lang"); val isbn get() = raw.str("isbn"); val year get() = raw.str("year")
    val pages get() = raw.num("pages"); val minutes get() = raw.num("minutes"); val approx get() = raw.bool("approx"); val cover get() = raw.str("cover"); val mark get() = raw.str("mark"); val small get() = raw.str("thumb").ifEmpty { cover }
    val pagesText get() = if (pages > 0) (if (approx) "≈ " else "") + Words.cnt(pages, Measure.Page.forms) else ""
    val source get() = BookLookup.sources[src] ?: ""
}
class Lookup(val list: List<Found>, val errs: List<String>, val lang: String = "", val sel: Int = -1)

/** Finding a book online: Goodreads, Open Library, Google Books and Abjjad; its editions and covers (BookLookup.swift). */
object BookLookup {
    val sources = mapOf("gr" to "Goodreads", "ol" to "Open Library", "gb" to "Google Books", "abj" to "أبجد", "web" to "من الويب")
    private val key get() = Library.state.settings.raw.str("gbKey")
    private suspend fun ask(code: String, vararg a: Pair<String, Any?>) = try { engine?.run(code, jobj(*a)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
    @Suppress("UNCHECKED_CAST") private fun lookup(v: Any?) = (v as? JObj ?: emptyMap()).let { Lookup(it.objs("list").map(::Found), it.strs("errs"), it.str("lang"), it.int("sel", -1)) }

    suspend fun isbn(q: String) = ask("return LookupISBN(q)", "q" to q) as? String ?: ""
    suspend fun search(q: String) = lookup(ask("return LookupSearch(q, k)", "q" to q, "k" to key))
    suspend fun editions(isbn: String, q: String, seed: Found?) = lookup(ask("return LookupEditions(o, k)", "o" to jobj("isbn" to isbn, "q" to q).let { if (seed == null) it else it.with("seed" to seed.raw) }, "k" to key))
    suspend fun covers(q: String) = lookup(ask("return LookupCovers(q, k)", "q" to q, "k" to key))
    @Suppress("UNCHECKED_CAST") suspend fun page(u: String) = ask("return LookupPage(u)", "u" to u) as? JObj ?: emptyMap()
    @Suppress("UNCHECKED_CAST") suspend fun batch(c: String) = (ask("return LookupBatch(c, k)", "c" to c, "k" to key) as? JObj)?.let(::Found)

    /** A cover from the web, ready to keep: at most 1100 on its long side; nothing under 60. */
    suspend fun cover(url: String, other: String? = null): ByteArray? = withContext(Dispatchers.IO) {
        listOfNotNull(url, other).filter { it.isNotEmpty() }.firstNotNullOfOrNull { u -> Net.bytes(u)?.let { d -> host.size(d)?.takeIf { it.first >= 60 && it.second >= 60 }?.let { (w, h) -> if (maxOf(w, h) > 1100) host.cut(d, 0.0, 0.0, w.toDouble(), h.toDouble(), 1100) else d } } }
    }
    /** The ISBN a barcode or a typed text holds: 13 digits from 978 or 979, else 10. */
    fun clean(code: String): String { val s = code.replace("-", "").replace(" ", "")
        return Regex("97[89]\\d{10}").find(s)?.value ?: Regex("\\b\\d{9}[\\dXx]\\b").find(s)?.value?.uppercase() ?: s.filter { it.isDigit() || it in "Xx" }.uppercase() }
}

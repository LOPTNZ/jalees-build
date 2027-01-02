package jalees.reader

import jalees.base.*
import jalees.novels.Db
import jalees.novels.Epub
import jalees.novels.Novels
import jalees.novels.NovelError
import jalees.web.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** A place the words were found: its paragraph, and which one in it (the page marks the same: JR.find). */
class Hit(val chapter: Int, val p: Int, val nth: Int, val before: String, val match: String, val after: String)

/** The words of a novel as they are read: an alef with or without its hamza, a word with its marks; a name his rules changed is found by what the page shows (ReaderServices.swift TextSearch). */
object TextSearch {
    /** letters one for one, each with its place in the text (reader.js fold1) */
    private fun one(c: Char): Char? = when (c) { in 'A'..'Z' -> c + 32; in '\u064B'..'\u065F', '\u0670', '\u0640', '\u200C', '\u200D', '\uFE0E' -> null; in '\u0660'..'\u0669' -> '0' + (c - '\u0660'); 'آ', 'أ', 'إ', 'ٱ' -> 'ا'; 'ى', 'ئ' -> 'ي'; 'ة' -> 'ه'; 'ؤ' -> 'و'; '\u2018', '\u2019' -> '\''; '\u201C', '\u201D' -> '"'; '\u00A0' -> ' '; else -> c }
    fun fold(s: String): Pair<String, IntArray> { val b = StringBuilder(s.length); val at = IntArray(s.length); for (i in s.indices) one(s[i])?.let { at[b.length] = i; b.append(it) }; return b.toString() to at.copyOf(b.length) }
    /** the places of [q] (folded) in one paragraph */
    fun hits(q: String, s: String, chapter: Int, p: Int): List<Hit> { val (t, at) = fold(s); val out = ArrayList<Hit>(); var i = t.indexOf(q); while (i >= 0 && q.isNotEmpty()) { val a = at[i]; val e = i + q.length; val b = if (e < at.size) at[e] else s.length; var s0 = maxOf(0, a - 40); var e0 = minOf(s.length, b + 60)
        // cut between words
        if (s0 > 0) s.indexOf(' ', s0).takeIf { it in s0 until a }?.let { s0 = it + 1 }; if (e0 < s.length) s.lastIndexOf(' ', e0).takeIf { it > b }?.let { e0 = it }
        out.add(Hit(chapter, p, out.size, (if (s0 > 0) "…" else "") + s.substring(s0, a), s.substring(a, b), s.substring(b, e0) + if (e0 < s.length) "…" else "")); i = t.indexOf(q, e) }; return out }
    /** every saved chapter in order, told as they are found; stops when [found] says so */
    suspend fun run(novel: Int, words: String, found: suspend (List<Hit>) -> Boolean) { val q = fold(words.trim()).first; if (q.isEmpty()) return; val epub = Novels.novel(novel)?.source == "epub"; var from = 0
        while (true) { val (hits, n) = withContext(Dispatchers.Default) { if (epub) { val rows = Db.query("SELECT id, url FROM chapters WHERE novel=? ORDER BY idx LIMIT 20 OFFSET ?", novel, from); rows.flatMap { r -> (Novels.stored(r.int("id"))?.readable ?: Epub.plain(r.str("url")).split(Regex("\\s{3,}|\n")).map { it.trim() }).let { l -> val shown = Replacer.apply(l, novel); shown.flatMapIndexed { i, p -> hits(q, p, r.int("id"), i) } } } to rows.size }
            else { /* read in Jalees's translation: the words on the page are the translation's */ val tr = jalees.gemini.Translation.on(novel); val rows = Db.query("SELECT c.id, " + (if (tr) "COALESCE(j.paras, t.paras)" else "t.paras") + " AS paras FROM chapters c JOIN texts t ON t.chapter=c.id" + (if (tr) " LEFT JOIN translations j ON j.chapter=c.id" else "") + " WHERE c.novel=? ORDER BY c.idx LIMIT 60 OFFSET ?", novel, from); rows.flatMap { r -> val l = (Json.parseOrNull(r.str("paras")) as? List<*>)?.mapNotNull { it as? String } ?: emptyList(); Replacer.apply(l, novel).flatMapIndexed { i, p -> if (p.startsWith("\uFFFC")) emptyList() else hits(q, p, r.int("id"), i) } } to rows.size } }
            if (n == 0) return; from += n; if (hits.isNotEmpty() && !found(hits)) return } }
}

/** Fonts he adds, from a file or by their name from Google Fonts, kept inside the app (FontStore). */
object FontFiles {
    /** set by the phone */
    var folder: File? = null
    private fun keep(d: ByteArray, ext: String): String { val n = uid() + "." + ext; File(folder!!.apply { mkdirs() }, n).writeBytes(d); return n }
    fun read(name: String): ByteArray? = folder?.let { File(it, name.replace("/", "")).takeIf { f -> f.exists() }?.readBytes() }
    /** the family's name, as the font itself says it (its «name» table), or null when it is no font */
    fun family(d: ByteArray): String? { fun u16(o: Int): Int { return if (o + 2 > d.size || o < 0) 0 else ((d[o].toInt() and 255) shl 8) or (d[o + 1].toInt() and 255) }; fun u32(o: Int): Long { return (u16(o).toLong() shl 16) or u16(o + 2).toLong() }
        if (d.size < 100 || u32(0) !in listOf(0x00010000L, 0x4F54544FL, 0x74727565L)) return null; for (i in 0 until u16(4)) { val r = 12 + 16 * i; if (u32(r) != 0x6E616D65L) continue; val t = u32(r + 8).toInt(); val strings = t + u16(t + 4); var best: Pair<Int, String>? = null
            for (k in 0 until u16(t + 2)) { val e = t + 6 + 12 * k; val id = u16(e + 6); if (id != 1 && id != 16) continue; val n = u16(e + 8); val o = strings + u16(e + 10); if (o < 0 || o + n > d.size) continue; val s = if (u16(e) == 1) String(d, o, n, Charsets.ISO_8859_1) else String(d, o, n, Charsets.UTF_16BE); val rank = (if (id == 16) 2 else 0) + if (u16(e + 4) == 0x409) 1 else 0; if (s.isNotBlank() && (best == null || rank > best.first)) best = rank to s }; return best?.second }; return null }
    fun file(d: ByteArray, ext: String): UserFont { val f = family(d)?.filter { it != '"' && it != '\\' && it != '\n' } ?: throw NovelError("الملف ما هو خط يقدر جليس يقرأه"); val x = if (ext.lowercase() == "otf") "otf" else "ttf"; return UserFont(f, "@font-face{font-family:\"$f\";src:url(\"/userfonts/${keep(d, x)}\") format(\"${if (x == "otf") "opentype" else "truetype"}\");font-display:block}") }
    suspend fun google(name: String): UserFont = withContext(Dispatchers.IO) { val n = name.trim(); if (n.isEmpty()) throw NovelError("اسم غير صالح"); var css = Net.text("https://fonts.googleapis.com/css2?family=${Net.enc(n).replace("%20", "+")}:wght@400;700&display=swap")?.takeIf { "@font-face" in it } ?: throw NovelError("ما لقيت خط اسمه «{}» في Google Fonts".put(n)); for (u in Regex("url\\((https://fonts\\.gstatic\\.com/[^)]+)\\)").findAll(css).map { it.groupValues[1] }.toSet()) Net.bytes(u)?.let { css = css.replace(u, "/userfonts/" + keep(it, u.substringAfterLast('.', "woff2"))) }; UserFont(n, css) }
}

/** What the app's own addresses give the pages ([Net.HOME]/…), besides their own files: a book's files, a chapter's pictures, his fonts, the library's pictures. On a thread of its own. */
object Served { fun read(address: String): ByteArray? { val p = address.removePrefix(Net.HOME).trimStart('/').substringBefore('?').substringBefore('#'); fun d(s: String): String { return try { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") } catch (_: IllegalArgumentException) { s } }
    return when (p.substringBefore('/')) { "epub" -> p.removePrefix("epub/").let { Epub.file(it.substringBefore('/'), d(it.substringAfter('/', ""))) }; "pic" -> ChapterPictures.read(p); "userfonts" -> FontFiles.read(d(p.removePrefix("userfonts/"))); "img" -> jalees.data.Library.imageBytes(d(p.removePrefix("img/"))); else -> null } } }

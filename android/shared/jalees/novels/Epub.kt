package jalees.novels

import jalees.base.*
import jalees.data.Library
import jalees.library.BookLayer
import jalees.library.Pictures
import jalees.ui.*
import jalees.web.Net
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import java.util.zip.Inflater
import javax.xml.parsers.SAXParserFactory

/** Files out of a ZIP archive (an EPUB is one) without unpacking it to disk. A damaged or hostile file only says so: every place and size is checked against the file first (Zip.swift). */
class Zip(private val ch: SeekableByteChannel) : AutoCloseable {
    class Entry(val name: String, val method: Int, val packed: Long, val size: Long, val at: Long)
    val entries = LinkedHashMap<String, Entry>(); private val lower = HashMap<String, Entry>(); private val all = ch.size()
    private fun bytes(at: Long, n: Int): ByteArray = synchronized(ch) { if (at < 0 || n < 0 || at > all - n) throw bad(); ch.position(at); val b = ByteBuffer.allocate(n); while (b.hasRemaining()) if (ch.read(b) < 0) throw bad(); b.array() }
    private fun bad() = NovelError("الملف تالف")
    private fun ByteArray.u16(o: Int) = if (o < 0 || o > size - 2) 0 else (this[o].toInt() and 0xff) or ((this[o + 1].toInt() and 0xff) shl 8)
    private fun ByteArray.u32(o: Int) = u16(o).toLong() or (u16(o + 2).toLong() shl 16)
    init {
        if (all <= 22) throw NovelError("الملف ناقص"); val tail = minOf(all, 22L + 65_535).toInt(); val t = bytes(all - tail, tail); val e = (tail - 22 downTo 0).firstOrNull { t.u32(it) == 0x06054b50L } ?: throw NovelError("الملف ما هو ملف EPUB سليم")
        val from = t.u32(e + 16); val d = bytes(from, minOf(t.u32(e + 12), all - from, MOST).coerceAtLeast(0).toInt()); var p = 0
        for (i in 0 until t.u16(e + 10)) { if (p > d.size - 46 || d.u32(p) != 0x02014b50L) break; val n = d.u16(p + 28); if (p + 46 + n > d.size) throw bad(); val x = Entry(String(d, p + 46, n, Charsets.UTF_8), d.u16(p + 10), d.u32(p + 20), d.u32(p + 24), d.u32(p + 42)); entries[x.name] = x; lower[x.name.lowercase()] = x; p += 46 + n + d.u16(p + 30) + d.u16(p + 32) }
    }
    /** a file's bytes, by its path inside the archive */
    fun read(name: String): ByteArray {
        val clean = decoded(name); val e = entries[clean] ?: entries[name] ?: lower[clean.lowercase()] ?: throw NovelError("ما لقيت $clean داخل الملف"); val h = bytes(e.at, 30); if (h.u32(0) != 0x04034b50L || e.packed > MOST || e.size > MOST) throw bad(); val raw = bytes(e.at + 30 + h.u16(26) + h.u16(28), e.packed.toInt())
        if (e.method == 0) return if (e.size == e.packed) raw else throw bad(); if (e.method != 8) throw NovelError("طريقة ضغط غير مدعومة")
        // (deflate can't shrink by more than about a thousand times: a bigger claim is a lie meant to eat memory)
        if (e.size > e.packed * 1032) throw bad(); val out = ByteArray(e.size.toInt()); val i = Inflater(true); try { i.setInput(raw); var n = 0; while (n < out.size) { val k = i.inflate(out, n, out.size - n); if (k == 0) break; n += k }; if (n != out.size) throw bad() } catch (_: java.util.zip.DataFormatException) { throw bad() } finally { i.end() }; return out
    }
    override fun close() = ch.close()
    companion object { private const val MOST = 64L * 1024 * 1024 }
}
private fun decoded(s: String) = try { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") } catch (_: IllegalArgumentException) { s }

/** Where a chapter is in its book: files of the reading order, from an element of the first up to (not with) one of the last. */
data class EpubSpec(val files: List<String>, val from: String? = null, val to: String? = null) {
    val encoded get() = files.joinToString("\u001F") + (from?.let { "\u001D$it" } ?: "") + (to?.let { "\u001E$it" } ?: "")
    companion object { fun of(s: String): EpubSpec { val a = s.split("\u001E", limit = 2); val b = a[0].split("\u001D", limit = 2); return EpubSpec(b[0].split("\u001F").filter { it.isNotEmpty() }, b.getOrNull(1)?.ifEmpty { null }, a.getOrNull(1)?.ifEmpty { null }) } }
}

/** EPUB books read from where they are: Jalees keeps only the way to the file, never a second copy. Each is a novel whose source is «epub», so the reader, highlights, notebook and sessions are the same (Epub.swift). */
object Epub {
    class Line(val path: String, val frag: String?, val title: String)
    data class Planned(val spec: EpubSpec, val title: String)

    /** a path inside the book from a folder and a link */
    fun path(base: String, href: String): String { val out = ArrayList<String>(); for (p in (if (base.isEmpty()) "" else "$base/").plus(decoded(href.substringBefore('#'))).split("/")) when (p) { "", "." -> {}; ".." -> out.removeLastOrNull(); else -> out.add(p) }; return out.joinToString("/") }
    private fun folder(p: String) = p.substringBeforeLast('/', "")

    /** The package file: title, author, cover, reading order, and where its contents are. */
    class Opf(d: ByteArray) { var title = ""; var author = ""; var summary = ""; var spine = emptyList<String>(); var nav: String? = null; var ncx: String? = null; var cover: String? = null
        init { class One(val href: String, val type: String, val props: String); val all = LinkedHashMap<String, One>(); val order = ArrayList<String>(); var coverId: String? = null; var toc: String? = null; val text = StringBuilder()
            fun name(l: String?, q: String?) = (q?.ifEmpty { null } ?: l ?: "").substringAfterLast(':')
            try { SAXParserFactory.newInstance().newSAXParser().parse(ByteArrayInputStream(d), object : DefaultHandler() {
                // (nothing outside the file is ever read)
                override fun resolveEntity(p: String?, s: String?) = InputSource(java.io.StringReader(""))
                override fun startElement(u: String?, l: String?, q: String?, a: Attributes) { text.clear(); when (name(l, q)) { "item" -> { val id = a.getValue("id"); val h = a.getValue("href"); if (id != null && h != null) all[id] = One(decoded(h), a.getValue("media-type") ?: "", a.getValue("properties") ?: "") }; "itemref" -> a.getValue("idref")?.let { if (a.getValue("linear") != "no") order.add(it) }; "spine" -> toc = a.getValue("toc"); "meta" -> if (a.getValue("name") == "cover") coverId = a.getValue("content") } }
                override fun characters(c: CharArray, s: Int, n: Int) { text.append(c, s, n) }
                override fun endElement(u: String?, l: String?, q: String?) { val t = text.toString().trim(); when (name(l, q)) { "title" -> if (title.isEmpty()) title = t; "creator" -> if (author.isEmpty()) author = t; "description" -> if (summary.isEmpty()) summary = t.replace(Regex("<[^>]+>"), "") }; text.clear() } }) } catch (_: Exception) { if (all.isEmpty()) throw NovelError("ما قدرت أقرأ فهرس الكتاب") }
            spine = order.mapNotNull { all[it]?.href }; ncx = toc?.let { all[it]?.href } ?: all.values.firstOrNull { it.type == "application/x-dtbncx+xml" }?.href; nav = all.values.firstOrNull { "nav" in it.props }?.href; cover = all.values.firstOrNull { "cover-image" in it.props }?.href ?: coverId?.let { all[it]?.href } } }

    private val opts = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    private fun words(s: String): String { var t = s.replace(Regex("<[^>]+>"), ""); for ((a, b) in listOf("&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&apos;" to "'", "&#39;" to "'", "&nbsp;" to " ")) t = t.replace(a, b); return t.replace(Regex("\\s+"), " ").trim() }
    private fun line(href: String, base: String, title: String): Line? { val p = path(base, href); return if (p.isEmpty() || href.startsWith("#")) null else Line(p, href.substringAfter('#', "").ifEmpty { null }?.let(::decoded), words(title)) }
    /** EPUB 3: the links of its contents, in order (the page list and the landmarks are not chapters) */
    fun fromNav(s: String, base: String): List<Line> { val n = Regex("<nav\\b([^>]*)>(.*?)</nav>", opts).findAll(s).toList(); val x = n.firstOrNull { it.groupValues[1].contains("toc", true) } ?: n.firstOrNull { !Regex("landmarks|page-list", RegexOption.IGNORE_CASE).containsMatchIn(it.groupValues[1]) } ?: return emptyList(); return Regex("<a\\b[^>]*?href\\s*=\\s*[\"']([^\"']*)[\"'][^>]*>(.*?)</a>", opts).findAll(x.groupValues[2]).mapNotNull { line(it.groupValues[1], base, it.groupValues[2]) }.toList() }
    /** EPUB 2: the points of its NCX, in reading order */
    fun fromNcx(s: String, base: String) = Regex("<navLabel>\\s*<text>(.*?)</text>\\s*</navLabel>\\s*<content[^>]*src\\s*=\\s*[\"']([^\"']*)[\"']", opts).findAll(s).mapNotNull { line(it.groupValues[2], base, it.groupValues[1]) }.toList()

    /** Chapters from the contents: each line starts one, and the files up to the next belong to it; a line into the middle of a file splits it there; what comes before the first is «البداية»; one with nothing in it joins the next. With no contents the files are gathered until each chapter has some 2,500 letters. */
    fun plan(spine: List<String>, toc: List<Line>, size: (String) -> Int): List<Planned> {
        if (spine.isEmpty()) return emptyList(); val index = HashMap<String, Int>(); spine.forEachIndexed { i, p -> index.putIfAbsent(p, i) }
        class At(val i: Int, val frag: String?, val title: String); val l = ArrayList<At>(); for (e in toc) { val i = index[e.path] ?: continue; val last = l.lastOrNull(); if (last != null && (i < last.i || i == last.i && (e.frag == null || e.frag == last.frag))) continue; l.add(At(i, e.frag, e.title)) }
        val out = ArrayList<Planned>()
        if (l.isEmpty()) { var f = ArrayList<String>(); var have = 0; for (p in spine) { f.add(p); have += size(p); if (have >= 2500) { out.add(Planned(EpubSpec(f), "")); f = ArrayList(); have = 0 } }; if (f.isNotEmpty()) { if (have < 600 && out.isNotEmpty()) out[out.size - 1] = out.last().let { Planned(EpubSpec(it.spec.files + f), "") } else out.add(Planned(EpubSpec(f), "")) }; return out }
        val a0 = l[0]; if (a0.i > 0 || a0.frag != null) out.add(Planned(EpubSpec(spine.subList(0, if (a0.frag != null) a0.i + 1 else a0.i).toList(), null, a0.frag), "البداية"))
        for ((k, a) in l.withIndex()) { val b = l.getOrNull(k + 1); val (files, to) = if (b == null) spine.drop(a.i) to null else if (b.i == a.i) listOf(spine[a.i]) to b.frag else if (b.frag == null) spine.subList(a.i, b.i).toList() to null else spine.subList(a.i, b.i + 1).toList() to b.frag; out.add(Planned(EpubSpec(files, a.frag, to), a.title)) }
        for (k in out.size - 2 downTo 0) { val c = out[k]; val n = out[k + 1]; if (c.spec.from == null && c.spec.to == null && n.spec.from == null && c.spec.files.sumOf(size) == 0) { out[k + 1] = n.copy(spec = n.spec.copy(files = c.spec.files + n.spec.files)); out.removeAt(k) } }
        return out
    }
    /** a page's letters after its body begins, spaces as one, and a share for its pictures */
    fun letters(d: ByteArray): Int { val s = d.toString(Charsets.UTF_8).let { t -> val i = Regex("<body[\\s/>]", RegexOption.IGNORE_CASE).find(t)?.range?.first ?: 0; t.substring(i) }; var n = 0; var space = true; var pics = false; var i = 0
        fun at(w: String) = s.regionMatches(i, w, 0, w.length, true)
        fun ends(k: Int) = i + k >= s.length || s[i + k] <= ' ' || s[i + k] == '/' || s[i + k] == '>'
        while (i < s.length) { val c = s[i]
            if (c == '<') { if (at("<img") && ends(4) || at("<image") && ends(6) || at("<svg:image")) pics = true; for (w in listOf("script", "style")) if (at("<$w") && ends(w.length + 1)) { i = s.indexOf("</$w", i + 1, true).let { if (it < 0) s.length else it }; break }; i = s.indexOf('>', i).let { if (it < 0) s.length else it + 1 }; if (!space) { n++; space = true }; continue }
            if (c <= ' ') { if (!space) { n++; space = true } } else { if (!c.isLowSurrogate()) n++; space = false }; i++ }
        if (space && n > 0) n--; return n + if (pics) 200 else 0 }

    // the file, kept where it is

    private class Opened(val zip: Zip, val ref: String, val stamp: Pair<Long, Long>)
    private val opened = HashMap<String, Opened>()
    fun id(n: Novel) = n.url.removePrefix("epub:")
    private fun open(ref: String) = Zip(host.channel(ref) ?: throw NovelError("ما قدرت أفتح ملف الكتاب. لو انتقل أو انحذف، أضفه من جديد من «إضافة ← كتاب EPUB من ملفاتك» ويرجع لمكانك."))
    /** kept open; opened again when the file was changed meanwhile */
    fun zip(id: String): Zip = synchronized(opened) { val ref = Db.get("epub.$id") ?: throw NovelError("ما لقيت مكان الملف"); val now = host.stamp(ref); opened[id]?.let { if (it.ref == ref && it.stamp == now) return it.zip; try { it.zip.close() } catch (_: Exception) {}; opened.remove(id) }; val z = open(ref); opened[id] = Opened(z, ref, now); z }
    /** a picture or another file of a book, for the pages that show it */
    fun file(id: String, path: String): ByteArray? = try { zip(id).read(path) } catch (_: Exception) { null }

    private class Made(val title: String, val author: String, val summary: String, val plan: List<Planned>, val cover: ByteArray?)
    private fun make(name: String, z: Zip): Made { val at = Regex("full-path\\s*=\\s*\"([^\"]+)\"").find(z.read("META-INF/container.xml").toString(Charsets.UTF_8))?.groupValues?.get(1) ?: throw NovelError("الملف ما هو EPUB"); val o = Opf(z.read(at)); val base = folder(at); if (o.spine.isEmpty()) throw NovelError("ما لقيت فصول تنقرأ في هذا الملف"); fun text(p: String) = try { z.read(p).toString(Charsets.UTF_8) } catch (_: NovelError) { "" }
        var toc = o.nav?.let { val p = path(base, it); fromNav(text(p), folder(p)) } ?: emptyList(); if (toc.isEmpty()) toc = o.ncx?.let { val p = path(base, it); fromNcx(text(p), folder(p)) } ?: emptyList(); val sizes = HashMap<String, Int>()
        return Made(o.title.ifEmpty { name.substringBeforeLast('.') }, o.author, o.summary, plan(o.spine.map { path(base, it) }, toc) { p -> sizes.getOrPut(p) { try { letters(z.read(p)) } catch (_: NovelError) { 0 } } }, o.cover?.let { c -> try { z.read(path(base, c)) } catch (_: NovelError) { null } }) }

    private val adding = HashSet<String>()
    /** A file he chose: a book with its contents as chapters. The same file again opens the book it made; a book whose file was lost (moved, or a backup from another phone) finds it again. */
    fun add(name: String, ref: String) { if (!adding.add(ref)) return; ui.launch { val say = launch { delay(700); Toasts.shared.say("أقرأ الكتاب…") }
        try { val b = bring(name, ref); BookLayer.open(b); Toasts.shared.say("انضاف «${Library.state.book(b)?.title}»") } catch (e: CancellationException) { throw e } catch (e: Exception) { Toasts.shared.say((e as? NovelError)?.say ?: "ما قدرت أفتح ملف الكتاب") } finally { say.cancel(); adding.remove(ref) } } }
    /** its book in the library */
    suspend fun bring(name: String, ref: String): String {
        val same = "epubsame.$name|${host.stamp(ref).first}"; Db.get(same)?.toIntOrNull()?.let(Novels::novel)?.let { if (it.source == "epub") { Db.set("epub.${id(it)}", ref); return NovelShelf.adopt(it) } }
        val m = withContext(Dispatchers.IO) { open(ref).use { make(name, it) } }
        Novels.list.firstOrNull { n -> n.source == "epub" && n.title == m.title && n.total == m.plan.size && withContext(Dispatchers.IO) { try { zip(id(n)); false } catch (_: Exception) { true } } }?.let { Db.set("epub.${id(it)}", ref); Db.set(same, "${it.id}"); return NovelShelf.adopt(it) }
        val id = java.util.UUID.randomUUID().toString(); Db.set("epub.$id", ref); var n = 0
        Db.together { n = Db.run("INSERT INTO novels(source,url,title,author,summary,status,total,added,updated) VALUES('epub',?,?,?,?,?,?,?,?)", "epub:$id", m.title, m.author, m.summary, "مكتملة", m.plan.size, secs(), secs()).toInt(); m.plan.forEachIndexed { i, c -> Db.run("INSERT OR IGNORE INTO chapters(novel,idx,num,title,url) VALUES(?,?,?,?,?)", n, i, "", c.title.ifEmpty { "القسم ${i + 1}" }, "epub:$id/" + c.spec.encoded) } }
        Novels.reload(); val x = Novels.novel(n) ?: throw NovelError("ما انحفظ الكتاب"); Db.set(same, "$n"); val b = NovelShelf.adopt(x); Library.changeBook(b) { it.edit("structure" to units(m.plan.map { p -> p.title })) }
        if (Library.state.book(b)?.cover == null) m.cover?.let { c -> host.size(c)?.let { (w, h) -> Library.changeBook(b) { it.edit("cover" to Library.putImage(c), "coverRatio" to w.toDouble() / h, "color" to Pictures.average(c)) } } }; return b
    }
    /** chapters when its contents call them so («الفصل 3 - …», «Chapter 3»), sections otherwise */
    fun units(titles: List<String>): String { val t = titles.filter { it.isNotEmpty() }; return if (t.isNotEmpty() && t.count { Regex("^\\s*(الفصل|فصل|chapter|ch\\.?)\\s*[0-9٠-٩]+", RegexOption.IGNORE_CASE).containsMatchIn(it) } * 2 >= t.size) "chapters" else "sections" }

    // reading

    private const val LOOK = "_look"; private const val VERSION = 2
    /** a kept section that has the book's own look and its lines; one kept with less is read once more from its book */
    fun whole(t: Text) = t.breaks != null && t.paras.lastOrNull()?.takeIf { it.startsWith(Text.NOTES) }?.let { Json.obj(it.removePrefix(Text.NOTES))?.optStr(LOOK)?.let(Json::obj)?.int("v", 1) ?: 0 }?.let { it >= VERSION } == true
    private fun spec(url: String) = url.removePrefix("epub:").let { it.substringBefore('/') to EpubSpec.of(it.substringAfter('/', "")) }
    private fun address(id: String, path: String) = "${Net.HOME}/epub/$id/" + path.split("/").joinToString("/") { Net.enc(it) }
    /** a section's words without its markup, to look for a name in */
    fun plain(url: String): String { val (id, s) = spec(url); return s.files.joinToString(" ") { file(id, it)?.toString(Charsets.UTF_8)?.replace(Regex("<[^>]+>"), " ") ?: "" } }

    /** A chapter as paragraphs, drawn with the book's own stylesheets so each keeps its look; notes ride as the last one. */
    suspend fun text(c: Chapter): Text {
        val (id, s) = spec(c.url); val z = withContext(Dispatchers.IO) { zip(id) }; val all = ArrayList<String>(); val breaks = ArrayList<Int>(); val notes = LinkedHashMap<String, Any?>(); var title = ""; val lookP = LinkedHashMap<String, Any?>(); var lookT: Any? = null; var lookF = ""; val fonts = ArrayList<JObj>(); var looked = false
        for ((i, p) in s.files.withIndex()) { val html = withContext(Dispatchers.IO) { try { z.read(p).toString(Charsets.UTF_8) } catch (e: NovelError) { if (i == 0) throw NovelError("ما انفتح القسم من الكتاب"); null } } ?: continue
            val frag = listOfNotNull(if (i == 0) s.from?.let { "jfrom=" + Net.enc(it) } else null, if (i == s.files.size - 1) s.to?.let { "jto=" + Net.enc(it) } else null).joinToString("&"); val url = address(id, p) + if (frag.isEmpty()) "" else "#$frag"
            val d = drawn(html, url) ?: Sources.obj("epub", "chapter", html, url); if (i == 0) title = d.str("title"); val own = d.obj("notes").filterValues { (it as? String)?.isNotEmpty() == true }.toMutableMap()
            // notes kept in other files: each is opened once, and asked for all its own
            d.objs("refs").mapNotNull { r -> val h = r.str("href"); val f = h.substringAfter('#', ""); if (f.isEmpty() || r["k"] == null) null else Triple(if (h.startsWith("#")) p else path(folder(p), h), decoded(f), Json.num(r.num("k"))) }.groupBy { it.first }.forEach { (o, l) -> val t = withContext(Dispatchers.IO) { file(id, o) }?.toString(Charsets.UTF_8) ?: return@forEach
                val found = try { Sources.obj("epub", "notes", t, address(id, o) + "#" + l.map { it.second }.distinct().joinToString(",") { Net.enc(it) }).obj("notes") } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyMap() }; for ((_, f, k) in l) found.str(f).takeIf { it.isNotEmpty() }?.let { own[k] = it } }
            d.optObj("look")?.let { k -> looked = true; if (i == 0) lookT = k["t"]; if (lookF.isEmpty()) lookF = k.str("f"); for (f in k.objs("fonts")) if (fonts.none { it["u"] == f["u"] && it["w"] == f["w"] }) fonts.add(f); for ((n, v) in k.obj("p")) n.toIntOrNull()?.let { lookP["${it + all.size}"] = v } }
            // the k-th mark of the chapter is still notes["k"], over all its files
            val before = all.sumOf { x -> x.count { it == Text.MARK[0] } }; for ((k, v) in own) k.toIntOrNull()?.let { notes["${it + before}"] = v }; for (b in d.arr("breaks")) (b as? Number)?.let { breaks.add(it.toInt() + all.size) }; all.addAll(d.strs("paras")) }
        if (looked) notes[LOOK] = Json.write(jobj("p" to lookP, "t" to lookT, "f" to lookF, "fonts" to fonts, "v" to VERSION)); if (notes.isNotEmpty()) all.add(Text.NOTES + Json.write(notes)); return Text(title, all.ifEmpty { listOf(" ") }, 0, breaks)
    }
    private suspend fun drawn(html: String, url: String): JObj? = try { @Suppress("UNCHECKED_CAST") (jalees.web.engine?.run("return await SourceRunRendered(site, fn, html, url)", jobj("site" to "epub", "fn" to "chapter", "html" to html, "url" to url)) as? JObj)?.takeIf { it["paras"] is List<*> } } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
}

/** «رواية من أداتك»: a folder made by Novel Scraper (config.json, cache/chapter_NNNN.json, the cover): a novel with every chapter already saved (NovelArchive.swift). */
interface Folder { val name: String; fun list(path: String): List<String>; fun open(path: String): ByteArray? }
object Archive {
    class One(val n: Int, val num: String, val title: String, val url: String, val paras: List<String>)
    class Got(val title: String, val author: String, val summary: String, val series: String, val cover: ByteArray?, val chapters: List<One>)
    private fun Folder.json(p: String) = open(p)?.toString(Charsets.UTF_8)?.let(Json::obj)
    fun read(f: Folder): Got { val c = f.json("config.json") ?: emptyMap(); val files = f.list("cache").filter { it.startsWith("chapter_") && it.endsWith(".json") }.sorted(); if (files.isEmpty()) throw NovelError("ما لقيت فصول في هالمجلد (مجلد cache فيه ملفات chapter_….json)"); val out = ArrayList<One>()
        for (x in files) { val o = f.json("cache/$x") ?: continue; var p = (if (o["paragraphs"] is List<*>) o.strs("paragraphs") else o.objs("blocks").filter { it.str("type") != "image" }.map { it.str("text") }).map { it.trim() }.filter { it.isNotEmpty() }; if (p.isEmpty()) continue; val n = x.drop(8).takeWhile { it.isDigit() }.toIntOrNull() ?: (out.size + 1); var t = o.str("title"); var num = o.str("number").trim()
            // «01: قرمزي.» is number 1 and the title «قرمزي.»
            Regex("^\\s*([\\d٠-٩]+)\\s*[:：.\\-–—]\\s*").find(t)?.let { if (num.isEmpty()) num = it.groupValues[1].trimStart('0', '٠').ifEmpty { "0" }; t = t.substring(it.range.last + 1) }; if (num.isEmpty()) num = "$n"
            // the first line is often the heading again
            if (t.isNotEmpty() && p[0].contains(t) && p[0].length < t.length + 12) p = p.drop(1); out.add(One(n, num, t.trim(), o.str("url"), p)) }
        if (out.isEmpty()) throw NovelError("الملفات موجودة بس ما فيها نص"); return Got(c.str("novel_title").ifEmpty { f.name }, c.str("novel_author"), c.str("novel_description"), c.str("series_url").ifEmpty { c.str("start_url") }, listOf("cover.png", "cover.jpg", "cover.jpeg", "cover.webp").firstNotNullOfOrNull(f::open), out) }
    /** its book, and whether it was here before */
    fun keep(g: Got): Pair<String, Boolean> { val key = "archive://" + g.series.ifEmpty { g.title }; Novels.byUrl(key)?.let { return NovelShelf.adopt(it) to true }; var id = 0
        Db.together { id = Db.run("INSERT INTO novels(source,url,title,author,cover,summary,status,total,added,updated) VALUES('archive',?,?,?,'',?,'مكتملة',?,?,?)", key, g.title, g.author, g.summary, g.chapters.size, secs(), secs()).toInt(); g.chapters.forEachIndexed { i, c -> val x = Db.run("INSERT INTO chapters(novel,idx,num,title,url) VALUES(?,?,?,?,?)", id, i, c.num, c.title, if (c.url.isEmpty()) "$key#${c.n}" else c.url + "#archive").toInt(); if (x != 0) Novels.keep(x, Text(c.title, c.paras, 0, emptyList())) } }
        Novels.reload(); val b = NovelShelf.adopt(Novels.novel(id) ?: throw NovelError("ما انحفظ الكتاب")); g.cover?.let { c -> host.size(c)?.let { (w, h) -> Library.changeBook(b) { it.edit("cover" to Library.putImage(c), "coverRatio" to w.toDouble() / h, "color" to Pictures.average(c)) } } }; NovelShelf.sync(id); return b to false }
    fun bring(f: Folder) { Toasts.shared.say("أقرأ الأرشيف…"); ui.launch { try { val g = withContext(Dispatchers.IO) { read(f) }; val (b, old) = keep(g); BookLayer.open(b); val n = g.chapters.size; Toasts.shared.say(if (old) "«${g.title}» مستورد من قبل" else "انضافت «${g.title}»: ".tr + "$n " + Words.kept(n).tr) } catch (e: CancellationException) { throw e } catch (e: Exception) { Toasts.shared.say((e as? NovelError)?.say ?: "ما قدرت أقرأ المجلد") } } }
}

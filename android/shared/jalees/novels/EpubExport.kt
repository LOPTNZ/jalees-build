package jalees.novels

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.data.Library
import jalees.library.*
import jalees.reader.ChapterPictures
import jalees.reader.ReaderSettings
import jalees.reader.Replacer
import jalees.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.text.Normalizer
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** «تصدير EPUB»: the novel (all of it, what is on the phone, or a range) as one EPUB in the shape of his Novel Scraper's: the chapter's number large over its title with a thin rule, the words counted at its end, a cover page, and contents by the site's volumes or in hundreds (EpubExport.swift). */
object EpubExport {
    class Options(val scope: String = "all", val from: Int = 1, val to: Int = 1, /** volumes, hundreds, none */ val by: String = "volumes")
    /** the chapters from one number to another as the novel numbers them (a number it has none of: that place in the list), whichever is typed first */
    fun range(l: List<Chapter>, from: Int, to: Int): IntRange { if (l.isEmpty()) return IntRange.EMPTY; fun at(n: Int, last: Boolean): Int { val i = if (last) l.indexOfLast { it.num == "$n" } else l.indexOfFirst { it.num == "$n" }; return if (i >= 0) i else (n - 1).coerceIn(0, l.size - 1) }; val a = at(minOf(from, to), false); val b = at(maxOf(from, to), true); return minOf(a, b)..maxOf(a, b) }
    fun safe(s: String) = s.replace(Regex("[<>:\"/\\\\|?*]"), "").replace(Regex("\\s+"), " ").trim(' ', '.').ifEmpty { "Novel" }
    private class Item(val id: String, val file: String, val title: String, val volume: String)

    /** Builds it into [out]; [say] hears how far it is. How many chapters would not come. */
    suspend fun build(n: Novel, o: Options, out: File, say: (String) -> Unit): Int { val all = Novels.chapters(n.id); val list = when (o.scope) { "saved" -> all.filter { it.saved }; "range" -> all.slice(range(all, o.from, o.to)); else -> all }; if (list.isEmpty()) throw NovelError("ما فيه فصول تنصدّر")
        val texts = HashMap<Int, Text>(); if (n.source != "sample") withContext(Dispatchers.IO) { for (c in list) Novels.stored(c.id)?.let { texts[c.id] = it } }; var failed = 0; var done = texts.size; val todo = list.filter { it.id !in texts }
        // what his server holds comes in a few requests, and the site gives the rest, four at a time
        if (todo.isNotEmpty() && Server.usable && n.fromSite) { say("آخذ الفصول من سيرفرك"); for (c in todo) if (c.id !in texts && !c.locked && Server.usable && !Server.skips(c.id)) { Server.fill(c, todo.filter { it.id !in texts && !it.locked }.map { it.id }).forEach { id -> Novels.stored(id)?.let { texts[id] = it } }; done = texts.size; say("أجهّز الفصول: $done من ${list.size}") } }
        val four = Semaphore(4); coroutineScope { for (c in todo.filter { it.id !in texts }) launch { four.withPermit { val t = try { Novels.text(c, n.source) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }; if (t == null) failed++ else texts[c.id] = t; done++; if (done % 10 == 0 || done == list.size) say("أجهّز الفصول: $done من ${list.size}") } } }
        if (failed >= list.size) throw NovelError("ما نزل أي فصل، تأكد من الاتصال وحاول مرة ثانية"); say("أكتب الملف"); val one = ReaderSettings.prefs.oneSpeech
        withContext(Dispatchers.IO) { ZipOutputStream(out.outputStream().buffered()).use { z ->
            fun add(name: String, d: ByteArray, plain: Boolean = false) { val e = ZipEntry(name); if (plain) { e.method = ZipEntry.STORED; e.size = d.size.toLong(); e.compressedSize = d.size.toLong(); e.crc = CRC32().apply { update(d) }.value }; z.putNextEntry(e); z.write(d); z.closeEntry() }; fun add(name: String, s: String) = add(name, s.toByteArray())
            add("mimetype", "application/epub+zip".toByteArray(), true); add("META-INF/container.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\"><rootfiles><rootfile full-path=\"OEBPS/content.opf\" media-type=\"application/oebps-package+xml\"/></rootfiles></container>")
            // (the fonts Kindle reads, when this copy of the app has them)
            val fonts = listOf(Triple("thmanyahseriftext-Regular", "body", 400), Triple("thmanyahseriftext-Bold", "body", 700), Triple("thmanyahserifdisplay-Bold", "display", 700)).filter { (f, _, _) -> host.asset("www/fonts/$f.otf")?.also { add("OEBPS/style/fonts/$f.otf", it) } != null }; add("OEBPS/style/style.css", css(fonts))
            val cover = Library.imageBytes(Library.state.book(n.book)?.cover)?.let { c -> host.size(c)?.let { (w, h) -> host.cut(c, 0.0, 0.0, w.toDouble(), h.toDouble(), 1600) } }; if (cover != null) add("OEBPS/images/cover.jpg", cover, true); add("OEBPS/cover_page.xhtml", coverPage(n, cover != null))
            val items = ArrayList<Item>(); val pics = ArrayList<String>()
            for ((i, c) in list.withIndex()) { ensureActive(); val own = texts[c.id] ?: continue; val t = jalees.gemini.Translation.shown(own, c); var p = Replacer.apply(t.readable, n.id); if (one) p = unify(p); val here = ArrayList<Pair<Int, String>>()
                // the translator's pictures where they stood, as JPEG: Kindle reads no WebP
                ChapterPictures.list(own.paras).forEachIndexed { k, (at, u) -> ChapterPictures.data(u, c.url)?.let { d -> host.size(d)?.let { (w, h) -> host.cut(d, 0.0, 0.0, w.toDouble(), h.toDouble(), 1600) } }?.let { val f = "images/chap_${i + 1}_${k + 1}.jpg"; add("OEBPS/$f", it, true); pics.add(f); here.add(at to f) } }
                val title = if (t !== own) t.title else c.title.ifEmpty { t.title }; val file = "chap_${i + 1}.xhtml"; add("OEBPS/$file", chapter(if (c.numbered) c.label else null, title.ifEmpty { c.label }, p, t.breaks ?: emptyList(), here)); items.add(Item("chap_${i + 1}", file, if (c.numbered) (if (title.isEmpty()) c.label else "${c.label} - $title") else title.ifEmpty { c.label }, c.volume)); if (i % 50 == 0) withContext(Dispatchers.Main) { say("أكتب الملف: ${i + 1} من ${list.size}") } }
            val groups: List<Pair<String, List<Item>>> = if (o.by == "volumes" && items.map { it.volume }.toSet().size > 1) items.fold(ArrayList<Pair<String, ArrayList<Item>>>()) { a, x -> if (a.lastOrNull()?.first == x.volume) a.last().second.add(x) else a.add(x.volume to arrayListOf(x)); a } else if (o.by != "none" && items.size > 150) items.chunked(100).map { "${it.first().title}  -  ${it.last().title}" to it } else emptyList()
            add("OEBPS/nav.xhtml", nav(items, groups)); add("OEBPS/toc.ncx", ncx(n, items, groups)); add("OEBPS/content.opf", opf(n, items, fonts.map { it.first }, cover != null, pics)) } }
        return failed }
    /** the signs of speech one way, as the reading page writes them (speech.js) */
    private suspend fun unify(p: List<String>): List<String> = try { (jalees.web.engine?.run("return window.Speech ? Speech.unify(p) : p", jobj("p" to p)) as? List<*>)?.mapNotNull { it as? String }?.takeIf { it.size == p.size } } catch (e: CancellationException) { throw e } catch (_: Exception) { null } ?: p

    /** (what XML does not allow is dropped: it would make a reader refuse the whole page) */
    private fun esc(s: String) = s.filter { it == '\t' || it == '\n' || it == '\r' || it in ' '..'\uFFFD' }.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun page(title: String, body: String) = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<!DOCTYPE html>\n<html dir=\"rtl\" lang=\"ar\" xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\">\n<head><meta charset=\"utf-8\"/><title>${esc(title)}</title><link rel=\"stylesheet\" href=\"style/style.css\" type=\"text/css\"/></head>\n<body>\n$body\n</body>\n</html>"
    private fun chapter(number: String?, title: String, paras: List<String>, breaks: List<Int>, pics: List<Pair<Int, String>>): String { val b = StringBuilder(if (number != null) "<h2 class=\"chapter-number\">${esc(number)}</h2>\n<p class=\"chapter-title\">${esc(title)}</p>\n" else "<h2 class=\"chapter-number\">${esc(title)}</h2>\n").append("<hr class=\"chapter-divider\"/>\n"); var words = 0
        fun pictures(r: IntRange) { for ((i, f) in pics) if (i in r) b.append("<div class=\"picture\"><img src=\"$f\" alt=\"\"/></div>\n") }
        paras.forEachIndexed { i, p -> pictures(i..i); if (i in breaks) b.append("<hr class=\"scene\"/>\n"); val t = Normalizer.normalize(p, Normalizer.Form.NFC).trim(); if (p.startsWith("\uFFFC") || t.isEmpty()) return@forEachIndexed; words += t.split(Regex("\\s+")).size; b.append("<p>${esc(t)}</p>\n") }; pictures(paras.size..Int.MAX_VALUE)
        b.append("<p class=\"word-count\">عدد الكلمات \u200F ${Words.n0(words.toDouble())}</p>"); return page(if (number != null) "$number - $title" else title, b.toString()) }
    private fun coverPage(n: Novel, pic: Boolean) = page(n.title, "<div class=\"cover-page\">" + (if (pic) "<div class=\"cover-image\"><img src=\"images/cover.jpg\" alt=\"\"/></div>" else "") + "<h1>${esc(n.title)}</h1>" + (if (n.author.isEmpty()) "" else "<div class=\"author\">${esc(n.author)}</div>") + "<div class=\"meta\">Compiled on ${Words.dkey(now())} — جَليس</div></div>")
    private fun css(fonts: List<Triple<String, String, Int>>): String { val back = "\"Amiri\", \"Traditional Arabic\", \"Arial\", serif"
        return fonts.joinToString("") { (f, k, w) -> "@font-face {\n    font-family: \"${if (k == "display") "NovelDisplayFont" else "NovelBodyFont"}\";\n    src: url(\"fonts/$f.otf\") format(\"opentype\");\n    font-weight: $w;\n    font-style: normal;\n}\n" } + """
@page { margin: 5pt; }
body { direction: rtl; text-align: right; font-family: $back; line-height: 1.8; padding: 3%; background-color: #fdfaf3; color: #111111; word-wrap: break-word; overflow-wrap: break-word; word-break: break-word; }
h1, h2 { text-align: center; color: #6b3e26; margin-bottom: 1.5em; font-weight: bold; }
.chapter-number { text-align: center; color: #6b3e26; font-size: 1.9em; font-weight: bold; margin-top: 0; margin-bottom: 0.35em; }
.chapter-title { text-align: center; font-size: 1em; font-weight: bold; margin-top: 0; margin-bottom: 1em; }
.chapter-divider { border: 0; border-top: 1px solid #6b3e26; width: 55%; margin: 0 auto 1.8em auto; opacity: 0.45; }
hr.scene { border: 0; border-top: 1px solid currentColor; width: 4.5em; margin: 1.7em auto; opacity: 0.3; }
p { text-align: justify; text-justify: inter-word; margin-bottom: 1.2em; margin-top: 0; word-wrap: break-word; overflow-wrap: break-word; word-break: break-word; }
.word-count { text-align: center; color: #888888; font-size: 0.85em; margin-top: 2em; }
.picture { text-align: center; margin: 1.2em 0; }
.picture img { max-width: 100%; max-height: 90vh; height: auto; }
.cover-page { text-align: center; padding-top: 12%; }
.cover-image img { max-width: 70%; max-height: 55vh; height: auto; }
.cover-page h1 { font-size: 2em; color: #6b3e26; }
.cover-page .author { font-size: 1.2em; color: #444444; margin-top: 1em; }
.cover-page .meta { font-size: 0.85em; color: #888888; margin-top: 3em; }
nav ol { list-style: none; padding-right: 1em; }
""" + if (fonts.isEmpty()) "" else "body, p, .word-count { font-family: \"NovelBodyFont\", $back; }\nh1, h2, h3, .chapter-number, .chapter-title { font-family: \"${if (fonts.any { it.second == "display" }) "NovelDisplayFont" else "NovelBodyFont"}\", \"NovelBodyFont\", $back; }\n" }
    private fun nav(items: List<Item>, groups: List<Pair<String, List<Item>>>): String { fun li(x: Item): String { return "<li><a href=\"${x.file}\">${esc(x.title)}</a></li>" }; return page("المحتويات", "<nav epub:type=\"toc\" id=\"toc\"><h1>المحتويات</h1><ol>" + (if (groups.isEmpty()) items.joinToString("", transform = ::li) else groups.joinToString("") { (n, l) -> "<li><a href=\"${l[0].file}\">${esc(n.ifEmpty { l[0].title })}</a><ol>${l.joinToString("", transform = ::li)}</ol></li>" }) + "</ol></nav>") }
    private fun ncx(n: Novel, items: List<Item>, groups: List<Pair<String, List<Item>>>): String { var k = 0; fun point(title: String, file: String, inside: () -> String = { "" }): String { val i = ++k; return "<navPoint id=\"np$i\" playOrder=\"$i\"><navLabel><text>${esc(title)}</text></navLabel><content src=\"$file\"/>${inside()}</navPoint>" }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<ncx xmlns=\"http://www.daisy.org/z3986/2005/ncx/\" version=\"2005-1\"><head><meta name=\"dtb:uid\" content=\"jalees-${n.id}\"/></head>\n<docTitle><text>${esc(n.title)}</text></docTitle><navMap>" + (if (groups.isEmpty()) items.joinToString("") { point(it.title, it.file) } else groups.joinToString("") { (t, l) -> point(t.ifEmpty { l[0].title }, l[0].file) { l.joinToString("") { point(it.title, it.file) } } }) + "</navMap></ncx>" }
    private fun opf(n: Novel, items: List<Item>, fonts: List<String>, cover: Boolean, pics: List<String>): String { val m = "<item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/><item id=\"ncx\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/><item id=\"style\" href=\"style/style.css\" media-type=\"text/css\"/><item id=\"cover_page\" href=\"cover_page.xhtml\" media-type=\"application/xhtml+xml\"/>" + (if (cover) "<item id=\"cover\" href=\"images/cover.jpg\" media-type=\"image/jpeg\" properties=\"cover-image\"/>" else "") + fonts.withIndex().joinToString("") { (i, f) -> "<item id=\"font_$i\" href=\"style/fonts/$f.otf\" media-type=\"font/otf\"/>" } + pics.withIndex().joinToString("") { (i, f) -> "<item id=\"pic_$i\" href=\"$f\" media-type=\"image/jpeg\"/>" } + items.joinToString("") { "<item id=\"${it.id}\" href=\"${it.file}\" media-type=\"application/xhtml+xml\"/>" }
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"uid\" dir=\"rtl\" xml:lang=\"ar\">\n<metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\">\n<dc:identifier id=\"uid\">jalees-${n.id}-${secs().toLong()}</dc:identifier>\n<dc:title>${esc(n.title)}</dc:title><dc:language>ar</dc:language>\n" + (if (n.author.isEmpty()) "" else "<dc:creator>${esc(n.author)}</dc:creator>\n") + (if (n.summary.isEmpty()) "" else "<dc:description>${esc(n.summary)}</dc:description>\n") + "<dc:contributor>جَليس</dc:contributor>\n<meta property=\"dcterms:modified\">${java.time.Instant.now().toString().take(19)}Z</meta>\n" + (if (cover) "<meta name=\"cover\" content=\"cover\"/>\n" else "") + "</metadata>\n<manifest>$m</manifest>\n<spine toc=\"ncx\" page-progression-direction=\"rtl\"><itemref idref=\"cover_page\"/><itemref idref=\"nav\"/>${items.joinToString("") { "<itemref idref=\"${it.id}\"/>" }}</spine>\n</package>" }

    fun ask(n: Novel) = Over.sheet { Sheet(n, it) }
    @Composable private fun Sheet(n: Novel, close: () -> Unit) { val all = remember { Novels.chapters(n.id) }; val saved = all.count { it.saved }; var scope by remember { mutableStateOf("all") }; var by by remember { mutableStateOf("volumes") }; var from by remember { mutableStateOf("1") }; var to by remember { mutableStateOf(all.lastOrNull { it.numbered }?.num?.substringBefore('.') ?: "${all.size}") }; var say by remember { mutableStateOf<String?>(null) }; var note by remember { mutableStateOf("") }; var job by remember { mutableStateOf<Job?>(null) }
        fun start() { say = "أبدأ"; note = ""; job = ui.launch { val f = File(host.cache, "share/" + safe(n.title) + ".epub").apply { parentFile?.mkdirs() }; try { val lost = build(n, Options(scope, from.toIntOrNull() ?: 1, to.toIntOrNull() ?: 1, by), f) { say = it }; if (lost > 0) note = "{} ما نزلت وما دخلت الملف".put(Words.cnt(lost, Measure.Chapter.forms)); host.shareFile(f, "application/epub+zip") } catch (e: CancellationException) { throw e } catch (e: Exception) { Toasts.shared.say("تعذّر إنشاء الملف: ".tr + ((e as? NovelError)?.say ?: e.message ?: "").tr) } finally { say = null } } }
        SheetPage("تصدير EPUB", close) { Hint("ملف EPUB بشكل أداتك: خط ثمانية، رقم الفصل فوق عنوانه، وعدد الكلمات آخر كل فصل. يروح لتطبيق «الملفات» أو كيندل."); Label("الفصول"); Seg(listOf("all" to "كلها (${all.size})", "saved" to "المحمّل ($saved)", "range" to "من إلى"), scope) { scope = it }
            if (scope == "range") { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { for ((t, v, set) in listOf(Triple("من الفصل", from) { x: String -> from = x }, Triple("إلى الفصل", to) { x: String -> to = x })) Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) { Label(t); Field(v, { set(typedNumber(it)) }, "1", keys = KeyboardOptions(keyboardType = KeyboardType.Number), label = t) } }; if (all.isNotEmpty()) range(all, from.toIntOrNull() ?: 1, to.toIntOrNull() ?: 1).let { r -> Plain(Words.cnt(r.last - r.first + 1, Measure.Chapter.forms) + " · " + all[r.first].line + " ← " + all[r.last].line, body(12.5, color = L.ink2), lines = 2) } }
            if (scope == "all" && saved < all.size) Hint(if (Server.on) "الفصول اللي مو على جوالك (${all.size - saved}) تجي من سيرفرك دفعة وحدة، واللي ما عنده من الموقع." else "الفصول غير المحمّلة (${all.size - saved}) تنجاب من الموقع أول، وتبقى محفوظة بعدها.")
            Label("المحتويات"); Seg(listOf("volumes" to "مثل المجلدات", "hundreds" to "كل 100 فصل", "none" to "قائمة وحدة"), by) { by = it }; if (note.isNotEmpty()) T(note, body(13.5, Medium)); val s = say; if (s != null) { Busy(s); JButton("إيقاف", small = true) { job?.cancel(); say = null } } else JButton("إنشاء الملف", Modifier.fillMaxWidth(), primary = true, icon = Ic.BookClosed) { start() } } }
}

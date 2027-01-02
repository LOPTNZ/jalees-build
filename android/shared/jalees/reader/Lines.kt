package jalees.reader

import jalees.base.*
import jalees.novels.*
import jalees.web.Net
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Base64

/** The lines a site draws between scenes, kept beside a chapter's text as the paragraphs they stand before. A copy saved before they were known learns them when it is opened: from his server for the whole novel at once, else from its own page (SceneLines.swift). */
object SceneLines {
    /** the lines of one copy on another (a word fixed, a paragraph added): each before the same words, or after the words that were before it */
    fun align(breaks: List<Int>, from: List<String>, to: List<String>): List<Int> { if (from == to) return breaks.filter { it in 1 until to.size }; val at = HashMap<String, ArrayList<Int>>(); to.forEachIndexed { i, p -> at.getOrPut(p) { ArrayList() }.add(i) }
        fun near(p: String, i: Int) = at[p]?.minByOrNull { Math.abs(it - i) }
        return breaks.filter { it in from.indices && it > 0 }.mapNotNull { b -> (near(from[b], b) ?: near(from[b - 1], b - 1)?.plus(1))?.takeIf { it in 1 until to.size } }.distinct().sorted() }
    private val asked = HashMap<Int, Double>(); private val refused = HashSet<Int>()
    class Learnt(val breaks: List<Int>, /** the copy on the phone had lost most of its words, and was replaced */ val text: Boolean)
    /** What opening this chapter teaches about it; null: nothing new. */
    suspend fun learn(c: Chapter, n: Novel): Learnt? { if (!n.fromSite) return null; val t = Novels.stored(c.id) ?: return null; if (t.breaks != null) { if ((asked[n.id] ?: 0.0) < secs() - 600) server(n, null); return null }
        server(n, c); Novels.stored(c.id)?.breaks?.let { return Learnt(it, false) }; return site(c, n, t) }
    private suspend fun server(n: Novel, now: Chapter?) { if (!Server.usable) return; val want = Db.query("SELECT c.id, c.url, t.paras FROM chapters c JOIN texts t ON t.chapter=c.id WHERE c.novel=? AND t.breaks IS NULL ORDER BY c.idx < ?, c.idx LIMIT 1000", n.id, now?.idx ?: 0); if (want.isEmpty()) return; asked[n.id] = secs()
        val got = Server.lines(n.url, want.map { it.str("url") }, now?.url); if (got.isEmpty()) return
        // (counted in a copy with as many paragraphs: the same text)
        Db.together { for (w in want) got[w.str("url")]?.let { (b, k) -> if (k == ((Json.parseOrNull(w.str("paras")) as? List<*>)?.size ?: -1)) keep(w.int("id"), b) } } }
    private fun keep(c: Int, b: List<Int>) = Db.run("UPDATE texts SET breaks=? WHERE chapter=?", Json.write(b), c)
    /** quietly: never through a site's check, never twice for a page that would not answer */
    private suspend fun site(c: Chapter, n: Novel, have: Text): Learnt? { if (c.id in refused || Db.get("chapter.source.${c.id}") != null || Fetcher.wants(hostOf(c.url))) return null; val f = try { Novels.fetch(c, n.source) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }; val b = f?.breaks; if (b == null) { refused.add(c.id); return null }
        val new = f.paras.sumOf { it.length }; if (new > 1000 && have.paras.sumOf { it.length } * 3 < new) { Novels.keep(c.id, f); return Learnt(b, true) }; val l = align(b, f.paras, have.paras); keep(c.id, l); return Learnt(l, false) }
}

/** The pictures a translator put in a chapter: its last paragraph is «￼pics:[[before which paragraph, address], …]». They are kept, and the page asks for them through the app, as the chapter's own page would (ChapterPictures.swift). */
object ChapterPictures {
    fun list(p: List<String>): List<Pair<Int, String>> { val l = p.lastOrNull()?.takeIf { it.startsWith(Text.PICS) } ?: return emptyList(); return (Json.parseOrNull(l.removePrefix(Text.PICS)) as? List<*>)?.mapNotNull { x -> val a = x as? List<*> ?: return@mapNotNull null; val i = (a.getOrNull(0) as? Number)?.toInt() ?: return@mapNotNull null; val u = a.getOrNull(1) as? String ?: return@mapNotNull null; if (u.startsWith("http")) i to u else null } ?: emptyList() }
    private fun b64(s: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(s.toByteArray())
    fun address(u: String, chapter: String) = "${Net.HOME}/pic/${b64(u)}/${b64(chapter)}"
    fun forPage(p: List<String>, chapter: String) = list(p).map { (i, u) -> listOf(i, address(u, chapter)) }
    private fun plain(s: String) = try { Base64.getUrlDecoder().decode(s).toString(Charsets.UTF_8) } catch (_: IllegalArgumentException) { null }
    /** set by the phone: what can always come again */
    var folder: File? = null
    private fun file(u: String) = folder?.let { File(it.apply { mkdirs() }, java.security.MessageDigest.getInstance("SHA-1").digest(u.toByteArray()).joinToString("") { b -> "%02x".format(b) }) }
    /** The picture an address of the page's («pic/…/…») stands for: from the phone, or its site (12 MB at most, and only a picture). On a thread of its own. */
    fun read(path: String): ByteArray? { val p = path.removePrefix("pic/").split("/"); if (p.size != 2) return null; val u = plain(p[0])?.takeIf { it.startsWith("http") } ?: return null; return data(u, plain(p[1]) ?: return null) }
    fun data(u: String, chapter: String): ByteArray? { val f = file(u); f?.takeIf { it.exists() }?.let { return it.readBytes() }; val d = Net.bytes(u, chapter)?.takeIf { it.size < 12_000_000 && jalees.ui.host.size(it) != null } ?: return null; f?.writeBytes(d); return d }
    /** a chapter saved to be read with no network: its pictures too */
    fun save(p: List<String>, chapter: String) { val l = list(p); if (l.isNotEmpty() && folder != null) jalees.ui.ui.launch { withContext(Dispatchers.IO) { for ((_, u) in l) data(u, chapter) } } }
    val bytes get() = folder?.listFiles()?.sumOf { it.length() } ?: 0L
    fun clear() { folder?.listFiles()?.forEach { it.delete() } }
}

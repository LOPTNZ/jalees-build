package jalees.novels

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import jalees.base.*
import jalees.ui.ui
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** The novels kept on the phone: their chapters, their text, where he is in each (Novels.swift). */
object Novels {
    var list by mutableStateOf(emptyList<Novel>()); private set
    /** turns with every change to chapters, so a page that shows them reads again */
    var turn by mutableIntStateOf(0); private set
    private val loading = HashMap<Int, Deferred<Text>>(); private var ahead: Job? = null
    private const val SAVED = "SELECT c.*, (SELECT 1 FROM texts t WHERE t.chapter=c.id) AS saved FROM chapters c"

    fun open() {
        // novels only looked at go after two days, so browsing leaves nothing behind
        Db.run("DELETE FROM novels WHERE (book IS NULL OR book='') AND source NOT IN ('sample','epub','archive') AND added < ? AND NOT EXISTS (SELECT 1 FROM history h WHERE h.novel=novels.id) AND NOT EXISTS (SELECT 1 FROM chapters c JOIN texts t ON t.chapter=c.id WHERE c.novel=novels.id)", secs() - 2 * 86_400)
        reload()
    }
    fun reload() { list = Db.query("SELECT * FROM novels ORDER BY COALESCE(opened, added) DESC").map(::Novel); turn++ }
    fun touched() { turn++ }
    fun novel(id: Int) = Db.one("SELECT * FROM novels WHERE id=?", id)?.let(::Novel)
    fun byUrl(u: String) = Db.one("SELECT * FROM novels WHERE url=?", u)?.let(::Novel)
    /** (an EPUB he added is all on the phone: every section counts as saved) */
    fun chapters(n: Int): List<Chapter> { val whole = novel(n)?.source == "epub"; return Db.query("$SAVED WHERE c.novel=? ORDER BY c.idx", n).map { Chapter(it, whole) } }
    fun chapter(id: Int) = Db.one("$SAVED WHERE c.id=?", id)?.let { Chapter(it) }

    fun clean(raw: String): String { var s = raw.trim(); if (!s.startsWith("http", true)) s = "https://$s"; return s.substringBefore('#') }

    class Added(val novel: Novel, /** the chapter the link was of */ val at: Int?)
    /** A novel from its link, or a chapter's: its page and whole list read, then kept. */
    suspend fun add(raw: String, say: (String) -> Unit = {}): Added {
        var url = clean(raw); val site = Sources.of(url) ?: "generic"; var from: String? = null
        if (!Sources.isSeries(site, url)) { say("أدوّر على صفحة الرواية من الفصل"); val s = Sources.run(site, "seriesUrl", Fetcher.html(url), url) as? String; if (s.isNullOrEmpty()) throw NovelError.parse("series link"); from = url; url = clean(s) }
        fun at(n: Int) = from?.let { Db.one("SELECT idx FROM chapters WHERE novel=? AND url=?", n, it)?.int("idx") }
        byUrl(url)?.let { return Added(it, at(it.id)) }
        // his server first: a novel in its archive comes whole, without reading the site
        val served = Server.novel(url); say(if (served != null) "آخذ الرواية من سيرفرك" else "أقرأ صفحة الرواية"); val info: JObj; val rows: List<JObj>
        if (served != null) { info = served; rows = served.objs("rows") } else {
            info = try { Sources.obj(site, "series", Fetcher.html(url), url) } catch (e: NovelError) { throw if (site == "generic" && !e.blocked && e.code == 0) NovelError("جليس ما يعرف هالموقع، وحاول يقرأه لحاله وما قدر. جرّب رابط صفحة الرواية نفسها (اللي فيها قائمة الفصول).") else e }
            if (info.str("title").isEmpty()) throw NovelError.parse("title"); rows = allRows(site, info.objs("rows"), info.strs("listPages"), url, say)
        }
        if (rows.isEmpty()) throw NovelError.empty()
        var id = 0; var already: Novel? = null
        Db.together {
            // (the same address may have been added meanwhile)
            already = byUrl(url); if (already != null) return@together
            id = Db.run("INSERT INTO novels(source,url,title,author,cover,summary,status,total,added,updated,translator,genres) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)", site, url, info.str("title"), info.optStr("author"), info.optStr("cover"), info.optStr("summary"), info.optStr("status"), rows.size, secs(), secs(), info.optStr("translator"), info.strs("genres").joinToString("|")).toInt()
            if (id != 0) rows.forEachIndexed { i, r -> put(r, id, i) }
        }
        reload(); already?.let { return Added(it, at(it.id)) }; val n = novel(id) ?: throw NovelError.parse("save"); if (Server.on) ui.launch { try { Server.follow(listOf(url)) } catch (_: Exception) {} }
        return Added(n, at(id))
    }
    fun put(r: JObj, novel: Int, idx: Int, found: Double? = null) = Db.run("INSERT OR IGNORE INTO chapters(novel,idx,num,title,url,volume,date,found,locked) VALUES(?,?,?,?,?,?,?,?,?)", novel, idx, r.optStr("num"), r.optStr("title"), r.str("url"), r.optStr("volume"), r.optStr("date"), found, if (r.bool("locked")) 1 else 0)

    /** Every page of the list, four at a time, oldest chapter first. Its addresses are the definition's word: only pages of the novel's own site, 300 at most. */
    suspend fun allRows(site: String, first: List<JObj>, pages: List<String>, near: String, say: (String) -> Unit): List<JObj> {
        val p = pages.take(1) + pages.drop(1).filter { Fetcher.allowed(it, near) }.take(299); val out = first.toMutableList(); val seen = first.map { it.str("url") }.toMutableSet()
        for (b in (1 until p.size).chunked(4)) { say("قائمة الفصول: صفحة ${b.last() + 1} من ${p.size}"); val got = coroutineScope { b.map { i -> async { Fetcher.html(p[i]) } }.awaitAll() }; b.forEachIndexed { k, i -> for (r in Sources.rows(site, "list", got[k], p[i])) if (r.str("url").isNotEmpty() && seen.add(r.str("url"))) out.add(r) } }
        return out.reversed()
    }

    /** The newest page of its list: chapters not known are put at the end. How many came. */
    suspend fun refresh(n: Novel): Int {
        if (!n.fromSite) return 0; val page = Fetcher.html(n.url); val info = Sources.obj(n.source, "series", page, n.url); var added = 0
        Db.together { val known = Db.query("SELECT url FROM chapters WHERE novel=?", n.id).map { it.str("url") }.toMutableSet(); var idx = (Db.one("SELECT MAX(idx) AS m FROM chapters WHERE novel=?", n.id)?.optNum("m")?.toInt() ?: -1) + 1; val at = secs()
            for (r in info.objs("rows").reversed()) { val u = r.str("url"); if (u.isNotEmpty() && known.add(u)) { put(r, n.id, idx++, at); added++ } }
            Db.run("UPDATE novels SET total=(SELECT COUNT(*) FROM chapters WHERE novel=?), updated=?, status=? WHERE id=?", n.id, at, info.str("status").ifEmpty { n.status }, n.id) }
        reload(); val c = info.str("cover")
        // the cover kept was the site's own picture (its logo): the novel's takes its place
        if (c.isNotEmpty() && c != n.cover && (n.cover.isEmpty() || n.cover == Regex("property=\"og:image\"\\s+content=\"([^\"]+)\"").find(page)?.groupValues?.get(1))) { Db.run("UPDATE novels SET cover=? WHERE id=?", c, n.id); if (n.book.isNotEmpty()) NovelShelf.cover(n.book, c, true) }
        return added
    }
    /** Every novel of his from a site, three at a time. How many chapters came. */
    suspend fun checkAll(say: (String) -> Unit = {}): Int {
        val l = list.filter { it.fromSite && it.book.isNotEmpty() }; var found = 0; var done = 0; var worked = 0; val three = Semaphore(3)
        coroutineScope { for (n in l) launch { three.withPermit { val k = try { refresh(n) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }; done++; if (k != null) { worked++; found += k; if (k > 0) NovelShelf.sync(n.id) }; say("أفحص رواياتك: $done من ${l.size}") } } }
        // (with no connection every one failed: not counted as a check)
        if (worked > 0 || l.isEmpty()) Db.set("updates.checked", secs().toString()); return found
    }

    // the library's side

    fun link(n: Int, book: String) { Db.run("UPDATE novels SET book=? WHERE id=?", book, n); reload() }
    /** the same chapter again within the hour only moves its time */
    fun history(novel: Int, chapter: Int) { val l = Db.one("SELECT id, chapter, at FROM history ORDER BY at DESC LIMIT 1"); if (l != null && l.int("chapter") == chapter && secs() - l.num("at") < 3600) Db.run("UPDATE history SET at=? WHERE id=?", secs(), l.int("id")) else Db.run("INSERT INTO history(novel, chapter, at) VALUES(?,?,?)", novel, chapter, secs()) }
    fun read(ids: List<Int>, on: Boolean) { if (ids.isEmpty()) return; Db.together { for (i in ids) Db.run("UPDATE chapters SET read=? WHERE id=?", if (on) 1 else 0, i) }; touched() }
    fun undownload(ids: List<Int>) { if (ids.isEmpty()) return; Db.together { for (i in ids) Db.run("DELETE FROM texts WHERE chapter=?", i) }; touched() }

    // text

    fun stored(c: Int): Text? { val r = Db.one("SELECT title,paras,removed,breaks FROM texts WHERE chapter=?", c) ?: return null; val p = (Json.parseOrNull(r.str("paras")) as? List<*>)?.mapNotNull { it as? String } ?: return null; if (p.isEmpty()) return null; return Text(r.str("title"), p, r.int("removed"), r.optStr("breaks")?.let { (Json.parseOrNull(it) as? List<*>)?.mapNotNull { b -> (b as? Number)?.toInt() } }) }
    /** a copy that does not know its lines never takes away what the same copy knew */
    fun keep(c: Int, t: Text) { val p = Json.write(t.paras); val lines = t.breaks?.let(Json::write)
        // (Android 8 to 10 have an SQLite from before «ON CONFLICT … DO UPDATE»; what he asked to keep on the phone, `kept`, stays as it is)
        if (Db.one("SELECT chapter FROM texts WHERE chapter=?", c) == null) Db.run("INSERT INTO texts(chapter,title,paras,removed,fetched,breaks) VALUES(?,?,?,?,?,?)", c, t.title, p, t.removed, secs(), lines)
        else Db.run("UPDATE texts SET title=?, removed=?, fetched=?, breaks=CASE WHEN ? IS NULL AND paras=? THEN breaks ELSE ? END, paras=? WHERE chapter=?", t.title, t.removed, secs(), lines, p, lines, p, c)
        Db.run("UPDATE chapters SET words=? WHERE id=?", t.words, c); if (t.paras.lastOrNull()?.startsWith(Text.PICS) == true) jalees.reader.ChapterPictures.save(t.paras, Db.one("SELECT url FROM chapters WHERE id=?", c)?.str("url") ?: "") }

    /** The chapter's text: what is on the phone, else his server's, else the site's (kept then), else another site's or his server reading it. */
    suspend fun text(c: Chapter, source: String, again: Boolean = false): Text {
        // (a WTR-LAB chapter kept with the site's marks where names belong, «※6〓», is asked for again, once a run)
        val marked = source == "wtrlab" && !again && c.id !in retried && stored(c.id)?.let(::namesMissing) == true; if (marked) retried.add(c.id)
        if (!again && !marked && source != "sample") stored(c.id)?.let { if (source != "epub" || Epub.whole(it)) return it }
        val d = loading[c.id] ?: ui.async(SupervisorJob()) { val t = when { source == "sample" -> Sample.text(c); source == "epub" -> Epub.text(c); source == "archive" -> throw NovelError("هذا الفصل مو في الأرشيف المستورد"); !again && SiteTranslation.address(c.url, source, c.novel) == c.url -> Server.text(c)?.takeIf { !namesMissing(it) } ?: fetch(c, source); else -> fetch(c, source) }; keep(c.id, t); touched(); t }.also { loading[c.id] = it }
        try { return d.await() } catch (e: CancellationException) { throw e } catch (e: Exception) {
            // (a fresh copy was asked for and did not come: the one kept stays as it is)
            if (again && stored(c.id) != null) throw e; if (marked) stored(c.id)?.let { return it }
            if (source !in listOf("epub", "archive", "sample")) { Mirrors.text(c)?.let { keep(c.id, it); return it }; Server.text(c, false)?.let { keep(c.id, it); return it } }; throw e
        } finally { if (loading[c.id] === d) loading.remove(c.id) }
    }
    private val retried = HashSet<Int>()
    /** WTR-LAB writes a number between two signs where a name goes («※4⛬», since the end of 2026 «※6〓» too); a chapter kept while Jalees did not know the newer one has them in its text. */
    fun namesMissing(t: Text) = t.paras.any { '※' in it && Regex("※\\d+[^\\x00-\\x7F]").containsMatchIn(it) }
    /** From its own page on the site; nothing is kept. */
    suspend fun fetch(c: Chapter, source: String): Text {
        var html = Fetcher.html(c.url); val asked = SiteTranslation.address(c.url, source, c.novel); var d = Sources.obj(source, "chapter", html, asked); var hops = 0
        // the definition asks for another address, and reads its answer: only of the chapter's own site
        while (hops++ < 3) { val f = d.optObj("fetch") ?: break; val u = f.str("url"); if (u.isEmpty()) break; if (!Fetcher.allowed(u, c.url)) throw NovelError.blocked(); html = Fetcher.html(u, f.str("method", "GET"), f["json"], f.optObj("form"), f.obj("headers").mapValues { it.value.toString() }); d = Sources.obj(source, "chapter", html, asked) }
        val p = d.strs("paras"); if (p.isEmpty()) throw NovelError.empty(); return Text(d.str("title"), p, d.int("removed"), d.arr("breaks").mapNotNull { (it as? Number)?.toInt() })
    }
    /** The next few, quietly, so turning to them is at once. */
    fun prepare(at: Int, l: List<Chapter>, source: String, count: Int = 5) { ahead?.cancel(); val want = l.drop(at + 1).take(count).filter { !it.saved }; if (want.isEmpty()) return
        ahead = ui.launch { for (c in want) { try { text(c, source) } catch (e: CancellationException) { throw e } catch (e: NovelError) { if (e.blocked) return@launch } catch (_: Exception) {}; delay(400) } } }

    // his place

    fun place(novel: Int, chapter: Int, p: Int, o: Double) { Db.run("UPDATE novels SET cur_chapter=?, cur_p=?, cur_o=?, opened=? WHERE id=?", chapter, p, o, secs(), novel); Db.run("UPDATE chapters SET pos_p=?, pos_o=? WHERE id=?", p, o, chapter); NovelShelf.moved(novel, chapter) }
    fun placeIn(c: Int): Pair<Int, Double>? { val r = Db.one("SELECT pos_p, pos_o FROM chapters WHERE id=?", c) ?: return null; val p = r.int("pos_p"); val o = r.num("pos_o"); return if (p > 0 || o > 0.02) p to o else null }
    /** Where a chapter opens when it is come to: where he stopped in it, but the start of one read to its end. */
    fun opening(c: Chapter): Pair<Int, Double>? { val at = placeIn(c.id) ?: return null; if (!c.read) return at; val n = stored(c.id)?.paras?.size ?: return at; return if ((at.first + 1.0) / n > 0.75) null else at }
    fun before(c: Chapter) = Db.one("SELECT id FROM chapters WHERE novel=? AND idx<? ORDER BY idx DESC LIMIT 1", c.novel, c.idx)?.int("id")

    // a backup: each novel, its list, what was read and where he stopped (its texts come again from the site)

    fun export(): List<JObj> = Db.query("SELECT * FROM novels WHERE source != 'sample'").map { n -> jobj(*listOf("source", "url", "title", "author", "cover", "summary", "status", "book", "translator", "genres").map { it to n.str(it) }.toTypedArray(), "added" to n.num("added"), "curURL" to (Db.one("SELECT url FROM chapters WHERE id=?", n.int("cur_chapter"))?.str("url") ?: ""), "curP" to n.int("cur_p"), "curO" to n.num("cur_o"),
        "chapters" to Db.query("SELECT id,idx,num,title,url,volume,date,read FROM chapters WHERE novel=? ORDER BY idx", n.int("id")).map { c -> listOf(c.int("idx"), c.str("num"), c.str("title"), c.str("url"), c.str("volume"), c.str("date"), c.int("read"), c.int("id")) }) }
    /** One already here takes the backup's reading and book; its texts stay. Each chapter's number in the backup, with its number here. */
    fun import(l: List<JObj>): Map<Int, Int> { val moved = HashMap<Int, Int>(); for (n in l) { val u = n.str("url"); if (u.isEmpty()) continue; val have = byUrl(u)?.id; val chs = n.arr("chapters").mapNotNull { it as? List<*> }.filter { it.size >= 7 }; fun i(v: Any?) = (v as? Number)?.toInt() ?: (v as? String)?.toIntOrNull() ?: 0
        Db.together { val id = have ?: Db.run("INSERT INTO novels(source,url,title,author,cover,summary,status,total,added,updated,translator,genres) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)", n.str("source"), u, n.str("title"), n.optStr("author"), n.optStr("cover"), n.optStr("summary"), n.optStr("status"), chs.size, n.num("added", secs()), secs(), n.optStr("translator"), n.optStr("genres")).toInt(); if (id == 0) return@together
            Db.run("UPDATE novels SET book=?, updated=? WHERE id=?", n.str("book"), secs(), id)
            for (c in chs) { Db.run("INSERT OR IGNORE INTO chapters(novel,idx,num,title,url,volume,date,read) VALUES(?,?,?,?,?,?,?,?)", id, i(c[0]), c[1], c[2], c[3] as? String ?: "", c[4], c[5], i(c[6])); if (have != null) Db.run("UPDATE chapters SET read=? WHERE novel=? AND url=?", i(c[6]), id, c[3] as? String ?: "") }
            n.str("curURL").takeIf { it.isNotEmpty() }?.let { Db.one("SELECT id FROM chapters WHERE novel=? AND url=?", id, it) }?.let { Db.run("UPDATE novels SET cur_chapter=?, cur_p=?, cur_o=? WHERE id=?", it.int("id"), n.int("curP"), n.num("curO"), id) }
            if (chs.any { it.size > 7 }) { val here = Db.query("SELECT id, url FROM chapters WHERE novel=?", id).associate { it.str("url") to it.int("id") }; for (c in chs) if (c.size > 7) here[c[3]]?.let { moved[i(c[7])] = it } } } }
        reload(); return moved }
}

/** A site that gives each chapter in more than one machine translation: which one he wants, for each novel. */
object SiteTranslation {
    val choices = mapOf("wtrlab" to listOf("ai" to "ذكاء اصطناعي", "web" to "قوقل"))
    fun get(n: Int, source: String) = Db.get("translate.$n") ?: choices[source]?.first()?.first ?: ""
    fun set(n: Int, v: String) = Db.set("translate.$n", v)
    /** as the definition reads it: his choice after a # when it is not the site's own (never sent to the site) */
    fun address(u: String, source: String, n: Int): String { val first = choices[source]?.first()?.first ?: return u; val v = get(n, source); return if (v == first || v.isEmpty()) u else u + (if ("#" in u) "&" else "#") + "jt=" + v }
}

/** The same novel on other sites: for a chapter missing or broken on its own (Mirrors.swift). */
object Mirrors {
    data class Mirror(val source: String, val url: String)
    fun of(n: Int) = Db.query("SELECT source, url FROM mirrors WHERE novel=?", n).map { Mirror(it.str("source"), it.str("url")) }
    private fun key(n: Int, u: String) = "mirror.rows.$n.$u"
    suspend fun series(raw: String, say: (String) -> Unit = {}): Triple<String, String, Pair<JObj, List<JObj>>> { var u = Novels.clean(raw); val site = Sources.of(u) ?: "generic"; if (!Sources.isSeries(site, u)) u = Novels.clean(Sources.run(site, "seriesUrl", Fetcher.html(u), u) as? String ?: throw NovelError.parse("series link"))
        say("أقرأ صفحة الرواية"); val i = Sources.obj(site, "series", Fetcher.html(u), u); val r = Novels.allRows(site, i.objs("rows"), i.strs("listPages"), u, say); if (r.isEmpty()) throw NovelError.empty(); return Triple(site, u, i to r) }
    suspend fun add(n: Novel, raw: String, say: (String) -> Unit): String { val (site, u, x) = series(raw, say); if (u == n.url) throw NovelError("هذا نفس المصدر الأساسي"); Db.run("INSERT OR REPLACE INTO mirrors(novel, source, url) VALUES(?,?,?)", n.id, site, u); cache(n.id, u, x.second); return Sources.list().firstOrNull { it.id == site }?.name ?: site }
    /** Moved for good: chapters matched by their numbers keep what he read, saved and marked; the old site becomes a backup source. */
    suspend fun move(n: Novel, raw: String, say: (String) -> Unit) { val (site, u, x) = series(raw, say); if (u == n.url) throw NovelError("هذا نفس المصدر الأساسي"); Novels.byUrl(u)?.let { if (it.book.isNotEmpty()) throw NovelError("هذي الرواية من ذاك الموقع موجودة في مكتبتك") else Db.run("DELETE FROM novels WHERE id=?", it.id) }; val (info, rows) = x
        val old = Novels.chapters(n.id); val by = old.mapNotNull { c -> value(c.num)?.let { it to c } }.toMap(); val used = HashSet<Int>()
        Db.together { Db.run("UPDATE chapters SET idx=-idx-1000000 WHERE novel=?", n.id)
            rows.forEachIndexed { i, r -> val c = value(r.str("num"))?.let { by[it] }?.takeIf { used.add(it.id) }; if (c != null) Db.run("UPDATE chapters SET idx=?, num=?, title=?, url=?, volume=?, date=?, locked=? WHERE id=?", i, r.optStr("num"), r.optStr("title"), r.str("url"), r.optStr("volume"), r.optStr("date"), if (r.bool("locked")) 1 else 0, c.id) else Novels.put(r, n.id, i) }
            // (a chapter the new site has not stays at the end when something of his is on it, else it goes)
            val mine = jalees.data.Library.state.book(n.book)?.let { b -> (b.marks + b.bmarks).map { it.int("ch") }.toSet() } ?: emptySet(); var at = rows.size; for (c in old) if (c.id !in used) { if (c.read || c.saved || c.id in mine) Db.run("UPDATE chapters SET idx=? WHERE id=?", at++, c.id) else Db.run("DELETE FROM chapters WHERE id=?", c.id) }
            Db.run("UPDATE novels SET source=?, url=?, status=?, total=(SELECT COUNT(*) FROM chapters WHERE novel=?), updated=? WHERE id=?", site, u, info.str("status").ifEmpty { n.status }, n.id, secs(), n.id); Db.run("DELETE FROM mirrors WHERE novel=? AND url=?", n.id, u); Db.run("INSERT OR REPLACE INTO mirrors(novel, source, url) VALUES(?,?,?)", n.id, n.source, n.url) }
        Novels.reload() }
    fun remove(n: Int, u: String) { Db.run("DELETE FROM mirrors WHERE novel=? AND url=?", n, u); Db.set(key(n, u), null) }
    private fun cache(n: Int, u: String, r: List<JObj>): List<JObj> = r.map { jobj("num" to it.str("num"), "url" to it.str("url"), "title" to it.str("title")) }.also { Db.set(key(n, u), Json.write(jobj("at" to secs(), "rows" to it))) }
    private suspend fun rows(n: Int, m: Mirror, want: String): List<JObj> { Db.get(key(n, m.url))?.let(Json::obj)?.let { o -> if (secs() - o.num("at") < 86_400 && o.objs("rows").any { same(it.str("num"), want) }) return o.objs("rows") }; return cache(n, m.url, series(m.url).third.second) }
    /** the same number by its value: a side chapter «12.5» is not chapter 125 */
    fun same(a: String, b: String): Boolean { val x = value(a); return x != null && x == value(b) }
    fun value(s: String): Double? = Regex("[0-9]+(\\.[0-9]+)?").find(s.map { if (it in '٠'..'٩') '0' + (it - '٠') else if (it == '٫' || it == ',') '.' else it }.joinToString(""))?.value?.toDoubleOrNull()
    /** The chapter from the first of them that has its number, or null. */
    suspend fun text(c: Chapter, only: Mirror? = null): Text? { for (m in only?.let(::listOf) ?: of(c.novel)) try { val r = rows(c.novel, m, c.num).firstOrNull { same(it.str("num"), c.num) } ?: continue; return Novels.fetch(c.copy(url = r.str("url")), m.source) } catch (e: CancellationException) { throw e } catch (_: Exception) {}; return null }
}

/** A novel that comes with the app, for its pictures and checks (never made on a usual launch). */
object Sample {
    var source: () -> String = { "[]" }
    fun ensure(): Novel { Db.one("SELECT * FROM novels WHERE source='sample'")?.let { return Novel(it) }; var id = 0
        Db.together { id = Db.run("INSERT INTO novels(source,url,title,author,cover,summary,status,total,added) VALUES('sample','sample://novel','حارس المكتبة الأخيرة','جليس','','رواية قصيرة تجريبية تجي مع التطبيق عشان نجرّب القارئ بدون إنترنت.','مكتملة',40,?)", secs()).toInt(); val t = listOf("الباب الذي لا يُفتح", "رائحة الورق القديم", "خريطة بلا شمال", "ضيف منتصف الليل", "الرف السابع"); for (i in 0 until 40) Db.run("INSERT INTO chapters(novel,idx,num,title,url) VALUES(?,?,?,?,?)", id, i, "${i + 1}", t[i % 5], "sample://chapter/${i + 1}") }
        Novels.reload(); return Novels.novel(id)!! }
    fun text(c: Chapter): Text { val base = (Json.parseOrNull(source()) as? List<*>)?.mapNotNull { it as? String }?.ifEmpty { null } ?: listOf("نص تجريبي."); return Text(c.title, (0 until base.size * 3).map { base[(it + c.idx) % base.size] }, 0, emptyList()) }
}

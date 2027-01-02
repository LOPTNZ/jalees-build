package jalees.novels

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import jalees.base.*
import jalees.reader.ReaderSettings
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.OffsetDateTime

/** Names for commenters (CommenterNames.swift; the same scheme as server/names.js). A site often gives only an id for the writer: each gets a stable, distinct, natural name, the same on every novel of that site, and never changed. A scope is a site, or «site/novel» where the comments carry no stable id. */
object Commenters {
    /** FNV-1a over the UTF-8 bytes, as the server does, so both walk the same candidates */
    fun fnv(s: String): UInt { var h = 0x811c9dc5u; for (b in s.toByteArray()) h = (h xor (b.toInt() and 255).toUInt()) * 0x01000193u; return h }
    private fun pools(lang: String) = if (lang == "en") NamePools.enFirst to NamePools.enSecond else NamePools.arFirst to NamePools.arSecond
    /** the [k]th for a key: 0 a first name alone, 1…40 with a family name, then with a number too */
    fun candidate(lang: String, key: String, k: Int): String { val (a, b) = pools(lang); val first = a[(fnv("$key#$k") % a.size.toUInt()).toInt()]; if (k == 0) return first; val n = first + " " + b[(fnv("$key~$k") % b.size.toUInt()).toInt()]; return if (k <= 40) n else "$n ${k - 39}" }
    fun pick(lang: String, key: String, used: Set<String>): String { for (k in 0 until 100_000) candidate(lang, key, k).let { if (it !in used) return it }; return candidate(lang, key, 100_000) + " ${secs().toLong()}" }

    private val kept = HashMap<String, HashSet<String>>()
    fun forget() { kept.clear(); asked = false }
    private fun ensure() { if (Db.one("SELECT 1 AS x FROM sqlite_master WHERE name='commenter_renames'") != null) return; Db.run("CREATE TABLE IF NOT EXISTS commenter_names(scope TEXT NOT NULL, author TEXT NOT NULL, name TEXT NOT NULL, PRIMARY KEY(scope, author))"); Db.run("CREATE UNIQUE INDEX IF NOT EXISTS commenter_names_unique ON commenter_names(scope, name)"); Db.run("CREATE TABLE IF NOT EXISTS commenter_renames(scope TEXT NOT NULL, old TEXT NOT NULL, new TEXT NOT NULL, PRIMARY KEY(scope, old))") }
    private fun used(scope: String) = kept.getOrPut(scope) { Db.query("SELECT name FROM commenter_names WHERE scope=?", scope).mapTo(HashSet()) { it.str("name") } }
    /** a name whose first word left the pools (a man the app called Suad was wrong) */
    fun isRetired(n: String) = n.substringBefore(' ') in NamePools.retired
    /** A stored name as it reads now: one given here from a retired first name is given again, once; one that came from the server takes the server's new name; else its first name is swapped for a man's chosen by the old name. */
    fun current(who: String, scopes: List<String>, lang: String = "ar"): String { if (!isRetired(who)) return who; ensure()
        for (s in scopes) { Db.one("SELECT new FROM commenter_renames WHERE scope=? AND old=?", s, who)?.str("new")?.takeIf { it.isNotEmpty() }?.let { return it }; val a = Db.one("SELECT author FROM commenter_names WHERE scope=? AND name=?", s, who)?.str("author") ?: continue; val n = pick(lang, "$s|$a", used(s)); Db.run("UPDATE commenter_names SET name=? WHERE scope=? AND author=?", n, s, a); Db.run("INSERT OR REPLACE INTO commenter_renames(scope,old,new) VALUES(?,?,?)", s, who, n); kept.remove(s); return n }
        val first = pools(lang).first; return (listOf(first[(fnv("renamed|$who") % first.size.toUInt()).toInt()]) + who.split(' ').drop(1)).joinToString(" ") }
    private var asked = false
    /** the server's renamed commenters, once a run: what came from it shows the names it sends now */
    suspend fun renames() { if (asked || !Server.on) return; asked = true; try { val o = Json.obj(Server.ask("/names/renamed", null, 20_000)) ?: return; ensure(); Db.together { for (s in o.keys) for ((a, b) in o.obj(s)) if (b is String) Db.run("INSERT OR REPLACE INTO commenter_renames(scope,old,new) VALUES(?,?,?)", s, a, b) } } catch (_: Server.Failed) { asked = false } }
    /** the writer's name on this scope: given once, kept for good */
    fun name(scope: String, author: String, lang: String = "ar"): String { ensure(); Db.one("SELECT name FROM commenter_names WHERE scope=? AND author=?", scope, author)?.str("name")?.let { return if (isRetired(it)) current(it, listOf(scope), lang) else it }; val u = used(scope); val n = pick(lang, "$scope|$author", u); Db.run("INSERT OR IGNORE INTO commenter_names(scope,author,name) VALUES(?,?,?)", scope, author, n); u.add(n); return n }
    /** a site that gives no writer's id at all: each comment is its own person within the novel */
    fun label(site: String, novel: Int, author: String, comment: String, lang: String = "ar") = if (author.isEmpty()) name("$site/$novel", "c:$comment", lang) else name(site, author, lang)
}

/** A chapter's comments from every site that has them, kept with the chapter (ReaderServices.swift «comments»). */
object Comments {
    class Got(val items: List<JObj>, val total: Int, /** where the page after is, or null */ val next: JObj? = null)
    /** ملوك الروايات keeps them on a server of its own, with only an id for each reader */
    private const val KINGS = "kolnovel"; private const val API = "https://cmtapi.kolnovel.com/api/collections/"
    val on get() = ReaderSettings.prefs.comments

    /** the sites whose definition reads comments: their language, whether their readers almost never comment (read when opened, never kept in the background), whether they are asked through the browser (never in the background, where their check would pop up unasked) */
    private class Site1(val lang: String, val rare: Boolean, val browser: Boolean)
    private var sites by mutableStateOf<Map<String, Site1>?>(null)
    private fun parse(l: List<JObj>) = l.associate { it.str("id") to Site1(it.str("lang", "ar"), it.bool("rare"), it.bool("browser")) }
    private fun sites(): Map<String, Site1> = sites ?: ((Json.parseOrNull(Db.get("comments.sites") ?: "") as? List<*>)?.mapNotNull { @Suppress("UNCHECKED_CAST") (it as? JObj) }?.let(::parse) ?: emptyMap())
    /** told by the sites' page once it is up; remembered for the next start */
    fun declare(l: List<JObj>) { if (l.isEmpty()) return; sites = parse(l); if (Db.open) Db.set("comments.sites", Json.write(l)) }
    fun forget() { sites = null }
    fun supported(s: String) = s == KINGS || s in sites()
    fun lang(s: String) = sites()[s]?.lang ?: "ar"
    fun kept(s: String) = supported(s) && sites()[s]?.rare != true

    /** One page of a chapter's comments; [next]: where the one before said it is. */
    suspend fun page(source: String, url: String, novel: Int, next: JObj?): Got { if (source == KINGS) { val p = next?.int("page", 1) ?: 1; val r = kings(url, p, novel); return Got(r.items, r.total, if (r.items.isNotEmpty() && p * 30 < r.total) jobj("page" to p + 1) else null) }
        @Suppress("UNCHECKED_CAST") var out: JObj? = if (next != null) jobj("fetch" to next) else Sources.run(source, "comments", "", url) as? JObj
        for (i in 0 until 6) { val d = out ?: break; if (d["items"] is List<*>) { val l = d.objs("items").map { c -> shown(c, source, novel).with("replies" to thread(c, source, novel, 0)) }; return Got(l, maxOf(d.int("total", l.size), l.size), d.optObj("next")) }
            out = if (d.bool("needPage")) { val h = Fetcher.html(url); @Suppress("UNCHECKED_CAST") Sources.run(source, "comments", h, url, jobj("chapterPage" to true)) as? JObj }
            else { val f = d.optObj("fetch")?.takeIf { it.str("url").isNotEmpty() } ?: break; val h = Fetcher.html(f.str("url"), f.str("method", "GET"), f["json"], f.optObj("form"), f.obj("headers").mapValues { it.value.toString() }); @Suppress("UNCHECKED_CAST") Sources.run(source, "comments", h, url, f["state"]) as? JObj } }
        return Got(emptyList(), 0) }
    private fun shown(c: JObj, source: String, novel: Int): JObj { val t = c.str("created"); return jobj("id" to c.str("id"), "created" to t, "who" to c.str("name").trim().ifEmpty { Commenters.label(source, novel, c.str("author"), c.str("id"), lang(source)) }, "text" to c.str("text"), "spoiler" to c.bool("spoiler"), "when" to if (t.isEmpty()) c.str("when") else since(t)) }
    /** replies of replies go under the first comment, in order; one that answers a reply says whom */
    private fun thread(c: JObj, source: String, novel: Int, deep: Int): List<JObj> { if (deep > 7) return emptyList(); val who = if (deep > 0) shown(c, source, novel).str("who") else ""; return c.objs("replies").flatMap { r -> listOf(shown(r, source, novel).let { if (who.isEmpty()) it else it.with("to" to who) }) + thread(r, source, novel, deep + 1) } }

    private suspend fun ask(c: String, vararg q: Pair<String, String>): JObj? = Json.obj(Fetcher.html(API + c + "/records?" + q.joinToString("&") { (k, v) -> k + "=" + jalees.web.Net.enc(v) }))
    /** newest first, 30 a page, each with its replies at every level (each level asked for by its parents' ids) */
    private suspend fun kings(url: String, page: Int, novel: Int): Got { val post = Regex("-(\\d+)/?$").find(url)?.groupValues?.get(1) ?: return Got(emptyList(), 0); val e = ask("entities", "filter" to "wpPostId = $post", "perPage" to "1")?.objs("items")?.firstOrNull()?.str("id") ?: return Got(emptyList(), 0)
        val l = ask("comments", "filter" to "entity = \"$e\" && (parentId = \"\" || parentId = null)", "sort" to "-created", "perPage" to "30", "page" to "$page") ?: return Got(emptyList(), 0); val top = l.objs("items").filter { !it.bool("isDeleted") }
        val under = HashMap<String, ArrayList<JObj>>(); val all = HashMap<String, JObj>(); var front = top.map { it.str("id") }; var deep = 0
        while (front.isNotEmpty() && deep++ < 5) { val next = ArrayList<String>(); for (k in front.chunked(25)) for (x in try { ask("comments", "filter" to k.joinToString(" || ") { "parentId = \"$it\"" }, "sort" to "created", "perPage" to "200")?.objs("items") } catch (_: NovelError) { null } ?: emptyList()) if (!x.bool("isDeleted") && x.str("id") !in all) { all[x.str("id")] = x; under.getOrPut(x.str("parentId")) { ArrayList() }.add(x); next.add(x.str("id")) }; front = next }
        fun who(c: JObj): String { return Commenters.label(KINGS, novel, c.str("author"), c.str("id")) }; fun one(c: JObj): JObj { return jobj("id" to c.str("id"), "created" to c.str("created"), "who" to who(c), "when" to since(c.str("created")), "text" to plain(c["text"]), "spoiler" to c.bool("containsSpoiler")) }
        fun down(id: String, d: Int): List<JObj> { return if (d > 5) emptyList() else (under[id] ?: emptyList()).flatMap { x -> listOf(one(x).let { r -> val p = if (d > 0) all[x.str("parentId")] else null; if (p == null) r else r.with("to" to who(p)) }) + down(x.str("id"), d + 1) } }
        return Got(top.map { one(it).with("replies" to down(it.str("id"), 0)) }, l.int("totalItems", top.size)) }
    /** Rich text saved as JSON, in two editors' shapes (Lexical's {"root": …}, ProseMirror's {"type": "doc"}), sometimes as a string that holds it: its words and its lines. */
    fun plain(raw: Any?): String { val x = if (raw is String) { val t = raw.trim(); if (!t.startsWith("{") && !t.startsWith("[")) return raw; Json.parseOrNull(t) ?: return raw } else raw
        @Suppress("UNCHECKED_CAST") fun o(v: Any?): JObj? { return v as? JObj }; fun kids(n: JObj): List<JObj>? { return (n["children"] as? List<*> ?: n["content"] as? List<*>)?.mapNotNull(::o) }; fun kind(n: JObj): String { return n.str("type").lowercase() }
        fun walk(n: JObj): String { val k = kind(n); if (k == "linebreak" || k == "hardbreak") return "\n"; val c = kids(n); if (c == null && n["text"] is String) return n.str("text"); if (c != null) return c.joinToString("", transform = ::walk); n.optObj("attrs")?.let { a -> for (key in listOf("label", "text", "name", "emoji")) if (a[key] is String) return (if (k == "mention") "@" else "") + a.str(key) }; for (key in listOf("value", "name", "emoji", "code")) if (n[key] is String) return n.str(key); return "" }
        // lists and quotes hold paragraphs of their own
        val holders = setOf("bulletlist", "orderedlist", "list", "listitem", "blockquote", "quote"); fun blocks(n: JObj): List<String> { return kids(n)?.flatMap { c -> if (kind(c) in holders && kids(c) != null) blocks(c) else listOf(walk(c)) } ?: listOf(walk(n)) }
        val root = o(x)?.let { it.optObj("root") ?: it } ?: (x as? List<*>)?.let { jobj("content" to it) } ?: return raw as? String ?: ""; return blocks(root).map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n") }

    /** «2026-01-02 03:04:05.678Z», or an ISO time with or without its fraction, Z or an offset */
    fun time(s: String): Double? = try { val t = s.trim().replaceFirst(' ', 'T'); (if (t.endsWith("Z")) Instant.parse(t) else OffsetDateTime.parse(t).toInstant()).toEpochMilli().toDouble() } catch (_: java.time.DateTimeException) { null }
    private fun since(s: String) = time(s)?.let { ago(it / 1000) } ?: ""

    // what is kept

    fun saved(chapter: Int): Got? { val r = Db.one("SELECT json, total FROM comments WHERE chapter=?", chapter) ?: return null; val x = Json.parseOrNull(r.str("json")); @Suppress("UNCHECKED_CAST") val l = ((x as? List<*>) ?: (x as? JObj)?.arr("items"))?.mapNotNull { it as? JObj } ?: return null; val n = Db.one("SELECT novel FROM chapters WHERE id=?", chapter)?.int("novel") ?: 0; val kings = Db.one("SELECT source FROM novels WHERE id=?", n)?.str("source") == KINGS
        fun fresh(c: JObj): JObj { var o = c; if (kings && Commenters.isRetired(c.str("who"))) o = o.with("who" to Commenters.current(c.str("who"), listOf(KINGS, "$KINGS/$n"))); if (c.str("created").isNotEmpty()) o = o.with("when" to since(c.str("created"))); return if (c["replies"] is List<*>) o.with("replies" to c.objs("replies").map(::fresh)) else o }; return Got(l.map(::fresh), maxOf(r.int("total"), l.size)) }
    fun save(chapter: Int, l: List<JObj>, total: Int) { Db.run("INSERT INTO comments(chapter,json,total,at) VALUES(?,?,?,?) ON CONFLICT(chapter) DO UPDATE SET json=excluded.json, total=excluded.total, at=excluded.at", chapter, Json.write(l), total, secs()) }
    /** two lists as one: each comment once (the first list's copy), newest first */
    fun merge(a: List<JObj>, b: List<JObj>) = (a + b).distinctBy { it.str("id").ifEmpty { uid() } }.sortedByDescending { it.str("created") }
    /** what came with a chapter from the server, kept with what the phone has */
    fun fromServer(chapter: Int, o: JObj) { val l = o.objs("items"); if (l.isEmpty()) return; val all = merge(l, saved(chapter)?.items ?: emptyList()); save(chapter, all, maxOf(o.int("total"), all.size)) }
    /** every comment of a chapter (up to about 300), for downloads */
    suspend fun keepAll(source: String, c: Chapter) { var all = emptyList<JObj>(); var total = 0; var next: JObj? = null; for (i in 0 until (Db.get("comments.pages")?.toIntOrNull() ?: 10).coerceIn(1, 30)) { val g = try { page(source, c.url, c.novel, next) } catch (_: NovelError) { break }; all = merge(all, g.items); total = g.total; next = g.next; if (g.items.isEmpty() || next == null || all.size >= total) break }
        saved(c.id)?.let { all = merge(all, it.items) }; if (all.isNotEmpty() || total == 0) save(c.id, all, maxOf(total, all.size)) }

    private var filling = false; private var filled = 0.0
    /** The chapters on the phone with no comments kept yet get them quietly: from his server first, a whole novel in one request, then from the site, twenty at an easy pace; at most once in half an hour. [awake]: Jalees is in front. */
    suspend fun fill(awake: () -> Boolean) { if (filling || !on || secs() - filled < 1800) return; filling = true; try { Commenters.renames(); val s = (sites().filter { !it.value.rare && !it.value.browser }.keys + KINGS).toList()
        val rows = Db.query("SELECT c.id, c.url, n.url AS nurl, n.source FROM chapters c JOIN texts t ON t.chapter=c.id JOIN novels n ON n.id=c.novel WHERE n.source IN (${s.joinToString(",") { "?" }}) AND NOT EXISTS (SELECT 1 FROM comments m WHERE m.chapter=c.id) ORDER BY n.opened DESC, c.idx LIMIT 600", *s.toTypedArray()); val left = ArrayList<JObj>()
        for ((u, l) in rows.groupBy { it.str("nurl") }) { val g = Server.comments(u, l.map { it.str("url") }); for (r in l) { val o = g[r.str("url")]; @Suppress("UNCHECKED_CAST") if (o is Map<*, *>) { val i = (o as JObj).objs("items"); save(r.int("id"), i, maxOf(o.int("total"), i.size)) } else left.add(r) } }
        for (r in left.take(20)) { if (!awake()) break; Novels.chapter(r.int("id"))?.let { keepAll(r.str("source"), it) }; delay(1500) } } finally { filling = false; filled = secs() } }

    // at the end of a chapter

    private val known = HashMap<Int, List<JObj>>(); private val after = HashMap<Int, JObj?>()
    /** What is kept shows at once (also without a connection); the site is asked for new ones, and every comment read is kept. */
    suspend fun show(r: jalees.reader.Reader, c: Chapter, more: Boolean) { val p = r.page; var before = if (more) known[c.id] ?: emptyList() else emptyList()
        if (!more) { val s = saved(c.id); if (s != null && s.items.isNotEmpty()) { before = s.items; p.call("JR.comments(ch, list, total)", "ch" to c.id, "list" to s.items, "total" to s.total) } else p.call("JR.comments(ch, null, 0)", "ch" to c.id); known[c.id] = before }
        val next = if (more) after[c.id] else null; if (more && next == null) { p.call("JR.moreComments(ch, [], total)", "ch" to c.id, "total" to before.size); return }
        try { val g = page(r.novel.source, c.url, r.novel.id, next); after[c.id] = g.next; val had = before.associate { it.str("id") to it.objs("replies").size }; val new = g.items.filter { it.str("id") !in had }
            // the site's copy first, so a thread that grew is drawn again
            val all = merge(g.items, before); val grew = g.items.any { c1 -> had[c1.str("id")]?.let { it != c1.objs("replies").size } ?: false }; val total = maxOf(g.total, all.size); known[c.id] = all; save(c.id, all, total)
            if (more) p.call("JR.moreComments(ch, list, total)", "ch" to c.id, "list" to new, "total" to total) else if (before.isEmpty() || new.isNotEmpty() || grew) p.call("JR.comments(ch, list, total)", "ch" to c.id, "list" to all, "total" to total)
        } catch (_: NovelError) { if (more) p.call("JR.moreComments(ch, [], 0)", "ch" to c.id) else if (before.isEmpty()) { p.call("JR.comments(ch, [], 0)", "ch" to c.id); r.toast("ما قدرت أجيب التعليقات") } } }
}

package jalees.gemini

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import jalees.base.*
import jalees.novels.*
import jalees.ui.ui
import jalees.web.Net
import jalees.web.engine
import kotlinx.coroutines.*

/** A name or a term of a novel: as it is written there, and in Arabic. [mine]: his own words for it, never replaced. [novel]: whose glossary it is in, or 0 for every novel. */
data class Term(val s: String, val t: String, val k: String = "other", val g: String = "", val mine: Boolean = false, val novel: Int = 0) { val kind get() = (kinds.firstOrNull { it.first == k } ?: kinds.last()).second; val json get() = jobj("s" to s, "t" to t, "k" to k, "g" to g)
    companion object { val kinds = listOf("person" to "شخصية", "place" to "مكان", "power" to "قوة ومهارة", "org" to "منظمة وطائفة", "item" to "غرض", "title" to "لقب", "other" to "مصطلح") } }

/** «ترجمة جليس» (Translation.swift): a novel read in Arabic whatever it was written in, or an amateur's Arabic put right. What is asked of Gemini and every check on what comes back is www/reader/translate.js, the file the server runs too. A translation has its chapter's own paragraphs, one for one, so places and the lines between scenes stay where they are. */
object Translation {
    class Stored(val title: String, val paras: List<String>, val breaks: List<Int>?, val mode: String, val at: Double)
    /** turns when a translation, a term or one of his choices changes */
    var turn by mutableIntStateOf(0)
    fun on(n: Int) = Db.get("tr.view.$n") == "1"; fun setOn(n: Int, v: Boolean) { Db.set("tr.view.$n", if (v) "1" else null); turn++ }
    /** the chapters he opens (and the next) are translated on the phone as he reads */
    fun follows(n: Int) = Db.get("tr.follow.$n") == "1"; fun setFollows(n: Int, v: Boolean) { Db.set("tr.follow.$n", if (v) "1" else null); turn++ }
    val styles = listOf("rich" to "بليغ موجز", "plain" to "سلس"); var style: String get() = Db.get("tr.style") ?: "rich"; set(v) { Db.set("tr.style", v); turn++ }
    val signs = listOf("quote" to "“كلام”", "guil" to "«كلام»", "dash" to "– كلام", "" to "كما هي"); var marks: String get() = Db.get("tr.marks") ?: "quote"; set(v) { Db.set("tr.marks", v); turn++ }

    fun has(c: Int) = Db.one("SELECT 1 AS x FROM translations WHERE chapter=?", c) != null
    private fun list(s: String) = (Json.parseOrNull(s) as? List<*>)
    fun stored(c: Int): Stored? { val r = Db.one("SELECT title, paras, breaks, mode, at FROM translations WHERE chapter=?", c) ?: return null; val p = list(r.str("paras"))?.filterIsInstance<String>()?.takeIf { it.isNotEmpty() } ?: return null; return Stored(r.str("title"), p, list(r.str("breaks"))?.mapNotNull { (it as? Number)?.toInt() }, r.str("mode"), r.num("at")) }
    fun keep(c: Int, s: Stored) { Db.run("INSERT OR REPLACE INTO translations(chapter,title,paras,breaks,mode,at) VALUES(?,?,?,?,?,?)", c, s.title, Json.write(s.paras), s.breaks?.let(Json::write), s.mode, s.at); turn++ }
    fun count(n: Int) = Db.one("SELECT COUNT(*) AS n FROM translations t JOIN chapters c ON c.id=t.chapter WHERE c.novel=?", n)?.int("n") ?: 0
    /** the chapter as it is read: its translation where the novel is read in it and there is one */
    fun shown(t: Text, c: Chapter): Text { if (!on(c.novel)) return t; val s = stored(c.id) ?: return t; return Text(s.title.ifEmpty { t.title }, s.paras, 0, s.breaks ?: t.breaks) }
    /** Most of its letters are Arabic: it is proofread, not translated. */
    fun isArabic(l: List<String>): Boolean { var a = 0; var o = 0; for (p in l.take(60)) if (!p.startsWith("\uFFFC")) for (c in p) if (c in '\u0620'..'\u064A') a++ else if (c.isLetter()) o++; return a > o }
    fun isArabic(n: Novel): Boolean = isArabic(Db.one("SELECT t.paras AS p FROM texts t JOIN chapters c ON c.id=t.chapter WHERE c.novel=? LIMIT 1", n.id)?.str("p")?.let(::list)?.filterIsInstance<String>()?.takeIf { it.isNotEmpty() } ?: listOf(n.title, n.summary))

    // the glossary

    /** a novel's terms, then the ones for every novel (its own word for a term wins) */
    fun terms(n: Int): List<Term> { val seen = HashSet<String>(); return Db.query("SELECT novel, s, t, k, g, mine FROM terms WHERE novel IN (?,0) ORDER BY novel DESC, rowid", n).map { Term(it.str("s"), it.str("t"), it.str("k").ifEmpty { "other" }, it.str("g"), it.int("mine") != 0, it.int("novel")) }.filter { seen.add(it.s.lowercase()) } }
    fun learn(n: Int, l: List<JObj>) { val known = terms(n).map { it.s.lowercase() }.toSet(); val new = l.filter { it.str("s").isNotEmpty() && it.str("t").isNotEmpty() && it.str("s").lowercase() !in known }; if (new.isEmpty()) return; Db.together { for (x in new) Db.run("INSERT OR IGNORE INTO terms(novel,s,t,k,g,mine) VALUES(?,?,?,?,?,?)", n, x.str("s"), x.str("t"), x.str("k"), x.str("g"), if (x.bool("mine") || x.int("mine") != 0) 1 else 0) }; turn++ }
    /** His word for a term: kept, and put in every chapter already translated. How many of them changed. */
    suspend fun set(x: Term, was: String?): Int { Db.run("INSERT OR REPLACE INTO terms(novel,s,t,k,g,mine) VALUES(?,?,?,?,?,1)", x.novel, x.s, x.t, x.k, x.g); turn++; if (was == null || was == x.t) return 0; var n = 0
        for (id in (if (x.novel == 0) Db.query("SELECT chapter AS id FROM translations") else Db.query("SELECT t.chapter AS id FROM translations t JOIN chapters c ON c.id=t.chapter WHERE c.novel=?", x.novel)).map { it.int("id") }) { val s = stored(id) ?: continue; val all = s.paras + s.title; if (all.none { was in it }) continue
            val r = (engine?.run("var r=JT.swap(p,a,b);return r.changed?r.paras:null", jobj("p" to all, "a" to was, "b" to x.t)) as? List<*>)?.filterIsInstance<String>()?.takeIf { it.size == all.size } ?: continue; keep(id, Stored(r.last(), r.dropLast(1), s.breaks, s.mode, s.at)); n++ }; return n }
    fun remove(x: Term) { Db.run("DELETE FROM terms WHERE novel=? AND s=?", x.novel, x.s); turn++ }

    /** what happened so far: the next chapter's context */
    private fun notes(n: Int) = list(Db.get("tr.notes.$n") ?: "")?.filterIsInstance<String>() ?: emptyList()
    private fun note(n: Int, s: String) { if (s.isNotEmpty()) Db.set("tr.notes.$n", Json.write((notes(n) + s).takeLast(5))) }

    // the translating itself, on the phone

    /** the chapters being translated now, and how far each is (0…1) */
    var working by mutableStateOf<Map<Int, Double>>(emptyMap()); private set
    private val jobs = HashMap<Int, Deferred<Stored>>()
    /** A chapter into Arabic (or proofread, when it is Arabic): what the server has first, else Gemini with his keys. [again]: a new one even if there is one. [slow]: the server's three steps, here. */
    suspend fun chapter(c: Chapter, n: Novel, again: Boolean = false, slow: Boolean = false): Stored { if (!again) stored(c.id)?.let { return it }; jobs[c.id]?.let { return it.await() }
        val d = ui.async(SupervisorJob()) { if (!again) Server.translation(c)?.let { return@async it }; if (!Gemini.has) throw Gemini.NoKey(); val t = Novels.text(c, n.source); val ar = isArabic(t.paras); val before = Novels.before(c)?.let(::stored)?.paras?.filter { it.isNotEmpty() && !it.startsWith("\uFFFC") }?.takeLast(3) ?: emptyList(); val mode = if (ar) "proof" else if (slow) "slow" else "quick"
            val r = run(jobj("mode" to mode, "title" to c.title.ifEmpty { t.title }, "paras" to t.paras, "novel" to jobj("title" to n.title, "summary" to n.summary), "notes" to notes(n.id), "before" to before), n.id, slow) { working = working + (c.id to it) }; val p = r.strs("paras"); if (p.size != t.paras.size) throw NovelError("ما ضبطت الترجمة، جرّب مرة ثانية")
            // half of it never came: that is not a translation to read
            if (r.arr("left").size * 2 > p.count { it.isNotEmpty() }) throw NovelError("ما كملت الترجمة، جرّب مرة ثانية"); Stored(r.str("title"), p, t.breaks, mode, secs()).also { keep(c.id, it); learn(n.id, r.objs("terms")); note(n.id, r.str("note")) } }
        jobs[c.id] = d; working = working + (c.id to 0.0); try { return d.await() } finally { jobs.remove(c.id); working = working - c.id } }
    fun stop(c: Int) { jobs[c]?.cancel() }
    /** a sentence or a few paragraphs he selected, in his style and with the novel's names */
    suspend fun passage(t: String, novel: Int): String { if (!Gemini.has) throw Gemini.NoKey(); val p = t.split('\n').filter { it.isNotBlank() }; return run(jobj("mode" to if (isArabic(p)) "proof" else "quick", "paras" to p), novel, false) {}.strs("paras").joinToString("\n\n") }
    private suspend fun run(job: JObj, novel: Int, deep: Boolean, far: (Double) -> Unit): JObj { val e = engine ?: throw NovelError("ملف الترجمة ناقص"); val id = uid(); fun o(x: Any?): JObj? { @Suppress("UNCHECKED_CAST") return x as? JObj }
        try { val parts = (e.run("window.TR=window.TR||{};TR[id]=JT.start(j);return TR[id].parts.length", jobj("id" to id, "j" to job.with("style" to style, "marks" to marks, "terms" to terms(novel).map { it.json }))) as? Number)?.toInt() ?: throw NovelError("ملف الترجمة ناقص"); if (parts == 0) return jobj("paras" to job["paras"])
            while (true) { val q = o(e.run("return JT.ask(TR[id])||null", jobj("id" to id))) ?: break; val a = Gemini.write(q.str("system"), q.str("user"), q.obj("schema"), q.num("temperature"), deep); far((e.run("JT.answer(TR[id],a);return JT.progress(TR[id])", jobj("id" to id, "a" to a)) as? Number)?.toDouble() ?: 0.0) }
            return o(e.run("return JT.result(TR[id])", jobj("id" to id))) ?: throw NovelError("ما ضبطت الترجمة، جرّب مرة ثانية") } finally { withContext(NonCancellable) { try { e.run("delete TR[id];return 1", jobj("id" to id)) } catch (_: Exception) {} } } }

    /** A novel read in the translation: the chapter just opened gets the server's when it has one; with «ترجم وأنا أقرأ» it is made here, and the one after it. True: it has to be drawn again. */
    suspend fun asRead(c: Chapter, next: Chapter?, n: Novel): Boolean { if (!on(n.id)) return false; if (!has(c.id)) { if (Server.translation(c) != null) return true; if (!follows(n.id)) return false; chapter(c, n); return true }; if (follows(n.id) && next != null && !next.locked && !has(next.id)) try { chapter(next, n) } catch (_: NovelError) {}; return false }
}

/** The server's part: whole novels, chapter after chapter, while the phone is in a pocket (server/translate.js). */
class TranslationJob(o: JObj) { val url = o.str("url"); val mode = o.str("mode"); val chapter = o.str("chapter"); val state = o.str("state"); val on = o.bool("on"); val done = o.int("done"); val total = o.int("total"); val part = o.int("part"); val until = o.num("until") / 1000 }
class TranslationStatus(o: JObj) { val keys = o.objs("keys").map { it.str("state") }; val jobs = o.objs("jobs").map(::TranslationJob) }
private suspend fun Server.tell(path: String, body: JObj? = null, ms: Int = 20_000) = Json.obj(ask(path, body, ms)) ?: emptyMap()
suspend fun Server.translations() = TranslationStatus(tell("/translate"))
/** his own keys to his own server, because he pressed the button that says so */
suspend fun Server.sendKeys() = TranslationStatus(tell("/translate/keys", jobj("keys" to Gemini.keys.map { jobj("key" to it.key, "label" to it.label) })))
suspend fun Server.translate(n: Novel, from: Chapter?, arabic: Boolean): TranslationStatus { val mine = Translation.terms(n.id); val s = TranslationStatus(tell("/translate", jobj("url" to n.url, "mode" to if (arabic) "proof" else "slow", "style" to Translation.style, "marks" to Translation.marks, "from" to (from?.url ?: ""), "count" to 0), 90_000)); if (mine.isNotEmpty()) try { glossary(n, mine) } catch (_: Server.Failed) {}; return s }
suspend fun Server.translating(n: Novel, on: Boolean) = TranslationStatus(tell("/translate", jobj("url" to n.url, "on" to on)))
suspend fun Server.glossary(n: Novel, set: List<Term> = emptyList(), remove: List<String> = emptyList()) { tell("/glossary", jobj("url" to n.url, "set" to set.map { it.json }, "remove" to remove), 60_000) }
private fun kept(id: Int, o: JObj): Translation.Stored { val p = o.strs("paras"); val own = Novels.stored(id); return Translation.Stored(o.str("title"), p, if (own?.paras?.size == p.size) own.breaks else null, o.str("mode"), secs()).also { Translation.keep(id, it) } }
/** one chapter, when the server has it */
suspend fun Server.translation(c: Chapter): Translation.Stored? { if (!usable || Novels.novel(c.novel)?.fromSite != true) return null; val o = try { tell("/translation?url=" + Net.enc(c.url), null, 10_000) } catch (_: Server.Failed) { return null }; return if (o.strs("paras").isEmpty()) null else kept(c.id, o) }
/** Everything the server finished since the last time, and the names it learned. How many chapters came. */
suspend fun Server.pull(n: Novel): Int { if (!usable || !n.fromSite) return 0; val key = "tr.since.${n.id}"; var got = 0; val ids = Novels.chapters(n.id).associate { it.url to it.id }; val since = Db.get(key)?.toDoubleOrNull() ?: 0.0; var last = since; var after = ""
    for (i in 0 until 200) { // cut off half way: the mark stays where it was, and the next time asks for all of them again
        val o = try { tell("/translations", jobj("url" to n.url, "since" to since, "after" to after), 60_000) } catch (_: Server.Failed) { return got }; Translation.learn(n.id, o.objs("terms")); val l = o.objs("chapters"); for (c in l) { last = maxOf(last, c.num("at")); ids[c.str("url")]?.let { if (c.strs("paras").isNotEmpty()) { kept(it, c); got++ } } }; after = l.lastOrNull()?.str("url") ?: ""; if (!o.bool("more") || l.isEmpty()) break }
    if (last > since) Db.set(key, "$last"); return got }

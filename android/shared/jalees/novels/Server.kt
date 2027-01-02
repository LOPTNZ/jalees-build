package jalees.novels

import jalees.base.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** His own server (server/jalees-server.js): it follows his novels and keeps their chapters. Without one set, Jalees works on its own (ServerLink.swift, ServerFirst.swift). */
object Server {
    /** What he typed, as an address: one at home or on Tailscale gets http:// and the server's port; a domain of its own gets https://. */
    fun normal(s: String): String {
        var t = s.trim().trim('/'); if (t.isEmpty()) return ""
        if ("://" !in t) { val h = t.substringBefore('/').substringBefore(':').lowercase(); t = (if (h.split(".").all { it.toIntOrNull() != null } || h == "localhost" || h.endsWith(".local") || h.endsWith(".ts.net") || "." !in h) "http://" else "https://") + t }
        val m = Regex("^([a-zA-Z]+)://([^/:?#]+)(?::(\\d+))?").find(t) ?: return t; val scheme = m.groupValues[1].lowercase(); val port = m.groupValues[3].ifEmpty { if (scheme == "http") "8790" else "" }
        return "$scheme://${m.groupValues[2].lowercase()}" + if (port.isEmpty()) "" else ":$port"
    }
    var url: String get() = normal(Db.get("server.url") ?: ""); set(v) = Db.set("server.url", normal(v))
    var token: String get() = secrets.get("server.token") ?: ""; set(v) = secrets.set("server.token", v.trim().ifEmpty { null })
    val on get() = Db.open && url.isNotEmpty() && token.isNotEmpty()

    class Failed(say: String, val code: Int) : Exception(say)
    /** (the tests put their own) */
    var wire: suspend (url: String, method: String, body: String?, token: String, timeout: Int) -> Pair<Int, String> = { u, m, b, t, ms -> withContext(Dispatchers.IO) {
        (URL(u).openConnection() as HttpURLConnection).run { try { connectTimeout = minOf(ms, 12_000); readTimeout = ms; requestMethod = m; setRequestProperty("x-jalees-token", t); if (b != null) { doOutput = true; setRequestProperty("Content-Type", "application/json"); outputStream.use { it.write(b.toByteArray()) } }
            val c = responseCode; c to ((if (c >= 400) errorStream else inputStream)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "") } finally { disconnect() } } } }
    suspend fun ask(path: String, body: JObj? = null, timeout: Int = 30_000, method: String? = null): String {
        if (!on) throw Failed("ما فيه سيرفر مضبوط", 0)
        val (c, t) = try { wire(url + path, method ?: if (body == null) "GET" else "POST", body?.let(Json::write), token, timeout) } catch (_: IOException) { throw Failed("ما وصلت للسيرفر (شغّال؟ وTailscale متصل؟)", -1) }
        if (c == 401) throw Failed("السيرفر رفض الرمز، تأكد إنه نفس JALEES_TOKEN", 401); if (c != 200) throw Failed("السيرفر ردّ بالرمز $c", c); return t
    }
    private fun q(s: String) = jalees.web.Net.enc(s)
    /** the lines between scenes it knows of these chapters: each one's, and how many paragraphs its copy has */
    suspend fun lines(u: String, urls: List<String>, now: String?): Map<String, Pair<List<Int>, Int>> { if (!usable || !has(u) || urls.isEmpty()) return emptyMap(); return try { val o = Json.obj(ask("/lines", jobj("url" to u, "urls" to urls, "now" to now), 15_000)) ?: return emptyMap(); val n = o.obj("paras"); o.obj("breaks").mapValues { (k, v) -> ((v as? List<*>)?.mapNotNull { (it as? Number)?.toInt() } ?: emptyList()) to n.int(k, -1) } } catch (_: Failed) { emptyMap() } }
    /** a page of its archive: {novels, total, sites} */
    suspend fun library(find: String, site: String, from: Int): JObj = Json.obj(ask("/library?q=${q(find)}&site=${q(site)}&offset=$from&limit=40")) ?: emptyMap()
    suspend fun follow(urls: List<String>) = (Json.parseOrNull(ask("/novels", jobj("urls" to urls), 600_000)) as? List<*>)?.count { (it as? Map<*, *>)?.get("error") == null } ?: 0
    /** it stops following a novel: paused there, its archive stays */
    suspend fun pause(u: String) { try { val id = (Json.parseOrNull(ask("/novels")) as? List<*>)?.mapNotNull { @Suppress("UNCHECKED_CAST") (it as? JObj) }?.firstOrNull { it.str("url") == u }?.str("id") ?: return; if (id.isNotEmpty()) ask("/novels/${q(id)}/pause", emptyMap()) } catch (_: Failed) {} }

    // the server first

    private var away = 0L; private val lacks = HashMap<String, Long>()
    /** chapters it said it has not, in this run of downloads */
    private val missing = HashSet<Int>()
    fun newRun() = missing.clear(); fun skips(c: Int) = c in missing
    /** it is set, and did not just fail: a server that can't be reached is left alone for a minute */
    val usable get() = on && System.currentTimeMillis() >= away
    private fun has(u: String) = (lacks[u] ?: 0) < System.currentTimeMillis()
    private fun failed(e: Failed, u: String? = null) { if (e.code == 404) { if (u != null) lacks[u] = System.currentTimeMillis() + 600_000 } else if (e.code <= 0 || e.code == 401 || e.code >= 500) away = System.currentTimeMillis() + 60_000 }
    fun forget() { away = 0; lacks.clear(); missing.clear() }
    private fun text(o: JObj): Text? = o.strs("paras").takeIf { it.isNotEmpty() }?.let { Text(o.str("title"), it, 0, if (o["breaks"] is List<*>) o.arr("breaks").mapNotNull { b -> (b as? Number)?.toInt() } else null) }

    /** What its archive holds of a chapter ([only]: never read from the site on its side), with its comments. */
    suspend fun text(c: Chapter, only: Boolean = true): Text? { if (if (only) !usable else !on) return null
        return try { val o = Json.obj(ask("/chapter?" + (if (only) "only=1&" else "") + "url=" + q(c.url), null, if (only) 12_000 else 60_000)) ?: return null; o.optObj("comments")?.let { Comments.fromServer(c.id, it) }; text(o) } catch (e: Failed) { if (only) failed(e); null } }
    /** A novel's page as it holds it: its facts and its whole list of chapters. */
    suspend fun novel(u: String): JObj? { if (!usable || !has(u)) return null; return try { Json.obj(ask("/novel?url=" + q(u)))?.takeIf { it.objs("rows").isNotEmpty() && it.str("title").isNotEmpty() } } catch (e: Failed) { failed(e, u); null } }
    /** The next chapters waiting to come down, of one novel, in one request; the ones it kept for us. The ones it has not are remembered, and the site gives them. */
    suspend fun fill(c: Chapter, waiting: List<Int>): Set<Int> {
        val n = Novels.novel(c.novel) ?: return emptySet(); if (!usable || !has(n.url)) return emptySet(); val want = waiting.asSequence().take(400).filter { it !in missing }.mapNotNull(Novels::chapter).filter { it.novel == c.novel && !it.saved }.take(60).toList(); if (want.isEmpty()) return emptySet(); val by = want.associateBy { it.url }; val got = HashSet<Int>()
        try { val o = Json.obj(ask("/chapters", jobj("url" to n.url, "urls" to want.map { it.url }, "comments" to Comments.on), 90_000)) ?: return emptySet()
            for (x in o.objs("chapters")) { val ch = by[x.str("url")] ?: continue; Novels.keep(ch.id, text(x) ?: continue); x.optObj("comments")?.let { Comments.fromServer(ch.id, it) }; got.add(ch.id) }; for (u in o.strs("missing")) by[u]?.let { missing.add(it.id) }
        } catch (e: Failed) { failed(e, n.url); if (e.code == 404) missing.addAll(want.map { it.id }) }
        return got
    }
    /** the comments its archive holds of these chapters, by their addresses */
    suspend fun comments(u: String, urls: List<String>): JObj { if (!usable || !has(u) || urls.isEmpty()) return emptyMap(); return try { Json.obj(ask("/comments", jobj("url" to u, "urls" to urls.take(500)), 60_000))?.obj("comments") ?: emptyMap() } catch (e: Failed) { failed(e, u); emptyMap() } }
    /** The first chapter of its archive that names a character. */
    suspend fun firstMention(u: String, names: List<String>): JObj? { if (!usable || !has(u)) return null; return try { Json.obj(ask("/first-mention", jobj("url" to u, "names" to names), 40_000))?.takeIf { it.str("url").isNotEmpty() } } catch (e: Failed) { if (e.code != 404) failed(e, u); null } }
}

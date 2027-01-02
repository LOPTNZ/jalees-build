package jalees.novels

import jalees.base.*
import jalees.web.engine

/** The sites' definitions (Wird/www/reader/sources.js and sites/), run in the hidden page over what was downloaded. */
object Sources {
    class Site(val raw: JObj) { val id get() = raw.str("id"); val name get() = raw.str("name"); val home get() = raw.str("home"); val lang get() = raw.str("lang", "ar"); val icon get() = raw.str("icon"); val hosts get() = raw.strs("hosts") }
    class Found(val items: List<JObj>, val more: Boolean)

    private suspend fun call(code: String, vararg a: Pair<String, Any?>): Any? = (engine ?: throw NovelError("محرّك المواقع ما اشتغل، حاول مرة ثانية")).run(code, jobj(*a))
    /** the definition that reads this address, or null */
    suspend fun of(url: String) = call("return SourceFor(url)", "url" to url) as? String
    /** a novel's own page, and not one of its chapters */
    suspend fun isSeries(site: String, url: String) = call("return SourceIsSeries(site, url)", "site" to site, "url" to url) as? Boolean ?: true
    private var known: List<Site>? = null
    suspend fun list(): List<Site> = known ?: @Suppress("UNCHECKED_CAST") ((call("return SourceList()") as? List<*>) ?: emptyList<Any>()).mapNotNull { (it as? JObj)?.let(::Site) }.also { if (it.isNotEmpty()) known = it }
    /** the repository's definitions changed */
    fun forget() { known = null }

    /** One function of a definition over a page. */
    suspend fun run(site: String, fn: String, html: String, url: String, state: Any? = null): Any {
        val v = call("return SourceRun(site, fn, html, url, state)", "site" to site, "fn" to fn, "html" to html, "url" to url, "state" to state)
        @Suppress("UNCHECKED_CAST") (v as? JObj)?.optStr("error")?.let { e -> throw if (e == "blocked") NovelError.blocked() else if (e in listOf("login", "encrypted") && v.str("detail").isNotEmpty()) /* the site's own rule, said in whole words by its definition */ NovelError(v.str("detail")) else NovelError.parse(v.str("detail").ifEmpty { e }) }
        return v ?: throw NovelError.parse("empty")
    }
    @Suppress("UNCHECKED_CAST") suspend fun obj(site: String, fn: String, html: String, url: String): JObj = run(site, fn, html, url) as? JObj ?: throw NovelError.parse(fn)
    @Suppress("UNCHECKED_CAST") suspend fun rows(site: String, fn: String, html: String, url: String): List<JObj> = (run(site, fn, html, url) as? List<*>)?.mapNotNull { it as? JObj } ?: emptyList()

    /** One page of a site's novels: «latest», «popular» or «search». A site whose search is a POST gives its whole request. */
    suspend fun browse(site: String, kind: String, page: Int, q: String): Found {
        val v = call("return SourceBrowseURL(site, kind, page, q)", "site" to site, "kind" to kind, "page" to page, "q" to q)
        @Suppress("UNCHECKED_CAST") val r = v as? JObj; val u = v as? String ?: r?.str("url") ?: ""; if (u.isEmpty()) throw NovelError.unknown()
        val html = if (r == null) Fetcher.html(u) else Fetcher.html(u, r.str("method", "GET"), r["json"], r.optObj("form"), r.obj("headers").mapValues { it.value.toString() })
        return obj(site, "browse", html, u).let { Found(it.objs("items"), it.bool("next")) }
    }
    /** whether it has a «most read» list of its own */
    suspend fun hasPopular(site: String): Boolean {
        suspend fun u(k: String) = call("var u = SourceBrowseURL(site, kind, 1, ''); return typeof u === 'string' ? u : JSON.stringify(u)", "site" to site, "kind" to k) as? String ?: ""
        val b = u("popular"); return b.isNotEmpty() && b != u("latest")
    }
}

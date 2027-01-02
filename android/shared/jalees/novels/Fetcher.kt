package jalees.novels

import jalees.base.*
import jalees.web.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/** How fast Jalees asks one site: spaced out where a site limits it, slower for ten minutes after «too many requests». It never goes around a limit, only keeps to it. */
object Pace {
    private val lock = Mutex(); private val next = HashMap<String, Long>(); private val slowed = HashMap<String, Long>()
    var clock: () -> Long = System::currentTimeMillis
    private fun gap(h: String): Long { val g = if ("ranobes" in h) 1500L else 0L; return if ((slowed[h] ?: 0) > clock()) maxOf(g, 4000) else g }
    /** how long to wait for this site's turn; the turn is taken */
    suspend fun wait(h: String): Long = lock.withLock { val n = clock(); val at = maxOf(n, next[h] ?: n); next[h] = at + gap(h); at - n }
    suspend fun turn(h: String) { val d = wait(h); if (d > 0) delay(d) }
    /** it said 429: nothing before the wait it asked for (20 s when it named none) */
    suspend fun tooMany(h: String, asked: Double?): Long = lock.withLock { val w = ((asked ?: 20.0).coerceIn(5.0, 600.0) * 1000).toLong(); slowed[h] = clock() + 600_000; next[h] = clock() + w; w }
    fun forget() { next.clear(); slowed.clear() }
}

class Answer(val code: Int, val body: String, val retry: Double? = null)

/** The phone's own browser, when a site asks for it: its check passed by him in a page he sees, and requests made from inside it. */
interface Browser {
    /** the site's check, shown to him; whether it was passed */
    suspend fun pass(url: String): Boolean
    suspend fun fetch(url: String, method: String, body: String?, headers: Map<String, String>): Answer
    /** the cookies the browser holds for an address, and ones an answer set */
    fun cookies(url: String): String?
    fun keep(url: String, set: List<String>)
    /** a picture of such a site, asked for from its own page; null when it is anything else */
    suspend fun picture(url: String): ByteArray?
}
var browser: Browser? = null

object Fetcher {
    /** the last step of a site's check that failed, in his words */
    var note = ""
    const val TOO_MANY = "الموقع قال «طلبات كثيرة» (429): جليس خفّف طلباته عليه ويرجع يحاول لحاله بعد شوي. لو تكرر، جرّب بعد دقائق."
    private const val LOCKED = "الفصل مقفل في الموقع (للمشتركين أو لتطبيق الموقع)"
    /** sites asked through the browser: their definition says so, or they refused the app's own requests after their check was passed */
    private var declared = emptySet<String>(); private val learned by lazy { HashSet((Db.get(LEARNED) ?: "").split(",").filter { it.isNotEmpty() }) }
    private const val LEARNED = "webfetch.hosts"
    fun declare(hosts: List<String>) { declared = hosts.map(::site).toSet() }
    private fun learn(h: String) { if (learned.add(site(h))) Db.set(LEARNED, learned.sorted().joinToString(",")) }
    fun wants(h: String) = browser != null && site(h).let { it in declared || it in learned }
    /** the site a host belongs to: «m.ranobes.top» is ranobes.top */
    private fun site(h: String): String { val p = h.lowercase().split("."); return p.takeLast(if (p.size >= 3 && p.last().length == 2 && p[p.size - 2] in listOf("co", "com", "org", "net", "gov", "edu", "ac")) 3 else 2).joinToString(".") }

    /** Whether an address a site's definition gave may be fetched: http(s), and the same site as [near]. */
    fun allowed(u: String, near: String): Boolean { if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(u)) return false; val h = hostOf(u); if (h.isEmpty()) return false; if (near.isEmpty()) return true; val n = hostOf(near); if ("." !in n) return false; val reg = site(n); return h == reg || h.endsWith(".$reg") }

    private val checks = listOf("just a moment", "cf-chl", "challenge-platform", "attention required", "bot verification", "ddos-guard", "you are being redirected")
    private val titles = setOf("bot verification", "you are being redirected...", "un instant...", "one moment...", "just a moment...", "redirecting...", "attention required! | cloudflare")
    /** Is this the site's check and not its page? A refusal with the check's marks, or a good answer whose whole title is the check's. */
    fun isCheck(code: Int, body: String): Boolean { val head = body.take(6000).lowercase(); if (code == 403 || code == 429 || code == 503) return checks.any { it in head }; if (code !in 200..299) return false; return (Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL).find(head)?.groupValues?.get(1)?.trim() ?: return false) in titles }

    fun isCheckTitle(t: String) = t.trim().lowercase() in titles

    fun form(f: JObj) = f.keys.sorted().joinToString("&") { enc(it) + "=" + enc(f.str(it)) }
    private fun enc(s: String) = Net.enc(s).replace("*", "%2A").replace("%7E", "~")

    private fun ask(url: String, method: String, body: String?, headers: Map<String, String>): Answer = (URL(url).openConnection() as HttpURLConnection).run {
        try {
            connectTimeout = 20_000; readTimeout = 30_000; instanceFollowRedirects = true; requestMethod = method; for ((k, v) in headers) setRequestProperty(k, v); browser?.cookies(url)?.let { setRequestProperty("Cookie", it) }
            if (body != null) { doOutput = true; outputStream.use { it.write(body.toByteArray()) } }
            val c = responseCode; headerFields.filterKeys { it.equals("Set-Cookie", true) }.values.flatten().takeIf { it.isNotEmpty() }?.let { browser?.keep(url, it) }
            val s = (if (c >= 400) errorStream else inputStream)?.let { if (contentEncoding.equals("gzip", true)) GZIPInputStream(it) else it }
            Answer(c, s?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "", getHeaderField("Retry-After")?.trim()?.toDoubleOrNull())
        } finally { disconnect() }
    }
    /** what answers an address (the tests put their own) */
    var wire: suspend (String, String, String?, Map<String, String>) -> Answer = { u, m, b, h -> withContext(Dispatchers.IO) { ask(u, m, b, h) } }

    /** The page as text. One quiet second try when the connection fails, never on a refusal. [json]/[form]: a POST's body, for a definition's fetch step. */
    suspend fun html(url: String, method: String = "GET", json: Any? = null, form: JObj? = null, headers: Map<String, String> = emptyMap()): String {
        if (!url.startsWith("http")) throw NovelError.network("رابط غير صالح")
        val post = method.equals("POST", true); val body = if (!post) null else if (form != null) form(form) else json?.let(Json::write) ?: ""; val host = hostOf(url)
        val h = linkedMapOf("User-Agent" to Net.AGENT, "Accept" to if (post) "application/json, text/plain, */*" else "text/html,application/xhtml+xml;q=0.9,*/*;q=0.8", "Accept-Language" to "ar,en;q=0.8", "Accept-Encoding" to "gzip")
        if (post) { h["Content-Type"] = if (form != null) "application/x-www-form-urlencoded; charset=UTF-8" else "application/json"; h["Origin"] = url.substringBefore("://") + "://" + host }; h.putAll(headers)
        var by = wants(host); var gated = false; var waited = false; var tries = 0
        while (true) {
            Pace.turn(host)
            val a = try { if (by) browser!!.fetch(url, if (post) "POST" else "GET", body, h) else wire(url, if (post) "POST" else "GET", body, h) } catch (e: IOException) { if (++tries >= 3) throw NovelError.network(e.localizedMessage ?: "ما فيه اتصال"); delay(900); continue }
            if (a.code == 429) { val w = Pace.tooMany(host, a.retry); if (!waited && w <= 30_000) { waited = true; delay(w); continue }; throw NovelError(TOO_MANY, 429) }
            val check = isCheck(a.code, a.body)
            if (a.code in 200..299 && !check) { note = ""; return a.body }
            if (!check) throw if (a.code == 403) NovelError(LOCKED, 403) else if (a.code == 503) NovelError.blocked() else NovelError.http(a.code)
            // the site's check (Cloudflare and its like): once, by him, inside Jalees; then the same request with what it gave
            val b = browser
            if (!gated && b != null) { gated = true; if (b.pass(url)) continue; note = "التحقق ما اكتمل: افتح الموقع من «دخول للموقع» وأكمل التحقق ثم أعد المحاولة"; throw NovelError.blocked() }
            // passed, and the app's own request is still refused: the browser makes this site's requests from now on
            if (!by && b != null) { by = true; learn(host); continue }
            note = if (b == null) "" else "اجتزت التحقق لكن الموقع رفض الطلب من المتصفح الداخلي أيضًا (${a.code})"; throw NovelError.blocked()
        }
    }
}

package jalees.novels

import androidx.compose.runtime.*
import jalees.base.*
import jalees.data.Backup
import jalees.ui.host
import jalees.ui.ui
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.net.URL

// What his server can be asked from the phone (ServerLink.swift, ServerArchive.swift): is it there, its archive's jobs, what it follows, its disk, and a copy of everything kept on it.

class ServerJob(o: JObj) { private val st = o.obj("stats"); val id = o.str("id"); val type = o.str("type"); val site = o.str("site"); private val label = o.str("label"); val state = o.str("state"); private val by = o.str("pausedBy"); val discovering = o.bool("discovering"); private val page = o.int("page"); val found = st.int("found"); val done = st.int("novelsDone"); val fetched = st.int("chaptersFetched"); val total = st.int("chaptersTotal"); val errors = st.int("errors"); val bytes = st.num("bytes"); val eta = o.optNum("eta"); val current = o.obj("current").str("title"); val last = st.str("lastError")
    val active get() = state in listOf("running", "queued", "paused"); val title get() = (if (type == "site") "موقع كامل: {}" else "روايات مختارة: {}").put(label.ifEmpty { (Novel.sites[site] ?: site).tr }); val part get() = if (discovering) 0.0 else (done.toDouble() / maxOf(found, 1)).coerceIn(0.0, 1.0)
    val said get() = when (state) { "running" -> if (discovering) "يقرأ قائمة الموقع (صفحة {})".put("$page") else "يشتغل".tr; "queued" -> "ينتظر دوره".tr; "done" -> "خلص".tr; "cancelled" -> "ملغي".tr; "paused" -> when (by) { "blocked" -> "وقف: الموقع يرفض أو يطلب تحقق"; "disk" -> "وقف: المساحة قليلة"; "error" -> "وقف بسبب أخطاء"; else -> "موقوف" }.tr; else -> state }
    val line get() = "روايات: {} من {}".put("$done", "$found") + " · " + "فصول: {} من {}".put("$fetched", "$total") + " · " + Offline.size(bytes.toLong()).tr + if (eta != null && state == "running") " · " + "باقي نحو {}".put(lasting(eta)) else "" }
class ServerNovel(o: JObj) { val id = o.str("id"); val title = o.str("title"); val chapters = o.int("chapters"); val saved = o.int("saved"); val checked = o.num("checked"); val paused = o.bool("paused"); val complete = o.bool("complete"); val new = o.int("newCount"); val changed = o.int("updatedCount") }
class ServerSite(o: JObj) { val id = o.str("id"); val name = o.str("name").ifEmpty { id }; val novels = o.int("novels"); val busy = o.optObj("job") != null }
/** the biggest unit that fits */
fun lasting(s: Double): String = if (s < 60) "أقل من دقيقة".tr else if (s < 3600) Words.cnt(Math.round(s / 60).toInt(), Words.minutes) else if (s < 86_400) Words.cnt(Math.round(s / 3600).toInt(), Words.hours) else Words.cnt(Math.round(s / 86_400).toInt(), Words.days)

private fun host(u: String) = Regex("://([^/:]+)").find(u)?.groupValues?.get(1) ?: ""
private fun parts(h: String) = h.split(".").mapNotNull { it.toIntOrNull() }
private fun tail(h: String) = parts(h).let { it.size == 4 && it[0] == 100 && it[1] in 64..127 }
private fun near(h: String) = h == "localhost" || h.endsWith(".local") || parts(h).let { p -> p.size == 4 && (p[0] == 10 || p[0] == 127 || p[0] == 172 && p[1] in 16..31 || p[0] == 192 && p[1] == 168 || p[0] == 169 && p[1] == 254) }
/** this phone's own address on Tailscale, when it is connected (the tests put their own) */
var tailscale: () -> String? = { try { NetworkInterface.getNetworkInterfaces().asSequence().flatMap { it.inetAddresses.asSequence() }.mapNotNull { it.hostAddress }.firstOrNull(::tail) } catch (_: Exception) { null } }

/** «جرّب الاتصال», step by step, saying which one failed: the address, reaching it, the token */
suspend fun Server.diagnose(): String { val u = url; if (u.isEmpty()) return "اكتب عنوان السيرفر، مثل http://100.75.48.114:8790".tr; val h = host(u); val mine = withContext(Dispatchers.IO) { tailscale() }
    if (tail(h) && mine == null) return "Tailscale مو شغّال على جوالك الحين: ما له عنوان 100.x.\nافتح تطبيق Tailscale وشغّله لين يقول Connected، وبعدها جرّب الاتصال مرة ثانية.".tr
    try { val (c, _) = wire("$u/health", "GET", null, "", 10_000); if (c != 200) return "وصلت لـ{} بس اللي ردّ مو سيرفر جليس (ردّ بـ{}). تأكد من الرقم بعد النقطتين.".put(u, "$c") } catch (e: IOException) { val why = (if (e is SocketTimeoutException) "ما ردّ السيرفر خلال 10 ثواني" else "ما قدرت أتصل على السيرفر").tr
        return if (mine != null && tail(h)) why + ".\n" + "جوالك متصل بـTailscale (عنوانه {})، والسيرفر ما وصله طلب. افتح {} في متصفح الجوال: لو فتحت، صوّر لي هذي الرسالة؛ لو ما فتحت، تأكد إن الجوال والسيرفر بنفس حساب Tailscale.".put(mine, "$u/health") else "$why ($u).\n" + "تأكد إن العنوان نفس اللي في رسالة السيرفر.".tr }
    if (token.isEmpty()) return "وصلت للسيرفر. باقي تحط الرمز.".tr
    return try { val n = (Json.parseOrNull(ask("/novels")) as? List<*>)?.size ?: 0; "السيرفر شغّال ويتابع {}".put(Words.cnt(n, Words.novels)) + if (u.startsWith("http://") && !tail(h) && !near(h)) "\n" + "تنبيه: العنوان مو Tailscale ولا شبكة بيتك، والاتصال بدون تشفير (http)، فالرمز يمشي مكشوف في الطريق. استخدم Tailscale أو https.".tr else "" } catch (e: Server.Failed) { if (e.code == 401) "وصلت للسيرفر، بس الرمز ما طابق (اللي حطيته {} حرف). انسخ JALEES_TOKEN كامل والصقه بزر «الصق».".put("${token.length}") else (e.message ?: "").tr } }

private suspend fun Server.obj(path: String, body: JObj? = null, timeout: Int = 30_000, method: String? = null) = Json.obj(ask(path, body, timeout, method)) ?: emptyMap()
private suspend fun Server.list(path: String, timeout: Int = 30_000): List<JObj> = (Json.parseOrNull(ask(path, null, timeout)) as? List<*>)?.mapNotNull { @Suppress("UNCHECKED_CAST") (it as? JObj) } ?: emptyList()
private fun mine() = Novels.list.filter { it.fromSite && it.book.isNotEmpty() }
suspend fun Server.followMine() = follow(mine().map { it.url })

/** (the tests put their own) */
var upload: suspend (url: String, token: String, f: File) -> Int = { u, t, f -> withContext(Dispatchers.IO) { (URL(u).openConnection() as HttpURLConnection).run { try { connectTimeout = 12_000; readTimeout = 300_000; requestMethod = "POST"; doOutput = true; setRequestProperty("x-jalees-token", t); setRequestProperty("Content-Type", "application/json"); setFixedLengthStreamingMode(f.length()); /* (a server that refuses it answers before the whole file is sent, and shuts the door) */ try { outputStream.use { o -> f.inputStream().use { it.copyTo(o) } } } catch (e: IOException) { try { responseCode } catch (_: IOException) { throw e } }; responseCode } finally { disconnect() } } } }
/** a copy of everything, kept on his server */
suspend fun Server.backup() { if (!on) throw Server.Failed("ما فيه سيرفر مضبوط", 0); val f = File(host.cache.apply { mkdirs() }, "to-server.json"); try { withContext(Dispatchers.IO) { f.outputStream().use(Backup::write) }; val c = try { upload("$url/backup", token, f) } catch (_: IOException) { throw Server.Failed("ما وصلت للسيرفر (شغّال؟ وTailscale متصل؟)", -1) }; if (c == 401) throw Server.Failed("السيرفر رفض الرمز، تأكد إنه نفس JALEES_TOKEN", 401); if (c != 200) throw Server.Failed("السيرفر ردّ بالرمز $c", c); Db.set("server.backup", "${secs()}") } finally { f.delete() } }
val Server.backedUp get() = Db.get("server.backup")?.toDoubleOrNull() ?: 0.0
/** once a week, quietly */
suspend fun Server.backupIfDue() { if (on && secs() - backedUp > 7 * 86_400) try { backup() } catch (_: Server.Failed) {} }

/** «نزّل الجديد من السيرفر»: for every novel of his, the chapters it has and the phone lacks (rows the phone doesn't know are added: the site may be down), and the ones it saw change since the last time. How many novels got something, and how many chapters. */
suspend fun Server.pull(say: (String) -> Unit): Pair<Int, Int> { val all = mine(); var touched = 0; var total = 0; var failed = 0; var last: Server.Failed? = null
    fun row(n: Int, u: String) = Db.one("SELECT id FROM chapters WHERE novel=? AND url=?", n, u)?.int("id")
    for ((i, n) in all.withIndex()) { say("أنزّل من السيرفر: {} من {}".put("${i + 1}", "${all.size}")); val since = Db.get("server.pull.${n.id}")?.toDoubleOrNull() ?: 0.0; val have = Novels.chapters(n.id).filter { it.saved }.mapTo(HashSet()) { it.url }; val taken = HashSet<String>(); var got = 0; var added = 0; var stamp = 0.0; var rounds = 0
        // the mark is moved only once the end was reached, or a novel that failed would miss its changes next time
        var whole = false
        while (rounds++ < 80) { val r = try { obj("/pull", jobj("url" to n.url, "have" to have.toList(), "done" to taken.toList(), "since" to since, "limit" to 40), 120_000) } catch (e: Server.Failed) { if (e.code == 404) whole = true else { last = e; failed++ }; break }
            stamp = r.num("now"); val l = r.objs("chapters"); var on = false
            for (c in l) { val u = c.str("url"); val p = c.strs("paras"); if (u.isEmpty() || p.isEmpty()) continue; var id = row(n.id, u); if (id == null) { Novels.put(c, n.id, (Db.one("SELECT MAX(idx) AS m FROM chapters WHERE novel=?", n.id)?.int("m", -1) ?: -1) + 1, secs()); id = row(n.id, u) ?: continue; added++ }
                Novels.keep(id, Text(c.str("title"), p, 0, if (c["breaks"] is List<*>) c.arr("breaks").mapNotNull { (it as? Number)?.toInt() } else null)); c.optObj("comments")?.let { Comments.fromServer(id, it) }; if (have.add(u)) on = true; if (c.bool("changed") && taken.add(u)) on = true; got++ }
            if (!r.bool("more") || l.isEmpty()) { whole = true; break }; if (!on && rounds > 1) break }
        if (stamp > 0 && whole) Db.set("server.pull.${n.id}", "$stamp"); if (added > 0) { Db.run("UPDATE novels SET total=(SELECT COUNT(*) FROM chapters WHERE novel=?), updated=? WHERE id=?", n.id, secs(), n.id); Novels.reload() }; if (got > 0) { touched++; total += got; Novels.touched(); NovelShelf.sync(n.id) } }
    last?.let { if (failed == all.size) throw it }; return touched to total }

/** The server's page, while it is open. */
@Stable object ServerModel { var jobs by mutableStateOf(emptyList<ServerJob>()); private set; var followed by mutableStateOf(emptyList<ServerNovel>()); private set; var settings by mutableStateOf<JObj>(emptyMap()); private set; var disk by mutableStateOf<JObj>(emptyMap()); private set; var note by mutableStateOf(""); var busy by mutableStateOf(false); private set; var reached by mutableStateOf(true); private set
    /** the jobs every 3 s while one runs, every 15 s otherwise; the slow reads on a beat of their own, so they never hold the jobs back */
    suspend fun watch() = coroutineScope { if (!Server.on) return@coroutineScope; launch { while (true) { slow(); delay(30_000) } }; while (true) { work(); delay(if (jobs.any { it.state == "running" || it.state == "queued" }) 3000 else 15_000) } }
    suspend fun work() { try { jobs = Server.list("/jobs").map(::ServerJob); reached = true } catch (_: Server.Failed) { reached = false } }
    suspend fun slow() { try { followed = Server.obj("/followed", null, 60_000).objs("novels").map(::ServerNovel); if (settings.isEmpty()) settings = Server.obj("/settings") } catch (_: Server.Failed) {} }
    fun forget() { jobs = emptyList(); followed = emptyList(); settings = emptyMap(); disk = emptyMap(); note = ""; busy = false; reached = true }
    /** something asked of the server, then a look again; what went wrong is the note */
    fun act(then: String = "", f: suspend () -> String? ) { if (busy) return; busy = true; note = ""; ui.launch { try { note = f() ?: then } catch (e: Server.Failed) { note = e.message ?: "" }; work(); slow(); busy = false } }
    fun set(vararg p: Pair<String, Any?>) { settings = settings.with(*p); ui.launch { try { settings = Server.obj("/settings", jobj(*p), method = "PUT") } catch (e: Server.Failed) { note = e.message ?: "" } } }
    suspend fun sites() = Server.list("/sites").map(::ServerSite)
    suspend fun estimate(s: String) = Server.obj("/estimate", jobj("site" to s), 180_000)
    fun archive(s: String) = act("بدأت أرشفة الموقع") { Server.obj("/jobs", jobj("type" to "site", "site" to s)); null }
    /** a few hundred at a time, so every request stays small */
    fun archive(urls: List<String>) = act("طلبت من السيرفر يأرشف {}".put(Words.cnt(urls.size, Words.novels))) { for (p in urls.chunked(300)) Server.obj("/jobs", jobj("type" to "novels", "urls" to p), 60_000); null }
    /** resume, pause, cancel */
    fun job(id: String, what: String) = act { Server.obj("/jobs/$id/$what", emptyMap()); null }
    fun clear() = act { Server.ask("/jobs", null, 30_000, "DELETE"); null }
    /** check, pause, resume */
    fun novel(id: String, what: String) = act(if (what == "check") "بدأ فحص الرواية" else "") { Server.obj("/novels/$id/$what", emptyMap()); null }
    fun check() = act("بدأ الفحص") { Server.obj("/check?force=1", emptyMap()); null }
    fun pull() = act { val (n, c) = Server.pull { note = it }; if (c == 0) "ما فيه جديد عند السيرفر" else "نزلت {} من {}".put(Words.cnt(c, jalees.base.Measure.Chapter.forms), Words.cnt(n, Words.novels)) }
    fun space() { ui.launch { try { disk = Server.obj("/storage", null, 120_000) } catch (e: Server.Failed) { note = e.message ?: "" } } }
    fun clean(epubs: Boolean, versions: Boolean, orphans: Boolean) = act { val r = Server.obj("/cleanup", jobj("epubs" to epubs, "versions" to versions, "orphans" to orphans, "jobs" to false), 300_000).obj("freed"); disk = Server.obj("/storage", null, 120_000); "تحرّر {}".put(Offline.size(r.keys.sumOf { r.num(it) }.toLong())) }
    fun copyList() = act { host.copy(Server.ask("/export", null, 60_000)); "اننسخت القائمة (روايات وإعدادات)" }
    fun takeList(s: String) = act { val o = Json.obj(s) ?: return@act "النص مو قائمة أرشيف من جليس"; val n = Server.obj("/import", o, 120_000).int("novels"); "السيرفر بيأرشف {}".put(Words.cnt(n, Words.novels)) } }

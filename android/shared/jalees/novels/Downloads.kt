package jalees.novels

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import jalees.base.*
import jalees.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream

/** Is there a connection at all? Told by the phone; a download waits for it instead of failing chapter after chapter. */
object Connection { private val on = MutableStateFlow(true); val online get() = on.value; fun heard(v: Boolean) { on.value = v }; suspend fun back() { on.first { it } } }

/** Chapters brought down one after another, quietly, to be read with no connection (Downloads.swift, PackDownload.swift). The queue is kept: it goes on after Jalees was closed, waits while there is no connection, and stops (never empties) when a site refuses. */
object Downloads {
    var waiting by mutableStateOf(emptyList<Int>()); private set
    var done by mutableIntStateOf(0); private set
    /** the ones that did not come in this run */
    var failed by mutableStateOf(emptyList<Int>()); private set
    var fromServer by mutableIntStateOf(0); private set
    /** stopped for now, by him or by a site that refuses: «كمّل» goes on from where it stopped */
    var paused by mutableStateOf(false); private set
    var offline by mutableStateOf(false); private set
    /** asked for again from their site: the saved copy stays until the new one is here */
    private val anew = HashSet<Int>(); private var job: Job? = null
    val active get() = waiting.isNotEmpty() && !paused
    /** between two chapters, for the site's sake (the tests wait for nothing) */
    var rest = 350L

    fun line(left: Int) = if (paused) "التحميل موقّف · باقي $left" else if (offline) "ينتظر الاتصال · باقي $left" else "يحمّل · باقي $left"

    fun add(ids: List<Int>) {
        // many chapters of one novel: his server gives them as one file
        if (ids.size >= Packs.LEAST && Server.usable && ids.none { it in anew } && Db.query("SELECT DISTINCT novel FROM chapters WHERE id IN (${ids.joinToString(",")})").size == 1) { ui.launch { if (!Packs.start(ids)) queue(ids) }; return }
        queue(ids)
    }
    fun queue(ids: List<Int>) { val q = waiting.toSet(); val fresh = ids.filter { it !in q && !Packs.coming(it) }; if (fresh.isEmpty()) return; if (waiting.isEmpty()) begin(); failed = failed - fresh.toSet(); waiting = waiting + fresh; paused = false; save(); start() }
    fun again(ids: List<Int>) { anew.addAll(ids); waiting = waiting - ids.toSet(); queue(ids) }
    fun retry(ids: List<Int>) { failed = failed - ids.toSet(); add(ids) }
    fun pause() { paused = true; save(); job?.cancel(); job = null; offline = false; told() }
    fun resume() { paused = false; if (waiting.isNotEmpty()) { save(); start() } }
    /** only these leave the queue (a novel's page), or all */
    fun cancel(ids: Set<Int>? = null) { Packs.cancel(ids); val first = waiting.firstOrNull(); waiting = waiting.filter { ids != null && it !in ids }; failed = failed.filter { ids != null && it !in ids }; anew.retainAll(waiting.toSet()); if (waiting.isEmpty()) paused = false; save(); if (first != null && first !in waiting) { job?.cancel(); job = null; offline = false }; start(); told() }

    private const val KEY = "downloads.waiting"; private const val ANEW = "downloads.anew"
    private fun save() {
        fun keep(k: String, l: List<Int>) = Db.set(k, l.joinToString(",").ifEmpty { null })
        keep(KEY, waiting); keep(ANEW, waiting.filter { it in anew })
    }
    /** the queue left when Jalees was closed goes on by itself */
    fun back() {
        fun ids(k: String) = (Db.get(k) ?: "").split(",").mapNotNull { it.toIntOrNull() }
        Packs.back(); val left = ids(KEY); if (waiting.isNotEmpty() || left.isEmpty()) return; anew.addAll(ids(ANEW).filter { it in left }); val still = left.filter { it in anew || Novels.chapter(it)?.saved == false }; if (still.isEmpty()) { save(); return }; begin(); waiting = still; start()
    }
    private fun begin() { done = 0; failed = emptyList(); fromServer = 0; Server.newRun() }
    internal fun told() = host.working(if (active || Packs.jobs.isNotEmpty()) (if (waiting.isNotEmpty()) line(waiting.size) else "تنزل كاملة") else null)
    private fun start() { if (job?.isActive == true || paused || waiting.isEmpty()) return; told(); job = ui.launch { run() } }
    private fun stop(say: String) { paused = true; Toasts.shared.say(say) }

    private suspend fun run() {
        var silent = 0; val touched = HashSet<Int>()
        while (!paused) { val id = waiting.firstOrNull() ?: break
            if (!Connection.online) { offline = true; told(); Connection.back(); offline = false; told(); continue }
            val c = Novels.chapter(id); if (c == null || c.saved && id !in anew) { finish(id); done++; continue }; touched.add(c.novel)
            // his server first: this novel's next chapters it holds come in one request, the rest from the site
            if (id !in anew && Server.usable && !Server.skips(id)) { val got = Server.fill(c, waiting.filter { it !in anew }); if (got.isNotEmpty()) { done += got.size; fromServer += got.size; waiting = waiting.filter { it !in got }; save(); Novels.touched(); told(); continue } }
            try { val src = Novels.novel(c.novel)?.source ?: ""; Novels.text(c, src, again = id in anew); /* its comments come with it */ if (Comments.on && Comments.kept(src) && (id in anew || Comments.saved(c.id) == null)) Comments.keepAll(src, c); done++; silent = 0 }
            catch (e: CancellationException) { throw e }
            catch (e: NovelError) {
                // the site wants its check and it was not passed: the run stops where it is, with one message
                if (e.blocked) { stop("الموقع طلب تحقق ما انحل، ووقفت التحميل مؤقتًا. افتح فصل من الموقع وحلّ التحقق، وبعدها اضغط «كمّل»."); break }
                if (e.code == 0 && e.say.startsWith("تعذّر الاتصال")) { if (!Connection.online) continue; silent++ }
                if (silent >= 4) { stop("الموقع ما يرد، ووقفت التحميل مؤقتًا. «كمّل» في تبويب التحميلات يرجّعه."); break }
                failed = failed + id }
            catch (_: Exception) { failed = failed + id }
            finish(id); if (done % 5 == 0) save(); told(); delay(rest)
        }
        save(); NovelShelf.all(); Novels.touched(); job = null; told(); if (active) start()
    }
    private fun finish(id: Int) { waiting = waiting - id; anew.remove(id) }

    /** everything here is set by the phone's side and the tests */
    suspend fun idle() { while (job?.isActive == true || Packs.jobs.isNotEmpty()) delay(5) }
}

/** A whole novel as one file his server packs (server/pack.js): one line to a chapter, put in their places some at a time. */
object Packs {
    const val LEAST = 40
    data class Job1(val novel: Int, val title: String, val ids: List<Int>, val state: String = "packing", val bytes: Long = 0, val total: Long = 0)
    var jobs by mutableStateOf(emptyList<Job1>()); private set
    private val runs = HashMap<Int, Job>()
    /** what the server's file is read from (the tests put their own): its length, and its bytes */
    var wire: suspend (url: String, token: String, got: suspend (Long, InputStream) -> Unit) -> Unit = { u, t, got -> withContext(Dispatchers.IO) { (java.net.URL(u).openConnection() as java.net.HttpURLConnection).run { try { connectTimeout = 12_000; readTimeout = 60_000; setRequestProperty("x-jalees-token", t); if (responseCode != 200) throw java.io.IOException("$responseCode"); inputStream.use { got(contentLengthLong, it) } } finally { disconnect() } } } }

    fun coming(c: Int) = jobs.any { c in it.ids }
    fun has(only: Set<Int>?) = jobs.any { j -> only == null || j.ids.any { it in only } }
    private fun save() = Db.set("packs", if (jobs.isEmpty()) null else Json.write(jobs.map { jobj("novel" to it.novel, "title" to it.title, "ids" to it.ids) }))
    private fun set(n: Int, f: (Job1) -> Job1) { jobs = jobs.map { if (it.novel == n) f(it) else it } }
    private fun gone(n: Int) { jobs = jobs.filter { it.novel != n }; runs.remove(n); save() }
    /** one left unfinished when Jalees was closed: its chapters go to the queue */
    fun back() { val l = (Json.parseOrNull(Db.get("packs") ?: "") as? List<*>)?.mapNotNull { @Suppress("UNCHECKED_CAST") (it as? JObj) } ?: return; Db.set("packs", null); for (j in l) ui.launch { val ids = j.arr("ids").mapNotNull { (it as? Number)?.toInt() }.filter { Novels.chapter(it)?.saved == false }; if (ids.isNotEmpty()) Downloads.add(ids) } }

    /** False when it can't (not there, off, too few): the queue takes them. */
    suspend fun start(ids: List<Int>): Boolean {
        val n = ids.firstOrNull()?.let(Novels::chapter)?.let { Novels.novel(it.novel) } ?: return false; if (!Server.usable || !n.fromSite || jobs.any { it.novel == n.id }) return false
        val mine = ids.toSet(); val rows = Novels.chapters(n.id).filter { it.id in mine && !it.saved && !it.locked }; if (rows.size < LEAST) return false
        jobs = jobs + Job1(n.id, n.title, rows.map { it.id }); save(); host.working("سيرفرك يجهّزها…")
        val o = try { Json.obj(Server.ask("/pack", jobj("url" to n.url, "urls" to rows.map { it.url }, "comments" to Comments.on), 300_000)) } catch (_: Server.Failed) { null }; val id = o?.str("id") ?: ""
        if (id.isEmpty() || jobs.none { it.novel == n.id }) { gone(n.id); return false }
        set(n.id) { it.copy(state = "coming", total = o!!.num("bytes").toLong()) }
        runs[n.id] = ui.launch { val f = File.createTempFile("pack", ".gz"); try { bring(id, n.id, f); set(n.id) { it.copy(state = "saving") }; withContext(Dispatchers.IO) { unpack(f.inputStream(), rows.associate { it.url to it.id }) } } catch (e: CancellationException) { gone(n.id); throw e } catch (_: Exception) {} finally { f.delete() }
            // what the file lacks goes to the queue before this ends: with a gap between them Android would stop the work of an app in the background, and not let it start again
            val left = rows.map { it.id }.filter { Novels.chapter(it)?.saved == false }; if (left.isNotEmpty()) { set(n.id) { j -> j.copy(ids = j.ids - left.toSet()) }; Downloads.queue(left) }
            gone(n.id); Novels.touched(); NovelShelf.all(); Downloads.told() }
        return true
    }
    private suspend fun bring(id: String, novel: Int, f: File) = wire(Server.url + "/pack/" + id, Server.token) { total, i -> f.outputStream().use { o -> val b = ByteArray(65536); var sum = 0L; var told = 0L; while (true) { currentCoroutineContext().ensureActive(); val k = i.read(b); if (k < 0) break; o.write(b, 0, k); sum += k; if (sum - told > 300_000) { told = sum; val s = sum; set(novel) { it.copy(bytes = s, total = if (total > 0) total else it.total) } } } } }
    fun cancel(only: Set<Int>? = null) { for (j in jobs.filter { j -> only == null || j.ids.any { it in only } }) { runs[j.novel]?.cancel(); gone(j.novel) } }

    /** Some chapters at a time, never the whole file at once. How many went in. */
    fun unpack(i: InputStream, ids: Map<String, Int>): Int { var n = 0; val some = ArrayList<Triple<Int, Text, JObj?>>()
        fun put() { Db.together { for ((c, t, _) in some) Novels.keep(c, t) }; for ((c, _, m) in some) m?.let { Comments.fromServer(c, it) }; n += some.size; some.clear() }
        BufferedReader(GZIPInputStream(i).reader()).useLines { l -> for (x in l) { val o = Json.obj(x) ?: continue; val id = ids[o.str("url")] ?: continue; val p = o.strs("paras"); if (p.isEmpty()) continue; some.add(Triple(id, Text(o.str("title"), p, 0, if (o["breaks"] is List<*>) o.arr("breaks").mapNotNull { (it as? Number)?.toInt() } else null), o.optObj("comments"))); if (some.size >= 40) put() } }; put(); return n }
}

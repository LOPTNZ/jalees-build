package jalees.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import jalees.base.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/** The library in memory, read from and saved to state.json with its pictures in img/ (the iPhone's own two places). */
object Library {
    private lateinit var root: File
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writing = Mutex()
    private var saving: Job? = null
    /** a save that failed (a full disk): told once to the owner */
    var onFailed: () -> Unit = {}

    var state by mutableStateOf(AppState(empty()))
        private set
    var firstRun = false
        private set

    fun open(dir: File, seed: JObj? = null) {
        root = dir; imgDir.mkdirs()
        val f = File(root, "state.json")
        val o = f.takeIf { it.exists() }?.let { Json.obj(it.readText()) }?.takeIf { it["books"] is List<*> }
        // a file that is there but can't be read is kept aside before anything new is written
        if (o == null && f.exists()) f.copyTo(File(root, "state.unreadable-${System.currentTimeMillis() / 1000}.json"))
        firstRun = o == null
        state = AppState(upgrade(o ?: seed ?: empty()))
    }

    private val imgDir get() = File(root, "img")
    fun imageFile(id: String) = File(imgDir, id.filter { it.isLetterOrDigit() || it in "_-" })
    fun imageBytes(id: String?): ByteArray? = id?.takeIf { it.isNotEmpty() }?.let { imageFile(it).takeIf(File::exists)?.readBytes() }
    fun putImage(bytes: ByteArray, prefix: String = "i", id: String = prefix + uid()): String { imageFile(id).writeBytes(bytes); return id }
    fun deleteImage(id: String?) { if (!id.isNullOrEmpty()) imageFile(id).delete() }

    /** Every change goes through here, so it is saved. */
    fun change(f: (AppState) -> AppState) { state = f(state); schedule() }
    fun changeBook(id: String, f: (Book) -> Book) = change { it.editBook(id, f) }
    fun set(vararg p: Pair<String, Any?>) = change { it.copy(settings = it.settings.edit(*p)) }

    private fun schedule() { saving?.cancel(); saving = io.launch { delay(250); write(state) } }
    /** now, and only back when it is on the disk (the app leaving the screen) */
    suspend fun saveNow() { saving?.cancel(); write(state) }

    /** another library in place of this one (a backup) */
    fun replace(o: JObj) = change { AppState(o) }
    /** the library as it is on the disk now, copied under another name */
    fun keep(name: String) { val f = File(root, "state.json"); if (f.exists()) f.copyTo(File(root, name), overwrite = true) }
    private var kept = false
    private suspend fun write(s: AppState) = writing.withLock {
        val f = File(root, "state.json"); val tmp = File(root, "state.writing.json")
        try {
            // the library as this launch found it, in case something goes wrong
            if (!kept && f.exists()) { f.copyTo(File(root, "state.previous.json"), overwrite = true); kept = true }
            tmp.writeText(Json.write(s.json))
            if (!tmp.renameTo(f)) { tmp.copyTo(f, overwrite = true); tmp.delete() }
        } catch (_: Exception) { tmp.delete(); onFailed() }
    }

    // the rules for what is stored (upgrade, fixBook, blankBook, emptyState)

    fun upgrade(s: JObj): JObj {
        val stored = s.obj("set"); val def = Settings.defaults()
        var set = def + stored
        for (k in listOf("remind", "f", "show")) set = set.with(k to (def.obj(k) + stored.obj(k)))
        if (set.str("shelfTheme") !in listOf("walnut", "library")) set = set.with("shelfTheme" to "walnut")
        return s.with("set" to set, "goals" to (s.optObj("goals") ?: jobj("daily" to 30, "year" to 12)),
            "sessions" to s.objs("sessions").map { if (it["read"] == null) it.with("read" to 1) else it },
            "books" to s.objs("books").map(::fixBook), "ach" to s.obj("ach"), "v" to 3)
    }

    fun blankBook(): JObj = jobj(
        "id" to uid(), "title" to "", "author" to "", "lang" to "ar", "translated" to false, "origLang" to "en", "translator" to "", "narrator" to "",
        "structure" to "volume", "format" to "physical", "audioBy" to "time", "speed" to 1, "series" to false, "volumes" to listOf(Volume.blank().raw),
        "ongoing" to false, "vi" to 0, "pos" to 0, "status" to "want", "genres" to emptyList<String>(), "cols" to emptyList<String>(), "cover" to null, "coverRatio" to null,
        "spine" to null, "spineRatio" to null, "color" to null, "hue" to (Math.random() * 360).toInt(), "dims" to null, "start" to null, "finish" to null, "rating" to 0,
        "review" to "", "moods" to emptyList<String>(), "pace" to "", "volReviews" to emptyMap<String, Any?>(), "readNo" to 1, "history" to emptyList<JObj>(), "target" to "",
        "platform" to "", "link" to "", "isbn" to "",
        "purchase" to jobj("where" to "", "price" to "", "date" to "", "gift" to false, "giftFrom" to ""),
        "loan" to jobj("lent" to false, "lentTo" to "", "lentDate" to "", "borrowed" to false, "borrowedFrom" to "", "borrowedDate" to ""),
        "quotes" to emptyList<JObj>(), "thoughts" to emptyList<JObj>(), "infos" to emptyList<JObj>(), "words" to emptyList<JObj>(), "chars" to emptyList<JObj>(),
        "added" to now(), "opened" to 0)

    fun fixBook(x: JObj): JObj {
        var b = if ("audioBy" in x) x else x.with("audioBy" to if (x.str("format") == "audio") "chapters" else "time")
        val blank = blankBook()
        for ((k, v) in blank) if (k !in b) b = b.with(k to v)
        if (b.arr("volumes").isEmpty()) b = b.with("volumes" to listOf(Volume.blank().raw))
        for (k in listOf("purchase", "loan")) b = b.with(k to (blank.obj(k) + b.obj(k)))
        for (k in listOf("quotes", "thoughts", "infos", "words", "chars", "genres", "cols", "history", "moods")) if (b[k] !is List<*>) b = b.with(k to emptyList<Any?>())
        b = b.with("chars" to b.objs("chars").map { c ->
            var d = if (c.str("gender") == "o") c.with("gender" to "") else c
            for (k in listOf("rel", "custom")) if (d[k] !is List<*>) d = d.with(k to emptyList<Any?>())
            d
        })
        if (b["volReviews"] !is Map<*, *>) b = b.with("volReviews" to emptyMap<String, Any?>())
        // novels and EPUB books keep their highlights and bookmarks on the book
        if (b["novel"] is Map<*, *>) for (k in listOf("marks", "bmarks")) if (b[k] !is List<*>) b = b.with(k to emptyList<Any?>())
        return b
    }

    fun empty(): JObj = jobj("v" to 3, "demo" to false, "books" to emptyList<JObj>(), "sessions" to emptyList<JObj>(), "goals" to jobj("daily" to 30, "year" to 12),
        "set" to Settings.defaults(), "shelf" to null, "timer" to null, "lastBook" to null, "ach" to emptyMap<String, Any?>(), "achInit" to true, "imgMig" to true)

    /** The sample library, its times moved so they end today. */
    fun seed(text: String): JObj {
        val o = Json.obj(text) ?: return empty(); val shift = now() - o.num("seedAt", now())
        val times = setOf("start", "finish", "added", "opened", "at")
        fun move(v: Any?): Any? = when (v) {
            is Map<*, *> -> LinkedHashMap<String, Any?>().apply { for ((k, x) in v) put(k as String, if (k in times && x is Double && x > 1e12) x + shift else move(x)) }
            is List<*> -> v.map(::move)
            else -> v
        }
        @Suppress("UNCHECKED_CAST") return (move(o) as JObj).without("seedAt")
    }
}

package jalees.reading

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import jalees.base.*
import jalees.data.*
import jalees.library.Progress
import jalees.library.RereadSheet
import jalees.ui.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A reading session (Sessions.swift): its clock counts from the times it began and stopped, so it goes on with the app closed. */
object Reading {
    val sounds = listOf("rain" to "مطر", "cafe" to "مقهى", "fire" to "موقد", "waves" to "أمواج")
    /** so long that the clock was more likely forgotten than read by */
    const val LONG = 180.0

    var screen by mutableStateOf(false)
    var at by mutableStateOf(now()); private set
    var volume by mutableStateOf(0.6); private set
    var soundOn by mutableStateOf(false); private set
    private var tick: Job? = null

    val timer: JObj? get() = Library.state.timer
    val book: Book? get() = Library.state.book(timer?.str("bookId"))
    val running get() = timer?.optNum("startedAt") != null
    /** milliseconds read so far */
    fun elapsed(t: JObj? = timer, when1: Double = at): Double = t?.let { it.num("acc") + (it.optNum("startedAt")?.let { s -> maxOf(0.0, when1 - s) } ?: 0.0) } ?: 0.0
    private fun set(f: (JObj) -> JObj) = Library.change { st -> st.timer?.let { st.editRest("timer" to f(it)) } ?: st }

    /** the app opened with a session still on: its clock, its notification and the awake screen come back */
    fun back() { if (timer != null) { at = now(); tickOn(); show(); awake() } }

    fun start(id: String) {
        val b = Library.state.book(id) ?: return
        timer?.let { if (it.str("bookId") != id) Toasts.shared.say("عندك جلسة جارية، أنهِها أولًا"); screen = true; return }
        if (b.status == Status.Done) { Over.sheet { RereadSheet(id, it) }; return }
        at = now()
        Library.change { st -> st.editBook(id) { x -> x.edit("status" to if (x.status in listOf(Status.Want, Status.Dnf, Status.Paused)) "reading" else x.status.key, "start" to (x.start ?: at), "opened" to at) }
            .editRest("timer" to jobj("bookId" to id, "vi" to b.vi, "pos" to b.pos, "startedAt" to at, "acc" to 0, "sessionStart" to at, "cd" to null, "min" to false), "lastBook" to id) }
        awake(); tickOn(); show(); screen = true; host.tick("ok")
    }
    fun pause() { at = now(); val e = elapsed(); set { it.with("acc" to e, "startedAt" to null) }; awake(); show(); warn() }
    fun resume() { at = now(); set { it.with("startedAt" to at) }; awake(); show(); warn() }
    fun hide() { set { it.with("min" to true) }; screen = false }
    fun open() { set { it.with("min" to false) }; screen = true }

    // the countdown

    val left: Double? get() = timer?.optObj("cd")?.let { it.num("at") + it.num("min") * 60_000 - elapsed() }
    fun countdown(min: Int) { at = now(); val e = elapsed(); set { t -> t.with("cd" to jobj("min" to min, "at" to e, "fired" to false)).let { if (it.optNum("startedAt") == null) it.with("startedAt" to at) else it } }; awake(); show(); warn() }
    fun countdownOff() { set { it.with("cd" to null) }; host.cancel("cd") }
    private fun minutesSet() = Words.cnt(timer?.optObj("cd")?.int("min") ?: 0, Words.minutes)
    private fun warn() { host.cancel("cd"); val l = left ?: return; if (running && l > 1000 && timer?.optObj("cd")?.bool("fired") != true) host.later("cd", at + l, "انتهى العد التنازلي".tr, "{} من القراءة".put(minutesSet())) }

    private fun tickOn() { tick?.cancel(); tick = ui.launch { while (timer != null) { step(); delay(if (screen) 250 else 500) } } }
    /** (paused: the clock stands still, and nothing is drawn again) */
    fun step() { if (!running) return; at = now(); val l = left; if (l != null && l <= 0 && timer?.optObj("cd")?.bool("fired") == false) { val m = minutesSet(); set { it.with("cd" to it.obj("cd").with("fired" to true)) }; host.tick("ok"); host.chime(); Toasts.shared.say("انتهى العد التنازلي ($m)") } }

    fun awake() = host.awake(running && Library.state.settings.raw.bool("wake", true))
    private fun show() { val t = timer; val b = book; host.session(if (t == null || b == null) null else SessionShown(b.title, b.posLabel, b.isAudio, (t.optNum("startedAt") ?: at) - t.num("acc"), elapsed(), !running, b.cover)) }

    // sounds behind it

    val sound get() = Library.state.settings.raw.str("sound", "rain")
    fun toggleSound() { soundOn = !soundOn; host.sound(if (soundOn) sound else null, volume.toFloat()) }
    fun nextSound(n: Int) { val i = sounds.indexOfFirst { it.first == sound }.coerceAtLeast(0); val k = sounds[(i + n + sounds.size) % sounds.size].first; Library.set("sound" to k); if (soundOn) host.sound(k, volume.toFloat()) }
    fun loud(v: Double) { volume = v; if (soundOn) host.sound(sound, v.toFloat()) }

    // the end

    /** Where he probably is: where he was, or (listening) where the time and his speed take him. */
    fun suggested(): Pair<Int, Double> { val t = timer ?: return 0 to 0.0; val b = book ?: return 0 to 0.0; if (!b.unit.time) return b.vi to b.pos
        val vi = t.int("vi"); val p = Math.round(t.num("pos") + elapsed() / 60_000 * (if (b.speed > 0) b.speed else 1.0)).toDouble(); return vi to (b.volumes.getOrNull(vi)?.total?.let { minOf(p, it) } ?: p) }
    /** What lies between two places, across volumes. */
    fun between(b: Book, v0: Int, p0: Double, v1: Int, p1: Double): Double { if (v1 < v0 || v1 == v0 && p1 <= p0) return 0.0; if (v1 == v0) return p1 - p0; val v = b.volumes; return (v.getOrNull(v0)?.total ?: p0) - p0 + (v0 + 1 until v1).sumOf { v.getOrNull(it)?.total ?: 0.0 } + p1 }

    /** Kept: null, or why not. [minutes]: the time as he set it right (a clock left running while he slept is not reading). */
    fun save(vi: Int, pos: Double, minutes: Double? = null): String? {
        val t = timer ?: return null; val b = book ?: return null; at = now(); val v = vi.coerceIn(0, maxOf(0, b.volumes.size - 1)); val p = maxOf(0.0, Math.round(pos).toDouble())
        b.volumes.getOrNull(v)?.total?.let { if (p > it) return if (b.unit.time) "الوقت أكبر من مدة الكتاب (${Words.hm(it)})." else "الرقم أكبر من عدد ${b.unit.plu} (${Json.num(it)})." }
        if (minutes != null && minutes > 1440) return "الجلسة أطول من يوم. راجع الساعات والدقائق."
        val ms = minutes?.let { it * 60_000 } ?: elapsed()
        val s = jobj("id" to uid(), "bookId" to b.id, "start" to (t.optNum("sessionStart") ?: (at - ms)), "minutes" to Math.round(ms / 6000) / 10.0, "units" to between(b, t.int("vi"), t.num("pos"), v, p), "unit" to b.unit.key, "vi" to v, "from" to t.num("pos"), "to" to p, "read" to b.readNo)
        Library.change { st -> st.copy(sessions = st.sessions + Session(s)).editBook(b.id) { it.edit("vi" to v, "pos" to p, "opened" to at) }.editRest("lastBook" to b.id, "timer" to null) }
        stop(); Progress.after(b.id, b.vi, b.status); host.tick("ok"); if (Library.state.book(b.id)?.status != Status.Done) Toasts.shared.say("تم حفظ الجلسة"); return null
    }
    fun drop() { Library.change { it.editRest("timer" to null) }; stop(); Toasts.shared.say("ما انحفظت الجلسة") }
    /** everything of it stops (kept, dropped, or another library put in place of this one) */
    fun stop() { if (soundOn) host.sound(null, 0f); soundOn = false; host.awake(false); host.cancel("cd"); host.session(null); tick?.cancel(); tick = null; screen = false }

    fun clock(ms: Double, long: Boolean = false): String { val s = (ms / 1000).toLong(); val l = java.util.Locale.US; return if (long) "%02d:%02d:%02d".format(l, s / 3600, s / 60 % 60, s % 60) else if (s >= 3600) "%d:%02d:%02d".format(l, s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(l, s / 60, s % 60) }
}

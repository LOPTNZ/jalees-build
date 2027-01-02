package jalees.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.data.Library
import jalees.data.Status
import jalees.novels.Db
import jalees.ui.*

/** «قفل جليس» (AppLock.swift): covered as soon as he leaves it, opened by his finger, his face or the phone's own code; a short trip out may be let pass. */
@Stable object Lock {
    private var turn by mutableIntStateOf(0)
    val on: Boolean get() { turn; return Db.open && Db.get("lock.on") == "1" }
    /** seconds away before it locks again: 0, 60, 300 */
    var grace: Int get() { turn; return Db.get("lock.grace")?.toIntOrNull() ?: 0 }
        set(v) { Db.set("lock.grace", "$v"); turn++ }
    var locked by mutableStateOf(false); private set
    var failed by mutableStateOf(false); private set
    private var left: Double? = null; private var asking = false
    /** Jalees itself sent him out (the camera, a file, a site to sign in to): he has a while to come back. Good for the going out that
        follows at once: one left over (a file chosen before the lock was on) let the next trip pass with no lock for three minutes */
    var errand: Boolean get() = sent?.let { clock() - it in 0.0..10_000.0 } == true; set(v) { sent = if (v) clock() else null }
    private var sent: Double? = null; private var sentOut = false
    /** the time, for the tests */
    var clock: () -> Double = ::now

    private fun set(v: Boolean) { Db.set("lock.on", if (v) "1" else null); turn++; host.hide(v); Reminder.sync(); host.widgets() }
    /** turning it on asks once, so a phone with no code can't lock him out */
    fun turn(v: Boolean) { if (!v) { locked = false; left = null; set(false); return }; if (!host.locks) { Toasts.shared.say("فعّل رمز الجوال أو البصمة أول من إعدادات الجوال"); return }; asking = true; host.unlock("تأكيد قفل جليس".tr) { ok -> asking = false; if (ok) { set(true); Toasts.shared.say("جليس صار يتقفل") } } }
    fun started() { host.hide(on); if (on) { locked = true } }
    fun away() { if (on && !asking && !locked && left == null) { left = clock(); sentOut = errand }; sent = null }
    fun back() { sent = null; val out = sentOut; sentOut = false; if (!on) { locked = false; left = null; return }; if (asking) return; val t = left; left = null; if (!locked && t != null) { val e = clock() - t; val may = maxOf(grace, if (out) 180 else 0); if (e < 0 || e >= may * 1000) locked = true }; if (locked) open() }
    fun open() { if (!locked || asking) return; asking = true; failed = false; host.unlock("افتح جليس".tr) { ok -> asking = false; if (ok) { locked = false; left = null } else failed = true } }
    fun forget() { locked = false; failed = false; left = null; asking = false; sent = null; sentOut = false; clock = ::now }

    /** over everything, its sheets too */
    @Composable fun Cover() { if (!locked) return; val l = L; host.Back(true) { host.leave() }
        Column(Modifier.fillMaxSize().background(l.bg).press(dim = 1f) {}, Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Icon(Ic.Lock, 30, l.primary); T("جَليس", display(44, Bold, l.primary)); Box(Modifier.height(48.dp)) { if (failed) JButton("افتح جليس", primary = true, icon = Ic.Lock) { open() } } } }
}

/** «التذكير اليومي»: once a day at his time, not on a day whose goal is met; with the lock on it names no book (it shows on the phone's locked screen). */
object Reminder { private var last: List<Any> = emptyList()
    fun text(): String { val st = Library.state; val b = if (Lock.on) null else st.book(st.lastBookId()); return (if (b != null && b.status == Status.Reading) "«{}» بانتظارك · ".put(b.title) else "") + "هدفك {}".put(Words.cnt(st.daily, Words.minutes)) }
    fun sync(force: Boolean = false) { val st = Library.state; val r = st.settings.raw.obj("remind"); val now = listOf(r.bool("on"), r.str("time", "21:00"), text(), st.todayMin >= st.daily, Words.dkey(now())); if (now == last && !force) return; last = now; host.remind(r.bool("on"), r.str("time", "21:00"), text(), st.todayMin >= st.daily) }
    fun set(vararg p: Pair<String, Any?>) { Library.set("remind" to jobj("time" to "21:00").let { it + Library.state.settings.raw.obj("remind") }.with(*p)); sync() } }

/** The app's language, kept by the phone; a change draws everything anew. */
object Language { var turn by mutableIntStateOf(0); private set; fun set(en: Boolean) { if (en == Lang.english) return; Lang.set(en); host.language(en); turn++ } }

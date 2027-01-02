package jalees.library

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.data.*
import jalees.reading.Reading
import jalees.ui.*

// Finishing a book or a volume and its review, reading it again, a read taken out, a session set right, his lists.

object Finish {
    private val moods = listOf("مشوّق", "مظلم", "مضحك", "عاطفي", "ملهم", "غامض", "متوتر", "حزين", "هادئ", "مغامر", "عميق", "خفيف")
    fun open(id: String, volume: String?, congrats: Boolean) = Over.sheet(tall = true) { FinishSheet(id, volume, congrats, it) }

    /** «مبروك، أنهيته» / «أنهيت المجلد» / «مراجعتك» */
    @Composable fun FinishSheet(id: String, volume: String?, congrats: Boolean, close: () -> kotlin.Unit) {
        val b = Library.state.book(id) ?: return; val vi = volume?.let { v -> b.volumes.indexOfFirst { it.id == v } }?.takeIf { it >= 0 }; val old = remember { volume?.let { b.raw.obj("volReviews").obj(it) } ?: b.raw }
        var rating by remember { mutableDoubleStateOf(old.num("rating")) }; var review by remember { mutableStateOf(old.str("review")) }; var mood by remember { mutableStateOf(b.moods) }; var pace by remember { mutableStateOf(b.pace) }; var finish by remember { mutableDoubleStateOf(b.finish ?: now()) }; var hide by remember { mutableStateOf(b.raw.bool("reviewSpoiler")) }; var err by remember { mutableStateOf("") }
        fun leave() { if (review.trim() != old.str("review").trim()) Over.ask("تترك المراجعة؟", "اللي كتبته ما انحفظ، وبيروح إذا طلعت.", "اطلع بدون حفظ", no = "أكمل") { close() } else close() }
        LeaveGuard({ review.trim() != old.str("review").trim() }, ::leave)
        fun save() {
            if (vi != null) Library.changeBook(id) { it.edit("volReviews" to it.raw.obj("volReviews").with(volume to jobj("rating" to rating, "review" to review.trim(), "at" to now()))) }
            else { b.start?.let { if (finish < it - DAY) { err = "تاريخ الانتهاء قبل تاريخ البدء."; return } }
                Library.changeBook(id) { x -> x.edit("rating" to rating, "review" to review.trim(), "reviewSpoiler" to (hide && review.isNotBlank()), "moods" to mood, "pace" to pace).let { if (it.status == Status.Done) it.edit("finish" to finish) else it } } }
            close(); Toasts.shared.say("تم حفظ المراجعة")
        }
        SheetPage(if (congrats) if (vi != null) "أنهيت المجلد" else "مبروك، أنهيته" else "مراجعتك", ::leave) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) { Cover(b, 64.dp / b.coverAspect.toFloat(), radius = 6.dp, marks = false)
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { if (vi != null) { Plain("المجلد ${vi + 1}".tr + b.volumes[vi].title.let { if (it.isEmpty()) "" else " · $it" }, body(16, Semi)); Plain(b.title, body(13, color = L.ink2)) } else { Plain(b.title, body(16, Semi)); if (b.readNo > 1) T("القراءة ${Words.ord(b.readNo)}", body(13, color = L.ink2)) } } }
            Row(verticalAlignment = Alignment.CenterVertically) { T("تقييمك", body(13.5, Medium, L.ink2), Modifier.weight(1f)); Stars(rating, 30) { rating = it } }
            if (vi == null) { Label("كيف كان الكتاب؟"); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (m in moods) Chip(m, m in mood) { mood = if (m in mood) mood - m else mood + m } }
                Label("الإيقاع"); Seg(listOf("slow" to "بطيء", "mid" to "متوسط", "fast" to "سريع", "" to "غير محدد"), pace) { pace = it } }
            Label(if (vi != null) "مراجعتك للمجلد" else "مراجعتك"); Field(review, { review = it }, "وش عجبك؟ وش ما عجبك؟ لمن تنصح فيه؟", lines = 400, min = 140.dp, style = quote(18), label = "مراجعتك")
            if (review.isNotBlank() && vi == null) SwitchRow("المراجعة فيها حرق", hide, "تتغطى لين تضغط عليها") { hide = it }
            if (vi == null && b.status == Status.Done) DayRow("تاريخ الانتهاء", finish, max = now()) { finish = it ?: now() }
            if (err.isNotEmpty()) T(err, body(14, color = L.danger))
            JButton("حفظ", Modifier.fillMaxWidth(), primary = true) { save() }
            if (congrats) Box(Modifier.fillMaxWidth().press(run = ::leave).heightIn(min = 44.dp), Alignment.Center) { T("لاحقًا", body(15, color = L.ink2)) }
        }
    }
}

/** What would tell too much is covered until it is pressed (Android before 12 has no blur: there the words are not drawn at all). */
@Composable fun Spoiler(on: Boolean, what: @Composable () -> kotlin.Unit) { var open by remember { mutableStateOf(false) }
    if (!on || open) Box(if (on) Modifier.press(dim = 1f) { open = false } else Modifier) { what() } else Box(Modifier.press(label = "فيه حرق، اضغط ليظهر") { open = true }.fillMaxWidth(), Alignment.Center) { Box(if (host.blurs) Modifier.blur(14.dp) else Modifier.alpha(0f)) { what() }; Row(Modifier.clip(Corner.pill).background(L.surface2).padding(horizontal = 12.dp, vertical = 6.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(Ic.EyeOff, 15, L.ink2); T("فيه حرق، اضغط ليظهر", body(13, color = L.ink2), lines = 1) } } }
/** «ابدأ قراءة جديدة» */
@Composable fun RereadSheet(id: String, close: () -> kotlin.Unit) { val b = Library.state.book(id) ?: return; val no = b.readNo; fun go(now: Boolean) { Reads.again(id); close(); if (now) Reading.start(id) else Toasts.shared.say("بدأت القراءة ${Words.ord(no + 1)}") }
    SheetPage(b.verbs.again, close) { T("تبدأ القراءة ${Words.ord(no + 1)} لـ«${b.title}»؟", body(16)); Hint("تقدمك يرجع للصفر، وقراءتك ${Words.ord(no)} بتواريخها وتقييمها ومراجعتها تنحفظ في سجل القراءات. الاقتباسات والشخصيات والكلمات تبقى للكتاب.")
        JButton("ابدأ ${b.verbs.sess} الآن", Modifier.fillMaxWidth(), primary = true, icon = Ic.Play) { go(true) }; JButton("ابدأ بدون جلسة", Modifier.fillMaxWidth()) { go(false) } } }

/** «إلغاء القراءة» / «حذف القراءة» */
@Composable fun ReadDelSheet(id: String, n: Int, close: () -> kotlin.Unit) { val b = Library.state.book(id) ?: return; val cur = n == b.readNo; val undoing = cur && b.status != Status.Done; val k = Library.state.sessions.count { it.bookId == id && it.read == n }
    fun go() { if (Reading.timer?.str("bookId") == id) { Toasts.shared.say("أنهِ الجلسة الجارية أولًا"); return }; val s = Reads.snapshot(id) ?: return; val say = Reads.remove(id, n); close(); if (say != null) Toasts.shared.say(say) { Reads.restore(s) } }
    SheetPage(if (undoing) "إلغاء القراءة ${Words.ord(n)}" else "حذف القراءة ${Words.ord(n)}", close) {
        T(if (cur) "ترجع قراءتك ${Words.ord(b.history.lastOrNull()?.int("n") ?: 1)} لـ«${b.title}» كما انتهت، بتاريخها وتقييمها ومراجعتها، وكأنك ما بدأت هذه القراءة." else "تنشال القراءة ${Words.ord(n)} من سجل «${b.title}»، والقراءات بعدها يتعدل ترقيمها.", body(15.5), line = 1.6f)
        Hint((if (k > 0) "تنحذف جلساتها (".tr + Words.cnt(k, Words.sessions) + ") من الإحصائيات. ".tr else "") + "الاقتباسات والأفكار والكلمات تبقى للكتاب. وتقدر تتراجع بعدها مباشرة.".tr)
        JButton(if (undoing) "ألغِ القراءة" else "احذف القراءة", Modifier.fillMaxWidth(), danger = true, icon = Ic.Trash) { go() }; JButton("رجوع", Modifier.fillMaxWidth(), run = close) } }

/** «جلسة …»: its length set right, or the session deleted. */
@Composable fun SessionSheet(id: String, close: () -> kotlin.Unit) { val s = Library.state.sessions.firstOrNull { it.id == id } ?: return; val b = Library.state.book(s.bookId); var min by remember { mutableDoubleStateOf(Math.round(s.minutes).toDouble()) }; var err by remember { mutableStateOf("") }
    SheetPage("جلسة ".tr + Words.date(s.start), close, b?.title) { Label("المدة"); TimeBoxes(min) { min = it; err = "" }; if (err.isNotEmpty()) T(err, body(14, color = L.danger))
        JButton("حفظ", Modifier.fillMaxWidth(), primary = true) { if (min < 1 || min > 1440) err = "اكتب مدة بين دقيقة و24 ساعة." else { Library.change { st -> st.copy(sessions = st.sessions.map { if (it.id == id) Session(it.raw.with("minutes" to min)) else it }) }; close(); Toasts.shared.say("تم تعديل الجلسة") } }
        JButton("حذف الجلسة", Modifier.fillMaxWidth(), danger = true, icon = Ic.Trash) { val at = Library.state.sessions.indexOfFirst { it.id == id }; Library.change { st -> st.copy(sessions = st.sessions.filter { it.id != id }) }; close(); Toasts.shared.say("تم حذف الجلسة") { Library.change { st -> if (st.sessions.any { it.id == id }) st else st.copy(sessions = st.sessions.toMutableList().apply { add(at.coerceIn(0, size), s) }) } } } } }

/** «القوائم»: his own lists, and which of them this book is in. */
@Composable fun ListsSheet(id: String, close: () -> kotlin.Unit) { val st = Library.state; val l = L; val mine = st.book(id)?.cols ?: emptyList(); val all = (st.allCols.keys + mine).toSortedSet().toList(); var name by remember { mutableStateOf("") }; var emoji by remember { mutableStateOf("⭐️") }
    fun add() { val n = name.trim(); if (n.isEmpty()) return; Lists.set(n, emoji); if (n !in mine) Lists.toggle(id, n); name = "" }
    SheetPage("القوائم", close) {
        if (all.isEmpty()) Hint("ما عندك قوائم بعد. سوّ وحدة، مثل «⭐️ المفضّلة» أو «⏳ أكملها بعدين».") else Column { for (c in all) { val on = c in mine; Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            MenuOf({ listOf(Head("إيموجي القائمة")) + Lists.emojis.chunked(8).map { row -> Row8(row, Lists.emoji(c)) { e -> Lists.set(c, e) } } + Pick("بدون إيموجي", icon = Ic.Close) { Lists.set(c, "") } + Rule + Pick("احذف القائمة", icon = Ic.Trash, danger = true) { Lists.remove(c) } }) { open -> Box(Modifier.press(label = "غيّر إيموجي القائمة", run = open).size(40.dp).clip(CircleShape).background(l.surface2), Alignment.Center) { if (Lists.emoji(c).isEmpty()) Icon(Ic.Plus, 18, l.ink2) else Plain(Lists.emoji(c), body(20), lines = 1) } }
            Row(Modifier.weight(1f).press { host.tick(); Lists.toggle(id, c) }.heightIn(min = 48.dp).semantics { selected = on }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Plain(c, body(15.5), lines = 1); Plain("${st.allCols[c] ?: 0}", body(13, color = l.ink2), Modifier.weight(1f), 1); Icon(if (on) Ic.CheckCircle else Ic.Circle, 22, if (on) l.primary else l.ink2) } } }
            Hint("اضغط الإيموجي لتغييره أو لحذف القائمة.") }
        Label("قائمة جديدة"); Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (e in Lists.emojis) Box(Modifier.press(label = e) { emoji = e }.size(40.dp).clip(CircleShape).background(if (e == emoji) l.accentSoft else l.surface2), Alignment.Center) { Plain(e, body(20), lines = 1) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Plain(emoji, body(22), lines = 1); Field(name, { name = it }, "اسم القائمة", Modifier.weight(1f), min = 44.dp, style = body(15), keys = KeyboardOptions(imeAction = ImeAction.Done), actions = KeyboardActions { add() }); JButton("أضف", small = true, on = name.isNotBlank()) { add() } }
    } }

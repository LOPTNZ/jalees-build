package jalees.goals

import androidx.compose.ui.graphics.vector.ImageVector
import jalees.base.*
import jalees.data.*
import jalees.ui.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

// The numbers behind the goals, the statistics and the achievements (Achievements.swift), worked out from the sessions, the reads and the notebook each time.

class FinishedRead(val book: Book, val finish: Double, val rating: Double)
class Streak(val cur: Int, val best: Int, val today: Boolean)
fun dayOf(ms: Double): LocalDate = Instant.ofEpochMilli(ms.toLong()).atZone(ZoneId.systemDefault()).toLocalDate()
fun LocalDate.noon(): Double = atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli().toDouble()
private val LocalDate.key get() = Words.dkey(noon())

/** every finished read: earlier ones from the history, and the one he finished now */
val AppState.finishedReads: List<FinishedRead> get() = books.flatMap { b -> b.history.filter { it.num("finish") > 0 }.map { FinishedRead(b, it.num("finish"), it.num("rating")) } + if (b.status == Status.Done) listOf(FinishedRead(b, b.finish ?: 0.0, b.rating)) else emptyList() }
val Book.everDone get() = status == Status.Done || history.any { it.num("finish") > 0 }
fun AppState.finishedIn(year: Int) = finishedReads.filter { it.finish > 0 && dayOf(it.finish).year == year }
val AppState.finishedThisYear get() = finishedIn(LocalDate.now().year).size
fun AppState.unitsRead(u: String) = sessions.sumOf { if (it.unit == u) it.units else 0.0 }
val AppState.totalMin get() = sessions.sumOf { it.minutes }
fun AppState.countAll(k: NoteKind) = books.sumOf { it.raw.arr(k.listKey).size }
/** days in a row with reading: today doesn't break the run until it ends; and the best run ever */
val AppState.streak: Streak get() { val m = daysRead; val t = LocalDate.now(); fun has(d: LocalDate): Boolean { return (m[d.key] ?: 0.0) > 0 }; val today = has(t); var d = if (today) t else t.minusDays(1); var cur = 0; while (cur < 4000 && has(d)) { cur++; d = d.minusDays(1) }
    var best = 0; var run = 0; var prev = Long.MIN_VALUE; for (n in m.filter { it.value > 0 }.keys.mapNotNull { try { LocalDate.parse(it).toEpochDay() } catch (_: java.time.DateTimeException) { null } }.sorted()) { run = if (n == prev + 1) run + 1 else 1; best = maxOf(best, run); prev = n }; return Streak(cur, best, today) }
val AppState.goalDays get() = daysRead.values.count { it >= daily }
val AppState.reviewsCount get() = books.sumOf { b -> (if (b.review.isNotEmpty()) 1 else 0) + b.history.count { it.str("review").isNotEmpty() } + b.raw.obj("volReviews").let { v -> v.keys.count { v.obj(it).str("review").isNotEmpty() } } }
val AppState.listenMin: Double get() { val a = books.filter { it.isAudio }.map { it.id }.toSet(); return sessions.sumOf { if (it.bookId in a) it.minutes else 0.0 } }
private fun AppState.began(h: IntRange) = sessions.any { Instant.ofEpochMilli(it.start.toLong()).atZone(ZoneId.systemDefault()).hour in h }

class Achievement(val id: String, val group: Int, val title: String, val detail: String, val icon: ImageVector, val goal: Double, val value: (AppState) -> Double)
object Achievements {
    val groups = listOf("الكتب", "الصفحات والفصول", "الوقت والاستمرار", "الدفتر", "مميزة")
    private fun a(id: String, g: Int, t: String, d: String, i: ImageVector, goal: Int, v: (AppState) -> Number) = Achievement(id, g, t, d, i, goal.toDouble()) { v(it).toDouble() }
    private fun f(b: Boolean) = if (b) 1 else 0
    val all: List<Achievement> by lazy { listOf(
        a("b1", 0, "أول كتاب", "أنهِ أول كتاب", Ic.BookClosed, 1) { it.finishedReads.size }, a("b5", 0, "خمسة كتب", "أنهِ 5 كتب", Ic.BookClosed, 5) { it.finishedReads.size }, a("b10", 0, "رف كامل", "أنهِ 10 كتب", Ic.Shelf, 10) { it.finishedReads.size }, a("b25", 0, "قارئ نهم", "أنهِ 25 كتابًا", Ic.Shelf, 25) { it.finishedReads.size }, a("b50", 0, "نصف المئة", "أنهِ 50 كتابًا", Ic.Trophy, 50) { it.finishedReads.size }, a("b100", 0, "المئوية", "أنهِ 100 كتاب", Ic.Trophy, 100) { it.finishedReads.size }, a("yr", 0, "تحدي السنة", "حقق هدف السنة", Ic.Flag, 1) { f(it.finishedThisYear >= it.yearGoal) },
        a("p100", 1, "مئة صفحة", "اقرأ 100 صفحة", Ic.BookClosed, 100) { it.unitsRead("page") }, a("p1k", 1, "ألف صفحة", "اقرأ 1,000 صفحة", Ic.BookClosed, 1000) { it.unitsRead("page") }, a("p5k", 1, "خمسة آلاف صفحة", "اقرأ 5,000 صفحة", Ic.Stack, 5000) { it.unitsRead("page") }, a("p10k", 1, "عشرة آلاف صفحة", "اقرأ 10,000 صفحة", Ic.Trophy, 10_000) { it.unitsRead("page") }, a("c100", 1, "مئة فصل", "اقرأ أو استمع إلى 100 فصل", Ic.Tablet, 100) { it.unitsRead("chapter") }, a("c1k", 1, "ألف فصل", "1,000 فصل", Ic.Tablet, 1000) { it.unitsRead("chapter") },
        a("epic", 1, "ملحمة", "أنهِ كتابًا فيه 800 صفحة أو 1,000 فصل أو 20 ساعة استماع", Ic.Sparkle, 1) { s -> f(s.books.any { b -> b.everDone && b.sumTotal >= when (b.unit) { Measure.Page -> 800; Measure.Min -> 1200; else -> 1000 } }) },
        a("h1", 2, "أول ساعة", "ساعة قراءة", Ic.Clock, 1) { it.totalMin / 60 }, a("h10", 2, "عشر ساعات", "10 ساعات", Ic.Clock, 10) { it.totalMin / 60 }, a("h50", 2, "خمسون ساعة", "50 ساعة", Ic.Clock, 50) { it.totalMin / 60 }, a("h100", 2, "مئة ساعة", "100 ساعة", Ic.Trophy, 100) { it.totalMin / 60 },
        a("s3", 2, "بداية عادة", "3 أيام متتالية", Ic.Flame, 3) { it.streak.best }, a("s7", 2, "أسبوع كامل", "7 أيام متتالية", Ic.Flame, 7) { it.streak.best }, a("s30", 2, "شهر بلا انقطاع", "30 يومًا متتالية", Ic.Flame, 30) { it.streak.best }, a("s100", 2, "مئة يوم", "100 يوم متتالي", Ic.Trophy, 100) { it.streak.best }, a("gd30", 2, "عادة راسخة", "حقق هدفك اليومي في 30 يومًا", Ic.Flag, 30) { it.goalDays }, a("mar", 2, "ماراثون", "جلسة واحدة ساعتين أو أكثر", Ic.Clock, 1) { s -> f(s.sessions.any { it.minutes >= 120 }) },
        a("q1", 3, "أول اقتباس", "احفظ أول اقتباس", Ic.Quote, 1) { it.countAll(NoteKind.Quote) }, a("q25", 3, "جامع الاقتباسات", "25 اقتباسًا", Ic.Quote, 25) { it.countAll(NoteKind.Quote) }, a("t10", 3, "عقل مشتعل", "10 أفكار", Ic.Bulb, 10) { it.countAll(NoteKind.Thought) }, a("w20", 3, "قاموس صغير", "20 كلمة", Ic.Word, 20) { it.countAll(NoteKind.Word) }, a("w100", 3, "قاموس كبير", "100 كلمة", Ic.Word, 100) { it.countAll(NoteKind.Word) }, a("ch10", 3, "راوي الشخصيات", "10 شخصيات", Ic.Person, 10) { it.countAll(NoteKind.Char) }, a("rv5", 3, "ناقد", "اكتب 5 مراجعات", Ic.Pencil, 5) { it.reviewsCount },
        a("night", 4, "سهران مع كتاب", "جلسة بعد منتصف الليل", Ic.Moon, 1) { f(it.began(0..3)) }, a("dawn", 4, "قارئ الفجر", "جلسة بين الرابعة والسابعة صباحًا", Ic.Sun, 1) { f(it.began(4..6)) }, a("re", 4, "العودة للحبيب", "أعد قراءة كتاب", Ic.Refresh, 1) { s -> f(s.books.any { it.history.isNotEmpty() }) }, a("ser", 4, "السلسلة كاملة", "أنهِ سلسلة كاملة", Ic.Stack, 1) { s -> f(s.books.any { it.series && it.everDone }) }, a("lang", 4, "بلا حدود", "أنهِ كتبًا بثلاث لغات", Ic.Globe, 3) { s -> s.books.filter { it.everDone }.map { it.lang }.toSet().size },
        a("aud", 4, "أذن صاغية", "أنهِ كتابًا صوتيًا", Ic.Headphones, 1) { s -> f(s.books.any { it.isAudio && it.everDone }) }, a("aud10", 4, "رفيق الطريق", "10 ساعات استماع لكتب صوتية", Ic.Headphones, 10) { it.listenMin / 60 }, a("aud50", 4, "مستمع عتيق", "50 ساعة استماع", Ic.Headphones, 50) { it.listenMin / 60 }, a("lib50", 4, "صاحب مكتبة", "50 كتابًا في مكتبتك", Ic.Shelf, 50) { it.books.size }) }
    /** when it was reached (ms), 0 when only that it was; null: not yet */
    fun at(id: String, s: AppState): Double? = when (val v = s.ach[id]) { is Number -> v.toDouble().takeIf { it > 0 }; true -> 0.0; else -> null }
    fun on(a: Achievement, s: AppState) = at(a.id, s) != null || a.value(s) >= a.goal
    /** What is newly reached is kept, and told; the first time after the app is put on the phone it is kept quietly. */
    fun check() { val s = Library.state; val new = all.filter { at(it.id, s) == null && it.value(s) >= it.goal }; val first = !s.rest.bool("achInit"); if (new.isEmpty() && !first) return
        Library.change { it.editRest("ach" to it.ach.with(*new.map { a -> a.id to now() }.toTypedArray()), "achInit" to true) }; if (first) return; host.tick("ok"); for (a in new) Toasts.shared.say("إنجاز جديد: {}".put(a.title.tr), win = true) }
}

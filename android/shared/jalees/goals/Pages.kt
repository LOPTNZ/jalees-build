package jalees.goals

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jalees.base.*
import jalees.data.*
import jalees.library.BookLayer
import jalees.ui.*
import java.time.LocalDate

// «أهدافي» and «إحصائياتي» (ProgressTab.swift).

@Composable private fun H2(s: String, m: Modifier = Modifier) = T(s, display(18), m, 1)
@Composable private fun Small(s: String) = T(s, body(13, color = L.ink2), lines = 1)
@Composable fun Bar1(v: Double, h: Dp = 6.dp) = Box(Modifier.fillMaxWidth().height(h).clip(Corner.pill).background(L.surface2)) { Box(Modifier.fillMaxWidth(v.coerceIn(0.0, 1.0).toFloat()).fillMaxHeight().clip(Corner.pill).background(L.primary)) }
@Composable private fun Pair1(l: @Composable () -> kotlin.Unit, r: @Composable () -> kotlin.Unit) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { l(); r() }

@Composable fun GoalsPage(st: AppState) { val l = L; val today = st.todayMin; val goal = st.daily; val s = st.streak; val done = st.finishedThisYear; val year = st.yearGoal; fun set(k: String, v: Int) { Library.change { it.editRest("goals" to it.rest.obj("goals").with("daily" to it.daily, "year" to it.yearGoal, k to v)) }; host.tick() }
    Column(verticalArrangement = Arrangement.spacedBy(30.dp)) { Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) { Column(Modifier.weight(1f), Arrangement.spacedBy(6.dp)) { Small("قراءة اليوم"); T(if (today >= goal) "حققت هدف اليوم" else "باقي {}".put(Words.cnt(maxOf(1, goal - today.toInt()), Words.minutes)), display(18))
        if (s.cur > 0) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Ic.Flame, 18, l.accentInk); Plain(Words.cnt(s.cur, Words.days) + if (s.cur > 1) " متتالية".tr else "", body(15, Medium, l.accentInk), lines = 1) } }; GoalRing(today, goal) }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Pair1({ H2("الهدف اليومي") }, { Small("بالدقائق") }); Stepper(goal, "دقائق الهدف اليومي") { set("daily", (goal + it * 5).coerceIn(5, 300)) } }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Pair1({ H2("هدف السنة") }, { Small("$done من $year") }); Bar1(done.toDouble() / maxOf(1, year)); Stepper(year, "كتب السنة") { set("year", (year + it).coerceIn(1, 300)) }; val d = LocalDate.now(); T(if (done > 0) "بهذا المعدل تنهي نحو {} هذه السنة.".put(Words.cnt(done / maxOf(0.02, d.dayOfYear.toDouble() / d.lengthOfYear()), Words.books)) else "أنهِ أول كتاب هذه السنة ليبدأ حساب وتيرتك.", body(15, color = l.ink2)) }
        List1(st) } }
@Composable fun GoalRing(today: Double, goal: Int, size: Int = 128) { val l = L; Box(Modifier.size(size.dp), Alignment.Center) { Canvas(Modifier.fillMaxSize().padding(5.dp)) { val w = Stroke(size * 0.078f * density, cap = StrokeCap.Round); drawCircle(l.surface2, style = w); val p = (today / maxOf(1, goal)).coerceIn(0.0, 1.0); if (p > 0) drawArc(l.primary, -90f, (360 * p).toFloat(), false, style = w) }; Column(horizontalAlignment = Alignment.CenterHorizontally) { Plain("${today.toInt()}", display(size * 0.22f / l.scale), lines = 1); T("من {} د".put("$goal"), body(size * 0.095f / l.scale, color = l.ink2), lines = 1) } } }
@Composable private fun Stepper(v: Int, label: String, step: (Int) -> kotlin.Unit) = Row(Modifier.widthIn(max = 280.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { @Composable fun K(i: ImageVector, d: Int, t: String) { Box(Modifier.press(label = t) { step(d) }.size(48.dp).clip(Corner.control).background(L.surface).border(1.dp, L.line, Corner.control), Alignment.Center) { Icon(i, 20) } }
    K(Ic.Minus, -1, "أنقص"); Box(Modifier.weight(1f).height(48.dp).clip(Corner.control).background(L.bg).border(1.dp, L.line, Corner.control), Alignment.Center) { Plain("$v", body(18.5, Semi), lines = 1, align = TextAlign.Center) }; K(Ic.Plus, 1, "زد") }

/** folded until asked: the two nearest to done, then all of them */
@Composable private fun List1(st: AppState) { val l = L; var open by remember { mutableStateOf(false) }; val all = Achievements.all; val on = remember(st) { all.filter { Achievements.on(it, st) }.map { it.id }.toSet() }
    @Composable fun grid(x: List<Achievement>) { for (r in x.chunked(2)) Row(Modifier.height(IntrinsicSize.Min), Arrangement.spacedBy(12.dp)) { for (a in r) Badge(a, st, a.id in on, Modifier.weight(1f).fillMaxHeight()); if (r.size == 1) Spacer(Modifier.weight(1f)) } }
    @Composable fun fold(t: String, i: ImageVector, run: () -> kotlin.Unit) { Row(Modifier.press(run = run).fillMaxWidth().clip(Corner.control).background(l.surface).border(1.dp, l.line, Corner.control).height(46.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) { T(t, body(15, Medium, l.primary), Modifier.weight(1f), 1); Icon(i, 16, l.primary) } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Pair1({ H2("الإنجازات") }, { Small("${on.size} من ${all.size}") }); if (open) { Achievements.groups.forEachIndexed { g, t -> T(t, body(15.3, Semi, l.ink2), Modifier.padding(top = 8.dp)); grid(all.filter { it.group == g }) }; fold("إخفاء الإنجازات", Ic.ChevronUp) { open = false } }
        else { val next = all.filter { it.id !in on }.sortedByDescending { minOf(1.0, it.value(st) / it.goal) }.take(2); if (next.isNotEmpty()) { T("الأقرب لك", body(15.3, Semi, l.ink2)); grid(next) }; fold("إظهار كل الإنجازات", Ic.ChevronDown) { open = true } } } }
@Composable private fun Badge(a: Achievement, st: AppState, on: Boolean, m: Modifier) { val l = L; val v = a.value(st); Row(m.clip(Corner.button).background(l.surface).border(1.dp, l.line, Corner.button).padding(10.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    Box(Modifier.size(50.dp).then(if (on) Modifier.clip(CircleShape).background(Brush.verticalGradient(listOf(Color(0xFFF6D27A), Color(0xFFC98A1D)))) else Modifier), Alignment.Center) { if (!on) Canvas(Modifier.fillMaxSize().padding(3.dp)) { val w = Stroke(5.dp.toPx(), cap = StrokeCap.Round); drawCircle(l.surface2, style = w); val p = (v / a.goal).coerceIn(0.0, 1.0); if (p > 0) drawArc(l.primary, -90f, (360 * p).toFloat(), false, style = w) }; Icon(a.icon, 21, if (on) Color(0xFF3B2606) else l.ink2) }
    Column(Modifier.weight(1f), Arrangement.spacedBy(1.dp)) { T(a.title, body(13.8, Semi), lines = 2); T(a.detail, body(11.7, color = l.ink2), line = 1.4f); val t = Achievements.at(a.id, st); Plain(if (on) (if (t != null && t > 0) "تحقق {}".put(Words.date(t)) else "تحقق".tr) else if (a.goal > 1) "${Words.n0(Math.floor(v))} / ${Words.n0(a.goal)}" else "لم يتحقق بعد".tr, body(11.7, color = l.ink2), lines = 1) } } }

// the numbers

private class Row2(val name: String, val v: Double, val text: String, val book: String? = null)
@Composable fun StatsPage(st: AppState, range: Int, pick: (Int) -> kotlin.Unit) { val m = st.totalMin; val n = st.sessions.size; fun speed(u: Measure): String { return st.speed(st.sessions, u)?.let(Words::n0) ?: "—" }; val none = "0 د".tr
    Column(verticalArrangement = Arrangement.spacedBy(30.dp)) { Harvest(st)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Row(verticalAlignment = Alignment.CenterVertically) { H2("وقت القراءة اليومي", Modifier.weight(1f)); Seg(listOf(7 to "7 أيام", 30 to "30 يومًا"), range, Modifier.width(170.dp), pick) }; Column(Modifier.card(14.dp)) { Daily(st, range) } }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Pair1({ H2("أيام القراءة") }, { Small("آخر 18 أسبوعًا") }); Heat(st) }
        Facts(listOf((if (m > 0) Words.fmtMin(m) else none) to "وقت القراءة", Words.n0(st.unitsRead("page")) to "صفحات", Words.n0(st.unitsRead("chapter")) to "فصول", "${st.finishedReads.size}" to "قراءات مكتملة", speed(Measure.Page) to "صفحات في الساعة", speed(Measure.Chapter) to "فصول في الساعة", (if (n > 0) Words.fmtMin(m / n) else "—") to "متوسط الجلسة", (if (st.listenMin > 0) Words.fmtMin(st.listenMin) else none) to "استماع لكتب صوتية", "${st.streak.best}" to "أطول سلسلة أيام") + listOf(NoteKind.Quote to "اقتباسات", NoteKind.Thought to "أفكار", NoteKind.Info to "معلومات", NoteKind.Word to "كلمات", NoteKind.Char to "شخصيات").map { (k, t) -> "${st.countAll(k)}" to t }, L.ink, L.ink2, L.line)
        val per = st.sessions.groupBy { it.bookId }.mapNotNull { (id, s) -> st.book(id)?.let { b -> s.sumOf { it.minutes }.takeIf { it > 0 }?.let { Row2(b.title, it, Words.fmtMin(it), id) } } }.sortedByDescending { it.v }.take(8)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { H2("الوقت حسب الكتاب"); if (per.isEmpty()) Small("يظهر هنا بعد أول جلسة.") else Bars(per) }
        val g = st.books.flatMap { it.genres }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(8).map { Row2(it.key, it.value.toDouble(), "${it.value}") }; Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { H2("التصنيفات في مكتبتك"); if (g.isEmpty()) Small("أضف تصنيفات لكتبك.") else Bars(g) }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { H2("طريقة الامتلاك"); Bars(Format.entries.mapNotNull { f -> st.books.count { it.format == f }.takeIf { it > 0 }?.let { Row2(f.label.label, it.toDouble(), "$it") } }.sortedByDescending { it.v }) } } }
@Composable private fun Facts(l: List<Pair<String, String>>, ink: Color, soft: Color, line: Color) = Column { Box(Modifier.fillMaxWidth().height(1.dp).background(line)); for (r in l.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) { for ((v, t) in r) Column(Modifier.weight(1f)) { Plain(v, display(21, color = ink), Modifier.padding(top = 10.dp), 1, min = 12.sp); T(t, body(12.6, color = soft), lines = 1); Spacer(Modifier.height(10.dp)); Box(Modifier.fillMaxWidth().height(1.dp).background(line)) }; if (r.size == 1) Spacer(Modifier.weight(1f)) } }
@Composable private fun Bars(l: List<Row2>) { val mx = maxOf(1.0, l.maxOfOrNull { it.v } ?: 1.0); for (r in l) Column((if (r.book != null) Modifier.press { BookLayer.open(r.book) } else Modifier).padding(vertical = 9.dp), Arrangement.spacedBy(5.dp)) { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Plain(r.name, body(15), Modifier.weight(1f), 1); Plain(r.text, body(15, color = L.ink2), lines = 1) }; Bar1(maxOf(0.03, r.v / mx)) } }

/** «حصاد السنة» */
@Composable private fun Harvest(st: AppState) { val y = LocalDate.now().year; val reads = st.finishedIn(y); val ss = st.sessions.filter { dayOf(it.start).year == y }; val min = ss.sumOf { it.minutes }; val ink = Color(0xFFEEF6F3); fun u(k: String): String { return Words.n0(ss.sumOf { if (it.unit == k) it.units else 0.0 }) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Brush.linearGradient(listOf(Color.hsl(165f, 0.4f, 0.22f), Color.hsl(190f, 0.4f, 0.12f)))).padding(18.dp), Arrangement.spacedBy(14.dp)) { Pair1({ T("حصاد {}".put("$y"), display(18, color = ink), lines = 1) }, { T("حتى اليوم", body(13, color = ink.copy(alpha = 0.75f)), lines = 1) })
        Facts(listOf("${reads.size}" to "كتب أنهيتها", (if (min > 0) Words.fmtMin(min) else "0 د".tr) to "قراءة واستماع", u("page") to "الصفحات", u("chapter") to "الفصول"), ink, ink.copy(alpha = 0.75f), Color.White.copy(alpha = 0.15f))
        val genre = reads.flatMap { it.book.genres }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key; val best = reads.filter { it.rating > 0 }.maxByOrNull { it.rating }; val month = ss.groupBy { dayOf(it.start).monthValue }.maxByOrNull { (_, s) -> s.sumOf { it.minutes } }?.key
        for ((k, v) in listOfNotNull(genre?.let { "تصنيفك الأكثر" to it }, best?.let { "الأعلى تقييمًا" to it.book.title + " " + Words.starsOf5(it.rating) }, month?.let { "أنشط شهر" to Words.month(it - 1) })) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { T(k, body(14, color = ink.copy(alpha = 0.7f)), lines = 1); Plain(v, body(14, color = ink), Modifier.weight(1f), align = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Left else TextAlign.Right) } } }

/** minutes a day, the newest where a line of his language ends, his goal as a dashed line */
@Composable private fun Daily(st: AppState, n: Int) { val l = L; val goal = st.daily.toDouble(); val m = rememberTextMeasurer(); val small = body(11, color = l.ink2); val lit = body(11, Bold, l.accentInk); val now = LocalDate.now(); val days = (0 until n).map { i -> val d = now.minusDays(n - 1L - i); d to st.minutesOn(Words.dkey(d.noon())) }; val letters = Words.weekLetters()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Canvas(Modifier.fillMaxWidth().height(200.dp)) { val en = Lang.english; val r = (if (en) 6 else 30).dp.toPx(); val e = (if (en) 30 else 6).dp.toPx(); val t = 10.dp.toPx(); val b = 24.dp.toPx(); val raw = maxOf(goal, 10.0, days.maxOf { it.second }); val step = listOf(10.0, 15.0, 20.0, 30.0, 60.0, 90.0, 120.0, 180.0, 240.0).firstOrNull { raw / it <= 4 } ?: 300.0; val mx = Math.ceil(raw / step) * step; val pw = size.width - r - e; val ph = size.height - t - b; val bw = pw / n; val bar = minOf(28.dp.toPx(), bw * 0.62f)
        fun y(v: Double): Float { return t + ph - (v / mx * ph).toFloat() }; var g = 0.0; while (g <= mx) { drawLine(l.line, Offset(e, y(g)), Offset(size.width - r, y(g)), 1.dp.toPx()); val x = m.measure("${g.toInt()}", small); drawText(x, topLeft = Offset(if (en) e - 6.dp.toPx() - x.size.width else size.width - r + 6.dp.toPx(), y(g) - x.size.height / 2f)); g += step }
        days.forEachIndexed { i, (d, v) -> val x = if (en) e + (i + 0.5f) * bw else size.width - r - (i + 0.5f) * bw; if (v > 0) { val h = maxOf(2f, (v / mx * ph).toFloat()); drawRoundRect(if (v >= goal) l.primary else l.barLo, Offset(x - bar / 2, t + ph - h), Size(bar, h), CornerRadius(3.dp.toPx())) }; val back = n - 1 - i; val s = if (n <= 7) letters[d.dayOfWeek.value % 7] else if (back % 5 == 0) "${d.dayOfMonth}" else null; if (s != null) { val k = m.measure(s, if (back == 0) lit else small); drawText(k, topLeft = Offset(x - k.size.width / 2f, size.height - 18.dp.toPx())) } }
        drawLine(l.accent, Offset(e, y(goal)), Offset(size.width - r, y(goal)), 1.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))) } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) { @Composable fun K(t: String, k: @Composable () -> kotlin.Unit) { Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { k(); T(t, body(12.3, color = l.ink2), lines = 1) } }; K("حققت الهدف") { Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(l.primary)) }; K("أقل من الهدف") { Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(l.barLo)) }; K("الهدف ({} د)".put("${goal.toInt()}")) { Box(Modifier.size(16.dp, 2.dp).background(l.accent)) } } } }

/** 18 weeks of reading days, a column a week (Sunday on top); a day pressed says its minutes */
@Composable private fun Heat(st: AppState) { val l = L; val goal = st.daily.toDouble(); val today = LocalDate.now(); val first = today.minusDays(today.dayOfWeek.value % 7L).minusWeeks(17); var on by remember { mutableStateOf<LocalDate?>(null) }; fun tone(k: Int): Color { return when (k) { 1 -> lerp(l.surface2, l.primary, 0.28f); 2 -> lerp(l.surface2, l.primary, 0.52f); 3 -> lerp(l.surface2, l.primary, 0.78f); 4 -> l.primary; else -> l.surface2 } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { BoxWithConstraints { val s = with(androidx.compose.ui.platform.LocalDensity.current) { Math.floor(minOf(22.dp, (maxWidth - 51.dp) / 18).toPx().toDouble()).toFloat().toDp() }; Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { var last = -1; for (w in 0 until 18) { val d0 = first.plusWeeks(w.toLong()); val name = if (d0.monthValue != last && (w > 0 || d0.plusWeeks(2).monthValue == d0.monthValue)) Words.month(d0.monthValue - 1).let { if (Lang.english) it.take(3) else it } else ""; last = d0.monthValue
        Column(Modifier.width(s), Arrangement.spacedBy(3.dp)) { Box(Modifier.height(18.dp).wrapContentWidth(Alignment.Start, true)) { Plain(name, body(10, color = l.ink2), lines = 1) }; for (k in 0 until 7) { val d = d0.plusDays(k.toLong()); if (d > today) Spacer(Modifier.size(s)) else { val v = st.minutesOn(Words.dkey(d.noon())); Box(Modifier.size(s).clip(RoundedCornerShape(4.dp)).background(tone(if (v <= 0) 0 else if (v < goal * 0.5) 1 else if (v < goal) 2 else if (v < goal * 1.6) 3 else 4)).then(if (on == d) Modifier.border(1.5.dp, l.ink, RoundedCornerShape(4.dp)) else Modifier).press(dim = 1f, label = Words.date(d.noon())) { on = if (on == d) null else d; host.tick() }) } } } } } }
        on?.let { val v = st.minutesOn(Words.dkey(it.noon())); Plain(Words.date(it.noon()) + ": " + if (v > 0) Words.fmtMin(v) else "بدون قراءة".tr, body(13, Medium), lines = 1) }; Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { T("أقل", body(12.3, color = l.ink2)); for (k in 0..4) Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(tone(k))); T("أكثر · حسب هدفك اليومي", body(12.3, color = l.ink2), lines = 1) } } }

package jalees.reader

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import jalees.base.*
import jalees.data.*
import jalees.notes.NoteForms
import jalees.notes.NoteRef
import jalees.notes.icon
import jalees.novels.Place
import jalees.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// The reading screen: the page, and what is over it. Nothing shows while reading: one tap brings the controls, the next hides them (ReaderViewController.swift, ReaderMenu.swift).

private val white = Color.White; val lit = Color(0xFFFF9E40)
/** the reader's buttons are dark glass over any page, as in Apple Books */
fun Modifier.glass(c: Dp) = clip(RoundedCornerShape(c)).background(Color(0xF0262629)).border(0.7.dp, white.copy(alpha = 0.14f), RoundedCornerShape(c))
@Composable private fun Glass(i: ImageVector, label: String, m: Modifier = Modifier, size: Int = 44, tint: Color = white, icon: Int = size * 2 / 5, run: () -> Unit) = Box(m.press(label = label, run = run).size(size.dp).glass((size / 2).dp), Alignment.Center) { Icon(i, icon, tint) }
@Composable private fun Pill(s: String, m: Modifier = Modifier) = Box(m.glass(18.dp).padding(horizontal = 13.dp, vertical = 6.dp), Alignment.Center) { Plain(s, body(13, Medium, white.copy(alpha = 0.92f)), lines = 2, align = TextAlign.Center) }

/** «الصفحات المتبقية في الفصل», and how long at his own pace */
fun Reader.top(): String { val left = last.int("left"); val m = if (known) minutes?.let { " · " + jalees.novels.Pace1.say(it) } ?: "" else ""
    return if (paged && last["pages"] != null) "الصفحة ${last.int("page") + 1} من ${last.int("pages")}".tr + m else if (!known) now?.label?.tr ?: "" else if (left > 0 && m.isNotEmpty()) "باقي {}".put(Words.cnt(left, Measure.Page.forms)) + m else if (left == 0) "الصفحة الأخيرة في الفصل".tr else "الصفحات المتبقية في الفصل: $left".tr }
fun Reader.position() = Place.of(chapters, index)?.pill?.tr ?: ""

/** The page; in a wide window (a tablet), the chapters and the book's notebook beside it when he opens them (ReaderPad.swift). */
@Composable fun ReaderScreen(r: Reader) = BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) { val wide = maxWidth >= 700.dp; val open = wide && r.panel != null; val w by animateDpAsState(if (open) 360.dp else 0.dp, spring(0.9f, 500f)); val app = LocalLayoutDirection.current; val left = jalees.base.Lang.english
    val side: @Composable () -> Unit = { if (w > 1.dp) Box(Modifier.width(w).fillMaxHeight().clipToBounds()) { CompositionLocalProvider(LocalLayoutDirection provides app, LocalLook provides Look.of(Library.state.settings.edit("theme" to if (r.s.theme.dark) "dark" else "light"), r.s.theme.dark)) { Column(Modifier.requiredWidth(360.dp).fillMaxHeight().background(if (r.panel == "notes") L.bg else L.surface).padding(top = LocalInsets.current.top)) { val t = r.panel ?: Library.state.settings.raw.str("readerPanelTab", "contents")
        Seg(listOf("contents" to "الفهرس", "notes" to "الدفتر"), t, Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) { r.side(it) }; Box(Modifier.weight(1f)) { if (t == "notes") jalees.notes.ReaderNotebook(r, true) { r.side(null) } else ReaderSheets.Contents(r, true) { r.side(null) } } } } } }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Row(Modifier.fillMaxSize()) { if (left) side(); Box(Modifier.weight(1f)) { CompositionLocalProvider(LocalLayoutDirection provides app) { PageOf(r, wide) } }; if (!left) side() } } }
@Composable private fun PageOf(r: Reader, wide: Boolean) { val t = r.s.theme; val ins = LocalInsets.current; val app = LocalLayoutDirection.current; val at by animateFloatAsState(if (r.chrome) 1f else 0f); val seen by animateFloatAsState(if (r.seen) 1f else 0f); var pull by remember { mutableFloatStateOf(0f) }; val far = with(LocalDensity.current) { 130.dp.toPx() }
    LaunchedEffect(r.s.themes, r.s.id, r.s.prefs, r.s.fonts) { r.changed() }; LaunchedEffect(Library.state.books) { delay(200); r.follow(); r.names() }
    LaunchedEffect(ins) { r.page.call("(function(a,b){var s=document.documentElement.style;s.setProperty('--sat',a+'px');s.setProperty('--sab',b+'px')})(a,b)", "a" to ins.top.value, "b" to ins.bottom.value) }
    val terms = remember(r) { intArrayOf(jalees.gemini.Translation.turn) }; LaunchedEffect(jalees.gemini.Translation.turn) { if (jalees.gemini.Translation.turn != terms[0]) { terms[0] = jalees.gemini.Translation.turn; delay(700); r.retold() } }; val rules = remember(r) { intArrayOf(Replacer.turn) }; LaunchedEffect(Replacer.turn) { if (Replacer.turn != rules[0]) { rules[0] = Replacer.turn; delay(700); r.again() } }
    LaunchedEffect(r) { if (r.locked) host.upright(true); while (true) { r.clock.tick(); host.awake(r.clock.awake(r.auto == true)); delay(5000) } }
    DisposableEffect(r) { onDispose { host.awake(false) } }
    host.Back(true) { if (r.menu || r.held != null || r.selected != null) r.closeOver() else if (r.auto != null) r.toggleAuto() else Readers.close() }
    Box(Modifier.fillMaxSize().background(Color.Black)) { Box(Modifier.fillMaxSize().graphicsLayer { val k = (pull / size.height).coerceIn(0f, 1f); translationY = pull * 0.85f; scaleX = 1 - 0.14f * k; scaleY = 1 - 0.14f * k; clip = pull > 0; shape = RoundedCornerShape((pull / 3).coerceAtMost(28.dp.toPx())) }.background(t.ground)) {
        r.page.View(Modifier.fillMaxSize().alpha(seen)); r.fold?.let { Folding(it, t.ground) { r.fold = null } }
        // everything over the page stands by the real sides (✕ on the left, the menu on the right, in both languages), its words in the app's own direction
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { val inApp: @Composable (@Composable () -> Unit) -> Unit = { w -> CompositionLocalProvider(LocalLayoutDirection provides app, content = w) }
          Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth().height(ins.top + 14.dp).background(Brush.verticalGradient(0f to t.ground, 0.62f to t.ground.copy(alpha = 0.88f), 1f to t.ground.copy(alpha = 0f))))
            if (at > 0f) Box(Modifier.fillMaxSize().alpha(at)) {
                // pulled down from here, the book closes
                Box(Modifier.fillMaxWidth().height(ins.top + 96.dp).pointerInput(r) { detectVerticalDragGestures(onDragEnd = { if (pull > far) Readers.close() else pull = 0f }, onDragCancel = { pull = 0f }) { _, d -> pull = maxOf(0f, pull + d) } })
                Row(Modifier.fillMaxWidth().padding(top = ins.top + 4.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { Glass(Ic.Close, "إغلاق") { Readers.close() }; Box(Modifier.weight(1f), Alignment.Center) { inApp { Pill(r.top()) } }; if (wide) Glass(Ic.List, "الفهرس والدفتر بجانب الصفحة", tint = if (r.panel != null) lit else white) { r.side(if (r.panel == null) Library.state.settings.raw.str("readerPanelTab", "contents") else null) } else Spacer(Modifier.size(44.dp)) }
                if (!r.menu || Act.Chapters !in MenuLayout.load().rows) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = ins.bottom + 6.dp).press(label = "اذهب لفصل") { ReaderSheets.goTo(r) }) { inApp { Pill(r.position()) } }
            }
            // the translation and the original, one for the other (while one is being made it stays in sight: that is the only sign of it)
            r.trWord?.let { w -> val making = r.now?.id in jalees.gemini.Translation.working; if (at > 0f || making) Row(Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = ins.top + (if (wide) 56.dp else 4.dp)).alpha(if (making) 1f else at).press(!making, w) { r.flip() }.glass(18.dp).height(36.dp).padding(horizontal = 11.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(Ic.Translate, 15, white); T(w, body(13, Semi, white), lines = 1) } }
            // the way back after a jump
            if (!r.trail.isEmpty && (r.chrome || r.glancing)) Row(Modifier.align(Alignment.BottomStart).padding(start = if (r.guide) 66.dp else 14.dp, bottom = ins.bottom + 9.dp), Arrangement.spacedBy(6.dp)) { val l = listOfNotNull(r.trail.back.lastOrNull()?.let { Triple(it, Ic.Undo, "رجوع للفصل") }, r.trail.fwd.lastOrNull()?.let { Triple(it, Ic.Redo, "تقدّم للفصل") }); for ((x, i, say) in if (r.rtl) l.reversed() else l) Jump(r, x, i, say, inApp) }
            if (r.s.prefs.showRibbon && r.marked) Icon(Ic.Bookmark, 22, Color(0xFFEB4545), Modifier.align(Alignment.BottomEnd).padding(end = 25.dp, bottom = ins.bottom + 50.dp))
            if (r.guide) Box(Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = ins.bottom + 2.dp)) { inApp { MenuOf({ guideItems(r) }) { open -> Glass(Ic.Guide, "دليل السطر", tint = lit, run = open) } } }
            if (r.auto != null) inApp { AutoBar(r, Modifier.align(Alignment.BottomCenter).padding(bottom = ins.bottom + 56.dp)) }
            if (jalees.gemini.ReadAloud.reader === r && !r.menu) inApp { AloudBar(Modifier.align(Alignment.BottomCenter).padding(bottom = ins.bottom + 54.dp, start = 14.dp, end = 14.dp)) }
            if (r.menu) Menu(r, inApp)
            if (at > 0f || r.menu) Box(Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = ins.bottom + 2.dp).alpha(if (r.menu) 1f else at)) { Glass(if (r.menu) Ic.Close else Ic.Menu, "القائمة") { host.tick(); r.menu = !r.menu } }
            r.held?.let { (m, at1) -> Near(at1) { inApp { MarkBar(r, m) } } }
            r.selected?.let { (at1, mine) -> Near(at1) { inApp { SelectionBar(r, mine) } } }
          }
        } }
        Pictures1.on?.let { Viewer(it) { Pictures1.on = null } }
    } }

private fun num(r: Reader, x: Trail.Spot): String { val i = r.chapters.indexOfFirst { it.id == x.ch }; val c = r.chapters.getOrNull(i) ?: return ""; return if (c.numbered) c.num else "${i + 1}" }
@Composable private fun Jump(r: Reader, x: Trail.Spot, i: ImageVector, say: String, inApp: @Composable (@Composable () -> Unit) -> Unit) { var open by remember { mutableStateOf(false) }; val n = num(r, x)
    inApp { MenuOf({ listOf<Item>(Head("الأماكن اللي قفزت منها")) + r.trail.places.take(12).mapNotNull { s -> r.chapters.firstOrNull { it.id == s.ch }?.let { c -> Pick(c.line + " · " + jalees.novels.ago(s.at), plain = true) { r.goPlace(s) } } } }) { menu -> Row(Modifier.glass(15.dp).pointerInput(x) { detectTapGestures(onLongPress = { host.tick(); menu() }) { if (i == Ic.Undo) r.goBack() else r.goForward() } }.height(30.dp).padding(horizontal = 11.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) { Icon(i, 13, white); Plain(n, body(12.5, Semi, white), lines = 1) } } } }

private fun guideItems(r: Reader): List<Item> { val p = r.s.prefs; fun put(f: (Prefs) -> Prefs) { r.s.set(f); r.guideOn() }
    return listOf<Item>(Head("تعتيم الخلفية")) + listOf("مرتفع" to 0.82, "متوسط" to 0.62, "منخفض" to 0.4, "لا شيء" to 0.0).map { (n, v) -> Pick(n, Math.abs(p.guideDim - v) < 0.05, stay = true) { put { it.copy(guideDim = v) } } } + Head("ارتفاع الشريط") + listOf("سطر واحد", "سطرين", "3 أسطر").mapIndexed { i, n -> Pick(n, p.guideLines == i + 1, stay = true) { put { it.copy(guideLines = i + 1) } } } + Rule + Pick("إيقاف دليل السطر", icon = Ic.Close) { r.toggleGuide() } }

/** The player while a voice reads: it reads right to left like the page, back on the right and forward on the left. */
@Composable private fun AloudBar(m: Modifier) { val a = jalees.gemini.ReadAloud; val busy = a.waiting && a.playing; Column(m.widthIn(max = 380.dp).fillMaxWidth().glass(28.dp).pointerInput(Unit) { detectTapGestures { } }.padding(horizontal = 10.dp, vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { @Composable fun B(i: ImageVector, s: String, size: Int = 20, run: () -> Unit) { Box(Modifier.press(label = s, run = run).size(46.dp, 44.dp), Alignment.Center) { Icon(i, size, white) } }
        B(Ic.Close, "إيقاف القراءة الصوتية", 17) { a.stop() }; B(Ic.Next, "الفقرة السابقة") { a.skip(-1) }; Box(Modifier.press(label = if (busy) "يجهّز الصوت" else if (a.playing) "إيقاف مؤقت" else "تشغيل") { a.toggle() }.size(48.dp, 44.dp), Alignment.Center) { if (busy) Spinner(24, white) else Icon(if (a.playing) Ic.Pause else Ic.Play, 27, white) }; B(Ic.Previous, "الفقرة التالية") { a.skip(1) }; MenuOf({ a.menu() }) { open -> B(Ic.More, "خيارات القراءة الصوتية", run = open) } } }
    val c = a.caption; if (c.isNotEmpty()) Plain(c, body(12, Medium, white.copy(alpha = 0.7f)), lines = 1, align = TextAlign.Center) } }
@Composable private fun AutoBar(r: Reader, m: Modifier) { val v = r.s.prefs.autoSpeed; val on = r.auto == true; val step = { d: Double -> r.speed((v + d).coerceIn(8.0, 240.0), on) }
    Row(m.glass(24.dp).height(48.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { @Composable fun B(i: ImageVector, s: String, run: () -> Unit) { Box(Modifier.press(label = s, run = run).size(40.dp), Alignment.Center) { Icon(i, 17, white) } }; B(Ic.Minus, "أبطأ") { step(-8.0) }; B(if (on) Ic.Pause else Ic.Play, if (on) "إيقاف مؤقت" else "تشغيل") { r.speed(v, !on) }; T("السرعة ${v.toInt()}", body(13, Medium, white), lines = 1); B(Ic.Plus, "أسرع") { step(8.0) }; B(Ic.Close, "إغلاق") { r.toggleAuto() } } }

/** Over the words it is about, or under them where there is no room; always on the screen. */
@Composable private fun Near(at: Rect, what: @Composable () -> Unit) { val ins = LocalInsets.current; val d = LocalDensity.current
    Layout(what, Modifier.fillMaxSize()) { l, c -> val p = l.map { it.measure(Constraints(maxWidth = minOf(c.maxWidth - 24.dp.roundToPx(), 380.dp.roundToPx()))) }; val h = p.maxOfOrNull { it.height } ?: 0; val w = p.maxOfOrNull { it.width } ?: 0
        layout(c.maxWidth, c.maxHeight) { val k = d.density; val up = (at.top * k).toInt() - h - 12.dp.roundToPx(); val y = if (up > ins.top.roundToPx() + 8.dp.roundToPx()) up else minOf(c.maxHeight - h - ins.bottom.roundToPx() - 8.dp.roundToPx(), (at.bottom * k).toInt() + 14.dp.roundToPx()); val x = (at.center.x * k).toInt() - w / 2; for (q in p) q.place(x.coerceIn(12.dp.roundToPx(), maxOf(12.dp.roundToPx(), c.maxWidth - w - 12.dp.roundToPx())), y) } } }

// the menu

@Composable private fun BoxScope.Menu(r: Reader, inApp: @Composable (@Composable () -> Unit) -> Unit) { val ins = LocalInsets.current; val l = remember { MenuLayout.load() }; var tip by remember { mutableStateOf<Int?>(null) }; val grow by animateFloatAsState(1f)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).pointerInput(Unit) { detectTapGestures { r.menu = false } })
    BoxWithConstraints(Modifier.fillMaxSize().padding(bottom = ins.bottom + 56.dp, end = 14.dp)) {
        val wide = maxWidth
        // as many rows as fit between ✕ and the menu button; the rest go to the top of «المزيد»
        val fit = ((maxHeight - ins.top - 60.dp - 48.dp) / 58.dp).toInt().coerceIn(1, MenuLayout.ROWS); val rows = l.rows.filter(r::offers); val (buttons, extra) = MenuLayout.fit(l.buttons.filter(r::offers)); val spill = rows.drop(fit) + extra
        Row(Modifier.align(Alignment.BottomEnd).height(IntrinsicSize.Min), Arrangement.spacedBy(10.dp)) {
            if (l.scrubber && r.chapters.size > 1 && wide > 352.dp) Scrubber(r, tip) { i, done -> if (!done) tip = i else { tip = null; r.closeOver(); if (i != r.index) r.goTo(i) } }
            Column(Modifier.width(276.dp).alpha(if (tip != null) 0.12f else grow), Arrangement.spacedBy(8.dp), Alignment.End) { inApp { Column(Modifier.width(276.dp), Arrangement.spacedBy(8.dp)) { for (a in rows.take(fit)) RowOf(r, a)
                Row(Modifier.fillMaxWidth(), if (buttons.sumOf { it.width } >= 3) Arrangement.SpaceBetween else Arrangement.spacedBy(7.dp, Alignment.End), Alignment.CenterVertically) { for (a in buttons) ButtonOf(r, a); MenuOf({ r.moreItems(spill, l) }) { open -> Glass(Ic.More, "المزيد", size = 40, run = open) } } } } } }
        tip?.let { i -> val c = r.chapters[i]; inApp { Box(Modifier.align(Alignment.Center)) { Pill(c.label.tr + if (c.numbered && c.title.isNotEmpty()) "\n" + c.title else "") } } }
    } }
@Composable private fun Line50(start: Int = 16, end: Int = 18, m: Modifier = Modifier, what: @Composable RowScope.() -> Unit) = Row(m.fillMaxWidth().height(50.dp).glass(25.dp).padding(start = start.dp, end = end.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically, what)
@Composable private fun RowOf(r: Reader, a: Act) { when (a) {
    Act.Chapters -> CompositionLocalProvider(LocalLayoutDirection provides if (r.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) { Line50(2, 2) { @Composable fun Arrow(i: ImageVector, s: String, d: Int) { val on = r.chapters.getOrNull(r.index + d) != null; Box(Modifier.press(on, s) { r.closeOver(); r.turn(d) }.size(52.dp, 50.dp).alpha(if (on) 1f else 0.35f), Alignment.Center) { Icon(i, 20, white) } }; Arrow(if (r.rtl) Ic.ChevronRight else Ic.ChevronLeft, "الفصل السابق", -1); Box(Modifier.weight(1f).press(label = "اذهب لفصل") { r.act(a) }.fillMaxHeight(), Alignment.Center) { Plain(r.position(), body(15, Semi, white), lines = 1) }; Arrow(if (r.rtl) Ic.ChevronLeft else Ic.ChevronRight, "الفصل التالي", 1) } }
    Act.FontSize -> Line50(16, 8) { T(a.title(r.epub), body(16, Medium, white), Modifier.weight(1f), 1); Letter(r, 14, "تصغير الخط", -1.0); Plain("${r.s.theme.size.toInt()}", body(15, Semi, white), lines = 1); Letter(r, 22, "تكبير الخط", 1.0) }
    Act.Theme -> Line50(14, 14) { Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { for (t in r.s.themes.take(7)) Swatch(t, t.id == r.s.id, 32) { r.s.select(t.id) } } }
    Act.Brightness -> Line50(10, 10) { Icon(Ic.Sun, 14, white.copy(alpha = 0.8f)); Bright(Modifier.weight(1f)); Icon(Ic.Sun, 19, white.copy(alpha = 0.8f)) }
    Act.PageStyle -> MenuOf({ r.choices(a) }) { open -> Words1(r, a, open) }
    else -> Words1(r, a) { r.act(a) }
} }
@Composable private fun Words1(r: Reader, a: Act, run: () -> Unit) = Line50(m = Modifier.press(run = run)) { T(a.title(r.epub), body(16, Medium, white), lines = 1); T(r.detail(a) ?: "", body(14, color = white.copy(alpha = 0.6f)), Modifier.weight(1f), 1); Icon(a.icon, 19, if (r.isOn(a)) lit else white) }
@Composable private fun Letter(r: Reader, size: Int, say: String, d: Double) = Box(Modifier.press(label = say) { host.tick(); r.s.edit { it.copy(size = it.size + d) } }.size(42.dp), Alignment.Center) { Plain("ع".tr, body(size, Semi, white), lines = 1) }
@Composable fun Swatch(t: Theme, on: Boolean, size: Int, run: () -> Unit) = Box(Modifier.press(label = t.name) { host.tick(); run() }.size(size.dp).clip(Corner.pill).background(t.ground).border(if (on) 2.5.dp else 1.dp, if (on) white else white.copy(alpha = 0.28f), Corner.pill), Alignment.Center) { Plain("ع".tr, body(size * 0.44, Bold, t.ink), lines = 1) }
@Composable fun Bright(m: Modifier = Modifier) { var v by remember { mutableStateOf(host.bright.toDouble()) }; Slider(v, 0.02..1.0, "السطوع", m, white, white.copy(alpha = 0.25f)) { v = it; host.bright = it.toFloat() } }
@Composable private fun ButtonOf(r: Reader, a: Act) { @Composable fun Pair2(i: ImageVector, s: String, one: () -> Unit, j: ImageVector, t: String, two: () -> Unit) = Row(Modifier.size(84.dp, 40.dp).glass(20.dp), verticalAlignment = Alignment.CenterVertically) { Box(Modifier.weight(1f).press(label = s, run = one).fillMaxHeight(), Alignment.Center) { Icon(i, 17, white) }; Box(Modifier.size(1.dp, 18.dp).background(white.copy(alpha = 0.22f))); Box(Modifier.weight(1f).press(label = t, run = two).fillMaxHeight(), Alignment.Center) { Icon(j, 17, white) } }
    when (a) { Act.Chapters -> CompositionLocalProvider(LocalLayoutDirection provides if (r.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) { Pair2(if (r.rtl) Ic.ChevronRight else Ic.ChevronLeft, "الفصل السابق", { r.closeOver(); r.turn(-1) }, if (r.rtl) Ic.ChevronLeft else Ic.ChevronRight, "الفصل التالي") { r.closeOver(); r.turn(1) } }
        Act.FontSize -> Pair2(Ic.Minus, "تصغير الخط", { r.s.edit { it.copy(size = it.size - 1) } }, Ic.Plus, "تكبير الخط") { r.s.edit { it.copy(size = it.size + 1) } }
        else -> if (a.adjusts) MenuOf({ r.choices(a) }) { open -> Glass(a.icon, a.title(r.epub), size = 40, run = open) } else Glass(a.icon, a.title(r.epub), size = 40, tint = if (r.isOn(a)) lit else white) { r.act(a) } } }
/** the chapters from the first (at its top) to the last, under one finger */
@Composable private fun Scrubber(r: Reader, at: Int?, move: (Int, Boolean) -> Unit) { val n = r.chapters.size; val now by rememberUpdatedState(move); val p = Place.of(r.chapters, 0); var i by remember { mutableIntStateOf(r.index) }
    BoxWithConstraints(Modifier.width(52.dp).fillMaxHeight().glass(26.dp).pointerInput(n) { fun of(y: Float): Int { val e = 16.dp.toPx(); return ((y - e) / (size.height - 2 * e)).coerceIn(0f, 1f).let { Math.round(it * (n - 1)) } }; detectTapGestures { now(of(it.y), true) } }.pointerInput(n) { fun of(y: Float): Int { val e = 16.dp.toPx(); return ((y - e) / (size.height - 2 * e)).coerceIn(0f, 1f).let { Math.round(it * (n - 1)) } }; detectVerticalDragGestures(onDragEnd = { now(i, true) }) { c, _ -> val k = of(c.position.y); if (k != i) { i = k; host.tick() }; now(k, false) } }) { val h = maxHeight - 32.dp
        Plain(p?.num ?: "", body(10, Semi, white.copy(alpha = 0.6f)), Modifier.align(Alignment.TopCenter).padding(top = 1.dp), 1); Plain(p?.last ?: "", body(10, Semi, white.copy(alpha = 0.6f)), Modifier.align(Alignment.BottomCenter).padding(bottom = 1.dp), 1)
        Box(Modifier.align(Alignment.TopCenter).offset(y = 13.dp + h * ((at ?: r.index) / maxOf(1f, n - 1f))).size(28.dp, 6.dp).clip(Corner.pill).background(white.copy(alpha = 0.92f))) } }

// the bars over the words

@Composable private fun Tool(i: ImageVector, s: String, m: Modifier = Modifier, tint: Color = white, run: () -> Unit) = Column(m.press(run = run).heightIn(min = 50.dp).padding(vertical = 4.dp, horizontal = 2.dp), Arrangement.spacedBy(4.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Icon(i, 19, tint); T(s, body(11, Medium, tint), lines = 1, min = 8.5.sp) }

/** A highlight pressed: its colours with the names he gave them, its line, its note or the entry it is the place of, sending, copying, taking it away. */
@Composable private fun MarkBar(r: Reader, m: JObj) { val names = Library.state.settings.raw.obj("markLabels"); val b = Library.state.book(r.book); val kind = NoteKind.entries.firstOrNull { it.key == m.str("kind") }?.takeIf { k -> b?.raw?.objs(k.listKey)?.any { it.str("id") == m.str("item") } == true }; fun put(x: JObj, close: Boolean = false) { r.save(x); if (close) r.closeOver() else r.held = r.held?.let { x to it.second } }; val c = MarkColor.of(m.str("color"))
    Column(Modifier.glass(22.dp).padding(horizontal = 14.dp).padding(top = 12.dp, bottom = 8.dp).width(IntrinsicSize.Max).widthIn(min = 320.dp), Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) { for (x in MarkColor.entries) Column(Modifier.press(label = names.str(x.key).ifEmpty { x.plain }) { host.tick(); put(m.with("color" to x.key)) }, Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) { Box(Modifier.size(30.dp).clip(Corner.pill).background(hex(x.hex.drop(1))).border(if (x == c) 3.dp else 0.dp, if (x == c) white else Color.Transparent, Corner.pill)); if (names.values.any { (it as? String)?.isNotBlank() == true }) Plain(names.str(x.key), body(9.5, Medium, white.copy(alpha = 0.75f)), Modifier.widthIn(max = 40.dp), 1) } }
        T((kind?.let { "${it.label} في الدفتر".tr + " · " } ?: "") + names.str(c.key).ifEmpty { c.plain.tr }, body(12, Medium, white.copy(alpha = 0.75f)), Modifier.fillMaxWidth(), 1, TextAlign.Center)
        Row(Modifier.fillMaxWidth()) { val w = Modifier.weight(1f); Tool(Ic.Minus, if (m.str("style") == "ul") "تظليل" else "خط تحت", w) { put(m.with("style" to if (m.str("style") == "ul") "hl" else "ul"), true) }
            if (kind != null) Tool(kind.icon, kind.label, w) { r.closeOver(); NoteForms.open(NoteRef(r.book, kind, m.str("item"))) } else { Tool(Ic.Note, if (m.str("note").isEmpty()) "ملاحظة" else "الملاحظة", w) { r.closeOver(); ReaderSheets.note(r, m) }; MenuOf({ NoteKind.entries.map { k -> Pick(k.label, icon = k.icon) { r.toNotebook(k, m, m) } } }, w) { open -> Tool(Ic.BookClosed, "للدفتر", Modifier.fillMaxWidth(), run = open) } }
            MenuOf({ listOfNotNull(Pick("مشاركة النص", icon = Ic.Text) { r.closeOver(); r.send(m.str("text"), m.str("chLabel")) }, Pick("بطاقة صورة", icon = Ic.Photo) { r.closeOver(); jalees.app.Cards.text(r.book, m.str("text")) }) }, w) { open -> Tool(Ic.Share, "مشاركة", Modifier.fillMaxWidth(), run = open) }
            Tool(Ic.Copy, "نسخ", w) { host.copy(m.str("text")); r.closeOver(); r.toast("تم النسخ") }; Tool(Ic.Trash, "إزالة", w, Color(0xFFFF6B66)) { r.closeOver(); if (kind == null) r.drop(m) else ReaderSheets.removeMark(r, m, kind) } } } }

/** The selected words: what is used most first, looking up and sending next, then his named colours and reading aloud from here; nothing folded, pages to go between. */
@Composable private fun SelectionBar(r: Reader, mine: Boolean) { var at by remember { mutableIntStateOf(0) }; val names = Library.state.settings.raw.obj("markLabels"); class One(val i: ImageVector, val s: String, val tint: Color = white, val run: () -> Unit)
    val look = listOf(One(Ic.Globe, "الويب") { r.words { t, _ -> host.site("https://www.google.com/search?q=" + jalees.web.Net.enc(t.take(300))) } }, One(Ic.Translate, "ترجمة") { r.words { t, _ -> if (jalees.gemini.Gemini.has && !jalees.gemini.Translation.isArabic(listOf(t))) jalees.gemini.TranslationSheets.passage(t, r.novel) else host.translate(t) } }, One(Ic.Share, "مشاركة") { r.words { t, o -> r.send(t, o.str("chLabel")) } }); val copy = One(Ic.Copy, "نسخ") { r.words { t, _ -> host.copy(t); r.toast("تم النسخ") } }
    val pages = if (!mine) listOf(listOf(copy) + look) else listOf(listOf(One(Ic.Highlight, "تظليل", hex(MarkColor.of(r.color).hex.drop(1))) { r.mark("highlight") }, copy, One(Ic.Note, "ملاحظة") { r.mark("note") }, One(Ic.BookClosed, "للدفتر") { at = -1 }, One(Ic.Swap, "استبدال") { r.words { t, _ -> ReaderSheets.rules(r, t.take(60)) } }), look) + (MarkColor.entries.mapNotNull { c -> names.str(c.key).takeIf { it.isNotBlank() }?.let { n -> One(Ic.Circle, n, hex(c.hex.drop(1))) { r.mark("color:" + c.key) } } } + listOfNotNull(host.speaker?.let { One(Ic.Speaker, "اقرأ من هنا") { r.words { _, o -> r.aloud(o.int("p"), o.optNum("ch")?.toInt()) } } })).chunked(5)
    val now = if (at < 0) NoteKind.entries.map { k -> One(k.icon, k.label) { r.mark(k.key) } } else pages[at.coerceIn(pages.indices)]
    Row(Modifier.glass(20.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) { if (at != 0) Box(Modifier.press(label = "رجوع") { at = if (at < 0) 0 else at - 1 }.size(32.dp, 54.dp), Alignment.Center) { Icon(backward, 18, white.copy(alpha = 0.8f)) }; for (x in now) Tool(x.i, x.s, Modifier.width(58.dp), x.tint, x.run); if (at >= 0 && at < pages.size - 1) Box(Modifier.press(label = "المزيد") { at++ }.size(32.dp, 54.dp), Alignment.Center) { Icon(forward, 18, white.copy(alpha = 0.8f)) } } }

/** A picture of the book's, whole: two fingers, or two taps, bring it nearer; pulled down, it goes. */
@Composable private fun Viewer(u: String, close: () -> Unit) { var k by remember { mutableFloatStateOf(1f) }; var x by remember { mutableFloatStateOf(0f) }; var y by remember { mutableFloatStateOf(0f) }; val img by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, u) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Served.read(u)?.let { host.decode(it, 2400) } } }
    host.Back(true, close); Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures(onDoubleTap = { if (k > 1f) { k = 1f; x = 0f; y = 0f } else k = 2.5f }) { } }.pointerInput(Unit) { detectTransformGestures { _, p, z, _ -> k = (k * z).coerceIn(1f, 5f); if (k > 1f) { x += p.x; y += p.y } else { y = maxOf(0f, y + p.y); if (y > 240) close() } } }, Alignment.Center) { img?.let { androidx.compose.foundation.Image(it, null, Modifier.fillMaxSize().graphicsLayer { scaleX = k; scaleY = k; translationX = x; translationY = y }, contentScale = androidx.compose.ui.layout.ContentScale.Fit) } ?: Spinner(34)
        Box(Modifier.align(Alignment.TopEnd).padding(top = LocalInsets.current.top + 4.dp, end = 14.dp)) { Glass(Ic.Close, "إغلاق", run = close) } } }

/** A page folding over: the part lifted so far lies mirrored on the rest, its back the colour of the paper, with a shadow along the fold. */
@Composable private fun Folding(f: Reader.Fold, paper: Color, done: () -> Unit) { val k = remember(f) { androidx.compose.animation.core.Animatable(f.start) }; LaunchedEffect(f) { if (f.go) { k.animateTo(if (f.back) 0f else 1f, androidx.compose.animation.core.tween(430, easing = androidx.compose.animation.core.FastOutSlowInEasing)); done() } }
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) { val w = size.width; val h = size.height; val whole = IntSize(w.toInt(), h.toInt()); f.under?.let { drawImage(it, dstSize = whole) }
        // measured from the edge that lifts: the left of an Arabic book, the right of an English one
        scale(if (f.fromLeft) 1f else -1f, 1f) { val a = w * k.value; val flat: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit = { scale(if (f.fromLeft) 1f else -1f, 1f) { drawImage(f.top, dstSize = whole) } }
            clipRect(a, 0f, w, h) { flat() }
            if (a > 0.5f) { clipRect(a, 0f, minOf(w, 2 * a), h) { drawRect(paper); scale(-1f, 1f, androidx.compose.ui.geometry.Offset(a, 0f)) { flat() }; drawRect(paper.copy(alpha = 0.82f)); drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent), a, a + 26.dp.toPx())) }
                drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.3f), Color.Transparent), minOf(w, 2 * a), minOf(w, 2 * a) + 30.dp.toPx()), androidx.compose.ui.geometry.Offset(minOf(w, 2 * a), 0f), androidx.compose.ui.geometry.Size(30.dp.toPx(), h))
                drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.25f)), a - 22.dp.toPx(), a), androidx.compose.ui.geometry.Offset(a - 22.dp.toPx(), 0f), androidx.compose.ui.geometry.Size(22.dp.toPx(), h)) } } } }

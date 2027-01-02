package jalees.notes

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.AbsoluteRoundedCornerShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.shadow.Shadow as Shade
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import jalees.app.Nav
import jalees.base.*
import jalees.data.*
import jalees.library.*
import jalees.reading.SessionChip
import jalees.ui.*
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs

// «دفتر حقيقي» (his words, 2026-12-06): a notebook before him; what it holds on its cover, on its index, or on dividers at its edge; what he chooses opens it with its pages turning to that page.

/** a page of it */
enum class Leaf(val title: String, val icon: ImageVector, val kind: Kept? = null, val hue: Hue = Hue.Teal) {
    Index("الفهرس", Ic.List), Today("صفحة اليوم", Ic.Sparkle, hue = Hue.Amber), Quotes("اقتباسات", Ic.Quote, Kept.Quote, Hue.Teal), Marks("تظليلات", Ic.Highlight, Kept.Mark, Hue.Coral), Thoughts("أفكار", Ic.Bulb, Kept.Thought, Hue.Violet), Infos("معلومات", Ic.Info, Kept.Info, Hue.Blue), Words("كلمات", Ic.Word, Kept.Word, Hue.Green), Chars("شخصيات", Ic.People, Kept.Char, Hue.Rose), Books("دفاتر كتبك", Ic.Shelf, hue = Hue.Slate), Search("بحث", Ic.Search);
    companion object { fun of(k: Kept?) = entries.firstOrNull { it.kind == k && k != null } } }

/** What lies open, kept while the app is open; and where he asked to go. */
@Stable object Opened { var at by mutableStateOf<Leaf?>(null); var wish by mutableStateOf<Pair<Leaf?, Int>>(null to 0); private var n = 0; /** turning now: what is pressed waits */ var busy by mutableStateOf(false)
    fun go(l: Leaf?) { if (busy) return; wish = l to ++n }
    /** a wide screen shows its index beside every page; a low one (a phone on its side) has no room for a shut notebook: it lies open */
    var wide by mutableStateOf(false); var low by mutableStateOf(false)
    val shape get() = if (Real.style == "cover" && low) "index" else Real.style
    /** the pages in their order, for the one before and the one after */
    fun order(ix: NoteIndex) = listOfNotNull(if (shape == "index" && !wide) Leaf.Index else null) + listOf(Leaf.Today, Leaf.Quotes, Leaf.Marks, Leaf.Thoughts, Leaf.Infos, Leaf.Words, Leaf.Chars, Leaf.Books)
    val first get() = when (shape) { "index" -> if (wide) Leaf.Today else Leaf.Index; "tabs" -> Leaf.Today; else -> null }
    fun clear() { at = null; wish = null to 0; n = 0; busy = false } }

/** sheets in the air: each one's turn, the top one last; the one with something on its face, and what lies still under them */
private class Flight(val sheets: List<Float>, val face: ImageBitmap?, val faced: Int, val under: ImageBitmap?)

@Composable fun RealNotebook() { val ix = Notebook.index(); val rtl = !Lang.english; val l = L; val binding = Binding.of(Real.cover); val paper = paperLook(); val dens = LocalDensity.current; val scope = rememberCoroutineScope(); val style = Opened.shape
    val open = remember(style) { Animatable(if (Opened.at != null) 1f else 0f) }; var flight by remember { mutableStateOf<Flight?>(null) }; val shot = rememberGraphicsLayer(); val at = Opened.at; val steps = remember { Steps() }; val keep = rememberSaveableStateHolder(); var drag by remember { mutableStateOf<Drag?>(null) }; val finger = remember { FloatArray(2) }
    suspend fun frames(n: Int) { repeat(n) { withFrameNanos { } } }
    fun enter(x: Leaf?) { Desk.go(x?.kind); steps.dim = false; Opened.at = x }
    /** [n] sheets go over, the first with the page he leaves on it; or come back, the last with the page he comes to */
    suspend fun turn(to: Leaf, forward: Boolean, n: Int) { val leaving = shot.toImageBitmap(); val time = Animatable(0f); val one = 560f; val gap = 78f; val whole = one + gap * (n - 1)
        fun sheets(ms: Float): List<Float> { return List(n) { j -> ((ms - j * gap) / one).coerceIn(0f, 1f).let { v -> val e = v * v * (3 - 2 * v); if (forward) e else 1 - e } } }
        flight = Flight(if (forward) sheets(0f) else List(n) { 1f }, if (forward) leaving else null, if (forward) 0 else n - 1, if (forward) null else leaving); enter(to); frames(3); val face = if (forward) leaving else shot.toImageBitmap()
        time.animateTo(whole, tween((whole * Real.slow).toInt(), easing = LinearEasing)) { flight = Flight(sheets(value), face, if (forward) 0 else n - 1, if (forward) null else leaving) }; flight = null; host.tick() }
    suspend fun go(to: Leaf?) { val from = Opened.at; if (to == from && (to == null) == (open.value < 0.5f)) return; Opened.busy = true; try {
        if (to == null) { open.animateTo(0f, tween((760 * Real.slow).toInt(), easing = CubicBezierEasing(0.45f, 0f, 0.2f, 1f))); enter(null); host.tick() }
        else if (from == null) { enter(to); frames(2); val n = 2 + Opened.order(ix).indexOf(to).coerceIn(0, 8) / 2; val air = Animatable(0f); val one = 520f; val gap = 85f; val late = 330f; val whole = late + one + gap * (n - 1); flight = Flight(List(n) { 0f }, null, -1, null)
            kotlinx.coroutines.coroutineScope { launch { open.animateTo(1f, tween((980 * Real.slow).toInt(), easing = CubicBezierEasing(0.5f, 0f, 0.15f, 1f))) }; launch { air.animateTo(whole, tween((whole * Real.slow).toInt(), easing = LinearEasing)) { flight = Flight(List(n) { j -> ((value - late - j * gap) / one).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) } }, null, -1, null) } } }; flight = null; host.tick() }
        else { val o = listOf(Leaf.Search) + Opened.order(ix); val d = o.indexOf(to) - o.indexOf(from); turn(to, d > 0, abs(d).coerceIn(1, 5)) } } finally { Opened.busy = false; flight = null } }
    LaunchedEffect(Unit) { snapshotFlow { Opened.wish }.drop(1).collect { go(it.first) } }
    // (another tab taken while a page he let go was still falling: it was held for good after that, and nothing in it opened)
    DisposableEffect(Unit) { onDispose { Opened.busy = false } }
    // the index and the dividers: it opens by itself, the first time it is seen
    // (never in the middle of a turn: one cut short would leave it half shut)
    LaunchedEffect(style, Opened.wide) { val t0 = withFrameMillis { it }; while (withFrameMillis { it } - t0 < 260) { }; snapshotFlow { Opened.busy }.first { !it }; val x = Opened.at; if (x == null) Opened.first?.let(Opened::go) else { /* its index, which only a phone on its side shows: upright again, it is shut */ val f = if (x in Opened.order(ix) || x == Leaf.Search) x else Opened.first; if (f != x) enter(f); open.snapTo(if (f == null) 0f else 1f) } }
    // a list asked for from elsewhere (a link, a word saved) is a page of it
    LaunchedEffect(Desk.kind) { val k = Leaf.of(Desk.kind); if (k != null && k != Opened.at && !Opened.busy) Opened.go(k) }
    val last = remember { intArrayOf(Nav.again) }; LaunchedEffect(Nav.again) { if (Nav.again != last[0]) { last[0] = Nav.again; if (Opened.at != Opened.first) Opened.go(Opened.first) } }
    host.Back(at != null && at != Opened.first && Desk.picked == null) { Opened.go(Opened.first) }

    Box(Modifier.fillMaxSize().background(l.bg).drawBehind { drawRect(Brush.radialGradient(listOf(lerp(l.primary, l.bg, 0.80f), l.bg), Offset(size.width / 2, size.height * 0.42f), size.maxDimension * 0.62f)) }) { BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = AbsoluteAlignment.TopLeft) { val top = LocalInsets.current.top; val w = maxWidth; val h = maxHeight; val spread = w >= 900.dp && style != "tabs"; SideEffect { Opened.wide = w >= 900.dp; Opened.low = h < 540.dp }; val edge = if (style == "tabs") 38.dp else 10.dp
        // shut, in the middle; open, its spine at the edge of the screen (in the middle on a wide one, where both its pages show)
        val head = top + 56.dp; val room = h - head - 128.dp - LocalInsets.current.bottom; val sh = minOf(room, 620.dp); val sw = minOf(w - 72.dp, sh / 1.46f, 400.dp); val shut = DpRect(DpOffset((w - sw) / 2, head + (room - minOf(sh, sw * 1.56f)) / 2), DpSize(sw, minOf(sh, sw * 1.56f)))
        val lane = if (spread) minOf(w / 2 - 24.dp, 720.dp) else minOf(w - edge, 760.dp); val spine = if (spread || w > 800.dp) w / 2 + (if (spread) 0.dp else lane / 2 * if (rtl) 1 else -1) else if (rtl) w else 0.dp; val pw = lane; val page = DpRect(DpOffset(if (rtl) spine - pw else spine, top + 6.dp), DpSize(pw, h - top + 30.dp))
        val p = open.value; fun mid(a: Dp, b: Dp): Dp { return a + (b - a) * p }; val now = DpRect(mid(shut.left, page.left), mid(shut.top, page.top), mid(shut.right, page.right), mid(shut.bottom, page.bottom)); fun px(r: DpRect): Rect { return with(dens) { Rect(r.left.toPx(), r.top.toPx(), r.right.toPx(), r.bottom.toPx()) } }; val u = dens.density
        if (p < 1f) Box(Modifier.absoluteOffset(now.left, now.top).size(now.width, now.height).dropShadow(RoundedCornerShape(10.dp), Shade(34.dp, Color.Black.copy(alpha = (if (l.dark) 0.6f else 0.34f) * (1 - p)), offset = DpOffset(0.dp, 20.dp))))
        Canvas(Modifier.fillMaxSize()) { val r = px(now); block(binding, paper, rtl, u, r, ribbon = true)
            if (spread && p > 0.55f) { val o = Rect(if (rtl) r.right else r.left - r.width, r.top, if (rtl) r.right + r.width else r.left, r.bottom); val f = ((p - 0.55f) / 0.45f).coerceIn(0f, 1f); block(binding, paper, !rtl, u, o, ribbon = false, fade = f); drawRoundRect(paper.bg, o.topLeft, o.size, CornerRadius(3 * u), alpha = f); translate(o.left, o.top) { clipRect(0f, 0f, o.width, o.height) { gutterAt(o.width, o.height, !rtl, u, f) } } } }
        // (on a wide screen its first page stays beside the one he reads)
        if (spread && p > 0.55f) Box(Modifier.absoluteOffset(if (rtl) page.right else page.left - pw, page.top).size(pw, page.height).alpha(((p - 0.6f) / 0.4f).coerceIn(0f, 1f))) { CompositionLocalProvider(LocalLook provides paper) { IndexPage(ix, at, 40.dp) } }
        if (at != null) { val k = now.width / page.width
            Box(Modifier.absoluteOffset(page.left, page.top).size(page.width, page.height).graphicsLayer { transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0f); scaleX = k; scaleY = k; translationX = (if (rtl) now.right - page.right else now.left - page.left).toPx(); translationY = (now.top - page.top).toPx(); clip = true; val tall = (now.height / k).toPx(); shape = GenericShape { s, _ -> addRoundRect(RoundRect(Rect(0f, 0f, s.width, tall), if (rtl) CornerRadius(16 * u) else CornerRadius(3 * u), if (rtl) CornerRadius(3 * u) else CornerRadius(16 * u))) } }
                // (where the finger is as it is lifted: a slow phone tells of its last way only then, and the page fell back)
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.firstOrNull()?.let { finger[0] = it.position.x } } }
                .pointerInput(style, rtl) { val v = VelocityTracker(); detectHorizontalDragGestures({ v.resetTracking(); drag = null }, { val d = drag; if (d != null) { d.move(finger[0] - finger[1]); scope.launch { d.end(v.calculateVelocity().x) } } }, { drag?.let { d -> scope.launch { d.end(0f) } } }) { e, dx -> finger[1] = e.position.x; v.addPosition(e.uptimeMillis, e.position); val d = drag; if (d == null) { if (!Opened.busy && abs(dx) > 1) { val forward = (dx > 0) == rtl; val o = Opened.order(ix); val to = o.getOrNull(o.indexOf(Opened.at) + if (forward) 1 else -1); if (to != null && Opened.at in o) { e.consume(); Opened.busy = true; drag = Drag(to, forward, size.width.toFloat(), rtl).also { g -> scope.launch { val leaving = shot.toImageBitmap(); val from = Opened.at; g.start(leaving, { f -> flight = f }, { enter(to) }, { enter(from) }, { frames(3); shot.toImageBitmap() }, { frames(2) }, { flight = null; Opened.busy = false; drag = null; host.tick() }) } } } } } else { e.consume(); d.move(dx) } } }
                .drawWithContent { shot.record { drawRect(paper.bg); print(paper, Real.paper, rtl, u); this@drawWithContent.drawContent() }; drawLayer(shot) }) {
                CompositionLocalProvider(LocalLook provides paper) { keep.SaveableStateProvider(at.name) { PageOf(at, ix, steps) } } } }
        flight?.let { f -> Canvas(Modifier.fillMaxSize()) { val r = px(now); f.under?.let { i -> clipRect(r.left, r.top, r.right, r.bottom) { drawImage(i, IntOffset(0, 0), IntSize(i.width, i.height), IntOffset(r.left.toInt(), r.top.toInt()), IntSize(r.width.toInt() + 1, r.height.toInt() + 1)) } }
            // the top one is drawn last: the first to go, or the last to come
            val order = if (f.under == null) f.sheets.indices.reversed() else f.sheets.indices; for (i in order) { val t = f.sheets[i]; if (t < 1f || spread || p < 1f) sheet(Bend(t), r, rtl, paper, Real.paper, u, if (i == f.faced) f.face else null) } } }
        if (style == "tabs" && p > 0.3f) Dividers(ix, at, page, rtl, ((p - 0.3f) / 0.7f).coerceIn(0f, 1f), paper)
        // the cover, turning on its spine
        if (p < 0.999f) { val angle = (p / 0.82f).coerceIn(0f, 1f) * 178f * if (rtl) 1 else -1; val k = now.width / shut.width
            Box(Modifier.absoluteOffset(shut.left, shut.top).size(shut.width, shut.height).graphicsLayer { transformOrigin = TransformOrigin(if (rtl) 1f else 0f, 0.5f); cameraDistance = 34f; scaleX = k; scaleY = now.height / shut.height; translationX = (if (rtl) now.right - shut.right else now.left - shut.left).toPx(); translationY = ((now.top + now.bottom) / 2 - (shut.top + shut.bottom) / 2).toPx(); rotationY = angle; alpha = if (spread) 1 - ((p - 0.8f) / 0.2f).coerceIn(0f, 1f) else 1f }) {
                if (abs(angle) < 90) { val ornament = Real.ornament; Box(Modifier.fillMaxSize().drawWithCache { val art = ImageBitmap(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1)); androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(art), size) { cover(binding, ornament, rtl, u) }; onDrawBehind { drawImage(art) } }); if (style == "cover") OnCover(ix, binding, p < 0.02f) else Name(binding, (shut.width / 330.dp).coerceIn(0.3f, 1f)); if (Real.band) Canvas(Modifier.fillMaxSize()) { elastic(binding, rtl, u, (p * 6).coerceIn(0f, 1f)) } } else Canvas(Modifier.fillMaxSize()) { drawRoundRect(lerp(paper.bg, binding.a, 0.10f), cornerRadius = CornerRadius(8 * u)) } } }
        // over it: what is running, search, and how it looks
        if (p < 0.5f) Row(Modifier.fillMaxWidth().padding(top = top + 8.dp, start = 16.dp, end = 16.dp).alpha(1 - p * 2), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { SessionChip(); Spacer(Modifier.weight(1f)); if (ix.all.isNotEmpty()) RoundButton(Ic.Search, "ابحث في دفترك") { Opened.go(Leaf.Search) }; RoundButton(Ic.Brush, "شكل الدفتر") { NotebookLook.open() } } }
        val k = Desk.kind; val picked = Desk.picked; if (picked == null) Plus(steps.dim && at != null, k?.note ?: NoteKind.Quote) { n, photo -> NoteForms.open(NoteRef(Desk.book, n, pick = true, photo = photo, fromNotebook = true)) } else { val shown = Desk.shown(ix); SelectBar(shown.filter { it.id in picked }, "جليس - دفتري".tr, Modifier.align(Alignment.BottomCenter), { Desk.picked = shown.map { it.id }.toSet() }) { Desk.picked = null } } } }
private fun androidx.compose.ui.graphics.drawscope.DrawScope.gutterAt(w: Float, h: Float, rtl: Boolean, u: Float, a: Float) { val g = 34 * u; val x0 = if (rtl) w else 0f; val x1 = if (rtl) w - g else g; drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.20f * a), Color.Black.copy(alpha = 0.05f * a), Color.Transparent), x0, x1), Offset(minOf(x0, x1), 0f), Size(g, h)) }

/** a page held by his finger: it follows, and goes over or falls back when let go */
private class Drag(val to: Leaf, val forward: Boolean, val w: Float, val rtl: Boolean) { private var d = 0f; private var show: ((Flight) -> kotlin.Unit)? = null; private var face: ImageBitmap? = null; private var under: ImageBitmap? = null; private var back: () -> kotlin.Unit = {}; private var drawn: suspend () -> kotlin.Unit = {}; private var done: () -> kotlin.Unit = {}; private var ready = false; private var ended: Float? = null
    private val t get() = (abs(d) / (w * 1.15f)).coerceIn(0f, 1f).let { if (forward) it else 1 - it }
    private fun draw(v: Float) { show?.invoke(Flight(listOf(v), face, 0, under)) }
    suspend fun start(leaving: ImageBitmap, show: (Flight) -> kotlin.Unit, enter: () -> kotlin.Unit, back: () -> kotlin.Unit, arrive: suspend () -> ImageBitmap, drawn: suspend () -> kotlin.Unit, done: () -> kotlin.Unit) { this.show = show; this.back = back; this.drawn = drawn; this.done = done; if (forward) face = leaving else under = leaving; draw(t); enter(); val i = arrive(); if (!forward) face = i; ready = true; draw(t); ended?.let { finish(it) } }
    fun move(dx: Float) { d += dx; if ((d > 0) != ((forward) == rtl)) d = 0f; draw(t) }
    suspend fun end(v: Float) { if (ready) finish(v) else ended = v }
    private suspend fun finish(v: Float) { val along = if (forward == rtl) v else -v; val over = if (abs(v) > 500) along > 0 else abs(d) > w * 0.38f; val goal = if (over == forward) 1f else 0f; val a = Animatable(t); a.animateTo(goal, tween((90 + 420 * abs(goal - t)).toInt(), easing = CubicBezierEasing(0.2f, 0.6f, 0.3f, 1f))) { draw(value) }; /* (the picture that turned is let go: it lay over the page for good, and on a wide screen over the index. Fallen back, the page he had is there again first) */ if (!over) { back(); drawn() }; done(); show = null }
}

/** «دفتري» stamped on the cover */
@Composable private fun Name(b: Binding, k: Float) = Column(Modifier.fillMaxSize().padding(start = 24.dp, end = if (Real.band) (30 * k).dp else 0.dp), Arrangement.spacedBy((10 * k).dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Stamp(b, (46 * k).toInt()); if (k > 0.6f) Mark(b); Spacer(Modifier.height((40 * k).dp)) }
@Composable private fun Stamp(b: Binding, size: Int) = androidx.compose.foundation.text.BasicText("دفتري".tr, style = display(size / L.scale, Bold).copy(brush = b.gilt, shadow = Shadow(Color.Black.copy(alpha = if (b.key == "cream") 0f else 0.45f), Offset(0f, 2f), 3f)), maxLines = 1)
/** a small star between two lines */
@Composable private fun Mark(b: Binding) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { Box(Modifier.size(38.dp, 1.dp).background(b.foil2.copy(alpha = 0.8f))); Canvas(Modifier.size(9.dp)) { drawPath(Path().apply { for (i in 0 until 16) { val g = i * Math.PI.toFloat() / 8; val r = size.width / 2 * if (i % 2 == 0) 1f else 0.7071f; val q = Offset(size.width / 2 + r * kotlin.math.cos(g), size.height / 2 + r * kotlin.math.sin(g)); if (i == 0) moveTo(q.x, q.y) else lineTo(q.x, q.y) }; close() }, b.foil) }; Box(Modifier.size(38.dp, 1.dp).background(b.foil2.copy(alpha = 0.8f))) }

private fun count(x: Leaf, ix: NoteIndex): Int? = x.kind?.let(ix::n) ?: if (x == Leaf.Books) ix.books.size else null
/** what it holds, stamped on its cover: each opens it there */
@Composable private fun OnCover(ix: NoteIndex, b: Binding, on: Boolean) = Column(Modifier.fillMaxSize().padding(start = 46.dp, end = if (Real.band) 44.dp else 30.dp, top = 30.dp, bottom = 26.dp), horizontalAlignment = Alignment.CenterHorizontally) { Stamp(b, 38); Spacer(Modifier.height(4.dp)); Mark(b); Spacer(Modifier.height(10.dp)); val rows = Opened.order(ix).filter { it != Leaf.Index }
    for ((i, x) in rows.withIndex()) { val n = count(x, ix); Box(Modifier.weight(1f).fillMaxWidth().press(on, dim = 0.55f) { host.tick(); Opened.go(x) }, Alignment.Center) { Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(11.dp), Alignment.CenterVertically) { Icon(x.icon, 17, b.foil); T(x.title, body(15.5 / L.scale, Medium, b.ink), Modifier.weight(1f), 1); if (n != null) Plain("$n", body(13.5 / L.scale, Medium, b.ink.copy(alpha = if (n > 0) 0.75f else 0.4f)), lines = 1) }; if (i < rows.size - 1) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(0.7.dp).background(b.foil.copy(alpha = 0.26f))) } } }

/** «الفهرس»: what it holds, line by line, dots to the number */
@Composable fun IndexPage(ix: NoteIndex, now: Leaf?, top: Dp = 18.dp, whole: Boolean = false) { val l = L; @Composable fun Row1(i: ImageVector?, t: String, n: String, on: Boolean, own: Boolean, run: () -> kotlin.Unit) { Row(Modifier.fillMaxWidth().press { host.tick(); run() }.heightIn(min = 46.dp), Arrangement.spacedBy(9.dp), Alignment.CenterVertically) { if (i != null) Icon(i, 17, if (on) l.primary else l.ink2); if (own) Plain(t, body(16, if (on) Semi else Medium, if (on) l.primary else l.ink), Modifier.widthIn(max = 230.dp), 1) else T(t, body(16.5, if (on) Semi else Medium, if (on) l.primary else l.ink), lines = 1); if (n.isEmpty()) Spacer(Modifier.weight(1f)) else Canvas(Modifier.weight(1f).height(3.dp)) { var x = 0f; while (x < size.width) { drawCircle(l.ink2.copy(alpha = 0.45f), 0.9f * density, Offset(x, size.height)); x += 5.5f * density } }; Plain(n, body(15, Medium, if (on) l.primary else l.ink2), lines = 1) } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 30.dp, end = 30.dp, top = top, bottom = 160.dp)) { item("t") { Box(Modifier.fillMaxWidth()) { if (whole) { @Composable fun B(i: ImageVector, t: String, m: Modifier, run: () -> kotlin.Unit) { Box(m.press(label = t, run = run).size(44.dp), Alignment.Center) { Icon(i, 21, l.primary) } }; B(Ic.Search, "ابحث في دفترك", Modifier.align(Alignment.TopStart).offset(x = (-12).dp)) { Opened.go(Leaf.Search) }; B(Ic.Brush, "شكل الدفتر", Modifier.align(Alignment.TopEnd).offset(x = 12.dp)) { NotebookLook.open() } }; Column(Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 14.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) { T("الفهرس", display(27, Bold), Modifier.semantics { heading() }, 1); Mark(Binding.of("emerald").let { Binding("", "", it.a, it.b, l.accent, l.accent, l.ink, it.band) }); if (whole) SessionChip() } } }
        item("rows") { Column { for (x in Leaf.entries) if (x == Leaf.Today || x.kind != null) Row1(x.icon, x.title, count(x, ix)?.let { "$it" } ?: "", now == x, false) { Opened.go(x) }; val w = ix.words(); if (w.total > 0) Row1(Ic.Stack, "مراجعة الكلمات", if (Stage.srs) "${w.due}" else "${w.total}", false, false) { WordReview.open(null) } } }
        if (ix.books.isNotEmpty()) { item("bt") { T("دفاتر كتبك", display(19), Modifier.padding(top = 22.dp, bottom = 4.dp).semantics { heading() }, 1) }; item("books") { Column { for (b in ix.books) Library.state.book(b.id)?.let { x -> Row1(null, x.title, "${b.total}", false, true) { Notebooks.open(b.id) } } } } } } }

/** the dividers at its edge, each kind its own colour; the open one comes out of the page */
@Composable private fun Dividers(ix: NoteIndex, at: Leaf?, page: DpRect, rtl: Boolean, a: Float, paper: Look) { val l = Opened.order(ix); val h = minOf(66.dp, (page.height - if (Opened.low) 150.dp else 200.dp) / l.size); val from = if (Opened.low) 34.dp else 62.dp; for ((i, x) in l.withIndex()) { val on = x == at; val out by animateDpAsState(if (on) 36.dp else 30.dp, spring(0.7f, 500f)); val c = x.hue.color(true); val deep = lerp(c, Color(0xFF0E1614), 0.42f); val wide = out + 6.dp; val left = if (rtl) page.left - out else page.right - 6.dp; val shape = if (rtl) AbsoluteRoundedCornerShape(topLeft = 11.dp, bottomLeft = 11.dp) else AbsoluteRoundedCornerShape(topRight = 11.dp, bottomRight = 11.dp)
    Box(Modifier.absoluteOffset(left, page.top + from + h * i).size(wide, h - 5.dp).alpha(a).clip(shape).background(Brush.horizontalGradient(if (rtl) listOf(if (on) paper.bg else c, if (on) paper.bg else deep) else listOf(if (on) paper.bg else deep, if (on) paper.bg else c))).press(label = x.title) { host.tick(); Opened.go(x) }, Alignment.Center) { Icon(x.icon, if (on) 20 else 18, if (on) deep.let { if (paper.dark) c else it } else Color(0xFF0B1512)) } } }

/** what is written on a page */
@Composable private fun PageOf(at: Leaf, ix: NoteIndex, steps: Steps) { val l = L; val d = Desk; if (at == Leaf.Index) { IndexPage(ix, null, 14.dp, true); return }; val st = rememberLazyListState(); val k = at.kind; val act = remember(k) { NoteActs(picking = if (k != null) d::pick else null) }; val shown = remember(ix, k, d.book, d.q, d.fav, d.color, d.tag, d.info, d.sort) { if (d.kind == k) d.shown(ix) else emptyList() }
    LaunchedEffect(Unit) { snapshotFlow { listOf(d.book, d.q, d.fav, d.color, d.tag, d.info, d.sort) }.drop(1).collect { if (d.picked != null) d.picked = emptySet() } }
    LazyColumn(Modifier.fillMaxSize().nestedScroll(steps), st, PaddingValues(top = 14.dp, bottom = 180.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        part("top", 12) { Lane { Box(Modifier.fillMaxWidth().heightIn(min = 44.dp)) { val back = Opened.first; val way = Opened.shape != "tabs" && (back == null || !Opened.wide); /* no cover and no index to go back to, where the search of the whole notebook is: it stands here */ if (!way && k == null && at != Leaf.Search && ix.all.isNotEmpty()) Box(Modifier.align(Alignment.CenterStart).press(label = "ابحث في دفترك") { host.tick(); Opened.go(Leaf.Search) }.size(44.dp), Alignment.Center) { Icon(Ic.Search, 20, l.primary) }; if (way) Row(Modifier.align(Alignment.CenterStart).press(label = if (back == null) "الغلاف" else "الفهرس") { host.tick(); Opened.go(back) }.heightIn(min = 44.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Icon(if (back == null) Ic.BookClosed else Ic.List, 20, l.primary); T(if (back == null) "الغلاف" else "الفهرس", body(14, Medium, l.primary), lines = 1) }
            T(at.title, display(23, Bold), Modifier.align(Alignment.Center).semantics { heading() }, 1); if (k != null && d.picked == null && ix.n(k) > 0) T("تحديد", body(15, Medium, l.primary), Modifier.align(Alignment.CenterEnd).press { d.picked = emptySet() }.padding(vertical = 10.dp), 1) else if (k == null && at != Leaf.Search) Box(Modifier.align(Alignment.CenterEnd).press(label = "شكل الدفتر") { NotebookLook.open() }.size(44.dp), Alignment.Center) { Icon(Ic.Brush, 20, l.primary) } }; Box(Modifier.fillMaxWidth(), Alignment.Center) { SessionChip(Modifier.padding(top = 4.dp)) } } }
        if (k != null) { part("search") { Lane { Field(d.q, { d.q = it }, "ابحث في " + the(k), icon = Ic.Search, clear = true, ground = l.surface) } }; list(ix, k, shown, act) }
        else if (at == Leaf.Search) { part("search") { Lane { Field(d.q, { d.q = it }, "ابحث في دفترك", icon = Ic.Search, clear = true, ground = l.surface) } }; if (d.q.isNotBlank()) found(ix, act) }
        else if (ix.all.isEmpty()) part("none") { Lane { Empty1("دفترك يبدأ من أول سطر يعجبك", "حدد نص وأنت تقرأ واختر «للدفتر»، أو أضف من زر +.") } }
        else if (at == Leaf.Today) { val t = ix.today(6, d.shuffle); if (t.isNotEmpty()) part("today") { Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) { Lane { Titled1("من دفترك اليوم", sub = "مقاطع ترجع لك كل يوم، والمفضّلة أكثر") { if (t.size > 1) RoundButton(Ic.Refresh, "مقاطع أخرى", size = 38) { d.shuffle++ } } }; Today(t, act) } }; if (ix.n(Kept.Word) > 0) part("review") { Lane { ReviewRow(ix.words()) } }; part("recent") { Lane { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { Titled1("آخر ما حفظت"); for (e in ix.all.take(6)) key(e.id) { One(e, act) } } } } }
        else if (at == Leaf.Books) part("books") { Lane { FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Arrangement.spacedBy(20.dp)) { for (x in ix.books) Library.state.book(x.id)?.let { BookCard(it, x) } } } }
    } }

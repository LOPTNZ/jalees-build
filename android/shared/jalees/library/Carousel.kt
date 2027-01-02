package jalees.library

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.*
import jalees.base.*
import jalees.data.*
import jalees.ui.*
import kotlin.math.*

/** The carousel's position, moved by a spring (stiffness 240, damping 2√k·0.96), so a flick glides and settles on a book. */
@Stable object Carousel {
    var ids by mutableStateOf<List<String>>(emptyList()); private set
    /** changes on every frame of a movement: read only where a cover is placed or the band is drawn */
    var pos by mutableDoubleStateOf(0.0); private set
    var centerID by mutableStateOf<String?>(null); private set
    private var target = 0.0
    var vel = 0.0; private set
    private var dragging = false
    private var finger = 0.0
    /** a step is wanted: the screen's own clock (Clock) runs until it is done */
    var moving by mutableStateOf(false); private set
    private var pending: String? = null

    val count get() = ids.size
    private val wraps get() = count >= 3

    /** The books shown; keeps the one in the middle if it is still there, else starts at the last one read. */
    fun setBooks(list: List<String>, start: String?) {
        if (list == ids) return
        val at = listOf(pending, centerID, start).firstNotNullOfOrNull { k -> k?.let { list.indexOf(it) }?.takeIf { it >= 0 } } ?: 0
        if (pending in list) pending = null
        ids = list; pos = at.toDouble(); target = pos; vel = 0.0; finger = pos; center(false)
    }
    /** This book in the middle (one just added): now, or as soon as it is in the list. */
    fun focus(id: String) { val i = ids.indexOf(id); if (i >= 0) { pending = null; goIndex(i) } else pending = id }

    fun index(p: Double): Int { if (count == 0) return 0; val r = p.roundToInt(); return if (wraps) Math.floorMod(r, count) else r.coerceIn(0, count - 1) }
    /** How far a book is from the middle, in books (negative before it), going round when there are three or more. */
    fun offset(i: Int): Double { var o = i - pos; if (wraps) { val n = count.toDouble(); o %= n; if (o < 0) o += n; if (o > n / 2) o -= n }; return o }
    fun goIndex(i: Int) = go(pos + offset(i))
    fun go(t: Double) { dragging = false; target = if (wraps) t else t.coerceIn(0.0, max(0, count - 1).toDouble()); moving = true }
    fun grab() { dragging = true; target = pos; vel = 0.0; finger = pos }
    fun dragTo(p: Double, speed: Double) {
        val m = max(0, count - 1).toDouble(); vel = speed
        finger = if (wraps) p else if (p < 0) p * 0.35 else if (p > m) m + (p - m) * 0.35 else p
        moving = true
    }
    /** let go: on to the nearest book, or up to four on with the throw */
    fun release(from: Double, speed: Double) { var p = finger; if (abs(speed) > 1.5) p += speed * 0.14; val b = from.roundToInt(); vel = speed; go(p.roundToInt().coerceIn(b - 4, b + 4).toDouble()) }

    /** One frame of it. */
    fun step(dt: Double) {
        if (dragging) {
            val gap = finger - pos
            if (abs(gap) < 0.0005) { pos = finger; moving = false } else pos += gap * (1 - exp(-dt / 0.022))
        } else {
            val k = 240.0; val d = 2 * sqrt(k) * 0.96
            vel += ((target - pos) * k - vel * d) * dt; pos += vel * dt
            if (abs(target - pos) < 0.0008 && abs(vel) < 0.006) { pos = target; vel = 0.0; moving = false }
        }
        center(true)
    }
    private fun center(felt: Boolean) {
        val id = ids.getOrNull(index(pos)); if (id == centerID) return
        if (felt && centerID != null) host.tick(); centerID = id
    }
    @Composable fun Clock() { LaunchedEffect(moving) { if (moving) { var last = 0L; while (moving) withFrameNanos { t -> step(if (last == 0L) 1.0 / 60 else min(0.034, (t - last) / 1e9)); last = t } } } }
}

/** Where a cover sits: across, its size, its turn, its depth, its shade, its fade. */
private class Place(val x: Float, val scale: Float, val rot: Float, val z: Float, val dim: Float, val op: Float)

/** The cover in front fades to half as the one behind comes before it: a short dissolve, never a cut. */
private fun swap(a: Double) = if (a > 0.38 && a < 0.5) 1 - 0.5 * (a - 0.38) / 0.12 else 1.0

private fun stack(o: Double, c: Double, W: Double): Place {
    val S = doubleArrayOf(1.0, 0.77, 0.7, 0.64); val D = doubleArrayOf(0.0, 0.1, 0.2, 0.38)
    val X = doubleArrayOf(0.0, 0.115 * c + W * 0.085, 0.15 * c + W * 0.135, 0.18 * c + W * 0.17)
    return fan(o, S, D, X, 0.1 * c)
}
/** A tablet's: the same stack spread wider, each neighbour showing more than half of itself. */
private fun wide(o: Double, c: Double) = fan(o, doubleArrayOf(1.0, 0.82, 0.68, 0.58), doubleArrayOf(0.0, 0.12, 0.24, 0.4), doubleArrayOf(0.0, 0.55 * c, 0.92 * c, 1.18 * c), 0.06 * c)
private fun fan(o: Double, S: DoubleArray, D: DoubleArray, X: DoubleArray, part: Double): Place {
    val ab = abs(o); val a = min(ab, 3.0); val i = min(2, a.toInt()); val f = a - i
    fun lerp(v: DoubleArray) = v[i] + (v[i + 1] - v[i]) * f
    return Place((-sign(o) * (lerp(X) + if (i == 0) part * sin(PI * f) else 0.0)).toFloat(), lerp(S).toFloat(), 0f, (100 - ab * 10).toFloat(), lerp(D).toFloat(), (if (ab < 2.2) swap(ab) else ((3 - ab) / 0.8).coerceAtLeast(0.0)).toFloat())
}
/** side covers turned away like a shelf of records */
private fun flow(o: Double, W: Double, tilt: Double): Place {
    val a = abs(o); val m = min(a, 1.0); val e = max(0.0, a - 1)
    return Place((-sign(o) * W * (0.25 * m + 0.105 * e)).toFloat(), (1 - 0.16 * m - 0.02 * e).toFloat(), (sign(o) * m * 58 + tilt * 0.5).toFloat(), (100 - a * 10).toFloat(), min(0.7, 0.3 * m + 0.08 * e).toFloat(), (if (a > 4.3) ((4.9 - a) / 0.6).coerceAtLeast(0.0) else swap(a)).toFloat())
}

/** The covers alone: placed again on every step, built again only when the middle book changes. */
@Composable private fun Stage(books: Map<String, Book>, W: Dp, H: Dp, flow: Boolean, pad: Boolean, open: (Book) -> kotlin.Unit) {
    val near by remember(flow) { derivedStateOf { val c = Carousel.index(Carousel.pos); val r = if (flow) 5 else 4; val n = Carousel.count; if (n == 0) emptyList() else (-r..r).map { Math.floorMod(c + it, n) }.distinct().filter { n < 3 && it in 0 until n || n >= 3 } } }
    val px = with(LocalDensity.current) { W.toPx().toDouble() }; val round = RoundedCornerShape(11.dp)
    val list = near.mapNotNull { i -> books[Carousel.ids.getOrNull(i)]?.let { i to it } }
    Layout({
        for ((i, b) in list) key(b.id) {
            val front by remember { derivedStateOf { abs(Carousel.offset(i)) < 1.5 } }
            Box((if (front) Modifier.coverSpot(b.id).dropShadow(round, Shadow(18.dp, Color.Black.copy(alpha = 0.5f), offset = DpOffset(0.dp, 12.dp))) else Modifier)
                .press(label = b.title, dim = 1f) { if (abs(Carousel.offset(i)) < 0.5) open(b) else Carousel.goIndex(i) }
                .drawWithContent { drawContent(); val d = place(i, b, px, size.height, flow, pad).dim; if (d > 0.002f) drawRoundRect(Color.Black.copy(alpha = d), cornerRadius = CornerRadius(11.dp.toPx())) }) { Cover(b, H, radius = 11.dp) }
        }
    }, Modifier.size(W, H)) { ms, c ->
        val ps = ms.map { it.measure(Constraints()) }
        layout(c.maxWidth, c.maxHeight) {
            ps.forEachIndexed { k, p ->
                val (i, b) = list[k]; val at = place(i, b, px, p.height.toFloat(), flow, pad)
                if (at.op > 0) p.placeWithLayer((c.maxWidth - p.width) / 2, 0, at.z) { translationX = at.x; scaleX = at.scale; scaleY = at.scale; rotationY = -at.rot; alpha = at.op; cameraDistance = 14f }
            }
        }
    }
}
private fun place(i: Int, b: Book, W: Double, h: Float, flow: Boolean, pad: Boolean): Place { val o = Carousel.offset(i); val c = h * b.coverAspect; return if (flow) flow(o, W, (-Carousel.vel * 4).coerceIn(-12.0, 12.0)) else if (pad) wide(o, c) else stack(o, c, W) }

/** where a tablet's middle book has its words, from the top of the screen; 0 on a phone */
private var words by mutableFloatStateOf(0f)
/** The soft colour behind: the middle book's cover blurred and darkened, moving with the covers and fading into the page. */
@Composable fun CarouselBand(books: List<Book>, m: Modifier = Modifier) {
    val l = L; val by = remember(books) { books.associateBy { it.id } }
    val two by remember { derivedStateOf { val n = Carousel.count; if (n == 0) listOf(null, null) else { val lo = floor(Carousel.pos); listOf(Carousel.ids[Carousel.index(lo)], Carousel.ids[Carousel.index(lo + 1)]) } } }
    val a = by[two[0]] ?: books.firstOrNull(); val b = by[two[1]]
    val ia = picture(a?.cover, soft = true); val ib = picture(b?.cover, soft = true)
    Canvas(m.fillMaxSize()) {
        drawRect(l.bg)
        // (on a tablet lying on its side the words begin higher: they stood in the dark of it, hardly read)
        val h = (size.height * 0.62f).let { if (words > 0) minOf(it, words + 14.dp.toPx()) else it }; val f = (Carousel.pos - floor(Carousel.pos)).toFloat()
        band(ia, a?.tint ?: l.primary, h, 1f); if (b != null && b != a && f > 0.002f) band(ib, b.tint, h, f)
        drawRect(Color.Black.copy(alpha = 0.42f), size = size.copy(height = h))
        drawRect(Brush.verticalGradient(0.62f to l.bg.copy(alpha = 0f), 1f to l.bg, endY = h), size = size.copy(height = h + 1))
    }
}
private fun DrawScope.band(i: ImageBitmap?, c: Color, h: Float, alpha: Float) {
    if (i == null) { drawRect(c, size = size.copy(height = h), alpha = alpha); return }
    val k = max(size.width / i.width, h / i.height); val w = i.width * k; val t = i.height * k
    drawContext.canvas.save(); drawContext.canvas.clipRect(0f, 0f, size.width, h)
    drawImage(i, dstOffset = IntOffset(((size.width - w) / 2).roundToInt(), ((h - t) / 2).roundToInt()), dstSize = IntSize(ceil(w).toInt(), ceil(t).toInt()), alpha = alpha, filterQuality = FilterQuality.High)
    drawContext.canvas.restore()
}

/** The books as covers side by side: swipe sideways to move, tap the middle one or swipe up to open it. */
@Composable fun CarouselView(books: List<Book>, act: LibraryActs) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val st = Library.state; val flow = st.settings.carStyle == "flow"; val W = maxWidth; val H = maxHeight; val pad = W >= 700.dp
    val ids = books.map { it.id }; remember(ids) { Carousel.setBooks(ids, st.lastBookId()); 0 }
    Carousel.Clock()
    val by = remember(books) { books.associateBy { it.id } }
    val info = 196.dp
    val cover = floor((if (pad) minOf(H * (if (W > H) 0.4f else 0.44f), 560.dp) else minOf(H * 0.64f, (W * (0.6f / 0.68f) + (H - W * (0.6f / 0.68f) - info).coerceAtLeast(0.dp) * 0.3f).coerceAtMost(W * 0.97f), H - info - 30.dp)).coerceAtLeast(130.dp).value).dp
    val d = LocalDensity.current; val cw = with(d) { cover.toPx() } * 0.66; val wpx = with(d) { W.toPx() }.toDouble()
    val step = if (pad && !flow) max(90.0, 0.55 * cw * 1.15) else if (flow) wpx * 0.25 else max(60.0, (0.115 * cw + wpx * 0.085) * 1.5)
    val swipes = Modifier.pointerInput(step) {
        // (the web's own rules: eight points to begin, sideways moves the covers, up opens the middle book)
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false); var dx = 0f; var dy = 0f; var axis = ' '; var x0 = 0f; var from = 0.0; var speed = 0.0; var t0 = down.uptimeMillis; var lift = 0f; val reach = min(360.dp.toPx(), max(220.dp.toPx(), size.height * 0.42f))
            while (true) {
                val e = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                if (!e.pressed) break
                val m = e.positionChange(); dx += m.x; dy += m.y
                if (axis == ' ' && hypot(dx, dy) > 8.dp.toPx()) { axis = if (abs(dx) > abs(dy) * 1.15f) 'x' else if (dy < 0) 'y' else 'n'; x0 = dx; if (axis == 'x') { Carousel.grab(); from = Carousel.pos } }
                if (axis == 'x') { val dt = max(0.004, (e.uptimeMillis - t0) / 1000.0); speed = 0.6 * speed + 0.4 * (m.x / step / dt); t0 = e.uptimeMillis; Carousel.dragTo(from + (dx - x0) / step, speed) }
                // the page comes up with the finger, its cover flying to its place
                if (axis == 'y') { val g = e.uptimeMillis - t0; if (g > 0) lift = 0.6f * lift + 0.4f * (-m.y / g * 1000); t0 = e.uptimeMillis; Carousel.centerID?.let { BookLayer.lead(it, (-dy - 8.dp.toPx()) / reach) } }
                if (axis == 'x' || axis == 'y') e.consume()
                if (axis == 'n') return@awaitEachGesture
            }
            if (axis == 'x') Carousel.release(from, speed)
            if (axis == 'y') BookLayer.letGo(-dy > reach * 0.3f && lift > -300 || lift > 900)
        }
    }
    Column(Modifier.fillMaxSize().then(swipes), Arrangement.spacedBy(if (pad) 18.dp else 14.dp)) {
        Box(Modifier.padding(top = if (pad) 20.dp else ((H - cover - info) * 0.3f).coerceIn(10.dp, 40.dp)).semantics { contentDescription = "مكتبتك: اسحب يمين ويسار للتنقل، واسحب للأعلى للتفاصيل".tr }) { Stage(by, W, cover, flow, pad, act.open) }
        // only the words fade between books
        Crossfade(Carousel.centerID, if (pad) Modifier.onGloballyPositioned { words = it.boundsInRoot().top } else Modifier.onGloballyPositioned { words = 0f }, animationSpec = tween(200)) { id -> by[id]?.let { b -> if (pad) InfoWide(st.book(id) ?: b, st, act) else Info(st.book(id) ?: b, st, act) } }
        if (pad) Rows(st, if (W > H) 122.dp else 150.dp, act.open)
    }
}

@Composable private fun Info(b: Book, st: AppState, act: LibraryActs) = Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(8.dp)) {
    val l = L
    Row(Modifier.fillMaxWidth().height(26.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { T(st.statusText(b), body(13.5, Medium, l.ink2), Modifier.weight(1f), 1); Spot(b, act) }
    Plain(b.title, display(26, Bold), lines = 2, min = 20.sp)
    Plain(if (b.author.isEmpty()) " " else "بقلم ".tr + b.author, body(14.5, color = l.ink2), lines = 1)
    Plain(meta(b), body(13, color = l.ink2), lines = 1)
    Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp)) { JButton(st.readLabel(b), Modifier.weight(1f), primary = true) { act.read(b) }; Acts(b, act) }
}
/** On a tablet: the book's words on one side, its buttons on the other, in one row. */
@Composable private fun InfoWide(b: Book, st: AppState, act: LibraryActs) = Row(Modifier.fillMaxWidth().wrapContentWidth().widthIn(max = 1000.dp).padding(horizontal = 36.dp), Arrangement.spacedBy(24.dp), Alignment.CenterVertically) {
    val l = L
    Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { T(st.statusText(b), body(14, Medium, l.ink2), lines = 1); Spot(b, act) }
        Plain(b.title, display(30, Bold), lines = 1, min = 20.sp)
        Plain(listOf(if (b.author.isEmpty()) "" else "بقلم ".tr + b.author, meta(b)).filter { it.isNotEmpty() }.joinToString(" · "), body(14.5, color = l.ink2), lines = 1)
    }
    Acts(b, act); JButton(st.readLabel(b), Modifier.width(232.dp), primary = true) { act.read(b) }
}
/** Under a tablet's carousel: what he reads now, wants to read and has finished, each a row of covers that goes sideways. */
@Composable private fun Rows(st: AppState, h: Dp, open: (Book) -> kotlin.Unit) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 4.dp, bottom = 40.dp), Arrangement.spacedBy(24.dp)) { val l = L
    for ((s, n) in listOf(Status.Reading to "أقرأه الآن", Status.Want to "أريد قراءته", Status.Done to "أنهيته")) { val list = st.books.filter { it.status == s }; if (list.isEmpty()) continue
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.padding(horizontal = 36.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { T(n, display(20), lines = 1); Plain("${list.size}", body(14, Medium, l.ink2), Modifier.weight(1f), 1); T("الكل", body(14.5, Medium, l.primary), Modifier.press { Filters.set("status" to s.key) }.padding(vertical = 4.dp), 1) }
            LazyRow(contentPadding = PaddingValues(horizontal = 36.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) { items(list, { it.id }) { b -> var at by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
                // (the same book may stand in the carousel above: its page opens from the cover that was pressed)
                Column(Modifier.press(label = b.title) { at?.let { Spots.covers[b.id] = it }; open(b) }, Arrangement.spacedBy(6.dp)) { Box(Modifier.onGloballyPositioned { at = it.boundsInRoot() }.dropShadow(RoundedCornerShape(7.dp), Shadow(12.dp, Color.Black.copy(alpha = 0.3f), offset = DpOffset(0.dp, 5.dp)))) { Cover(b, h, radius = 7.dp) }; Plain(b.title, body(13, Semi), Modifier.width(h * b.coverAspect.toFloat()), 1) } } }
        } }
}
/** «64/216» and its ring; a tap changes it (a novel's place is its reader's own). */
@Composable private fun Spot(b: Book, act: LibraryActs) {
    if (b.isNovel && b.novel!!.curNum.isEmpty()) return
    Row(if (b.isNovel) Modifier else Modifier.press(label = "تحديث التقدم") { act.progress(b) }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Plain("\u2066" + b.shortPos + "\u2069", body(12.5, Medium, L.ink2), lines = 1); Ring(b.pct) }
}
@Composable private fun Acts(b: Book, act: LibraryActs) { Square(Ic.Plus, "أضف اقتباسًا أو فكرة أو شخصية أو كلمة") { act.note(b) }; Square(Ic.Pencil, "تعديل معلومات الكتاب") { act.edit(b) } }
@Composable fun Square(i: androidx.compose.ui.graphics.vector.ImageVector, label: String, run: () -> kotlin.Unit) { val c = L.primary; Box(Modifier.press(label = label, run = run).size(48.dp).drawWithContent { drawRoundRect(c.copy(alpha = 0.14f), cornerRadius = CornerRadius(14.dp.toPx())); drawContent() }, Alignment.Center) { Icon(i, 21, c) } }

private fun meta(b: Book) = listOf(b.format.label.tr + if (b.series) " · " + Words.cnt(b.volumes.size, Words.vols) else "", b.genres.take(2).joinToString("، ".tr) { it.tr }).filter { it.isNotEmpty() }.joinToString(" · ")

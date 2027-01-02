package jalees.library

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.runtime.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as Box2
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import jalees.base.*
import jalees.data.*
import jalees.ui.*
import kotlin.math.max
import kotlin.math.min

// The wooden shelf (ShelfView.swift): books standing (spine), facing out (face) or lying in piles (flat), at their own sizes in
// centimetres, 8.2 points to each.

object ShelfSize {
    const val K = 8.2
    private fun seed(id: String): UInt = id.toByteArray().fold(2166136261u) { a, c -> (a xor c.toUByte().toUInt()) * 16777619u }
    private fun thick(b: Book): Double = when {
        b.unit == Measure.Page -> (b.sumTotal * 0.0062 + 0.7).coerceIn(1.6, 7.5)
        b.unit == Measure.Chapter && !b.series && b.sumTotal > 0 -> (1.8 + b.sumTotal * 0.0022).coerceIn(1.8, 6.4)
        else -> (2.6 + (if (b.series) b.volumes.size else 0) * 0.45).coerceIn(1.8, 7.5)
    }
    private fun tall(b: Book): Double { val s = seed(b.id); return if (b.unit != Measure.Page) 19.6 + (s % 36u).toInt() / 10.0 else Math.round((21 + ((b.sumTotal - 300) / 220).coerceIn(-1.6, 2.6) + ((s % 13u).toInt() - 6) / 10.0) * 10) / 10.0 }
    /** height, width, thickness, in centimetres */
    fun dims(b: Book): Triple<Double, Double, Double> { val d = b.dims ?: emptyMap(); val h = d.optNum("h") ?: tall(b); return Triple(h, d.optNum("w") ?: ((b.coverRatio ?: 0.66) * h), d.optNum("t") ?: b.spineRatio?.let { it * h } ?: thick(b)) }
    fun width(b: Book, pose: String): Double { val (h, w, t) = dims(b); return when (pose) { "face" -> w * K; "flat" -> h * K; else -> max(18.0, t * K) } }
}

data class Spot(val id: String, val pose: String = "spine", val gap: Double = 0.0) {
    constructor(o: JObj) : this(o.str("id"), o.str("pose", "spine"), o.num("gap"))
    val json get() = if (gap > 0) jobj("id" to id, "pose" to pose, "gap" to gap) else jobj("id" to id, "pose" to pose)
}

object Shelf {
    fun rows(st: AppState = Library.state): List<List<Spot>> = (st.shelf?.arr("rows") ?: emptyList()).map { r -> (r as? List<*>).orEmpty().mapNotNull { @Suppress("UNCHECKED_CAST") (it as? JObj)?.let(::Spot) } }
    fun save(r: List<List<Spot>>) = Library.change { it.editRest("shelf" to (it.shelf ?: emptyMap()).with("rows" to r.map { x -> x.map(Spot::json) })) }

    /** Flat books one after another are one pile. */
    fun piles(r: List<Spot>): List<List<Spot>> { val out = ArrayList<MutableList<Spot>>(); for (x in r) if (x.pose == "flat" && x.gap == 0.0 && out.lastOrNull()?.first()?.pose == "flat") out.last().add(x) else out.add(mutableListOf(x)); return out }
    private fun wide(r: List<Spot>, st: AppState): Double = piles(r).sumOf { p -> p.maxOf { s -> st.book(s.id)?.let { ShelfSize.width(it, s.pose) } ?: 0.0 } + p.first().gap * ShelfSize.K + 2 }

    /** Books missing from the shelf join its last row, or a new one when it is full; a row wider than the shelf gives its last places to one under it; books gone leave. */
    fun settle(old: List<List<Spot>>, st: AppState, room: Double): List<List<Spot>> {
        val seen = HashSet<String>()
        val rows = old.map { r -> r.filter { st.book(it.id) != null && seen.add(it.id) }.toMutableList() }.filter { it.isNotEmpty() }.toMutableList()
        if (rows.isEmpty()) rows.add(mutableListOf())
        for (b in st.books.filter { it.id !in seen }.sortedBy { it.added }) { if (rows.last().isNotEmpty() && wide(rows.last() + Spot(b.id), st) > room) rows.add(mutableListOf()); rows.last().add(Spot(b.id)) }
        fun fit(r: List<Spot>): List<List<Spot>> { val p = piles(r).toMutableList(); val over = ArrayList<List<Spot>>(); while (p.size > 1 && wide(p.flatten(), st) > room) over.add(0, p.removeAt(p.size - 1)); return listOf(p.flatten()) + if (over.isEmpty()) emptyList() else fit(over.flatten()) }
        return rows.flatMap(::fit).filter { it.isNotEmpty() }
    }
}

private class Wood(val wall: List<Color>, val top: Color, val front: List<Color>, val gold: Color?)
private val walnut = Wood(listOf(hex("2e2119"), hex("211812")), hex("9a6a43"), listOf(hex("6f482b"), hex("452b19")), null)
private val green = Wood(listOf(hex("1f3a33"), hex("152923")), hex("8a4630"), listOf(hex("62301e"), hex("3d1c10")), hex("c9a24a"))

@Composable internal fun Shelves(books: List<Book>, act: LibraryActs) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val st = Library.state; val inner = minOf(maxWidth, 1100.dp) - 32.dp; val room = (inner - 24.dp).value.toDouble(); val rows = Shelf.settle(Shelf.rows(st), st, room); val edit = ShelfEdit.rows; val scroll = rememberScrollState()
    LaunchedEffect(rows) { if (rows != Shelf.rows()) Shelf.save(rows) }
    host.Back(edit != null) { ShelfEdit.leave() }; DisposableEffect(Unit) { onDispose { ShelfEdit.leave() } }
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = 16.dp, end = 16.dp, bottom = 120.dp + LocalInsets.current.bottom), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
        if (edit == null) {
            Row(Modifier.width(inner), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) { T(Words.cnt(books.size, Words.books), body(14, color = L.ink2), Modifier.weight(1f)); T("تعديل الرف", body(14.5, Medium, L.primary), Modifier.press { ShelfEdit.begin(rows) }.padding(vertical = 6.dp)); T("شكل الرف", body(14.5, Medium, L.primary), Modifier.press(run = act.shelfLook).padding(vertical = 6.dp)) }
            val seen = books.mapTo(HashSet()) { it.id }; Board(rows.map { r -> r.filter { it.id in seen } }.filter { it.isNotEmpty() }, st, Modifier.width(inner), act.open)
        } else {
            Column(Modifier.width(inner), Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { RoundButton(Ic.Close, "إلغاء التعديل", size = 40) { ShelfEdit.leave() }; T("تعديل الرف", display(19), Modifier.weight(1f), 1, TextAlign.Center); RoundButton(Ic.Check, "حفظ الرف", size = 40, on = true) { ShelfEdit.keep() } }
                T("اضغط على كتاب لتعديله · اسحبه بين الكتب لترتيبها، أو لأي مكان فاضي على الرف ويبقى فيه", body(13, color = L.ink2), line = 1.5f)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { if (ShelfEdit.gaps) JButton("رصّ", small = true) { ShelfEdit.pack() }; JButton("الشكل", small = true, icon = Ic.Palette, run = act.shelfLook) }
            }
            EditBoard(edit, st, Modifier.width(inner), scroll)
        }
    }
}

/** The shelf while its books are moved: held and dragged, each shows where it would land. */
@Composable private fun EditBoard(rows: List<List<Spot>>, st: AppState, m: Modifier, scroll: ScrollState) {
    val books = remember { HashMap<String, Rect>() }; val planks = remember { HashMap<Int, Rect>() }; var corner by remember { mutableStateOf(Offset.Zero) }; var ids by remember { mutableStateOf(emptyList<String>()) }; var finger by remember { mutableStateOf(Offset.Zero) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl; val d = LocalDensity.current.density; var tall by remember { mutableStateOf(0) }; val now by rememberUpdatedState(rows)
    fun aim(at: Offset) { val p = at + corner; val r = planks.entries.filter { p.y <= it.value.bottom }.minByOrNull { it.value.bottom } ?: planks.entries.maxByOrNull { it.value.bottom } ?: return
        val x = (if (rtl) r.value.right - p.x else p.x - r.value.left) / d - 12; val k = ShelfEdit.aim(ids, r.key, x / ShelfSize.K); val o = ShelfEdit.mark; if (o == null || o.row != k.row || o.index != k.index || o.at != k.at) ShelfEdit.mark = k }
    // near the top or the foot of the screen the shelf moves under the finger
    LaunchedEffect(ids.isNotEmpty()) { while (ids.isNotEmpty()) { withFrameNanos { }; val y = (finger + corner).y / d; val v = if (y < 150) -9f else if (tall > 0 && y > tall / d - 190) 9f else 0f; if (v != 0f && scroll.scrollBy(v * d) != 0f) { finger = finger.copy(y = finger.y + v * d); aim(finger) } } }
    Box(m.onGloballyPositioned { corner = it.positionInRoot(); tall = it.findRootCoordinates().size.height }.pointerInput(Unit) {
        detectDragGesturesAfterLongPress({ o -> val p = o + corner; val pile = books.entries.firstOrNull { it.key.startsWith("pile:") && it.value.inflate(6 * d).contains(p) }?.key?.drop(5); val id = pile ?: books.entries.firstOrNull { !it.key.startsWith("pile:") && it.value.contains(p) }?.key
            if (id != null) { ids = if (pile != null) now.flatMap { Shelf.piles(it) }.first { q -> q.first().id == pile }.map { it.id } else listOf(id); finger = o; host.tick("ok"); aim(o) } },
            { ShelfEdit.mark?.let { if (ids.isNotEmpty()) ShelfEdit.drop(ids, it) }; ids = emptyList() }, { ids = emptyList(); ShelfEdit.mark = null }) { c, by -> if (ids.isNotEmpty()) { c.consume(); finger += by; aim(finger) } }
    }) {
        Board(rows + listOf(emptyList()), st, Modifier.fillMaxWidth(), { b -> Over.sheet { SpotSheet(b.id, it) } }, { k, r -> books[k] = r }, { i, r -> planks[i] = r }, ids, ShelfEdit.mark)
        if (ids.isNotEmpty()) { val b = ids.mapNotNull { st.book(it) }; val p = rows.flatten().firstOrNull { it.id == ids[0] }; if (p != null && b.isNotEmpty()) CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(finger.x.toInt(), finger.y.toInt()) }.graphicsLayer { translationX = -size.width / 2; translationY = -size.height * 0.62f; alpha = 0.92f; rotationZ = 2f; scaleX = 1.05f; scaleY = 1.05f }) { if (p.pose == "flat") Column(horizontalAlignment = Alignment.CenterHorizontally) { for (x in b) Lying(x) {} } else Standing(b[0], p.pose, st) {} } } }
    }
}

@Composable private fun Board(rows: List<List<Spot>>, st: AppState, m: Modifier, open: (Book) -> kotlin.Unit, tell: ((String, Rect) -> kotlin.Unit)? = null, plank: ((Int, Rect) -> kotlin.Unit)? = null, held: List<String> = emptyList(), mark: ShelfEdit.Mark? = null) {
    val w = if (st.settings.shelfTheme == "library") green else walnut; val lights = st.settings.lights; val accent = L.accent
    fun Modifier.told(k: String) = if (tell == null) this else this.alpha(if (k in held) 0.35f else 1f).onGloballyPositioned { tell(k, it.boundsInRoot()) }
    Column(m.clip(Corner.card).background(Brush.verticalGradient(w.wall)).padding(top = 10.dp)) {
        if (lights) Box(Modifier.fillMaxWidth().height(14.dp).background(Brush.verticalGradient(listOf(hex("ffe2a8"), hex("ffc46e").copy(alpha = 0f)))))
        if (rows.isEmpty()) T("ما فيه كتب تطابق التصفية", body(14, color = Color.White.copy(alpha = 0.7f)), Modifier.fillMaxWidth().padding(30.dp), align = TextAlign.Center)
        rows.forEachIndexed { i, r ->
            Box(Modifier.fillMaxWidth().then(if (plank == null) Modifier else Modifier.onGloballyPositioned { plank(i, it.boundsInRoot()) }).drawBehind { if (lights) drawRect(Brush.radialGradient(listOf(hex("ffc46e").copy(alpha = 0.36f), Color.Transparent), Offset(size.width / 2, size.height - 160.dp.toPx()), 170.dp.toPx())) }
                .drawWithContent { drawContent(); if (mark?.row == i) { val k = ShelfSize.K.toFloat() * density; val sl = ShelfEdit.slots(r); val at = mark.at ?: sl.getOrNull(sl.indexOfFirst { s -> val f = r.indexOf(s.items.first()); mark.index!! <= f || mark.index < f + s.items.size })?.off ?: sl.lastOrNull()?.let { it.off + it.w } ?: 0.0
                    val x = 12.dp.toPx() + at.toFloat() * k; drawRoundRect(accent, Offset((if (layoutDirection == LayoutDirection.Rtl) size.width - x else x) - 1.5.dp.toPx(), size.height - 150.dp.toPx().coerceAtMost(size.height)), Box2(3.dp.toPx(), 150.dp.toPx().coerceAtMost(size.height)), androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())) } }) {
                if (r.isEmpty()) Box(Modifier.fillMaxWidth().height(120.dp), Alignment.Center) { T("اسحب كتابًا هنا لصف جديد", body(13.5, color = Color.White.copy(alpha = 0.55f))) }
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 14.dp), Arrangement.spacedBy(2.dp), Alignment.Bottom) {
                    for (p in Shelf.piles(r)) Box(Modifier.padding(start = (p.first().gap * ShelfSize.K).dp)) {
                        if (p.size > 1 || p.first().pose == "flat") Column(verticalArrangement = Arrangement.spacedBy(1.dp), horizontalAlignment = Alignment.CenterHorizontally) { for (s in p) st.book(s.id)?.let { Box(Modifier.told(it.id)) { Lying(it, open) } } }
                        else st.book(p.first().id)?.let { Box(Modifier.told(it.id)) { Standing(it, p.first().pose, st, open) } }
                        // the grip moves the whole pile
                        if (tell != null && p.size > 1) Box(Modifier.align(Alignment.TopStart).offset((-8).dp, (-12).dp).told("pile:" + p.first().id).size(26.dp).clip(CircleShape).background(accent), Alignment.Center) { Icon(Ic.Move, 14, Color.White) }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(15.dp).dropShadow(RoundedCornerShape(0.dp), Shadow(9.dp, Color.Black.copy(alpha = 0.55f), offset = DpOffset(0.dp, 8.dp))).background(Brush.verticalGradient(w.front)).drawBehind { drawRect(w.top, size = Box2(size.width, 3.dp.toPx())); w.gold?.let { drawRect(it, Offset(0f, 5.dp.toPx()), Box2(size.width, 1.dp.toPx())) } })
        }
    }
}

/** A book on the shelf while it is edited: how it stands, its row, its details. */
@Composable private fun SpotSheet(id: String, close: () -> kotlin.Unit) { val at = ShelfEdit.find(id) ?: return; val pose = ShelfEdit.rows!![at.first][at.second].pose
    SheetPage(Library.state.book(id)?.title ?: "", close) { Group { for ((k, t, i) in listOf(Triple("spine", "وقوف عمودي (الكعب)", Ic.Shelf), Triple("face", "الغلاف للأمام", Ic.BookClosed), Triple("flat", "تكديس أفقي", Ic.Stack))) ActionRow(t, icon = i, checked = pose == k) { ShelfEdit.pose(id, k); close() }
        if (at.first > 0) ActionRow("انقله للصف السابق", icon = Ic.ChevronUp) { ShelfEdit.toRow(id, -1); close() }; ActionRow("انقله للصف التالي", icon = Ic.ChevronDown) { ShelfEdit.toRow(id, 1); close() }; ActionRow("تعديل الكتاب", "الصور والأبعاد والتفاصيل", Ic.Pencil, last = true) { close(); BookForms.edit(id) } } } }

@Composable private fun Standing(b: Book, pose: String, st: AppState, open: (Book) -> kotlin.Unit) {
    val (h, cw, _) = ShelfSize.dims(b); val H = (h * ShelfSize.K).dp; val face = pose == "face"
    Box(Modifier.press(label = b.title) { open(b) }) {
        if (face) Box(Modifier.size((cw * ShelfSize.K).dp, H).clip(RoundedCornerShape(3.dp))) { val own = (H * b.coverAspect.toFloat()); Cover(b, H, Modifier.graphicsLayer { scaleX = (cw * ShelfSize.K).dp / own }, 0.dp, marks = false) } else Spine(b, ShelfSize.width(b, "spine").dp, H, st.settings.spineUp)
        if (st.settings.show.bool("shelfBadge") && (b.format == Format.Audio || b.format == Format.Ebook)) Box(Modifier.align(Alignment.TopCenter).padding(top = 4.dp).size(16.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.6f)), Alignment.Center) { Icon(if (b.format == Format.Audio) Ic.Headphones else Ic.Tablet, 10, Color.White) }
    }
}

private val gilt = Color(232, 200, 120).copy(alpha = 0.75f)

/** A book standing: its spine's picture, or one drawn in its colour with its title, and its author when there is room. */
@Composable fun Spine(b: Book, w: Dp, h: Dp, up: Boolean) = Box(Modifier.size(w, h).clip(RoundedCornerShape(2.dp)).background(b.tint)) {
    val img = picture(b.spine); val c = b.tint
    if (img != null) { Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop); return@Box }
    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.2f).compositeOver(c), c, Color.Black.copy(alpha = 0.25f).compositeOver(c)))).drawBehind { val t = 1.dp.toPx(); for (y in listOf(10f, 13f)) { drawRect(gilt, Offset(0f, y.dp.toPx()), Box2(size.width, t)); drawRect(gilt, Offset(0f, size.height - y.dp.toPx() - t), Box2(size.width, t)) } })
    Box(Modifier.turned(if (up) -90f else 90f).size(h - 34.dp, maxOf(10.dp, w - 6.dp)), Alignment.Center) {
        val size = (w.value * 0.42f).coerceIn(9.5f, 14f) / L.scale; val title = display(size, Semi, Color.White); val by = body((w.value * 0.3f).coerceIn(7.5f, 10f) / L.scale, color = Color.White.copy(alpha = 0.8f))
        val tm = rememberTextMeasurer(); val long = with(androidx.compose.ui.platform.LocalDensity.current) { (h - 34.dp).toPx() }
        val tw = tm.measure(b.title, title, maxLines = 1, softWrap = false).size.width; val aw = tm.measure(b.author, by, maxLines = 1, softWrap = false).size.width
        if (b.author.isNotEmpty() && h > 160.dp && tw + aw + 16 < long) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Plain(b.title, title, lines = 1); Plain(b.author, by, lines = 1) }
        else {
            // the whole title on one line, smaller if it must be; on a thick spine two lines; only then cut short
            val k = long * 0.98f / maxOf(1, tw); val two = k < 0.7f && w >= 34.dp; val f = if (two) 0.78f else k.coerceIn(0.7f, 1f)
            BasicText(b.title, style = title.copy(fontSize = title.fontSize * f, textAlign = TextAlign.Center, lineHeight = title.fontSize * f * 1.15f), maxLines = if (two) 2 else 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
/** Laid out on its side and turned, in the middle of the spine. */
private fun Modifier.turned(deg: Float) = layout { m, c -> val p = m.measure(Constraints()); layout(c.maxWidth, c.maxHeight) { p.placeWithLayer((c.maxWidth - p.width) / 2, (c.maxHeight - p.height) / 2) { rotationZ = deg } } }

@Composable private fun Lying(b: Book, open: (Book) -> kotlin.Unit) {
    val (h, _, t) = ShelfSize.dims(b); val w = (h * ShelfSize.K).dp; val k = max(12.0, t * ShelfSize.K).dp; val c = b.tint; val img = picture(b.spine)
    Box(Modifier.press(label = b.title) { open(b) }.size(w, k).clip(RoundedCornerShape(2.dp)).background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.08f).compositeOver(c), Color.Black.copy(alpha = 0.12f).compositeOver(c)))), Alignment.Center) {
        if (img != null) Image(img, null, Modifier.requiredSize(k, w).graphicsLayer { rotationZ = 90f }, contentScale = ContentScale.Crop) else Plain(b.title, display((k.value * 0.55f).coerceIn(8f, 12f) / L.scale, Semi, Color.White), Modifier.padding(horizontal = 8.dp), 1, TextAlign.Center)
    }
}

/** «شكل الرف». */
@Composable fun ShelfLookSheet(close: () -> kotlin.Unit) = SheetPage("شكل الرف", close) {
    val s = Library.state.settings
    Seg(listOf("walnut" to "خشب داكن", "library" to "مكتبة كلاسيكية"), s.shelfTheme) { Library.set("shelfTheme" to it) }
    Group { ToggleRow("إضاءة LED تحت الرفوف", s.lights) { Library.set("lights" to it) }; ToggleRow("عنوان الكعب من أسفل لأعلى", s.spineUp) { Library.set("spineUp" to it) }; ToggleRow("شارة الصوتي والإلكتروني على الكعب", s.show.bool("shelfBadge"), last = true) { Library.set("show" to s.show.with("shelfBadge" to it)) } }
}

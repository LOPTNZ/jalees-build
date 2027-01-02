package jalees.library

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as Box2
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.data.*
import jalees.ui.*

private val limits = mapOf("h" to 10.0..40.0, "w" to 6.0..32.0, "t" to 0.3..12.0)
private fun r1(v: Double) = Math.round(v * 10) / 10.0
private fun cm(v: Double) = "%.1f".format(java.util.Locale.US, v)

/** The rules of a book's size (DimsSheet: setDim): what a change to one side does to the others while a picture's shape is kept. */
class BookSize(private val d: BookDraft) {
    val cover = d.b.coverRatio?.takeIf { it > 0 }; val spine = d.b.spineRatio?.takeIf { it > 0 }
    var h by mutableDoubleStateOf(21.0); var w by mutableDoubleStateOf(14.0); var t by mutableDoubleStateOf(2.0); var lockC by mutableStateOf(d.lockC ?: (cover != null)); var lockS by mutableStateOf(d.lockS ?: (spine != null))
    /** still the automatic size (nothing moved yet) */
    private var auto = true
    private fun plain() = ShelfSize.dims(Book(d.b.raw.with("dims" to null))).let { Triple(r1(it.first), r1(it.second), r1(it.third)) }
    private fun put(x: Triple<Double, Double, Double>) { h = x.first; w = x.second; t = x.third }
    init { val s = d.b.dims; if (d.openDims && s != null && listOf("h", "w", "t").all { s.num(it) > 0 }) { put(Triple(s.num("h"), s.num("w"), s.num("t"))); auto = false } else put(plain()); if (kc || ks) set("h", h, true) }
    private val kc get() = lockC && cover != null; private val ks get() = lockS && spine != null
    operator fun get(k: String) = when (k) { "h" -> h; "w" -> w; else -> t }
    fun set(k: String, to: Double, keep: Boolean = false) {
        fun fit(k: String, v: Double) = v.coerceIn(limits[k]!!)
        val v = fit(k, to); var nh = when { k == "h" -> v; k == "w" && kc -> v / cover!!; k == "t" && ks -> v / spine!!; else -> h }
        if (!keep) auto = false; nh = fit("h", nh); var nw = if (k == "w" && !kc) v else w; var nt = if (k == "t" && !ks) v else t
        if (kc) nw = fit("w", nh * cover!!); if (ks) nt = fit("t", nh * spine!!); put(Triple(r1(nh), r1(nw), r1(nt)))
    }
    fun lock(c: Boolean, v: Boolean) { if (c) lockC = v else lockS = v; if (v) set("h", h, true) }
    fun reset() { lockC = cover != null; lockS = spine != null; put(plain()); auto = true; if (kc || ks) set("h", h, true) }
    /** untouched, it stays automatic and follows the cover's shape */
    fun save() { val p = plain(); val same = auto && Math.abs(h - p.first) < 0.05 && Math.abs(w - p.second) < 0.05 && Math.abs(t - p.third) < 0.05
        d.openDims = !same; d.set("dims" to if (same) null else jobj("h" to h, "w" to w, "t" to t)); if (cover != null) d.lockC = lockC; if (spine != null) d.lockS = lockS }
}

/** «أبعاد الكتاب»: the book standing on a plank against a ruler; its round handles are pulled, or its sides typed. */
@Composable fun SizeSheet(d: BookDraft, close: () -> kotlin.Unit) {
    val s = remember { BookSize(d) }; val handles = Library.state.settings.raw.str("dimMode", "handles") == "handles"
    SheetPage("أبعاد الكتاب", close, action = "حفظ" to { s.save(); close(); Toasts.shared.say("تم حفظ الأبعاد") }) {
        Stage(d.b, s, handles)
        if (handles) Hint("اسحب النقاط: العلوية للارتفاع، والجانبية لسماكة الكعب أو عرض الغلاف.") else for ((k, n) in listOf("h" to "الارتفاع", "w" to "عرض الغلاف", "t" to "سماكة الكعب")) Column { Row { T(n, body(15), Modifier.weight(1f)); T(cm(s[k]) + " " + "سم".tr, body(13, color = L.ink2)) }; Slider(s[k], limits[k]!!, n) { s.set(k, r1(it)) } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { for ((k, n) in listOf("h" to "الارتفاع (سم)", "w" to "العرض (سم)", "t" to "السماكة (سم)")) Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) { T(n, body(11.5, Medium, L.ink2), lines = 1); Centimetres(s[k], n) { s.set(k, it) } } }
        if (s.cover != null) SwitchRow("حافظ على نسبة صورة الغلاف", s.lockC, "يمنع مطّ الغلاف") { s.lock(true, it) }
        if (s.spine != null) SwitchRow("حافظ على نسبة صورة الكعب", s.lockS, "يمنع مطّ الكعب") { s.lock(false, it) }
        JButton("رجوع للأبعاد الافتراضية", small = true) { s.reset() }
    }
}
@Composable private fun Centimetres(v: Double, label: String, set: (Double) -> kotlin.Unit) { var t by remember { mutableStateOf(cm(v)) }; LaunchedEffect(v) { if (t.toDoubleOrNull() != v) t = cm(v) }
    Field(t, { x -> t = x.map { if (it in '٠'..'٩') '0' + (it - '٠') else if (it == '٫' || it == ',') '.' else it }.filter { it.isDigit() || it == '.' }.joinToString("").take(5); t.toDoubleOrNull()?.let { if (it >= 0.3) set(it) } }, "", min = 44.dp, keys = KeyboardOptions(keyboardType = KeyboardType.Decimal), style = body(16).copy(textAlign = TextAlign.Center), label = label) }

private const val K = 5.2f; private const val SIDE = 22f; private const val BETWEEN = 16f; private const val PLANK = 16f; private const val TALL = 40 * K + PLANK + 48
@Composable private fun Stage(b: Book, s: BookSize, handles: Boolean) = CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    val measure = rememberTextMeasurer(); val small = body(9f / L.scale, color = Color.White.copy(alpha = 0.55f)); val accent = L.accent; var held by remember { mutableStateOf<String?>(null) }
    BoxWithConstraints(Modifier.fillMaxWidth().height(TALL.dp).clip(Corner.control).background(Brush.verticalGradient(listOf(hex("2e2119"), hex("211812")))).drawBehind {
        var x = 58.dp.toPx(); while (x < size.width) { drawRect(Color.Black.copy(alpha = 0.12f), Offset(x, 0f), Box2(2.dp.toPx(), size.height)); x += 60.dp.toPx() }
        for (c in 0..40 step 5) { val y = (TALL - PLANK - c * K).dp.toPx(); drawRect(Color.White.copy(alpha = 0.35f), Offset(6.dp.toPx(), y), Box2(8.dp.toPx(), 1.dp.toPx())); if (c % 10 == 0 && c > 0) measure.measure("$c", small).let { drawText(it, topLeft = Offset(18.dp.toPx(), y - it.size.height / 2)) } }
        drawRect(hex("9a6a43"), Offset(0f, (TALL - PLANK).dp.toPx()), Box2(size.width, 3.dp.toPx())); drawRect(Brush.verticalGradient(listOf(hex("6f482b"), hex("452b19")), (TALL - PLANK).dp.toPx(), size.height), Offset(0f, (TALL - PLANK + 3).dp.toPx()), Box2(size.width, PLANK.dp.toPx()))
    }.clearAndSetSemantics { contentDescription = "الارتفاع ${cm(s.h)}، العرض ${cm(s.w)}، السماكة ${cm(s.t)} سم".tr }.pointerInput(handles) {
        if (handles) awaitEachGesture {
            val p = awaitFirstDown(); val w = size.width / density; val at = p.position / density; val floor = TALL - PLANK; val tw = s.t.toFloat() * K; val hh = s.h.toFloat() * K; val ww = s.w.toFloat() * K
            val near = listOf("h" to Offset(w - SIDE - tw / 2, floor - hh), "t" to Offset(w - SIDE - tw, floor - hh / 2), "h" to Offset(w - SIDE - tw - BETWEEN - ww / 2, floor - hh), "w" to Offset(w - SIDE - tw - BETWEEN - ww, floor - hh / 2)).minBy { (it.second - at).getDistance() }
            if ((near.second - at).getDistance() > 30) return@awaitEachGesture
            held = near.first; host.tick(); p.consume()
            do { val e = awaitPointerEvent(); e.changes.forEach { it.consume() }; val q = e.changes[0].position / density; s.set(near.first, (when (near.first) { "h" -> floor - q.y; "t" -> w - SIDE - q.x; else -> w - SIDE - s.t.toFloat() * K - BETWEEN - q.x } / K).toDouble()) } while (e.changes.any { it.pressed })
            held = null
        }
    }) {
        val w = maxWidth; val tw = (s.t * K).dp; val hh = (s.h * K).dp; val ww = (s.w * K).dp; val floor = (TALL - PLANK).dp; val sx = w - SIDE.dp - tw; val cx = sx - BETWEEN.dp - ww
        Box(Modifier.offset(sx, floor - hh)) { Spine(b, tw, hh, false) }; Box(Modifier.offset(cx, floor - hh).size(ww, hh).clip(androidx.compose.foundation.shape.RoundedCornerShape(2.dp))) { CoverIn(b, ww, hh) }
        for ((x, str) in listOf(sx + tw / 2 to cm(s.t), cx + ww / 2 to "${cm(s.w)} × ${cm(s.h)}")) Box(Modifier.offset(x - 60.dp, floor - hh - 38.dp).width(120.dp), Alignment.Center) { Plain(str, body(11f / L.scale, color = Color.White.copy(alpha = 0.8f)), lines = 1) }
        if (handles) for ((k, x, y) in listOf(Triple("h", sx + tw / 2, floor - hh), Triple("t", sx, floor - hh / 2), Triple("h", cx + ww / 2, floor - hh), Triple("w", cx, floor - hh / 2))) { val r = if (held == k) 31.dp else 26.dp; Box(Modifier.offset(x - r / 2, y - r / 2).size(r).clip(Corner.pill).background(Color.White).padding(3.dp).clip(Corner.pill).background(accent)) }
    }
}

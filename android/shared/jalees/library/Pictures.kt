package jalees.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import jalees.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.hypot

/** His own pictures: chosen or taken, cropped, and a cover's colour (ImageTools.swift, FacePicture.swift). */
object Pictures {
    /** The cover's average colour as [h, s, l], kept away from grey, black and white so a page can wear it. */
    fun average(bytes: ByteArray): List<Double>? {
        val p = host.decode(bytes, 24) ?: return null; val a = IntArray(p.width * p.height).also { p.readPixels(it) }; val n = a.size * 255.0
        val r = a.sumOf { (it shr 16) and 255 } / n; val g = a.sumOf { (it shr 8) and 255 } / n; val b = a.sumOf { it and 255 } / n
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val l = (mx + mn) / 2; val d = mx - mn; var h = 0.0; var s = 0.0
        if (d > 0) { s = if (l > 0.5) d / (2 - mx - mn) else d / (mx + mn); h = when (mx) { r -> (g - b) / d + (if (g < b) 6 else 0); g -> (b - r) / d + 2; else -> (r - g) / d + 4 } / 6 }
        return listOf(Math.round(h * 360).toDouble(), Math.round(s * 100).toDouble().coerceIn(18.0, 60.0), Math.round(l * 100).toDouble().coerceIn(18.0, 38.0))
    }

    /** chosen or taken, then its crop, then [got] with what he kept of it */
    fun ask(kind: String, web: (() -> Unit)? = null, got: (ByteArray) -> Unit) = Over.sheet { c -> Source(kind, web, c) { d -> crop(d, kind, got) } }
    fun crop(d: ByteArray, kind: String, got: (ByteArray) -> Unit) = Over.page { c -> if (kind == "photo") FaceCrop(d, c, got) else CropPage(d, kind, c, got) }
}

@Composable private fun Source(kind: String, web: (() -> Unit)?, close: () -> Unit, got: (ByteArray) -> Unit) = SheetPage(when (kind) { "spine" -> "صورة الكعب"; "photo" -> "صورة الشخصية"; "cover" -> "صورة الغلاف"; else -> "صورة" }, close) {
    JButton("من صورك", Modifier.fillMaxWidth(), primary = true, icon = Ic.Photo) { host.pickPicture(false) { got(it) }; close() }
    JButton("بالكاميرا", Modifier.fillMaxWidth(), icon = Ic.Camera) { host.pickPicture(true) { got(it) }; close() }
    web?.let { w -> JButton("من النت", Modifier.fillMaxWidth(), icon = Ic.Globe) { close(); w() } }
}

/** A dark page over everything: close, its name, the picture, and what is done with it under it. */
@Composable private fun Dark(title: String, close: () -> Unit, under: @Composable ColumnScope.() -> Unit, picture: @Composable BoxScope.() -> Unit) = Column(Modifier.fillMaxSize().background(Color.Black).padding(top = LocalInsets.current.top, bottom = LocalInsets.current.bottom + 10.dp)) {
    Box(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp)) { Box(Modifier.align(Alignment.CenterStart).press(label = "إلغاء", run = close).size(44.dp), Alignment.Center) { Icon(Ic.Close, 20, Color.White) }; T(title, display(19, color = Color.White), Modifier.align(Alignment.Center), 1) }
    // the picture moves by its real sides, whatever the language
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Box(Modifier.weight(1f).fillMaxWidth().clipToBounds(), content = picture) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp), Arrangement.spacedBy(12.dp), content = under)
}

/** «قص الغلاف»: a frame with four handles over the picture; two fingers zoom it, one moves it. */
@Composable fun CropPage(d: ByteArray, kind: String, close: () -> Unit, got: (ByteArray) -> Unit) {
    val (pw, ph) = remember(d) { host.size(d) ?: (1 to 1) }; val img = remember(d) { host.decode(d, 1600) }; val whole = pw.toFloat() / ph
    val shapes = remember(d) { when (kind) { "spine" -> listOf("حر" to null, "1:6" to 1f / 6, "1:8" to 1f / 8, "1:10" to 0.1f, "الأصلية" to whole); "ocr" -> listOf("حر" to null, "الصورة كاملة" to whole, "سطر" to whole / 0.07f, "فقرة" to whole / 0.3f); else -> listOf("حر" to null, "الأصلية" to whole, "2:3" to 2f / 3, "3:4" to 0.75f, "1:1" to 1f) } }
    var shape by remember { mutableIntStateOf(0) }; var area by remember { mutableStateOf(IntSize.Zero) }; var frame by remember { mutableStateOf(Rect.Zero) }; var zoom by remember { mutableFloatStateOf(1f) }; var at by remember { mutableStateOf(Offset.Zero) }
    val l = L; val dp = LocalDensity.current.density; val aspect = shapes[shape].second
    fun fit(): Rect { val k = minOf(area.width.toFloat() / pw, area.height.toFloat() / ph) * 0.92f; val w = pw * k; val h = ph * k; return Rect(Offset((area.width - w) / 2, (area.height - h) / 2), androidx.compose.ui.geometry.Size(w, h)) }
    fun shown(): Rect { val f = fit(); val c = f.center + at; return Rect(c.x - f.width * zoom / 2, c.y - f.height * zoom / 2, c.x + f.width * zoom / 2, c.y + f.height * zoom / 2) }
    fun choose(i: Int) { shape = i; val a = shapes[i].second ?: return; val h = frame.width / a
        frame = if (h <= frame.height) Rect(frame.left, frame.center.y - h / 2, frame.right, frame.center.y + h / 2) else (frame.height * a).let { Rect(frame.center.x - it / 2, frame.top, frame.center.x + it / 2, frame.bottom) } }
    /** a corner moved by a finger; a chosen shape keeps its shape */
    fun pull(c: Int, by: Offset, from: Rect) {
        var left = from.left; var top = from.top; var right = from.right; var bottom = from.bottom
        if (c == 0 || c == 2) left += by.x else right += by.x; if (c < 2) top += by.y else bottom += by.y
        aspect?.let { a -> val h = (right - left) / a; if (c < 2) top = bottom - h else bottom = top + h }
        if (right - left >= 30 * dp && bottom - top >= 30 * dp && left >= 0 && top >= 0 && right <= area.width && bottom <= area.height) frame = Rect(left, top, right, bottom)
    }
    fun finish() {
        val s = shown(); val k = pw / s.width; val x0 = ((frame.left - s.left) * k).coerceIn(0f, pw.toFloat()); val y0 = ((frame.top - s.top) * k).coerceIn(0f, ph.toFloat()); val x1 = ((frame.right - s.left) * k).coerceIn(0f, pw.toFloat()); val y1 = ((frame.bottom - s.top) * k).coerceIn(0f, ph.toFloat())
        val most = when (kind) { "spine" -> 1300; "ocr" -> 2200; else -> 1100 }
        val out = if (x1 - x0 > 4 && y1 - y0 > 4) host.cut(d, x0.toDouble(), y0.toDouble(), (x1 - x0).toDouble(), (y1 - y0).toDouble(), most) else null
        got(out ?: d); close()
    }
    Dark(when (kind) { "spine" -> "قص الكعب"; "ocr" -> "حدد النص"; else -> "قص الغلاف" }, close, {
        Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { shapes.forEachIndexed { i, (n, _) -> Box(Modifier.press { choose(i) }.clip(Corner.pill).background(if (i == shape) Color.White else Color.White.copy(alpha = 0.15f)).height(36.dp).padding(horizontal = 14.dp), Alignment.Center) { T(n, body(14, if (i == shape) Semi else Regular, if (i == shape) Color.Black else Color.White), lines = 1) } } }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { JButton("بدون قص") { got(d); close() }; JButton("تم", Modifier.weight(1f), primary = true, icon = Ic.Check) { finish() } }
    }) {
        Canvas(Modifier.fillMaxSize().onSizeChanged { area = it; if (frame == Rect.Zero && it.width > 0) frame = fit().let { f -> f.deflate(f.width * 0.04f, f.height * 0.04f) } }.pointerInput(Unit) {
            awaitEachGesture {
                val p = awaitFirstDown().position; val near = (0..3).minBy { (corner(frame, it) - p).getDistance() }.takeIf { (corner(frame, it) - p).getDistance() < 30 * dp }; val from = frame; var sum = Offset.Zero
                do { val e = awaitPointerEvent(); if (near != null && e.changes.size == 1) { sum += e.calculatePan(); pull(near, sum, from) } else { zoom = (zoom * e.calculateZoom()).coerceIn(1f, 10f); at += e.calculatePan() }; e.changes.forEach { if (it.positionChanged()) it.consume() } } while (e.changes.any { it.pressed })
            }
        }) {
            val s = shown(); if (area.width == 0) return@Canvas
            img?.let { drawImage(it, dstOffset = IntOffset(s.left.toInt(), s.top.toInt()), dstSize = IntSize(s.width.toInt(), s.height.toInt()), filterQuality = FilterQuality.Medium) }
            drawPath(Path().apply { fillType = PathFillType.EvenOdd; addRect(Rect(Offset.Zero, size)); addRect(frame) }, Color.Black.copy(alpha = 0.55f))
            drawRect(Color.White, frame.topLeft, frame.size, style = Stroke(1.5f * dp)); for (c in 0..3) drawCircle(l.accent, 11 * dp, corner(frame, c))
        }
    }
}
private fun Rect.deflate(x: Float, y: Float) = Rect(left + x, top + y, right - x, bottom - y)
private fun corner(f: Rect, c: Int) = when (c) { 0 -> f.topLeft; 1 -> f.topRight; 2 -> f.bottomLeft; else -> f.bottomRight }

/** «حدد مكان الوجه»: the circle stays and the picture moves under it; let go and it settles so the circle is always full. */
@Composable fun FaceCrop(d: ByteArray, close: () -> Unit, got: (ByteArray) -> Unit) {
    val (pw, ph) = remember(d) { host.size(d) ?: (1 to 1) }; val img = remember(d) { host.decode(d, 1600) }; val dp = LocalDensity.current.density; val scope = rememberCoroutineScope()
    var area by remember { mutableStateOf(IntSize.Zero) }; val zoom = remember { Animatable(1f) }; val sx = remember { Animatable(0f) }; val sy = remember { Animatable(0f) }
    fun hole() = minOf(area.width - 48 * dp, area.height - 40 * dp, 420 * dp).coerceAtLeast(80 * dp)
    /** points for one of the picture's, when its shorter side just fills the circle */
    fun base() = hole() / minOf(pw, ph)
    fun settle() { val z = zoom.value.coerceIn(1f, 8f); val k = z / zoom.value; val s = base() * z; val mx = maxOf(0f, (pw * s - hole()) / 2); val my = maxOf(0f, (ph * s - hole()) / 2); val how = spring<Float>(0.86f, 380f)
        fun go(a: Animatable<Float, AnimationVector1D>, to: Float) { scope.launch { a.animateTo(to, how) } }; go(zoom, z); go(sx, (sx.value * k).coerceIn(-mx, mx)); go(sy, (sy.value * k).coerceIn(-my, my)) }
    // a face the phone can find is already in the circle when the page opens (a drawn one may not be found: it opens centred)
    LaunchedEffect(d, area.width > 0) { if (area.width > 0) host.face(d)?.let { f -> val z = (hole() / (maxOf(f.width, f.height) * 2.2f) / base()).coerceIn(1f, 8f); val s = base() * z; zoom.snapTo(z); sx.snapTo((pw / 2f - f.center.x) * s); sy.snapTo((ph / 2f - f.center.y) * s); settle() } }
    fun finish() { val s = base() * zoom.value; val side = hole() / s; val x = (pw / 2f - sx.value / s - side / 2).coerceIn(0f, maxOf(0f, pw - side)); val y = (ph / 2f - sy.value / s - side / 2).coerceIn(0f, maxOf(0f, ph - side)); got(host.cut(d, x.toDouble(), y.toDouble(), minOf(side, pw.toFloat()).toDouble(), minOf(side, ph.toFloat()).toDouble(), 520) ?: d); close() }
    Dark("حدد مكان الوجه", close, { T("حرّك الصورة بإصبعك وكبّرها بإصبعين، حتى يصير الوجه داخل الدائرة", body(13, color = Color.White.copy(alpha = 0.7f)), Modifier.fillMaxWidth(), align = TextAlign.Center); JButton("تم", Modifier.fillMaxWidth(), primary = true, icon = Ic.Check) { finish() } }) {
        Canvas(Modifier.fillMaxSize().onSizeChanged { area = it }.pointerInput(Unit) {
            awaitEachGesture { awaitFirstDown(); do { val e = awaitPointerEvent(); val z = (zoom.value * e.calculateZoom()).coerceIn(0.75f, 8f); val k = z / zoom.value; val p = e.calculatePan(); scope.launch { zoom.snapTo(z); sx.snapTo(sx.value * k + p.x); sy.snapTo(sy.value * k + p.y) }; e.changes.forEach { if (it.positionChanged()) it.consume() } } while (e.changes.any { it.pressed }); settle() }
        }) {
            if (area.width == 0) return@Canvas; val s = base() * zoom.value; val w = pw * s; val h = ph * s
            img?.let { drawImage(it, dstOffset = IntOffset((center.x + sx.value - w / 2).toInt(), (center.y + sy.value - h / 2).toInt()), dstSize = IntSize(w.toInt(), h.toInt()), filterQuality = FilterQuality.Medium) }
            val c = Rect(center, hole() / 2); drawPath(Path().apply { fillType = PathFillType.EvenOdd; addRect(Rect(Offset.Zero, size)); addOval(c) }, Color.Black.copy(alpha = 0.62f)); drawOval(Color.White.copy(alpha = 0.9f), c.topLeft, c.size, style = Stroke(1.5f * dp))
        }
    }
}

/** A picture from the web, kept while the app is open. */
@Composable fun WebPicture(url: String, m: Modifier = Modifier, fill: Boolean = true, none: @Composable () -> Unit = {}) {
    val p by produceState(Images.get("web:$url"), url) { if (value == null && url.isNotEmpty()) value = Images.web(url) }
    Box(m.background(L.surface2), Alignment.Center) { p?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = if (fill) ContentScale.Crop else ContentScale.Fit) } ?: none() }
}

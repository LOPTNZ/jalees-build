package jalees.notes

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.*
import jalees.base.*
import jalees.data.Library
import jalees.ui.*
import kotlin.math.*

// The real notebook's make: its cover, its paper, and a sheet of it turning. All of it drawn, in Jalees's own colours and ornaments.

/** how it is made, as he chose (kept with the settings, and so in the backup) */
@Stable object Real {
    private val raw get() = Library.state.settings.raw.obj("nb")
    private fun set(k: String, v: Any) = Library.set("nb" to raw.let { it + (k to v) })
    /** list (as it was), cover (what it holds is on its cover), index (on its first page), tabs (dividers on its edge) */
    var style: String get() = raw.str("style", "list"); set(v) = set("style", v)
    /** (2027-01-02, his word) the real notebook is asked for in the settings; off, it keeps its shape and make for the next time */
    val on get() = style != "list"
    fun turn(want: Boolean) { if (want == on) return; if (want) style = raw.str("last", "cover") else Library.set("nb" to raw.let { it + ("last" to style) + ("style" to "list") }) }
    var cover: String get() = raw.str("cover", "app"); set(v) = set("cover", v)
    /** star (a lattice of eight-pointed stars), frame, plain */
    var ornament: String get() = raw.str("ornament", "star"); set(v) = set("ornament", v)
    /** plain, lines, dots */
    var paper: String get() = raw.str("paper", "plain"); set(v) = set("paper", v)
    /** auto (as the app is, light or dark), cream, white, night */
    var tone: String get() = raw.str("tone", "auto"); set(v) = set("tone", v)
    var band: Boolean get() = raw.bool("band", true); set(v) = set("band", v)
    /** calm, normal, quick */
    var pace: String get() = raw.str("pace", "normal"); set(v) = set("pace", v)
    val slow get() = when (pace) { "calm" -> 1.4f; "quick" -> 0.62f; else -> 1f }
}

/** a cover's cloth ([a] where the light falls, [b] away from it), its gilding, the words on it */
class Binding(val key: String, val name: String, val a: Color, val b: Color, val foil: Color, val foil2: Color, val ink: Color, val band: Color) {
    val gilt get() = Brush.linearGradient(listOf(foil, foil2, foil, foil2)); val ribbon get() = if (key == "cream") Color(0xFF1D564C) else Color(0xFFD98B1C)
    companion object { private val gold = Color(0xFFF6D595); private val gold2 = Color(0xFFD9A24C); private val ivory = Color(0xFFF8F0E0); private fun c(v: Long) = Color(0xFF000000 or v)
        val all = listOf(Binding("emerald", "زمردي", c(0x276C5F), c(0x0E362F), gold, gold2, ivory, c(0x0A2A25)), Binding("indigo", "نيلي", c(0x3F50AD), c(0x19225A), gold, gold2, ivory, c(0x121844)), Binding("plum", "برقوقي", c(0x8A3A6A), c(0x3F1434), gold, gold2, ivory, c(0x2C0D24)), Binding("amber", "كهرماني", c(0xA9671C), c(0x532E09), c(0xFFE6B8), c(0xF0BC6A), ivory, c(0x3B2006)), Binding("night", "ليلي", c(0x33434E), c(0x10171C), gold, gold2, ivory, c(0x0A0F12)), Binding("cream", "كريمي", c(0xF3E9D3), c(0xD9C9A5), c(0xA9712A), c(0x7C4E18), c(0x3D2E19), c(0x1D564C)))
        fun of(k: String) = all.firstOrNull { it.key == k } ?: when (Library.state.settings.accent) { "indigo" -> all[1]; "plum" -> all[2]; "amber" -> all[3]; else -> all[0] } } }

/** the paper's colours, with what is written on it */
@Composable fun paperLook(): Look { val l = L; val s = Library.state.settings; val t = Real.tone; val dark = if (t == "auto") l.dark else t == "night"; val o = remember(s, dark) { Look.of(s.edit("theme" to if (dark) "dark" else "light"), dark) }; fun c(v: Long): Color { return Color(0xFF000000 or v) }
    return remember(o, t) { if (dark) o.copy(bg = c(0x18231F), surface = c(0x1F2C28), surface2 = c(0x293833), line = c(0x34463F)) else if (t == "white") o.copy(bg = c(0xFDFDFB), surface = c(0xFFFFFF), surface2 = c(0xEEF1EE), line = c(0xDADFDB)) else o.copy(bg = c(0xFBF6EA), surface = c(0xFFFDF6), surface2 = c(0xF1E9D6), line = c(0xE2D7BE), ink = c(0x23281F), ink2 = c(0x655F4D)) } }

/** the cloth's weave, a small square repeated */
private val weave by lazy { val n = 48; val r = java.util.Random(7); host.bitmap(IntArray(n * n) { i -> val x = i % n; val y = i / n; (((if ((x / 2 + y / 2) % 2 == 0) 11 else 0) + r.nextInt(9) + (if (y % 4 == 0) 5 else 0)) shl 24) }, n, n) }

/** one tile of eight-pointed stars, joined by small crosses */
private fun lattice(w: Float, h: Float, a: Float) = Path().apply { val r = a * 0.36f; val q = r * 0.7654f / 1.0824f; var y = a / 2; var row = 0
    while (y < h + a) { var x = a / 2; while (x < w + a) { for (i in 0 until 16) { val g = i * PI.toFloat() / 8 - PI.toFloat() / 2; val d = if (i % 2 == 0) r else q; val px = x + d * cos(g); val py = y + d * sin(g); if (i == 0) moveTo(px, py) else lineTo(px, py) }; close()
        // to the next star, at the right and below
        moveTo(x + r, y); lineTo(x + a - r, y); moveTo(x, y + r); lineTo(x, y + a - r); val m = a / 2; val s = a * 0.11f; moveTo(x + m - s, y + m); lineTo(x + m, y + m - s); lineTo(x + m + s, y + m); lineTo(x + m, y + m + s); close()
        for ((ex, ey) in listOf(1 to 1, 1 to -1, -1 to 1, -1 to -1)) { val k = r * 0.7071f; moveTo(x + ex * k, y + ey * k); lineTo(x + ex * (m - s * 0.5f), y + ey * (m - s * 0.5f)) }; x += a }; y += a; row++ } }
private fun star(c: Offset, r: Float) = Path().apply { for (i in 0 until 16) { val g = i * PI.toFloat() / 8 - PI.toFloat() / 2; val d = if (i % 2 == 0) r else r * 0.7071f; val p = Offset(c.x + d * cos(g), c.y + d * sin(g)); if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }; close() }

/** The cover, lying shut: [rtl] its spine at the right. [u]: how many pixels a dp of the full-size notebook is here (a small one is the same notebook, smaller). */
fun DrawScope.cover(b: Binding, ornament: String, rtl: Boolean, u: Float, title: Float = 0.30f) { val w = size.width; val h = size.height; val spine = 24 * u; val near = CornerRadius(5 * u); val far = CornerRadius(15 * u)
    fun x(v: Float): Float { return if (rtl) w - v else v }; fun rect(l: Float, t: Float, r: Float, d: Float): Rect { return Rect(min(x(l), x(r)), t, max(x(l), x(r)), d) }
    val board = Path().apply { addRoundRect(if (rtl) RoundRect(Rect(0f, 0f, w, h), far, near, near, far) else RoundRect(Rect(0f, 0f, w, h), near, far, far, near)) }
    clipPath(board) { drawRect(Brush.linearGradient(listOf(b.a, b.b), Offset(x(w * 0.85f), 0f), Offset(x(w * 0.1f), h))); drawRect(ShaderBrush(ImageShader(weave, TileMode.Repeated, TileMode.Repeated)))
        // light from above, over the free corner
        drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.17f), Color.Transparent), Offset(x(w * 0.8f), h * 0.04f), w * 0.95f))
        val inner = rect(spine + 11 * u, 13 * u, w - 13 * u, h - 13 * u)
        if (ornament == "star") { clipRect(inner.left, inner.top, inner.right, inner.bottom) { val a = inner.width / (inner.width / (46 * u)).roundToInt().coerceAtLeast(3); translate(inner.left, inner.top) { drawPath(lattice(inner.width, inner.height, a), b.foil.copy(alpha = if (b.key == "cream") 0.26f else 0.17f), style = Stroke(0.9f * u)) } }
            // the middle is left calm for what is written on it
            drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.10f to b.b.copy(alpha = 0.0f), 0.24f to mixed(b, 0.62f), 0.9f to mixed(b, 0.72f), 1f to Color.Transparent), inner.topLeft, inner.size) }
        if (ornament != "plain") { drawRect(b.gilt, inner.topLeft, inner.size, 0.85f, Stroke(1.3f * u)); val g = 4.5f * u; drawRect(b.gilt, inner.topLeft + Offset(g, g), Size(inner.width - 2 * g, inner.height - 2 * g), 0.45f, Stroke(0.7f * u)); for (c in listOf(inner.topLeft, inner.topRight, inner.bottomLeft, inner.bottomRight)) { drawCircle(mixed(b, 1f), 7.5f * u, c); drawPath(star(c, 6.5f * u), b.gilt, 0.95f) } }
        // the spine: turned in, with the groove the cover opens on
        drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.34f), Color.Black.copy(alpha = 0.05f), Color.White.copy(alpha = 0.06f), Color.Black.copy(alpha = 0.13f)), x(0f), x(spine)), rect(0f, 0f, spine, h).topLeft, Size(spine, h)); val gr = rect(spine, 0f, spine + 1.6f * u, h); drawRect(Color.Black.copy(alpha = 0.38f), gr.topLeft, gr.size); val lt = rect(spine + 1.6f * u, 0f, spine + 2.8f * u, h); drawRect(Color.White.copy(alpha = 0.13f), lt.topLeft, lt.size)
        drawPath(board, Color.White.copy(alpha = 0.16f), style = Stroke(1.2f * u)) }
}
private fun mixed(b: Binding, a: Float) = lerp(b.a, b.b, 0.52f).copy(alpha = a)
/** behind the cover: the board under it and the edges of its pages, as thick as what it holds; the ribbon hangs out of it */
fun DrawScope.block(b: Binding, paper: Look, rtl: Boolean, u: Float, r: Rect, ribbon: Boolean, fade: Float = 1f) { val s = if (rtl) -1 else 1; val far = CornerRadius(15 * u); val near = CornerRadius(5 * u); fun sheet(d: Float): Path { val q = Rect(r.left + min(0f, s * d), r.top + 5 * u, r.right + max(0f, s * d), r.bottom + d); return Path().apply { addRoundRect(if (rtl) RoundRect(q, far, near, near, far) else RoundRect(q, near, far, far, near)) } }
    if (ribbon) { val x = if (rtl) r.right - r.width * 0.24f else r.left + r.width * 0.24f; val w = 13 * u; val y = r.bottom + 30 * u; drawPath(Path().apply { moveTo(x, r.bottom - 10 * u); lineTo(x + w, r.bottom - 10 * u); lineTo(x + w, y); lineTo(x + w / 2, y - 8 * u); lineTo(x, y); close() }, Brush.verticalGradient(listOf(lerp(b.ribbon, Color.Black, 0.35f), b.ribbon), r.bottom, y), fade) }
    drawPath(sheet(9.5f * u), lerp(b.b, Color.Black, 0.25f), fade); for (i in 7 downTo 1) drawPath(sheet(i * 1.15f * u), lerp(paper.bg, Color.Black, if (i % 2 == 0) 0.22f else 0.07f), fade) }
/** the elastic band over the cover, near its free edge; [away]: 0 on, 1 taken off */
fun DrawScope.elastic(b: Binding, rtl: Boolean, u: Float, away: Float) { if (away >= 1) return; val w = 8 * u; val at = size.width - 27 * u + away * 60 * u; val x = if (rtl) size.width - at - w else at; val a = 1 - away; drawRect(Color.Black.copy(alpha = 0.26f * a), Offset(x + 2 * u, 0f), Size(w, size.height)); drawRect(Brush.horizontalGradient(listOf(lerp(b.band, Color.White, 0.16f), b.band, lerp(b.band, Color.Black, 0.3f)), x, x + w), Offset(x, -3 * u), Size(w, size.height + 6 * u), a) }

/** what is printed on the paper itself: lines or dots, and the shade towards the spine */
fun DrawScope.print(l: Look, paper: String, rtl: Boolean, u: Float, top: Float = 0f) { val c = l.line.copy(alpha = if (l.dark) 0.55f else 0.75f); val g = 30 * u; if (paper == "lines") { var y = top + g; while (y < size.height) { drawLine(c, Offset(0f, y), Offset(size.width, y), u); y += g } } else if (paper == "dots") { var y = top + g; while (y < size.height) { var x = g / 2; while (x < size.width) { drawCircle(c.copy(alpha = 1f), 1.15f * u, Offset(x, y)); x += g }; y += g } }; gutter(rtl, u, 1f) }
fun DrawScope.gutter(rtl: Boolean, u: Float, a: Float) { val w = 34 * u; val x0 = if (rtl) size.width else 0f; val x1 = if (rtl) size.width - w else w; drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.20f * a), Color.Black.copy(alpha = 0.05f * a), Color.Transparent), x0, x1), Offset(min(x0, x1), 0f), Size(w, size.height)) }

/** A sheet held at the spine: where each strip of it is, from the spine (0) to its free edge (1), and how far it has turned. [t]: 0 lying on the notebook, 1 turned over; its free edge goes first, so it bends. */
class Bend(val t: Float, val n: Int = 36) { val x = FloatArray(n + 1); val z = FloatArray(n + 1); val turn = FloatArray(n)
    init { for (i in 0 until n) { val s = (i + 0.5f) / n; val v = (1.6f * t - 0.6f * (1 - s)).coerceIn(0f, 1f); val a = PI.toFloat() * v * v * (3 - 2 * v); turn[i] = a; x[i + 1] = x[i] + cos(a) / n; z[i + 1] = z[i] + sin(a) / n } } }

/** It is drawn over [page] (its spine at [page]'s right when [rtl]); [front]: what is on its face, or only paper. */
fun DrawScope.sheet(b: Bend, page: Rect, rtl: Boolean, l: Look, paper: String, u: Float, front: ImageBitmap?) { if (b.t >= 1f && page.left <= 0 && page.right >= size.width) return; val far = 3.3f; val cx = page.center.x; val cy = page.top + page.height * 0.5f; val dir = if (rtl) -1 else 1; val spine = if (rtl) page.right else page.left; val w = page.width
    fun k(i: Int): Float { return far / (far - b.z[i]) }; fun px(i: Int): Float { return cx + (spine + dir * b.x[i] * w - cx) * k(i) }; fun py(y: Float, i: Int): Float { return cy + (y - cy) * k(i) }; val lift = sin(PI.toFloat() * b.t)
    // the shade it throws on what lies under it, past its free edge
    val edge = px(b.n); val sw = 90 * u * lift + 1; drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.26f * lift), Color.Transparent), edge, edge + dir * sw), Offset(min(edge, edge + dir * sw), page.top), Size(sw, page.height))
    // its face and its back are each one piece, so nothing shows between the strips it is bent from
    var i = 0; while (i < b.n) { val seen = cos(b.turn[i]) >= 0; var j = i; while (j < b.n && (cos(b.turn[j]) >= 0) == seen) j++; val x0 = px(i); val x1 = px(j)
        if (abs(x1 - x0) > 0.05f) { val q = Path().apply { moveTo(x0, py(page.top, i)); for (m in i + 1..j) lineTo(px(m), py(page.top, m)); for (m in j downTo i) lineTo(px(m), py(page.bottom, m)); close() }; drawPath(q, l.bg)
            if (front != null && seen) clipPath(q) { val one = front.width.toFloat() / b.n; for (m in i until j) { val lx = min(px(m), px(m + 1)); val rx = max(px(m), px(m + 1)); if (rx - lx < 0.02f) continue; val kk = (k(m) + k(m + 1)) / 2; val sx = (if (rtl) front.width - one * (m + 1) else one * m).toInt().coerceIn(0, front.width - 1); val sw1 = ceil(one).toInt().coerceIn(1, front.width - sx); drawImage(front, IntOffset(sx, 0), IntSize(sw1, front.height), IntOffset(floor(lx).toInt(), (cy + (page.top - cy) * kk).roundToInt()), IntSize((ceil(rx) - floor(lx)).toInt() + 1, (page.height * kk).roundToInt() + 1), filterQuality = FilterQuality.Medium) } }
            // turned from the light it darkens; bent towards it, it shines a little
            val w1 = x1 - x0; val stops = (i until j).map { m -> val a = b.turn[m]; val dark = if (seen) (if (l.dark) 0.30f else 0.21f) * sin(a) else 0.05f + 0.13f * sin(a); val shine = if (seen && a < 0.95f) (if (l.dark) 0.10f else 0.05f) * sin(a * 3.3f).coerceAtLeast(0f) else 0f; (((px(m) + px(m + 1)) / 2 - x0) / w1).coerceIn(0f, 1f) to if (shine > dark * 0.5f) Color.White.copy(alpha = shine) else Color.Black.copy(alpha = dark) }; if (stops.size > 1) drawPath(q, Brush.horizontalGradient(*stops.toTypedArray(), startX = x0, endX = x1)) else drawPath(q, stops[0].second) }; i = j }
    if (front == null && paper != "plain") { var y = page.top + 60 * u; while (y < page.bottom) { val p = Path().apply { for (i in 0..b.n) { val a = px(i); val c = py(y, i); if (i == 0) moveTo(a, c) else lineTo(a, c) } }; drawPath(p, l.line.copy(alpha = 0.6f), style = if (paper == "lines") Stroke(u) else Stroke(1.6f * u, pathEffect = PathEffect.dashPathEffect(floatArrayOf(1.6f * u, 28 * u)))); y += 30 * u } } }

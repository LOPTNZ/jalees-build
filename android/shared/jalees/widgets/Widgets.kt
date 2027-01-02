package jalees.widgets

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import jalees.base.*
import jalees.data.*
import jalees.goals.*
import jalees.library.tint
import jalees.novels.Db
import jalees.settings.Lock
import jalees.ui.*

// What sits on the phone's home screen (WirdWidget.swift, WidgetFeed.swift): the book read last with today's goal, the novels with chapters waiting, a quote of his each day. Drawn by Jalees itself, in its own fonts, into a picture of the widget's size. With the lock on they say only that it is locked.

enum class Widget(val key: String) { Book("book"), Novels("novels"), Quote("quote") }
class Waiting(val book: String, val title: String, val unread: Int, val fresh: Int, val last: String)

object WidgetFeed {
    private fun fresh(novel: Int) = Db.count("SELECT COUNT(*) FROM chapters WHERE novel=? AND read=0 AND found IS NOT NULL AND found>?", novel, Db.get("updates.seen")?.toDoubleOrNull() ?: 0.0)
    fun book(): Book? = Library.state.let { st -> st.book(st.lastBookId()) }
    fun fresh(b: Book) = b.novel?.takeIf { !it.isEpub && Db.open }?.let { fresh(it.novelID) } ?: 0
    /** the ones that got chapters last, first; only novels of his library */
    fun novels(): List<Waiting> = if (!Db.open) emptyList() else Db.query("SELECT n.id, n.title, n.book, MAX(COALESCE(c.found, 0)) AS last, SUM(CASE WHEN c.read=0 THEN 1 ELSE 0 END) AS unread FROM novels n JOIN chapters c ON c.novel=n.id WHERE n.source NOT IN ('sample','epub','archive') AND n.book IS NOT NULL AND n.book != '' GROUP BY n.id HAVING unread > 0 ORDER BY last DESC, n.opened DESC LIMIT 12").filter { Library.state.book(it.str("book")) != null }.take(5).map { r -> Waiting(r.str("book"), r.str("title"), r.int("unread"), fresh(r.int("id")), Db.one("SELECT num FROM chapters WHERE novel=? ORDER BY idx DESC LIMIT 1", r.int("id"))?.str("num") ?: "") }
    /** short ones, the favourites first, then the newest; one stays the whole day, whatever is saved meanwhile */
    fun quote(): Pair<Book, Note>? { val l = Library.state.books.flatMap { b -> b.items(NoteKind.Quote).filter { it.text.isNotBlank() && it.text.length <= 240 }.map { b to it } }.sortedWith(compareByDescending<Pair<Book, Note>> { it.second.raw.bool("fav") }.thenByDescending { it.second.at }).take(60); if (l.isEmpty()) return null; val day = Words.dkey(now()); val kept = (Db.get("widget.quote") ?: "").split("|"); if (kept.size == 2 && kept[0] == day) l.firstOrNull { it.second.id == kept[1] }?.let { return it }; val q = l[(java.time.LocalDate.now().toEpochDay() % l.size).toInt()]; Db.set("widget.quote", "$day|${q.second.id}"); return q }
    /** what a press on it opens, and what it says to one who can't see it */
    fun link(w: Widget) = when (w) { Widget.Book -> book()?.let { "wird://open?book=${it.id}" } ?: "wird://open"; Widget.Novels -> "wird://open?tab=updates"; Widget.Quote -> quote()?.let { (b, q) -> "wird://open?quote=${b.id}:${q.id}" } ?: "wird://open?tab=notebook" }
    fun said(w: Widget): String = if (Lock.on) "جليس مقفل".tr else when (w) { Widget.Book -> book()?.let { it.title + ". " + Library.state.todayMin.toInt() + " / " + Library.state.daily } ?: "جليس".tr; Widget.Novels -> "الجديد في رواياتك".tr + ": " + novels().joinToString("، ") { it.title }; Widget.Quote -> quote()?.second?.text ?: "" }
}

/** Draws in dp from the start of the line (the right in Arabic) and the top. */
private class Pen(val d: DrawScope, val m: TextMeasurer, val f: Fonts) { val en = Lang.english; val k = d.density; val W = d.size.width / k; val H = d.size.height / k
    fun x(start: Float, w: Float) = (if (en) start else W - start - w) * k
    private fun style(size: Float, weight: FontWeight, c: Color, family: FontFamily, mid: Boolean) = TextStyle(color = c, fontSize = (size / d.fontScale).sp, fontWeight = weight, fontFamily = family, textAlign = if (mid) TextAlign.Center else if (en) TextAlign.Left else TextAlign.Right, textDirection = if (en) TextDirection.ContentOrLtr else TextDirection.ContentOrRtl, lineHeight = if (family === f.quote) 1.6.em else 1.35.em)
    fun lay(s: String, w: Float, size: Float, weight: FontWeight, c: Color, lines: Int, family: FontFamily = f.body, mid: Boolean = false): TextLayoutResult { val px = (w * k).toInt().coerceAtLeast(1); return m.measure(s, style(size, weight, c, family, mid), TextOverflow.Ellipsis, maxLines = lines, constraints = Constraints(minWidth = px, maxWidth = px), layoutDirection = if (en) LayoutDirection.Ltr else LayoutDirection.Rtl) }
    fun put(t: TextLayoutResult, start: Float, top: Float): Float { d.drawText(t, topLeft = Offset(x(start, t.size.width / k), top * k)); return t.size.height / k }
    fun text(s: String, start: Float, top: Float, w: Float, size: Float, weight: FontWeight = Regular, c: Color = Color.White, lines: Int = 1, mid: Boolean = false) = put(lay(s, w, size, weight, c, lines, mid = mid), start, top)
    fun wide(s: String, size: Float, weight: FontWeight) = m.measure(s, style(size, weight, Color.White, f.body, false), maxLines = 1).size.width / k + 1
    fun icon(i: ImageVector, start: Float, top: Float, size: Float, c: Color) { val p = (i.root.first() as VectorPath).pathData; d.translate(x(start, size), top * k) { scale(size * k / 24, Offset.Zero) { drawPath(PathParser().addPathNodes(p).toPath(), c, style = Stroke(2f, cap = StrokeCap.Round, join = StrokeJoin.Round)) } } }
    fun pill(s: String, start: Float, top: Float, size: Float, ground: Color): Float { val w = wide(s, size, Bold) + 14; val h = size * 1.35f + 4; d.drawRoundRect(ground, Offset(x(start, w), top * k), Size(w * k, h * k), CornerRadius(h * k / 2)); text(s, start + 7, top + 2, w - 14, size, Bold, Color(0xFF0B1512), mid = true); return w }
    fun bar(v: Double, start: Float, top: Float, w: Float, c: Color) { val h = 4 * k; d.drawRoundRect(Color.White.copy(alpha = 0.2f), Offset(x(start, w), top * k), Size(w * k, h), CornerRadius(h / 2)); val done = maxOf(4f, w * v.coerceIn(0.0, 1.0).toFloat()); d.drawRoundRect(c, Offset(x(start, done), top * k), Size(done * k, h), CornerRadius(h / 2)) }
    /** his phone's own corners are cut by the phone; this keeps them round where it does not */
    fun ground(a: Color, b: Color, over: Color? = null) { val r = CornerRadius(22 * k); val from = if (en) Offset.Zero else Offset(d.size.width, 0f); val to = if (en) Offset(d.size.width, d.size.height) else Offset(0f, d.size.height); d.drawRoundRect(Brush.linearGradient(listOf(a, b), from, to), cornerRadius = r); over?.let { d.drawRoundRect(it, cornerRadius = r) } }
    fun cover(i: ImageBitmap?, title: String, tint: Color, start: Float, top: Float, w: Float, h: Float) { val at = Offset(x(start, w), top * k); val s = Size(w * k, h * k); val round = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(androidx.compose.ui.geometry.Rect(at, s), CornerRadius(5 * k))) }; d.clipPath(round) { if (i != null) { val z = maxOf(s.width / i.width, s.height / i.height); val sw = (s.width / z).toInt().coerceIn(1, i.width); val sh = (s.height / z).toInt().coerceIn(1, i.height); drawImage(i, IntOffset((i.width - sw) / 2, (i.height - sh) / 2), IntSize(sw, sh), IntOffset(at.x.toInt(), at.y.toInt()), IntSize(s.width.toInt() + 1, s.height.toInt() + 1), filterQuality = FilterQuality.Medium) } else { drawRect(tint, at, s); this@Pen.text(title, start + 3, top + 6, w - 6, w * 0.19f, Bold, lines = 4, mid = true) } } }
}
private val soft = Color.White.copy(alpha = 0.76f); private val night = Color(0xFF0A120F); private val fire = Color(0xFFF7A44B)
private fun accent() = Look.of(Library.state.settings, true).primary
private fun mix(a: Color, b: Color, t: Float) = androidx.compose.ui.graphics.lerp(a, b, t)

/** [cover]: the picture of the book read last, when it has one */
fun DrawScope.widget(w: Widget, m: TextMeasurer, f: Fonts, cover: ImageBitmap?) { val p = Pen(this, m, f); if (Lock.on) { p.ground(night, night); p.icon(Ic.Lock, (p.W - 26) / 2, p.H / 2 - 30, 26f, Color.White); p.text("جليس مقفل".tr, 10f, p.H / 2 + 4, p.W - 20, 13f, Semi, mid = true); return }; when (w) { Widget.Book -> p.book(cover); Widget.Novels -> p.novels(); Widget.Quote -> p.quote() } }

private fun fresh(n: Int) = if (n == 1) "فصل جديد".tr else if (n == 2) "فصلان جديدان".tr else "$n " + (if (n % 100 in 3..10) "فصول جديدة" else if (n % 100 <= 2) "فصل جديد" else "فصلًا جديدًا").tr
private fun Pen.book(cover: ImageBitmap?) { val st = Library.state; val b = WidgetFeed.book(); val a = accent(); if (b == null) { ground(mix(a, night, 0.55f), night); icon(Ic.BookClosed, (W - 26) / 2, H / 2 - 34, 26f, Color.White); text("افتح جليس مرة عشان تظهر بياناتك".tr, 12f, H / 2, W - 24, 12f, Medium, lines = 2, mid = true); return }
    ground(mix(b.tint, night, 0.12f), night); val pad = 14f; val n = b.novel?.takeIf { !it.isEpub }; val min = st.todayMin.toInt(); val goal = maxOf(1, st.daily); val streak = st.streak.cur
    fun line(start: Float, top: Float, w: Float) { if (n != null) { val new = WidgetFeed.fresh(b); val said = n.curLabel; var at = start; if (new > 0) at += pill(fresh(new), at, top - 2, 10.5f, a) + 7; val rest = if (new > 0) said.tr else listOf(said.tr, if (n.unread > 0) "{} غير مقروء".put("${n.unread}") else "").filter { it.isNotEmpty() }.joinToString(" · "); if (start + w - at > 30) text(rest, at, top, start + w - at, 11f, c = soft) } else { val v = b.pct; if (v != null) { val t = Words.pct(v); val tw = wide(t, 11f, Semi); bar(v, start, top + 5, w - tw - 8, a); text(t, start + w - tw, top, tw, 11f, Semi) } else text(b.posLabel.tr, start, top, w, 11f, c = soft) } }
    fun flame(start: Float, top: Float) { icon(Ic.Flame, start, top, 13f, fire); text("$streak", start + 16, top - 1, 30f, 11f, Semi) }
    if (W >= 250) { val h = minOf(H - 2 * pad, 112f); val cw = h / 1.5f; val top = (H - h) / 2; cover(cover, b.title, b.tint, pad, top, cw, h); val ring = minOf(60f, H - 54); val end = W - pad - ring; val s = pad + cw + 13; val w = end - s - 12
        var y = top + text((if (b.isAudio) "تستمع الآن" else if (b.status == Status.Reading) "تقرأ الآن" else "آخر كتاب").tr, s, top, w, 11f, c = soft); y += text(b.title, s, y + 1, w, 16.5f, Bold, lines = if (h > 95) 2 else 1); if (b.author.isNotEmpty() && h > 80) text(b.author, s, y + 1, w, 12f, c = soft); line(s, top + h - 16, w)
        val t = (H - ring - 22) / 2; val st1 = 6 * k; val o = Offset(x(end, ring) + st1 / 2, t * k + st1 / 2); val z = Size(ring * k - st1, ring * k - st1); d.drawArc(Color.White.copy(alpha = 0.18f), 0f, 360f, false, o, z, style = Stroke(st1)); val share = (min.toFloat() / goal).coerceIn(0f, 1f); if (share > 0) d.drawArc(a, -90f, 360 * share * if (en) 1 else -1, false, o, z, style = Stroke(st1, cap = StrokeCap.Round)); text("$min", end, t + ring / 2 - 16, ring, 16f, Bold, mid = true); text("من {} د".put("$goal"), end + 4, t + ring / 2 + 4, ring - 8, if (en) 8f else 9f, c = soft, mid = true); val fw = wide("$streak", 11f, Semi) + 16; flame(end + (ring - fw) / 2, t + ring + 8) }
    else { val ch = minOf(66f, H - 2 * pad - 42).coerceAtLeast(34f); val cw = ch / 1.5f; cover(cover, b.title, b.tint, pad, pad, cw, ch); val s = pad + cw + 9; val w = W - s - pad; val th = text(b.title, s, pad - 2, w, 13.5f, Bold, lines = if (ch > 58) 3 else 2); if (b.author.isNotEmpty() && th < ch - 14) text(b.author, s, pad - 1 + th, w, 10f, c = soft); line(pad, H - pad - 34, W - 2 * pad); flame(pad, H - pad - 13); val t = "{}/{} د".put("$min", "$goal"); val tw = wide(t, 11f, Regular); text(t, W - pad - tw, H - pad - 14, tw, 11f, c = soft) } }

private fun Pen.novels() { val a = accent(); ground(mix(a, night, 0.5f), night); val pad = 14f; val l = WidgetFeed.novels(); icon(Ic.Sparkle, pad, pad, 15f, a); text("الجديد في رواياتك".tr, pad + 20, pad - 1, W - 2 * pad - 20, 12.5f, Bold); if (l.isEmpty()) { text("ما فيه فصول تنتظرك. لما تنزل فصول جديدة تطلع هنا.".tr, pad, pad + 26, W - 2 * pad, 12f, c = soft, lines = 4); return }
    val top = pad + 24; val row = 41f; val n = ((H - top - pad + 6) / row).toInt().coerceIn(1, l.size); val gap = if (l.size > n || n < 2) 0f else minOf(8f, (H - top - pad - n * 37) / n)
    l.take(n).forEachIndexed { i, x -> val y = top + i * (row + maxOf(0f, gap - 4)); text(x.title, pad, y, W - 2 * pad, 13f, Semi); var at = pad; if (x.fresh > 0) at += pill("{} جديد".put("${x.fresh}"), at, y + 20, 10f, a) + 6; text(if (W < 250 && x.fresh > 0) "{} غير مقروء".put("${x.unread}") else "{} غير مقروء · آخرها {}".put("${x.unread}", x.last), at, y + 21, W - pad - at, 10.5f, c = soft) } }

private fun Pen.quote() { val a = Look.of(Library.state.settings, true).primary; ground(mix(a, Color.Black, 0.32f), mix(a, Color.Black, 0.62f)); val pad = 15f; val q = WidgetFeed.quote(); val low = H < 130; if (!low) icon(Ic.Quote, pad, pad, 16f, Color.White.copy(alpha = 0.6f)); val w = W - 2 * pad; val top = if (low) pad - 3 else pad + 21; if (q == null) { put(lay("احفظ اقتباسًا في دفترك ويظهر هنا كل يوم".tr, w, 15f, Regular, Color.White, 5, f.quote), pad, top); return }
    val room = H - top - pad - 18; val s = q.second.text.trim().split(Regex("\\s+")).joinToString(" ")
    // as large as it fits, down to the smallest that is still easy to read
    var size = if (W < 250) 16f else 19f; var t: TextLayoutResult; while (true) { val lines = (room / (size * 1.6f)).toInt().coerceAtLeast(1); t = lay(s, w, size, Regular, Color.White, lines, f.quote); if (!t.hasVisualOverflow || size <= 12.5f) break; size -= 0.5f }
    put(t, pad, top + maxOf(0f, (room - t.size.height / k) / 2)); text(listOf(q.first.title, q.first.author).filter { it.isNotEmpty() }.joinToString(" · "), pad, H - pad - 15, w, 11f, Semi, soft) }

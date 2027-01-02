package jalees.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jalees.base.*
import jalees.data.*
import jalees.ui.*

/** The colour a book is known by: its cover's, or its own hue. */
val Book.tint: Color get() { val c = color ?: listOf(hue, 38.0, 32.0); return Color.hsl(((c[0] % 360 + 360) % 360).toFloat(), (c[1] / 100).coerceIn(0.0, 1.0).toFloat(), (c[2] / 100).coerceIn(0.0, 1.0).toFloat()) }

/** A book's cover `h` high: its picture, or one drawn in its colour with its title and author. */
@Composable fun Cover(b: Book, h: Dp, m: Modifier = Modifier, radius: Dp = 8.dp, marks: Boolean = true) {
    val w = h * b.coverAspect.toFloat(); val img = picture(b.cover); val show = Library.state.settings.show
    Box(m.size(w, h).clip(RoundedCornerShape(radius)).background(b.tint)) {
        if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else if (b.cover == null || !Library.imageFile(b.cover!!).exists()) Drawn(b, w)
        if (marks) Marks(b, show)
    }
}

/** A cover filling a place of another shape (the size sheet). */
@Composable fun CoverIn(b: Book, w: Dp, h: Dp) = Box(Modifier.size(w, h).background(b.tint)) { val img = picture(b.cover); if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) else Drawn(b, w) }

@Composable private fun Drawn(b: Book, w: Dp) = Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.1f), Color.Black.copy(alpha = 0.14f))))) { if (w < 34.dp) return@Box
    Box(Modifier.fillMaxSize().padding(7.dp).border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(3.dp)))
    val k = w.value / L.scale
    Column(Modifier.fillMaxSize().padding(horizontal = w * 0.1f, vertical = w * 0.12f), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.weight(1f))
        // (no word is cut: a phone breaks no line after «-» by itself, and «passe-muraille» lost its last letter to a line of its own)
        val ruler = androidx.compose.ui.text.rememberTextMeasurer(); val style = display(maxOf(11f, k * 0.13f), Semi, Color.White); val room = with(androidx.compose.ui.platform.LocalDensity.current) { (w * 0.8f).toPx() }
        val fits = androidx.compose.runtime.remember(b.title, style, room) { val long = b.title.split(' ', '-').maxOfOrNull { ruler.measure(it, style, softWrap = false).size.width } ?: 0; if (long > room) style.copy(fontSize = style.fontSize * (room / long * 0.98f).coerceAtLeast(0.45f)) else style }
        Plain(b.title.replace("-", "-\u200B"), fits, lines = 4, align = TextAlign.Center, line = 1.25f)
        Spacer(Modifier.weight(1f))
        if (b.author.isNotEmpty()) Plain(b.author, body(maxOf(8f, k * 0.075f), color = Color.White.copy(alpha = 0.85f)), lines = 1, align = TextAlign.Center)
    }
}

/** The small marks he turned on: a novel's unread chapters and the ones on the phone, the kind of book, its stars, how far he is. */
@Composable private fun BoxScope.Marks(b: Book, s: JObj) {
    val l = L; val n = b.novel; val dark = Color.Black.copy(alpha = 0.55f)
    Row(Modifier.align(Alignment.TopStart).padding(5.dp), Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
        if (n != null && !n.isEpub && n.unread > 0) Plain("${n.unread}", body(11, Semi, l.onPrimary), Modifier.clip(Corner.pill).background(l.primary).padding(horizontal = 7.dp, vertical = 1.dp), 1)
        if (s.bool("dl", true) && b.hasDownloads) CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.clip(Corner.pill).background(dark).padding(horizontal = 6.dp, vertical = 1.dp), Arrangement.spacedBy(3.dp), Alignment.CenterVertically) {
                Icon(Ic.DownCircle, 12, Color.White)
                if (n!!.savedUnread > 0) Plain("${n.savedUnread}", body(10.5, Semi, Color.White), lines = 1)
            }
        }
    }
    if (s.bool("badge") && (b.format == Format.Audio || b.format == Format.Ebook)) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(24.dp).clip(CircleShape).background(dark), Alignment.Center) { Icon(if (b.format == Format.Audio) Ic.Headphones else Ic.Tablet, 14, Color.White) }
    if (s.bool("stars") && b.rating > 0) Plain(Words.stars(b.rating), body(10, color = hex("ffd36b")), Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).clip(Corner.pill).background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 6.dp, vertical = 1.dp), 1)
    val p = b.pct
    if (s.bool("prog") && b.status == Status.Reading && p != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.35f))) { Box(Modifier.fillMaxWidth(p.toFloat()).fillMaxHeight().background(l.primary)) }
}

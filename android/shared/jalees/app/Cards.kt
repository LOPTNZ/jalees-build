package jalees.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import jalees.base.*
import jalees.data.*
import jalees.library.Summary
import jalees.ui.*
import kotlinx.coroutines.*
import java.io.File

/** «بطاقة الاقتباس»: a quote (or any passage) on a 1080 × 1350 picture in its book's colours (Cards.swift). */
object Cards {
    const val W = 1080; const val H = 1350
    fun speaker(b: Book, q: Note): String { val s = q.raw.str("speakerId"); return if (s.isNotEmpty() && s != "__o") b.chars.firstOrNull { it.id == s }?.name ?: "" else q.raw.str("speakerName") }
    fun quote(book: String, q: Note) = Over.sheet(tall = true) { Sheet(book, q, it) }
    /** a passage that is no quote (a highlight): its words on the same card */
    fun text(book: String, t: String) = quote(book, Note(jobj("text" to t)))

    @Composable private fun Sheet(book: String, q: Note, close: () -> kotlin.Unit) { val b = Library.state.book(book) ?: return; val layer = rememberGraphicsLayer(); var busy by remember { mutableStateOf(false) }
        fun out(share: Boolean) { if (busy) return; busy = true; ui.launch { try { val d = layer.toImageBitmap().let { i -> withContext(Dispatchers.Default) { host.jpeg(i) } } ?: return@launch Toasts.shared.say("تعذّر حفظ الصورة"); val name = "jalees-${Words.dkey(now())}.jpg"
            if (share) host.shareFile(File(host.cache, "share/$name").apply { parentFile?.mkdirs(); writeBytes(d) }, "image/jpeg") else host.saveFile(name, "image/jpeg", { it.write(d) }) { if (it) Toasts.shared.say("تم حفظ الصورة") } } finally { busy = false } } }
        SheetPage("بطاقة الاقتباس", close) { Shown(layer, Modifier.fillMaxWidth().clip(RoundedCornerShape(4)).semantics { contentDescription = "بطاقة اقتباس".tr }) { Art(b, q) }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) { JButton("حفظ كصورة", Modifier.weight(1f), primary = true, icon = Ic.DownCircle) { out(false) }; JButton("مشاركة", Modifier.weight(1f), icon = Ic.Export) { out(true) } } } }

    /** Laid out at its real size, kept in [layer] as it is, and drawn here as small as the sheet needs. */
    @Composable fun Shown(layer: GraphicsLayer, m: Modifier, art: @Composable () -> kotlin.Unit) = CompositionLocalProvider(LocalDensity provides Density(1f, 1f), LocalLayoutDirection provides LayoutDirection.Rtl) { Box(m) { Box(Modifier.drawWithContent { layer.record(size = IntSize(W, H)) { this@drawWithContent.drawContent() }; val k = size.width / W; scale(k, k, Offset.Zero) { drawLayer(layer) } }.layout { it, c -> val p = it.measure(Constraints.fixed(W, H)); layout(c.maxWidth, H * c.maxWidth / W) { p.place(0, 0) } }) { art() } } }

    private fun tone(h: Double, s: Double, l: Double) = Color.hsl(((h % 360 + 360) % 360).toFloat(), (s / 100).coerceIn(0.0, 1.0).toFloat(), (l / 100).coerceIn(0.0, 1.0).toFloat())
    @Composable private fun line(f: androidx.compose.ui.text.font.FontFamily, size: Int, w: FontWeight, a: Float, lh: Float) = TextStyle(fontFamily = f, fontSize = size.sp, fontWeight = w, color = Color.White.copy(alpha = a), lineHeight = (size * lh).sp, textAlign = TextAlign.Center)
    @Composable private fun Art(b: Book, q: Note) { val (h, s, l) = Summary.hsl(b); val fonts = LocalFonts.current; val photo = picture(q.img); val who = speaker(b, q); val m = rememberTextMeasurer()
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(tone(h, s, minOf(34.0, l + 4)), tone(h, s * 0.5, 9.0)), Offset.Zero, Offset(W.toFloat(), H.toFloat())))) {
            if (photo == null) { val t = "«${q.text.trim()}»"; val size = remember(t, fonts) { (64 downTo 30 step 2).firstOrNull { m.measure(t, TextStyle(fontFamily = fonts.quote, fontSize = it.sp, lineHeight = (it * 1.75f).sp), constraints = Constraints(maxWidth = 880), density = Density(1f, 1f)).size.height < 860 } ?: 30 }
                Box(Modifier.align(Alignment.Center).width(880.dp).heightIn(max = 900.dp), Alignment.Center) { Plain(t, line(fonts.quote, size, FontWeight.Normal, 1f, 1.75f), lines = 900 / (size * 1.75f).toInt(), align = TextAlign.Center) } }
            else Column(Modifier.fillMaxWidth().padding(top = 110.dp, bottom = 270.dp).fillMaxHeight(), Arrangement.spacedBy(36.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { BoxWithConstraints(Modifier.weight(1f, false).widthIn(max = 900.dp)) { val k = minOf(maxWidth.value / photo.width, maxHeight.value / photo.height, 3f); Image(photo, null, Modifier.size((photo.width * k).dp, (photo.height * k).dp).shadow(26.dp, RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp))) }
                if (q.text.isNotEmpty()) Plain(q.text, line(fonts.quote, 40, FontWeight.Normal, 1f, 1.6f), Modifier.width(860.dp), lines = 4, align = TextAlign.Center) }
            Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 46.dp).width(960.dp), horizontalAlignment = Alignment.CenterHorizontally) { if (who.isNotEmpty()) Plain("— $who", line(fonts.body, 34, FontWeight.Medium, 0.8f, 1.6f), lines = 1, align = TextAlign.Center); Plain(b.title + if (b.author.isEmpty()) "" else " · " + b.author, line(fonts.body, 34, FontWeight.Medium, 0.8f, 1.6f), lines = 1, align = TextAlign.Center); Spacer(Modifier.height(22.dp)); Plain("جَليس", line(fonts.display, 34, FontWeight.Bold, 0.7f, 1.4f), lines = 1, align = TextAlign.Center) } } }
}

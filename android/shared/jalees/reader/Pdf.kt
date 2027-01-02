package jalees.reader

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.data.*
import jalees.library.*
import jalees.novels.Db
import jalees.novels.NovelError
import jalees.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A PDF's pages, drawn by the phone. Its calls wait for each other (the phone draws one page at a time). */
interface Pdf { val count: Int; fun size(i: Int): Pair<Int, Int>; fun draw(i: Int, width: Int): ImageBitmap?
    /** where the words stand in a page, as parts of it (0 to 1) */ fun find(q: String, i: Int): List<Rect>; /** this phone can look for words in a PDF */ val finds: Boolean; fun close() }

/** PDF books, read from where they are, by pages: the first page is the cover, his page is kept, and the time read is a session (PDFReader.swift). */
object PdfBooks {
    fun isPdf(b: Book) = b.raw.bool("pdfFile")
    fun pick() = host.pickKept(listOf("application/pdf")) { n, r -> add(n, r) }
    fun add(name: String, ref: String) { ui.launch { val p = try { withContext(Dispatchers.IO) { host.pdf(ref) } } catch (e: NovelError) { Toasts.shared.say(e.say); return@launch }; if (p == null || p.count == 0) { Toasts.shared.say("ما قدرت أفتح الملف"); return@launch }
        val t = name.substringBeforeLast('.').ifEmpty { "كتاب" }; val b = Book(Library.fixBook(Library.blankBook().with("title" to t, "format" to "ebook", "platform" to "ملف PDF", "structure" to "volume", "status" to "want", "pdfFile" to true, "volumes" to listOf(Volume.blank().raw.with("total" to p.count))))); Library.change { it.copy(books = it.books + b) }; Db.set("pdf.${b.id}", ref)
        val c = withContext(Dispatchers.IO) { p.draw(0, 900)?.let(host::jpeg) }; p.close(); if (c != null) host.size(c)?.let { (w, h) -> Library.changeBook(b.id) { it.edit("cover" to Library.putImage(c), "coverRatio" to w.toDouble() / h, "color" to Pictures.average(c)) } }; Toasts.shared.say("انضاف «${t}»: ".tr + Words.cnt(p.count, Measure.Page.forms)); open(b.id) } }
    var now by mutableStateOf<Open?>(null); private set
    class Open(val book: String, val pdf: Pdf) { val clock = ReadingClock(book, 0) { maxOf(1, Library.state.book(book)?.pos?.toInt() ?: 1) } }
    fun open(id: String) { val ref = Db.get("pdf.$id"); ui.launch { val p = try { ref?.let { withContext(Dispatchers.IO) { host.pdf(it) } } } catch (e: NovelError) { Toasts.shared.say(e.say); return@launch }
        // (its file was moved, or it came with a backup from another phone: chosen again, it is the same book)
        if (p == null) { Over.ask("ما لقيت الملف في مكانه", "يمكن انتقل أو انحذف، أو جاء مع نسخة احتياطية من جوال ثاني. اختره من ملفاتك ويرجع الكتاب لصفحتك.", "اختر الملف", danger = false) { host.pickKept(listOf("application/pdf")) { _, r -> Db.set("pdf.$id", r); open(id) } }; return@launch }
        Library.changeBook(id) { b -> b.edit("opened" to now(), "status" to if (b.status == Status.Want) "reading" else b.status.key).let { if (it.start == null) it.edit("start" to now()) else it } }; now = Open(id, p) } }
    /** set at once, for the pictures on the PC */
    fun put(o: Open?) { now = o }
    fun close() { val o = now ?: return; now = null; host.awake(false); val b = Library.state.book(o.book); o.clock.finish()?.let { Toasts.shared.say(ReadingClock.line(it, true)) }; if (b != null) Progress.after(b.id, b.vi, b.status); ui.launch { delay(300); withContext(Dispatchers.IO) { o.pdf.close() } } }
}

private val night = Color(0xFF1A1A1A); private val white = Color.White
@Composable fun PdfScreen(o: PdfBooks.Open) { val pdf = o.pdf; val b = Library.state.book(o.book); val ins = LocalInsets.current; val d = LocalDensity.current; var chrome by remember { mutableStateOf(true) }; val seen by animateFloatAsState(if (chrome) 1f else 0f); val st = rememberLazyListState(((b?.pos?.toInt() ?: 1) - 1).coerceIn(0, pdf.count - 1)); var zoom by remember { mutableFloatStateOf(1f) }; val side = rememberScrollState(); val scope = rememberCoroutineScope(); var mark by remember { mutableStateOf<Triple<Int, Rect, String>?>(null) }
    val page by remember { derivedStateOf { val l = st.layoutInfo; val mid = (l.viewportStartOffset + l.viewportEndOffset) / 2; l.visibleItemsInfo.firstOrNull { mid in it.offset..it.offset + it.size }?.index ?: st.firstVisibleItemIndex } }
    LaunchedEffect(page) { o.clock.touch(); delay(400); Library.changeBook(o.book) { it.edit("pos" to page + 1) } }; LaunchedEffect(o) { while (true) { o.clock.tick(); host.awake(o.clock.awake(false)); delay(5000) } }
    fun go(i: Int) { scope.launch { st.scrollToItem(i.coerceIn(0, pdf.count - 1)) } }
    fun find(q: String) { scope.launch { val from = if (mark?.third == q) mark!!.first + 1 else page; val hit = withContext(Dispatchers.IO) { (0 until pdf.count).firstNotNullOfOrNull { k -> val i = (from + k) % pdf.count; pdf.find(q, i).firstOrNull()?.let { i to it } } }; if (hit == null) Toasts.shared.say("ما لقيت «{}»".put(q)) else { mark = Triple(hit.first, hit.second, q); st.scrollToItem(hit.first) } } }
    host.Back(true) { PdfBooks.close() }
    Box(Modifier.fillMaxSize().background(night).pointerInput(Unit) { detectTapGestures(onDoubleTap = { zoom = if (zoom > 1.01f) 1f else 2f }) { o.clock.touch(); chrome = !chrome } }.pointerInput(Unit) { awaitEachGesture { do { val e = awaitPointerEvent(PointerEventPass.Initial); if (e.changes.count { it.pressed } >= 2) { zoom = (zoom * e.calculateZoom()).coerceIn(1f, 5f); e.changes.forEach { it.consume() } } } while (e.changes.any { it.pressed }) } }) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { BoxWithConstraints(Modifier.fillMaxSize()) { val w = maxWidth * zoom; val px = with(d) { w.roundToPx() }
            Box(Modifier.fillMaxSize().horizontalScroll(side, zoom > 1.01f)) { LazyColumn(Modifier.width(w).fillMaxHeight(), st, PaddingValues(top = ins.top + 50.dp, bottom = ins.bottom + 70.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { items(pdf.count, { it }) { i -> val (pw, ph) = remember { pdf.size(i) }; val k = ph.toFloat() / maxOf(1, pw)
                // (drawn again sharper once the fingers rest)
                val img by produceState<ImageBitmap?>(null, px) { if (value != null) delay(220); value = withContext(Dispatchers.IO) { pdf.draw(i, px.coerceAtMost(3000)) } ?: value }
                Box(Modifier.width(w).height(w * k).background(white).drawWithContent { drawContent(); mark?.takeIf { it.first == i }?.second?.let { m -> drawRect(Color(0x66FFCC00), Offset(m.left * size.width, m.top * size.height), androidx.compose.ui.geometry.Size(m.width * size.width, m.height * size.height)) } }) { img?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) } } } } } } }
        if (seen > 0f) { CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Box(Modifier.fillMaxSize().alpha(seen)) {
            Row(Modifier.fillMaxWidth().background(Color(0xE6202022)).padding(top = ins.top).height(50.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { @Composable fun B(i: androidx.compose.ui.graphics.vector.ImageVector, s: String, run: () -> Unit) { Box(Modifier.press(label = s, run = run).size(44.dp), Alignment.Center) { Icon(i, 20, white) } }; B(Ic.Close, "إغلاق") { PdfBooks.close() }; T("ص ${page + 1} / ${pdf.count}", body(14, Semi, white), Modifier.weight(1f), 1, TextAlign.Center); if (pdf.finds) B(Ic.Search, "بحث في الملف") { Over.sheet { c -> Ask1("بحث في الملف", "كلمة أو جملة", mark?.third ?: "", "ابحث", false, c) { find(it) } } } else Spacer(Modifier.width(44.dp)); B(Ic.Hash, "روح لصفحة") { Over.sheet { c -> Ask1("روح لصفحة", "من 1 إلى ${pdf.count}", "", "روح", true, c) { v -> v.toIntOrNull()?.let { go(it - 1) } } } } }
            // pages side by side, from the first to the last: a finger along them goes through the book
            BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0xEB151515)).padding(bottom = ins.bottom).height(56.dp).pointerInput(pdf) { awaitEachGesture { do { val e = awaitPointerEvent(); val x = e.changes[0].position.x; go(((x / size.width) * pdf.count).toInt()); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed }) } }) { val n = minOf(pdf.count, (maxWidth / 30.dp).toInt()); Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(4.dp)) { for (k in 0 until n) { val i = if (n == 1) 0 else k * (pdf.count - 1) / (n - 1); val t by produceState<ImageBitmap?>(null, i) { value = withContext(Dispatchers.IO) { pdf.draw(i, 78) } }; val on = Math.round(page * (n - 1f) / maxOf(1, pdf.count - 1)) == k; Box(Modifier.size(if (on) 30.dp else 24.dp, if (on) 42.dp else 34.dp).align(Alignment.CenterVertically).clip(Corner.small).background(white.copy(alpha = if (on) 1f else 0.5f))) { t?.let { Image(it, null, Modifier.fillMaxSize().alpha(if (on) 1f else 0.7f), contentScale = ContentScale.FillBounds) } } } } } } } } } }
@Composable private fun Ask1(title: String, hint: String, was: String, yes: String, number: Boolean, close: () -> Unit, go: (String) -> Unit) { var v by remember { mutableStateOf(was) }; fun run() { if (v.isNotBlank()) { close(); go(v.trim()) } }; SheetPage(title, close) { Field(v, { v = if (number) typedNumber(it) else it }, hint, keys = KeyboardOptions(keyboardType = if (number) KeyboardType.Number else KeyboardType.Text, imeAction = ImeAction.Go), actions = KeyboardActions { run() }, label = title); JButton(yes, Modifier.fillMaxWidth(), primary = true, on = v.isNotBlank()) { run() } } }

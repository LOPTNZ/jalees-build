package jalees.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.data.*
import jalees.ui.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// Choosing his edition, a cover from the web, and bringing a page's book in from the small browser (Editions.swift).

/** Book sites in the small browser, which brings back what the page holds: {title, author, pages, isbn, lang, images, cover, site, book}. */
object Sites {
    val all = listOf("Goodreads" to 0, "أبجد" to 2, "أمازون" to 3, "Google Books" to 1, "جملون" to 5, "صور Google" to 6)
    var browser: ((query: String, site: Int, got: (JObj) -> kotlin.Unit) -> kotlin.Unit)? = null
    fun open(query: String, site: Int, coverOnly: Boolean, got: (Found) -> kotlin.Unit) { browser?.invoke(query, site) { page -> Over.sheet(tall = true) { c -> FromPage(page, coverOnly, c, got) } } }
}
@Composable fun SiteChips(open: (Int) -> kotlin.Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) { Icon(Ic.Globe, 18, L.ink2); for ((n, i) in Sites.all) Chip(n, false) { open(i) } }

@Composable fun Busy(s: String) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Spinner(); T(s, body(14, color = L.ink2)) }
@Composable fun Notice(title: String, text: String) = Column(Modifier.fillMaxWidth().clip(Corner.button).background(L.accentSoft).padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(6.dp)) { T(title, body(14.5, Semi)); T(text, body(13.5), line = 1.5f) }
/** What is chosen, standing under the list with its button. */
@Composable private fun ChosenBar(title: String, sub: String, button: String, run: () -> kotlin.Unit) = Row(Modifier.fillMaxWidth().background(L.surface).border(1.dp, L.line).padding(horizontal = 18.dp, vertical = 12.dp).padding(bottom = LocalInsets.current.bottom), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { Plain(title, body(14.5, Semi), lines = 1); if (sub.isNotEmpty()) Plain(sub, body(12, color = L.ink2), lines = 1) }; JButton(button, primary = true, run = run) }
@Composable private fun Three(n: Int, item: @Composable (Int, Modifier) -> kotlin.Unit) = Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { for (r in 0 until (n + 2) / 3) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { for (i in r * 3..r * 3 + 2) if (i < n) item(i, Modifier.weight(1f)) else Spacer(Modifier.weight(1f)) } }
private val jacket = Modifier.fillMaxWidth().aspectRatio(2f / 3)
@Composable private fun Modifier.ring(on: Boolean) = clip(Corner.tile).border(3.dp, if (on) L.primary else Color.Transparent, Corner.tile)
@Composable private fun lost(errs: List<String>) { if (errs.isNotEmpty()) Hint("ما وصلت لـ ${errs.joinToString("، ") { it.tr }}.") }

@Composable fun EditionsSheet(isbn: String, q: String, seed: Found?, ownCover: Boolean, close: () -> kotlin.Unit, use: (Found, Boolean) -> kotlin.Unit) {
    var list by remember { mutableStateOf(seed?.let { listOf(Found(it.raw.with("mark" to if (it.raw.bool("exact")) "exact" else "pick"))) } ?: emptyList()) }; var lang by remember { mutableStateOf("") }; var sel by remember { mutableIntStateOf(if (seed != null) 0 else -1) }
    var busy by remember { mutableStateOf(true) }; var errs by remember { mutableStateOf(emptyList<String>()) }; var keep by remember { mutableStateOf(ownCover) }
    LaunchedEffect(Unit) { val r = BookLookup.editions(isbn, q, seed); if (r.list.isNotEmpty() || seed == null) { list = r.list; sel = r.sel; lang = r.lang }; errs = r.errs; busy = false }
    val e = list.getOrNull(sel); fun take() { e?.let { close(); use(it, keep) } }
    val langs1 = list.map { it.lang }.filter { it.isNotEmpty() }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }; val seen = list.withIndex().filter { lang.isEmpty() || it.value.lang == lang || it.value.mark.isNotEmpty() }
    Column(Modifier.fillMaxSize()) {
        SheetPage("اختر طبعتك", close, action = if (e != null) "استخدم" to ::take else null, m = Modifier.weight(1f)) {
            Hint((if (isbn.isEmpty()) "" else "هذي الطبعات اللي لقيتها للرقم $isbn ولنفس الكتاب. ") + "اختر اللي معك: غلافها وعدد صفحاتها ولغتها تنحفظ للكتاب.")
            if (langs1.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) { Chip("الكل", lang.isEmpty(), count = list.size) { lang = "" }; for ((k, n) in langs1) Chip(langName(k).ifEmpty { k }, lang == k, count = n) { lang = k } }
            if (seen.isNotEmpty()) Three(seen.size) { n, m -> val (i, x) = seen[n]; Edition(x, i == sel, m) { sel = i } }
            if (busy) Busy("أدوّر على الطبعات…") else if (list.isEmpty()) Notice("ما لقيت " + (if (isbn.isEmpty()) "طبعات لهذا الكتاب" else "هذا الرقم") + ".", "الكتب العربية كثير منها ما له باركود في قواعد البيانات. ابحث بالعنوان، أو دوّر عليه في المواقع.")
            if (!busy) lost(errs)
            SiteChips { s -> Sites.open(isbn.ifEmpty { seed?.title ?: q }, s, false) { x -> close(); use(x, false) } }
            if (ownCover) SwitchRow("احتفظ بصورتك للغلاف", keep, "تاخذ من الطبعة بياناتها بس") { keep = it }
        }
        e?.let { ChosenBar(it.title, listOf(it.pagesText, langName(it.lang).tr, it.isbn).filter { s -> s.isNotEmpty() }.joinToString(" · "), "استخدمها", ::take) }
    }
}
@Composable private fun Edition(e: Found, on: Boolean, m: Modifier, tap: () -> kotlin.Unit) = Column(m.press(run = tap).semantics { selected = on }, Arrangement.spacedBy(5.dp)) {
    Box { WebPicture(e.small, jacket.ring(on)) { Plain(e.title, body(10, color = L.ink2), Modifier.padding(6.dp), align = TextAlign.Center) }; if (e.mark == "exact") T("طبعتك", body(10.5, Semi, Color.White), Modifier.padding(5.dp).clip(Corner.pill).background(L.accent).padding(horizontal = 6.dp, vertical = 2.dp)) }
    Plain(e.title, body(12, Semi), lines = 2); listOf(e.pagesText, if (e.minutes > 0) Words.fmtMin(e.minutes) else "", e.year, e.raw.str("publisher")).filter { it.isNotEmpty() }.joinToString(" · ").let { if (it.isNotEmpty()) Plain(it, body(10.5, color = L.ink2), lines = 2) }
    Plain(listOf(langName(e.lang).tr, e.source.tr).filter { it.isNotEmpty() }.joinToString(" · "), body(10, color = L.ink2), lines = 1)
}

@Composable fun CoverSheet(query: String, close: () -> kotlin.Unit, use: (Found) -> kotlin.Unit) {
    var q by remember { mutableStateOf(query) }; var r by remember { mutableStateOf<Lookup?>(null) }; var sel by remember { mutableIntStateOf(-1) }; var busy by remember { mutableStateOf(false) }; var job by remember { mutableStateOf<Job?>(null) }; val scope = rememberCoroutineScope()
    fun go() { val t = q.trim(); if (t.isEmpty()) return; job?.cancel(); busy = true; r = null; sel = -1; job = scope.launch { r = BookLookup.covers(t); busy = false } }
    LaunchedEffect(Unit) { go() }
    val list = r?.list ?: emptyList(); val e = list.getOrNull(sel); fun take() { e?.let { close(); use(it) } }
    Column(Modifier.fillMaxSize()) {
        SheetPage("غلاف من الإنترنت", close, action = if (e != null) "استخدم" to ::take else null, m = Modifier.weight(1f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Field(q, { q = it }, "اسم الكتاب أو المؤلف أو ISBN", Modifier.weight(1f), clear = true, keys = KeyboardOptions(imeAction = ImeAction.Search), actions = KeyboardActions { go() }); JButton("ابحث", primary = true, on = !busy) { go() } }
            Hint("اختر الغلاف اللي يشبه نسختك. ما يتغير شي غير الصورة.")
            if (list.isNotEmpty()) Three(list.size) { i, m -> val x = list[i]; Column(m.press(label = x.title.ifEmpty { "غلاف" }) { sel = i }.semantics { selected = i == sel }, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) { WebPicture(x.small, jacket.ring(i == sel)); Plain(listOf(x.source.tr, x.year).filter { it.isNotEmpty() }.joinToString(" · "), body(10.5, color = L.ink2), lines = 1, align = TextAlign.Center) } }
            if (busy) Busy("أدوّر على الأغلفة…") else if (r != null && list.isEmpty()) Notice("ما لقيت أغلفة.", "جرّب تكتب الاسم بطريقة ثانية أو بالإنجليزي، أو دوّر عليه في المواقع تحت.")
            r?.let { lost(it.errs); Hint("ما لقيت غلافك؟ دوّر عليه بنفسك:"); SiteChips { s -> Sites.open(q, s, true) { x -> close(); use(x) } } }
        }
        e?.let { ChosenBar(it.title.ifEmpty { "غلاف".tr }, it.source.tr, "استخدم الغلاف", ::take) }
    }
}

/** «من …»: the cover from the page's pictures, and its title, author, pages and number, which he can set right. */
@Composable private fun FromPage(page: JObj, coverOnly: Boolean, close: () -> kotlin.Unit, use: (Found) -> kotlin.Unit) {
    val images = remember { (listOf(page.str("cover")) + page.strs("images")).filter { it.isNotEmpty() && (!it.startsWith("data:") || it.length < 600_000) }.distinct().take(12) }
    var sel by remember { mutableIntStateOf(if (images.isEmpty()) -1 else 0) }; var data by remember { mutableStateOf(true) }; var err by remember { mutableStateOf("") }
    var t by remember { mutableStateOf(page.str("title").replace(Regex("\\s*[|–-]\\s*(Goodreads|Amazon[^|]*|أبجد|Open Library|Google Books)\\s*$"), "").replace(Regex("^Amazon\\.\\w+\\s*:\\s*"), "").trim()) }
    var a by remember { mutableStateOf(page.str("author").trim()) }; var p by remember { mutableStateOf(page.int("pages").let { if (it > 0) "$it" else "" }) }; var n by remember { mutableStateOf(BookLookup.clean(page.str("isbn"))) }
    fun take() { val fill = !coverOnly && data; if (fill && t.isBlank()) { err = "اكتب العنوان."; return }
        var e = jobj("src" to "web"); images.getOrNull(sel)?.let { e = e.with("cover" to it) }; if (sel == -2) e = e.with("ownPhoto" to true)
        if (fill) { e = e.with("title" to t.trim(), "author" to a.trim(), "isbn" to n, "lang" to page.str("lang")); p.toIntOrNull()?.takeIf { it > 0 }?.let { e = e.with("pages" to it) } }; close(); use(Found(e)) }
    SheetPage("من ".tr + page.str("site").ifEmpty { "الويب" }.tr, close) {
        if (!page.bool("book", true) && !coverOnly) Hint("هذي الصفحة ما تبدو صفحة كتاب، فأخذت صورها بس. لو تبي بياناته افتح صفحة الكتاب نفسه.")
        Label("اختر الغلاف"); if (images.isEmpty()) Hint("ما لقيت صور في الصفحة.")
        Three(images.size + 2) { i, m -> when (i) { images.size -> Choice(Ic.Camera, "صوّر غلافك", sel == -2, m) { sel = -2 }; images.size + 1 -> Choice(Ic.Ban, "بدون غلاف", sel == -1, m) { sel = -1 }; else -> WebPicture(images[i], m.press { sel = i }.aspectRatio(2f / 3).ring(i == sel)) } }
        if (!coverOnly) { SwitchRow("عبّي بيانات الكتاب من الصفحة", data) { data = it }; if (data) { Box1("العنوان", t) { t = it }; Box1("المؤلف", a) { a = it }; Box1("عدد الصفحات", p) { p = typedNumber(it) }; Box1("ISBN", n) { n = it } } }
        if (err.isNotEmpty()) T(err, body(14, color = L.danger)); JButton("استخدم", Modifier.fillMaxWidth(), primary = true) { take() }
    }
}
@Composable private fun Choice(i: ImageVector, s: String, on: Boolean, m: Modifier, run: () -> kotlin.Unit) = Column(m.press(run = run).aspectRatio(2f / 3).ring(on).background(L.surface2), Arrangement.spacedBy(8.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Icon(i, 24, L.ink2); T(s, body(12.5, Medium, L.ink2), align = TextAlign.Center) }

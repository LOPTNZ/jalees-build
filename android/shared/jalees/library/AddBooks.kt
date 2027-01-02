package jalees.library

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import jalees.app.Nav
import jalees.app.Tab
import jalees.base.*
import jalees.data.*
import jalees.ui.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

// «إضافة»: a novel, a book, a file; and many books at once (LibrarySheets.swift AddMenu, BatchAdd.swift).

object Adding {
    /** the novels' own ways in, and files (step 2 and 3 give them) */
    var novelLink: (() -> kotlin.Unit)? = { jalees.novels.AddNovel.open() }; var novelFolder: (() -> kotlin.Unit)? = { host.pickFolder(jalees.novels.Archive::bring) }; var pdf: (() -> kotlin.Unit)? = { jalees.reader.PdfBooks.pick() }
    var epub: (() -> kotlin.Unit)? = { host.pickKept(listOf("application/epub+zip", "application/octet-stream"), jalees.novels.Epub::add) }
    val forms = listOf("كتاب واحد", "كتابين", "كتب", "كتابًا")

    fun menu() = Over.sheet { c -> Menu(c) }
    fun several() = Over.sheet(tall = true) { Several(it) }
    fun scanMany() = host.scan(true) { l -> val codes = l.map(BookLookup::clean).filter { it.isNotEmpty() }.distinct(); if (codes.isNotEmpty()) Over.sheet(tall = true) { Batch(codes, it) } }

    @Composable private fun Menu(close: () -> kotlin.Unit) = SheetPage("إضافة", close) {
        FormSection("رواية ويب") { novelLink?.let { Way(Ic.Globe, Hue.Blue, "رواية من موقع", "الصق رابطها، وتنضاف بفصولها لمكتبتك", close, it) }; Way(Ic.Compass, Hue.Blue, "تصفّح المواقع", "ابحث في كل المواقع اللي يقرأ منها جليس", close, { Nav.go(Tab.Browse) }, novelFolder == null); novelFolder?.let { Way(Ic.Folder, Hue.Blue, "رواية من أداتك", "مجلد الرواية من Novel Scraper، وفصولها تنحفظ كلها", close, it, true) } }
        FormSection("كتاب") { Way(Ic.Barcode, Hue.Teal, "امسح باركود الكتاب", "بالكاميرا، وأختار طبعتك من اللي ألقاه", close, { BookForms.add(scan = true) }); Way(Ic.Book, Hue.Teal, "كتاب واحد", "بحث بالإنترنت أو يدويًا", close, { BookForms.add() }); Way(Ic.Shelf, Hue.Teal, "مسح متتابع", "امسح كتاب ورا كتاب، وتنضاف كلها مرة وحدة", close, ::scanMany); Way(Ic.List, Hue.Teal, "عدة كتب دفعة واحدة", "اكتب العناوين وكمّل تفاصيلها لاحقًا", close, ::several, true) }
        if (epub != null || pdf != null) FormSection("ملف") { epub?.let { Way(Ic.File, Hue.Amber, "كتاب EPUB من ملفاتك", "ينقرأ من مكانه، بدون نسخة ثانية", close, it, pdf == null) }; pdf?.let { Way(Ic.File, Hue.Amber, "كتاب PDF من ملفاتك", "ينقرأ من مكانه، وصفحتك تنحفظ", close, it, true) } }
    }
    @Composable private fun Way(i: androidx.compose.ui.graphics.vector.ImageVector, h: Hue, t: String, s: String, close: () -> kotlin.Unit, run: () -> kotlin.Unit, last: Boolean = false) = ActionRow(t, s, i, h, chevron = true, last = last) { close(); run() }

    /** One title a line, «العنوان - المؤلف»: cut at the first dash with spaces around it, so «Spider-Man» keeps its own. */
    fun books(text: String, format: Format, structure: String, audioBy: String, status: Status): List<Book> { val at = now(); val dash = Regex("\\s+[-–—]\\s+")
        return text.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.mapIndexed { i, l -> val d = dash.find(l); made(jobj("title" to (d?.let { l.take(it.range.first).trim() } ?: l), "author" to (d?.let { l.drop(it.range.last + 1).trim() } ?: ""), "structure" to structure, "format" to format.key, "audioBy" to if (format == Format.Audio) audioBy else "time"), status, at + i) } }
    private fun made(o: JObj, status: Status, at: Double) = Book(Library.fixBook(Library.blankBook() + o + jobj("status" to status.key, "added" to at, "start" to if (status == Status.Reading) at else null, "finish" to if (status == Status.Done) at else null)))
    fun found(e: Found, code: String, status: Status, at: Double) = made(jobj("title" to e.title, "author" to e.author, "isbn" to code, "lang" to if (langs.any { it.first == e.lang }) e.lang else "ar").let { if (e.pages > 0 && !e.approx) it.with("volumes" to listOf(Volume.blank().raw.with("total" to e.pages))) else it }, status, at)
    private fun keep(l: List<Book>) { Library.change { it.copy(books = it.books + l) }; Nav.go(Tab.Library); Toasts.shared.say("تمت إضافة " + Words.cnt(l.size, forms)) }

    private val states = listOf(Status.Want to "أريد قراءته", Status.Reading to "أقرأه الآن", Status.Done to "أنهيته")
    @Composable private fun Several(close: () -> kotlin.Unit) {
        var text by remember { mutableStateOf("") }; var structure by remember { mutableStateOf("volume") }; var by by remember { mutableStateOf("time") }; var format by remember { mutableStateOf(Format.Physical) }; var status by remember { mutableStateOf(Status.Want) }; var err by remember { mutableStateOf("") }
        fun leave() { if (text.isNotBlank()) Over.ask("تترك الإضافة؟", "اللي كتبته ما انحفظ، وبيروح إذا طلعت.", "اطلع بدون حفظ", no = "أكمل") { close() } else close() }
        fun save() { val l = books(text, format, structure, by, status); if (l.isEmpty()) { err = "اكتب عنوانًا واحدًا على الأقل."; return }; close(); keep(l) }
        LeaveGuard({ text.isNotBlank() }, ::leave)
        SheetPage("عدة كتب", ::leave, action = "إضافة" to ::save) {
            Label("كل كتاب في سطر، وممكن تكتب «العنوان - المؤلف»"); Field(text, { text = it; err = "" }, "البؤساء - فيكتور هيجو\nلكنود - إسلام جمال", lines = 400, min = 180.dp, label = "العناوين")
            Label("طريقة التقدم"); if (format == Format.Audio) Seg(listOf("time" to "بالوقت", "chapters" to "بالفصول"), by) { by = it } else Seg(listOf("volume" to "بالصفحات", "chapters" to "بالفصول"), structure) { structure = it }
            Label("الصيغة"); Seg(listOf(Format.Physical to "ملموس", Format.Ebook to "إلكتروني", Format.Audio to "صوتي"), format) { format = it }; Label("الحالة"); Seg(states, status) { status = it }
            Hint("عدد الصفحات أو الفصول تكمّله لاحقًا من «تعديل الكتاب»."); if (err.isNotEmpty()) T(err, body(14, color = L.danger)); JButton("إضافة الكتب", Modifier.fillMaxWidth(), primary = true) { save() }
        }
    }

    private class One(val code: String, val dup: Boolean) { var state by mutableStateOf("wait"); var on by mutableStateOf(false); var e by mutableStateOf<Found?>(null) }
    /** «مسح متتابع»: every code looked up, three at once; he ticks the ones to add. */
    @Composable private fun Batch(codes: List<String>, close: () -> kotlin.Unit) {
        val rows = remember { val have = Library.state.books.map { it.isbn }.filter { it.isNotEmpty() }.toSet(); codes.map { One(it, it in have) } }; var status by remember { mutableStateOf(Status.Want) }; val l = L
        LaunchedEffect(Unit) { val three = Semaphore(3); coroutineScope { rows.map { r -> async { three.withPermit { val e = BookLookup.batch(r.code); r.e = e; r.state = if (e != null) "found" else "none"; r.on = e != null && !r.dup } } }.awaitAll() } }
        val left = rows.count { it.state == "wait" }; val n = rows.count { it.on }
        fun save() { val at = now(); val l1 = rows.filter { it.on && it.e != null }.mapIndexed { i, r -> found(r.e!!, r.code, status, at + i) to r.e!! }; if (l1.isEmpty()) return; close(); keep(l1.map { it.first })
            // the covers come one by one, after the books are already in the library
            ui.launch { for ((b, e) in l1) { val p = BookLookup.cover(e.cover, e.raw.str("thumb")) ?: continue; val (w, h) = host.size(p) ?: continue; if (Library.state.book(b.id)?.cover == null) Library.changeBook(b.id) { it.edit("cover" to Library.putImage(p), "coverRatio" to w.toDouble() / h, "color" to Pictures.average(p)) } } } }
        SheetPage("مسح متتابع", close, action = if (n > 0) "إضافة" to ::save else null) {
            Hint(if (left > 0) "أدوّر على ".tr + Words.cnt(rows.size, forms) + "… باقي $left.".tr else "اختر اللي تبي تضيفه. الكتب تنضاف ملموسة، وتكمّل تفاصيلها متى ما بغيت.")
            Column { rows.forEachIndexed { i, r -> Cell(66.dp, i == rows.size - 1, Modifier.alpha(if (r.state == "none" || r.dup) 0.55f else 1f).pressRow(r.state == "found") { host.tick(); r.on = !r.on }) { WebPicture(r.e?.small ?: "", Modifier.size(40.dp, 60.dp).clip(Corner.tile))
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) { if (r.state == "found") Plain(r.e!!.title, body(15, Semi), lines = 2) else T(if (r.state == "wait") "أدوّر…" else "ما لقيت هذا الرقم", body(15, Semi), lines = 1)
                    Plain(if (r.dup) r.code + " · " + "موجود في مكتبتك".tr else listOf(r.e?.author ?: "", r.e?.pagesText ?: "").filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { r.code }, body(12.5, color = l.ink2), lines = 1) }; if (r.state == "wait") Spinner() else Switch(r.on) } } }
            Label("الحالة"); Seg(states, status) { status = it }; JButton(if (n > 0) "إضافة " + Words.cnt(n, forms) else "اختر كتابًا", Modifier.fillMaxWidth(), primary = true, on = n > 0) { save() }
        }
    }
}

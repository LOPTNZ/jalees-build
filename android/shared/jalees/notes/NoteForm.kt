package jalees.notes

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.data.*
import jalees.library.*
import jalees.reader.kept
import jalees.ui.*
import jalees.web.WordLookup
import kotlinx.coroutines.launch

// The notebook's form: a quote (with its photo, or the words read from it), a thought, a piece of information, a word, a character (ItemForm.swift).

/** What a form is opened with. [pick]: the book is chosen in it. [fill]: fields written for him (the reader's selected text and its place). */
class NoteRef(val book: String, val kind: NoteKind, val item: String? = null, val pick: Boolean = false, val photo: Boolean = false, val fromNotebook: Boolean = false, val fill: JObj? = null, val inReader: Boolean = false)

object NoteForms {
    /** opens a place in the reader (step 3 gives it) */
    var goTo: ((Book, JObj) -> kotlin.Unit)? = { b, nv -> b.novel?.let { jalees.reader.Readers.open(it.novelID, b.id, chapter = nv.int("ch"), p = nv.int("p")) } }
    /** «بطاقة الاقتباس» */
    var card: ((Book, String) -> kotlin.Unit)? = { b, id -> b.items(NoteKind.Quote).firstOrNull { it.id == id }?.let { jalees.app.Cards.quote(b.id, it) } }
    /** the chapter that first names a character: its number, and where it was found */
    var first: (suspend (Book, List<String>) -> Pair<Int, String>?)? = { b, names -> b.novel?.let { jalees.reader.Mentions.first(it.novelID, names) }?.let { it.num to if (it.from.isEmpty()) "" else " (" + it.from.tr + ")" } }
    /** «من النت»: a picture search in the small browser */
    var webPicture: ((String, (ByteArray) -> kotlin.Unit) -> kotlin.Unit)? = null

    fun open(r: NoteRef) = Over.sheet(tall = true) { NoteForm(r, it) }
    fun add(b: Book, k: NoteKind) = open(NoteRef(b.id, k))
    /** what to add, asked first */
    fun choose(b: Book) = Over.sheet { c -> SheetPage("أضف إلى «${b.title}»", c) { Group {
        for ((k, s) in listOf(NoteKind.Quote to "جملة أعجبتك", NoteKind.Thought to "شي خطر في بالك وأنت تقرأ", NoteKind.Info to "عن عالمه أو نظامه أو تاريخه", NoteKind.Char to "اسمها ووصفها وعلاقاتها", NoteKind.Word to "كلمة جديدة ومعناها")) ActionRow(k.label, s, k.icon, k.hue, chevron = true, last = b.isNovel && k == NoteKind.Word) { c(); add(b, k) }
        if (!b.isNovel) ActionRow("تحديث التقدم", b.posLabel, Ic.Flag, chevron = true, last = true) { c(); Over.sheet { ProgressSheet(b.id, it) } }
    } } }
    fun delete(book: String, k: NoteKind, id: String) { val t = Notes.delete(book, k.listKey, id) ?: return; host.tick("no"); Toasts.shared.say("تم حذف " + k.dis) { Notes.restore(listOf(t)) } }
}
val NoteKind.icon get() = when (this) { NoteKind.Quote -> Ic.Quote; NoteKind.Thought -> Ic.Bulb; NoteKind.Info -> Ic.Info; NoteKind.Word -> Ic.Word; NoteKind.Char -> Ic.People }
val NoteKind.hue get() = when (this) { NoteKind.Quote -> Hue.Teal; NoteKind.Thought -> Hue.Amber; NoteKind.Info -> Hue.Blue; NoteKind.Word -> Hue.Violet; NoteKind.Char -> Hue.Rose }

/** An entry being written. */
class NoteDraft(val ref: NoteRef) {
    val kind = ref.kind; var book by mutableStateOf(ref.book); val b get() = Library.state.book(book)
    private val found = ref.item?.let { id -> b?.raw?.objs(kind.listKey)?.firstOrNull { it.str("id") == id } }; val editing = found != null
    private val start = (found ?: (b?.let { Notes.blank(kind, it, ref.fromNotebook) } ?: emptyMap()) + (ref.fill ?: emptyMap())).let { o -> if (kind == NoteKind.Char && editing) o.with("rel" to Relations.of(Person(o), b!!.chars).map { it.raw }) else o }
    var x by mutableStateOf(start); var passage by mutableStateOf(start.str("passage").isNotEmpty()); var tag by mutableStateOf("")
    private val made = ArrayList<String>(); private var saved = false; private val pic = Notes.picture(kind)
    val dirty get() = !saved && (x != start || made.isNotEmpty() || tag.isNotEmpty())
    val photo get() = x.optStr(pic)?.takeIf { it.isNotEmpty() }
    fun set(vararg p: Pair<String, Any?>) { x = x.with(*p) }
    fun other(id: String) { book = id; val n = b ?: return; x = Notes.blank(kind, n, ref.fromNotebook) + x.filterKeys { it in setOf("text", "word", "name", "passage") } }
    fun discard() { if (!saved) { made.forEach(Library::deleteImage); made.clear() } }
    fun picture(d: ByteArray) { val id = Library.putImage(d, if (kind == NoteKind.Quote) "q" else "i"); made.add(id); set(pic to id) }
    fun clear() = set(pic to null)
    /** whether a field stands in the form: he turned it on, or something is written in it */
    fun has(id: String, s: Settings) = FormFields.on(kind, id, s) || filled(id)
    fun filled(id: String): Boolean = when (id) { "tags" -> x.strs("tags").isNotEmpty() || tag.isNotEmpty(); "custom", "rel" -> x.objs(id).isNotEmpty(); "loc", "first" -> editing && x.optNum(id) != null; "fav", "spoiler" -> x.bool(id); "speaker" -> x.str("speakerId").isNotEmpty()
        "lang" -> editing && x.str("lang") != "ar"; "type" -> editing && x.str("type").isNotEmpty(); else -> x.str(id).isNotBlank() }
    /** null when kept, or what it still needs */
    fun save(): String? {
        if (b == null) return "اختر الكتاب."
        val o = Notes.ready(kind, x, passage, tag); if (o is String) return o
        @Suppress("UNCHECKED_CAST") val y = o as JObj; val keep = y.optStr(pic); (made + listOfNotNull(found?.optStr(pic))).filter { it != keep }.forEach(Library::deleteImage)
        Notes.save(book, kind, y); x = y; saved = true; Notebook.saved(book, y.str("id")); jalees.reader.Readers.now?.let { if (it.book == book) it.kept(kind, y) }; return null
    }
    /** as the form began: left so, a new character's first appearance is looked for when it is saved; typed by him it stays his */
    val firstUntouched get() = !editing && kind == NoteKind.Char && x.optNum("first") == start.optNum("first")
}

@Composable fun NoteForm(ref: NoteRef, close: () -> kotlin.Unit) {
    val d = remember { NoteDraft(ref) }; val k = d.kind; val b = d.b; val s = Library.state.settings; val scroll = rememberScrollState(); val scope = rememberCoroutineScope(); var err by remember { mutableStateOf("") }; var reading by remember { mutableStateOf(false) }
    fun has(id: String) = d.has(id, s)
    fun leave() { if (d.dirty) Over.ask(if (d.editing) "تترك التعديلات؟" else "تترك الإضافة؟", if (d.editing) "التغييرات اللي سويتها ما انحفظت، وبتروح إذا طلعت." else "اللي كتبته ما انحفظ، وبيروح إذا طلعت.", "اطلع بدون حفظ", no = "أكمل") { d.discard(); close() } else { d.discard(); close() } }
    fun save() { val was = d.x.optNum("first"); val look = d.firstUntouched; err = d.save() ?: ""; if (err.isNotEmpty()) { host.tick("no"); Toasts.shared.say(err); scope.launch { scroll.animateScrollTo(0) }; return }; close(); Toasts.shared.say("تم الحفظ"); if (look && b?.isNovel == true) firstSeen(b, d.x, was) }
    /** a photographed page: kept as a picture, or its words read */
    fun read(p: ByteArray) { reading = true; scope.launch { val t = host.words(p)?.trim(); reading = false; if (t.isNullOrEmpty()) err = "ما لقيت نص في الصورة." else d.set("text" to d.x.str("text").let { if (it.isEmpty()) t else it + "\n" + t }) } }
    fun page() = Pictures.ask("ocr") { p -> Over.sheet { c -> SheetPage("الصورة", c) { JButton("استخراج النص", Modifier.fillMaxWidth(), primary = true, icon = Ic.Text) { c(); read(p) }; JButton("حفظ كصورة", Modifier.fillMaxWidth(), icon = Ic.Photo) { c(); d.picture(p) } } } }
    LeaveGuard({ d.dirty }, ::leave); DisposableEffect(Unit) { onDispose { d.discard() } }
    LaunchedEffect(Unit) { if (ref.photo && !d.editing) page(); if (k == NoteKind.Word && !d.editing && d.x.str("meaning").isEmpty() && d.x.str("word").isNotBlank()) { val (m, t) = WordLookup.find(d.x.str("word")); if (d.x.str("meaning").isEmpty()) d.set("meaning" to m); if (d.x.str("tr").isEmpty()) d.set("tr" to t) } }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) { RoundButton(Ic.Close, "إغلاق", size = 40) { leave() }; T((if (d.editing) "تعديل " else "إضافة ") + k.label, display(19), Modifier.weight(1f), 1, TextAlign.Center); RoundButton(Ic.Check, "حفظ", size = 40, on = true) { save() } }
        Column(Modifier.verticalScroll(scroll).padding(horizontal = 18.dp).padding(top = 6.dp, bottom = 22.dp + LocalInsets.current.bottom), Arrangement.spacedBy(16.dp)) {
            if (ref.pick) MenuOf({ Library.state.libList().map { o -> Pick(o.title, o.id == d.book, plain = true) { d.other(o.id) } } }, Modifier.fillMaxWidth()) { open -> Row(Modifier.press(run = open).fillMaxWidth().clip(Corner.control).background(L.bg).border(1.dp, L.line, Corner.control).height(46.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) { if (b == null) T("اختر كتابًا", body(15.5, Medium), Modifier.weight(1f), 1) else Plain(b.title, body(15.5, Medium), Modifier.weight(1f), 1); Icon(Ic.ChevronDown, 16, L.ink2) } }
            else b?.let { Plain(it.title, body(14.5, Medium, L.ink2), lines = 1) }
            when (k) { NoteKind.Quote -> QuoteFields(d, ::has, reading, ::page, ::read) { close(); b?.let { NoteForms.card?.invoke(it, d.x.str("id")) } }; NoteKind.Thought -> ThoughtFields(d, ::has); NoteKind.Info -> InfoFields(d, ::has); NoteKind.Word -> WordFields(d, ::has); NoteKind.Char -> CharFields(d, ::has) }
            if (has("tags")) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Label("الوسوم (اختياري)"); TagField(d.x.strs("tags"), d.tag, { d.tag = it }) { d.set("tags" to it) } }
            MoreFields(k, d::filled)
            if (err.isNotEmpty()) T(err, body(14, color = L.danger))
            JButton("حفظ", Modifier.fillMaxWidth(), primary = true) { save() }
            if (d.editing) {
                val nv = d.x.optObj("nv"); if (!ref.inReader && nv != null && b?.novel != null && NoteForms.goTo != null) JButton("افتح مكانه في القارئ", Modifier.fillMaxWidth(), icon = Ic.Book) { close(); NoteForms.goTo?.invoke(b, nv) }
                JButton("حذف " + k.dis, Modifier.fillMaxWidth(), danger = true, icon = Ic.Trash) { d.discard(); close(); NoteForms.delete(d.book, k, d.x.str("id")) }
            }
        }
    }
}

/** A new character in a novel: its first appearance is the chapter that first names it, found a moment after it is saved. */
private fun firstSeen(b: Book, x: JObj, was: Double?) { val find = NoteForms.first ?: return; ui.launch { val (n, where) = find(b, listOf(x.str("name"), x.str("alias"))) ?: return@launch; if (was == n.toDouble()) return@launch
    Library.changeBook(b.id) { o -> o.edit("chars" to o.raw.objs("chars").map { if (it.str("id") == x.str("id") && it.optNum("first") == was) it.with("first" to n, "firstVol" to 0) else it }) }; Toasts.shared.say("أول ذكر لـ«${x.str("name")}»: الفصل $n" + where) } }

// fields

@Composable private fun Editor(v: String, set: (String) -> kotlin.Unit, label: String, hint: String = "", quoted: Boolean = false, min: Dp = 120.dp) = Field(v, set, hint, lines = 400, min = min, style = if (quoted) quote(18) else body(16), label = label)
@Composable private fun Titled(label: String, v: String, hint: String = "", quoted: Boolean = false, min: Dp = 70.dp, set: (String) -> kotlin.Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Label(label); Editor(v, set, label.removeSuffix(" *").removeSuffix(" (اختياري)"), hint, quoted, min) }
@Composable private fun Place(d: NoteDraft, label: String, key: String = "loc", vol: String = "vol") { val b = d.b ?: return; Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (b.series) {
        fun name(i: Int) = "المجلد ${i + 1}".tr + b.volumes.getOrNull(i)?.title.orEmpty().let { if (it.isEmpty()) "" else " · $it" }
        MenuRow("المجلد", name(d.x.int(vol))) { b.volumes.indices.map { i -> Pick(name(i), i == d.x.int(vol), plain = true) { d.set(vol to i) } } }
    }
    Label(label); if (b.unit.time) TimeBoxes(d.x.num(key)) { d.set(key to it) } else MaybeNumber(d.x.optNum(key), "", label = label) { d.set(key to it) } } }
private fun NoteDraft.here() = (b?.unit?.label ?: "الصفحة".tr).replaceFirstChar { it.uppercase() }

@Composable private fun ColumnScope.QuoteFields(d: NoteDraft, has: (String) -> Boolean, reading: Boolean, page: () -> kotlin.Unit, read: (ByteArray) -> kotlin.Unit, card: () -> kotlin.Unit) { val p = d.photo; val img = picture(p)
    if (p != null) { img?.let { Image(it, null, Modifier.fillMaxWidth().heightIn(max = 440.dp).clip(Corner.control), contentScale = ContentScale.Fit) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { JButton("صورة ثانية", small = true, run = page); if (!reading) JButton("استخرج نصها", small = true) { Library.imageBytes(p)?.let(read) }; JButton("إزالة الصورة", small = true, danger = true) { d.clear() } } }
    Titled(if (p != null) "نص الاقتباس (اختياري)" else "الاقتباس *", d.x.str("text"), if (p != null) "اكتب نصه أو تعليقًا عليه" else "", true, 120.dp) { d.set("text" to it) }
    if (p == null) { JButton(if (reading) "أقرأ الصورة…" else "صوّر الاقتباس", small = true, icon = Ic.Camera, on = !reading, run = page); Hint("صوّر الصفحة وحدد الجزء اللي يعجبك، وبعدها اختر: تحفظه صورة أو أستخرج نصه.") }
    if (has("note")) Titled("ملاحظتك (اختياري)", d.x.str("note"), min = 60.dp) { d.set("note" to it) }
    if (has("loc")) Place(d, d.here())
    val chars = d.b?.chars ?: emptyList()
    if (has("speaker")) { val id = d.x.str("speakerId"); MenuRow("القائل", chars.firstOrNull { it.id == id }?.name ?: if (id == "__o") "شخص آخر" else "بدون قائل") { listOf(Pick("بدون قائل", id.isEmpty()) { d.set("speakerId" to "") }) + chars.map { c -> Pick(c.name, c.id == id, plain = true) { d.set("speakerId" to c.id) } } + Pick("شخص آخر", id == "__o") { d.set("speakerId" to "__o") } }
        if (id == "__o") Box1("اسم القائل", d.x.str("speakerName")) { d.set("speakerName" to it) } }
    if (has("fav")) SwitchRow("من المفضّلة", d.x.bool("fav")) { d.set("fav" to it) }
    if (has("spoiler")) SwitchRow("فيه حرق", d.x.bool("spoiler"), "يتغطى في دفتري وصفحة الكتاب لين تضغط عليه") { d.set("spoiler" to it) }
    if (d.editing && NoteForms.card != null) JButton("بطاقة الاقتباس", small = true, icon = Ic.Photo, run = card)
}
@Composable private fun ColumnScope.ThoughtFields(d: NoteDraft, has: (String) -> Boolean) {
    Titled("الفكرة *", d.x.str("text"), min = 120.dp) { d.set("text" to it) }; if (has("loc")) Place(d, if (d.b?.unit == Measure.Page) "الصفحة التي ألهمتك" else "الفصل الذي ألهمك")
    if (has("spoiler")) SwitchRow("فيها حرق", d.x.bool("spoiler"), "تتغطى في دفتري وصفحة الكتاب لين تضغط عليها") { d.set("spoiler" to it) }
    if (has("passage")) { SwitchRow("أضف النص اللي ألهمك (اختياري)", d.passage) { d.passage = it }; if (d.passage) Titled("النص", d.x.str("passage"), quoted = true, min = 100.dp) { d.set("passage" to it) } }
}
@Composable private fun ColumnScope.InfoFields(d: NoteDraft, has: (String) -> Boolean) { val l = L
    if (has("type")) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Label("نوعها"); val now = InfoType.of(d.x.str("type")); FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (t in InfoType.entries) { val on = t == now
        Row(Modifier.press { host.tick(); d.set("type" to t.key) }.clip(Corner.pill).background(if (on) l.primary else l.surface).border(1.dp, if (on) l.primary else l.line, Corner.pill).height(36.dp).padding(horizontal = 12.dp).semantics { selected = on }, Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { Box(Modifier.size(9.dp).clip(CircleShape).background(hex(t.chosen().hex.drop(1)))); T(t.label, body(14, if (on) Semi else Regular, if (on) l.onPrimary else l.ink), lines = 1) } } } }
    Titled("المعلومة *", d.x.str("text"), min = 90.dp) { d.set("text" to it) }; if (has("passage")) Titled("النص من الكتاب (اختياري)", d.x.str("passage"), quoted = true) { d.set("passage" to it) }; if (has("loc")) Place(d, d.here())
}
@Composable private fun ColumnScope.WordFields(d: NoteDraft, has: (String) -> Boolean) { val lang = d.x.str("lang")
    Box1("الكلمة *", d.x.str("word")) { d.set("word" to it) }; if (has("lang")) MenuRow("لغة الكلمة", langName(lang)) { langs.map { (k, n) -> Pick(n, k == lang) { d.set("lang" to k) } } }
    if (lang != "ar") Box1("الترجمة", d.x.str("tr")) { d.set("tr" to it) }; if (has("meaning")) Titled("المعنى", d.x.str("meaning")) { d.set("meaning" to it) }; if (has("ex")) Titled("جملة من الكتاب (اختياري)", d.x.str("ex"), quoted = true) { d.set("ex" to it) }; if (has("loc")) Place(d, d.here())
}
@Composable private fun ColumnScope.CharFields(d: NoteDraft, has: (String) -> Boolean) { val x = d.x; val l = L; val p = d.photo
    fun put(d1: ByteArray) = d.picture(d1)
    val query = listOf(x.str("name"), d.b?.title ?: "").filter { it.isNotEmpty() }.joinToString(" ")
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.press(label = if (p == null) "أضف صورة" else "غيّر الصورة") { Pictures.ask("photo", NoteForms.webPicture?.let { w -> { w(query) { img -> Pictures.crop(img, "photo", ::put) } } }, ::put) }) { Face(Person(x), 76, false); Box(Modifier.align(Alignment.BottomEnd).size(26.dp).clip(CircleShape).background(l.surface).padding(2.dp).clip(CircleShape).background(l.primary), Alignment.Center) { Icon(Ic.Camera, 12, l.onPrimary) } }
        Column(Modifier.weight(1f), Arrangement.spacedBy(10.dp)) { Box1("الاسم *", x.str("name")) { d.set("name" to it) }; if (has("alias")) Box1("اللقب", x.str("alias"), hint = "اسمه الثاني أو لقبه") { d.set("alias" to it) } }
    }
    if (p != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { JButton("تعديل مكان الوجه", small = true) { Library.imageBytes(p)?.let { Pictures.crop(it, "photo", ::put) } }; JButton("إزالة الصورة", small = true, danger = true) { d.clear() } }
    if (has("role")) Seg(listOf("main" to "رئيسية", "secondary" to "ثانوية", "" to "غير محدد"), x.str("role")) { d.set("role" to it) }
    if (has("importance")) Box1("الأهمية", x.str("importance"), hint = "البطل، الخصم، شخصية جانبية…") { d.set("importance" to it) }
    if (has("gender")) Seg(listOf("m" to "ذكر", "f" to "أنثى", "" to "غير محدد"), x.str("gender")) { d.set("gender" to it) }
    if (has("age")) Box1("العمر", x.str("age")) { d.set("age" to it) }
    if (has("first")) { Place(d, "أول ظهور (" + (d.b?.unit?.label ?: "الفصل") + ")", "first", "firstVol"); d.b?.let { b -> if (b.isNovel && NoteForms.first != null) Finder(b, listOf(x.str("name"), x.str("alias"))) { d.set("first" to it) } } }
    if (has("org")) Box1("الانتماء أو المنظمة", x.str("org"), hint = "طائفة، عشيرة، مدرسة، دولة…") { d.set("org" to it) }; if (has("orgRole")) Box1("دوره أو رتبته فيها", x.str("orgRole"), hint = "شيخ، تلميذ، قائد…") { d.set("orgRole" to it) }
    for ((id, n) in listOf("desc" to "الوصف", "appearance" to "الشكل", "traits" to "الصفات", "flaws" to "العيوب")) if (has(id)) Titled(n, x.str(id), min = if (id == "desc") 70.dp else 60.dp) { d.set(id to it) }
    if (has("death")) { Box1("الموت", x.str("death"), hint = "متى وكيف، إن وُجد") { d.set("death" to it) }; if (Library.state.settings.raw.bool("spoilers", true)) Hint("الموت يظهر مغطّى حتى تضغط عليه، عشان ما تنحرق عليك الأحداث.") }
    if (has("custom")) Custom(d); if (has("rel")) Rels(d)
    Hint("كل الحقول اختيارية ما عدا الاسم، والفاضي ما يطلع في صفحتها.")
}
@Composable private fun Finder(b: Book, names: List<String>, found: (Int) -> kotlin.Unit) { var busy by remember { mutableStateOf(false) }; var say by remember { mutableStateOf("") }; val scope = rememberCoroutineScope(); Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    JButton(if (busy) "يدوّر…" else "دوّر على أول ظهور في الفصول", small = true, icon = Ic.Search, on = !busy && names.any { it.trim().length >= 2 }) { busy = true; say = ""; scope.launch { val f = NoteForms.first?.invoke(b, names); busy = false; if (f == null) say = "ما لقيته في الفصول اللي يقدر جليس يقراها" else { found(f.first); say = "الفصل ${f.first}" + f.second } } }
    if (say.isNotEmpty()) Hint(say) } }

@Composable private fun Rels(d: NoteDraft) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { val l = L; val others = (d.b?.chars ?: emptyList()).filter { it.id != d.x.str("id") }; val rel = d.x.objs("rel")
    fun put(i: Int, vararg p: Pair<String, Any?>) = d.set("rel" to rel.mapIndexed { j, r -> if (j == i) r.with(*p) else r })
    T("العلاقات", display(17)); if (others.isEmpty()) { Hint("أضف شخصيات ثانية لهذا الكتاب عشان تربطها ببعض."); return@Column }
    Hint("اختر الشخصية ووش تكون له، وتنضاف عند الطرف الثاني لحالها: لو هي أمه، يطلع ابنها عندها.")
    rel.forEachIndexed { i, r -> val who = others.firstOrNull { it.id == r.str("to") }; val kind = RelKind.of(r.str("type"))
        Column(Modifier.fillMaxWidth().clip(Corner.control).background(l.bg).border(1.dp, l.line, Corner.control).padding(10.dp), Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                MenuOf({ others.map { c -> Pick(c.name, c.id == who?.id, plain = true) { put(i, "to" to c.id) } } }, Modifier.weight(1f)) { open -> Row(Modifier.press(run = open).heightIn(min = 40.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { if (who != null) { Face(who, 28, false); Plain(who.name, body(15, Semi), lines = 1) } else T("اختر الشخصية", body(15, color = l.ink2), lines = 1) } }
                MenuOf({ RelKind.groups.flatMapIndexed { g, n -> listOf(Head(n)) + RelKind.entries.filter { it.group == g }.map { k -> Pick(k.choice, k == kind) { put(i, "type" to k.key) } } } }) { open -> Row(Modifier.press(run = open).heightIn(min = 40.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { T(kind?.let { if (it == RelKind.Other) "علاقة أخرى" else it.word(Relations.female(who, null)) } ?: "وش تكون له؟", body(15, Medium, if (kind == null) l.ink2 else l.primary), lines = 1); Icon(Ic.ChevronDown, 14, l.ink2) } }
                Box(Modifier.press(label = "احذف العلاقة") { d.set("rel" to rel.filterIndexed { j, _ -> j != i }) }.size(30.dp, 40.dp), Alignment.Center) { Icon(Ic.Close, 15, l.ink2) }
            }
            if (kind == RelKind.Other) Field(r.str("label"), { put(i, "label" to it) }, "وش تكون له؟ مثل: خطيبته، رفيق السلاح", min = 42.dp, ground = l.surface, style = body(15))
        } }
    JButton("علاقة", small = true, icon = Ic.Plus) { d.set("rel" to rel + jobj("to" to "", "type" to "")) }
}
@Composable private fun Custom(d: NoteDraft) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { val l = L; val list = d.x.objs("custom")
    fun put(i: Int, k: String, v: String) = d.set("custom" to list.mapIndexed { j, o -> if (j == i) o.with(k to v) else o })
    fun move(i: Int, n: Int) = d.set("custom" to list.toMutableList().also { java.util.Collections.swap(it, i, i + n) })
    T("حقولك", display(17)); Hint("حقول تضيفها بنفسك (مثل المسار والرتبة)، وتقدر تجمعها تحت عناوين.")
    list.forEachIndexed { i, o -> Row(Modifier.padding(top = if (i > 0 && Relations.isHeading(o)) 8.dp else 0.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        if (Relations.isHeading(o)) { Icon(Ic.Lines, 16, l.primary); Field(o.str("k"), { put(i, "k", it) }, "عنوان القسم، مثل التحصيلات", Modifier.weight(1f), min = 42.dp, style = body(15, Semi)) }
        else { Field(o.str("k"), { put(i, "k", it) }, "الحقل، مثل المسار", Modifier.weight(1f), min = 42.dp, style = body(15)); Field(o.str("v"), { put(i, "v", it) }, "القيمة", Modifier.weight(1f), min = 42.dp, style = body(15)) }
        MenuOf({ listOfNotNull(if (i > 0) Pick("انقله فوق", icon = Ic.ChevronUp) { move(i, -1) } else null, if (i < list.size - 1) Pick("انقله تحت", icon = Ic.ChevronDown) { move(i, 1) } else null, Pick("احذف", icon = Ic.Trash, danger = true) { d.set("custom" to list.filterIndexed { j, _ -> j != i }) }) }) { open -> Box(Modifier.press(label = "خيارات الحقل", run = open).size(32.dp, 42.dp), Alignment.Center) { Icon(Ic.More, 18, l.ink2) } } } }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { JButton("حقل", small = true, icon = Ic.Plus) { d.set("custom" to list + jobj("k" to "", "v" to "")) }; JButton("عنوان", small = true, icon = Ic.Lines) { d.set("custom" to list + jobj("k" to "", "v" to "", "h" to true)) } }
}

/** His own tags: the ones on it, one being typed (saving takes it too), and the ones he used before. */
@Composable fun TagField(tags: List<String>, typed: String, type: (String) -> kotlin.Unit, set: (List<String>) -> kotlin.Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { val l = L; fun add() { set(Notes.tags(typed, tags)); type("") }
    if (tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for (t in tags) Row(Modifier.press(label = "إزالة الوسم") { set(tags - t) }.clip(Corner.pill).background(l.accentSoft).padding(horizontal = 10.dp, vertical = 5.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) { Plain("#$t", body(13, Medium, l.accentInk), lines = 1); Icon(Ic.Close, 11, l.accentInk) } }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Field(typed, type, "وسم جديد", Modifier.weight(1f), Ic.Hash, min = 44.dp, style = body(15.5), keys = KeyboardOptions(imeAction = ImeAction.Done), actions = KeyboardActions { add() }); if (typed.isNotBlank()) JButton("أضف", small = true) { add() } }
    val used = remember { Library.state.books.flatMap { b -> (NoteKind.entries.map { it.listKey } + "marks").flatMap { k -> b.raw.objs(k).flatMap { it.strs("tags") } } }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val more = used.filter { it !in tags && (typed.isEmpty() || it.contains(typed, true)) }.take(14)
    if (more.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (t in more) Plain("#$t", body(13), Modifier.press { set(tags + t); type("") }.clip(Corner.pill).border(1.dp, l.line, Corner.pill).padding(horizontal = 10.dp, vertical = 5.dp), 1) }
}

/** «خيارات أكثر» at the end of a form: closed it is one line; open it is every field's name, the ones on filled. */
@Composable private fun MoreFields(k: NoteKind, filled: (String) -> Boolean) { val l = L; var open by remember { mutableStateOf(false) }; val s = Library.state.settings; val all = FormFields.all(k)
    Column(Modifier.fillMaxWidth().clip(Corner.button).background(l.bg).border(1.dp, l.line, Corner.button).animateContentSize().padding(14.dp), Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().press { open = !open }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) { Icon(Ic.Sliders, 17, l.primary); T("خيارات أكثر", body(15.5, Medium), Modifier.weight(1f)); Icon(Ic.ChevronDown, 16, l.ink2, Modifier.rotate(if (open) 180f else 0f)) }
        if (open) { Hint("المختار يطلع لك في النموذج كل مرة، والباقي يبقى هنا.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (f in all) { val on = FormFields.on(k, f.id, s); Chip(f.name, on, icon = if (on) Ic.Check else Ic.Plus) { FormFields.set(k, f.id, !on) } } }
            if (all.any { !FormFields.on(k, it.id, s) && filled(it.id) }) Hint("المكتوب فيه شي يبقى ظاهر حتى لو ما اخترته.") }
    } }

package jalees.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.data.*
import jalees.ui.*
import kotlinx.coroutines.launch

// Adding a book (searched for online, by its barcode, or by hand) and editing one (BookForm.swift).

object BookForms {
    fun add(scan: Boolean = false, query: String = "") = Over.sheet(tall = true) { BookForm(null, it, scan, query) }
    fun edit(id: String) = Over.sheet(tall = true) { BookForm(id, it) }
}

@Composable fun Label(s: String) = T(s, body(13.5, Medium, L.ink2))
@Composable fun SwitchRow(title: String, on: Boolean, sub: String? = null, set: (Boolean) -> kotlin.Unit) = Row(Modifier.fillMaxWidth().press(dim = 1f) { host.tick(); set(!on) }.heightIn(min = 48.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { RowTitle(title, sub, Modifier.weight(1f)); Switch(on) }
/** A labelled box to write in, with a few ready answers under it. */
@Composable fun Box1(label: String, value: String, m: Modifier = Modifier, ready: List<String> = emptyList(), keys: KeyboardOptions = KeyboardOptions.Default, lines: Int = 1, hint: String = "", set: (String) -> kotlin.Unit) = Column(m, Arrangement.spacedBy(6.dp)) {
    Label(label); Field(value, set, hint, min = if (lines > 1) 96.dp else 48.dp, lines = lines, keys = keys, label = label.removeSuffix(" *"))
    if (ready.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), Arrangement.spacedBy(6.dp)) { for (r in ready) Chip(r, value == r) { set(r) } }
}
@Composable fun MenuRow(label: String, value: String, items: () -> List<Item>) = Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) { T(label, body(15.5), Modifier.weight(1f))
    MenuOf(items) { open -> Row(Modifier.press(run = open).clip(Corner.small).background(L.surface2).heightIn(min = 36.dp).padding(horizontal = 12.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) { T(value, body(15, Medium, L.primary), lines = 1); Icon(Ic.ChevronDown, 14, L.primary) } } }
@Composable private fun LangRow(label: String, v: String, set: (String) -> kotlin.Unit) = MenuRow(label, langName(v)) { langs.map { (k, n) -> Pick(n, k == v) { set(k) } } }
/** A tag of his own added to a list of them. */
@Composable fun TagBox(hint: String, add: (String) -> kotlin.Unit) { var t by remember { mutableStateOf("") }; fun go() { t.trim().takeIf { it.isNotEmpty() }?.let(add); t = "" }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Field(t, { t = it }, hint, Modifier.weight(1f), min = 44.dp, style = body(15), keys = KeyboardOptions(imeAction = ImeAction.Done), actions = KeyboardActions { go() }); JButton("إضافة", small = true) { go() } } }

@Composable fun BookForm(id: String?, close: () -> kotlin.Unit, scan: Boolean = false, query: String = "") {
    val d = remember { BookDraft(id) }; val b = d.b; val scroll = rememberScrollState(); val scope = rememberCoroutineScope(); var err by remember { mutableStateOf<BookDraft.Refused?>(null) }; val at = remember { HashMap<String, Float>() }
    fun leave() { if (d.dirty) Over.ask(if (d.editing) "تترك التعديلات؟" else "تترك الإضافة؟", if (d.editing) "التغييرات اللي سويتها ما انحفظت، وبتروح إذا طلعت." else "اللي كتبته ما انحفظ، وبيروح إذا طلعت.", "اطلع بدون حفظ", no = "أكمل") { d.discard(); close() } else { d.discard(); close() } }
    // what is missing is said where he is, and its place is brought to him
    fun save() { err = d.save(); val e = err; if (e == null) { close(); if (!d.editing) { Carousel.focus(d.b.id); jalees.app.Nav.go(jalees.app.Tab.Library) }; Toasts.shared.say(if (d.editing) "تم حفظ التعديلات" else "تمت إضافة الكتاب") } else { host.tick("no"); Toasts.shared.say(e.say); scope.launch { scroll.animateScrollTo((at[e.at] ?: 0f).toInt()) } } }
    /** an edition or a picture from the web into the form */
    fun take(e: Found, coverOnly: Boolean, keep: Boolean) = ui.launch {
        if (!coverOnly) d.take(e)
        if (e.raw.bool("ownPhoto")) { if (!coverOnly) Toasts.shared.say("تمت تعبئة البيانات، راجعها"); Pictures.ask("cover") { d.picture(it, false); d.ownCover = true }; return@launch }
        if (e.cover.isEmpty() || keep) { Toasts.shared.say(if (coverOnly) "هذي الطبعة ما لها غلاف" else "تمت تعبئة البيانات، راجعها"); return@launch }
        Toasts.shared.say("أجيب الغلاف…")
        val url = if (e.src == "abj" && e.raw.str("url").isNotEmpty()) BookLookup.page(e.raw.str("url")).str("cover").ifEmpty { e.cover } else e.cover
        val p = BookLookup.cover(url, e.raw.str("thumb"))
        if (p != null) d.picture(p, false); Toasts.shared.say(if (p != null) "تم وضع الغلاف، راجع البيانات" else "ما قدرت أجيب الغلاف، جرّب غلافًا ثانيًا")
    }
    fun editions(isbn: String, q: String = "", seed: Found? = null) = Over.sheet(tall = true) { c -> EditionsSheet(isbn, q, seed, d.ownCover, c) { e, keep -> take(e, false, keep) } }
    fun barcode() = host.scan { l -> BookLookup.clean(l[0]).takeIf { it.isNotEmpty() }?.let { n -> host.tick("ok"); d.set("isbn" to n); editions(n) } }
    LaunchedEffect(Unit) { if (scan) barcode() }
    // pulled down or left by Back with something in it: asked first
    LeaveGuard({ d.dirty }, ::leave); DisposableEffect(Unit) { onDispose { d.discard() } }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(Ic.Close, "إغلاق", size = 40) { leave() }; T(if (d.editing) "تعديل الكتاب" else "إضافة كتاب", display(19), Modifier.weight(1f), 1, TextAlign.Center); RoundButton(Ic.Check, "حفظ", size = 40, on = true) { save() }
        }
        Column(Modifier.verticalScroll(scroll).padding(horizontal = 18.dp).padding(top = 6.dp, bottom = 22.dp + LocalInsets.current.bottom), Arrangement.spacedBy(22.dp)) {
            if (!d.editing) Searching(query, ::barcode, ::editions) { Sites.open(it.first, it.second, false) { e -> take(e, false, false) } }
            Group1("الصور") { Images1(d) { Over.sheet(tall = true) { c -> CoverSheet(listOf(b.title, b.author).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { b.isbn }, c) { e -> take(e, true, false) } } } }
            Group1("طريقة التقدم") {
                if (b.isAudio) { Seg(listOf("time" to "بالوقت", "chapters" to "بالفصول"), b.audioBy) { d.set("audioBy" to it) }
                    if (b.unit.time) { Label("سرعة الاستماع المعتادة"); Seg(Vocab.speeds.map { it to "×" + Json.num(it) }, b.speed) { d.set("speed" to it) } }
                } else Seg(listOf("volume" to "بالصفحات", "chapters" to "بالفصول", "sections" to "بالأقسام"), b.structure) { d.set("structure" to it) }
                Hint(if (b.unit.time) "مدة الكتاب ثابتة، والتقديرات تُحسب منها ومن سرعة الاستماع، مو من سرعة قراءتك." else "تسجّل وين وصلت ب" + (when (b.unit) { Measure.Page -> "رقم الصفحة"; Measure.Section -> "رقم القسم"; else -> "رقم الفصل" }) + "، والتقديرات تُحسب من سرعتك.")
            }
            Group1("الصيغة") { Seg(listOf(Format.Physical to "ملموس", Format.Ebook to "إلكتروني", Format.Audio to "صوتي"), b.format) { d.formatSet = true; d.set("format" to it.key); if (it == Format.Audio && b.audioBy.isEmpty()) d.set("audioBy" to "time") } }
            Group1("التفاصيل", Modifier.onGloballyPositioned { at["details"] = it.positionInParent().y }) { Details(d) }
            Group1("التصنيفات") { Tags(Vocab.genres + b.genres.filter { it !in Vocab.genres }, b.genres, { it }) { d.toggle("genres", it) }; TagBox("تصنيف جديد") { if (it !in b.genres) d.toggle("genres", it) } }
            Group1("المجموعات") { val all = (Library.state.allCols.keys + b.cols).toSortedSet().toList(); Hint("قوائمك الخاصة، مثل «مكتبة البيت» أو «أقرأها قريبًا».")
                if (all.isNotEmpty()) Tags(all, b.cols, { it }) { d.toggle("cols", it) }; TagBox("مجموعة جديدة") { if (it !in b.cols) d.toggle("cols", it) } }
            Group1("الحالة", Modifier.onGloballyPositioned { at["status"] = it.positionInParent().y }) { State1(d) }
            if (b.format == Format.Physical) Group1("الشراء") { Buying(d) } else Group1("المنصة") { Box1("المنصة (اختياري)", b.platform, ready = Vocab.platforms) { d.set("platform" to it) } }
            Group1("الشكل على الرف") { Row(Modifier.press { Over.sheet(tall = false) { SizeSheet(d, it) } }.fillMaxWidth().clip(Corner.control).background(L.bg).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                RowTitle("أبعاد الكتاب والكعب", b.dims?.takeIf { d.openDims }?.let { s -> "%.1f × %.1f × %.1f ".format(java.util.Locale.US, s.num("h"), s.num("w"), s.num("t")) + "سم".tr } ?: "تلقائي، حسب نسبة صورة الغلاف بدون مطّ", Modifier.weight(1f)); Icon(onward, 17, L.ink2) } }
            err?.let { T(it.say, body(14.5, color = L.danger)) }
            JButton(if (d.editing) "حفظ التعديلات" else "إضافة الكتاب", Modifier.fillMaxWidth(), primary = true) { save() }
        }
    }
}
@Composable private fun Group1(title: String, m: Modifier = Modifier, content: @Composable ColumnScope.() -> kotlin.Unit) = Column(m.fillMaxWidth(), Arrangement.spacedBy(12.dp)) { T(title, display(18)); content() }
@Composable fun Hint(s: String, m: Modifier = Modifier) = T(s, body(13, color = L.ink2), m, line = 1.5f)
@Composable private fun Tags(all: List<String>, on: List<String>, name: (String) -> String, tap: (String) -> kotlin.Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for (g in all) Chip(name(g), g in on) { tap(g) } }

@Composable private fun Searching(query: String, barcode: () -> kotlin.Unit, editions: (String, String, Found?) -> kotlin.Unit, site: (Pair<String, Int>) -> kotlin.Unit) = Group1("البحث بالإنترنت") {
    var q by remember { mutableStateOf(query) }; var busy by remember { mutableStateOf(false) }; var r by remember { mutableStateOf<Lookup?>(null) }; var all by remember { mutableStateOf(false) }; val scope = rememberCoroutineScope()
    fun go() { val t = q.trim(); if (t.isEmpty() || busy) return; busy = true; r = null; all = false; scope.launch { val n = BookLookup.isbn(t); if (n.isNotEmpty()) editions(n, "", null) else r = BookLookup.search(t); busy = false } }
    LaunchedEffect(Unit) { if (query.isNotEmpty()) go() }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Field(q, { q = it; if (it.isEmpty()) r = null }, "اسم الكتاب أو المؤلف أو ISBN", Modifier.weight(1f), min = 48.dp, clear = true, keys = KeyboardOptions(imeAction = ImeAction.Search), actions = KeyboardActions { go() }); JButton(if (busy) "أبحث…" else "ابحث", primary = true, on = !busy) { go() }; Square(Ic.Barcode, "مسح باركود الكتاب", barcode) }
    val x = r
    if (x == null) { if (!busy) Hint("أو امسح باركود الكتاب من زر الباركود.") } else {
        val lost = x.errs.joinToString("، ") { it.tr }
        if (x.list.isEmpty()) { if (x.errs.size >= 3) T("تعذّر البحث، تأكد من الإنترنت.", body(14.5, color = L.danger)) else Hint("ما لقيت نتائج" + (if (lost.isEmpty()) "" else " (ما وصلت لـ $lost)") + ". تأكد من الكتابة، أو امسح الباركود، أو دوّر عليه بنفسك:") } else {
            val more = x.list.size - 6
            Column { for (e in if (all || more <= 1) x.list else x.list.take(6)) ResultRow(e) { editions("", "", e) } }
            if (more > 1) Box(Modifier.press { all = !all }.heightIn(min = 36.dp), Alignment.CenterStart) { T(if (all) "إخفاء" else "إظهار ".tr + Words.cnt(more, listOf("نتيجة واحدة", "نتيجتان", "نتائج", "نتيجة")), body(14, Medium, L.primary)) }
            if (lost.isNotEmpty()) Hint("ما وصلت لـ $lost، والنتائج من الباقي."); Hint("اختر الأقرب، وبعدها تختار طبعتك وغلافها. ما لقيت نسختك؟ دوّر عليها بنفسك:")
        }
        SiteChips { site(q to it) }
    }
}
@Composable private fun ResultRow(e: Found, run: () -> kotlin.Unit) { val line = L.line; Row(Modifier.press(run = run).fillMaxWidth().drawBehind { drawRect(line, androidx.compose.ui.geometry.Offset(0f, size.height - 1.dp.toPx()), androidx.compose.ui.geometry.Size(size.width, 1.dp.toPx())) }.padding(vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
    WebPicture(e.small, Modifier.size(46.dp, 68.dp).clip(Corner.tile)); Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { Plain(e.title, body(15, Semi), lines = 2)
        listOf(e.author, e.pagesText, e.year).filter { it.isNotEmpty() }.joinToString(" · ").let { if (it.isNotEmpty()) Plain(it, body(12.5, color = L.ink2), lines = 1) }; listOf(langName(e.lang).tr, e.source.tr).filter { it.isNotEmpty() }.joinToString(" · ").let { if (it.isNotEmpty()) Plain(it, body(11.5, color = L.ink2), lines = 1) } } } }

@Composable private fun Images1(d: BookDraft, web: () -> kotlin.Unit) { val b = d.b; fun pick(spine: Boolean) = Pictures.ask(if (spine) "spine" else "cover") { d.picture(it, spine); if (!spine) d.ownCover = true }
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { Slot(b.spine, 34, "الكعب", "صورة الكعب", Ic.Plus) { pick(true) }; Slot(b.cover, 100, "الغلاف", "صورة الغلاف", Ic.Camera) { pick(false) }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Hint("من صورك أو بالكاميرا، وبعدها تقصّها. الكعب يظهر في الرفوف، وبدونه أصمم له كعبًا من لون الغلاف."); JButton(if (b.cover == null) "غلاف من الإنترنت" else "غلاف ثاني من الإنترنت", small = true, icon = Ic.Globe, run = web) } }
    if (b.cover != null || b.spine != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { for ((pic, spine, name) in listOf(Triple(b.cover, false, "الغلاف"), Triple(b.spine, true, "الكعب"))) if (pic != null) {
        JButton("قص $name", small = true, icon = Ic.Crop) { Library.imageBytes(pic)?.let { Pictures.crop(it, if (spine) "spine" else "cover") { x -> d.picture(x, spine) } } }; JButton("إزالة $name", small = true, danger = true) { d.clear(spine) } } }
}
@Composable private fun Slot(pic: String?, w: Int, name: String, label: String, icon: ImageVector, run: () -> kotlin.Unit) = Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) { val line = L.line; val p = picture(pic)
    Box(Modifier.press(label = label, run = run).size(w.dp, 150.dp).clip(Corner.tile).then(if (p != null) Modifier else Modifier.drawBehind { drawRoundRect(line, cornerRadius = CornerRadius(8.dp.toPx()), style = Stroke(3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))) }), Alignment.Center) { if (p != null) Image(p, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(icon, 20, L.ink2) }
    T(name, body(12, color = L.ink2)) }

private val number = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done)
/** A number that may be left empty. */
@Composable fun MaybeNumber(v: Double?, hint: String, m: Modifier = Modifier, label: String = hint, set: (Double?) -> kotlin.Unit) { var t by remember { mutableStateOf(v?.let(Json::num) ?: "") }; LaunchedEffect(v) { if (t.toDoubleOrNull() != v && !(v == null && t.toDoubleOrNull() == 0.0)) t = v?.let(Json::num) ?: "" }
    Field(t, { t = typedNumber(it); set(t.toDoubleOrNull()) }, hint, m, min = 48.dp, keys = number, style = body(16).copy(textAlign = TextAlign.Center), label = label) }

@Composable private fun ColumnScope.Details(d: BookDraft) { val b = d.b; val u = b.unit; val parts = when (u) { Measure.Min -> "دقائق"; Measure.Page -> "صفحات"; Measure.Section -> "أقسام"; else -> "فصول" }
    Box1("العنوان *", b.title) { d.set("title" to it) }; Box1("المؤلف", b.author) { d.set("author" to it) }; if (b.isAudio) Box1("الراوي (اختياري)", b.narrator) { d.set("narrator" to it) }
    LangRow("لغة الكتاب", b.lang) { d.set("lang" to it) }; SwitchRow("مترجم", b.translated, "إذا ما هو بلغته الأصلية") { d.set("translated" to it) }
    if (b.translated) { LangRow("مترجم من", b.origLang) { d.set("origLang" to it) }; Box1("المترجم (اختياري)", b.translator) { d.set("translator" to it) } }
    SwitchRow("مقسّم لمجلدات (سلسلة)", b.series, "مثل هاري بوتر، أو رواية ويب لها مجلدات") { d.set("series" to it) }
    if (b.series) {
        b.volumes.forEachIndexed { i, v -> key(v.id) { Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Plain("${i + 1}", body(14, Semi, L.ink2), Modifier.width(22.dp), 1, TextAlign.Center)
            Field(v.title, { d.volumeTitle(i, it) }, "اسم المجلد (اختياري)", Modifier.weight(1f), min = 44.dp, style = body(15)); MaybeNumber(v.total, parts, Modifier.width(90.dp), parts) { d.total(i, it) }
            if (b.volumes.size > 1) Box(Modifier.press(label = "حذف المجلد") { d.dropVolume(i) }.size(28.dp, 44.dp), Alignment.Center) { Icon(Ic.Close, 18, L.ink2) } } } }
        JButton("مجلد", small = true, icon = Ic.Plus) { d.addVolume() }
    } else if (u.time) { Label("مدة الكتاب"); TimeBoxes(b.volumes[0].total ?: 0.0) { d.total(0, it) } } else {
        Label(when (u) { Measure.Page -> "عدد الصفحات *"; Measure.Section -> "عدد الأقسام"; else -> "عدد الفصول" }); MaybeNumber(b.volumes[0].total, parts) { d.total(0, it) }
        if (u.parts) SwitchRow("مستمرة (العدد الكلي غير معروف)", b.ongoing, "تكتب رقم فصلك فقط، وتضيف العدد متى ما عرفته") { d.set("ongoing" to it) }
    }
}

@Composable private fun ColumnScope.State1(d: BookDraft) { val b = d.b; val s = b.status
    Seg(listOf(Status.Want to "أريد", Status.Reading to if (b.isAudio) "أستمع له" else "أقرأه", Status.Paused to "وقفت", Status.Done to "أنهيته", Status.Dnf to "تركته"), s) { d.set("status" to it.key) }
    if (s == Status.Reading || s == Status.Dnf || s == Status.Paused) {
        if (b.series) {
            fun name(i: Int) = "المجلد ${i + 1}".tr + b.volumes.getOrNull(i)?.title.orEmpty().let { if (it.isEmpty()) "" else " · $it" }
            MenuRow("المجلد الحالي", name(b.vi)) { b.volumes.indices.map { i -> Pick(name(i), i == b.vi, plain = true) { d.set("vi" to i) } } } }
        if (b.unit.time) { Label("وصلت إلى"); TimeBoxes(b.pos) { d.set("pos" to it) } } else { Label(when (b.unit) { Measure.Page -> "الصفحة الحالية"; Measure.Section -> "القسم الحالي"; else -> "الفصل الحالي" }); MaybeNumber(b.pos, "", label = "الموضع") { d.set("pos" to (it ?: 0.0)) } }
    }
    if (s != Status.Want) DayRow("تاريخ البدء", b.start ?: now(), max = now()) { d.set("start" to it) }
    if (s == Status.Done) DayRow("تاريخ الانتهاء", b.finish ?: now(), max = now()) { d.set("finish" to it) }
    if (s == Status.Done || s == Status.Dnf) Row(verticalAlignment = Alignment.CenterVertically) { T("تقييمك", body(15.5), Modifier.weight(1f)); Stars(b.rating) { d.set("rating" to it) } }
}
@Composable private fun ColumnScope.Buying(d: BookDraft) { val p = d.b.purchase
    SwitchRow("أضف تفاصيل الشراء (اختياري)", d.openBuy) { d.openBuy = it }; if (!d.openBuy) return
    SwitchRow("هدية", p.bool("gift")) { d.put("purchase", "gift", it) }
    if (p.bool("gift")) Box1("من أهداه لك", p.str("giftFrom")) { d.put("purchase", "giftFrom", it) } else {
        Box1("من وين اشتريته", p.str("where"), ready = Vocab.shops) { d.put("purchase", "where", it) }; Box1("بكم (ر.س)", p.str("price"), keys = KeyboardOptions(keyboardType = KeyboardType.Decimal)) { d.put("purchase", "price", it) }
        DayRow("تاريخ الشراء", Words.fromIso(p.str("date")), none = true, max = now()) { d.put("purchase", "date", it?.let(Words::dkey) ?: "") } }
}

package jalees.library

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.data.*
import jalees.ui.*

/** What the library asks for; the app gives each its page or sheet. */
class LibraryActs(val open: (Book) -> Unit, val read: (Book) -> Unit, val note: (Book) -> Unit, val edit: (Book) -> Unit, val progress: (Book) -> Unit,
                  val add: () -> Unit, val search: () -> Unit, val shelfLook: () -> Unit, val settings: () -> Unit, val welcome: (String) -> Unit)

/** The library: a header with add, view, order and search; the books as a carousel, shelves or a grid; a welcome when there are none. */
@Composable fun LibraryScreen(act: LibraryActs) {
    val st = Library.state; val books = st.libList(); val view = st.settings.view; val over = view == "carousel" && st.books.isNotEmpty()
    Box(Modifier.fillMaxSize().background(L.bg)) {
        if (over) CarouselBand(books)
        Column(Modifier.fillMaxSize().padding(top = LocalInsets.current.top)) {
            Header(st, over, act)
            if (st.books.isEmpty()) Welcome(act)
            else if (books.isEmpty() && view != "shelf") NoMatch()
            else when (view) { "grid" -> Grid(books, st.settings.cols, act); "shelf" -> Shelves(books, act); else -> Box(Modifier.padding(bottom = 92.dp + LocalInsets.current.bottom)) { CarouselView(books, act) } }
        }
    }
}

private val sorts = listOf(Triple("lastRead", "آخر قراءة", "date"), Triple("added", "تاريخ الإضافة", "date"), Triple("started", "تاريخ البدء", "date"), Triple("finished", "تاريخ الانتهاء", "date"),
    Triple("title", "اسم الكتاب", "alpha"), Triple("author", "اسم المؤلف", "alpha"), Triple("progress", "نسبة التقدم", "amount"), Triple("rating", "التقييم", "amount"), Triple("length", "الطول", "len"))
private val ways = mapOf("date" to ("الأحدث" to "الأقدم"), "alpha" to ("ي ← أ" to "أ ← ي"), "amount" to ("الأعلى" to "الأقل"), "len" to ("الأطول" to "الأقصر"))
private val views = listOf(Triple("carousel", "دائري", Ic.Stack), Triple("shelf", "رفوف", Ic.Shelf), Triple("grid", "شبكة", Ic.Grid))

object Filters {
    val label = linkedMapOf("all" to "كل الكتب", "reading" to "أقرأه الآن", "paused" to "وقفت مؤقتًا", "want" to "أريد قراءته", "done" to "أنهيته", "dnf" to "تركته", "lent" to "المعارة والمستعارة", "dl" to "المحمّلة")
    val icon = mapOf("all" to Ic.Shelf, "reading" to Ic.Book, "want" to Ic.Bookmark, "done" to Ic.CheckCircle, "dnf" to Ic.CloseCircle, "paused" to Ic.PauseCircle, "lent" to Ic.Hand, "dl" to Ic.DownCircle)
    /** «المحمّلة» only once there is one, or while it is the one chosen */
    fun shown(st: AppState) = label.keys.filter { it != "dl" || st.settings.filter.str("status") == "dl" || st.books.any { b -> b.hasDownloads } }
    fun count(k: String, st: AppState) = when (k) { "all" -> st.books.size; "lent" -> st.books.count { it.format == Format.Physical && (it.loan.bool("lent") || it.loan.bool("borrowed")) }; "dl" -> st.books.count { it.hasDownloads }; else -> st.books.count { it.status.key == k } }
    fun set(vararg p: Pair<String, Any?>) = Library.set("f" to Library.state.settings.filter.with(*p))
    fun clear() = Library.set("f" to Settings.defaults().obj("f"))
    fun active(f: JObj) = f.str("format", "all") != "all" || f.str("genre").isNotEmpty() || f.str("series", "all") != "all" || f.bool("hideDone") || f.str("col").isNotEmpty()
}

@Composable private fun Header(st: AppState, over: Boolean, act: LibraryActs) = Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
    val l = L; val s = st.settings; val f = s.filter; val some = st.books.isNotEmpty()
    Box(Modifier.fillMaxWidth()) {
        Row(Modifier.align(Alignment.CenterStart), Arrangement.spacedBy(8.dp)) {
            RoundButton(Ic.Plus, "إضافة كتاب", over = over, run = act.add)
            if (some) MenuOf({ viewItems(s, act) }) { open -> RoundButton(views.first { it.first == s.view }.third, "طريقة العرض", over = over, run = open) }
        }
        T("جَليس", display(27, Bold, if (over) Color.White else l.ink).shade(over), Modifier.align(Alignment.Center), 1)
        if (some) Row(Modifier.align(Alignment.CenterEnd), Arrangement.spacedBy(8.dp)) {
            MenuOf({ orderItems(st) }) { open -> RoundButton(Ic.Sort, "الترتيب والتصفية", over = over, dot = Filters.active(f), run = open) }
            RoundButton(Ic.Search, "بحث", over = over, run = act.search)
        }
    }
    if (some) {
        val col = f.str("col"); val title = (if (col.isEmpty()) "" else Lists.label(col, st)).ifEmpty { Filters.label[f.str("status", "all")] ?: "كل الكتب" }; val ink = if (over) Color.White else l.ink
        Box(Modifier.fillMaxWidth(), Alignment.Center) { jalees.reading.SessionChip(Modifier.align(Alignment.CenterStart)); MenuOf({ statusItems(st) }) { open ->
            Row(Modifier.press(label = "عرض: $title", run = open).clip(Corner.pill).background(if (over) Color.Black.copy(alpha = 0.26f) else l.surface).border(1.dp, if (over) Color.White.copy(alpha = 0.14f) else l.line, Corner.pill).height(34.dp).padding(horizontal = 14.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
                T(title, body(15, Semi, ink), lines = 1); Icon(Ic.ChevronDown, 15, ink)
            }
        } }
    }
}

// «طريقة العرض»: the style and the one setting that is its own, what the covers show, and the rest in the settings
private fun viewItems(s: Settings, act: LibraryActs): List<Item> = buildList {
    for ((k, n, i) in views) add(Pick(n, s.view == k, i) { Library.set("view" to k) })
    add(Rule)
    when (s.view) {
        "carousel" -> { add(Head("شكل الدوران")); for ((k, n) in listOf("stack" to "مكدّس", "flow" to "أغلفة مائلة")) add(Pick(n, s.carStyle == k) { Library.set("carStyle" to k) }) }
        "grid" -> { add(Head("عدد الأعمدة")); for (n in 2..4) add(Pick("$n", s.cols == n) { Library.set("cols" to n) }) }
        else -> add(Pick("شكل الرف…", icon = Ic.Palette, run = act.shelfLook))
    }
    add(Rule); add(Head("على الغلاف"))
    for ((k, n) in listOf("prog" to "نسبة التقدم", "stars" to "التقييم بالنجوم", "badge" to "شارة الصوتي والإلكتروني", "dl" to "شارة الفصول المحمّلة")) { val on = s.show.bool(k, k == "dl"); add(Pick(n, on, stay = true) { Library.set("show" to Library.state.settings.show.with(k to !on)) }) }
    add(Rule); add(Pick("إعدادات المكتبة…", icon = Ic.Gear, run = act.settings))
}
// «الترتيب والتصفية»: which order, and which books
private fun orderItems(st: AppState): List<Item> = buildList {
    val s = st.settings; val f = s.filter; val kind = sorts.firstOrNull { it.first == s.sort }?.third ?: "date"; val w = ways.getValue(kind)
    add(Head("الترتيب"))
    for ((k, n, t) in sorts) add(Pick(n, s.sort == k) { Library.set("sort" to k, "dir" to if (s.sort == k) s.dir else if (t == "alpha") "asc" else "desc") })
    add(Rule); add(Head("الاتجاه"))
    val (a, b) = if (kind == "alpha") "asc" to "desc" else "desc" to "asc"
    add(Pick(if (kind == "alpha") w.second else w.first, s.dir == a) { Library.set("dir" to a) }); add(Pick(if (kind == "alpha") w.first else w.second, s.dir == b) { Library.set("dir" to b) })
    add(Rule); add(Head("التصفية"))
    add(Pick("إخفاء الكتب المنتهية", f.bool("hideDone")) { Filters.set("hideDone" to !f.bool("hideDone")) })
    add(More("الصيغة", Ic.File) { (listOf("all" to "الكل") + Format.entries.map { it.key to it.label }).map { (k, n) -> Pick(n, f.str("format", "all") == k) { Filters.set("format" to k) } } })
    add(More("السلاسل", Ic.Shelf) { listOf("all" to "الكل", "series" to "السلاسل فقط", "single" to "بدون سلاسل").map { (k, n) -> Pick(n, f.str("series", "all") == k) { Filters.set("series" to k) } } })
    val g = st.books.flatMap { it.genres }.toSortedSet()
    if (g.isNotEmpty()) add(More("التصنيف", Ic.Tag) { listOf(Pick("كل التصنيفات", f.str("genre").isEmpty()) { Filters.set("genre" to "") }) + g.map { Pick(it, f.str("genre") == it) { Filters.set("genre" to it) } } })
    if (Filters.active(f)) { add(Rule); add(Pick("إظهار كل الكتب", icon = Ic.CloseCircle, danger = true) { Filters.clear() }) }
}
// «كل الكتب ⌄»: by status or by collection, with how many each has
private fun statusItems(st: AppState): List<Item> = buildList {
    val f = st.settings.filter; val cols = st.allCols
    for (k in Filters.shown(st)) add(Pick(Filters.label.getValue(k).tr + " · " + Filters.count(k, st), f.str("col").isEmpty() && f.str("status", "all") == k, Filters.icon[k]) { Filters.set("status" to k, "col" to "") })
    if (cols.isNotEmpty()) { add(Rule); add(Head("مجموعاتك")); for (c in cols.keys.sorted()) add(Pick("$c · ${cols[c]}", f.str("col") == c, Ic.Folder, plain = true) { Filters.set("col" to c, "status" to "all") }) }
}

@Composable private fun NoMatch() = Column(Modifier.fillMaxSize().padding(bottom = 120.dp), Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
    T("ما فيه كتب تطابق البحث أو التصفية.", body(15, color = L.ink2)); JButton("إظهار كل الكتب") { Filters.clear() }
}

@Composable private fun Welcome(act: LibraryActs) = Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 120.dp), Arrangement.spacedBy(18.dp), Alignment.CenterHorizontally) {
    T("جَليس", display(46, Bold, L.primary), Modifier.padding(top = 30.dp)); T("رفّك ينتظر أول كتاب", display(22))
    T("أضف الكتب اللي تقرأها الحين، وكل جلسة ومقطع يعجبك يصير له مكان هنا.", body(15, color = L.ink2), Modifier.padding(horizontal = 24.dp), align = TextAlign.Center, line = 1.6f)
    Column(Modifier.widthIn(max = 560.dp), Arrangement.spacedBy(10.dp)) {
        for ((k, i, t) in listOf<Triple<String, ImageVector, Pair<String, String>>>(Triple("novel", Ic.Globe, "رواية من موقع" to "تصفّح المواقع واختر روايتك"), Triple("scan", Ic.Barcode, "امسح الباركود" to "من ظهر الكتاب"),
            Triple("batch", Ic.Shelf, "مسح متتابع" to "كتاب ورا كتاب، مناسب لمكتبتك الورقية"), Triple("book", Ic.Search, "ابحث أو أضفه يدويًا" to "بالعنوان أو المؤلف"), Triple("backup", Ic.Cloud, "استعادة نسخة احتياطية" to "من ملف صدّرته قبل، من الآيفون أو الأندرويد")))
            Row(Modifier.press { act.welcome(k) }.card(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { Icon(i, 24, L.primary); Column(Modifier.weight(1f)) { T(t.first, body(16, Semi)); T(t.second, body(13, color = L.ink2)) }; Icon(onward, 17, L.ink2) }
    }
}

@Composable private fun Grid(books: List<Book>, n: Int, act: LibraryActs) = BoxWithConstraints {
    val cols = n.coerceIn(2, 4) + if (maxWidth >= 700.dp) 3 else 0; val w = (maxWidth - 32.dp - 14.dp * (cols - 1)) / cols
    LazyVerticalGrid(GridCells.Fixed(cols), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 120.dp + LocalInsets.current.bottom), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        items(books, { it.id }) { b -> Column(Modifier.animateItem().press(label = b.title) { act.open(b) }, Arrangement.spacedBy(4.dp)) {
            Box(Modifier.coverSpot(b.id).dropShadow(Corner.tile, Shadow(9.dp, Color.Black.copy(alpha = 0.28f), offset = DpOffset(0.dp, 6.dp)))) { Cover(b, w / b.coverAspect.toFloat()) }
            Plain(b.title, body(if (cols == 4) 12 else 13.5, Semi), Modifier.padding(top = 4.dp), 2, line = 1.35f); Plain(b.author.ifEmpty { " " }, body(if (cols == 4) 11 else 12, color = L.ink2), lines = 1)
        } }
    }
}

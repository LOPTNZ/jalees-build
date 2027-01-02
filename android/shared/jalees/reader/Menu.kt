package jalees.reader

import androidx.compose.ui.graphics.vector.ImageVector
import jalees.base.*
import jalees.novels.Comments
import jalees.novels.Db
import jalees.novels.Mirrors
import jalees.ui.*

/** Everything the reader's menu can hold. Each sits in its rows, among its round buttons, in «المزيد», or is hidden, where he put it. Kept by its key, the iPhone's own (ReaderMenuEditor.swift). */
enum class Act(val key: String, val icon: ImageVector, val group: Int, private val ar: String, private val book: String? = null, /** how it works, or in which books it shows */ val hint: String? = null, /** round buttons it takes: a pair takes two */ val width: Int = 1) {
    Contents("contents", Ic.List, 0, "المحتويات"), Notebook("notebook", Ic.BookClosed, 0, "دفتر الرواية", "دفتر الكتاب"), Aloud("aloud", Ic.Speaker, 0, "القراءة الصوتية"), Rules("rules", Ic.Swap, 0, "قواعد الاستبدال"), Themes("themes", Ic.Text, 0, "السمات والإعدادات"), Chapters("chapters", Ic.Move, 0, "الفصل السابق والتالي", null, "اضغط الرقم وتنتقل لأي فصل", 2),
    Search("search", Ic.Search, 0, "بحث في الرواية", "بحث في الكتاب"), Theme("theme", Ic.Contrast, 1, "السمة", null, "السمات كلها بضغطة، بدون ما تفتح الإعدادات"), Brightness("brightness", Ic.Sun, 1, "السطوع"), FontSize("fontSize", Ic.Text, 1, "حجم الخط", null, "القائمة تبقى مفتوحة وأنت تكبّر وتصغّر", 2), PageStyle("pageStyle", Ic.Book, 1, "طريقة القراءة"),
    Bookmark("bookmark", Ic.Bookmark, 2, "وقفة"), Guide("guide", Ic.Guide, 2, "دليل السطر"), AutoScroll("autoScroll", Ic.Auto, 2, "تمرير تلقائي"), Lock("lock", Ic.Rotate, 2, "قفل الاتجاه الرأسي", null, "تلقاه أيضًا في إعدادات القراءة"),
    Translate("translate", Ic.Translate, 3, "ترجمة جليس"), Site("site", Ic.Compass, 3, "افتح الفصل في الموقع", null, "في روايات المواقع"), Mirror("mirror", Ic.Redo, 3, "الفصل من مصدر ثاني", null, "لما يكون للرواية مصدر ثاني"), Refetch("refetch", Ic.Refresh, 3, "حمّل الفصل من جديد", null, "في روايات المواقع"), Share("share", Ic.Share, 3, "مشاركة رابط الفصل", null, "في روايات المواقع"), Talk("comments", Ic.Comments, 3, "تعليقات الفصل", null, "في ملوك الروايات، والتعليقات مشغّلة"),
    Reading("reading", Ic.Gear, 4, "إعدادات القراءة"), Customize("customize", Ic.Brush, 4, "تخصيص السمة");
    fun title(epub: Boolean) = if (epub) book ?: ar else ar
    /** an adjustment changes the page behind the menu, and the menu stays open */
    val adjusts get() = this in listOf(Theme, Brightness, FontSize, PageStyle)
    companion object { fun of(k: String) = entries.firstOrNull { it.key == k } }
}
enum class MenuSpot(val key: String, val title: String, val to: String, val icon: ImageVector) { Rows("rows", "الصفوف", "إلى الصفوف", Ic.List), Buttons("buttons", "الأزرار الدائرية", "إلى الأزرار الدائرية", Ic.Grid), More("more", "المزيد", "إلى «المزيد»", Ic.More), Hidden("hidden", "مخفية", "إخفاء", Ic.EyeOff) }

/** The menu as he arranged it. Nothing is kept while it is the default, so a better default reaches whoever never changed it. */
data class MenuLayout(val rows: List<Act>, val buttons: List<Act>, val more: List<Act>, val hidden: List<Act>, /** the tall bar beside the menu that moves through the chapters */ val scrubber: Boolean = false) {
    operator fun get(s: MenuSpot) = when (s) { MenuSpot.Rows -> rows; MenuSpot.Buttons -> buttons; MenuSpot.More -> more; MenuSpot.Hidden -> hidden }
    fun with(s: MenuSpot, l: List<Act>) = when (s) { MenuSpot.Rows -> copy(rows = l); MenuSpot.Buttons -> copy(buttons = l); MenuSpot.More -> copy(more = l); MenuSpot.Hidden -> copy(hidden = l) }
    fun spot(a: Act) = MenuSpot.entries.first { a in this[it] }
    /** to a place, at [at] (its end when none), out of wherever it was */
    fun move(a: Act, to: MenuSpot, at: Int = Int.MAX_VALUE): MenuLayout { var x = this; for (s in MenuSpot.entries) x = x.with(s, x[s] - a); return x.with(to, x[to].toMutableList().apply { add(at.coerceIn(0, size), a) }) }
    /** every item once: one listed twice keeps its first place, one not listed (a later Jalees's) joins its own kind in «المزيد» */
    fun whole(): MenuLayout { val seen = HashSet<Act>(); var x = this; for (s in MenuSpot.entries) x = x.with(s, x[s].filter(seen::add)); for (a in Act.entries) if (a !in seen) { val at = x.more.indexOfFirst { it.group == a.group }; x = x.copy(more = x.more.toMutableList().apply { add(if (at < 0) size else at, a) }) }; return x }
    val json get() = Json.write(jobj("v" to 1, "rows" to rows.map { it.key }, "buttons" to buttons.map { it.key }, "more" to more.map { it.key }, "hidden" to hidden.map { it.key }, "scrubber" to scrubber))
    fun save() = Db.set("reader.menu", if (this == standard) null else json)
    companion object { const val ROWS = 8; const val SLOTS = 5
        val standard = MenuLayout(listOf(Act.Contents, Act.Notebook, Act.Aloud, Act.Rules, Act.Themes, Act.Chapters), listOf(Act.Search, Act.Theme, Act.Brightness), listOf(Act.Translate, Act.Bookmark, Act.Guide, Act.AutoScroll, Act.FontSize, Act.PageStyle, Act.Site, Act.Mirror, Act.Refetch, Act.Share, Act.Talk, Act.Reading, Act.Customize), listOf(Act.Lock))
        fun of(s: String?): MenuLayout { val o = s?.let(Json::obj) ?: return standard; fun l(k: String): List<Act> { return o.strs(k).mapNotNull(Act::of) }; return MenuLayout(l("rows"), l("buttons"), l("more"), l("hidden"), o.bool("scrubber")).whole() }
        fun load() = of(Db.get("reader.menu"))
        /** the round buttons that fit beside «المزيد», and the ones that go into it */
        fun fit(l: List<Act>): Pair<List<Act>, List<Act>> { var used = 0; return l.partition { a -> (used + a.width <= SLOTS).also { if (it) used += a.width } } }
    }
}

/** How pages move, as the menu offers it: a novel's five ways, or an EPUB's three. */
class PageStyle(val name: String, val icon: ImageVector, val on: Boolean, val pick: () -> Unit)
fun Reader.styles(): List<PageStyle> { val p = s.prefs; return if (epub) listOf(Triple("continuous", "تمرير متصل", Ic.ChevronDown), Triple("chapter", "تمرير لكل قسم", Ic.File), Triple("paged", "تقليب", Ic.Book)).map { (m, n, i) -> PageStyle(n, i, p.epubMode == m) { s.set { it.copy(epubMode = m) } } }
    else listOf(listOf("continuous", "", "تمرير متصل"), listOf("chapter", "", "تمرير لكل فصل"), listOf("paged", "slide", "تقليب: سحب"), listOf("paged", "curl", "تقليب: طي"), listOf("paged", "fade", "تقليب: تلاشي")).zip(listOf(Ic.ChevronDown, Ic.File, Ic.Move, Ic.Book, Ic.Contrast)).map { (x, i) -> val (m, a, n) = x; PageStyle(n, i, p.mode == m && (a.isEmpty() || p.anim == a)) { s.set { it.copy(mode = m, anim = a.ifEmpty { it.anim }) } } } }

/** Whether it has something to do in this book. */
fun Reader.offers(a: Act) = when (a) { Act.Site, Act.Refetch, Act.Share -> novel.fromSite; Act.Mirror -> novel.fromSite && Mirrors.of(novel.id).isNotEmpty(); Act.Talk -> Comments.supported(novel.source) && s.prefs.comments; Act.Chapters -> chapters.size > 1; Act.Aloud -> host.speaker != null;  else -> true }
fun Reader.isOn(a: Act) = when (a) { Act.Bookmark -> marked; Act.Guide -> guide; Act.AutoScroll -> auto != null; Act.Lock -> locked; else -> false }
/** the small number beside a row's words */
fun Reader.detail(a: Act): String? = when (a) { Act.Contents -> Words.pct((index + 1.0) / maxOf(1, chapters.size)); Act.Notebook -> notes.takeIf { it > 0 }?.toString(); Act.Rules -> Replacer.rules("${novel.id}").count { it.on }.takeIf { it > 0 }?.toString(); Act.PageStyle -> styles().firstOrNull { it.on }?.name; else -> null }
/** what he kept from this book: a quote's highlight counts as the quote */
val Reader.notes: Int get() { val b = jalees.data.Library.state.book(book) ?: return 0; return jalees.data.NoteKind.entries.sumOf { b.items(it).size } + b.chars.size.let { if (jalees.data.NoteKind.Char in jalees.data.NoteKind.entries && b.items(jalees.data.NoteKind.Char).isNotEmpty()) 0 else it } + b.marks.count { it.str("item").isEmpty() } }
fun Reader.act(a: Act) { if (!a.adjusts) closeOver(); when (a) { Act.Contents -> ReaderSheets.contents(this); Act.Notebook -> ReaderSheets.notebook(this); Act.Aloud -> aloud(); Act.Rules -> ReaderSheets.rules(this, ""); Act.Themes -> ReaderSheets.themes(this); Act.Chapters -> ReaderSheets.goTo(this); Act.Search -> ReaderSheets.search(this); Act.Bookmark -> bookmark(); Act.Guide -> toggleGuide(); Act.AutoScroll -> toggleAuto(); Act.Lock -> toggleLock()
    Act.Translate -> jalees.gemini.TranslationSheets.open(novel, now); Act.Site -> now?.let { host.site(it.url) }; Act.Mirror -> fromMirror(); Act.Refetch -> refetch(); Act.Share -> now?.let { host.share("${novel.title} · ${it.line}\n${it.url}") }; Act.Talk -> openComments(); Act.Reading -> ReaderSheets.reading(this); Act.Customize -> ReaderSheets.customize(this); else -> {} } }
/** an adjustment's choices */
fun Reader.choices(a: Act): List<Item> = when (a) { Act.Theme -> s.themes.map { t -> Pick(t.name, t.id == s.id, stay = true) { s.select(t.id) } }; Act.Brightness -> { val b = host.bright; val l = listOf(1f, 0.75f, 0.5f, 0.3f, 0.15f, 0.05f); val near = l.minBy { Math.abs(it - b) }; l.map { x -> Pick(Words.pct(x.toDouble()), x == near, stay = true) { host.bright = x } } }
    Act.FontSize -> { val n = s.theme.size.toInt(); ((14..36 step 2) + n).toSortedSet().map { x -> Pick("$x", x == n, stay = true) { s.edit { it.copy(size = x.toDouble()) } } } }; else -> styles().map { p -> Pick(p.name, p.on, p.icon, stay = true, run = p.pick) } }
/** «المزيد»: what the menu had no room for, then what he put there, a line between kinds; «خصّص القائمة» always last */
fun Reader.moreItems(spill: List<Act>, l: MenuLayout): List<Item> = buildList { var last = -1; for (a in (spill + l.more).filter(::offers)) { if (last >= 0 && last != a.group) add(Rule); last = a.group
    if (a == Act.Chapters) { add(Pick("الفصل التالي", icon = Ic.Next) { closeOver(); turn(1) }); add(Pick("الفصل السابق", icon = Ic.Previous) { closeOver(); turn(-1) }); add(Pick("اذهب لفصل…", icon = Ic.Hash) { act(a) }) } else if (a.adjusts) add(More(a.title(epub), a.icon) { choices(a) }) else add(Pick(a.title(epub), isOn(a), a.icon) { act(a) }) }; add(Rule); add(Pick("خصّص القائمة", icon = Ic.Sliders) { closeOver(); ReaderSheets.arrange(this@moreItems) }) }


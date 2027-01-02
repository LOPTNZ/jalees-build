package jalees.data

import jalees.base.*

// The library's things, each over its own JSON (Models.swift): fields this version does not know are kept as they are. All are
// values: to change a book is to make a new one from it (edit), so a screen knows by the value whether anything changed.

enum class Status(val key: String, val label: String) {
    Want("want", "أريد قراءته"), Reading("reading", "أقرأه الآن"), Done("done", "أنهيته"), Dnf("dnf", "تركته"), Paused("paused", "وقفت مؤقتًا");
    companion object { fun of(k: String) = entries.firstOrNull { it.key == k } ?: Want }
}

enum class Format(val key: String, val label: String) {
    Physical("physical", "ملموس"), Ebook("ebook", "إلكتروني"), Audio("audio", "صوتي"), Web("web", "رواية ويب");
    companion object { fun of(k: String) = entries.firstOrNull { it.key == k } ?: Physical }
}

data class Volume(val raw: JObj) {
    val id get() = raw.str("id")
    val title get() = raw.str("title")
    /** in the book's unit; null when unknown */
    val total: Double? get() = raw.optNum("total")?.takeIf { it > 0 }
    companion object { fun blank() = Volume(jobj("id" to uid(), "title" to "", "total" to null)) }
}

/** What ties a library book to a novel in the novels' database. */
data class NovelLink(val raw: JObj) {
    val novelID get() = raw.int("id")
    val site get() = raw.str("site")
    val total get() = raw.int("total")
    val read get() = raw.int("read")
    val unread get() = raw.int("unread")
    val cur get() = raw.int("cur", -1)
    val curLabel get() = raw.str("curLabel")
    val ongoing get() = raw.bool("ongoing")
    val isEpub get() = site == "epub"
    val curNum get() = raw.str("curNum")
    val lastNum get() = raw.str("lastNum")
    val place get() = raw.int("place")
    val loc get() = raw.int("loc")
    val saved get() = raw.int("saved")
    val savedUnread get() = raw.int("savedUnread")
}

data class Book(val raw: JObj) {
    val id get() = raw.str("id")
    val title get() = raw.str("title")
    val author get() = raw.str("author")
    val lang get() = raw.str("lang", "ar")
    val translated get() = raw.bool("translated")
    val origLang get() = raw.str("origLang", "en")
    val translator get() = raw.str("translator")
    val narrator get() = raw.str("narrator")
    val structure get() = raw.str("structure", "volume")
    val format get() = Format.of(raw.str("format", "physical"))
    val audioBy get() = raw.str("audioBy", "time")
    val speed get() = raw.num("speed", 1.0)
    val series get() = raw.bool("series")
    val volumes: List<Volume> by lazy(LazyThreadSafetyMode.PUBLICATION) { raw.objs("volumes").map(::Volume) }
    val ongoing get() = raw.bool("ongoing")
    val vi get() = raw.int("vi")
    val pos get() = raw.num("pos")
    val status get() = Status.of(raw.str("status", "want"))
    val genres get() = raw.strs("genres")
    val cols get() = raw.strs("cols")
    val cover get() = raw.optStr("cover")?.takeIf { it.isNotEmpty() }
    val coverRatio get() = raw.optNum("coverRatio")
    val spine get() = raw.optStr("spine")?.takeIf { it.isNotEmpty() }
    val spineRatio get() = raw.optNum("spineRatio")
    /** average colour of the cover as [h, s, l] */
    val color: List<Double>? get() = raw.arr("color").mapNotNull { (it as? Number)?.toDouble() }.takeIf { it.size == 3 }
    val hue get() = raw.num("hue", 160.0)
    val dims get() = raw.optObj("dims")
    val start get() = raw.optNum("start")
    val finish get() = raw.optNum("finish")
    val rating get() = raw.num("rating")
    val review get() = raw.str("review")
    val moods get() = raw.strs("moods")
    val pace get() = raw.str("pace")
    val readNo get() = raw.int("readNo", 1)
    val history get() = raw.objs("history")
    val target get() = raw.str("target")
    val platform get() = raw.str("platform")
    val link get() = raw.str("link")
    val isbn get() = raw.str("isbn")
    val purchase get() = raw.obj("purchase")
    val loan get() = raw.obj("loan")
    val chars: List<Person> by lazy(LazyThreadSafetyMode.PUBLICATION) { raw.objs("chars").map(::Person) }
    val added get() = raw.num("added")
    val opened get() = raw.num("opened")
    val novel: NovelLink? get() = raw.optObj("novel")?.let(::NovelLink)?.takeIf { it.novelID > 0 }
    val isNovel get() = novel != null
    val marks get() = raw.objs("marks")
    val bmarks get() = raw.objs("bmarks")
    fun items(k: NoteKind) = raw.objs(k.listKey).map(::Note)

    fun edit(vararg p: Pair<String, Any?>) = Book(raw.with(*p))

    // what follows from them (Logic.swift)
    val isAudio get() = format == Format.Audio
    val unit get() = if (isAudio) (if (audioBy == "time") Measure.Min else Measure.Chapter) else when (structure) { "volume" -> Measure.Page; "sections" -> Measure.Section; else -> Measure.Chapter }
    val verbs get() = if (isAudio) Verbs.listen else Verbs.read
    val curVolume get() = volumes.getOrNull(vi.coerceIn(0, maxOf(0, volumes.size - 1)))
    val allKnown get() = volumes.all { it.total != null }
    val sumTotal get() = volumes.sumOf { it.total ?: 0.0 }
    val doneUnits get() = volumes.take(vi.coerceIn(0, volumes.size)).sumOf { it.total ?: 0.0 } + pos
    /** 0…1, null when a total is unknown */
    val pct: Double? get() = if (status == Status.Done) 1.0 else if (!allKnown) null else sumTotal.let { if (it > 0) (doneUnits / it).coerceIn(0.0, 1.0) else null }
    fun uv(n: Double) = if (unit.time) Words.hm(n) else Words.n0(n)
    val posLabel: String get() {
        novel?.let { if (it.curNum.isNotEmpty()) return unit.abbr + " " + it.curNum + " / " + it.lastNum }
        val v = curVolume; val p = uv(pos) + (v?.total?.let { " / " + uv(it) } ?: "")
        val vol = "المجلد ${vi + 1}" + if (v?.title.isNullOrEmpty()) "" else " · " + v?.title
        if (unit.time) return (if (series) "$vol · " else "") + p
        if (series) return vol + " · " + unit.abbr + " " + p
        return unit.abbr + " " + p + if (v?.total == null && ongoing) " · مستمرة" else ""
    }
    val shortPos: String get() {
        novel?.let { if (it.curNum.isNotEmpty()) return it.curNum + "/" + it.lastNum }
        return (if (series) "م${vi + 1} · " else "") + uv(pos) + "/" + (curVolume?.total?.let(::uv) ?: "؟")
    }
    val coverAspect get() = (coverRatio ?: 0.66).coerceIn(0.5, 0.78)
    val hasDownloads get() = novel?.let { !it.isEpub && it.saved > 0 } ?: false
}

data class Session(val raw: JObj) {
    val id get() = raw.str("id")
    val bookId get() = raw.str("bookId")
    val start get() = raw.num("start")
    val minutes get() = raw.num("minutes")
    val units get() = raw.num("units")
    val unit get() = raw.str("unit", "page")
    val vi get() = raw.int("vi")
    val read get() = raw.int("read", 1)
}

enum class NoteKind(val key: String, val listKey: String, val label: String, val the: String, val dis: String) {
    Quote("quote", "quotes", "اقتباس", "الاقتباس", "هذا الاقتباس"), Thought("thought", "thoughts", "فكرة", "الفكرة", "هذه الفكرة"),
    Info("info", "infos", "معلومة", "المعلومة", "هذه المعلومة"), Word("word", "words", "كلمة", "الكلمة", "هذه الكلمة"),
    Char("char", "chars", "شخصية", "الشخصية", "هذه الشخصية")
}

/** «معلومة»: what a piece of information is about, each kind in its own colour (Settings changes them). */
enum class InfoType(val key: String, val label: String, val color: String) {
    World("world", "عالم ومكان", "green"), Power("power", "نظام القوة", "purple"), Org("org", "منظمة وطائفة", "blue"),
    Event("event", "حدث وتاريخ", "orange"), Hint("hint", "تلميح ما فهمته", "pink"), General("general", "عامة", "gray");
    companion object { fun of(k: String) = entries.firstOrNull { it.key == k } ?: General }
}

/** The named highlight colours: the owner gives each a meaning. */
enum class MarkColor(val key: String, val hex: String, val plain: String) {
    Yellow("yellow", "#f5c84c", "أصفر"), Green("green", "#6fcf7c", "أخضر"), Blue("blue", "#5aa9f0", "أزرق"), Pink("pink", "#f07fb4", "وردي"),
    Purple("purple", "#a98bf0", "بنفسجي"), Orange("orange", "#f2994a", "برتقالي"), Red("red", "#eb5757", "أحمر"), Gray("gray", "#a7a7a7", "رمادي");
    companion object { fun of(k: String) = entries.firstOrNull { it.key == k } ?: Yellow }
}

/** A quote, thought, fact or word (each kind uses its own fields; all are kept). */
data class Note(val raw: JObj) {
    val id get() = raw.str("id")
    val at get() = raw.num("at")
    val text get() = raw.str("text")
    val word get() = raw.str("word")
    val meaning get() = raw.str("meaning")
    val passage get() = raw.str("passage")
    val loc get() = raw.optNum("loc")
    val vol get() = raw.int("vol")
    val read get() = raw.int("read", 1)
    val img get() = raw.optStr("img")?.takeIf { it.isNotEmpty() }
    val fav get() = raw.bool("fav")
    /** where it was taken in a web novel or EPUB: {ch, p, s, label} */
    val nv get() = raw.optObj("nv")
}

/** A character of a book. */
data class Person(val raw: JObj) {
    val id get() = raw.str("id")
    val name get() = raw.str("name")
    val alias get() = raw.str("alias")
    val role get() = raw.str("role")
    val desc get() = raw.str("desc")
    val photo get() = raw.optStr("photo")?.takeIf { it.isNotEmpty() }
    val first get() = raw.optNum("first")
    val firstVol get() = raw.int("firstVol")
    val gender get() = raw.str("gender")
    val rel get() = raw.objs("rel")
    val custom get() = raw.objs("custom")
    val at get() = raw.num("at")
}

data class Settings(val raw: JObj) {
    val view get() = raw.str("view", "carousel")
    val carStyle get() = raw.str("carStyle", "stack")
    val sort get() = raw.str("sort", "lastRead")
    val dir get() = raw.str("dir", "desc")
    val filter get() = raw.obj("f")
    val show get() = raw.obj("show")
    val cols get() = raw.int("cols", 3)
    val shelfTheme get() = raw.str("shelfTheme", "walnut")
    val lights get() = raw.bool("lights")
    val spineUp get() = raw.bool("spineUp")
    val theme get() = raw.str("theme", "system")
    val accent get() = raw.str("accent", "teal")
    val fs get() = raw.str("fs", "m")
    fun edit(vararg p: Pair<String, Any?>) = Settings(raw.with(*p))
    companion object {
        fun defaults(): JObj = jobj(
            "view" to "carousel", "carStyle" to "stack", "sort" to "lastRead", "dir" to "desc",
            "f" to jobj("status" to "all", "hideDone" to false, "format" to "all", "genre" to "", "series" to "all", "col" to ""),
            "show" to jobj("prog" to false, "stars" to false, "badge" to false, "shelfBadge" to true, "dl" to true),
            "cols" to 3, "dimMode" to "handles", "shelfTheme" to "walnut", "lights" to false, "spineUp" to false,
            "review" to "srs", "spoilers" to true, "sessCover" to false, "wake" to true, "sound" to "rain",
            "remind" to jobj("on" to false, "time" to "21:00"), "theme" to "system", "accent" to "teal", "fs" to "m", "gbKey" to "")
    }
}

/** The whole library. */
data class AppState(val books: List<Book>, val sessions: List<Session>, val settings: Settings, val rest: JObj) {
    constructor(o: JObj) : this(o.objs("books").map(::Book), o.objs("sessions").map(::Session), Settings(o.obj("set")), o.without("books", "sessions", "set"))
    val json: JObj get() = rest.with("books" to books.map { it.raw }, "sessions" to sessions.map { it.raw }, "set" to settings.raw)
    val lastBook get() = rest.optStr("lastBook")
    val demo get() = rest.bool("demo")
    val timer get() = rest.optObj("timer")
    val shelf get() = rest.optObj("shelf")
    val ach get() = rest.obj("ach")
    val daily get() = rest.obj("goals").int("daily", 30)
    val yearGoal get() = rest.obj("goals").int("year", 12)
    private val byId: Map<String, Book> by lazy(LazyThreadSafetyMode.PUBLICATION) { books.associateBy { it.id } }
    fun book(id: String?) = id?.let { byId[it] }
    fun editRest(vararg p: Pair<String, Any?>) = copy(rest = rest.with(*p))
    fun editBook(id: String, f: (Book) -> Book) = copy(books = books.map { if (it.id == id) f(it) else it })

    private val minutesByDay: Map<String, Double> by lazy(LazyThreadSafetyMode.PUBLICATION) { HashMap<String, Double>().apply { for (s in sessions) merge(Words.dkey(s.start), s.minutes, Double::plus) } }
    fun minutesOn(day: String) = minutesByDay[day] ?: 0.0
    val daysRead: Map<String, Double> get() = minutesByDay
    val todayMin get() = minutesOn(Words.dkey(now()))

    fun sessionsOf(id: String, read: Int? = null) = sessions.filter { it.bookId == id && (read == null || it.read == read) }
    fun lastTs(b: Book): Double { val t = maxOf(b.opened, sessions.maxOfOrNull { if (it.bookId == b.id) it.start else 0.0 } ?: 0.0); return if (t > 0) t else b.added }
    fun speed(l: List<Session>, u: Measure): Double? { var m = 0.0; var p = 0.0; for (s in l) if (s.unit == u.key) { m += s.minutes; p += s.units }; return if (m >= 5 && p > 0) p / (m / 60) else null }
    fun speedFor(b: Book) = speed(sessionsOf(b.id), b.unit) ?: speed(sessions, b.unit)
    fun remainUnits(b: Book) = if (b.allKnown) maxOf(0.0, b.sumTotal - b.doneUnits) else null
    /** minutes left at your speed */
    fun estRemain(b: Book): Double? {
        val r = remainUnits(b) ?: return null; val sp = speedFor(b)
        return if (sp != null) r / sp * 60 else if (b.unit.time) r / (if (b.speed > 0) b.speed else 1.0) else null
    }
    /** When you would finish at your pace of the last 21 days. */
    fun estFinish(b: Book): Double? {
        val r = remainUnits(b) ?: return null
        if (r <= 0 || b.status != Status.Reading) return null
        val since = now() - 21 * DAY
        val perDay = sessionsOf(b.id, b.readNo).filter { it.start >= since }.sumOf { it.units } / 21
        return if (perDay > 0) now() + Math.ceil(r / perDay) * DAY else null
    }
    fun lastBookId(): String? = timer?.str("bookId")?.takeIf { book(it) != null } ?: lastBook?.takeIf { book(it) != null } ?: books.maxByOrNull { lastTs(it) }?.id

    /** What the library shows: the filters, the search, the order. */
    fun libList(query: String = ""): List<Book> {
        val f = settings.filter; val q = Words.norm(query)
        val fs = f.str("status", "all"); val fmt = f.str("format", "all"); val genre = f.str("genre"); val col = f.str("col"); val ser = f.str("series", "all"); val hide = f.bool("hideDone")
        val list = books.filter { b ->
            when {
                fs == "lent" -> if (!(b.format == Format.Physical && (b.loan.bool("lent") || b.loan.bool("borrowed")))) return@filter false
                fs == "dl" -> if (!b.hasDownloads) return@filter false
                fs != "all" && b.status.key != fs -> return@filter false
            }
            if (hide && b.status == Status.Done && fs != "done") return@filter false
            if (fmt != "all" && b.format.key != fmt) return@filter false
            if (genre.isNotEmpty() && genre !in b.genres) return@filter false
            if (col.isNotEmpty() && col !in b.cols) return@filter false
            if (ser == "series" && !b.series || ser == "single" && b.series) return@filter false
            q.isEmpty() || q in Words.norm((listOf(b.title, b.author, b.translator, b.narrator) + b.cols + b.genres).joinToString(" "))
        }
        val asc = settings.dir == "asc"
        if (settings.sort == "title" || settings.sort == "author") {
            val col2 = java.text.Collator.getInstance(java.util.Locale("ar"))
            val keyed = list.associate { it.id to Words.norm(if (settings.sort == "title") it.title else it.author) }
            val c = Comparator<Book> { x, y -> col2.compare(keyed[x.id], keyed[y.id]) }
            return list.sortedWith(if (asc) c else c.reversed())   // (sorted keeps the library's own order between equals)
        }
        val latest = HashMap<String, Double>(); for (s in sessions) if (s.start > (latest[s.bookId] ?: 0.0)) latest[s.bookId] = s.start
        fun n(b: Book): Double = when (settings.sort) {
            "added" -> b.added; "started" -> b.start ?: 0.0; "finished" -> b.finish ?: 0.0; "progress" -> b.pct ?: -1.0; "rating" -> b.rating; "length" -> b.sumTotal
            else -> maxOf(b.opened, latest[b.id] ?: 0.0).let { if (it > 0) it else b.added }
        }
        return if (asc) list.sortedBy(::n) else list.sortedByDescending(::n)
    }

    val allCols: Map<String, Int> get() = LinkedHashMap<String, Int>().apply { for (b in books) for (c in b.cols) merge(c, 1, Int::plus) }

    /** The line under a book's title. */
    fun statusText(b: Book): String {
        if (timer?.str("bookId") == b.id) return b.verbs.sess.tr + " جارية".tr
        b.novel?.let { n -> if (b.status == Status.Reading && !n.isEpub) {
            if (n.unread > 0) return Words.cnt(n.unread, listOf("فصل ما قرأته", "فصلان ما قرأتهما", "فصول ما قرأتها", "فصلًا ما قرأته"))
            if (n.ongoing) return "ملحّق بآخر فصل"
        } }
        fun p() = b.pct?.let { " · " + Words.pct(it) } ?: ""
        return when (b.status) {
            Status.Want -> "لم تبدأ بعد"
            Status.Done -> "أنهيته".tr + if (b.rating > 0) " · " + Words.stars(b.rating) else ""
            Status.Dnf -> "تركته"
            Status.Paused -> "وقفت مؤقتًا".tr + p()
            Status.Reading -> (if (b.isAudio) "تستمع له" else "تقرأه").tr + p() + if (b.readNo > 1) " · " + "القراءة ${Words.ord(b.readNo)}".tr else ""
        }
    }

    /** The main button's words. */
    fun readLabel(b: Book): String {
        b.novel?.let { return if (it.curLabel.isEmpty()) "ابدأ القراءة" else "تابع · " + it.curLabel }
        if (timer?.str("bookId") == b.id) return "العودة للجلسة"
        if (b.status == Status.Done) return b.verbs.again
        return if (b.status == Status.Reading || b.pos > 0) b.verbs.cont else b.verbs.start
    }
}

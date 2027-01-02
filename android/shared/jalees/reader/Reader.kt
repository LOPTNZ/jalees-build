package jalees.reader

import jalees.gemini.ReadAloud
import jalees.gemini.Translation
import jalees.gemini.TranslationSheets
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import jalees.base.*
import jalees.data.*
import jalees.novels.*
import jalees.library.typedNumber
import jalees.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The reading page on the screen (Wird/www/reader/reader.html, the iPhone's own), drawn by the phone. What it says comes back as {t: …} (see reader.js). */
interface Page {
    @Composable fun View(m: Modifier)
    /** runs it in the page, its names being its arguments */
    fun call(js: String, vararg a: Pair<String, Any?>)
    suspend fun ask(js: String, vararg a: Pair<String, Any?>): Any?
    /** what the finger does: «scroll», pages that «slide» with it, or «still» (they are turned by taps and swipes) */
    fun moves(how: String)
    /** the page as it stands on the screen, for a page that folds over; null where it can't be taken */
    suspend fun shot(): androidx.compose.ui.graphics.ImageBitmap? = null
    fun close()
}

/** The reader: a novel's (or an EPUB's) chapters, one after another, and everything done while reading (ReaderViewController.swift). Its screen is ReaderScreen.kt. */
@Stable class Reader(val novel: Novel, book0: String, at: Int?, private var start: JObj?) {
    var book by mutableStateOf(book0.ifEmpty { novel.book }.takeIf { Library.state.book(it) != null } ?: ""); private set
    var chapters by mutableStateOf(Novels.chapters(novel.id)); private set
    var index by mutableIntStateOf((at ?: chapters.indexOfFirst { it.id == novel.curChapter }).coerceIn(0, maxOf(0, chapters.size - 1))); private set
    val page: Page = host.page(::said); private var ready = false
    /** the page is laid out and may be seen */
    var seen by mutableStateOf(false); private set
    val epub get() = novel.source == "epub"
    val s get() = ReaderSettings
    val mode get() = if (epub) s.prefs.epubMode else s.prefs.mode
    val paged get() = mode == "paged"
    val now get() = chapters.getOrNull(index)
    /** the book reads right to left, whatever the app's language is (the page tells it) */
    var rtl by mutableStateOf(true); private set

    // what is over the page
    var chrome by mutableStateOf(false); private set
    var menu by mutableStateOf(false)
    /** the selected words' place, and whether they are the chapter's (or a comment's) */
    var selected by mutableStateOf<Pair<Rect, Boolean>?>(null)
    private var selecting = false
    /** a highlight pressed: its bar, by its place */
    var held by mutableStateOf<Pair<JObj, Rect>?>(null)
    var toast: (String) -> Unit = { Toasts.shared.say(it) }
    fun show(on: Boolean) { if (on == chrome) return; chrome = on; if (on) { val t = trail.settle(secs()); if (t != trail) { trail = t; saveTrail() } } else menu = false }
    fun closeOver() { menu = false; held = null; if (selected != null) { selected = null; page.call("JR.clearSelection()") } }

    // where he is, as the page says it
    var last by mutableStateOf<JObj>(emptyMap()); private set
    var known by mutableStateOf(false); private set
    private var token = 0; private val onPage = HashSet<Int>(); private var jumped = 0.0; private var turning = false

    /** what of the screen the clock and the phone's own buttons take, told to the page (before it is ready there is nobody to tell) */
    fun edges(top: Float = above, bottom: Float = below) { above = top; below = bottom; if (ready) page.call("(function(a,b){var d=document.documentElement;d.style.setProperty('--sat',a+'px');d.style.setProperty('--sab',b+'px');d.classList.toggle('keys',b>=40)})(a,b)", "a" to top, "b" to bottom) }
    private var above = 0f; private var below = 0f
    private fun theme() { if (!ready) return; page.moves(if (!paged) "scroll" else if (s.prefs.anim == "slide") "slide" else "still")
        page.call("JR.setPrefs(p)", "p" to s.theme.css + s.prefs.css + mapOf("mode" to mode) + if (Comments.supported(novel.source)) emptyMap() else mapOf("comments" to false))
        page.call("(function(c){var s=document.getElementById('uf');if(!s){s=document.createElement('style');s.id='uf';document.head.appendChild(s)}s.textContent=c})(c)", "c" to s.fontCss); names() }

    /** everything the page needs to draw one chapter */
    private suspend fun payload(i: Int): JObj { val c = chapters[i]; val own = Novels.text(c, novel.source); /* in Jalees's translation, where the novel is read in it and this chapter has one */ val t = Translation.shown(own, c); val arabic = t !== own; inArabic = if (arabic) inArabic + c.id else inArabic - c.id; if (!c.saved) chapters = chapters.map { if (it.id == c.id) it.copy(saved = true) else it }; val w = t.words
        return jobj("id" to c.id, "label" to c.label.tr, "title" to if (arabic && t.title.isNotEmpty() || epub && Epub.whole(t)) t.title else title(c, t), "paras" to withContext(Dispatchers.Default) { Replacer.apply(t.paras, novel.id) }, "words" to w, "minutes" to maxOf(1, Math.round(w / 220.0).toInt()), "next" to chapters.getOrNull(i + 1)?.line, "prev" to chapters.getOrNull(i - 1)?.let { "السابق · ".tr + it.line }, "took" to if (c.read) took(c.id) else null,
            "removed" to if (t.removed > 0) Words.cnt(t.removed, listOf("سطر واحد", "سطرين", "أسطر", "سطرًا")) else null, "comments" to if (Comments.supported(novel.source)) 0 else null, "breaks" to t.breaks, "pics" to ChapterPictures.forPage(own.paras, c.url).ifEmpty { null }, "marks" to marksOf(c.id)).filterValues { it != null } }
    private fun title(c: Chapter, t: Text) = if (!c.numbered) "" else c.title.ifEmpty { t.title.replace(Regex("^\\s*(الفصل|فصل)\\s*[\\d٠-٩]+\\s*[-–—:：.]?\\s*"), "") }

    /** A chapter on the page. [come]: he came to it (the next one, one from the contents), so one read to its end opens at its start; else where it was left. */
    fun open(i: Int, place: JObj? = null, again: Boolean = false, come: Boolean = false) { val c = chapters.getOrNull(i) ?: return; val p = place ?: (if (come) Novels.opening(c) else Novels.placeIn(c.id))?.let { jobj("p" to it.first, "o" to it.second) }
        index = i; last = emptyMap(); known = false; if (landing) { landing = false; trail = trail.land(c.id, secs()) }; val mine = ++token; closeOver(); if (!c.saved || again) { page.call("JR.state('loading', title, '')", "title" to c.label.tr); seen = true }
        Novels.place(novel.id, c.id, p?.int("p") ?: 0, p?.num("o") ?: 0.0); opened(c.id)
        ui.launch { try { if (again) Novels.text(c, novel.source, again = true); val o = payload(i); if (mine != token) return@launch; onPage.clear(); onPage.add(c.id); page.call("JR.load(ch, pos)", "ch" to o, "pos" to p); learn(c); asRead(i); Novels.prepare(i, chapters, novel.source, s.prefs.ahead) }
            catch (e: CancellationException) { throw e } catch (e: Exception) { if (mine == token) { page.call("JR.state('error', title, detail)", "title" to "ما انفتح {}".put(c.label.tr), "detail" to ((e as? NovelError)?.say ?: "تعذّر الاتصال بالموقع").tr); seen = true } } } }
    /** the chapter drawn again where it is being read (a rule changed, its text came anew) */
    fun again() { val c = now ?: return; open(index, if (last.int("id") == c.id) jobj("p" to last.int("p"), "o" to last.num("o")) else null) }
    // ترجمة جليس

    /** the chapters on the page shown in Jalees's translation */
    var inArabic by mutableStateOf(emptySet<Int>()); private set
    /** «الأصل» while the translation shows, «الترجمة» while there is one to show, how far it is while one is being made */
    val trWord: String? get() { Translation.turn; val c = now ?: return null; Translation.working[c.id]?.let { return Words.pct(it) }; if (c.id in inArabic) return "الأصل"; return if (Translation.has(c.id)) (if (Translation.isArabic(Novels.stored(c.id)?.paras ?: emptyList())) "المدقّق" else "الترجمة") else null }
    /** something of the translation changed: the names again, and the page where what it shows changed */
    fun retold() { names(); val c = now ?: return; val want = Translation.on(novel.id) && Translation.has(c.id); if (want || c.id in inArabic) again() }
    /** the original and the translation, one for the other, at the same paragraph */
    fun flip() { val c = now ?: return; if (c.id in Translation.working) return; Translation.setOn(novel.id, c.id !in inArabic); host.tick(); again() }
    private fun asRead(i: Int) { val c = chapters.getOrNull(i) ?: return; if (!Translation.on(novel.id)) return; ui.launch { try { if (Translation.asRead(c, chapters.getOrNull(i + 1), novel) && now?.id == c.id) again() } catch (e: NovelError) { toast(e.say) } } }
    private fun learn(c: Chapter) { ui.launch { val g = SceneLines.learn(c, novel) ?: return@launch; if (c.id !in onPage) return@launch; if (g.text && now?.id == c.id) open(index) else if (g.breaks.isNotEmpty()) page.call("JR.breaks(id, list)", "id" to c.id, "list" to g.breaks) } }
    /** the page asks for the chapter after one it holds, or before it */
    private fun need(next: Boolean, id: Int) { val at = chapters.indexOfFirst { it.id == id }; val j = if (next) at + 1 else at - 1; val c = chapters.getOrNull(j) ?: return; if (at < 0 || !onPage.add(c.id)) return
        ui.launch { val o = try { payload(j) } catch (e: CancellationException) { throw e } catch (_: Exception) { onPage.remove(c.id); return@launch }; if (c.id !in onPage) return@launch; page.call(if (next) "JR.append(ch)" else "JR.prepend(ch)", "ch" to o); learn(c); Novels.prepare(j, chapters, novel.source, s.prefs.ahead) } }

    // what the page says

    private fun rect(o: JObj?) = Rect(o?.num("x")?.toFloat() ?: 0f, o?.num("y")?.toFloat() ?: 0f, ((o?.num("x") ?: 0.0) + (o?.num("w") ?: 0.0)).toFloat(), ((o?.num("y") ?: 0.0) + (o?.num("h") ?: 0.0)).toFloat())
    fun said(o: JObj) { when (o.str("t")) {
        "ready" -> { ready = true; edges(); if (Lang.english) page.call("JR.lang(d)", "d" to listOf("ملاحظة", "عدد الكلمات {}", "التعليقات", "الفصل التالي", "وصلت لآخر فصل منشور", "نظّفنا {} من إضافات الموقع", "حاول مرة ثانية", "قارئ", "تعليقات أقدم ({})", "افتحها في الموقع بأسماء أصحابها", "أجيب التعليقات", "ما فيه تعليقات على هالفصل.", "حرّك دليل السطر", "أجيب الأقدم", "ردًا على {}").associateWith { it.tr } + mapOf("__en" to true)); theme(); open(index, start, come = start == null); start = null }
        // (the phone took the page's memory back while it was away: made again where he was)
        "lost" -> { ready = false; val c = last; Readers.open(novel.id, book, index, null, c.int("p")) }
        "loaded" -> { seen = true; names(); if (guide) guideOn() }
        "pos" -> { clock.touch(); val id = o.int("id"); val i = chapters.indexOfFirst { it.id == id }; if (i < 0) return
            // continuous reading moved into another chapter: the one before it is read (scrolled through, not swiped past)
            if (i != index) { if (i > index && secs() - jumped > 1.5) read(index); index = i; opened(id) }
            last = o; known = true; Novels.place(novel.id, id, o.int("p"), o.num("o")); if (o.bool("end")) { read(index); sayTook(id) } }
        "tap" -> { clock.touch(); if (held != null || menu) { closeOver(); return }; if (ReadAloud.reader === this && o["pp"] != null) { ReadAloud.from(o.int("pid"), o.int("pp")); return }; val x = o.num("x", 0.5); if (paged && (x < 0.28 || x > 0.72)) turnPage(if ((x < 0.28) == rtl) 1 else -1) else show(!chrome) }
        // a finger across the page: to the right goes forward in an Arabic book
        "swipe" -> if (held == null && !selecting) { val d = if ((o.str("to") == "right") == rtl) 1 else -1; if (paged) turnPage(d) else if (s.prefs.swipeChapters) turn(d) }
        // pages pulled past the last, or before the first
        "past" -> turn(o.int("d"), o.int("d") < 0)
        "drag" -> { clock.touch(); show(false); menu = false; held = null }
        "size" -> s.edit { it.copy(size = o.num("s")) }
        "dir" -> rtl = o.bool("rtl", true)
        "sel" -> { selecting = o.bool("on"); if (!selecting) selected = null else if (o["rect"] != null) { show(false); menu = false; held = null; selected = rect(o.optObj("rect")) to o.bool("book") } else if (selected == null) { show(false); menu = false; held = null } }
        "selMove" -> selected = null
        "markTap" -> marks.firstOrNull { it.str("id") == o.str("id") }?.let { show(false); menu = false; held = it to rect(o.optObj("rect")); host.tick() }
        "drop" -> onPage.remove(o.int("id")); "need" -> need(o.str("dir", "next") == "next", o.int("id"))
        "nameTap" -> character(o.str("id")); "img" -> picture(o.str("src"))
        "act" -> when (o.str("a")) { "next" -> turn(1); "prev" -> turn(-1); "retry" -> open(index, again = true); "comments" -> comments(o.int("id"), false); "moreComments" -> comments(o.int("id"), true); "commentsSite" -> chapters.firstOrNull { it.id == o.int("id") }?.let { host.site(it.url + "#comments") } }
    } }
    // القراءة الصوتية

    /** from a paragraph of the chapter being read, or from the first one on the screen */
    fun aloud(para: Int? = null, chapter: Int? = null) { closeOver(); show(false); ui.launch { @Suppress("UNCHECKED_CAST") val w = if (para == null) page.ask("JR.where()") as? JObj else null; val i = chapters.indexOfFirst { it.id == (chapter ?: w?.int("id") ?: now?.id) }.takeIf { it >= 0 } ?: index; ReadAloud.start(this@Reader, i, para ?: w?.int("p") ?: 0) } }
    fun heard(i: Int) = read(i)
    /** it went on to the next chapter: the page goes with it */
    fun follow(i: Int) { val c = chapters.getOrNull(i) ?: return; ui.launch { if ((page.ask("JR.toChapter(id)", "id" to c.id) as? Number)?.toInt() == 1) { index = i; last = emptyMap(); opened(c.id) } else open(i, jobj("p" to 0, "o" to 0)) } }
    private fun read(i: Int) { val c = chapters.getOrNull(i) ?: return; trail = trail.read(c.id); if (c.read) return; chapters = chapters.map { if (it.id == c.id) it.copy(read = true) else it }; Novels.read(listOf(c.id), true); NovelShelf.sync(novel.id) }

    /** The chapter before or after. [end]: a page turned back past a chapter's first page is the last page of the one before it, as in a book. Moving on is not finishing: a chapter is read when its end is reached. */
    fun turn(step: Int, end: Boolean = false) { if (turning) return; turning = true; ui.launch { try {
        @Suppress("UNCHECKED_CAST") val here = (page.ask("JR.here()") as? JObj)?.int("id") ?: 0; val i = (chapters.indexOfFirst { it.id == here }.takeIf { it >= 0 } ?: index) + step; val c = chapters.getOrNull(i); if (c == null) { toast(if (step > 0) "هذا آخر فصل" else "هذا أول فصل"); return@launch }
        host.tick(); skimmed(); jumped = secs(); if (end) { open(i, jobj("end" to true)); return@launch }
        // where he stopped in it: its start when he never read there, or going on into one already read
        val p = if (step > 0) Novels.opening(c) else Novels.placeIn(c.id); if ((page.ask("JR.toChapter(id, pos)", "id" to c.id, "pos" to p?.let { jobj("p" to it.first, "o" to it.second) }) as? Number)?.toInt() == 1) { index = i; last = emptyMap(); opened(c.id); Novels.place(novel.id, c.id, p?.first ?: 0, p?.second ?: 0.0) } else open(i, come = step > 0) } finally { turning = false } } }
    /** «طي»: the page folds over like paper: what folds, what lies under it (the live page when none), and the edge that lifts */
    class Fold(val top: androidx.compose.ui.graphics.ImageBitmap, val under: androidx.compose.ui.graphics.ImageBitmap?, val fromLeft: Boolean, val back: Boolean, val go: Boolean, /** how much of it is lifted as it begins */ val start: Float = if (back) 1f else 0f)
    var fold by mutableStateOf<Fold?>(null); private var folding = false
    private suspend fun foldPage(d: Int) { if (folding) return; folding = true; try { val was = page.shot(); if (was == null) { if ((page.ask("JR.turn(d, true)", "d" to d) as? Number)?.toInt() == 0) turn(d, d < 0); return }
        // (held still over the page while it turns underneath)
        fold = Fold(was, null, rtl, false, false); if ((page.ask("JR.turn(d, true)", "d" to d) as? Number)?.toInt() == 0) { fold = null; turn(d, d < 0); return }; delay(70); host.tick()
        if (d > 0) fold = Fold(was, null, rtl, false, true) else { fold = null; delay(34); val now = page.shot(); fold = now?.let { Fold(it, was, rtl, true, true) } } } finally { folding = false } }
    fun turnPage(d: Int) { if (s.prefs.anim == "curl" && !chrome) { ui.launch { foldPage(d) }; return }; ui.launch { if ((page.ask("JR.turn(d)", "d" to d) as? Number)?.toInt() == 0) turn(d, d < 0) } }

    // the way back after a jump

    var trail by mutableStateOf((Db.get("trail.${novel.id}")?.let(Json::obj)?.let(::Trail) ?: Trail()).clean(secs()) { id -> chapters.isEmpty() || chapters.any { it.id == id } }.settle(secs())); private set
    private var landing = false; var glancing by mutableStateOf(false); private set; private var glance: Job? = null; private var ending: Job? = null
    private fun spot(): Trail.Spot { val id = now?.id ?: 0; if (last.int("id") == id && id != 0) return Trail.Spot(id, last.int("p"), last.num("o")); val p = Novels.placeIn(id); return Trail.Spot(id, p?.first ?: 0, p?.second ?: 0.0) }
    /** before a jump, while the page is still where he was */
    fun leave() { if (now == null) return; trail = trail.settle(secs()).jump(spot(), secs()); landing = true; keepTrail() }
    private fun saveTrail() = Db.set("trail.${novel.id}", Json.write(trail.json))
    private fun keepTrail() { saveTrail(); glancing = true; glance?.cancel(); glance = ui.launch { delay(6000); glancing = false }; endTrail() }
    /** it leaves three minutes after the last jump, whether the page's buttons show or not */
    private fun endTrail() { ending?.cancel(); val e = trail.ends ?: return; ending = ui.launch { delay((maxOf(0.5, e - secs() + 0.1) * 1000).toLong()); val t = trail.settle(secs()); if (t != trail) { trail = t; saveTrail() } else endTrail() } }
    private fun travel(x: Trail.Spot) { val i = chapters.indexOfFirst { it.id == x.ch }; if (i < 0) return; host.tick(); keepTrail(); open(i, jobj("p" to x.p, "o" to x.o)) }
    fun goBack() { trail.goBack(spot(), secs())?.let { (x, t) -> trail = t; travel(x) } }
    fun goForward() { trail.goForward(spot(), secs())?.let { (x, t) -> trail = t; travel(x) } }
    fun goPlace(x: Trail.Spot) { trail = trail.go(x, spot(), secs()); travel(x) }
    /** chapter after chapter in a moment is a jump too: the page he was reading before the first of them is kept */
    private var skim: Triple<Trail.Spot, Double, Int>? = null
    private fun skimmed() { val k = skim; if (k != null && secs() - k.second < 25) { skim = Triple(k.first, secs(), k.third + 1); if (k.third == 2) { trail = trail.settle(secs()).jump(k.first, secs()); keepTrail() } } else skim = Triple(spot(), secs(), 1) }
    /** a key, a volume button: a page on or back; in endless reading most of a screen, and the next chapter past the last line */
    fun step(d: Int) { if (menu || held != null || selected != null) closeOver(); clock.touch(); if (paged) { turnPage(d); return }; show(false); ui.launch { if ((page.ask("(function(){var e=document.documentElement,m=e.scrollHeight-innerHeight,y=scrollY;if(d>0&&y>=m-2)return 0;scrollTo({top:Math.max(0,Math.min(m,y+d*innerHeight*0.86)),behavior:'smooth'});return 1})()", "d" to d) as? Number)?.toInt() == 0) turn(1) } }
    /** the panel beside the page, in a wide window: «contents» or «notes», or none */
    var panel by mutableStateOf(jalees.data.Library.state.settings.raw.str("readerPanel").ifEmpty { null }); private set
    fun side(t: String?) { panel = t; jalees.data.Library.set("readerPanel" to (t ?: "")); if (t != null) jalees.data.Library.set("readerPanelTab" to t); closeOver() }
    fun goTo(i: Int) { leave(); open(i, come = true) }
    fun jump(chapter: Int, p: Int) { val i = chapters.indexOfFirst { it.id == chapter }; if (i < 0) return; leave(); if (i == index && mode != "continuous") page.call("JR.goTo(pos)", "pos" to jobj("id" to chapter, "p" to p, "o" to 0)) else open(i, jobj("p" to p, "o" to 0)) }
    /** a chapter by its number, in any digits, or the n-th when none is numbered so; null when there is none */
    fun numbered(raw: String): Int? { val v = typedNumber(raw).trim(); if (v.isEmpty() || v.length > 9) return null; chapters.indexOfFirst { it.numbered && it.num == v }.takeIf { it >= 0 }?.let { return it }; val n = v.toIntOrNull() ?: return null; return chapters.indexOfFirst { it.num.toIntOrNull() == n }.takeIf { it >= 0 } ?: (n - 1).takeIf { it in chapters.indices } }
    /** the words of a search, found in a chapter */
    fun find(chapter: Int, p: Int, nth: Int, q: String) { val i = chapters.indexOfFirst { it.id == chapter }; if (i < 0) return; leave(); if (chapter in onPage) page.call("JR.find(q, id, p, k)", "q" to q, "id" to chapter, "p" to p, "k" to nth) else open(i, jobj("p" to p, "o" to 0.0, "q" to q, "k" to nth)) }

    // highlights, bookmarks, the notebook

    private val own get() = Library.state.book(book)
    val marks get() = own?.marks ?: emptyList()
    private fun marksOf(c: Int) = marks.filter { it.int("ch") == c && it.int("tr") == 0 }
    private var drawn: List<JObj> = emptyList()
    /** the page follows the library: a highlight changed anywhere is drawn again in the chapters on the page */
    fun follow() { val m = marks; if (!ready || m === drawn || m == drawn) return; drawn = m; for (c in onPage) page.call("JR.setMarks(ch, l)", "ch" to c, "l" to marksOf(c)) }
    /** a novel read without being in the library: keeping something from it asks to add it first */
    fun own(then: () -> Unit) { if (own != null) { then(); return }; Over.ask("الرواية مو في مكتبتك", "التظليل والعلامات والملاحظات تنحفظ في دفتر الرواية، والدفتر للروايات اللي في مكتبتك.", "أضفها لمكتبتي", danger = false, no = "لاحقًا") { book = NovelShelf.adopt(novel); NovelShelf.sync(novel.id); clock.belongs(book); host.tick("ok"); toast("انضافت لمكتبتك"); then() } }
    var color: String get() = Db.get("reader.lastColor") ?: "yellow"; set(v) = Db.set("reader.lastColor", v)
    fun save(m: JObj) = own { val x = if (m.num("at") == 0.0) m.with("at" to jalees.base.now()) else m; page.call("JR.putMark(m)", "m" to x); if (x.str("color").isNotEmpty()) color = x.str("color"); Library.changeBook(book) { b -> b.edit("marks" to if (b.marks.any { it.str("id") == x.str("id") }) b.marks.map { if (it.str("id") == x.str("id")) x else it } else b.marks + x) }; drawn = marks }
    /** a highlight taken away; when it was an entry's place, the entry stays in the notebook, unmarked */
    fun drop(m: JObj) { val id = m.str("id"); page.call("JR.dropMark(ch, id)", "ch" to m.int("ch"), "id" to id); Library.changeBook(book) { b -> val x = b.edit("marks" to b.marks.filter { it.str("id") != id }); val k = NoteKind.entries.firstOrNull { it.key == m.str("kind") && it != NoteKind.Char }; if (k == null || m.str("item").isEmpty()) x else x.edit(k.listKey to x.raw.objs(k.listKey).map { if (it.str("id") == m.str("item")) it.without("mark") else it }) }; drawn = marks; held = null }
    val bmarks get() = own?.raw?.objs("bmarks") ?: emptyList()
    val marked get() = bmarks.any { it.int("ch") == now?.id && Math.abs(it.int("p") - last.int("p")) <= 1 }
    fun bookmark() = own { val c = now ?: return@own; val on = !marked; val p = last.int("p"); Library.changeBook(book) { b -> val l = b.raw.objs("bmarks").filter { !(it.int("ch") == c.id && Math.abs(it.int("p") - p) <= if (on) 0 else 1) }; b.edit("bmarks" to if (on) l + jobj("id" to uid(), "ch" to c.id, "chLabel" to c.line, "p" to p, "o" to last.num("o"), "at" to jalees.base.now()) else l) }; toast(if (on) "وقفة: تمت الإضافة" else "وقفة: انحذفت"); host.tick("ok") }

    /** his characters' names, for the page to mark them */
    fun names() { if (!ready) return; val l = own?.chars?.map { jobj("id" to it.id, "name" to it.raw.str("name"), "alias" to it.raw.str("alias")) } ?: emptyList(); val had = l.flatMap { listOf(it.str("name"), it.str("alias")) }.toSet()
        // in the translation, the glossary's names and terms too; a character's card comes first
        val terms = if (!Translation.on(novel.id)) emptyList() else Translation.terms(novel.id).filter { it.t !in had && it.t.length > 2 }.map { jobj("id" to "t:" + it.s, "name" to it.t, "alias" to "") }
        page.call("JR.setNames(l, on, st)", "l" to l + terms, "on" to (s.prefs.showNames && s.prefs.nameStyle != "off"), "st" to s.prefs.nameStyle) }
    /** a name pressed in the text: its card over the page; a term of the glossary, its form */
    private fun character(id: String) { if (id.startsWith("t:")) { Translation.terms(novel.id).firstOrNull { "t:" + it.s == id }?.let { closeOver(); TranslationSheets.term(novel, it) }; return }; if (own?.chars?.any { it.id == id } == true) { closeOver(); jalees.notes.Characters.open(book, id) } }
    private fun picture(u: String) { Pictures1.show(u) }

    // comments at the end of a chapter (step 5 brings them for every site)
    private val talking = HashSet<Int>()
    private fun comments(id: Int, more: Boolean) { val c = chapters.firstOrNull { it.id == id } ?: return; if (!talking.add(id)) return; ui.launch { try { Comments.show(this@Reader, c, more) } finally { talking.remove(id) } } }
    fun openComments() { val c = now ?: return; page.call("JR.goTo(pos)", "pos" to jobj("id" to c.id, "end" to true)); comments(c.id, false) }

    // the line guide, scrolling by itself, the phone kept upright
    var guide by mutableStateOf(false); private set
    fun guideOn() = page.call("JR.lineGuide(o)", "o" to jobj("on" to guide, "dim" to s.prefs.guideDim, "lines" to s.prefs.guideLines))
    fun toggleGuide() { closeOver(); guide = !guide; guideOn(); toast(if (guide) "دليل السطر: مشغّل" else "دليل السطر: متوقف") }
    var auto by mutableStateOf<Boolean?>(null); private set
    fun toggleAuto() { closeOver(); if (auto != null) { auto = null; page.call("JR.autoScroll(0)"); return }; if (paged) { toast("التمرير التلقائي يشتغل مع طريقة التمرير"); return }; auto = true; show(false); speed(s.prefs.autoSpeed, true) }
    fun speed(v: Double, playing: Boolean) { if (v != s.prefs.autoSpeed) s.set { it.copy(autoSpeed = v) }; auto = playing; page.call("JR.autoScroll(s)", "s" to if (playing) v else 0) }
    var locked by mutableStateOf(Db.get("reader.lock") == "1"); private set
    fun toggleLock() { locked = !locked; Db.set("reader.lock", if (locked) "1" else null); host.upright(locked); toast(if (locked) "قفل الاتجاه الرأسي: مشغّل" else "قفل الاتجاه الرأسي: متوقف") }

    /** this chapter from a backup source, kept as its text */
    fun fromMirror() { closeOver(); val c = now ?: return; val i = index; toast("أجيب الفصل من مصدر ثاني…"); ui.launch { val m = Mirrors.of(novel.id).firstNotNullOfOrNull { x -> Mirrors.text(c, x)?.let { x to it } }; if (m == null) { toast("ما لقيت الفصل في المصادر الاحتياطية"); return@launch }; Novels.keep(c.id, m.second); Db.set("chapter.source.${c.id}", m.first.source); open(i, jobj("p" to 0, "o" to 0)); toast("الفصل الحين من ".tr + (Novel.sites[m.first.source] ?: "المصدر الثاني").tr) } }
    fun refetch() { closeOver(); open(index, again = true) }

    // «كم باقي؟» and the session

    /** his pace and this chapter's length, found once for each chapter, away from the page */
    var pace by mutableStateOf<Triple<Int, Double, Double>?>(null); private set; private var pacing = 0
    private fun measure(c: Int) { if (pacing == c) return; pacing = c; ui.launch { val x = withContext(Dispatchers.IO) { val r = Pace1.rateOf(novel.id) ?: return@withContext null; val n = Db.one("SELECT LENGTH(paras) AS n FROM texts WHERE chapter=?", c)?.num("n") ?: 0.0; if (n > 0) Triple(c, n, r) else null }; if (pacing == c) pace = x } }
    val minutes: Double? get() { val p = pace ?: return null; val f = last.optNum("frac") ?: return null; return if (p.first != now?.id || f >= 0.985) null else p.second * (1 - f) / p.third }
    val clock = ReadingClock(book, novel.id) { chapters.count { it.read } }
    private fun opened(c: Int) { Novels.history(novel.id, c); clock.reading(c); measure(c) }
    private fun took(c: Int): String { val x = Db.one("SELECT SUM(secs) AS s FROM history WHERE chapter=?", c)?.num("s") ?: 0.0; return if (x < 45) "" else "قريته في {}".put(Words.cnt(Math.round(x / 60).toInt(), Words.minutes)) }
    private fun sayTook(c: Int) { clock.away(); clock.touch(); took(c).takeIf { it.isNotEmpty() }?.let { page.call("JR.took(id, w)", "id" to c, "w" to it) } }

    /** asked while it is on the screen: its settings changed, another book's look */
    fun changed() = theme()
    private suspend fun place() { @Suppress("UNCHECKED_CAST") val w = page.ask("JR.where()") as? JObj ?: return; if (chapters.any { it.id == w.int("id") }) Novels.place(novel.id, w.int("id"), w.int("p"), w.num("o")) }
    /** the phone was locked, or Jalees left */
    fun away() { if (ready) ui.launch { place() }; clock.away() }
    suspend fun end() { if (ReadAloud.reader === this) ReadAloud.stop(); if (ready) kotlinx.coroutines.withTimeoutOrNull(600) { place() }; glance?.cancel(); ending?.cancel(); host.upright(false); clock.finish()?.let { Toasts.shared.say(ReadingClock.line(it)) }; NovelShelf.sync(novel.id); Novels.reload(); page.close() }
}

/** The reader on the screen, or none. */
/** The keys of a keyboard while a book is open (the iPad's own), and the volume buttons when he asks. */
object Keys { enum class Key { Left, Right, Up, Down, Space, Back, Next, F, B, W, S, VolumeUp, VolumeDown }
    fun press(k: Key, ctrl: Boolean = false, shift: Boolean = false, alt: Boolean = false): Boolean { val r = Readers.now ?: return false; if (Over.sheets.isNotEmpty() || Over.ask != null) return false
        if (ctrl) { when (k) { Key.Next -> r.turn(1); Key.Back -> r.turn(-1); Key.F -> ReaderSheets.search(r); Key.B -> r.bookmark(); Key.W -> Readers.close(); Key.S -> if (alt) r.side(if (r.panel == null) Library.state.settings.raw.str("readerPanelTab", "contents") else null) else return false; else -> return false }; return true }
        when (k) { Key.Left -> r.step(if (r.rtl) 1 else -1); Key.Right -> r.step(if (r.rtl) -1 else 1); Key.Space -> r.step(if (shift) -1 else 1); Key.Down -> if (r.paged) r.step(1) else return false; Key.Up -> if (r.paged) r.step(-1) else return false; Key.VolumeDown -> if (r.s.prefs.volumeKeys) r.step(1) else return false; Key.VolumeUp -> if (r.s.prefs.volumeKeys) r.step(-1) else return false; else -> return false }; return true } }
object Readers {
    var now by mutableStateOf<Reader?>(null); private set
    fun open(novel: Int, book: String, idx: Int? = null, chapter: Int? = null, p: Int? = null) { val n = Novels.novel(novel) ?: return; val l = Novels.chapters(novel); if (l.isEmpty()) return; val at = idx ?: chapter?.let { c -> l.indexOfFirst { it.id == c }.takeIf { it >= 0 } }; ReaderSettings.load(); ui.launch { now?.end(); now = Reader(n, book, at, p?.let { jobj("p" to it, "o" to 0) }); NovelShelf.sync(novel, true); Novels.reload() } }
    fun close() { val r = now ?: return; now = null; ui.launch { r.end() } }
    /** set at once, for the pictures on the PC */
    fun put(r: Reader?) { now = r }
}
/** A picture of the page's, shown whole. */
object Pictures1 { var on by mutableStateOf<String?>(null); fun show(u: String) { on = u } }

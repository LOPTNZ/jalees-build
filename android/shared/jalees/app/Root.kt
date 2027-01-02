package jalees.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import jalees.browse.BrowseScreen
import jalees.data.Book
import jalees.data.Library
import jalees.reading.Reading
import jalees.reading.SessionHost
import jalees.library.*
import jalees.notes.*
import jalees.ui.*

/** The app's whole screen: the open tab, the bar, and what is over them. */
/** The clock's colour (ClockInk on the iPhone): white over a cover's colour in the light look too, and the page's own once that colour is scrolled away. */
object ClockInk {
    private val pages = androidx.compose.runtime.mutableStateListOf<Pair<Any, Boolean>>()
    /** the page on top, if it has a cover's colour: whether it is under the clock now */
    val top get() = pages.lastOrNull()?.second
    /** said by a page with a cover's colour at its head, as it is scrolled */
    @Composable fun Over(under: () -> Boolean) { val id = androidx.compose.runtime.remember { Any() }
        androidx.compose.runtime.DisposableEffect(id) { pages.add(id to under()); onDispose { pages.removeAll { it.first === id } } }
        androidx.compose.runtime.LaunchedEffect(id) { androidx.compose.runtime.snapshotFlow(under).collect { u -> val i = pages.indexOfFirst { it.first === id }; if (i >= 0 && pages[i].second != u) pages[i] = id to u } } }
}

object Root {
    private val acts = LibraryActs(open = { BookLayer.open(it.id) }, read = ::read, note = { NoteForms.choose(it) }, edit = { BookForms.edit(it.id) }, progress = { b -> Over.sheet { ProgressSheet(b.id, it) } }, add = { Adding.menu() }, search = { SearchAll.open() }, shelfLook = { Over.sheet { ShelfLookSheet(it) } }, settings = { jalees.settings.SettingsNav.open(jalees.settings.Topic.Shelves) }, welcome = { when (it) { "novel" -> Nav.go(Tab.Browse); "backup" -> Backups.pick(); "scan" -> BookForms.add(scan = true); "batch" -> Adding.scanMany(); "book" -> BookForms.add(); else -> {} } })

    /** a book to read: a session with it (a novel or an e-book opens in the reader, step 3) */
    fun read(b: Book) { val n = b.novel; if (jalees.reader.PdfBooks.isPdf(b)) jalees.reader.PdfBooks.open(b.id) else if (n == null) Reading.start(b.id) else jalees.reader.Readers.open(n.novelID, b.id) }

    /** the clock is white over a cover's colour, the page's own ink elsewhere */
    fun barsLight(l: Look) = jalees.reader.PdfBooks.now != null || jalees.reader.Readers.now?.let { return it.s.theme.dark } ?: l.dark || Reading.screen || ClockInk.top?.let { return it } ?: !(jalees.library.BookLayer.shown || Nav.pages().isNotEmpty()) && Nav.tab == Tab.Library && Library.state.settings.view == "carousel" && Library.state.books.isNotEmpty()

    @Composable fun Screen() = Box(Modifier.fillMaxSize().background(L.bg)) {
        val keep = rememberSaveableStateHolder(); val t = Nav.tab
        keep.SaveableStateProvider(t.key) { when (t) { Tab.Library -> LibraryScreen(acts); Tab.Browse -> BrowseScreen(); Tab.Updates -> jalees.novels.UpdatesTab(); Tab.Downloads -> jalees.novels.DownloadsTab(); Tab.History -> jalees.novels.HistoryTab(); Tab.Notebook -> jalees.notes.NotebookTab(); Tab.Progress -> jalees.social.CommunityTab(); Tab.Settings -> jalees.settings.SettingsTab() } }
        for (x in Nav.pages()) androidx.compose.runtime.key(x.key) { PageHost(x, t) }
        if (jalees.library.BookLayer.shown) keep.SaveableStateProvider("book:" + jalees.library.BookLayer.times) { BookLayerHost { id, scroll, seen -> val nv = Library.state.book(id)?.novel; if (nv != null) jalees.novels.NovelPage(nv.novelID, id, seen = seen) else BookPage(id, BookActs(t.title, { BookLayer.close() }, ::read, { b -> BookForms.edit(b.id) }, { b, k -> if (k == null) NoteForms.choose(b) else NoteForms.add(b, k) }, { b, k, x -> if (k == jalees.data.NoteKind.Char) jalees.notes.Characters.open(b.id, x.id) else NoteForms.open(NoteRef(b.id, k, x.id)) }, { Summary.ask(it.id) }, { jalees.notes.Notebooks.open(it.id) }, { s -> Over.sheet { SessionSheet(s.id, it) } }), scroll, seen) } }
        // a moment after a change: what his friends may know of it, and what he reached by it
        androidx.compose.runtime.LaunchedEffect(Library.state) { kotlinx.coroutines.delay(3000); jalees.social.Social.start(); jalees.social.Social.changed(); jalees.goals.Achievements.check(); jalees.settings.Reminder.sync(); host.widgets() }
        androidx.compose.runtime.LaunchedEffect(jalees.social.Social.on) { jalees.notes.NoteActs.friends = if (jalees.social.Social.on) { e -> Library.state.book(e.book)?.let { b -> jalees.ui.Toasts.shared.say(if (jalees.social.Social.quote(b.title, b.author, e.text)) "انشارك مع أصدقائك" else "المشاركة موقفة من إعدادات الأصدقاء") } } else null }
        val keys = LocalInsets.current.bottom; if (keys >= 40.dp) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(keys + 10.dp).background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to L.bg.copy(alpha = 0f), 0.35f to L.bg.copy(alpha = 0.92f), 1f to L.bg)))
        TabBar(jalees.social.Social.waiting > 0, Modifier.align(Alignment.BottomCenter).padding(bottom = LocalInsets.current.bottom))
        host.Back(t != Tab.Library) { Nav.go(Tab.Library) }
        // over everything: the book being read, and its sheets as dark or light as its page
        val r = jalees.reader.Readers.now; if (r != null) androidx.compose.runtime.key(r) { jalees.reader.ReaderScreen(r) }
        jalees.reader.PdfBooks.now?.let { o -> androidx.compose.runtime.key(o) { jalees.reader.PdfScreen(o) } }
        SessionHost(); androidx.compose.runtime.CompositionLocalProvider(LocalLook provides if (r == null) L else r.s.theme.dark.let { d -> Look.of(Library.state.settings.edit("theme" to if (d) "dark" else "light"), d) }) { OverHost(); Box(if (r == null) Modifier else Modifier.padding(top = 50.dp)) { ToastHost() } }
        jalees.settings.Lock.Cover()
    }
    /** a page comes in from the side the app reads to, and goes back to it, by its button, Back, or a pull from the edge */
    @Composable private fun PageHost(x: Page, t: Tab) { val p = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(1f) }; val sign = if (jalees.base.Lang.english) 1 else -1
        androidx.compose.runtime.LaunchedEffect(Unit) { p.animateTo(0f, androidx.compose.animation.core.spring(1f, 420f)) }; androidx.compose.runtime.LaunchedEffect(x.leaving) { if (x.leaving) { p.animateTo(1f, androidx.compose.animation.core.tween(220)); Nav.gone(x, t) } }
        host.Back(!x.leaving && x === Nav.pages(t).last()) { Nav.pop(t) }
        Box(Modifier.fillMaxSize().graphicsLayer { translationX = p.value * size.width * sign }.background(L.bg).press(dim = 1f) {}) { x.content() } }
}

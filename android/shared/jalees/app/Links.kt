package jalees.app

import jalees.data.*
import jalees.library.BookLayer
import jalees.novels.Novels
import jalees.notes.NoteForms
import jalees.notes.NoteRef
import jalees.reader.PdfBooks
import jalees.reader.Readers
import jalees.reading.Reading
import jalees.social.Social
import jalees.ui.Over
import jalees.ui.Toasts

/** A wird:// link: from a notification, a widget, the quick settings or a friend's invite (DeepLink in SceneDelegate.swift). */
object Links {
    private fun words(u: String) = u.substringAfter('?', "").split("&").filter { "=" in it }.associate { it.substringBefore('=') to java.net.URLDecoder.decode(it.substringAfter('='), "UTF-8") }
    /** the place asked for is under the reader, a sheet or a book's page: they close first */
    private fun clear() { Over.clear(); Readers.close(); PdfBooks.close(); BookLayer.close(); if (Reading.screen) Reading.hide() }
    fun open(u: String) { if (Social.receive(u)) return; val host = u.substringAfter("://").substringBefore('?').substringBefore('/'); val q = words(u)
        when (host) { "continue" -> carryOn(); "session" -> if (Reading.timer != null) { Over.clear(); Reading.open() }; "downloads" -> { clear(); if (Nav.tab != Tab.Downloads) Nav.go(Tab.Downloads) }
            "novel" -> u.substringAfter("://novel/").substringBefore('?').toIntOrNull()?.let(Novels::novel)?.let { clear(); if (!Nav.tab.novels) Nav.go(Tab.Updates); jalees.browse.Browsing.show(it) }
            "open" -> { val b = q["book"]?.let { Library.state.book(it) }; if (b != null) { clear(); Nav.clear(); if (Nav.tab != Tab.Library) Nav.go(Tab.Library); if (Library.state.settings.view == "carousel") jalees.library.Carousel.focus(b.id) else BookLayer.open(b.id) }
                else if (q["quote"] != null || q["tab"] == "notebook") { clear(); if (Nav.tab != Tab.Notebook) Nav.go(Tab.Notebook); val (book, id) = (q["quote"] ?: "").split(":").let { it.first() to it.getOrElse(1) { "" } }; if (Library.state.book(book)?.items(NoteKind.Quote)?.any { it.id == id } == true) NoteForms.open(NoteRef(book, NoteKind.Quote, id)) }
                else Tab.entries.firstOrNull { it.key == q["tab"] }?.let { clear(); if (Nav.tab != it) Nav.go(it) } } } }
    /** «كمّل قراءتي»: the last thing he was reading, at his place; with a reader open he is there already */
    fun carryOn() { if (Readers.now != null || PdfBooks.now != null) return; val st = Library.state; val b = st.books.filter { it.status == Status.Reading }.maxByOrNull { st.lastTs(it) }; clear(); if (b == null) { if (Nav.tab != Tab.Library) Nav.go(Tab.Library); Toasts.shared.say("ما فيه كتاب تقرأه الحين. اختر واحد وابدأ.") } else Root.read(b) }
}

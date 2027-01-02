package jalees.reader

import jalees.base.*
import jalees.data.*
import jalees.notes.NoteForms
import jalees.notes.NoteRef
import jalees.novels.Chapter
import jalees.ui.*
import kotlinx.coroutines.launch

// What is done with the selected words, and with a highlight (ReaderViewController.swift «highlights and the notebook»).

/** the selected words as they are, to copy, look up or send */
fun Reader.words(then: (String, JObj) -> Unit) { ui.launch { @Suppress("UNCHECKED_CAST") val o = page.ask("JR.selWords()") as? JObj; selected = null; page.call("JR.clearSelection()"); val t = o?.str("text") ?: ""; if (t.isNotEmpty()) then(t, o!!) } }
fun Reader.send(t: String, chapter: String) = host.share("«$t»\n— ${novel.title}" + if (chapter.isEmpty()) "" else "، $chapter")
private val PLACE = listOf("ch", "chLabel", "p", "s", "pe", "e", "text")
/** «تظليل», «ملاحظة», a colour he named («color:…»), or an entry of the notebook whose place the words become */
fun Reader.mark(what: String) { ui.launch { @Suppress("UNCHECKED_CAST") val s = page.ask("JR.selection()") as? JObj; val text = s?.str("text") ?: ""; if (text.isEmpty()) { selected = null; return@launch }; val at = selected; @Suppress("UNCHECKED_CAST") val sentence = if (what == "word") page.ask("JR.sentence()") as? String ?: "" else ""; selected = null; page.call("JR.clearSelection()")
    own { val l = marks; fun plain(id: String?): JObj? { return l.firstOrNull { it.str("id") == id && it.str("item").isEmpty() } }; val named = what.removePrefix("color:").takeIf { what.startsWith("color:") }
        // a highlight under it grows to take the words in; one that is an entry's place stays its own
        val m = (plain(s!!.optStr("merge")) ?: jobj("id" to uid(), "color" to color, "style" to if (what == "word") "ul" else "hl", "note" to "")) + PLACE.associateWith { s[it] }
        if (what == "highlight" || what == "note" || named != null) { for (d in s.strs("drop")) plain(d)?.let(::drop); val x = if (named != null) m.with("color" to named) else m; save(x); if (what == "note") ReaderSheets.note(this@mark, x) else if (named != null) toast("في الدفتر: ".tr + "«" + Library.state.settings.raw.obj("markLabels").str(named) + "»") else at?.let { held = x to it.first } }
        else toNotebook(NoteKind.entries.first { it.key == what }, s, if (what == "char") null else m, sentence) } } }
/** An entry's form over the page, filled from the words; once it is saved, [link] (a highlight, new or there already) becomes its place. */
fun Reader.toNotebook(k: NoteKind, at: JObj, link: JObj?, sentence: String = "") = own { closeOver(); val c: Chapter = chapters.firstOrNull { it.id == at.int("ch") } ?: now ?: return@own; val loc = c.num.toIntOrNull() ?: (c.idx + 1); val t = at.str("text").trim(); val id = uid()
    var f = jobj("loc" to loc, "nv" to jobj("ch" to c.id, "p" to at.int("p"), "s" to at.int("s"), "label" to c.line)) + when (k) { NoteKind.Quote -> jobj("text" to t); NoteKind.Thought, NoteKind.Info -> jobj("passage" to t); NoteKind.Word -> t.trim { !it.isLetterOrDigit() }.let { w -> jobj("word" to w, "ex" to sentence, "lang" to jalees.web.WordLookup.language(w)) }; NoteKind.Char -> jobj("name" to t, "first" to loc) }
    if (link != null && k != NoteKind.Char && t.isNotEmpty()) { var m = link.with("kind" to k.key, "item" to id); f = f.with("id" to id, "mark" to link.str("id")); val n = link.str("note").trim()
        // the highlight's words move into the entry
        if (n.isNotEmpty() && k != NoteKind.Word) { f = if (k == NoteKind.Thought) f.with("text" to n) else f.with("note" to n); m = m.with("note" to "") }; waiting[id] = m }
    NoteForms.open(NoteRef(book, k, fill = f, inReader = true)) }
/** highlights waiting for their entry's form to be saved, by the entry's id */
private val waiting = HashMap<String, JObj>()
/** an entry was saved: the words it was taken from are highlighted there now (a piece of information in its kind's colour) */
fun Reader.kept(k: NoteKind, x: JObj) { waiting.remove(x.str("id"))?.let { m -> save(if (k == NoteKind.Info) m.with("color" to (InfoType.entries.firstOrNull { it.key == x.str("type") }?.color ?: m.str("color"))) else m); toast("في الدفتر، ومظلّل في النص") }; if (k == NoteKind.Char) names() }

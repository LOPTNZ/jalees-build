package jalees.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import jalees.base.*
import jalees.browse.Browsing
import jalees.data.*
import jalees.library.*
import jalees.notes.*
import jalees.novels.Novel
import jalees.novels.Novels
import jalees.reader.Readers
import jalees.ui.*
import kotlinx.coroutines.*

/** One field over his books, quotes, thoughts, information, words, characters, highlights, and the novels not in his library (GlobalSearch.swift): every word of the search found somewhere in the thing, marks and hamzas aside. */
object SearchAll {
    enum class Kind(val title: String, val icon: ImageVector) { Book("الكتب", Ic.Book), Quote("الاقتباسات", Ic.Quote), Thought("الأفكار", Ic.Bulb), Info("المعلومات", Ic.Info), Word("الكلمات", Ic.Word), Char("الشخصيات", Ic.Person), Mark("التظليلات", Ic.Highlight), Novel("روايات خارج مكتبتك", Ic.Globe) }
    class Hit(val kind: Kind, val book: String, val item: String, val title: String, val detail: String = "", val meta: String = "", val ch: Int = 0, val p: Int = 0, val at: Int = 0) { val key get() = "$kind|$book|$item|$at" }
    private const val CAP = 30
    fun tokens(q: String) = Words.norm(q).split(' ').filter { it.isNotEmpty() }
    private fun fits(w: List<String>, vararg parts: String): Boolean { val n = Words.norm(parts.joinToString(" ")); return w.all { it in n } }

    fun run(st: AppState, novels: List<Novel>, w: List<String>): Map<Kind, List<Hit>> { val out = LinkedHashMap<Kind, ArrayList<Hit>>(); for (k in Kind.entries) out[k] = ArrayList(); if (w.isEmpty()) return out; fun put(h: Hit) { out.getValue(h.kind).let { if (it.size < CAP) it.add(h) } }
        // a book whose title has it, before one whose author or list does
        val found = st.books.filter { fits(w, it.title, it.author, it.translator, it.narrator, it.cols.joinToString(" "), it.genres.joinToString(" ")) }; for (b in found.filter { fits(w, it.title) } + found.filter { !fits(w, it.title) }) put(Hit(Kind.Book, b.id, "", b.title, b.author))
        for (b in st.books) { fun tags(x: Note): String { return x.raw.strs("tags").joinToString(" ") }
            for ((i, x) in b.items(NoteKind.Quote).withIndex()) if (fits(w, x.text, x.passage, x.raw.str("note"), tags(x))) put(Hit(Kind.Quote, b.id, x.id, x.text, x.raw.str("note"), b.title, at = i)); for ((i, x) in b.items(NoteKind.Thought).withIndex()) if (fits(w, x.text, x.passage, tags(x))) put(Hit(Kind.Thought, b.id, x.id, x.text, meta = b.title, at = i)); for ((i, x) in b.items(NoteKind.Info).withIndex()) if (fits(w, x.text, x.passage, tags(x))) put(Hit(Kind.Info, b.id, x.id, x.text.ifEmpty { x.passage }, meta = b.title, at = i))
            for ((i, x) in b.items(NoteKind.Word).withIndex()) x.raw.str("tr").let { t -> if (fits(w, x.word, x.meaning, t)) put(Hit(Kind.Word, b.id, x.id, x.word, listOf(t, x.meaning).filter { it.isNotEmpty() }.joinToString(" · "), b.title, at = i)) }; for ((i, c) in b.chars.withIndex()) if (fits(w, c.name, c.alias, c.desc)) put(Hit(Kind.Char, b.id, c.id, c.name, listOf(c.alias, c.desc).filter { it.isNotEmpty() }.joinToString(" · "), b.title, at = i))
            // a highlight that is an entry's place is found as that entry; here only when it holds words of its own
            val own = NoteKind.entries.filter { it != NoteKind.Char }.flatMap { b.items(it) }.map { it.id }.toSet(); for ((i, m) in b.marks.withIndex()) if ((m.str("item") !in own || m.str("note").isNotEmpty()) && fits(w, m.str("text"), m.str("note"), m.strs("tags").joinToString(" "))) put(Hit(Kind.Mark, b.id, m.str("id"), m.str("text"), m.str("note"), listOf(m.str("chLabel").tr, b.title).filter { it.isNotEmpty() }.joinToString(" · "), m.int("ch"), m.int("p"), i)) }
        for (n in novels) if (n.book.isEmpty() && fits(w, n.title, n.author)) put(Hit(Kind.Novel, "", "${n.id}", n.title, n.author, n.siteName)); return out }

    /** Where the words stand in a text, and the part of it round the first when it is long: (from, to, [spans in the text]). */
    fun spans(text: String, w: List<String>, limit: Int = 140): Triple<Int, Int, List<IntRange>> { val s = text.take(4000); val n = StringBuilder(); val from = ArrayList<Int>(); s.forEachIndexed { i, c -> for (x in if (c.isWhitespace()) " " else Words.norm("$c")) { n.append(x); from.add(i) } }; val l = ArrayList<IntRange>()
        for (t in w) { var i = n.indexOf(t); while (i >= 0) { l.add(from[i]..from[i + t.length - 1]); i = n.indexOf(t, i + t.length) } }; val first = l.minOfOrNull { it.first }; val a = if (s.length > limit && first != null) maxOf(0, first - 35) else 0; return Triple(a, minOf(s.length, a + limit), l) }
    private fun marked(s: String, w: List<String>, c: Color) = spans(s, w).let { (a, b, l) -> buildAnnotatedString { if (a > 0) append("…"); val base = length; append(s.substring(a, b)); for (r in l) { val x = maxOf(r.first, a); val y = minOf(r.last + 1, b); if (x < y) addStyle(SpanStyle(background = c), base + x - a, base + y - a) }; if (b < s.length) append("…") } }

    /** the last eight searches */
    private val recent get() = Library.state.settings.raw.strs("recentSearches")
    private fun remember(q: String) { val t = q.trim(); if (t.length >= 2) Library.set("recentSearches" to (listOf(t) + recent.filter { it != t }).take(8)) }
    private fun go(h: Hit) { when (h.kind) { Kind.Book -> BookLayer.open(h.book); Kind.Char -> Characters.open(h.book, h.item); Kind.Mark -> { val n = Library.state.book(h.book)?.novel; if (n != null) Readers.open(n.novelID, h.book, chapter = h.ch, p = h.p) else Notebooks.open(h.book, "mark") }; Kind.Novel -> Novels.novel(h.item.toInt())?.let(Browsing::show); else -> NoteForms.open(NoteRef(h.book, NoteKind.entries.first { it.name == h.kind.name }, h.item)) } }

    fun open(q: String = "") = Over.sheet(tall = true) { Sheet(q, it) }
    @Composable private fun Sheet(first: String, close: () -> kotlin.Unit) { var q by remember { mutableStateOf(first) }; val l = L; var w by remember { mutableStateOf(emptyList<String>()) }; var found by remember { mutableStateOf<Map<Kind, List<Hit>>?>(null) }; val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { if (first.isEmpty()) try { focus.requestFocus() } catch (_: IllegalStateException) {} }; val novels = Novels.list
        LaunchedEffect(q) { val t = tokens(q); if (t.isEmpty()) { found = null; w = t; return@LaunchedEffect }; if (!Images.eager) delay(250); val st = Library.state; val r = if (Images.eager) run(st, novels, t) else withContext(Dispatchers.Default) { run(st, novels, t) }; w = t; found = r }
        SheetPage("بحث", close, scroll = false) { Field(q, { q = it }, "ابحث في كتبك وملاحظاتك…", Modifier.focusRequester(focus), icon = Ic.Search, clear = true, keys = KeyboardOptions(imeAction = ImeAction.Search), actions = KeyboardActions { remember(q) }); val f = found; val hits = f?.values?.flatten()
            if (f == null) Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Hint("ابحث بكلمة من العنوان أو المؤلف، أو من اقتباس أو فكرة أو معلومة أو كلمة أو شخصية أو تظليل. الهمزات والتشكيل ما تفرق.")
                val old = recent; if (old.isNotEmpty()) { Row(verticalAlignment = Alignment.CenterVertically) { T("عمليات البحث الأخيرة", body(13, Semi, l.ink2), Modifier.weight(1f)); T("مسح", body(13.5, Medium, l.primary), Modifier.press { Library.set("recentSearches" to emptyList<String>()) }.padding(6.dp)) }; Group { old.forEachIndexed { i, s -> Cell(last = i == old.size - 1, m = Modifier.pressRow { q = s }) { Icon(Ic.History, 18, l.ink2); Plain(s, body(16), Modifier.weight(1f), 1) } } } } }
            else if (hits!!.isEmpty()) T("ما لقيت شيئًا يطابق بحثك.", body(15, color = l.ink2), Modifier.fillMaxWidth().padding(top = 20.dp), align = TextAlign.Center)
            else LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 30.dp + LocalInsets.current.bottom)) { for ((k, x) in f) if (x.isNotEmpty()) { item("t$k") { T(k.title, body(13, Semi, l.ink2), Modifier.padding(top = 14.dp, bottom = 4.dp)) }; items(x, { it.key }) { h -> Line(h, w) { remember(q); close(); go(h) } } } } } }
    @Composable private fun Line(h: Hit, w: List<String>, run: () -> kotlin.Unit) { val l = L; val said = h.kind == Kind.Quote || h.kind == Kind.Mark; val c = l.accentSoft
        Box(Modifier.fillMaxWidth().press(run = run)) { Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), Arrangement.spacedBy(12.dp)) { val b = Library.state.book(h.book); if (h.kind == Kind.Book && b != null) Cover(b, 57.dp, radius = 5.dp, marks = false) else Box(Modifier.size(38.dp).clip(Corner.small).background(l.surface2), Alignment.Center) { Icon(h.kind.icon, 18, l.primary) }
            @Composable fun side(s: androidx.compose.ui.text.TextStyle): androidx.compose.ui.text.TextStyle { return s.copy(textDirection = if (Lang.english) TextDirection.ContentOrLtr else TextDirection.ContentOrRtl, textAlign = if (Lang.english) TextAlign.Left else TextAlign.Right) }
            Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) { Rich(marked(h.title, w, c), side(if (said) quote(16) else body(16, Semi)), Modifier.fillMaxWidth(), if (h.kind == Kind.Book || h.kind == Kind.Novel) 2 else 3); if (h.detail.isNotEmpty()) Rich(marked(h.detail, w, c), side(body(13.5, color = l.ink2)), Modifier.fillMaxWidth(), 2); if (h.meta.isNotEmpty()) Plain(h.meta, body(12, color = l.ink2), lines = 1) } }
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(1.dp).background(l.line)) } }
}

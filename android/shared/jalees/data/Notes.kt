package jalees.data

import jalees.base.*

// What is kept from a book: made, saved and taken out, always with what goes with it (ItemForm.swift, NotebookParts.swift).

/** The fields of a form he turns on and off himself: one that is off is only a name in «خيارات أكثر», unless something is written in it. */
object FormFields {
    class Field(val id: String, val name: String, val on: Boolean = true)
    fun all(k: NoteKind): List<Field> = when (k) {
        NoteKind.Char -> listOf(Field("alias", "اللقب"), Field("role", "رئيسية أو ثانوية"), Field("gender", "ذكر أو أنثى"), Field("first", "أول ظهور"), Field("org", "الانتماء أو المنظمة"), Field("orgRole", "دوره أو رتبته"), Field("desc", "الوصف"), Field("custom", "حقولك"), Field("rel", "العلاقات"), Field("tags", "الوسوم"),
            Field("importance", "الأهمية", false), Field("age", "العمر", false), Field("appearance", "الشكل", false), Field("traits", "الصفات", false), Field("flaws", "العيوب", false), Field("death", "الموت", false))
        NoteKind.Quote -> listOf(Field("note", "ملاحظتك"), Field("loc", "المكان"), Field("speaker", "القائل"), Field("fav", "من المفضّلة"), Field("spoiler", "فيه حرق"), Field("tags", "الوسوم"))
        NoteKind.Thought -> listOf(Field("loc", "المكان"), Field("spoiler", "فيها حرق"), Field("passage", "النص اللي ألهمك"), Field("tags", "الوسوم"))
        NoteKind.Info -> listOf(Field("type", "نوعها"), Field("passage", "النص من الكتاب"), Field("loc", "المكان"), Field("tags", "الوسوم"))
        NoteKind.Word -> listOf(Field("lang", "لغة الكلمة"), Field("meaning", "المعنى"), Field("ex", "جملة من الكتاب"), Field("loc", "المكان"), Field("tags", "الوسوم"))
    }
    fun on(k: NoteKind, id: String, s: Settings) = s.raw.obj("fields").obj(k.key).bool(id, all(k).firstOrNull { it.id == id }?.on ?: true)
    fun set(k: NoteKind, id: String, v: Boolean) { val f = Library.state.settings.raw.obj("fields"); Library.set("fields" to f.with(k.key to f.obj(k.key).with(id to v))) }
}

object Notes {
    /** The chapter a novel's reader is in: its number when the site numbers it. */
    fun here(b: Book): Double? { val n = b.novel ?: return b.pos.takeIf { it > 0 }; if (n.loc > 0 && n.cur >= 0) return n.loc.toDouble(); return Regex("\\d+").find(n.curLabel)?.value?.toDoubleOrNull() ?: if (n.cur >= 0) n.cur + 1.0 else null }

    fun blank(k: NoteKind, b: Book, fromNotebook: Boolean = false): JObj {
        val at = if (fromNotebook) null else here(b); val base = jobj("id" to uid(), "at" to now(), "loc" to at, "vol" to b.vi, "read" to b.readNo)
        return when (k) {
            NoteKind.Quote -> base.with("text" to "", "speakerId" to "", "speakerName" to "", "fav" to false)
            NoteKind.Thought -> base.with("text" to "", "passage" to "")
            NoteKind.Info -> base.with("text" to "", "passage" to "", "type" to "general")
            NoteKind.Word -> base.with("word" to "", "lang" to if (b.lang != "ar") b.lang else "ar", "tr" to "", "meaning" to "", "ex" to "", "srs" to null)
            NoteKind.Char -> jobj("id" to uid(), "at" to now(), "name" to "", "alias" to "", "role" to "", "gender" to "", "age" to "", "desc" to "", "importance" to "", "death" to "", "appearance" to "", "traits" to "", "flaws" to "", "change" to "", "challenges" to "",
                "photo" to null, "first" to at, "firstVol" to b.vi, "rel" to emptyList<JObj>(), "custom" to emptyList<JObj>())
        }
    }
    fun picture(k: NoteKind) = if (k == NoteKind.Char) "photo" else "img"

    /** the tags with the one still in the field */
    fun tags(typed: String, l: List<String>): List<String> { val t = typed.replace("#", "").trim().take(30); return if (t.isEmpty() || t in l) l else l + t }

    /** An entry as it will be kept, or what it still needs (a String). */
    fun ready(k: NoteKind, o: JObj, passage: Boolean = true, typedTag: String = ""): Any {
        var x = o; fun t(n: String) = x.str(n).trim()
        when (k) {
            NoteKind.Quote, NoteKind.Thought, NoteKind.Info -> {
                x = x.with("text" to t("text")); val pic = k == NoteKind.Quote && !x.optStr("img").isNullOrEmpty()
                if (x.str("text").isEmpty() && !pic) return when (k) { NoteKind.Quote -> "اكتب الاقتباس أو صوّره."; NoteKind.Info -> "اكتب المعلومة."; else -> "اكتب الفكرة." }
                if (k == NoteKind.Quote) { if (!pic) x = x.without("img"); if (x.str("speakerId") != "__o") x = x.with("speakerName" to "") }
                if (k == NoteKind.Thought && !passage) x = x.with("passage" to "")
            }
            NoteKind.Word -> { x = x.with("word" to t("word")); if (x.str("word").isEmpty()) return "اكتب الكلمة."; if (x.str("lang") == "ar") x = x.with("tr" to "") }
            NoteKind.Char -> { x = x.with("name" to t("name")); if (x.str("name").isEmpty()) return "اكتب اسم الشخصية."
                x = x.with("rel" to x.objs("rel").filter { it.str("to").isNotEmpty() && (RelKind.of(it.str("type")) != null || it.str("label").isNotBlank()) }, "custom" to x.objs("custom").filter { it.str("k").isNotBlank() || it.str("v").isNotBlank() }) }
        }
        val l = tags(typedTag, x.strs("tags")).map { it.trim() }.filter { it.isNotEmpty() }.distinct(); return if (x["tags"] != null || l.isNotEmpty()) x.with("tags" to l) else x
    }
    fun save(book: String, k: NoteKind, x: JObj) = Library.changeBook(book) { b ->
        val id = x.str("id"); val old = b.raw.objs(k.listKey); var l = if (old.any { it.str("id") == id }) old.map { if (it.str("id") == id) x else it } else old + x
        // a relation goes both ways, each side in its own words: «أمه» here is «ابنها» there
        if (k == NoteKind.Char) l = Relations.mirror(l, x); b.edit(k.listKey to l) }

    /** What a deletion took out of a book, to put back into the book as it is then: a session saved or a page read in between stays. */
    class Taken(val book: String) { /** one whose twin stays (two with one id, from an old import): put back beside it */ val twins = HashSet<String>(); val objects = ArrayList<Triple<String, Int, JObj>>(); val rels = ArrayList<Pair<String, JObj>>(); val speakers = ArrayList<Pair<String, String>>(); val links = ArrayList<Triple<String, String, String>>() }

    /** One thing out of a book with what goes with it: an entry's highlights; a highlight leaves its entry unmarked; a character leaves the others' relations, its quotes keep its name. [key]: the list it is in. */
    fun take(b: Book, key: String, id: String, r: Taken): Book {
        if (id.isEmpty()) return b
        var raw = b.raw; val list = raw.objs(key); val at = list.indexOfFirst { it.str("id") == id }; if (at < 0) return b
        val o = list[at]; r.objects.add(Triple(key, at, o)); if (list.count { it.str("id") == id } > 1) r.twins.add(id); raw = raw.with(key to list.filterIndexed { i, _ -> i != at })
        when (key) {
            "marks" -> NoteKind.entries.firstOrNull { it.key == o.str("kind") && it != NoteKind.Char }?.let { k -> val item = o.str("item"); if (raw.objs(k.listKey).any { it.str("id") == item && it["mark"] != null }) { raw = raw.with(k.listKey to raw.objs(k.listKey).map { if (it.str("id") == item) it.without("mark") else it }); r.links.add(Triple(k.listKey, item, id)) } }
            "bmarks" -> {}
            "chars" -> { raw = raw.with("chars" to raw.objs("chars").map { c -> val (gone, left) = c.objs("rel").partition { it.str("to") == id }; gone.forEach { r.rels.add(c.str("id") to it) }; if (gone.isEmpty()) c else c.with("rel" to left) },
                "quotes" to raw.objs("quotes").map { q -> if (q.str("speakerId") == id) { r.speakers.add(q.str("id") to id); q.with("speakerId" to "__o", "speakerName" to o.str("name")) } else q }) }
            else -> { val marks = raw.objs("marks"); if (marks.any { it.str("item") == id }) { marks.forEachIndexed { i, m -> if (m.str("item") == id) r.objects.add(Triple("marks", i, m)) }; raw = raw.with("marks" to marks.filter { it.str("item") != id }) } }
        }
        return Book(raw)
    }
    fun put(b: Book, r: Taken): Book {
        var raw = b.raw
        for ((key, i, o) in r.objects.sortedBy { it.second }) { val l = raw.objs(key); if (o.str("id") in r.twins && o !in l || l.none { it.str("id") == o.str("id") }) raw = raw.with(key to l.toMutableList().also { it.add(i.coerceIn(0, l.size), o) }) }
        if (r.rels.isNotEmpty()) raw = raw.with("chars" to raw.objs("chars").map { c -> val back = r.rels.filter { it.first == c.str("id") }.map { it.second }.filter { x -> c.objs("rel").none { it.str("to") == x.str("to") } }; if (back.isEmpty()) c else c.with("rel" to c.objs("rel") + back) })
        if (r.speakers.isNotEmpty()) raw = raw.with("quotes" to raw.objs("quotes").map { q -> val who = r.speakers.firstOrNull { it.first == q.str("id") }?.second; if (who != null && q.str("speakerId") == "__o") q.with("speakerId" to who, "speakerName" to "") else q })
        for ((key, item, mark) in r.links) raw = raw.with(key to raw.objs(key).map { if (it.str("id") == item && it["mark"] == null) it.with("mark" to mark) else it })
        return Book(raw)
    }
    fun delete(book: String, key: String, id: String): Taken? { val b = Library.state.book(book) ?: return null; if (id.isEmpty() || b.raw.objs(key).none { it.str("id") == id }) return null; val r = Taken(book); Library.changeBook(book) { take(it, key, id, r) }; return r }
    fun restore(l: List<Taken>) { for (r in l) Library.changeBook(r.book) { put(it, r) } }

    /** The entry as text to copy. */
    fun plain(b: Book, k: NoteKind, x: JObj): String = when (k) {
        NoteKind.Quote -> "«${x.str("text")}»\n— ${b.title}" + if (b.author.isEmpty()) "" else "، ${b.author}"
        NoteKind.Thought, NoteKind.Info -> listOf(x.str("text"), x.str("passage").let { if (it.isEmpty()) "" else "«$it»" }).filter { it.isNotEmpty() }.joinToString("\n\n")
        NoteKind.Word -> listOf(x.str("word"), x.str("meaning"), x.str("tr")).filter { it.isNotEmpty() }.joinToString(" — ")
        NoteKind.Char -> listOf(x.str("name"), x.str("desc")).filter { it.isNotEmpty() }.joinToString(": ")
    }
}

/** his colours for the kinds of information (Settings), or their own */
fun InfoType.chosen(s: Settings = Library.state.settings): MarkColor = s.raw.obj("infoColors").str(key).let { c -> MarkColor.entries.firstOrNull { it.key == c } } ?: MarkColor.of(color)

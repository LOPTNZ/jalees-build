package jalees.novels

import jalees.base.*

/** The rest of a backup (BackupMore.swift): the reader's look and menu, replacement rules, history, each chapter's place, translations and their glossary, how names are said. Novels go by their address and chapters by theirs. Never a key, his server's address or its token; no downloaded chapters. */
object BackupMore {
    private val settings = setOf("reader.prefs", "reader.theme", "reader.themes", "reader.menu", "reader.lastColor", "reader.lock", "reader.ahead", "nv.hideNext", "browse.order", "browse.hidden", "tr.style", "tr.marks", "tts.engine", "tts.gvoice", "tts.speed", "updates.background", "updates.badge", "history.cleared", "history.clearedFrom", "epub.units.v1")
    private val kinds = listOf("tts.voice.", "epub.", "pdf."); private val ofNovel = setOf("alert.", "alert.last.", "nu.", "nu.alt.", "recap.", "tr.follow.", "tr.notes.", "tr.view.", "translate.", "replace.")
    /** what a kept key is: one novel's (what, and which), a setting (""), or nothing of a backup's (null) */
    fun kind(k: String): Pair<String, Int>? { val d = k.lastIndexOf('.'); val id = k.substring(d + 1).toIntOrNull(); if (d >= 0 && id != null && k.substring(0, d + 1) in ofNovel) return k.substring(0, d + 1) to id; return if (k in settings || kinds.any { k.startsWith(it) } || k.startsWith("replace.")) "" to 0 else null }

    private class Part(val name: String, val sql: String, val cols: List<String>)
    private val parts = listOf(Part("history", "SELECT h.novel, c.url, h.at, h.secs FROM history h JOIN chapters c ON c.id=h.chapter ORDER BY h.at", listOf("url", "at", "secs")), Part("places", "SELECT novel, url, pos_p, pos_o FROM chapters WHERE pos_p>0 OR pos_o>0", listOf("url", "pos_p", "pos_o")), Part("found", "SELECT novel, url, found FROM chapters WHERE found IS NOT NULL", listOf("url", "found")),
        Part("terms", "SELECT novel, s, t, k, g, mine FROM terms", listOf("s", "t", "k", "g", "mine")), Part("says", "SELECT novel, name, say, mine FROM says", listOf("name", "say", "mine")), Part("mirrors", "SELECT novel, source, url FROM mirrors", listOf("source", "url")),
        Part("translated", "SELECT c.novel, c.url, t.title, t.paras, t.breaks, t.mode, t.at FROM translations t JOIN chapters c ON c.id=t.chapter", listOf("url", "title", "paras", "breaks", "mode", "at")))

    fun export(): JObj {
        val urls = Db.query("SELECT id, url FROM novels WHERE source!='sample'").associate { it.int("id") to it.str("url") }; val set = LinkedHashMap<String, Any?>(); val of = LinkedHashMap<String, LinkedHashMap<String, Any?>>(); fun box(u: String) = of.getOrPut(u) { LinkedHashMap() }
        for (r in Db.query("SELECT k, v FROM kv")) { val v = r.str("v"); if (v.isEmpty()) continue; val (what, id) = kind(r.str("k")) ?: continue; if (what.isEmpty()) set[r.str("k")] = v else urls[id]?.let { u -> @Suppress("UNCHECKED_CAST") (box(u).getOrPut("kv") { LinkedHashMap<String, Any?>() } as LinkedHashMap<String, Any?>)[what] = v } }
        for (p in parts) for ((n, l) in Db.query(p.sql).groupBy { it.int("novel") }) urls[n]?.let { u -> box(u)[p.name] = l.map { r -> p.cols.map { r[it] } } }
        return jobj("set" to set, "novels" to of)
    }

    /** after the novels themselves are back: each one's things under its number here */
    fun restore(o: JObj) { val ids = Db.query("SELECT id, url FROM novels").associate { it.str("url") to it.int("id") }
        Db.together {
            // (a file from somebody else: only what a backup carries)
            for ((k, v) in o.obj("set")) if (kind(k)?.first == "" && v is String) Db.set(k, v)
            for ((u, x) in o.obj("novels")) { val id = ids[u] ?: continue; @Suppress("UNCHECKED_CAST") val n = x as? JObj ?: continue; for ((what, v) in n.obj("kv")) if (what in ofNovel && v is String) Db.set(what + id, v)
                val ch = Db.query("SELECT id, url FROM chapters WHERE novel=?", id).associate { it.str("url") to it.int("id") }; fun d(v: Any?) = (v as? Number)?.toDouble() ?: 0.0
                fun rows(name: String, width: Int, f: (List<Any?>) -> Unit) { for (r in n.arr(name)) if (r is List<*> && r.size >= width) f(r) }
                fun c(v: Any?) = (v as? String)?.let { ch[it] }
                if (n["history"] != null) Db.run("DELETE FROM history WHERE novel=?", id)
                rows("history", 3) { r -> c(r[0])?.let { Db.run("INSERT INTO history(novel,chapter,at,secs) VALUES(?,?,?,?)", id, it, d(r[1]), d(r[2])) } }; rows("places", 3) { r -> c(r[0])?.let { Db.run("UPDATE chapters SET pos_p=?, pos_o=? WHERE id=?", d(r[1]).toInt(), d(r[2]), it) } }; rows("found", 2) { r -> c(r[0])?.let { Db.run("UPDATE chapters SET found=? WHERE id=?", d(r[1]), it) } }
                rows("terms", 5) { r -> if (r[0] is String && r[1] is String) Db.run("INSERT OR REPLACE INTO terms(novel,s,t,k,g,mine) VALUES(?,?,?,?,?,?)", id, r[0], r[1], r[2] as? String, r[3] as? String, d(r[4]).toInt()) }; rows("says", 3) { r -> if (r[0] is String && r[1] is String) Db.run("INSERT OR REPLACE INTO says(novel,name,say,mine) VALUES(?,?,?,?)", id, r[0], r[1], d(r[2]).toInt()) }
                rows("mirrors", 2) { r -> if (r[0] is String && r[1] is String) Db.run("INSERT OR IGNORE INTO mirrors(novel,source,url) VALUES(?,?,?)", id, r[0], r[1]) }; rows("translated", 6) { r -> val k = c(r[0]); if (k != null && r[2] is String) Db.run("INSERT OR REPLACE INTO translations(chapter,title,paras,breaks,mode,at) VALUES(?,?,?,?,?,?)", k, r[1] as? String, r[2], r[3] as? String, r[4] as? String, d(r[5])) } }
        } }
}

/** A backup on another phone: novels and chapters have other numbers there. Each book is told its novel's number here, and each highlight, bookmark and note its chapter's: by the numbers the backup carries (2.8 on), and for an older one by the chapter's own words kept with the highlight («الفصل 12: …»). */
object Relink {
    fun all(books: List<jalees.data.Book>, moved: Map<Int, Int>): List<jalees.data.Book> { val n = Db.query("SELECT id, book FROM novels WHERE book IS NOT NULL AND book!=''").associate { it.str("book") to it.int("id") }
        return books.map { b -> val id = n[b.id]; val o = b.raw.optObj("novel"); if (id == null || o == null) b else jalees.data.Book(one(b.raw.with("novel" to o.with("id" to id)), Novels.chapters(id), moved)) } }
    fun one(raw: JObj, l: List<Chapter>, moved: Map<Int, Int>): JObj { val here = l.associateBy { it.id }
        fun to(ch: Int, s: String): Int { moved[ch]?.let { return it }; val c = here[ch]; if (c != null && (s.isBlank() || says(c, s))) return ch; return l.firstOrNull { says(it, s) }?.id ?: ch }
        var b = raw; for (k in listOf("marks", "bmarks")) if (b[k] != null) b = b.with(k to b.objs(k).map { m -> if (m.int("ch") == 0) m else m.with("ch" to to(m.int("ch"), m.str("chLabel"))) })
        for (k in listOf("quotes", "thoughts", "infos", "words")) b = b.with(k to b.objs(k).map { x -> val nv = x.optObj("nv"); if (nv == null || nv.int("ch") == 0) x else x.with("nv" to nv.with("ch" to to(nv.int("ch"), nv.str("label")))) }); return b }
    /** whether these are this chapter's words: its whole line, its label, its title, or its number at the start of them */
    fun says(c: Chapter, label: String): Boolean { val t = label.trim(); if (t.isEmpty()) return false; val line = if (c.numbered && c.title.isNotEmpty()) c.label + ": " + c.title else c.label; if (t == line || t == c.label || c.title.isNotEmpty() && t == c.title) return true
        return c.numbered && Regex("^(?:الفصل|القسم|Chapter|Section|ch\\.?)\\s*([0-9.]+)", RegexOption.IGNORE_CASE).find(t)?.groupValues?.get(1)?.trim('.') == c.num }
}

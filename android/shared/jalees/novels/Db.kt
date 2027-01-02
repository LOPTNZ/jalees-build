package jalees.novels

import jalees.base.*

/** Novels, chapters and their text, in the iPhone's own shape (DB.swift, version 11), so a backup's rows fit as they are. The phone gives the database itself; on the PC it is the same file format. */
interface Sql {
    /** one statement; the id of the row it put in, or 0 */
    fun run(sql: String, vararg args: Any?): Long
    /** rows by their columns' names: whole numbers, fractions, words */
    fun query(sql: String, vararg args: Any?): List<JObj>
    /** all of it, or none */
    fun together(body: () -> Unit)
    var version: Int
}

object Db {
    lateinit var sql: Sql
    val open get() = ::sql.isInitialized
    fun run(s: String, vararg a: Any?) = sql.run(s, *a)
    fun query(s: String, vararg a: Any?) = sql.query(s, *a)
    fun one(s: String, vararg a: Any?) = sql.query(s, *a).firstOrNull()
    fun count(s: String, vararg a: Any?) = one(s, *a)?.values?.firstOrNull().let { (it as? Number)?.toInt() ?: 0 }
    fun together(body: () -> Unit) = sql.together(body)

    fun open(s: Sql) {
        sql = s
        if (s.version < 11) {
            for (t in listOf(
                "novels(id INTEGER PRIMARY KEY AUTOINCREMENT, source TEXT NOT NULL, url TEXT NOT NULL UNIQUE, title TEXT NOT NULL, author TEXT, cover TEXT, summary TEXT, status TEXT, total INTEGER DEFAULT 0, added REAL, updated REAL, opened REAL, cur_chapter INTEGER, cur_p INTEGER DEFAULT 0, cur_o REAL DEFAULT 0, book TEXT, translator TEXT, genres TEXT)",
                "chapters(id INTEGER PRIMARY KEY AUTOINCREMENT, novel INTEGER NOT NULL REFERENCES novels(id) ON DELETE CASCADE, idx INTEGER NOT NULL, num TEXT, title TEXT, url TEXT NOT NULL, volume TEXT, date TEXT, read INTEGER DEFAULT 0, words INTEGER DEFAULT 0, pos_p INTEGER DEFAULT 0, pos_o REAL DEFAULT 0, found REAL, locked INTEGER DEFAULT 0, UNIQUE(novel, url))",
                "texts(chapter INTEGER PRIMARY KEY REFERENCES chapters(id) ON DELETE CASCADE, title TEXT, paras TEXT NOT NULL, removed INTEGER DEFAULT 0, kept INTEGER DEFAULT 0, fetched REAL, breaks TEXT)",
                "kv(k TEXT PRIMARY KEY, v TEXT)", "history(id INTEGER PRIMARY KEY, novel INTEGER, chapter INTEGER, at REAL, secs REAL DEFAULT 0)",
                "comments(chapter INTEGER PRIMARY KEY, json TEXT NOT NULL, total INTEGER DEFAULT 0, at REAL)", "commenters(novel INTEGER NOT NULL, author TEXT NOT NULL, n INTEGER NOT NULL, PRIMARY KEY(novel, author))",
                "mirrors(novel INTEGER NOT NULL, source TEXT NOT NULL, url TEXT NOT NULL, PRIMARY KEY(novel, url))",
                "translations(chapter INTEGER PRIMARY KEY REFERENCES chapters(id) ON DELETE CASCADE, title TEXT, paras TEXT NOT NULL, breaks TEXT, mode TEXT, at REAL)",
                "terms(novel INTEGER NOT NULL, s TEXT NOT NULL COLLATE NOCASE, t TEXT NOT NULL, k TEXT, g TEXT, mine INTEGER DEFAULT 0, PRIMARY KEY(novel, s))", "says(novel INTEGER NOT NULL, name TEXT NOT NULL, say TEXT NOT NULL, mine INTEGER DEFAULT 0, PRIMARY KEY(novel, name))")) run("CREATE TABLE IF NOT EXISTS $t")
            for (i in listOf("chapters_order ON chapters(novel, idx)", "history_at ON history(at)", "history_chapter ON history(chapter)")) run("CREATE INDEX IF NOT EXISTS $i")
            s.version = 11
        }
    }

    // small settings
    fun get(k: String): String? = one("SELECT v FROM kv WHERE k=?", k)?.optStr("v")
    fun set(k: String, v: String?) { if (v == null) run("DELETE FROM kv WHERE k=?", k) else run(/* (Android 8 to 10 have an SQLite from before «ON CONFLICT … DO UPDATE») */ "INSERT OR REPLACE INTO kv(k,v) VALUES(?,?)", k, v) }
}

/** His server's token and his keys: kept by the phone under its own lock, never in the database or a backup. */
interface Secrets { fun get(k: String): String?; fun set(k: String, v: String?) }
var secrets: Secrets = object : Secrets { private val m = HashMap<String, String>(); override fun get(k: String) = m[k]; override fun set(k: String, v: String?) { if (v == null) m.remove(k) else m[k] = v } }

/** seconds, as the iPhone's database keeps its times (the library keeps milliseconds) */
fun secs() = System.currentTimeMillis() / 1000.0

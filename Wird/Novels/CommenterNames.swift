import Foundation

/// Names for commenters (the same scheme as server/names.js; the pools are generated from it into CommenterNamePools.swift).
/// A site's comments often give only an id for the writer, never a name: each distinct id gets a stable, distinct,
/// natural-looking name, the same on every novel of that site. The choice is kept in the database, so a name never changes
/// and two writers of one scope never share one. A scope is a site («kolnovel»), or «site/novel» for a site whose comments
/// carry no stable id.
enum CommenterNames {
    /// FNV-1a over the UTF-8 bytes (what the server does, so both sides walk the same candidates).
    static func fnv(_ s: String) -> UInt32 {
        var h: UInt32 = 0x811c9dc5
        for b in s.utf8 { h ^= UInt32(b); h = h &* 0x01000193 }
        return h
    }

    private static func pools(_ lang: String) -> (first: [String], second: [String]) {
        lang == "en" ? (CommenterNamePools.enFirst, CommenterNamePools.enSecond) : (CommenterNamePools.arFirst, CommenterNamePools.arSecond)
    }

    /// The k-th candidate for a key: 0 a first name alone, 1…40 first name + a family name, then with a number too.
    static func candidate(lang: String, key: String, k: Int) -> String {
        let p = pools(lang)
        let first = p.first[Int(fnv(key + "#" + String(k)) % UInt32(p.first.count))]
        if k == 0 { return first }
        let name = first + " " + p.second[Int(fnv(key + "~" + String(k)) % UInt32(p.second.count))]
        return k <= 40 ? name : name + " " + String(k - 40 + 1)
    }

    /// The first candidate not in `used`.
    static func pick(lang: String, key: String, used: Set<String>) -> String {
        for k in 0..<100_000 {
            let n = candidate(lang: lang, key: key, k: k)
            if !used.contains(n) { return n }
        }
        return candidate(lang: lang, key: key, k: 100_000) + " " + String(Int(Date().timeIntervalSince1970))
    }

    // MARK: kept names

    private static var ready = false
    private static var usedCache: [String: Set<String>] = [:]

    private static func ensure() {
        guard !ready else { return }
        ready = true
        DB.shared.run("CREATE TABLE IF NOT EXISTS commenter_names(scope TEXT NOT NULL, author TEXT NOT NULL, name TEXT NOT NULL, PRIMARY KEY(scope, author))")
        DB.shared.run("CREATE UNIQUE INDEX IF NOT EXISTS commenter_names_unique ON commenter_names(scope, name)")
    }

    /// The writer's name on this scope: given once, kept for good.
    static func name(scope: String, author: String, lang: String = "ar") -> String {
        ensure()
        let db = DB.shared
        if let n = db.query("SELECT name FROM commenter_names WHERE scope=? AND author=?", [scope, author]).first?.str("name"), !n.isEmpty { return n }
        var used = usedCache[scope] ?? Set(db.query("SELECT name FROM commenter_names WHERE scope=?", [scope]).map { $0.str("name") })
        let n = pick(lang: lang, key: scope + "|" + author, used: used)
        db.run("INSERT OR IGNORE INTO commenter_names(scope, author, name) VALUES(?,?,?)", [scope, author, n])
        // another call may have taken the same name in between (the unique index refused ours): read what is there
        let kept = db.query("SELECT name FROM commenter_names WHERE scope=? AND author=?", [scope, author]).first?.str("name") ?? n
        used.insert(kept)
        usedCache[scope] = used
        return kept
    }

    /// For a comment: its writer's name. A site that gives no writer id at all: each comment is its own person within the novel.
    static func label(site: String, novel: Int, author: String, commentID: String, lang: String = "ar") -> String {
        author.isEmpty
            ? name(scope: site + "/" + String(novel), author: "c:" + commentID, lang: lang)
            : name(scope: site, author: author, lang: lang)
    }

    /// Old saved comments say «قارئ 3»: the number belongs to the novel's `commenters` table, which still has the writer's id.
    /// -> the new name, or nil when it is not an old label (or the writer is unknown).
    static func migrated(_ who: String, site: String, novel: Int, lang: String = "ar") -> String? {
        guard who.hasPrefix("قارئ "), let n = Int(who.dropFirst("قارئ ".count).trimmingCharacters(in: .whitespaces)), n > 0,
              let a = DB.shared.query("SELECT author FROM commenters WHERE novel=? AND n=?", [novel, n]).first?.str("author"), !a.isEmpty else { return nil }
        return name(scope: site, author: a, lang: lang)
    }
}

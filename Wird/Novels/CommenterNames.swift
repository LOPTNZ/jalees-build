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
        DB.shared.run("CREATE TABLE IF NOT EXISTS commenter_renames(scope TEXT NOT NULL, old TEXT NOT NULL, new TEXT NOT NULL, PRIMARY KEY(scope, old))")
    }

    // MARK: retired first names (2.5.1)

    /// A name whose first word left the pools: women's names (a man the app called Suad was wrong) and a few used for both.
    static func isRetired(_ name: String) -> Bool {
        CommenterNamePools.retired.contains(String(name.split(separator: " ").first ?? ""))
    }

    /// A stored name as it reads now (server/names.js currentIn does the same): one this phone gave from a retired first name
    /// is given again, once, and kept; one that came from the server takes the server's new name (syncRenames); else its
    /// first name is swapped for a man's chosen by the old name, so a retired name never shows.
    static func current(_ who: String, scopes: [String], lang: String = "ar") -> String {
        guard isRetired(who) else { return who }
        ensure()
        let db = DB.shared
        for scope in scopes {
            if let n = db.query("SELECT new FROM commenter_renames WHERE scope=? AND old=?", [scope, who]).first?.str("new"), !n.isEmpty { return n }
            if let a = db.query("SELECT author FROM commenter_names WHERE scope=? AND name=?", [scope, who]).first?.str("author"), !a.isEmpty {
                let used = Set(db.query("SELECT name FROM commenter_names WHERE scope=?", [scope]).map { $0.str("name") })
                let n = pick(lang: lang, key: scope + "|" + a, used: used)
                db.run("UPDATE commenter_names SET name=? WHERE scope=? AND author=?", [n, scope, a])
                db.run("INSERT OR REPLACE INTO commenter_renames(scope, old, new) VALUES(?,?,?)", [scope, who, n])
                usedCache[scope] = nil
                return n
            }
        }
        let p = pools(lang)
        var parts = who.split(separator: " ").map(String.init)
        parts[0] = p.first[Int(fnv("renamed|" + who) % UInt32(p.first.count))]
        return parts.joined(separator: " ")
    }

    private static var renamesAsked = false

    /// The server's renamed commenters (once a run, when a server is set): the comments that came from it show the same new
    /// names the server now sends.
    @MainActor
    static func syncRenames() async {
        guard !renamesAsked, ServerLink.isOn else { return }
        renamesAsked = true
        guard let d = try? await ServerLink.request("/names/renamed", timeout: 20),
              let all = (try? JSONSerialization.jsonObject(with: d)) as? [String: [String: String]] else { renamesAsked = false; return }
        ensure()
        DB.shared.transaction {
            for (scope, map) in all { for (old, new) in map { DB.shared.run("INSERT OR REPLACE INTO commenter_renames(scope, old, new) VALUES(?,?,?)", [scope, old, new]) } }
        }
    }

    /// The writer's name on this scope: given once, kept for good.
    static func name(scope: String, author: String, lang: String = "ar") -> String {
        ensure()
        let db = DB.shared
        if let n = db.query("SELECT name FROM commenter_names WHERE scope=? AND author=?", [scope, author]).first?.str("name"), !n.isEmpty {
            return isRetired(n) ? current(n, scopes: [scope], lang: lang) : n
        }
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

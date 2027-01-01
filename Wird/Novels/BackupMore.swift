import Foundation

/// The rest of a backup (2.7): what is kept beside the library. The reader's look and menu, the replacement rules, the
/// history, each chapter's place, the translations with their glossary, how names are said, NovelUpdates' information and
/// the recaps were all lost by moving to a new phone.
///
/// Novels go by their address and chapters by theirs (their numbers differ from phone to phone). Never in it: a key, a
/// password, his server's address or its token. Downloaded chapters are not in it either: they come again from the site.
@MainActor
enum BackupMore {
    /// settings, by their keys
    private static let settings: Set<String> = [
        "reader.prefs", "reader.theme", "reader.themes", "reader.menu", "reader.lastColor", "reader.lock", "reader.ahead", "nv.hideNext",
        "browse.order", "browse.hidden", "tr.style", "tr.marks", "tts.engine", "tts.gvoice", "tts.speed", "updates.background", "updates.badge",
        "history.cleared", "history.clearedFrom", "epub.units.v1"]
    /// a setting for each voice's language, where a book's file is, the rules for every novel
    private static let settingKinds = ["tts.voice.", "epub.", "pdf."]
    /// what belongs to one novel: this, then its number
    private static let ofNovel: Set<String> = ["alert.", "alert.last.", "nu.", "nu.alt.", "recap.", "tr.follow.", "tr.notes.", "tr.view.", "translate.", "replace."]

    enum Key: Equatable { case setting, novel(String, Int), no }

    /// What a kept key is: a setting, one novel's (what, and which), or nothing of a backup's.
    static func kind(_ k: String) -> Key {
        if let dot = k.lastIndex(of: "."), let id = Int(k[k.index(after: dot)...]), ofNovel.contains(String(k[...dot])) { return .novel(String(k[...dot]), id) }
        if settings.contains(k) || settingKinds.contains(where: k.hasPrefix) || k.hasPrefix("replace.") { return .setting }
        return .no
    }

    // MARK: out

    static func export() -> [String: Any] {
        let db = DB.shared
        let ids = Dictionary(db.query("SELECT id, url FROM novels WHERE source != 'sample'").map { ($0.int("id"), $0.str("url")) }, uniquingKeysWith: { a, _ in a })
        var set: [String: String] = [:], of: [String: [String: Any]] = [:]
        for r in db.query("SELECT k, v FROM kv") {
            let k = r.str("k"), v = r.str("v")
            guard !v.isEmpty else { continue }
            switch kind(k) {
            case .setting: set[k] = v
            case .novel(let what, let id):
                guard let u = ids[id] else { continue }
                var m = (of[u]?["kv"] as? [String: String]) ?? [:]
                m[what] = v
                of[u, default: [:]]["kv"] = m
            case .no: break
            }
        }
        func rows(_ name: String, _ sql: String, _ cols: [String]) {
            var by: [Int: [[Any]]] = [:]
            for r in db.query(sql) { by[r.int("novel"), default: []].append(cols.map { r[$0] ?? NSNull() }) }
            for (id, l) in by { if let u = ids[id] { of[u, default: [:]][name] = l } }
        }
        rows("history", "SELECT h.novel, c.url, h.at, h.secs FROM history h JOIN chapters c ON c.id = h.chapter ORDER BY h.at", ["url", "at", "secs"])
        rows("places", "SELECT novel, url, pos_p, pos_o FROM chapters WHERE pos_p > 0 OR pos_o > 0", ["url", "pos_p", "pos_o"])
        rows("found", "SELECT novel, url, found FROM chapters WHERE found IS NOT NULL", ["url", "found"])
        rows("terms", "SELECT novel, s, t, k, g, mine FROM terms", ["s", "t", "k", "g", "mine"])
        rows("says", "SELECT novel, name, say, mine FROM says", ["name", "say", "mine"])
        rows("mirrors", "SELECT novel, source, url FROM mirrors", ["source", "url"])
        rows("translated", "SELECT c.novel, c.url, t.title, t.paras, t.breaks, t.mode, t.at FROM translations t JOIN chapters c ON c.id = t.chapter",
             ["url", "title", "paras", "breaks", "mode", "at"])
        return ["set": set, "novels": of]
    }

    // MARK: in

    /// After the novels themselves are back (Novels.importAll): each one's things under its number here.
    static func restore(_ o: [String: Any]) {
        let db = DB.shared
        let ids = Dictionary(db.query("SELECT id, url FROM novels").map { ($0.str("url"), $0.int("id")) }, uniquingKeysWith: { a, _ in a })
        db.transaction {
            for (k, v) in (o["set"] as? [String: Any]) ?? [:] {
                // (a file from somebody else: only what a backup carries)
                if case .setting = kind(k), let s = v as? String { db.set(k, s) }
            }
            for (u, x) in (o["novels"] as? [String: Any]) ?? [:] {
                guard let id = ids[u], let n = x as? [String: Any] else { continue }
                for (what, v) in (n["kv"] as? [String: Any]) ?? [:] where ofNovel.contains(what) { if let s = v as? String { db.set(what + String(id), s) } }
                let chapters = Dictionary(db.query("SELECT id, url FROM chapters WHERE novel=?", [id]).map { ($0.str("url"), $0.int("id")) }, uniquingKeysWith: { a, _ in a })
                func rows(_ name: String, _ width: Int, _ f: ([Any?]) -> Void) {
                    for r in (n[name] as? [[Any]]) ?? [] where r.count >= width { f(r.map { $0 is NSNull ? nil : $0 }) }
                }
                func chapter(_ v: Any?) -> Int? { (v as? String).flatMap { chapters[$0] } }
                func d(_ v: Any?) -> Double { (v as? NSNumber)?.doubleValue ?? 0 }
                if n["history"] != nil { db.run("DELETE FROM history WHERE novel=?", [id]) }
                rows("history", 3) { r in
                    if let c = chapter(r[0]) { db.run("INSERT INTO history(novel,chapter,at,secs) VALUES(?,?,?,?)", [id, c, d(r[1]), d(r[2])]) }
                }
                rows("places", 3) { r in if let c = chapter(r[0]) { db.run("UPDATE chapters SET pos_p=?, pos_o=? WHERE id=?", [Int(d(r[1])), d(r[2]), c]) } }
                rows("found", 2) { r in if let c = chapter(r[0]) { db.run("UPDATE chapters SET found=? WHERE id=?", [d(r[1]), c]) } }
                rows("terms", 5) { r in
                    guard let s = r[0] as? String, let t = r[1] as? String else { return }
                    db.run("INSERT OR REPLACE INTO terms(novel,s,t,k,g,mine) VALUES(?,?,?,?,?,?)", [id, s, t, r[2] as? String, r[3] as? String, Int(d(r[4]))])
                }
                rows("says", 3) { r in
                    guard let s = r[0] as? String, let t = r[1] as? String else { return }
                    db.run("INSERT OR REPLACE INTO says(novel,name,say,mine) VALUES(?,?,?,?)", [id, s, t, Int(d(r[2]))])
                }
                rows("mirrors", 2) { r in
                    guard let s = r[0] as? String, let t = r[1] as? String else { return }
                    db.run("INSERT OR IGNORE INTO mirrors(novel,source,url) VALUES(?,?,?)", [id, s, t])
                }
                rows("translated", 6) { r in
                    guard let c = chapter(r[0]), let paras = r[2] as? String else { return }
                    db.run("INSERT OR REPLACE INTO translations(chapter,title,paras,breaks,mode,at) VALUES(?,?,?,?,?,?)",
                           [c, r[1] as? String, paras, r[3] as? String, r[4] as? String, d(r[5])])
                }
            }
        }
        ReaderSettings.shared.reload()
        Replacer.forget()
    }
}

/// A backup on another phone: novels and chapters have other numbers there. Each book is told its novel's number here,
/// and each highlight, bookmark and note its chapter's: by the numbers the backup carries (2.8 on), and for a backup
/// made before that by the chapter's own words kept with the highlight («الفصل 12: …»).
@MainActor
enum Relink {
    static func all(_ books: inout [Book], _ moved: [Int: Int]) {
        for n in DB.shared.query("SELECT id, book FROM novels WHERE book IS NOT NULL AND book != ''") {
            guard let i = books.firstIndex(where: { $0.id == n.str("book") }), books[i].raw["novel"] != nil else { continue }
            let id = n.int("id")
            var o = books[i].raw.obj("novel")
            o.set("id", Double(id))
            books[i].raw["novel"] = .object(o)
            books[i] = Book(one(books[i].raw, Novels.shared.chapters(id), moved))
        }
    }

    nonisolated static func one(_ raw: JSONObject, _ chapters: [ChapterRow], _ moved: [Int: Int]) -> JSONObject {
        let here = Dictionary(chapters.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
        func to(_ ch: Int, _ label: String) -> Int {
            if let m = moved[ch] { return m }
            if let c = here[ch], label.isEmpty || says(c, label) { return ch }
            return chapters.first { says($0, label) }?.id ?? ch
        }
        var b = raw
        for k in ["marks", "bmarks"] where b[k] != nil {
            b.set(k, objects: b.objs(k).map { m in var m = m; if m.int("ch") != 0 { m.set("ch", Double(to(m.int("ch"), m.str("chLabel")))) }; return m })
        }
        for k in ["quotes", "thoughts", "infos", "words"] {
            b.set(k, objects: b.objs(k).map { x in
                guard var nv = x["nv"]?.object, nv.int("ch") != 0 else { return x }
                var x = x
                nv.set("ch", Double(to(nv.int("ch"), nv.str("label"))))
                x["nv"] = .object(nv)
                return x
            })
        }
        return b
    }

    /// whether these are this chapter's words: its whole line, its label, or its number at the start of them
    nonisolated static func says(_ c: ChapterRow, _ label: String) -> Bool {
        let t = label.trimmingCharacters(in: .whitespaces)
        if t.isEmpty { return false }
        if t == c.line || t == c.label || (!c.title.isEmpty && t == c.title) { return true }
        guard c.numbered, let r = t.range(of: #"^(الفصل|القسم|Chapter|Section|ch\.?)\s*[0-9.]+"#, options: [.regularExpression, .caseInsensitive]) else { return false }
        return String(t[r]).filter { $0.isNumber || $0 == "." }.trimmingCharacters(in: CharacterSet(charactersIn: ".")) == c.num
    }
}

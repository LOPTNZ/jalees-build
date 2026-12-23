import Foundation
import JavaScriptCore

// ترجمة جليس (2.7): a novel read in Arabic whatever it was written in, or an amateur's Arabic put right.
//
// What is asked of Gemini, in which steps, and every check on what comes back is www/reader/translate.js, the same file the
// server runs. Here: the owner's choices, the translations and each novel's glossary kept on the phone, one chapter
// translated on the phone when it is asked for, and the server's part (whole novels, slowly) started and brought in.
//
// A translation has its chapter's own paragraphs, one for one, so places and the lines between scenes stay where they are.

/// A name or a term of a novel: as it is written there, and in Arabic. `mine`: his own words for it, never replaced.
struct Term: Identifiable, Equatable {
    var s: String
    var t: String
    var k = "other"
    var g = ""
    var mine = false
    /// the glossary it is in: a novel's, or 0 for every novel
    var novel = 0
    var id: String { "\(novel)|" + s.lowercased() }

    static let kinds: [(String, String)] = [("person", "شخصية"), ("place", "مكان"), ("power", "قوة ومهارة"), ("org", "منظمة وطائفة"),
                                            ("item", "غرض"), ("title", "لقب"), ("other", "مصطلح")]
    var kindName: String { Self.kinds.first { $0.0 == k }?.1 ?? "مصطلح" }
}

enum Translation {
    struct Stored {
        var title: String
        var paras: [String]
        var breaks: [Int]?
        var mode: String
        var at: Double
    }

    // MARK: his choices

    /// this novel is read in Jalees's translation (its chapters that have one; the others as they are)
    static func on(_ novel: Int) -> Bool { DB.shared.get("tr.view.\(novel)") == "1" }
    static func setOn(_ novel: Int, _ v: Bool) { DB.shared.set("tr.view.\(novel)", v ? "1" : nil) }
    /// the chapters he opens (and the next) are translated on the phone as he reads
    static func follows(_ novel: Int) -> Bool { DB.shared.get("tr.follow.\(novel)") == "1" }
    static func setFollows(_ novel: Int, _ v: Bool) { DB.shared.set("tr.follow.\(novel)", v ? "1" : nil) }

    static let styles: [(String, String)] = [("rich", "بليغ موجز"), ("plain", "سلس")]
    static var style: String {
        get { DB.shared.get("tr.style") ?? "rich" }
        set { DB.shared.set("tr.style", newValue) }
    }
    static let markStyles: [(String, String)] = [("quote", "“كلام”"), ("guil", "«كلام»"), ("dash", "– كلام"), ("", "كما هي")]
    static var marks: String {
        get { DB.shared.get("tr.marks") ?? "quote" }
        set { DB.shared.set("tr.marks", newValue) }
    }

    // MARK: the chapters

    static func has(_ chapter: Int) -> Bool { !DB.shared.query("SELECT 1 AS x FROM translations WHERE chapter=?", [chapter]).isEmpty }

    static func stored(_ chapter: Int) -> Stored? {
        guard let r = DB.shared.query("SELECT title, paras, breaks, mode, at FROM translations WHERE chapter=?", [chapter]).first,
              let d = r.str("paras").data(using: .utf8), let ps = (try? JSONSerialization.jsonObject(with: d)) as? [String], !ps.isEmpty else { return nil }
        let b = r.str("breaks").data(using: .utf8).flatMap { (try? JSONSerialization.jsonObject(with: $0)) as? [Int] }
        return Stored(title: r.str("title"), paras: ps, breaks: b, mode: r.str("mode"), at: r.dbl("at"))
    }

    static func keep(_ chapter: Int, _ s: Stored) {
        func json(_ v: Any) -> String? { (try? JSONSerialization.data(withJSONObject: v)).flatMap { String(data: $0, encoding: .utf8) } }
        guard let ps = json(s.paras) else { return }
        DB.shared.run("INSERT OR REPLACE INTO translations(chapter, title, paras, breaks, mode, at) VALUES(?,?,?,?,?,?)",
                      [chapter, s.title, ps, s.breaks.flatMap { json($0) }, s.mode, s.at])
    }

    static func drop(_ chapter: Int) { DB.shared.run("DELETE FROM translations WHERE chapter=?", [chapter]) }

    /// how many of a novel's chapters have one
    static func count(_ novel: Int) -> Int {
        DB.shared.query("SELECT COUNT(*) AS n FROM translations t JOIN chapters c ON c.id = t.chapter WHERE c.novel=?", [novel]).first?.int("n") ?? 0
    }

    /// The chapter as it is read: its translation where the novel is read in it and there is one, else the text itself.
    static func shown(_ t: ChapterText, _ ch: ChapterRow) -> ChapterText {
        guard on(ch.novel), let s = stored(ch.id) else { return t }
        return ChapterText(title: s.title.isEmpty ? t.title : s.title, paras: s.paras, removed: 0, breaks: s.breaks ?? t.breaks)
    }

    /// Most of its paragraphs are Arabic: it is proofread, not translated.
    static func isArabic(_ paras: [String]) -> Bool {
        var ar = 0, other = 0
        for p in paras.prefix(60) where !p.hasPrefix("\u{FFFC}") {
            for u in p.unicodeScalars {
                if (0x0620...0x064A).contains(u.value) { ar += 1 } else if u.properties.isAlphabetic { other += 1 }
            }
        }
        return ar > other
    }

    /// The same of a novel, from a chapter on the phone, else from its title.
    static func isArabic(novel: Novel) -> Bool {
        let r = DB.shared.query("SELECT t.paras AS p FROM texts t JOIN chapters c ON c.id = t.chapter WHERE c.novel=? LIMIT 1", [novel.id]).first?.str("p") ?? ""
        let ps = (r.data(using: .utf8).flatMap { (try? JSONSerialization.jsonObject(with: $0)) as? [String] }) ?? []
        return isArabic(ps.isEmpty ? [novel.title, novel.summary] : ps)
    }

    // MARK: the glossary

    /// A novel's terms, then the ones for every novel (its own word for a term wins).
    static func terms(_ novel: Int) -> [Term] {
        var seen = Set<String>()
        return DB.shared.query("SELECT novel, s, t, k, g, mine FROM terms WHERE novel IN (?, 0) ORDER BY novel DESC, rowid", [novel]).compactMap { r in
            let x = Term(s: r.str("s"), t: r.str("t"), k: r.str("k"), g: r.str("g"), mine: r.int("mine") != 0, novel: r.int("novel"))
            return seen.insert(x.s.lowercased()).inserted ? x : nil
        }
    }

    /// Names a chapter brought: only the ones not known yet.
    static func learn(_ novel: Int, _ list: [[String: Any]]) {
        let known = Set(terms(novel).map { $0.s.lowercased() })
        DB.shared.transaction {
            for x in list {
                let s = x.str("s"), t = x.str("t")
                guard !s.isEmpty, !t.isEmpty, !known.contains(s.lowercased()) else { continue }
                DB.shared.run("INSERT OR IGNORE INTO terms(novel, s, t, k, g, mine) VALUES(?,?,?,?,?,?)", [novel, s, t, x.str("k"), x.str("g"), x.int("mine")])
            }
        }
    }

    /// His word for a term: kept, and put in every chapter already translated. Returns how many chapters changed.
    @discardableResult
    static func set(_ x: Term, was: String?) -> Int {
        DB.shared.run("INSERT OR REPLACE INTO terms(novel, s, t, k, g, mine) VALUES(?,?,?,?,?,1)", [x.novel, x.s, x.t, x.k, x.g])
        guard let old = was, old != x.t else { return 0 }
        return swap(old, x.t, novel: x.novel)
    }

    static func remove(_ x: Term) { DB.shared.run("DELETE FROM terms WHERE novel=? AND s=?", [x.novel, x.s]) }

    /// The words of a term changed in the chapters translated so far (of one novel, or of all).
    private static func swap(_ from: String, _ to: String, novel: Int) -> Int {
        guard let js = TranslateScript() else { return 0 }
        let ids = DB.shared.query("SELECT t.chapter AS id FROM translations t JOIN chapters c ON c.id = t.chapter" + (novel == 0 ? "" : " WHERE c.novel=?"), novel == 0 ? [] : [novel]).map { $0.int("id") }
        var n = 0
        for id in ids {
            guard var s = stored(id), let r = js.swap(s.paras + [s.title], from, to) else { continue }
            s.title = r.last ?? s.title
            s.paras = Array(r.dropLast())
            keep(id, s)
            n += 1
        }
        return n
    }

    // MARK: what happened so far (the next chapter's context)

    static func notes(_ novel: Int) -> [String] {
        (DB.shared.get("tr.notes.\(novel)")?.data(using: .utf8)).flatMap { (try? JSONSerialization.jsonObject(with: $0)) as? [String] } ?? []
    }
    static func addNote(_ novel: Int, _ s: String) {
        guard !s.isEmpty else { return }
        let l = Array((notes(novel) + [s]).suffix(5))
        DB.shared.set("tr.notes.\(novel)", (try? JSONSerialization.data(withJSONObject: l)).flatMap { String(data: $0, encoding: .utf8) })
    }
}

/// speech.js in a small engine of its own: the signs of speech as the reader shows them, for what leaves the reader (the
/// EPUB he makes).
final class SpeechScript {
    private let ctx: JSContext

    init?() {
        guard let c = JSContext(), let u = Bundle.main.resourceURL?.appendingPathComponent("www/reader/speech.js"), let src = try? String(contentsOf: u, encoding: .utf8) else { return nil }
        c.evaluateScript(src)
        c.evaluateScript("function jUnify(p) { return Speech.unify(p); }")
        guard c.objectForKeyedSubscript("Speech")?.isObject == true else { return nil }
        ctx = c
    }

    func unify(_ paras: [String]) -> [String] {
        guard let r = ctx.objectForKeyedSubscript("jUnify")?.call(withArguments: [paras])?.toArray() as? [String], r.count == paras.count else { return paras }
        return r
    }
}

/// translate.js in a small engine of its own: one job at a time, spoken to in JSON.
final class TranslateScript {
    private let ctx: JSContext

    init?() {
        guard let c = JSContext(), let u = Bundle.main.resourceURL?.appendingPathComponent("www/reader/translate.js"), let src = try? String(contentsOf: u, encoding: .utf8) else { return nil }
        c.exceptionHandler = { _, e in NSLog("jalees translate.js: %@", e?.toString() ?? "") }
        c.evaluateScript(src)
        c.evaluateScript("""
        var S = null;
        function jStart(j) { S = JT.start(JSON.parse(j)); return S.parts.length; }
        function jAsk() { var q = JT.ask(S); return q ? JSON.stringify(q) : ''; }
        function jAnswer(t) { JT.answer(S, t); return JT.progress(S); }
        function jResult() { return JSON.stringify(JT.result(S)); }
        function jSwap(p, a, b) { var r = JT.swap(JSON.parse(p), a, b); return r.changed ? JSON.stringify(r.paras) : ''; }
        """)
        guard c.objectForKeyedSubscript("JT")?.isObject == true else { return nil }
        ctx = c
    }

    private func json(_ v: Any) -> String { (try? JSONSerialization.data(withJSONObject: v)).flatMap { String(data: $0, encoding: .utf8) } ?? "null" }
    private func call(_ f: String, _ args: [Any]) -> JSValue? { ctx.objectForKeyedSubscript(f)?.call(withArguments: args) }

    /// Begins a job; false when there is nothing in it to translate.
    func start(_ job: [String: Any]) -> Bool { (call("jStart", [json(job)])?.toInt32() ?? 0) > 0 }
    func ask() -> [String: Any]? {
        guard let s = call("jAsk", [])?.toString(), !s.isEmpty, let d = s.data(using: .utf8) else { return nil }
        return (try? JSONSerialization.jsonObject(with: d)) as? [String: Any]
    }
    /// The answer in; how far the job is now, 0 to 1.
    func answer(_ text: String) -> Double { call("jAnswer", [text])?.toDouble() ?? 0 }
    func result() -> [String: Any] {
        guard let d = call("jResult", [])?.toString()?.data(using: .utf8) else { return [:] }
        return ((try? JSONSerialization.jsonObject(with: d)) as? [String: Any]) ?? [:]
    }
    /// nil: the words are not in it
    func swap(_ paras: [String], _ from: String, _ to: String) -> [String]? {
        guard let s = call("jSwap", [json(paras), from, to])?.toString(), !s.isEmpty, let d = s.data(using: .utf8) else { return nil }
        return (try? JSONSerialization.jsonObject(with: d)) as? [String]
    }
}

/// The translating itself, on the phone: a chapter, or a passage.
@MainActor
final class Translator: ObservableObject {
    static let shared = Translator()

    /// the chapters being translated now, and how far each is
    @Published private(set) var working: [Int: Double] = [:]
    private var tasks: [Int: Task<Translation.Stored, Error>] = [:]

    /// A chapter into Arabic (or proofread, when it is Arabic): what the server has first, else Gemini with his keys.
    /// `again`: a new translation even if there is one. `slow`: the server's three steps, here.
    @discardableResult
    func chapter(_ ch: ChapterRow, novel: Novel, again: Bool = false, slow: Bool = false) async throws -> Translation.Stored {
        if !again, let s = Translation.stored(ch.id) { return s }
        if let t = tasks[ch.id] { return try await t.value }
        let t = Task<Translation.Stored, Error> { [weak self] in
            if !again, let s = await ServerTranslate.chapter(ch) { return s }
            guard GeminiVoice.hasKey else { throw GeminiVoice.Failure.noKey }
            let text = try await Novels.shared.text(ch, source: novel.source)
            let arabic = Translation.isArabic(text.paras)
            let before = Novels.shared.chapterBefore(ch).flatMap { Translation.stored($0) }
            let r = try await self?.run([
                "mode": arabic ? "proof" : (slow ? "slow" : "quick"), "title": ch.title.isEmpty ? text.title : ch.title, "paras": text.paras,
                "novel": ["title": novel.title, "summary": novel.summary], "notes": Translation.notes(novel.id),
                "before": Array((before?.paras.filter { !$0.isEmpty && !$0.hasPrefix("\u{FFFC}") } ?? []).suffix(3))
            ], novel: novel.id, deep: slow) { p in self?.working[ch.id] = p }
            guard let r = r, let paras = r["paras"] as? [String], paras.count == text.paras.count else { throw GeminiVoice.Failure.failed("ما ضبطت الترجمة، جرّب مرة ثانية") }
            let left = (r["left"] as? [Int]) ?? []
            // half of it never came: that is not a translation to read
            if left.count * 2 > paras.filter({ !$0.isEmpty }).count { throw GeminiVoice.Failure.failed("ما كملت الترجمة، جرّب مرة ثانية") }
            let s = Translation.Stored(title: r.str("title"), paras: paras, breaks: text.breaks, mode: arabic ? "proof" : (slow ? "slow" : "quick"), at: Date().timeIntervalSince1970)
            Translation.keep(ch.id, s)
            Translation.learn(novel.id, (r["terms"] as? [[String: Any]]) ?? [])
            Translation.addNote(novel.id, r.str("note"))
            return s
        }
        tasks[ch.id] = t
        working[ch.id] = 0
        defer { tasks[ch.id] = nil; working[ch.id] = nil }
        return try await t.value
    }

    func stop(_ chapter: Int) { tasks[chapter]?.cancel() }

    /// A sentence or a few paragraphs he selected, in his style and with the novel's names.
    func passage(_ text: String, novel: Int) async throws -> String {
        guard GeminiVoice.hasKey else { throw GeminiVoice.Failure.noKey }
        let ps = text.components(separatedBy: "\n").filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }
        let r = try await run(["mode": Translation.isArabic(ps) ? "proof" : "quick", "paras": ps], novel: novel, deep: false) { _ in }
        return ((r["paras"] as? [String]) ?? []).joined(separator: "\n\n")
    }

    private func run(_ job: [String: Any], novel: Int, deep: Bool, progress: (Double) -> Void) async throws -> [String: Any] {
        guard let js = TranslateScript() else { throw GeminiVoice.Failure.failed("ملف الترجمة ناقص") }
        var j = job
        j["style"] = Translation.style
        j["marks"] = Translation.marks
        j["terms"] = Translation.terms(novel).map { ["s": $0.s, "t": $0.t, "k": $0.k, "g": $0.g] }
        guard js.start(j) else { return ["paras": job["paras"] ?? []] }
        while let q = js.ask() {
            try Task.checkCancellation()
            let a = try await GeminiVoice.write(system: q.str("system"), user: q.str("user"), schema: (q["schema"] as? [String: Any]) ?? [:],
                                                temperature: q.dbl("temperature"), deep: deep)
            progress(js.answer(a))
        }
        return js.result()
    }
}

/// The server's part: whole novels, chapter after chapter, while the phone is in a pocket (server/translate.js).
@MainActor
enum ServerTranslate {
    struct Key: Identifiable { let id: String, label: String, mask: String, state: String }
    struct Job {
        let url: String, mode: String, chapter: String, state: String
        let on: Bool
        let done: Int, total: Int, part: Int
        let until: Double
    }
    struct Status { var keys: [Key] = []; var jobs: [Job] = [] }

    private static func ask(_ path: String, _ body: [String: Any]? = nil, timeout: Double = 20) async throws -> [String: Any] {
        let d = try await ServerLink.request(path, method: body == nil ? "GET" : "POST", body: body.flatMap { try? JSONSerialization.data(withJSONObject: $0) }, timeout: timeout)
        return ((try? JSONSerialization.jsonObject(with: d)) as? [String: Any]) ?? [:]
    }
    private static func read(_ o: [String: Any]) -> Status {
        Status(keys: ((o["keys"] as? [[String: Any]]) ?? []).map { Key(id: $0.str("id"), label: $0.str("label"), mask: $0.str("mask"), state: $0.str("state")) },
               jobs: ((o["jobs"] as? [[String: Any]]) ?? []).map {
                   Job(url: $0.str("url"), mode: $0.str("mode"), chapter: $0.str("chapter"), state: $0.str("state"), on: ($0["on"] as? Bool) ?? false,
                       done: $0.int("done"), total: $0.int("total"), part: $0.int("part"), until: $0.dbl("until") / 1000)
               })
    }

    static func status() async throws -> Status { read(try await ask("/translate")) }
    /// His own keys to his own server, because he pressed the button that says so.
    static func sendKeys() async throws -> Status { read(try await ask("/translate/keys", ["keys": GeminiVoice.entries.map { ["key": $0.key, "label": $0.label] }])) }
    static func begin(_ novel: Novel, from ch: ChapterRow?, count: Int, arabic: Bool) async throws -> Status {
        // his words for the names go first, so the first chapter has them
        let mine = Translation.terms(novel.id)
        let s = read(try await ask("/translate", ["url": novel.url, "mode": arabic ? "proof" : "slow", "style": Translation.style, "marks": Translation.marks,
                                                  "from": ch?.url ?? "", "count": count], timeout: 90))
        if !mine.isEmpty { try? await send(novel, set: mine) }
        return s
    }
    static func set(_ novel: Novel, on: Bool) async throws -> Status { read(try await ask("/translate", ["url": novel.url, "on": on])) }

    static func send(_ novel: Novel, set: [Term] = [], remove: [String] = []) async throws {
        _ = try await ask("/glossary", ["url": novel.url, "set": set.map { ["s": $0.s, "t": $0.t, "k": $0.k, "g": $0.g] }, "remove": remove], timeout: 60)
    }

    /// One chapter, when the server has it.
    static func chapter(_ ch: ChapterRow) async -> Translation.Stored? {
        guard ServerFirst.usable, RemovalPlan.followable(Novels.shared.novel(ch.novel)?.source ?? "") else { return nil }
        let q = ch.url.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? ""
        guard let o = try? await ask("/translation?url=" + q, timeout: 10), let ps = o["paras"] as? [String], !ps.isEmpty else { return nil }
        return keep(ch.id, o, ps)
    }

    private static func keep(_ id: Int, _ o: [String: Any], _ ps: [String]) -> Translation.Stored {
        let own = Novels.shared.stored(id)
        let s = Translation.Stored(title: o.str("title"), paras: ps, breaks: own?.paras.count == ps.count ? own?.breaks : nil, mode: o.str("mode"), at: Date().timeIntervalSince1970)
        Translation.keep(id, s)
        return s
    }

    /// Everything the server finished since the last time, and the names it learned. Returns how many chapters came.
    @discardableResult
    static func pull(_ novel: Novel) async -> Int {
        guard ServerFirst.usable, RemovalPlan.followable(novel.source) else { return 0 }
        let key = "tr.since.\(novel.id)"
        var got = 0
        let ids = Dictionary(Novels.shared.chapters(novel.id).map { ($0.url, $0.id) }, uniquingKeysWith: { a, _ in a })
        let since = Double(DB.shared.get(key) ?? "") ?? 0
        var last = since, after = ""
        for _ in 0..<200 {
            // cut off half way: the mark stays where it was, and the next time asks for all of them again
            guard let o = try? await ask("/translations", ["url": novel.url, "since": since, "after": after], timeout: 60) else { return got }
            Translation.learn(novel.id, (o["terms"] as? [[String: Any]]) ?? [])
            let list = (o["chapters"] as? [[String: Any]]) ?? []
            for c in list {
                last = max(last, c.dbl("at"))
                if let id = ids[c.str("url")], let ps = c["paras"] as? [String], !ps.isEmpty { _ = keep(id, c, ps); got += 1 }
            }
            after = list.last?.str("url") ?? ""
            if (o["more"] as? Bool) != true || list.isEmpty { break }
        }
        if last > since { DB.shared.set(key, String(last)) }
        return got
    }
}

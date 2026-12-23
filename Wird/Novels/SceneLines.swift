import Foundation

/// The lines a site draws between scenes (his note on ملوك الروايات). They are kept beside a chapter's text, as the
/// paragraphs they stand before (ChapterText.breaks), never as paragraphs: every highlight, bookmark and place is kept by
/// paragraph number, and a line that counted as one moved them all.
///
/// A chapter saved before Jalees read the lines (on the phone, or in the server's archive) has none known (nil, not []).
/// Opening it learns them a moment later: from the server for the whole novel at once, else from the chapter's own page.
@MainActor
enum SceneLines {
    /// How a parsed page used to mark a line among its paragraphs (2.6.3; the definitions still do inside, see sources.js).
    nonisolated static let mark = "\u{E0A0}"

    /// Marks out of the text: the paragraphs, and the ones a line stands before.
    nonisolated static func split(_ list: [String]) -> (paras: [String], breaks: [Int]) {
        var paras: [String] = [], breaks: [Int] = []
        for t in list {
            if t != mark { paras.append(t) } else if !paras.isEmpty, breaks.last != paras.count { breaks.append(paras.count) }
        }
        if breaks.last == paras.count { breaks.removeLast() }
        return (paras, breaks)
    }

    /// The lines of one copy of a chapter placed on another copy of it (a translator fixed a word, added a paragraph): each
    /// stands before the same words, or after the words that were before it; one with neither is left out.
    nonisolated static func align(_ breaks: [Int], from: [String], to: [String]) -> [Int] {
        guard from != to else { return breaks.filter { $0 > 0 && $0 < to.count } }
        var at: [String: [Int]] = [:]
        for (i, p) in to.enumerated() { at[p, default: []].append(i) }
        func near(_ p: String, _ i: Int) -> Int? { at[p]?.min { abs($0 - i) < abs($1 - i) } }
        var out = Set<Int>()
        for b in breaks where from.indices.contains(b) && b > 0 {
            let i = near(from[b], b) ?? near(from[b - 1], b - 1).map { $0 + 1 }
            if let i = i, i > 0, i < to.count { out.insert(i) }
        }
        return out.sorted()
    }

    // MARK: learning them

    /// novels asked about on the server in this run, and when (what it did not know yet it reads meanwhile)
    private static var asked: [Int: Date] = [:]

    /// What opening this chapter teaches about it: its lines when they were not known, `text: true` when the copy on the phone
    /// had lost most of its words and was replaced. nil: nothing new.
    static func learn(_ ch: ChapterRow, novel: Novel) async -> (breaks: [Int], text: Bool)? {
        guard RemovalPlan.followable(novel.source), let t = Novels.shared.stored(ch.id) else { return nil }
        if t.breaks != nil {
            // this one is known: the server may still teach the ones after it, quietly
            if due(novel.id) { await fromServer(novel, now: nil) }
            return nil
        }
        await fromServer(novel, now: ch)
        if let b = Novels.shared.stored(ch.id)?.breaks { return (b, false) }
        return await fromSite(ch, novel: novel, have: t)
    }

    private static func due(_ novel: Int) -> Bool { (asked[novel] ?? .distantPast) < Date().addingTimeInterval(-600) }

    /// The novel's saved chapters whose lines are not known, the open one and the ones after it first.
    private static func unknown(_ novel: Int, from ch: ChapterRow?) -> [(id: Int, url: String, count: Int)] {
        DB.shared.query("""
            SELECT c.id AS id, c.url AS url, json_array_length(t.paras) AS n FROM chapters c JOIN texts t ON t.chapter = c.id
            WHERE c.novel = ? AND t.breaks IS NULL ORDER BY c.idx < ?, c.idx LIMIT 1000
            """, [novel, ch?.idx ?? 0]).map { ($0.int("id"), $0.str("url"), $0.int("n")) }
    }

    /// One request for the whole novel; what comes back is kept.
    private static func fromServer(_ novel: Novel, now ch: ChapterRow?) async {
        guard ServerFirst.usable else { return }
        let want = unknown(novel.id, from: ch)
        guard !want.isEmpty else { return }
        asked[novel.id] = Date()
        keep(await ServerFirst.lines(novel: novel.url, urls: want.map(\.url), now: ch?.url), among: want)
    }

    /// For a file made now (an EPUB export): the lines the server already knows of these chapters.
    static func fetchKnown(_ novel: Novel) async {
        guard RemovalPlan.followable(novel.source) else { return }
        await fromServer(novel, now: nil)
    }

    private static func keep(_ got: [String: (breaks: [Int], count: Int)], among want: [(id: Int, url: String, count: Int)]) {
        guard !got.isEmpty else { return }
        DB.shared.transaction {
            // counted in a copy with as many paragraphs: the same text (a copy that differs is asked from its page when opened)
            for w in want { if let g = got[w.url], g.count == w.count { DB.shared.keepBreaks(w.id, g.breaks) } }
        }
    }

    /// The chapter's own page read again for its lines (the server is off, or does not have it). Quietly: never through a
    /// site's check, never twice in a run for a page that would not answer.
    private static var refused = Set<Int>()
    private static func fromSite(_ ch: ChapterRow, novel: Novel, have: ChapterText) async -> (breaks: [Int], text: Bool)? {
        guard !refused.contains(ch.id), DB.shared.get("chapter.source.\(ch.id)") == nil,
              let u = URL(string: ch.url), !WebFetcher.wants(u) else { return nil }
        guard let fresh = try? await Novels.shared.fetchText(ch, source: novel.source), let b = fresh.breaks else {
            refused.insert(ch.id)
            return nil
        }
        // a copy saved with hardly any of the chapter's words (its page kept them some way Jalees did not read then)
        let old = have.paras.joined().count, new = fresh.paras.joined().count
        if new > 1000, old * 3 < new {
            Novels.shared.keep(ch, fresh)
            return (b, true)
        }
        let lines = align(b, from: fresh.paras, to: have.paras)
        DB.shared.keepBreaks(ch.id, lines)
        return (lines, false)
    }
}

extension DB {
    /// A chapter's text kept on the phone: the one place for every way it comes (its site, the server, a backup source).
    func keepText(_ chapter: Int, _ t: ChapterText) {
        run("""
            INSERT INTO texts(chapter,title,paras,removed,fetched,breaks) VALUES(?,?,?,?,?,?)
            ON CONFLICT(chapter) DO UPDATE SET title=excluded.title, removed=excluded.removed, fetched=excluded.fetched,
              breaks=CASE WHEN excluded.breaks IS NULL AND texts.paras=excluded.paras THEN texts.breaks ELSE excluded.breaks END,
              paras=excluded.paras
            """, [chapter, t.title, Self.json(t.paras), t.removed, Date().timeIntervalSince1970, t.breaks.map(Self.json)])
        run("UPDATE chapters SET words=? WHERE id=?", [t.words, chapter])
        // its pictures come down with it
        if t.paras.last?.hasPrefix(ChapterPictures.prefix) == true {
            ChapterPictures.save(t.paras, chapter: query("SELECT url FROM chapters WHERE id=?", [chapter]).first?.str("url") ?? "")
        }
    }

    func keepBreaks(_ chapter: Int, _ breaks: [Int]) {
        run("UPDATE texts SET breaks=? WHERE chapter=?", [Self.json(breaks), chapter])
    }

    static func json(_ v: Any) -> String {
        (try? JSONSerialization.data(withJSONObject: v)).flatMap { String(data: $0, encoding: .utf8) } ?? "[]"
    }

    /// Chapters 2.6.3 saved with a line as a paragraph of its own: the line becomes a line, and the place in the chapter
    /// moves with the words. Returns where the lines were, for the highlights to follow (NovelLibrary.followLines).
    func linesOutOfTexts() -> [Int: [Int]] {
        var moved: [Int: [Int]] = [:]
        for r in query("SELECT chapter, paras FROM texts WHERE paras LIKE ?", ["%\"\(SceneLines.mark)\"%"]) {
            guard let d = r.str("paras").data(using: .utf8), let list = (try? JSONSerialization.jsonObject(with: d)) as? [String] else { continue }
            let s = SceneLines.split(list), ch = r.int("chapter")
            let were = list.indices.filter { list[$0] == SceneLines.mark }
            run("UPDATE texts SET paras=?, breaks=? WHERE chapter=?", [Self.json(s.paras), Self.json(s.breaks), ch])
            if let p = query("SELECT pos_p FROM chapters WHERE id=?", [ch]).first?.int("pos_p"), p > 0 {
                run("UPDATE chapters SET pos_p=? WHERE id=?", [p - were.filter { $0 < p }.count, ch])
            }
            run("UPDATE novels SET cur_p = cur_p - ? WHERE cur_chapter=? AND cur_p > ?", [were.count, ch, were.last ?? 0])
            moved[ch] = were
        }
        return moved
    }
}

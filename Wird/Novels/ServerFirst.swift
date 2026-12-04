import Foundation

/// The server first. When Jalees has a server set (ServerLink) and the server has the novel in its archive, chapters, the
/// novel's page and the EPUB come from the server (one fast answer in the same place, instead of the site's pages one by one);
/// when the server cannot answer, everything goes back to the site as it always did, silently.
@MainActor
enum ServerFirst {
    // MARK: the decision (pure: the tests run it)

    /// Whether to ask the server now: a server is set, and it did not just fail (a failed server is left alone for a minute, so
    /// opening chapters while it is unreachable does not wait for a timeout each time).
    static func shouldAsk(isOn: Bool, offlineUntil: Date, now: Date = Date()) -> Bool { isOn && now >= offlineUntil }

    /// Whether the server's own EPUB can go to the reader as it is: the export is the whole novel, the server holds (nearly)
    /// every open chapter, and the reader did not ask for the Jalees look (Thmanyah fonts, volumes) which only the phone builds.
    static func serverEpubFits(scope: String, wantsJaleesLook: Bool, serverComplete: Bool) -> Bool { scope == "all" && !wantsJaleesLook && serverComplete }

    // MARK: the breaker

    private static var offlineUntil = Date.distantPast
    /// novels the server said it does not have (asked again after ten minutes)
    private static var notArchived: [String: Date] = [:]
    /// chapters the server said it lacks, in this run of downloads
    private static var lacking = Set<Int>()

    static var usable: Bool { shouldAsk(isOn: ServerLink.isOn, offlineUntil: offlineUntil) }
    static func skip(_ chapter: Int) -> Bool { lacking.contains(chapter) }
    static func newRun() { lacking.removeAll() }

    private static func archived(_ url: String) -> Bool { (notArchived[url] ?? .distantPast) < Date() }

    /// A failed call: an unreachable or broken server is left alone for a minute; «not there» (404) is the novel's own news.
    private static func failed(_ e: Error, novel url: String? = nil) {
        if let f = e as? ServerLink.Failure {
            switch f {
            case .status(404): if let u = url { notArchived[u] = Date().addingTimeInterval(600) }
            case .status(let c) where c < 500: break
            default: offlineUntil = Date().addingTimeInterval(60)
            }
        }
    }

    // MARK: one chapter (opening a chapter that is not saved)

    /// The saved text the server holds for a chapter (never a fetch from the site on the server's side), with its comments.
    static func text(_ ch: ChapterRow) async -> ChapterText? {
        guard usable else { return nil }
        let q = ch.url.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? ""
        do {
            let d = try await ServerLink.request("/chapter?only=1&url=" + q, timeout: 12)
            guard let o = try? JSONSerialization.jsonObject(with: d) as? [String: Any], let paras = o["paras"] as? [String], !paras.isEmpty else { return nil }
            if let c = o["comments"] as? [String: Any] { Comments.keepFromServer(ch.id, c) }
            return ChapterText(title: (o["title"] as? String) ?? "", paras: paras, removed: 0)
        } catch {
            failed(error)
            return nil
        }
    }

    // MARK: many chapters (the download queue, an EPUB export)

    /// The queue's next chapters of the novel of `ch` (up to 60, in queue order) in one request. What the server has is saved
    /// (text and comments); the ones it lacks are remembered, so the queue goes to the site for them. Returns the chapters saved.
    static func fill(startingAt ch: ChapterRow, queue: [Int]) async -> Set<Int> {
        guard usable, archived(Novels.shared.novel(ch.novel)?.url ?? ""), let novel = Novels.shared.novel(ch.novel) else { return [] }
        var wanted: [ChapterRow] = []
        for id in queue.prefix(400) where wanted.count < 60 && !lacking.contains(id) {
            if let c = Novels.shared.chapter(id), c.novel == ch.novel, !c.saved { wanted.append(c) }
        }
        return await store(novel, wanted)
    }

    /// For the EPUB export: the chapters that are not saved yet, from the server in batches (what it lacks stays for the site).
    static func fillMany(_ chapters: [ChapterRow], novel: Novel, progress: @escaping (Int) -> Void) async -> Int {
        // a file or the sample has no site address the server could hold (and the file's id is not the server's business)
        guard usable, RemovalPlan.followable(novel.source), archived(novel.url) else { return 0 }
        var todo = chapters.filter { !$0.saved && !$0.locked }, got = 0
        while !todo.isEmpty, usable, archived(novel.url), !Task.isCancelled {
            let batch = Array(todo.prefix(60))
            todo.removeFirst(batch.count)
            got += await store(novel, batch).count
            progress(got)
        }
        return got
    }

    /// One request for these chapters of one novel; saves what comes back.
    private static func store(_ novel: Novel, _ wanted: [ChapterRow]) async -> Set<Int> {
        guard !wanted.isEmpty else { return [] }
        let byURL = Dictionary(wanted.map { ($0.url, $0) }, uniquingKeysWith: { a, _ in a })
        let withComments = novel.source == Comments.site && ReaderSettings.shared.prefs.comments
        let body = try? JSONSerialization.data(withJSONObject: ["url": novel.url, "urls": wanted.map(\.url), "comments": withComments])
        var saved = Set<Int>()
        do {
            let d = try await ServerLink.request("/chapters", method: "POST", body: body, timeout: 90)
            guard let o = try? JSONSerialization.jsonObject(with: d) as? [String: Any] else { return [] }
            for c in (o["chapters"] as? [[String: Any]]) ?? [] {
                guard let url = c["url"] as? String, let row = byURL[url], let paras = c["paras"] as? [String], !paras.isEmpty else { continue }
                Novels.shared.keep(row, ChapterText(title: (c["title"] as? String) ?? "", paras: paras, removed: 0))
                if let cm = c["comments"] as? [String: Any] { Comments.keepFromServer(row.id, cm) }
                saved.insert(row.id)
            }
            // «missing» is the server's word; chapters cut off by its size cap («more») are asked again
            for u in (o["missing"] as? [String]) ?? [] { if let r = byURL[u] { lacking.insert(r.id) } }
        } catch {
            failed(error, novel: novel.url)
            if case ServerLink.Failure.status(404) = error { for c in wanted { lacking.insert(c.id) } }
        }
        return saved
    }

    // MARK: adding a novel

    /// The novel's page as the server holds it: its facts and the whole chapter list (rows as the site's definition gives them).
    static func novel(_ url: String) async -> (info: [String: Any], rows: [[String: Any]])? {
        guard usable, archived(url) else { return nil }
        let q = url.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? ""
        do {
            let d = try await ServerLink.request("/novel?url=" + q, timeout: 30)
            guard let o = try? JSONSerialization.jsonObject(with: d) as? [String: Any], let rows = o["rows"] as? [[String: Any]], !rows.isEmpty,
                  !((o["title"] as? String) ?? "").isEmpty else { return nil }
            return (o, rows)
        } catch {
            failed(error, novel: url)
            return nil
        }
    }

    // MARK: the server's EPUB

    /// The server's finished EPUB of a novel, saved in the temporary folder, when the server has the novel complete; nil otherwise
    /// (the phone then builds the file, with the chapters it took from the server).
    static func epub(for novel: Novel, progress: @escaping (String) -> Void) async -> URL? {
        guard usable, let info = await novelCard(novel.url), (info["epubComplete"] as? Bool) == true, let id = info["id"] as? String else { return nil }
        progress("أنزّل الملف من سيرفرك")
        do {
            let d = try await ServerLink.request("/epub/" + id, timeout: 600)
            guard d.count > 1000 else { return nil }
            let url = FileManager.default.temporaryDirectory.appendingPathComponent(EpubExport.safeName(novel.title) + ".epub")
            try? FileManager.default.removeItem(at: url)
            try d.write(to: url)
            return url
        } catch {
            failed(error)
            return nil
        }
    }

    /// The server's card for a novel (counts, whether its EPUB is complete), or nil when it does not have it.
    static func novelCard(_ url: String) async -> [String: Any]? {
        guard usable, archived(url) else { return nil }
        let q = url.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? ""
        do {
            let d = try await ServerLink.request("/novel?url=" + q, timeout: 30)
            return (try? JSONSerialization.jsonObject(with: d)) as? [String: Any]
        } catch {
            failed(error, novel: url)
            return nil
        }
    }

    // MARK: the archive as a catalogue

    struct Card: Identifiable, Equatable {
        let id: String
        let url: String
        let title: String
        let author: String
        let cover: String
        let site: String
        let chapters: Int
        let saved: Int
        let complete: Bool

        init(_ o: [String: Any]) {
            id = (o["id"] as? String) ?? ""
            url = (o["url"] as? String) ?? ""
            title = (o["title"] as? String) ?? ""
            author = (o["author"] as? String) ?? ""
            cover = (o["cover"] as? String) ?? ""
            site = (o["site"] as? String) ?? ""
            chapters = (o["chapters"] as? NSNumber)?.intValue ?? 0
            saved = (o["saved"] as? NSNumber)?.intValue ?? 0
            complete = (o["complete"] as? Bool) ?? false
        }
    }

    /// A page of the server's archive: novels by title, filtered by a search and a site. `total` is how many match.
    static func library(query: String, site: String, offset: Int) async throws -> (cards: [Card], total: Int, sites: [String: Int]) {
        func enc(_ v: String) -> String { v.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "" }
        let d = try await ServerLink.request("/library?q=" + enc(query) + "&site=" + enc(site) + "&offset=" + String(offset) + "&limit=40", timeout: 30)
        guard let o = try? JSONSerialization.jsonObject(with: d) as? [String: Any] else { return ([], 0, [:]) }
        let sites = ((o["sites"] as? [String: Any]) ?? [:]).compactMapValues { ($0 as? NSNumber)?.intValue }
        return ((((o["novels"] as? [[String: Any]]) ?? []).map(Card.init)), (o["total"] as? NSNumber)?.intValue ?? 0, sites)
    }
}
